package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import android.widget.ScrollView
import android.widget.TextView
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
import java.io.File
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #229: the dictation transcript — the take's text grows in the keyboard bar
 * while it is transcribed, and the target field stays untouched. The
 * transcript REFLECTS the take, it never delivers it: only Send commits.
 *
 * Pinned here: the display-tick routing into the view (with NO composing
 * write anywhere — Send is the only commit), the visibility matrix
 * (RECORDING/PAUSED/IDLE/PROCESSING), the kill switch, the shared-session
 * gate (a keyboard-less `startShared()` caller gets no transcript) and the
 * `<pending>` markers staying visible.
 *
 * The states are REAL controller states (`applyUiState` reads
 * `controller.state`, so a synthetic event cannot paint them): the paused
 * take comes through the process-death snapshot ([VoiceSessionController.restore]
 * — the `ImePauseEntryTest`/`ImeFlushTimerTest` seam), the live take through
 * its resume tap, PROCESSING through `stopAndTranscribe` (whose pipeline job
 * is parked on Robolectric's un-pumped main looper).
 */
@RunWith(RobolectricTestRunner::class)
class ImeTranscriptTest {

    /**
     * A minimal editable model: a text buffer with one composing region —
     * `setComposing` REPLACES it. Counts the composing writes so the tests
     * can prove nothing writes the composing region any more (Send is the
     * only commit, #231).
     */
    private class CountingEditor : EditorPort {
        val buffer = StringBuilder()
        private var compStart = -1
        private var compEnd = -1
        private var cursor = 0
        var composingWrites = 0

        override fun textBefore(length: Int): CharSequence? =
            buffer.substring(maxOf(0, cursor - length), cursor)

        override fun textAfter(length: Int): CharSequence? =
            buffer.substring(cursor, minOf(buffer.length, cursor + length))

        override fun commit(text: CharSequence) {
            compStart = -1
            compEnd = -1
            buffer.insert(cursor, text)
            cursor += text.length
        }

        override fun deleteBefore(length: Int) {
            val start = maxOf(0, cursor - length)
            buffer.delete(start, cursor)
            cursor = start
            compStart = -1
            compEnd = -1
        }

        override fun setComposing(text: CharSequence) {
            composingWrites++
            if (compStart >= 0) {
                buffer.delete(compStart, compEnd)
                cursor = compStart
            }
            compStart = cursor
            buffer.insert(cursor, text)
            cursor += text.length
            compEnd = cursor
        }

        override fun finishComposing() {
            compStart = -1
            compEnd = -1
        }

        override fun selection(): EditorPort.Selection? = null

        override fun setSelection(start: Int, end: Int) {
            cursor = end
        }
    }

    /** The start path is counted, not executed (`ImePauseEntryTest` pattern). */
    private class RecordingIme : PolishedVoiceInputIME() {
        var startCalls = 0
        val editor = CountingEditor()

        override fun editorPort(): EditorPort = editor

        override fun startIfPermitted() {
            startCalls++
        }

        override fun insertResultText(text: String) {
        }
    }

    private lateinit var app: PolishedRecognitionApp
    private lateinit var service: RecordingIme
    private lateinit var rootView: View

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
        service = Robolectric.buildService(RecordingIme::class.java).create().get()
    }

    @After
    fun tearDown() {
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        service.onDestroy()
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        CaptureThreadGuard.restoreAndFail()
    }

    private fun sessionFile(name: String) = File(app.cacheDir, name)

    private fun field(fieldId: Int = 1) = EditorInfo().apply {
        packageName = "com.example.chat"
        this.fieldId = fieldId
    }

    /** Puts the controller into a real PAUSED take with buffered audio. */
    private fun pauseViaSnapshot(durationMs: Long = 4200) {
        sessionFile("session.pcm").writeBytes(ByteArray(320))
        sessionFile("session.meta").writeText(
            "{\"durationMs\":$durationMs,\"sessionId\":\"s1\"," +
                "\"pausePackage\":\"com.example.chat\"}"
        )
        assertThat(controller.restore()).isTrue()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
    }

    private fun transcriptView(): TextView {
        rootView = service.onCreateInputView()
        return rootView.findViewById(R.id.dictation_transcript)
    }

    /**
     * A live take of THIS keyboard with the session gate open: the gate is the
     * session-start flag (#230: `transcriptEnabled`), the restored snapshot,
     * then the resume tap (real RECORDING). Returns the transcript view
     * (VISIBLE).
     */
    private fun liveTake(): TextView {
        val view = transcriptView()
        service.onStartInputView(field(), false)
        controller.transcriptEnabled = true
        pauseViaSnapshot()
        rootView.findViewById<ImageButton>(R.id.ime_pause_resume_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        assertThat(view.visibility).isEqualTo(View.VISIBLE)
        return view
    }

    private fun tick(view: TextView, text: String, markers: Int = 0) {
        service.handleEvent(VoiceSessionController.Event.DisplayChanged(text, markers))
    }

    // ------------------------------------------------- #232: top, cap, scroll

    @Test
    fun `the transcript sits at the top of the bar - above the config and action rows`() {
        transcriptView()
        val root = rootView as android.view.ViewGroup
        val scroll = rootView.findViewById<ScrollView>(R.id.dictation_transcript_scroll)
        val configRow = rootView.findViewById<View>(R.id.ime_row_top)
        val actionRow = rootView.findViewById<View>(R.id.ime_row_buttons)

        assertThat(root.indexOfChild(scroll))
            .isLessThan(root.indexOfChild(configRow))
        assertThat(root.indexOfChild(configRow))
            .isLessThan(root.indexOfChild(actionRow))
    }

    @Test
    fun `the transcript grows at most to half of the remaining screen space`() {
        val scroll = liveTakeScroll()

        // The cap measures the fixed rows on demand, so it is armed right at
        // the visibility flip — no layout pass needed. (Robolectric's legacy
        // text measuring returns a constant height for every text, so the
        // SCROLLING clamp itself is pinned in MaxHeightScrollViewTest with a
        // synthetic child; here the pin is the arithmetic.)
        val configRow = rootView.findViewById<View>(R.id.ime_row_top)
        val actionRow = rootView.findViewById<View>(R.id.ime_row_buttons)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(
            app.resources.displayMetrics.widthPixels -
                rootView.paddingLeft - rootView.paddingRight,
            View.MeasureSpec.EXACTLY
        )
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        configRow.measure(widthSpec, heightSpec)
        actionRow.measure(widthSpec, heightSpec)
        val expectedCap = ImeTranscriptHeightPolicy.maxHeight(
            app.resources.displayMetrics.heightPixels,
            rootView.paddingTop + rootView.paddingBottom +
                configRow.measuredHeight + actionRow.measuredHeight,
        )
        assertThat(scroll.maxHeightPx).isEqualTo(expectedCap)
        assertThat(expectedCap).isGreaterThan(0)
    }

    @Test
    fun `shown bubbles are a fixed row - the column caps at half the rest and shrinks the transcript cap`() {
        val scroll = liveTakeScroll()
        val root = rootView
        val configRow = root.findViewById<View>(R.id.ime_row_top)
        val actionRow = root.findViewById<View>(R.id.ime_row_buttons)
        val metrics = app.resources.displayMetrics
        val widthSpec = View.MeasureSpec.makeMeasureSpec(
            metrics.widthPixels - root.paddingLeft - root.paddingRight,
            View.MeasureSpec.EXACTLY,
        )
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        configRow.measure(widthSpec, heightSpec)
        actionRow.measure(widthSpec, heightSpec)
        val fixedRows = root.paddingTop + root.paddingBottom +
            configRow.measuredHeight + actionRow.measuredHeight

        // Baseline without bubbles: transcript cap = half of the remaining space.
        val baselineCap = ImeTranscriptHeightPolicy.maxHeight(metrics.heightPixels, fixedRows)
        assertThat(scroll.maxHeightPx).isEqualTo(baselineCap)
        assertThat(baselineCap).isGreaterThan(0)

        // A pending bubble makes the IME host visible: the column itself is
        // capped at half of the remaining space and measured as a fixed row.
        Toasts.show(service, "A persistent bubble")
        val host = (root as android.view.ViewGroup).getChildAt(0) as MaxHeightScrollView
        assertThat(host.visibility).isEqualTo(View.VISIBLE)
        assertThat(host.maxHeightPx).isEqualTo(baselineCap)
        val measuredBubbleHeight = host.measuredHeight
        assertThat(measuredBubbleHeight).isGreaterThan(0)
        assertThat(measuredBubbleHeight).isAtMost(baselineCap)

        // Transcript cap = (display height - fixed rows - measured bubble height) / 2.
        val expectedTranscriptCap = ImeTranscriptHeightPolicy.maxHeight(
            metrics.heightPixels, fixedRows + measuredBubbleHeight
        )
        assertThat(scroll.maxHeightPx).isEqualTo(expectedTranscriptCap)
        assertThat(expectedTranscriptCap).isLessThan(baselineCap)
    }

    @Test
    fun `a growing take keeps the newest tail in view`() {
        val scroll = liveTakeScroll()
        val text = rootView.findViewById<TextView>(R.id.dictation_transcript)

        // Lay the bar out once (short take), then grow it beyond the cap.
        // The layout-change listener on the transcript fires during the
        // layout pass of the growth and scrolls to the new end. (Robolectric's
        // legacy text measuring cannot represent a tall text — every text
        // measures the same — so the growth is driven through the
        // TextView's own minHeight, which onMeasure honours.)
        rootView.measure(
            View.MeasureSpec.makeMeasureSpec(
                app.resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY
            ),
            View.MeasureSpec.makeMeasureSpec(
                app.resources.displayMetrics.heightPixels, View.MeasureSpec.AT_MOST
            ),
        )
        rootView.layout(0, 0, rootView.measuredWidth, rootView.measuredHeight)
        assertThat(scroll.scrollY).isEqualTo(0)

        text.setMinHeight(300)
        rootView.measure(
            View.MeasureSpec.makeMeasureSpec(
                app.resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY
            ),
            View.MeasureSpec.makeMeasureSpec(
                app.resources.displayMetrics.heightPixels, View.MeasureSpec.AT_MOST
            ),
        )
        rootView.layout(0, 0, rootView.measuredWidth, rootView.measuredHeight)

        assertThat(scroll.scrollY).isGreaterThan(0)
    }

    private fun liveTakeScroll(): MaxHeightScrollView {
        liveTake()
        return rootView.findViewById(R.id.dictation_transcript_scroll)
    }

    // ------------------------------------------------------------- routing

    @Test
    fun `a display tick fills the transcript view without a composing write`() {
        val view = liveTake()

        tick(view, "hallo")
        assertThat(view.text.toString()).isEqualTo("hallo")
        // The composing region is NEVER written — the Mitschrift is display
        // only, Send is the only commit (#231).
        assertThat(service.editor.composingWrites).isEqualTo(0)

        tick(view, "hallo welt")
        assertThat(view.text.toString()).isEqualTo("hallo welt")
        assertThat(service.editor.composingWrites).isEqualTo(0)
    }

    @Test
    fun `a pending marker stays visible in the transcript`() {
        val view = liveTake()

        tick(view, "hallo <pending> welt", markers = 1)

        assertThat(view.text.toString()).isEqualTo("hallo <pending> welt")
    }

    @Test
    fun `a seam marker tick shows in the transcript without a composing write`() {
        val view = liveTake()

        tick(view, "eins ⌁1 zwei")

        assertThat(view.text.toString()).isEqualTo("eins ⌁1 zwei")
        assertThat(service.editor.composingWrites).isEqualTo(0)
    }

    // ---------------------------------------------------------- visibility

    @Test
    fun `the transcript follows the visibility matrix of the take`() {
        val view = transcriptView()
        service.onStartInputView(field(), false)

        // IDLE (no take): hidden.
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.IDLE)
        assertThat(view.visibility).isEqualTo(View.GONE)

        // PAUSED (a parked take): visible.
        controller.transcriptEnabled = true
        pauseViaSnapshot()
        assertThat(view.visibility).isEqualTo(View.VISIBLE)

        // RECORDING (the same take resumed): visible.
        rootView.findViewById<ImageButton>(R.id.ime_pause_resume_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        assertThat(view.visibility).isEqualTo(View.VISIBLE)

        // PROCESSING (the take is being delivered): hidden.
        controller.stopAndTranscribe("com.example.chat")
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PROCESSING)
        assertThat(view.visibility).isEqualTo(View.GONE)
    }

    @Test
    fun `hiding the transcript clears it - a fresh take never shows the old text`() {
        val view = liveTake()
        tick(view, "hallo")
        assertThat(view.text.toString()).isEqualTo("hallo")

        controller.pause("com.example.chat")
        assertThat(view.visibility).isEqualTo(View.VISIBLE)

        // Send → PROCESSING/IDLE: the transcript leaves with the take.
        controller.stopAndTranscribe("com.example.chat")
        assertThat(view.visibility).isEqualTo(View.GONE)
        assertThat(view.text.toString()).isEmpty()
    }

    @Test
    fun `a display tick outside a live take writes nothing`() {
        val view = transcriptView()
        service.onStartInputView(field(), false)
        // IDLE — the send-completed state. A late tick (drain tail, replay)
        // must not fill the hidden view.
        tick(view, "hallo")

        assertThat(view.text.toString()).isEmpty()
        assertThat(view.visibility).isEqualTo(View.GONE)
    }

    // -------------------------------------------------------- flush (#232)

    @Test
    fun `the trash empties the transcript immediately - a fresh take starts blank`() {
        val view = liveTake()
        tick(view, "hallo welt")
        assertThat(view.text.toString()).isEqualTo("hallo welt")

        // Flush during the recording (#228 seam: the explicit repaint):
        // the take restarts, so the discarded text must leave the screen
        // IMMEDIATELY — a user action beats the render throttle. The take
        // keeps RECORDING and the transcript stays VISIBLE, but blank; the
        // next fresh-session tick refills it.
        rootView.findViewById<ImageButton>(R.id.ime_flush_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        assertThat(view.visibility).isEqualTo(View.VISIBLE)
        assertThat(view.text.toString()).isEmpty()
    }

    // ---------------------------------------------------------- kill switch

    @Test
    fun `the kill switch off keeps the transcript gone - the timer only`() {
        val view = transcriptView()
        app.settingsStore.imeTranscript = false
        service.onStartInputView(field(), false)
        // The session-start gate as beginRecording computes it from the off
        // switch (#230: read once per session).
        controller.transcriptEnabled = false
        pauseViaSnapshot()
        rootView.findViewById<ImageButton>(R.id.ime_pause_resume_button).performClick()

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        assertThat(view.visibility).isEqualTo(View.GONE)

        tick(view, "hallo")
        assertThat(view.text.toString()).isEmpty()

        controller.pause("com.example.chat")
        assertThat(view.visibility).isEqualTo(View.GONE)
    }

    // ------------------------------------------------- #230: the default world

    /**
     * #231 pin: the composing preview machinery is REMOVED (Send is the only
     * commit) while the Mitschrift (`ime_transcript`, default ON) still grows
     * — the transcript gate is the standalone `transcriptEnabled`. No
     * composing write ever happens.
     */
    @Test
    fun `the transcript survives the removed field preview`() {
        assertThat(app.settingsStore.imeTranscript).isTrue()
        val view = transcriptView()
        service.onStartInputView(field(), false)
        // The session-start gate as beginRecording sets it: transcript ON.
        controller.transcriptEnabled = true
        pauseViaSnapshot()
        rootView.findViewById<ImageButton>(R.id.ime_pause_resume_button).performClick()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        assertThat(view.visibility).isEqualTo(View.VISIBLE)

        tick(view, "hallo")
        assertThat(view.text.toString()).isEqualTo("hallo")
        // The composing region is never written: Send is the only commit.
        assertThat(service.editor.composingWrites).isEqualTo(0)
    }

    // ----------------------------------------------------------- shared gate

    @Test
    fun `a shared session (startShared) shows no transcript`() {
        val view = transcriptView()
        service.onStartInputView(field(), false)
        // Exactly what beginRecording(shared = true) produces at session
        // start: the transcript gate is closed for a keyboard-less caller
        // (#82) — `transcriptEnabled` stays false (#230).
        controller.transcriptEnabled = false
        pauseViaSnapshot()
        rootView.findViewById<ImageButton>(R.id.ime_pause_resume_button).performClick()

        assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
        assertThat(view.visibility).isEqualTo(View.GONE)

        tick(view, "hallo")
        assertThat(view.text.toString()).isEmpty()
    }
}
