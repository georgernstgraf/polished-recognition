package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.os.Looper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.service.AutoStartPolicy.EntryAction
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
import org.robolectric.shadows.ShadowToast
import java.io.File
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #290: a bind on a digit-only field hands the field back to the last-used
 * typing keyboard (`switchInputMethod`) instead of recording — the mechanic
 * is the X's, but silent: no `openKeyboardSettings()` without a target, no
 * toast, no `markTouched()`. The bind-time `AutoStartPolicy` suppression is
 * the safety net when no target exists or the switch has not landed yet.
 *
 * The switch is posted out of `onStartInput` (a `switchInputMethod` called
 * inside the callback starts a rebind while the platform is in it), so the
 * tests idle the main looper before judging its effect.
 */
private const val SELF_ID = "com.georgernstgraf.polishedrecognition/.service.PolishedVoiceInputIME"
private const val TARGET_ID = "com.android.inputmethod.latin/.LatinIME"

@RunWith(RobolectricTestRunner::class)
class ImeNumberFieldSwitchTest {

    private class RecordingIme : PolishedVoiceInputIME() {
        var startCalls = 0
        var openSettingsCalls = 0
        val switchedTo = mutableListOf<String?>()

        var currentIme: String = SELF_ID
        var target: String? = TARGET_ID

        override fun startIfPermitted() {
            startCalls++
        }

        override fun insertResultText(text: String) {}

        override fun requestHideSelf(flags: Int) {}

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

    private val controller: VoiceSessionController
        get() = app.voiceSessionController

    @Before
    fun setUp() {
        Toasts.cancelAll()
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        app.imeConfigChangeMs = 0L
        app.imeLastField = null
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        traceFile().delete()
        service = Robolectric.buildService(RecordingIme::class.java).create().get()
    }

    @After
    fun tearDown() {
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        service.onDestroy()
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
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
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

    @Test
    fun `a digit field switches to the second keyboard without starting or opening settings`() {
        service.onCreateInputView()
        service.onStartInput(digitField(), false)
        service.onStartInputView(digitField(), false)
        idle()

        assertThat(service.switchedTo).containsExactly(TARGET_ID)
        assertThat(service.openSettingsCalls).isEqualTo(0)
        assertThat(service.startCalls).isEqualTo(0)
        assertThat(service.lastEntryAction).isEqualTo(EntryAction.NONE)
        val lines = traceFile().readLines()
        assertThat(lines.filter { it.contains("dictation=blocked") }).isNotEmpty()
        assertThat(lines.filter { it.contains("numberField switch=$TARGET_ID paused=false") })
            .hasSize(1)
    }

    @Test
    fun `a digit field without a target stays silent - no switch, no settings dialog, no start`() {
        service.target = null
        service.onCreateInputView()
        ShadowToast.reset()
        Toasts.cancelAll()
        service.onStartInput(digitField(), false)
        service.onStartInputView(digitField(), false)
        idle()

        assertThat(service.switchedTo).isEmpty()
        assertThat(service.openSettingsCalls).isEqualTo(0)
        assertThat(service.startCalls).isEqualTo(0)
        assertThat(service.lastEntryAction).isEqualTo(EntryAction.NONE)
        assertThat(traceFile().readLines().filter { it.contains("numberField switch=none") })
            .hasSize(1)
        assertThat(Toasts.pendingTexts()).isEmpty()
    }

    /**
     * B1: the platform order — `onStartInput(digit)` then synchronously
     * `onStartInputView(digit)`, with a DIFFERENT fieldId (a genuine field
     * change). The take must be PAUSED before `ImeStartDecision` runs, or it
     * would CANCEL the live RECORDING.
     */
    @Test
    fun `a running take is paused - not cancelled - in the platform bind order on another digit field`() {
        service.onCreateInputView()
        service.onStartInputView(textField(fieldId = 1), false)
        try {
            controller.start { service.handleEvent(it) }
        } catch (_: Throwable) {
        }
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)

        service.onStartInput(digitField(fieldId = 2), false)
        service.onStartInputView(digitField(fieldId = 2), false)
        idle()

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
        assertThat(controller.pausedPackage()).isEqualTo("com.example.chat")
        assertThat(service.switchedTo).containsExactly(TARGET_ID)
        val lines = traceFile().readLines()
        assertThat(lines.filter { it.contains("pause cause=number-field") }).hasSize(1)
        assertThat(lines.filter { it.contains("numberField switch=$TARGET_ID paused=true") })
            .hasSize(1)
        controller.cancel()
    }

    /**
     * The hide order: `onFinishInputView` pauses the take first
     * (`keyboard-dismissed`), then the digit-field bind arrives with a
     * different fieldId, switches, and does NOT pause a second time.
     */
    @Test
    fun `the hide order - finishInputView pauses first and the digit bind still switches away`() {
        service.onCreateInputView()
        service.onStartInputView(textField(fieldId = 1), false)
        try {
            controller.start { service.handleEvent(it) }
        } catch (_: Throwable) {
        }
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)

        service.onFinishInputView(true)
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)

        service.onStartInput(digitField(fieldId = 2), false)
        service.onStartInputView(digitField(fieldId = 2), false)
        idle()

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
        assertThat(controller.pausedPackage()).isEqualTo("com.example.chat")
        assertThat(service.switchedTo).containsExactly(TARGET_ID)
        assertThat(service.startCalls).isEqualTo(0)
        assertThat(service.lastEntryAction).isEqualTo(EntryAction.NONE)
        val lines = traceFile().readLines()
        assertThat(lines.filter { it.contains("pause cause=keyboard-dismissed") }).hasSize(1)
        assertThat(lines.filter { it.contains("pause cause=number-field") }).isEmpty()
        assertThat(lines.filter { it.contains("numberField switch=$TARGET_ID paused=false") })
            .hasSize(1)
        controller.cancel()
    }

    @Test
    fun `a text field does not switch and starts a fresh take`() {
        service.onCreateInputView()
        service.onStartInput(textField(), false)
        service.onStartInputView(textField(), false)
        service.onInputViewDrawn()
        idle()

        assertThat(service.switchedTo).isEmpty()
        assertThat(service.startCalls).isEqualTo(1)
        assertThat(service.lastEntryAction).isEqualTo(EntryAction.FRESH_START)
        assertThat(traceFile().readLines().filter { it.contains("dictation=allowed") }).isNotEmpty()
    }

    @Test
    fun `TYPE_NULL does not switch and dictates as before`() {
        service.onCreateInputView()
        service.onStartInput(nullField(), false)
        service.onStartInputView(nullField(), false)
        service.onInputViewDrawn()
        idle()

        assertThat(service.switchedTo).isEmpty()
        assertThat(service.startCalls).isEqualTo(1)
        assertThat(service.lastEntryAction).isEqualTo(EntryAction.FRESH_START)
    }

    @Test
    fun `a rebind storm on the same digit field switches exactly once`() {
        service.onCreateInputView()
        service.onStartInput(digitField(), false)
        service.onStartInput(digitField(), false)
        service.onStartInputView(digitField(), false)
        idle()

        assertThat(service.switchedTo).containsExactly(TARGET_ID)
    }
}
