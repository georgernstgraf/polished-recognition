package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.pipeline.SttFailure
import com.georgernstgraf.polishedrecognition.service.PolishedVoiceInputIME
import com.georgernstgraf.polishedrecognition.service.SttFailureText
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestRunner
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * #333 (owner Q6): Android 12+ caps text toasts at two lines, so EVERY toast
 * text the app shows is compressed to a short budget — the OS truncates
 * nothing, and the technical cause lives in the log only. This pin guards:
 *
 * 1. the compressed toast strings (single line, short budget, no `cause`
 *    interpolation in `config_*`),
 * 2. every toast string resource (≤ 2 lines, no newline inside),
 * 3. the computed `failureText` and `rescueText` results (≤ 2 lines, key line
 *    first, no technical message inside).
 */
@RunWith(RobolectricTestRunner::class)
class ToastTextPolicyTest {

    private class Ime : PolishedVoiceInputIME()

    private lateinit var service: Ime

    @Before
    fun setUp() {
        RuntimeEnvironment.getApplication()
        service = Robolectric.buildService(Ime::class.java).create().get()
    }

    // ------------------------------------------------------- string resources

    /** The Q6-compressed toast texts: one short line each. */
    private val compressed = listOf(
        "voice_keyboard_hint",
        "ime_leftover_discarded",
        "ime_stt_token_rejected",
        "ime_stt_unusable_response",
        "ime_stt_budget_exhausted",
        "ime_stt_offline",
        "ime_stt_local_network",
        "ime_rescue_saved",
        "config_export_failed",
        "config_import_failed",
        "ime_error",
    )

    /** Every string that reaches a toast, directly or through a failing path. */
    private val allToastStrings = compressed + listOf(
        "ime_leftover_saved",
        "ime_mic_blocked",
        "ime_delivery_pending",
        "ime_delivery_salvaged",
        "workbench_delivered",
        "saved",
        "token_valid",
        "token_invalid",
        "no_models_yet",
        "settings_save_blocked",
        "model_not_in_fetched_list_saved",
        "recovery_busy",
        "recovery_share_empty",
        "workbench_wrap_draft_pending",
        "workbench_polish_failed",
        "language_added",
        "language_renamed",
        "crash_copied",
        "settings_token_rejected_reverted",
        "settings_token_previous_dead",
        "settings_token_previous_unverified",
        "settings_token_no_previous",
        "settings_token_rollback_failed",
        "settings_token_unverified",
    )

    private fun strings(): Map<String, String> {
        val file = moduleResDir().resolve("values/strings.xml").toFile()
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val out = mutableMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as org.w3c.dom.Element
            val name = el.getAttribute("name")
            if (name.isNotEmpty()) out[name] = el.textContent
        }
        return out
    }

    @Test
    fun `the compressed toast texts stay within the short budget`() {
        val all = strings()
        for (name in compressed) {
            val value = all[name] ?: throw AssertionError("strings.xml declares no $name")
            assertWithMessage("$name must be a single line (no literal newline)")
                .that(value.contains("\n")).isFalse()
            assertWithMessage("$name is too long for a short system toast: '$value'")
                .that(value.length).isAtMost(60)
        }
    }

    @Test
    fun `every toast string is at most two lines and has no literal newline`() {
        val all = strings()
        val violations = mutableListOf<String>()
        for (name in allToastStrings) {
            val value = all[name] ?: throw AssertionError("strings.xml declares no $name")
            if (value.contains("\n")) violations += "$name carries a literal newline"
            val lines = value.split("\n").size
            if (lines > 2) violations += "$name has $lines lines"
            if (value.length > 120) violations += "$name length ${value.length} > 120"
        }
        assertWithMessage("toast strings exceed the two-line/short budget:\\n" +
            violations.joinToString("\n")).that(violations).isEmpty()
    }

    @Test
    fun `the config failure toasts carry no cause interpolation`() {
        val all = strings()
        for (name in listOf("config_export_failed", "config_import_failed")) {
            val value = all[name] ?: throw AssertionError("strings.xml declares no $name")
            assertWithMessage("$name must not interpolate the cause (Q6: cause only in log)")
                .that(value).doesNotContain("%")
        }
    }

    // -------------------------------------------------------- computed texts

    @Test
    fun `rescueText is two short lines - key line first and no technical message`() {
        val partial = VoiceSessionController.Event.PartialInfo(
            failedIndex = 1,
            chunkCount = 2,
            failure = SttFailure.OFFLINE,
            message = "No usable network — saved for later",
        )
        val text = service.rescueText(partial)

        val lines = text.split("\n")
        assertWithMessage("rescue toast must be at most two lines: $lines")
            .that(lines.size).isAtMost(2)
        assertWithMessage("the key line (where the audio waits) comes first")
            .that(lines.first()).isEqualTo(service.getString(R.string.ime_rescue_saved))
        assertWithMessage("the rescue toast stays within the short budget")
            .that(text.length).isAtMost(80)
        assertWithMessage("the technical partial message never enters the toast")
            .that(text).doesNotContain("No usable network")
    }

    @Test
    fun `rescueText without a failure class is one key line`() {
        val partial = VoiceSessionController.Event.PartialInfo(
            failedIndex = 1,
            chunkCount = 2,
            failure = null,
            message = null,
        )
        val text = service.rescueText(partial)
        assertWithMessage("rescue toast must be at most two lines")
            .that(text.split("\n").size).isAtMost(2)
        assertWithMessage("the key line is present")
            .that(text).contains(service.getString(R.string.ime_rescue_saved))
    }

    @Test
    fun `failureText stays a short label for every failure class`() {
        for (failure in SttFailure.values()) {
            val text = service.failureText(
                SttRequestRunner.SttRequestException(
                    "technical detail that must not reach the toast",
                    503,
                    failure,
                )
            )
            assertWithMessage("failureText for $failure must be one line")
                .that(text.split("\n").size).isEqualTo(1)
            assertWithMessage("failureText for $failure stays short: '$text'")
                .that(text.length).isAtMost(60)
            assertWithMessage("failureText for $failure leaks the technical detail")
                .that(text).doesNotContain("technical detail")
            val mapped = SttFailureText.resFor(failure)
            if (mapped != null) {
                assertWithMessage("failureText for $failure is the mapped short label")
                    .that(text).isEqualTo(service.getString(mapped))
            }
        }
    }

    private fun moduleResDir(): java.nio.file.Path {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/layout").isDirectory) {
                return File(dir, "src/main/res").toPath()
            }
            dir = dir.parentFile
        }
        throw AssertionError("cannot locate src/main/res")
    }
}
