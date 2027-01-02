package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.pipeline.SttFailure
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestRunner
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.service.PolishedVoiceInputIME
import com.georgernstgraf.polishedrecognition.service.SttFailureText
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * #333 (owner Q6): Android 12+ caps system text toasts at two lines, so every
 * SYSTEM-TOAST text the app shows (`Toasts.short` and the #88 `hint`) is
 * compressed to ONE short budget — the OS truncates nothing, and the
 * technical cause lives in the log only. #374's persistent `Toasts.show`
 * bubbles are app-drawn and no longer constrained by that budget, but the
 * texts stay as they are, so this pin still covers every string and plural
 * that reaches a toast. This pin guards:
 *
 * 1. EVERY toast string and plural (including the token-rollback and recovery
 *    messages) resolves to ≤ [MAX_TOAST_CHARS] characters after representative
 *    placeholder substitution, with no literal newline,
 * 2. the compressed no-cause contracts (`config_*_failed`, `recovery_failed`,
 *    and the service/Workbench call sites — no raw cause interpolation),
 * 3. the computed `failureText`/`rescueText` results (≤ 2 lines, within the
 *    same budget, key line first, no technical message inside).
 */
@RunWith(RobolectricTestRunner::class)
class ToastTextPolicyTest {

    private class Ime : PolishedVoiceInputIME()

    private lateinit var service: Ime

    @Before
    fun setUp() {
        Toasts.cancelAll()
        service = Robolectric.buildService(Ime::class.java).create().get()
    }

    // ------------------------------------------------------- string resources

    /** Worst-case substitution for the resource placeholders (21-char label, 4-digit count). */
    private fun resolved(value: String): String = value
        .replace("%1\$s", "stt-model-not-in-list")
        .replace("%1\$d", "9999")
        .replace("%2\$d", "9999")
        .replace("%s", "example")

    /** Every string that reaches a toast, directly or through a failing path. */
    private val toastStrings = listOf(
        "voice_keyboard_hint",
        "ime_leftover_discarded",
        "ime_leftover_saved",
        "ime_stt_token_rejected",
        "ime_stt_unusable_response",
        "ime_stt_budget_exhausted",
        "ime_stt_offline",
        "ime_stt_local_network",
        "ime_stt_check_settings",
        "ime_rescue_saved",
        "ime_error",
        "ime_mic_blocked",
        "ime_delivery_pending",
        "ime_delivery_salvaged",
        "config_export_failed",
        "config_import_failed",
        "recovery_restored",
        "recovery_restore_empty",
        "recovery_store_failed",
        "workbench_delivered",
        "saved",
        "token_valid",
        "token_invalid",
        "no_models_yet",
        "settings_save_blocked",
        "model_not_in_fetched_list_saved",
        "model_list_unavailable",
        "settings_token_rejected_reverted",
        "settings_token_previous_dead",
        "settings_token_previous_unverified",
        "settings_token_no_previous",
        "settings_token_rollback_failed",
        "settings_token_unverified",
        "settings_token_http_unverified",
        "workbench_wrap_draft_pending",
        "workbench_audio_busy",
        "workbench_audio_no_provider",
        "workbench_audio_started",
        "workbench_audio_done",
        "workbench_audio_no_speech",
        "workbench_audio_failed",
        "workbench_audio_unavailable",
        "workbench_polish_failed",
        "workbench_restored_temp",
        "workbench_restore_temp_failed",
        "dictation_save_failed",
        "language_added",
        "language_renamed",
        "crash_copied",
    )

    /** Every plural whose text reaches a toast. */
    private val toastPlurals = listOf(
        "config_exported_settings",
        "config_imported_settings",
        "cancelled_dictation_saved",
        "models_fetched",
        // #339 (F1): the one-time damaged-dictation notice on Workbench entry.
        "workbench_damaged_notice",
    )

    /** Inline literals passed straight to Toasts in ProvidersActivity. */
    private val inlineToasts = listOf(
        "Enter an API token first",
        "Enter an API URL first",
        "Select a model first",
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

    private fun plurals(): Map<String, List<String>> {
        val file = moduleResDir().resolve("values/strings.xml").toFile()
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("plurals")
        val out = mutableMapOf<String, List<String>>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as org.w3c.dom.Element
            val name = el.getAttribute("name")
            if (name.isEmpty()) continue
            val items = el.getElementsByTagName("item")
            val values = mutableListOf<String>()
            for (j in 0 until items.length) {
                values += (items.item(j) as org.w3c.dom.Element).textContent
            }
            out[name] = values
        }
        return out
    }

    @Test
    fun `every toast string and plural fits the one two-line budget`() {
        val all = strings()
        val allPlurals = plurals()
        val violations = mutableListOf<String>()

        for (name in toastStrings) {
            val value = all[name] ?: throw AssertionError("strings.xml declares no $name")
            if (value.contains("\n")) violations += "$name carries a literal newline"
            val sample = resolved(value)
            if (sample.length > MAX_TOAST_CHARS) {
                violations += "$name resolves to ${sample.length} chars (> $MAX_TOAST_CHARS): '$sample'"
            }
        }
        for (name in toastPlurals) {
            val items = allPlurals[name] ?: throw AssertionError("strings.xml declares no plurals $name")
            assertWithMessage("plurals $name must declare items").that(items).isNotEmpty()
            for (item in items) {
                if (item.contains("\n")) violations += "$name item carries a literal newline"
                val sample = resolved(item)
                if (sample.length > MAX_TOAST_CHARS) {
                    violations += "$name item resolves to ${sample.length} chars (> $MAX_TOAST_CHARS): '$sample'"
                }
            }
        }
        for (literal in inlineToasts) {
            if (literal.length > MAX_TOAST_CHARS) {
                violations += "inline toast '$literal' is ${literal.length} chars (> $MAX_TOAST_CHARS)"
            }
        }

        assertWithMessage("toast texts exceed the one two-line budget of $MAX_TOAST_CHARS chars:\n" +
            violations.joinToString("\n")).that(violations).isEmpty()
    }

    @Test
    fun `the no-cause toast texts carry no cause interpolation`() {
        val all = strings()
        for (name in listOf(
            "config_export_failed",
            "config_import_failed",
            "dictation_save_failed",
        )) {
            val value = all[name] ?: throw AssertionError("strings.xml declares no $name")
            assertWithMessage("$name must not interpolate the cause (Q6: cause only in log)")
                .that(value).doesNotContain("%")
        }
    }

    @Test
    fun `workbench and service toasts never put the raw failure cause in the text`() {
        val workbench = File(moduleDir(), "src/main/java/com/georgernstgraf/polishedrecognition/ui/WorkbenchActivity.kt")
            .readText()
        // #375: the healer has no manual outcome toast any more — the failure
        // reason lives in the leftover status block (`problem:`), never in a
        // toast.
        assertWithMessage("WorkbenchActivity must not toast a recovery outcome any more (#375)")
            .that(workbench).doesNotContain("recovery_recovered")
        assertWithMessage("WorkbenchActivity must not toast the re-run failure label (#375)")
            .that(workbench).doesNotContain("R.string.recovery_failed)")
        assertWithMessage("the recovery failure label is the status block's (#375)")
            .that(workbench).contains("R.string.recovery_failed_reason")

        val serviceSrc = File(
            moduleDir(),
            "src/main/java/com/georgernstgraf/polishedrecognition/service/PolishedRecognitionService.kt",
        ).readText()
        assertWithMessage("PolishedRecognitionService must not pass the raw partial message to the toast")
            .that(serviceSrc).doesNotContain("event.partial?.message ?: getString(R.string.ime_error)")
        assertWithMessage("PolishedRecognitionService must not pass the raw exception message to the toast")
            .that(serviceSrc).doesNotContain("e.message ?: getString(R.string.ime_error)")
        assertWithMessage("PolishedRecognitionService must not feed msg straight to the toast")
            .that(serviceSrc).doesNotContain("Toasts.show(this, msg)")
        assertWithMessage("PolishedRecognitionService must show the resolved short label")
            .that(serviceSrc).contains("Toasts.show(this, label)")
        assertWithMessage("PolishedRecognitionService must resolve the short failure-class label")
            .that(serviceSrc).contains("SttFailureText.resFor(")
        assertWithMessage("PolishedRecognitionService must still map the technical message for cb.error")
            .that(serviceSrc).contains("mapRecognitionError(technical ?: label)")
    }

    /**
     * #341: the save-failure toast carries no cause or arguments at both call
     * sites, and the IME salvage reads the append back instead of assuming it
     * landed (`appendVerified`; there is no IME-level behavioural test — see
     * `ImePauseEntryTest`).
     */
    @Test
    fun `the save-failure toast is shown without arguments and the IME salvage reads back`() {
        val workbench = File(moduleDir(), "src/main/java/com/georgernstgraf/polishedrecognition/ui/WorkbenchActivity.kt")
            .readText()
        assertWithMessage("WorkbenchActivity must show dictation_save_failed")
            .that(workbench).contains("getString(R.string.dictation_save_failed)")
        assertWithMessage("WorkbenchActivity must show dictation_save_failed without format arguments")
            .that(workbench).doesNotContain("R.string.dictation_save_failed,")

        val ime = File(moduleDir(), "src/main/java/com/georgernstgraf/polishedrecognition/service/PolishedVoiceInputIME.kt")
            .readText()
        assertWithMessage("the IME salvage must read the append back (#375: through the app helper)")
            .that(ime).contains("storeDictationVerified(salvage)")
        assertWithMessage("the IME salvage must show dictation_save_failed on a failed write")
            .that(ime).contains("R.string.dictation_save_failed")
        assertWithMessage("the IME salvage must no longer assume append landed")
            .that(ime).doesNotContain("dictationStore.append(salvage)")
    }

    // -------------------------------------------------------- computed texts

    @Test
    fun `rescueText is two short lines - key line first and no technical message`() {
        for (failure in SttFailure.values().toList() + listOf<SttFailure?>(null)) {
            val partial = VoiceSessionController.Event.PartialInfo(
                failedIndex = 1,
                chunkCount = 2,
                failure = failure,
                message = "No usable network — saved for later",
            )
            val text = service.rescueText(partial)

            val lines = text.split("\n")
            assertWithMessage("rescue toast for $failure must be at most two lines: $lines")
                .that(lines.size).isAtMost(2)
            assertWithMessage("the key line (where the audio waits) comes first for $failure")
                .that(lines.first()).isEqualTo(service.getString(R.string.ime_rescue_saved))
            assertWithMessage("the rescue toast for $failure stays within the budget")
                .that(text.length).isAtMost(MAX_TOAST_CHARS)
            assertWithMessage("the technical partial message never enters the toast for $failure")
                .that(text).doesNotContain("No usable network")
        }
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
            assertWithMessage("failureText for $failure stays within the budget: '$text'")
                .that(text.length).isAtMost(MAX_TOAST_CHARS)
            assertWithMessage("failureText for $failure leaks the technical detail")
                .that(text).doesNotContain("technical detail")
            val mapped = SttFailureText.resFor(failure)
            if (mapped != null) {
                assertWithMessage("failureText for $failure is the mapped short label")
                    .that(text).isEqualTo(service.getString(mapped))
            }
        }
    }

    @Test
    fun `bottom-rung failureText fits two lines and the plain TERMINAL stays one line (#353)`() {
        val bottom = service.failureText(
            SttRequestRunner.SttRequestException(
                "fragment 2/4: HTTP 400",
                400,
                SttFailure.TERMINAL,
                atBottomRung = true
            )
        )
        assertThat(bottom).isEqualTo(
            service.getString(R.string.ime_error) + "\n" +
                service.getString(R.string.ime_stt_check_settings)
        )
        assertThat(bottom.split("\n").size).isAtMost(2)
        assertThat(bottom.length).isAtMost(MAX_TOAST_CHARS)

        val plain = service.failureText(
            SttRequestRunner.SttRequestException("HTTP 400", 400, SttFailure.TERMINAL)
        )
        assertThat(plain).isEqualTo(service.getString(R.string.ime_error))
        assertThat(plain.split("\n").size).isEqualTo(1)
    }

    @Test
    fun `a bottom-rung TERMINAL rescue toast carries neither the error label nor the hint (#353)`() {
        val partial = VoiceSessionController.Event.PartialInfo(
            failedIndex = 1,
            chunkCount = 2,
            failure = SttFailure.TERMINAL,
            message = "HTTP 400",
        )

        val text = service.rescueText(partial)

        assertThat(text).isEqualTo(service.getString(R.string.ime_rescue_saved))
        assertThat(text).doesNotContain(service.getString(R.string.ime_error))
        assertThat(text).doesNotContain(service.getString(R.string.ime_stt_check_settings))
    }

    private fun moduleDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/layout").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError("cannot locate the app module")
    }

    private fun moduleResDir(): java.nio.file.Path = File(moduleDir(), "src/main/res").toPath()

    private companion object {
        /** One budget for every toast text (string, plural or computed): two wrapped system-toast lines (#333; the #374 bubbles are app-drawn). */
        const val MAX_TOAST_CHARS = 70
    }
}
