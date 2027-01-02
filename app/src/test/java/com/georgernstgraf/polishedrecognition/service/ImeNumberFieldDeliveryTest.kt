package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.content.ClipboardManager
import android.os.Looper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.testing.CaptureThreadGuard
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowToast
import java.io.File
import com.georgernstgraf.polishedrecognition.ui.Toasts

private const val SELF_IME_ID = "com.georgernstgraf.polishedrecognition/.service.PolishedVoiceInputIME"
private const val TARGET_IME_ID = "com.android.inputmethod.latin/.LatinIME"

/**
 * #290 (B1/B2): a digit-only field is NOT a readable field for delivery
 * (`fieldReadable()` = connected && fieldAcceptsDictation) — its
 * `NumberKeyListener` filters letters out of `commitText`, so a "successful"
 * insert would be a silent loss. The existing contracts then apply unchanged:
 *
 * - Send on a digit field HOLDS the result (pending toast), does not insert,
 *   does not hide the keyboard;
 * - a later bind of a text field salvages it to the clipboard (the digit
 *   field's origin is a foreign field by contract);
 * - a `TYPE_NULL` field still inserts normally (contrast);
 * - without a switch target the hold stays held (no salvage, no clipboard);
 * - with a target the successful switch destroys the instance and the #207
 *   teardown salvages the held result — identical with the X.
 */
@RunWith(RobolectricTestRunner::class)
class ImeNumberFieldDeliveryTest {

    private class RecordingIme : PolishedVoiceInputIME() {
        val inserted = mutableListOf<String>()
        val switchedTo = mutableListOf<String?>()
        var hideCalls = 0
        var startCalls = 0
        var openSettingsCalls = 0
        var destroyed = false

        var currentIme: String = SELF_IME_ID
        var target: String? = null

        // The connected world; fieldReadable() stays the production default
        // so fieldAcceptsDictation is part of the decision under test.
        override fun editorConnected(): Boolean = true

        override fun onDestroy() {
            if (destroyed) return
            destroyed = true
            super.onDestroy()
        }

        override fun insertResultText(text: String) {
            inserted += text
        }

        override fun requestHideSelf(flags: Int) {
            hideCalls++
        }

        override fun startIfPermitted() {
            startCalls++
        }

        override fun switchInputMethod(id: String?) {
            switchedTo += id
            if (id != null) currentIme = id
        }

        override fun currentDefaultImeId(): String? = currentIme

        override fun resolveKeyKeyboardTarget(selfId: String): String? = target

        override fun openKeyboardSettings() {
            openSettingsCalls++
        }
    }

    private lateinit var app: PolishedRecognitionApp
    private lateinit var service: RecordingIme
    private lateinit var serviceController: ServiceController<RecordingIme>

    private val controller: VoiceSessionController
        get() = app.voiceSessionController

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        app.imeConfigChangeMs = 0L
        app.imeLastField = null
        app.imeSessionField = null
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        traceFile().delete()
        serviceController = Robolectric.buildService(RecordingIme::class.java).create()
        service = serviceController.get()
        ShadowToast.reset()
        Toasts.cancelAll()
    }

    @After
    fun tearDown() {
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        if (!service.destroyed) serviceController.destroy()
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        traceFile().delete()
        CaptureThreadGuard.restoreAndFail()
    }

    private fun sessionFile(name: String) = File(app.cacheDir, name)

    private fun traceFile(): File {
        val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "logs")
        return File(dir, "ime-lifecycle.log")
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun digitField(fieldId: Int = 1) = EditorInfo().apply {
        packageName = "com.example.chat"
        this.fieldId = fieldId
        inputType = InputType.TYPE_CLASS_NUMBER
    }

    private fun textField(fieldId: Int = 1) = EditorInfo().apply {
        packageName = "com.example.chat"
        this.fieldId = fieldId
        inputType = InputType.TYPE_CLASS_TEXT
    }

    private fun nullField(fieldId: Int = 1) = EditorInfo().apply {
        packageName = "com.example.chat"
        this.fieldId = fieldId
        inputType = InputType.TYPE_NULL
    }

    private fun bind(field: EditorInfo) {
        service.onStartInput(field, false)
        service.onStartInputView(field, false)
        idle()
    }

    private fun completed(text: String) = VoiceSessionController.Event.Completed(
        result = Result.success(text)
    )

    private fun clipboardText(): String? {
        val clip = app.getSystemService(ClipboardManager::class.java).primaryClip ?: return null
        return clip.getItemAt(0).text?.toString()
    }

    @Test
    fun `a send on a digit field holds the result instead of inserting and keeps the keyboard`() {
        bind(digitField())
        ShadowToast.reset()
        Toasts.cancelAll()

        service.handleCompletedSuccess("Hallo.", completed("Hallo."))

        assertThat(service.inserted).isEmpty()
        assertThat(service.hideCalls).isEqualTo(0)
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo(app.getString(R.string.ime_delivery_pending))
        assertThat(traceFile().readLines().filter { it.contains("heldDelivery held") })
            .hasSize(1)
    }

    @Test
    fun `a held result from a digit field is salvaged at the next text-field bind`() {
        bind(digitField(1))
        service.handleCompletedSuccess("Hallo.", completed("Hallo."))
        ShadowToast.reset()
        Toasts.cancelAll()

        bind(textField(fieldId = 2))

        assertThat(service.inserted).isEmpty()
        assertThat(clipboardText()).isEqualTo("Hallo.")
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo(app.getString(R.string.ime_delivery_salvaged))
        assertThat(traceFile().readLines().filter { it.contains("heldDelivery salvaged") })
            .hasSize(1)
    }

    @Test
    fun `a TYPE_NULL field still inserts the result normally`() {
        bind(nullField())

        service.handleCompletedSuccess("Hallo.", completed("Hallo."))

        assertThat(service.inserted).containsExactly("Hallo.")
        assertThat(service.hideCalls).isEqualTo(1)
        assertThat(Toasts.pendingTexts()).isEmpty()
    }

    @Test
    fun `a digit field without a target keeps the hold - no salvage, no clipboard`() {
        service.target = null
        bind(digitField(1))
        service.handleCompletedSuccess("Hallo.", completed("Hallo."))
        ShadowToast.reset()
        Toasts.cancelAll()

        bind(digitField(1))

        assertThat(service.switchedTo).isEmpty()
        assertThat(service.inserted).isEmpty()
        assertThat(clipboardText()).isNull()
        assertThat(Toasts.pendingTexts()).isEmpty()
        assertThat(traceFile().readLines().filter { it.contains("heldDelivery keep trigger=bind") })
            .isNotEmpty()
    }

    @Test
    fun `a digit field with a target salvages the held result at the real teardown`() {
        service.target = TARGET_IME_ID
        service.currentIme = SELF_IME_ID
        service.onStartInput(digitField(1), false)
        service.handleCompletedSuccess("Hallo.", completed("Hallo."))
        assertThat(service.inserted).isEmpty()
        ShadowToast.reset()
        Toasts.cancelAll()

        idle()
        assertThat(service.switchedTo).containsExactly(TARGET_IME_ID)

        serviceController.destroy()

        assertThat(service.inserted).isEmpty()
        assertThat(clipboardText()).isEqualTo("Hallo.")
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo(app.getString(R.string.ime_delivery_salvaged))
        assertThat(traceFile().readLines().filter { it.contains("heldDelivery salvaged reason=destroy") })
            .hasSize(1)
    }
}
