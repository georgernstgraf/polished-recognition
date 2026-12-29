package com.georgernstgraf.polishedrecognition.ui

import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.EvidenceRetention
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.pipeline.EvidenceLogs
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * #348: the Debugging screen — the moved evidence-retention slider (draft
 * only, store written by the Settings back-exit) and the read-only log
 * viewer (text files newest first, never audio, tail of large files, hint
 * while retention is off, selected row survives recreation, writes nothing).
 */
@RunWith(RobolectricTestRunner::class)
class DebuggingActivityTest {

    private lateinit var app: PolishedRecognitionApp
    private lateinit var store: SettingsStore

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("polished_recognition_settings", 0)

    private fun secretsPrefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences(SettingsStore.SECRETS_PREFS_NAME, 0)

    private fun promptsPrefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("polished_recognition_prompts", 0)

    private fun audioRoot(): File =
        File(app.getExternalFilesDir(null) ?: app.filesDir, "audio")

    private fun seedFile(relativePath: String, content: String): File {
        val target = File(audioRoot(), relativePath)
        target.parentFile?.mkdirs()
        target.writeText(content)
        return target
    }

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        store = app.settingsStore
        prefs().edit().clear().commit()
        secretsPrefs().edit().clear().commit()
        promptsPrefs().edit().clear().commit()
        SettingsDraft.clear()
        audioRoot().deleteRecursively()
    }

    @After
    fun tearDown() {
        prefs().edit().clear().commit()
        secretsPrefs().edit().clear().commit()
        promptsPrefs().edit().clear().commit()
        SettingsDraft.clear()
        audioRoot().deleteRecursively()
    }

    private fun launch(): DebuggingActivity =
        Robolectric.buildActivity(DebuggingActivity::class.java).setup().get()

    @Test
    fun `slider loads the persisted position and moving it writes only the draft`() {
        store.evidenceRetentionSeconds = 86_400L

        val activity = launch()
        val slider = activity.findViewById<SeekBar>(R.id.evidence_retention_slider)
        val label = activity.findViewById<TextView>(R.id.evidence_retention_label)
        assertThat(slider.max).isEqualTo(EvidenceRetention.MAX_POSITION)
        assertThat(slider.progress).isEqualTo(4)
        assertThat(label.text.toString()).isEqualTo("1 day")

        slider.progress = 6

        assertThat(SettingsDraft.evidenceRetentionPosition).isEqualTo(6)
        assertThat(store.evidenceRetentionSeconds).isEqualTo(86_400L)
        assertThat(label.text.toString()).isEqualTo(EvidenceRetention.labelFor(6))
    }

    @Test
    fun `moving the slider across the off boundary flips the viewer and back`() {
        // Cleared prefs: the debug default is 30 days (position 9, ON) with no stored key.
        seedFile("20261229-1600-bbbbbbbb/session.json", """{"session":"newer"}""")
        val activity = launch()
        val slider = activity.findViewById<SeekBar>(R.id.evidence_retention_slider)
        val list = activity.findViewById<LinearLayout>(R.id.debugging_log_list)
        val hint = activity.findViewById<TextView>(R.id.debugging_log_retention_off)
        val content = activity.findViewById<TextView>(R.id.debugging_log_content)
        val label = activity.findViewById<TextView>(R.id.evidence_retention_label)
        assertThat(list.childCount).isEqualTo(1)
        assertThat(hint.visibility).isEqualTo(View.GONE)
        val before = store.evidenceRetentionSeconds
        assertThat(prefs().contains("evidence_retention_seconds")).isFalse()

        slider.progress = 0

        assertThat(hint.visibility).isEqualTo(View.VISIBLE)
        assertThat(list.childCount).isEqualTo(0)
        assertThat(content.text.toString()).isEmpty()
        assertThat(label.text.toString()).isEqualTo("No retention")
        assertThat(SettingsDraft.evidenceRetentionPosition).isEqualTo(0)
        assertThat(store.evidenceRetentionSeconds).isEqualTo(before)
        assertThat(prefs().contains("evidence_retention_seconds")).isFalse()

        slider.progress = 9

        assertThat(hint.visibility).isEqualTo(View.GONE)
        assertThat(list.childCount).isEqualTo(1)
        assertThat((list.getChildAt(0) as TextView).text.toString())
            .isEqualTo("20261229-1600-bbbbbbbb/session.json")
        assertThat(content.text.toString()).isEmpty()
        assertThat(label.text.toString()).isEqualTo("1 month")
        assertThat(store.evidenceRetentionSeconds).isEqualTo(before)
        assertThat(prefs().contains("evidence_retention_seconds")).isFalse()
    }

    @Test
    fun `turning retention off and on again keeps the selected file shown`() {
        seedFile("20261229-1600-bbbbbbbb/session.json", """{"chosen":true}""")
        val activity = launch()
        val slider = activity.findViewById<SeekBar>(R.id.evidence_retention_slider)
        val list = activity.findViewById<LinearLayout>(R.id.debugging_log_list)
        val hint = activity.findViewById<TextView>(R.id.debugging_log_retention_off)
        val content = activity.findViewById<TextView>(R.id.debugging_log_content)
        val before = store.evidenceRetentionSeconds
        (list.getChildAt(0) as TextView).performClick()
        assertThat(content.text.toString()).isEqualTo("""{"chosen":true}""")

        slider.progress = 0

        assertThat(hint.visibility).isEqualTo(View.VISIBLE)
        assertThat(list.childCount).isEqualTo(0)
        assertThat(content.text.toString()).isEmpty()
        assertThat(activity.findViewById<TextView>(R.id.debugging_log_truncated).visibility)
            .isEqualTo(View.GONE)

        slider.progress = 9

        assertThat(hint.visibility).isEqualTo(View.GONE)
        assertThat(list.childCount).isEqualTo(1)
        assertThat(content.text.toString()).isEqualTo("""{"chosen":true}""")
        assertThat(store.evidenceRetentionSeconds).isEqualTo(before)
        assertThat(prefs().contains("evidence_retention_seconds")).isFalse()
    }

    @Test
    fun `a drag ending inside the on range rebuilds the list and keeps the selected file`() {
        seedFile("20261229-1600-bbbbbbbb/session.json", """{"chosen":true}""")
        val activity = launch()
        val slider = activity.findViewById<SeekBar>(R.id.evidence_retention_slider)
        val list = activity.findViewById<LinearLayout>(R.id.debugging_log_list)
        val content = activity.findViewById<TextView>(R.id.debugging_log_content)
        (list.getChildAt(0) as TextView).performClick()
        assertThat(content.text.toString()).isEqualTo("""{"chosen":true}""")
        // A session that lands AFTER the launch is picked up only by a rebuild.
        seedFile("20261229-1700-cccccccc/session.json", """{"seeded":"after"}""")
        assertThat(list.childCount).isEqualTo(1)

        slider.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
        )
        slider.layout(0, 0, slider.measuredWidth, slider.measuredHeight)
        fun xFor(progress: Int): Float {
            val available = (slider.width - slider.paddingLeft - slider.paddingRight).toFloat()
            return slider.paddingLeft + available * progress / slider.max
        }
        fun touch(action: Int, x: Float, time: Long) {
            val event = MotionEvent.obtain(time, time, action, x, 50f, 0)
            slider.dispatchTouchEvent(event)
            event.recycle()
        }
        val t0 = 1_000L
        touch(MotionEvent.ACTION_DOWN, xFor(9), t0)
        touch(MotionEvent.ACTION_MOVE, xFor(13), t0 + 50)
        touch(MotionEvent.ACTION_UP, xFor(13), t0 + 100)

        assertThat(slider.progress).isGreaterThan(0)
        assertThat(list.childCount).isEqualTo(2)
        val rows = (0 until list.childCount).map { (list.getChildAt(it) as TextView).text.toString() }
        assertThat(rows).contains("20261229-1700-cccccccc/session.json")
        assertThat(rows).contains("20261229-1600-bbbbbbbb/session.json")
        assertThat(content.text.toString()).isEqualTo("""{"chosen":true}""")
        assertThat(store.evidenceRetentionSeconds).isEqualTo(2_592_000L)
        assertThat(prefs().contains("evidence_retention_seconds")).isFalse()
    }

    @Test
    fun `cleared prefs show the debug default position 9 (1 month)`() {
        val activity = launch()
        val slider = activity.findViewById<SeekBar>(R.id.evidence_retention_slider)
        val label = activity.findViewById<TextView>(R.id.evidence_retention_label)
        assertThat(slider.progress).isEqualTo(9)
        assertThat(label.text.toString()).isEqualTo("1 month")
    }

    @Test
    fun `retention off shows the hint, no rows, and the viewer writes nothing`() {
        seedFile("20261229-1415-aaaaaaaa/session.json", """{"leftover":true}""")
        SettingsDraft.evidenceRetentionPosition = 0
        val before = store.evidenceRetentionSeconds

        val activity = launch()

        assertThat(activity.findViewById<TextView>(R.id.debugging_log_retention_off).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(activity.findViewById<LinearLayout>(R.id.debugging_log_list).childCount).isEqualTo(0)
        assertThat(activity.findViewById<TextView>(R.id.debugging_log_empty).visibility)
            .isEqualTo(View.GONE)
        assertThat(store.evidenceRetentionSeconds).isEqualTo(before)
        assertThat(prefs().contains("evidence_retention_seconds")).isFalse()
    }

    @Test
    fun `retention on lists text files newest first and tapping shows the file`() {
        store.evidenceRetentionSeconds = 86_400L
        seedFile("20261229-1415-aaaaaaaa/session.json", """{"session":"older"}""")
        seedFile("20261229-1600-bbbbbbbb/session.json", """{"session":"newer"}""")
        seedFile("20261229-1600-bbbbbbbb/uploads/upload_000001.wav", "RIFF")

        val activity = launch()
        val list = activity.findViewById<LinearLayout>(R.id.debugging_log_list)
        assertThat(list.childCount).isEqualTo(2)
        val first = list.getChildAt(0) as TextView
        val second = list.getChildAt(1) as TextView
        assertThat(first.text.toString()).isEqualTo("20261229-1600-bbbbbbbb/session.json")
        assertThat(second.text.toString()).isEqualTo("20261229-1415-aaaaaaaa/session.json")
        val rowTexts = (0 until list.childCount).map { (list.getChildAt(it) as TextView).text.toString() }
        assertThat(rowTexts.none { it.endsWith(".wav") }).isTrue()

        val content = activity.findViewById<TextView>(R.id.debugging_log_content)
        assertThat(content.text.toString()).isEmpty()

        first.performClick()

        assertThat(content.text.toString()).isEqualTo("""{"session":"newer"}""")
        assertThat(activity.findViewById<TextView>(R.id.debugging_log_truncated).visibility)
            .isEqualTo(View.GONE)
    }

    @Test
    fun `a large file shows its end and the truncated hint`() {
        store.evidenceRetentionSeconds = 86_400L
        val big = "HEAD-MARKER-" + "x".repeat(EvidenceLogs.MAX_TAIL_BYTES + 100) + "TAIL-MARKER"
        seedFile("20261229-1600-bbbbbbbb/session.json", big)

        val activity = launch()
        (activity.findViewById<LinearLayout>(R.id.debugging_log_list).getChildAt(0) as TextView)
            .performClick()

        val content = activity.findViewById<TextView>(R.id.debugging_log_content)
        assertThat(content.text.toString()).endsWith("TAIL-MARKER")
        assertThat(content.text.toString()).doesNotContain("HEAD-MARKER")
        assertThat(activity.findViewById<TextView>(R.id.debugging_log_truncated).visibility)
            .isEqualTo(View.VISIBLE)
    }

    @Test
    fun `the selected file survives a recreation`() {
        store.evidenceRetentionSeconds = 86_400L
        seedFile("20261229-1600-bbbbbbbb/session.json", """{"chosen":true}""")

        val controller = Robolectric.buildActivity(DebuggingActivity::class.java).setup()
        val activity = controller.get()
        (activity.findViewById<LinearLayout>(R.id.debugging_log_list).getChildAt(0) as TextView)
            .performClick()
        assertThat(activity.findViewById<TextView>(R.id.debugging_log_content).text.toString())
            .isEqualTo("""{"chosen":true}""")

        val saved = Bundle()
        controller.pause().stop()
        controller.saveInstanceState(saved)
        controller.destroy()

        val reborn = Robolectric.buildActivity(DebuggingActivity::class.java)
        val recreated = reborn.create(saved).get()
        reborn.start().restoreInstanceState(saved).postCreate(saved).resume().visible()

        assertThat(recreated.findViewById<TextView>(R.id.debugging_log_content).text.toString())
            .isEqualTo("""{"chosen":true}""")
    }

    @Test
    fun `retention on with an empty root shows the empty hint and no rows`() {
        store.evidenceRetentionSeconds = 86_400L

        val activity = launch()

        assertThat(activity.findViewById<TextView>(R.id.debugging_log_empty).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(activity.findViewById<LinearLayout>(R.id.debugging_log_list).childCount).isEqualTo(0)
        assertThat(activity.findViewById<TextView>(R.id.debugging_log_retention_off).visibility)
            .isEqualTo(View.GONE)
    }

    @Test
    fun `evidence slider lives in activity_debugging and not in activity_advanced`() {
        val debugging = layoutFile("activity_debugging.xml").readText()
        val advanced = layoutFile("activity_advanced.xml").readText()

        assertThat(debugging).contains("@+id/evidence_retention_slider")
        assertThat(debugging).contains("@+id/evidence_retention_label")
        assertThat(advanced).doesNotContain("evidence_retention_slider")
        assertThat(advanced).doesNotContain("evidence_retention_label")
    }

    private fun layoutFile(name: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/layout").isDirectory) {
                return File(dir, "src/main/res/layout/$name")
            }
            dir = dir.parentFile
        }
        throw AssertionError("cannot locate app/src/main/res/layout")
    }
}
