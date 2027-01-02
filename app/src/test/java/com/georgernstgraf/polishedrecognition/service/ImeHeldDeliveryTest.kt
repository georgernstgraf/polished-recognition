package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.content.ClipboardManager
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.TestPolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.service.RotationGate.FieldId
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
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #207: a send whose field was unreadable (`outcome=UNREADABLE`) HOLDS its
 * result — the device defect (2026-11-25) was two such sends whose resume
 * taps cleared the hold with no evidence the text ever arrived anywhere. The
 * lifecycle pinned here:
 *
 * - the hold never drops the text silently — a readable moment delivers it
 *   (the resume tap, the next bind of the ORIGIN field) or salvages it to
 *   the clipboard with a toast naming where the text is;
 * - a bind of a DIFFERENT field salvages instead of blind-inserting (#192:
 *   a field the user has repurposed is not auto-written);
 * - an unreadable bind keeps the hold, and the teardown salvages it;
 * - #277: a held result never closes the keyboard — the next readable moment
 *   must still come, and the hold's message is shown (an Android system toast
 *   since #333; the #277 condition stays unchanged).
 */
@RunWith(RobolectricTestRunner::class)
class ImeHeldDeliveryTest {

    /**
     * Readability is the seam: a Robolectric service never goes through
     * `doStartInput`, so `fieldReadable()` is overridden instead of relying
     * on a shadow `InputConnection`.
     */
    private class HeldIme : PolishedVoiceInputIME() {
        val inserted = mutableListOf<String>()
        var readable = false
        var startCalls = 0
        var hideCalls = 0

        /** Robolectric: `super.onDestroy()` may run exactly once (SoftInputWindow). */
        var destroyed = false

        override fun onDestroy() {
            if (destroyed) return
            destroyed = true
            super.onDestroy()
        }

        override fun fieldReadable(): Boolean = readable

        override fun requestHideSelf(flags: Int) {
            hideCalls++
        }

        override fun insertResultText(text: String) {
            inserted += text
        }

        override fun startIfPermitted() {
            startCalls++
        }
    }

    private lateinit var app: PolishedRecognitionApp
    private lateinit var service: HeldIme

    private val controller: VoiceSessionController
        get() = app.voiceSessionController

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        service = Robolectric.buildService(HeldIme::class.java).create().get()
        ShadowToast.reset()
        Toasts.cancelAll()
    }

    @After
    fun tearDown() {
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        service.onDestroy()
        CaptureThreadGuard.restoreAndFail()
    }

    private fun completed(text: String) = VoiceSessionController.Event.Completed(
        result = Result.success(text)
    )

    private fun field(fieldId: Int) = EditorInfo().apply {
        packageName = "com.example.chat"
        this.fieldId = fieldId
    }

    private fun clipboardText(): String? {
        val clip = app.getSystemService(ClipboardManager::class.java).primaryClip ?: return null
        return clip.getItemAt(0).text?.toString()
    }

    /**
     * #375: a held delivery (`inserted == false`, the field was unreadable)
     * still counts as a clean live delivery — STT and polish succeeded, so the
     * healer wakes.
     */
    @Test
    fun `a held delivery still wakes the healer (#375)`() {
        val testApp = app as TestPolishedRecognitionApp
        app.imeSessionField = FieldId("com.example.chat", 1)
        service.readable = false
        testApp.clearWakeTriggers()

        service.handleCompletedSuccess("Hallo Welt", completed("Hallo Welt"))

        assertThat(service.inserted).isEmpty()
        assertThat(testApp.wakeTriggers).contains("ime-delivered")
    }

    /**
     * The device case: the send ran with the field unreadable — the exact
     * path where `commitWithSpacing` used to no-op silently. The result is
     * held and the user is TOLD.
     */
    private fun holdViaUnreadableSend() {
        app.imeSessionField = FieldId("com.example.chat", 1)
        service.readable = false
        service.handleCompletedSuccess("Hallo.", completed("Hallo."))
    }

    @Test
    fun `an unreadable send holds the result and says so`() {
        holdViaUnreadableSend()

        assertThat(service.inserted).isEmpty()
        assertThat(clipboardText()).isNull()
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo(app.getString(R.string.ime_delivery_pending))
        // #277: nothing was delivered, so nothing may close the keyboard —
        // the next readable moment (a bind, the new-take tap) has to come.
        assertThat(service.hideCalls).isEqualTo(0)
    }

    @Test
    fun `a held result is delivered when the user taps resume on the no-take bar`() {
        holdViaUnreadableSend()
        val view = service.onCreateInputView()
        service.onStartInputView(field(1), false)

        service.readable = true
        view.findViewById<ImageButton>(R.id.ime_pause_resume_button).performClick()

        assertThat(service.inserted).containsExactly("Hallo.")
        // The fresh take still starts — the delivery does not eat the tap.
        assertThat(service.startCalls).isEqualTo(1)
    }

    @Test
    fun `a held result is delivered at the next bind of the same field`() {
        holdViaUnreadableSend()

        service.readable = true
        service.onStartInputView(field(1), false)

        assertThat(service.inserted).containsExactly("Hallo.")
        assertThat(clipboardText()).isNull()
    }

    /**
     * #192: the user has since bound a different field — the hold must not
     * write into it. The clipboard salvage names where the text is.
     */
    @Test
    fun `a held result is salvaged at a bind of a different field`() {
        holdViaUnreadableSend()
        ShadowToast.reset()
        Toasts.cancelAll()

        service.readable = true
        service.onStartInputView(field(2), false)

        assertThat(service.inserted).isEmpty()
        assertThat(clipboardText()).isEqualTo("Hallo.")
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo(app.getString(R.string.ime_delivery_salvaged))
    }

    /**
     * #296: the controller has already wrapped the event text at the delivery
     * boundary — the IME hold must pass it through byte-identically, never
     * wrap a second time.
     */
    @Test
    fun `a held result is delivered byte-identical without a second wrap`() {
        val wrapped = "erste Zeile\nzweite Zeile\n\ndritte Zeile"
        app.imeSessionField = FieldId("com.example.chat", 1)
        service.readable = false
        service.handleCompletedSuccess(wrapped, completed(wrapped))

        service.readable = true
        service.onStartInputView(field(1), false)

        assertThat(service.inserted).containsExactly(wrapped)
    }

    @Test
    fun `a held result is salvaged when the instance is torn down`() {
        holdViaUnreadableSend()
        ShadowToast.reset()
        Toasts.cancelAll()

        service.onDestroy()

        assertThat(service.inserted).isEmpty()
        assertThat(clipboardText()).isEqualTo("Hallo.")
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo(app.getString(R.string.ime_delivery_salvaged))
    }

    /** A second unreadable send never orphans the first hold out of order. */
    @Test
    fun `a second unreadable send salvages the older hold first`() {
        holdViaUnreadableSend()
        ShadowToast.reset()
        Toasts.cancelAll()
        service.readable = false
        service.handleCompletedSuccess("Zweiter.", completed("Zweiter."))

        assertThat(clipboardText()).isEqualTo("Hallo.")
        // The NEWEST toast is hold 2's pending line — the superseded salvage
        // ("Hallo. is in the clipboard") was shown before it, never after.
        // (No exact count: the #207 reshow chain of a pending toast re-shows
        // its own instance on a scheduler timer, which is display churn, not
        // a distinct message.)
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo(app.getString(R.string.ime_delivery_pending))
    }

    /**
     * A readable send still inserts immediately — the #174 regression pin —
     * and holds nothing. #277: it is also the one case that CLOSES the
     * keyboard, because there is no message to keep it up for.
     */
    @Test
    fun `a readable send inserts immediately and holds nothing`() {
        app.imeSessionField = FieldId("com.example.chat", 1)
        service.readable = true
        service.handleCompletedSuccess("Hallo.", completed("Hallo."))

        assertThat(service.inserted).containsExactly("Hallo.")
        assertThat(Toasts.pendingTexts()).isEmpty()
        assertThat(service.hideCalls).isEqualTo(1)
    }
}
