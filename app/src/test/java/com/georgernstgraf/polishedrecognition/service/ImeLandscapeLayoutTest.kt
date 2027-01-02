package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.testing.CaptureThreadGuard
import com.georgernstgraf.polishedrecognition.ui.FlexRow
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #308 (Q1, owner decision): in landscape ALL NINE controls — the four
 * top-row controls (Workbench button, timer, language, LLM; plus the
 * conditional stage text) and the five bottom-row buttons — sit in ONE
 * `ui/FlexRow` with `flexWrap=false` ("as if flex-wrap had been removed",
 * the Workbench is the model). The transcript stays above it, unrelated.
 * `layout-land/ime_voice_input.xml` delivers the single row; the transcript
 * cap measures it ONCE (never 0/uncapped, never doubled).
 *
 * Pinned here: `@Config(qualifiers = "w892dp-h412dp-land")`, all nine view ids
 * resolvable, exactly one FlexRow with `flexWrap == false`, no divider id and
 * no `ime_row_buttons`, the one-line layout, and the one-row transcript cap.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w892dp-h412dp-land")
class ImeLandscapeLayoutTest {

    private object StubEditor : EditorPort {
        override fun textBefore(length: Int): CharSequence? = null
        override fun textAfter(length: Int): CharSequence? = null
        override fun commit(text: CharSequence) = Unit
        override fun deleteBefore(length: Int) = Unit
        override fun setComposing(text: CharSequence) = Unit
        override fun finishComposing() = Unit
        override fun selection(): EditorPort.Selection? = null
        override fun setSelection(start: Int, end: Int) = Unit
    }

    private class RecordingIme : PolishedVoiceInputIME() {
        override fun editorPort(): EditorPort = StubEditor
        override fun startIfPermitted() {}
        override fun insertResultText(text: String) {}
    }

    private lateinit var app: PolishedRecognitionApp
    private lateinit var service: RecordingIme
    private lateinit var rootView: View

    private val controller: VoiceSessionController
        get() = app.voiceSessionController

    private val nineIds = listOf(
        R.id.ime_workbench_button,
        R.id.ime_rec_timer,
        R.id.ime_language_spinner,
        R.id.ime_llm,
        R.id.ime_switch_button,
        R.id.ime_delete_word_button,
        R.id.ime_flush_button,
        R.id.ime_pause_resume_button,
        R.id.ime_send_button,
    )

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

    private fun field() = EditorInfo().apply {
        packageName = "com.example.chat"
        fieldId = 1
    }

    private fun pauseViaSnapshot(durationMs: Long = 4200) {
        sessionFile("session.pcm").writeBytes(ByteArray(320))
        sessionFile("session.meta").writeText(
            "{\"durationMs\":$durationMs,\"sessionId\":\"s1\"," +
                "\"pausePackage\":\"com.example.chat\"}"
        )
        assertThat(controller.restore()).isTrue()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
    }

    private fun inputView(): View {
        rootView = service.onCreateInputView()
        service.onStartInputView(field(), false)
        return rootView
    }

    private fun flexRows(view: View): List<FlexRow> {
        val found = mutableListOf<FlexRow>()
        fun walk(v: View) {
            if (v is FlexRow) found += v
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(view)
        return found
    }

    private fun descendantIds(view: View): Set<Int> {
        val ids = mutableSetOf<Int>()
        fun walk(v: View) {
            if (v.id != View.NO_ID) ids += v.id
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(view)
        return ids
    }

    @Test
    fun `all nine controls live in one non-wrapping FlexRow without dividers`() {
        val view = inputView()

        // All nine view ids (+ the conditional stage text) resolve.
        for (id in nineIds + R.id.ime_stage_text) {
            assertThat(view.findViewById<View>(id)).isNotNull()
        }

        // Exactly ONE FlexRow; it does not wrap; all nine controls are inside it.
        val rows = flexRows(view)
        assertThat(rows).hasSize(1)
        val row = rows.single()
        assertThat(row.id).isEqualTo(R.id.ime_row_top)
        assertThat(row.flexWrap).isFalse()
        assertThat(descendantIds(row)).containsAtLeastElementsIn(nineIds)

        // The portrait bottom row and both divider ids are gone.
        assertThat(view.findViewById<View>(R.id.ime_row_buttons)).isNull()
        val dividerId = view.resources.getIdentifier(
            "ime_quick_settings_divider", "id", view.context.packageName
        )
        assertThat(dividerId).isEqualTo(0)

        // The five buttons keep their 72-dp height and get fixed 48-dp widths
        // (FlexRow measures 0dp as 0, so no 0dp/weight in the single row).
        val density = app.resources.displayMetrics.density
        for (id in listOf(
            R.id.ime_switch_button,
            R.id.ime_delete_word_button,
            R.id.ime_flush_button,
            R.id.ime_pause_resume_button,
            R.id.ime_send_button,
        )) {
            val button = view.findViewById<View>(id)
            val lp = button.layoutParams
            assertThat(lp.width).isEqualTo((48 * density).toInt())
            assertThat(lp.height).isEqualTo((72 * density).toInt())
            val weight = (lp as? android.widget.LinearLayout.LayoutParams)?.weight ?: 0f
            assertThat(weight).isEqualTo(0f)
        }

        // The transcript stays above the one row.
        val root = view as ViewGroup
        val scroll = view.findViewById<View>(R.id.dictation_transcript_scroll)
        assertThat(root.indexOfChild(scroll))
            .isLessThan(root.indexOfChild(row))
    }

    @Test
    fun `the landscape row is one single line in state order`() {
        val view = inputView()
        layoutRoot(view)
        val row = view.findViewById<FlexRow>(R.id.ime_row_top)
        val visible = (0 until row.childCount).map { row.getChildAt(it) }
            .filter { it.visibility == View.VISIBLE }

        // IDLE: head (workbench + GONE stage), timer, language, LLM, five buttons.
        assertThat(visible.map { it.id }).containsExactly(
            R.id.ime_row_head,
            R.id.ime_rec_timer,
            R.id.ime_language_spinner,
            R.id.ime_llm,
            R.id.ime_switch_button,
            R.id.ime_delete_word_button,
            R.id.ime_flush_button,
            R.id.ime_pause_resume_button,
            R.id.ime_send_button,
        ).inOrder()

        // One line: every child is vertically centred on the same row centre.
        val centre = row.measuredHeight / 2
        for (child in visible) {
            val childCentre = child.top + child.measuredHeight / 2
            assertThat(kotlin.math.abs(childCentre - centre)).isAtMost(1)
        }
        // Space-between: last child ends at the right edge, no overlaps.
        assertThat(visible.last().right).isEqualTo(row.width)
        for (i in 1 until visible.size) {
            assertThat(visible[i].left).isAtLeast(visible[i - 1].right)
        }
    }

    @Test
    fun `the transcript cap in landscape measures the one row exactly once`() {
        val view = inputView()
        val row = view.findViewById<View>(R.id.ime_row_top)
        val scroll = view.findViewById<MaxHeightScrollView>(R.id.dictation_transcript_scroll)
        controller.transcriptEnabled = true
        pauseViaSnapshot()
        assertThat(scroll.visibility).isEqualTo(View.VISIBLE)

        val metrics = app.resources.displayMetrics
        val widthSpec = View.MeasureSpec.makeMeasureSpec(
            metrics.widthPixels - view.paddingLeft - view.paddingRight,
            View.MeasureSpec.EXACTLY,
        )
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        row.measure(widthSpec, heightSpec)
        val onceFixed = view.paddingTop + view.paddingBottom + row.measuredHeight
        val expected = ImeTranscriptHeightPolicy.maxHeight(metrics.heightPixels, onceFixed)

        assertThat(scroll.maxHeightPx).isEqualTo(expected)
        // Not uncapped (0 is the MaxHeightScrollView fallback) and not doubled.
        assertThat(scroll.maxHeightPx).isGreaterThan(0)
        val doubled = ImeTranscriptHeightPolicy.maxHeight(
            metrics.heightPixels,
            view.paddingTop + view.paddingBottom + row.measuredHeight * 2,
        )
        assertThat(scroll.maxHeightPx).isNotEqualTo(doubled)
    }

    private fun layoutRoot(root: View) {
        val metrics = app.resources.displayMetrics
        root.measure(
            View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST),
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }
}
