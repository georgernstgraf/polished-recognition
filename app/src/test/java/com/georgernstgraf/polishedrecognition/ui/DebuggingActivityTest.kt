package com.georgernstgraf.polishedrecognition.ui

import android.content.Intent
import android.os.Looper
import android.provider.DocumentsContract
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.HorizontalScrollView
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.EvidenceRetention
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttLatencyProfile
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.georgernstgraf.polishedrecognition.pipeline.LearnedSttShape
import com.georgernstgraf.polishedrecognition.pipeline.LogTimeline
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOrchestrator
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOutcome
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestResult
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * #348/#360/#362: the Debugging screen — the moved evidence-retention slider
 * (draft only, store written by the Settings back-exit), the aggregated log
 * lines (newest first, read in the background on every open, independent of
 * retention, read-only) and the explorer slot under the slider (#362: the
 * file-manager button when the session-folder directory link resolves, the
 * folder path text as fallback, and the retention-off hint while retention is
 * off — the slot states are mutually exclusive; the resolution is driven
 * through [DebuggingActivity.testDirectoryResolvable]).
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

    private fun logRoot(): File =
        File(app.getExternalFilesDir(null) ?: app.filesDir, "logs")

    private fun seedLog(name: String, content: String, mtimeMs: Long? = null): File {
        logRoot().mkdirs()
        val file = File(logRoot(), name)
        file.writeText(content)
        if (mtimeMs != null) file.setLastModified(mtimeMs)
        return file
    }

    /** The three preference files as they sit on disk (null = the file does not exist). */
    private fun prefFiles(): Map<String, String?> {
        val dir = File(app.dataDir, "shared_prefs")
        return listOf(
            SettingsStore.SETTINGS_PREFS_NAME,
            SettingsStore.SECRETS_PREFS_NAME,
            "polished_recognition_prompts"
        ).associateWith { name ->
            File(dir, "$name.xml").takeIf { it.isFile }?.readText()
        }
    }

    /** #362: the directory intent the slot builder produces for the session folder. */
    private fun sessionFilesIntent(): Intent = Intent(Intent.ACTION_VIEW).setDataAndType(
        DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:Android/data/${app.packageName}/files/audio"
        ),
        "vnd.android.document/directory"
    )

    @Before
    fun setUp() {
        Toasts.cancelAll()
        DebuggingActivity.testDirectoryResolvable = null
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        store = app.settingsStore
        prefs().edit().clear().commit()
        secretsPrefs().edit().clear().commit()
        promptsPrefs().edit().clear().commit()
        SettingsDraft.clear()
        audioRoot().deleteRecursively()
        logRoot().deleteRecursively()
    }

    @After
    fun tearDown() {
        DebuggingActivity.testDirectoryResolvable = null
        prefs().edit().clear().commit()
        secretsPrefs().edit().clear().commit()
        promptsPrefs().edit().clear().commit()
        SettingsDraft.clear()
        audioRoot().deleteRecursively()
        logRoot().deleteRecursively()
    }

    private fun launch(): DebuggingActivity =
        Robolectric.buildActivity(DebuggingActivity::class.java).setup().get()

    /** Pumps the main looper until the background log read rendered its result. */
    private fun awaitLogLoad(activity: DebuggingActivity) {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            val note = activity.findViewById<TextView>(R.id.debugging_log_note)
            if (note.text.toString() != activity.getString(R.string.debugging_log_loading)) return
            Thread.sleep(5)
        }
        throw AssertionError("log lines did not finish loading")
    }

    private data class LogRow(val time: String, val stream: String, val text: String)

    private fun logRows(activity: DebuggingActivity): List<LogRow> {
        val list = activity.findViewById<ListView>(R.id.debugging_log_lines)
        val adapter = list.adapter
        return (0 until adapter.count).map { i ->
            val view = adapter.getView(i, null, list)
            LogRow(
                view.findViewById<TextView>(R.id.log_line_time).text.toString(),
                view.findViewById<TextView>(R.id.log_line_stream).text.toString(),
                view.findViewById<TextView>(R.id.log_line_text).text.toString()
            )
        }
    }

    private fun formatTime(epochMs: Long): String =
        DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", Locale.ROOT)
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(epochMs))

    private fun pathText(): String =
        app.getString(R.string.debugging_session_files_path, audioRoot().absolutePath)

    private fun seedProvider(baseUrl: String = "https://a/v1/", model: String = "m") {
        store.sttProvider = SttProviderConfig(
            displayName = "A", baseUrl = baseUrl, apiToken = "t", model = model
        )
        store.compressAudio = true
    }

    private fun seedLinearSamples(count: Int = SttLatencyProfile.MIN_SAMPLES) {
        repeat(count) { i ->
            val s = 10.0 + i * 3.0
            store.recordSttSample(
                "https://a/v1/", "m", "audio/ogg",
                (s * 1000).toLong(), ((0.06 + 0.02 * s) * 1000).toLong()
            )
        }
    }

    private fun seedReadyProfileWithDueStep() {
        seedProvider()
        seedLinearSamples()
        store.setSttProfileSearchPercent("https://a/v1/", "m", "audio/ogg", 30.0)
        repeat(12) { store.recordSeam("https://a/v1/", "m", "audio/ogg", forced = it == 0) }
    }

    private fun text(activity: DebuggingActivity, id: Int): String =
        activity.findViewById<TextView>(id).text.toString()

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
    fun `moving the slider across the off boundary flips the explorer slot and back`() {
        // Cleared prefs: the debug default is 30 days (position 9, ON) with no stored key.
        // #362: pin the path branch deterministically via the resolution seam.
        DebuggingActivity.testDirectoryResolvable = { false }
        seedLog("stt-text.json", """{"text":"hello"}""", 1_000L)
        val activity = launch()
        awaitLogLoad(activity)
        val slider = activity.findViewById<SeekBar>(R.id.evidence_retention_slider)
        val hint = activity.findViewById<TextView>(R.id.debugging_log_retention_off)
        val path = activity.findViewById<TextView>(R.id.debugging_session_files_path)
        val label = activity.findViewById<TextView>(R.id.evidence_retention_label)
        assertThat(hint.visibility).isEqualTo(View.GONE)
        assertThat(path.visibility).isEqualTo(View.VISIBLE)
        assertThat(path.text.toString()).isEqualTo(pathText())
        val before = store.evidenceRetentionSeconds
        assertThat(prefs().contains("evidence_retention_seconds")).isFalse()

        slider.progress = 0

        assertThat(hint.visibility).isEqualTo(View.VISIBLE)
        assertThat(path.visibility).isEqualTo(View.GONE)
        assertThat(label.text.toString()).isEqualTo("No retention")
        assertThat(SettingsDraft.evidenceRetentionPosition).isEqualTo(0)
        assertThat(store.evidenceRetentionSeconds).isEqualTo(before)
        assertThat(prefs().contains("evidence_retention_seconds")).isFalse()

        slider.progress = 9

        assertThat(hint.visibility).isEqualTo(View.GONE)
        assertThat(path.visibility).isEqualTo(View.VISIBLE)
        assertThat(label.text.toString()).isEqualTo("1 month")
        assertThat(store.evidenceRetentionSeconds).isEqualTo(before)
        assertThat(prefs().contains("evidence_retention_seconds")).isFalse()
    }

    @Test
    fun `a drag ending inside the on range keeps the explorer slot and the draft only`() {
        DebuggingActivity.testDirectoryResolvable = { false }
        val activity = launch()
        awaitLogLoad(activity)
        val slider = activity.findViewById<SeekBar>(R.id.evidence_retention_slider)
        val hint = activity.findViewById<TextView>(R.id.debugging_log_retention_off)
        val path = activity.findViewById<TextView>(R.id.debugging_session_files_path)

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
        assertThat(hint.visibility).isEqualTo(View.GONE)
        assertThat(path.visibility).isEqualTo(View.VISIBLE)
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
    fun `retention off shows the hint in the explorer slot and the log lines still appear`() {
        DebuggingActivity.testDirectoryResolvable = { false }
        seedLog("stt-upload.json", """{"uploaded":true}""", 1_000L)
        SettingsDraft.evidenceRetentionPosition = 0
        val before = store.evidenceRetentionSeconds

        val activity = launch()
        awaitLogLoad(activity)

        assertThat(activity.findViewById<TextView>(R.id.debugging_log_retention_off).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(activity.findViewById<TextView>(R.id.debugging_session_files_path).visibility)
            .isEqualTo(View.GONE)
        assertThat(logRows(activity)).hasSize(1)
        assertThat(logRows(activity)[0].stream).isEqualTo("stt-upload")
        assertThat(activity.findViewById<TextView>(R.id.debugging_log_note).visibility)
            .isEqualTo(View.GONE)
        assertThat(store.evidenceRetentionSeconds).isEqualTo(before)
        assertThat(prefs().contains("evidence_retention_seconds")).isFalse()
    }

    @Test
    fun `the loading note shows right after launch before the background read renders`() {
        seedLog("stt-upload.json", """{"a":1}""", 1_000L)
        // create() only: the main looper is not pumped, so the loading state set
        // synchronously in onCreate is observable before the background read renders.
        val controller = Robolectric.buildActivity(DebuggingActivity::class.java).create()
        val activity = controller.get()

        val note = activity.findViewById<TextView>(R.id.debugging_log_note)
        assertThat(note.visibility).isEqualTo(View.VISIBLE)
        assertThat(note.text.toString()).isEqualTo(activity.getString(R.string.debugging_log_loading))
        assertThat(logRows(activity)).isEmpty()

        controller.start().resume().visible()
        awaitLogLoad(activity)
        assertThat(logRows(activity)).hasSize(1)
    }

    @Test
    fun `missing log folder shows the empty note and is not created`() {
        DebuggingActivity.testDirectoryResolvable = { false }
        val activity = launch()
        awaitLogLoad(activity)

        val note = activity.findViewById<TextView>(R.id.debugging_log_note)
        assertThat(note.visibility).isEqualTo(View.VISIBLE)
        assertThat(note.text.toString()).isEqualTo("The log is empty.")
        assertThat(logRows(activity)).isEmpty()
        assertThat(logRoot().exists()).isFalse()
        assertThat(activity.findViewById<TextView>(R.id.debugging_session_files_path).text.toString())
            .isEqualTo(pathText())
    }

    @Test
    fun `seeded json and log files show rows newest first with time stream and text`() {
        seedLog("stt-response.json", """{"older":true}""", 1_000L)
        seedLog("stt-response_3.json", """{"newer": true}""", 2_000L)
        seedLog("ime-lifecycle.log", "1700000000000 pid=1 bind\n", 500L)

        val activity = launch()
        awaitLogLoad(activity)

        val rows = logRows(activity)
        assertThat(rows).containsExactly(
            LogRow(formatTime(1_700_000_000_000L), "ime-lifecycle", "pid=1 bind"),
            LogRow(formatTime(2_000L), "stt-response", """{"newer":true}"""),
            LogRow(formatTime(1_000L), "stt-response", """{"older":true}""")
        ).inOrder()
        assertThat(activity.findViewById<TextView>(R.id.debugging_log_note).visibility)
            .isEqualTo(View.GONE)
    }

    @Test
    fun `more than 500 lines show the omitted note naming the count`() {
        for (i in 1..505) {
            seedLog("stream_$i.json", """{"i":$i}""", i.toLong())
        }

        val activity = launch()
        awaitLogLoad(activity)

        val note = activity.findViewById<TextView>(R.id.debugging_log_note)
        assertThat(note.visibility).isEqualTo(View.VISIBLE)
        assertThat(note.text.toString())
            .isEqualTo("Showing the newest 500 lines — 5 older lines left out.")
        assertThat(logRows(activity)).hasSize(500)
        assertThat(logRows(activity).first().text).isEqualTo("""{"i":505}""")
    }

    @Test
    fun `moving the retention slider never re-reads the log lines`() {
        seedLog("stt-upload.json", """{"a":1}""", 1_000L)
        val activity = launch()
        awaitLogLoad(activity)
        assertThat(logRows(activity)).hasSize(1)
        // A file that lands AFTER the launch must not appear on a slider move.
        seedLog("stt-text.json", """{"seeded":"after"}""", 99_000L)

        val slider = activity.findViewById<SeekBar>(R.id.evidence_retention_slider)
        slider.progress = 0
        slider.progress = 13
        // A re-read sets the loading note synchronously (DebuggingActivity.loadLogLines);
        // the note must stay GONE right after the slider moves.
        assertThat(activity.findViewById<TextView>(R.id.debugging_log_note).visibility)
            .isEqualTo(View.GONE)
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(logRows(activity)).hasSize(1)
        assertThat(logRows(activity)[0].stream).isEqualTo("stt-upload")
        assertThat(store.evidenceRetentionSeconds).isEqualTo(2_592_000L)
        assertThat(prefs().contains("evidence_retention_seconds")).isFalse()
    }

    @Test
    fun `the screen re-reads the log lines on every creation`() {
        seedLog("stt-upload.json", """{"first":true}""", 1_000L)
        val first = Robolectric.buildActivity(DebuggingActivity::class.java).setup()
        val activity = first.get()
        awaitLogLoad(activity)
        assertThat(logRows(activity)).hasSize(1)
        first.pause().stop().destroy()

        seedLog("stt-text.json", """{"second":true}""", 2_000L)
        val second = Robolectric.buildActivity(DebuggingActivity::class.java).setup().get()
        awaitLogLoad(second)

        assertThat(logRows(second).map { it.stream }).containsExactly("stt-text", "stt-upload").inOrder()
    }

    @Test
    fun `opening Debugging writes nothing and creates no folder or file`() {
        // Seed one key in each of the three preference files so they exist on
        // disk, then compare both the maps and the files themselves.
        // Commit synchronously so the on-disk snapshot below is deterministic
        // (the store setter uses apply()).
        assertThat(prefs().edit().putLong("evidence_retention_seconds", 86_400L).commit()).isTrue()
        secretsPrefs().edit().putString("probe", "x").commit()
        promptsPrefs().edit().putString("probe", "x").commit()
        val settingsBefore = prefs().all.toMap()
        val secretsBefore = secretsPrefs().all.toMap()
        val promptsBefore = promptsPrefs().all.toMap()
        val filesBefore = prefFiles()
        assertThat(filesBefore.values.none { it == null }).isTrue()

        val activity = launch()
        awaitLogLoad(activity)

        assertThat(prefs().all.toMap()).isEqualTo(settingsBefore)
        assertThat(secretsPrefs().all.toMap()).isEqualTo(secretsBefore)
        assertThat(promptsPrefs().all.toMap()).isEqualTo(promptsBefore)
        assertThat(prefFiles()).isEqualTo(filesBefore)
        assertThat(logRoot().exists()).isFalse()
        assertThat(audioRoot().exists()).isFalse()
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

    @Test
    fun `log section ids and the retention block order are pinned in activity_debugging`() {
        val debugging = layoutFile("activity_debugging.xml").readText()
        val advanced = layoutFile("activity_advanced.xml").readText()
        val ids = listOf(
            "debugging_open_session_files", "debugging_session_files_path",
            "debugging_log_retention_off", "debugging_log_note", "debugging_log_lines"
        )
        for (id in ids) {
            assertThat(debugging).contains("@+id/$id")
            assertThat(advanced).doesNotContain(id)
        }
        // The old viewer ids are gone.
        for (gone in listOf(
            "debugging_log_list", "debugging_log_content", "debugging_log_truncated",
            "debugging_log_empty"
        )) {
            assertThat(debugging).doesNotContain(gone)
        }
        // Fixed order: slider → value label → explorer button → path fallback → hint → divider → Logs.
        val slider = debugging.indexOf("@+id/evidence_retention_slider")
        val label = debugging.indexOf("@+id/evidence_retention_label")
        val button = debugging.indexOf("@+id/debugging_open_session_files")
        val path = debugging.indexOf("@+id/debugging_session_files_path")
        val off = debugging.indexOf("@+id/debugging_log_retention_off")
        val hint = debugging.indexOf("@string/audio_evidence_hint")
        val logs = debugging.indexOf("@string/debugging_logs_section")
        val note = debugging.indexOf("@+id/debugging_log_note")
        val lines = debugging.indexOf("@+id/debugging_log_lines")
        assertThat(slider).isLessThan(label)
        assertThat(label).isLessThan(button)
        assertThat(button).isLessThan(path)
        assertThat(path).isLessThan(off)
        assertThat(off).isLessThan(hint)
        assertThat(hint).isLessThan(logs)
        assertThat(logs).isLessThan(note)
        assertThat(note).isLessThan(lines)
    }

    /** #371: the preview-only seam markers checkbox. */

    @Test
    fun `seam markers checkbox loads the effective value and toggling writes only the draft`() {
        store.seamMarkers = true
        val activity = launch()
        val box = activity.findViewById<CheckBox>(R.id.debugging_seam_markers)
        assertThat(box.isChecked).isTrue()
        val filesBefore = prefFiles()

        box.isChecked = false

        assertThat(SettingsDraft.seamMarkers).isFalse()
        assertThat(store.seamMarkers).isTrue()
        assertThat(prefFiles()).isEqualTo(filesBefore)

        // A pending draft value wins over the store on the next load.
        SettingsDraft.seamMarkers = true
        activity.finish()
        val second = launch()
        assertThat(second.findViewById<CheckBox>(R.id.debugging_seam_markers).isChecked).isTrue()
    }

    @Test
    fun `seam markers checkbox is default off and its hint and layout order are pinned`() {
        val activity = launch()
        val box = activity.findViewById<CheckBox>(R.id.debugging_seam_markers)
        val hint = activity.findViewById<TextView>(R.id.debugging_seam_markers_hint)
        assertThat(box.isChecked).isFalse()
        assertThat(hint.text.toString()).isEqualTo(activity.getString(R.string.debugging_seam_markers_hint))
        assertThat(hint.text.toString()).contains("⌁")
        assertThat(hint.text.toString()).contains("⟿")
        assertThat(hint.text.toString()).contains("⁀")
        assertThat(hint.text.toString()).contains("session.json")

        val debugging = layoutFile("activity_debugging.xml").readText()
        val advanced = layoutFile("activity_advanced.xml").readText()
        for (id in listOf("debugging_seam_markers", "debugging_seam_markers_hint")) {
            assertThat(debugging).contains("@+id/$id")
            assertThat(advanced).doesNotContain(id)
        }
        assertThat(debugging.indexOf("@string/audio_evidence_hint"))
            .isLessThan(debugging.indexOf("@+id/debugging_seam_markers"))
        assertThat(debugging.indexOf("@+id/debugging_seam_markers"))
            .isLessThan(debugging.indexOf("@+id/debugging_seam_markers_hint"))
        assertThat(debugging.indexOf("@+id/debugging_seam_markers_hint"))
            .isLessThan(debugging.indexOf("@string/debugging_logs_section"))
    }

    /** #362: the explorer button scope (B1). */

    @Test
    fun `a resolving directory link shows the button and hides the path and the hint`() {
        val seen = mutableListOf<Intent>()
        DebuggingActivity.testDirectoryResolvable = { seen += it; true }
        val activity = launch()

        assertThat(activity.findViewById<Button>(R.id.debugging_open_session_files).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(activity.findViewById<TextView>(R.id.debugging_session_files_path).visibility)
            .isEqualTo(View.GONE)
        assertThat(activity.findViewById<TextView>(R.id.debugging_log_retention_off).visibility)
            .isEqualTo(View.GONE)
        assertThat(seen).hasSize(1)
        assertThat(seen.single().action).isEqualTo(sessionFilesIntent().action)
        assertThat(seen.single().data).isEqualTo(sessionFilesIntent().data)
        assertThat(seen.single().type).isEqualTo(sessionFilesIntent().type)
    }

    @Test
    fun `an unresolvable directory link shows the folder path and hides the button`() {
        DebuggingActivity.testDirectoryResolvable = { false }
        val activity = launch()

        val path = activity.findViewById<TextView>(R.id.debugging_session_files_path)
        assertThat(path.visibility).isEqualTo(View.VISIBLE)
        assertThat(path.text.toString()).isEqualTo(pathText())
        assertThat(activity.findViewById<Button>(R.id.debugging_open_session_files).visibility)
            .isEqualTo(View.GONE)
    }

    @Test
    fun `the button click starts the directory intent without grant flags`() {
        DebuggingActivity.testDirectoryResolvable = { true }
        val activity = launch()
        assertThat(prefFiles().values.none { it == null }).isTrue()
        val filesBefore = prefFiles()

        activity.findViewById<Button>(R.id.debugging_open_session_files).performClick()

        val started = shadowOf(activity).nextStartedActivity
        assertThat(started).isNotNull()
        assertThat(started.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(started.type).isEqualTo("vnd.android.document/directory")
        assertThat(started.data).isEqualTo(
            DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Android/data/${app.packageName}/files/audio"
            )
        )
        assertThat(
            started.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        ).isEqualTo(0)
        assertThat(started.clipData).isNull()
        assertThat(prefFiles()).isEqualTo(filesBefore)
        assertThat(audioRoot().exists()).isFalse()
    }

    @Test
    fun `a launch failure falls back to the folder path without crashing`() {
        DebuggingActivity.testDirectoryResolvable = { true }
        val activity = launch()
        val button = activity.findViewById<Button>(R.id.debugging_open_session_files)
        val path = activity.findViewById<TextView>(R.id.debugging_session_files_path)
        assertThat(button.visibility).isEqualTo(View.VISIBLE)
        val filesBefore = prefFiles()
        shadowOf(app).checkActivities(true)

        button.performClick()

        assertThat(button.visibility).isEqualTo(View.GONE)
        assertThat(path.visibility).isEqualTo(View.VISIBLE)
        assertThat(path.text.toString()).isEqualTo(pathText())
        assertThat(prefFiles()).isEqualTo(filesBefore)
        assertThat(audioRoot().exists()).isFalse()

        // #362 (N3): the launch failure sticks across retention flips.
        val slider = activity.findViewById<SeekBar>(R.id.evidence_retention_slider)
        val hint = activity.findViewById<TextView>(R.id.debugging_log_retention_off)
        slider.progress = 0
        assertThat(hint.visibility).isEqualTo(View.VISIBLE)
        assertThat(button.visibility).isEqualTo(View.GONE)
        assertThat(path.visibility).isEqualTo(View.GONE)
        slider.progress = 9
        assertThat(hint.visibility).isEqualTo(View.GONE)
        assertThat(button.visibility).isEqualTo(View.GONE)
        assertThat(path.visibility).isEqualTo(View.VISIBLE)
        assertThat(path.text.toString()).isEqualTo(pathText())
    }

    @Test
    fun `the session-files intent builder builds the primary directory VIEW intent`() {
        val external = File(app.getExternalFilesDir(null), "session-intent-test")
        val root = File(external, "audio")

        val intent = DebuggingActivity.buildSessionFilesIntent(root, external, app.packageName)

        assertThat(intent).isNotNull()
        assertThat(intent!!.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(intent.type).isEqualTo("vnd.android.document/directory")
        assertThat(intent.data).isEqualTo(
            DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Android/data/${app.packageName}/files/audio"
            )
        )
    }

    @Test
    fun `the session-files intent builder returns null without external storage`() {
        val root = File(app.filesDir, "audio")

        assertThat(DebuggingActivity.buildSessionFilesIntent(root, null, app.packageName)).isNull()
    }

    @Test
    fun `the session-files intent builder returns null when the root is not under the external folder`() {
        val external = File(app.getExternalFilesDir(null), "session-intent-other")
        val root = File(app.filesDir, "audio")

        assertThat(DebuggingActivity.buildSessionFilesIntent(root, external, app.packageName))
            .isNull()
    }

    @Test
    fun `retention off shows the retention hint instead of the button`() {
        DebuggingActivity.testDirectoryResolvable = { true }
        val activity = launch()
        awaitLogLoad(activity)
        val slider = activity.findViewById<SeekBar>(R.id.evidence_retention_slider)
        val button = activity.findViewById<Button>(R.id.debugging_open_session_files)
        val path = activity.findViewById<TextView>(R.id.debugging_session_files_path)
        val hint = activity.findViewById<TextView>(R.id.debugging_log_retention_off)
        assertThat(button.visibility).isEqualTo(View.VISIBLE)

        slider.progress = 0

        assertThat(hint.visibility).isEqualTo(View.VISIBLE)
        assertThat(button.visibility).isEqualTo(View.GONE)
        assertThat(path.visibility).isEqualTo(View.GONE)

        slider.progress = 9

        assertThat(hint.visibility).isEqualTo(View.GONE)
        assertThat(button.visibility).isEqualTo(View.VISIBLE)
        assertThat(path.visibility).isEqualTo(View.GONE)
    }

    @Test
    fun `opening Debugging with a resolving seam writes nothing and creates no folder or file`() {
        DebuggingActivity.testDirectoryResolvable = { true }
        assertThat(prefs().edit().putLong("evidence_retention_seconds", 86_400L).commit()).isTrue()
        secretsPrefs().edit().putString("probe", "x").commit()
        promptsPrefs().edit().putString("probe", "x").commit()
        val filesBefore = prefFiles()
        assertThat(filesBefore.values.none { it == null }).isTrue()

        val activity = launch()
        awaitLogLoad(activity)

        assertThat(activity.findViewById<Button>(R.id.debugging_open_session_files).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(prefFiles()).isEqualTo(filesBefore)
        assertThat(logRoot().exists()).isFalse()
        assertThat(audioRoot().exists()).isFalse()
    }

    @Test
    fun `row layout carries the fixed left cell and the horizontally scrolling mono text`() {
        val row = layoutFile("item_log_line.xml").readText()

        assertThat(row).contains("@+id/log_line_time")
        assertThat(row).contains("@+id/log_line_stream")
        assertThat(row).contains("@+id/log_line_text")
        assertThat(row).contains("<HorizontalScrollView")
        assertThat(row).contains("android:fontFamily=\"monospace\"")
        assertThat(row).contains("android:maxLines=\"1\"")
        assertThat(row).contains("android:layout_width=\"96dp\"")
        assertThat(row).contains("android:scrollHorizontally=\"true\"")
        assertThat(row).doesNotContain("android:clickable=\"true\"")
    }

    @Test
    fun `a recycled row resets its horizontal scroll offset`() {
        val activity = launch()
        val list = activity.findViewById<ListView>(R.id.debugging_log_lines)
        val adapter = LogLinesAdapter()
        adapter.submit(
            listOf(
                LogTimeline.Line(1_000L, "stt-upload", "a very long record"),
                LogTimeline.Line(2_000L, "stt-text", "second record")
            )
        )

        val first = adapter.getView(0, null, list)
        val scroller = first.findViewById<HorizontalScrollView>(R.id.log_line_scroller)
        // Robolectric measures every text width as the same constant, so give the
        // child a minimum width to create a real horizontal scroll range.
        scroller.findViewById<TextView>(R.id.log_line_text).minimumWidth = 2_000
        scroller.measure(
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY)
        )
        scroller.layout(0, 0, 200, 100)
        scroller.scrollTo(500, 0)
        assertThat(scroller.scrollX).isEqualTo(500)

        val rebound = adapter.getView(1, first, list)

        assertThat(rebound).isSameInstanceAs(first)
        assertThat(rebound.findViewById<HorizontalScrollView>(R.id.log_line_scroller).scrollX)
            .isEqualTo(0)
    }

    /** #351: the read-only geometry panel. */

    @Test
    fun `geometry panel shows the no-measurements state and the key line`() {
        seedProvider()
        val activity = launch()

        assertThat(activity.findViewById<View>(R.id.debugging_geometry_key).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(activity.findViewById<View>(R.id.debugging_geometry_no_provider).visibility)
            .isEqualTo(View.GONE)
        assertThat(text(activity, R.id.debugging_geometry_key))
            .isEqualTo("STT endpoint: https://a/v1/ · Model: m · Encoding: audio/ogg")
        assertThat(activity.findViewById<View>(R.id.debugging_geometry_note).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(text(activity, R.id.debugging_geometry_note))
            .isEqualTo("No measurements yet — auto starts after 12 samples.")
        assertThat(text(activity, R.id.debugging_geometry_samples)).isEqualTo("Samples: 0")
        assertThat(text(activity, R.id.debugging_geometry_slice_mode))
            .isEqualTo("Fragment size (slice): auto")
        assertThat(text(activity, R.id.debugging_geometry_slice_auto))
            .isEqualTo("Auto chooses: 21 s (bootstrap)")
        assertThat(activity.findViewById<View>(R.id.debugging_geometry_fit).visibility)
            .isEqualTo(View.GONE)
        assertThat(text(activity, R.id.debugging_geometry_encode_rate))
            .isEqualTo("Encode rate: 7.9 %/s (default)")
        assertThat(text(activity, R.id.debugging_geometry_search_mode))
            .isEqualTo("Search window: auto")
        assertThat(text(activity, R.id.debugging_geometry_search_auto))
            .isEqualTo("Auto chooses: 30 % (bootstrap)")
        assertThat(text(activity, R.id.debugging_geometry_search_basis))
            .isEqualTo("Search window in effect: 30 %")
        assertThat(text(activity, R.id.debugging_geometry_seams))
            .isEqualTo("Seams since last step: 0 (0 forced; step after 12)")
    }

    @Test
    fun `geometry panel shows the partial and the no-fit notes`() {
        seedProvider()
        seedLinearSamples(count = 4)
        val partial = launch()
        assertThat(text(partial, R.id.debugging_geometry_note))
            .isEqualTo("Not enough measurements yet — auto starts after 12 samples.")
        assertThat(text(partial, R.id.debugging_geometry_samples)).isEqualTo("Samples: 4")
        partial.finish()

        prefs().edit().clear().commit()
        seedProvider()
        repeat(SttLatencyProfile.MIN_SAMPLES) { i ->
            store.recordSttSample("https://a/v1/", "m", "audio/ogg", 21_000, 500L + i * 10)
        }
        val noFit = launch()
        assertThat(text(noFit, R.id.debugging_geometry_note))
            .isEqualTo("The measurements give no usable latency line — the bootstrap slice stays.")
        assertThat(text(noFit, R.id.debugging_geometry_samples)).isEqualTo("Samples: 12")
        assertThat(noFit.findViewById<View>(R.id.debugging_geometry_fit).visibility)
            .isEqualTo(View.GONE)
    }

    @Test
    fun `geometry panel shows the auto-ready values and the fit`() {
        seedProvider()
        seedLinearSamples()
        store.recordEncodeSample("https://a/v1/", "m", "audio/ogg", 18_000, 1_422)
        repeat(3) { store.recordSeam("https://a/v1/", "m", "audio/ogg", forced = it == 0) }
        val activity = launch()

        assertThat(activity.findViewById<View>(R.id.debugging_geometry_note).visibility)
            .isEqualTo(View.GONE)
        assertThat(text(activity, R.id.debugging_geometry_samples)).isEqualTo("Samples: 12")
        assertThat(text(activity, R.id.debugging_geometry_slice_mode))
            .isEqualTo("Fragment size (slice): auto")
        val profile = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        val expectedSlice = SttLatencyProfile.chooseSlice(
            SttLatencyProfile.fit(profile.samples)!!,
            profile.encodeRate() ?: SttLatencyProfile.DEFAULT_ENCODE_RATE_OGG,
            30.0
        )
        assertThat(text(activity, R.id.debugging_geometry_slice_auto)).isEqualTo(
            "Auto chooses: ${SettingsValidation.formatNumber(expectedSlice.toFloat())} s"
        )
        assertThat(activity.findViewById<View>(R.id.debugging_geometry_fit).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(text(activity, R.id.debugging_geometry_fit))
            .startsWith("Fit: t(S) = 0.060 + 0.020·S")
        assertThat(text(activity, R.id.debugging_geometry_encode_rate))
            .isEqualTo("Encode rate: 7.9 %/s")
        assertThat(text(activity, R.id.debugging_geometry_search_auto))
            .isEqualTo("Auto chooses: 30 %")
        assertThat(text(activity, R.id.debugging_geometry_seams))
            .isEqualTo("Seams since last step: 3 (1 forced; step after 12)")
    }

    @Test
    fun `geometry panel shows the manual value and the auto resolution`() {
        seedProvider()
        seedLinearSamples()
        repeat(3) { store.recordSeam("https://a/v1/", "m", "audio/ogg", forced = false) }
        store.sliceSecondsOverride = 30f
        store.searchPercentOverride = 45f
        val activity = launch()

        assertThat(text(activity, R.id.debugging_geometry_slice_mode))
            .isEqualTo("Fragment size (slice): manual: 30 s")
        val profile = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        val expectedSlice = SttLatencyProfile.chooseSlice(
            SttLatencyProfile.fit(profile.samples)!!,
            profile.encodeRate() ?: SttLatencyProfile.DEFAULT_ENCODE_RATE_OGG,
            45.0
        )
        assertThat(text(activity, R.id.debugging_geometry_slice_auto)).isEqualTo(
            "Auto chooses: ${SettingsValidation.formatNumber(expectedSlice.toFloat())} s"
        )
        assertThat(text(activity, R.id.debugging_geometry_search_mode))
            .isEqualTo("Search window: manual: 45 %")
        assertThat(text(activity, R.id.debugging_geometry_search_auto))
            .isEqualTo("Auto chooses: 30 %")
        assertThat(text(activity, R.id.debugging_geometry_search_basis))
            .isEqualTo("Search window in effect: 45 %")
    }

    @Test
    fun `geometry panel hides the basis without a configured provider`() {
        val activity = launch()

        assertThat(activity.findViewById<View>(R.id.debugging_geometry_key).visibility)
            .isEqualTo(View.GONE)
        assertThat(activity.findViewById<View>(R.id.debugging_geometry_no_provider).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(activity.findViewById<View>(R.id.debugging_geometry_slice_mode).visibility)
            .isEqualTo(View.GONE)
        assertThat(activity.findViewById<View>(R.id.debugging_geometry_samples).visibility)
            .isEqualTo(View.GONE)
        assertThat(activity.findViewById<View>(R.id.debugging_geometry_seams).visibility)
            .isEqualTo(View.GONE)
    }

    @Test
    fun `opening Debugging with a due step writes no preference key`() {
        seedReadyProfileWithDueStep()
        val before = prefs().all.toMap()
        val activity = launch()
        val after = prefs().all.toMap()

        assertThat(after).isEqualTo(before)
        assertThat(prefs().contains("search_percent_override")).isFalse()
        assertThat(prefs().contains("slice_seconds_override")).isFalse()
        val profile = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        assertThat(profile.searchPercent).isEqualTo(30.0)
        assertThat(profile.seamsTotalAtStep).isEqualTo(0)
        assertThat(text(activity, R.id.debugging_geometry_search_auto))
            .isEqualTo("Auto chooses: 35 %")
        assertThat(text(activity, R.id.debugging_geometry_seams))
            .isEqualTo("Seams since last step: 12 (1 forced; step after 12)")
    }

    @Test
    fun `geometry panel ids live in activity_debugging and not in activity_advanced`() {
        val debugging = layoutFile("activity_debugging.xml").readText()
        val advanced = layoutFile("activity_advanced.xml").readText()
        val ids = listOf(
            "debugging_geometry_section", "debugging_geometry_key",
            "debugging_geometry_no_provider", "debugging_geometry_note",
            "debugging_geometry_slice_mode", "debugging_geometry_slice_auto",
            "debugging_geometry_samples", "debugging_geometry_fit",
            "debugging_geometry_encode_rate", "debugging_geometry_search_mode",
            "debugging_geometry_search_auto", "debugging_geometry_search_basis",
            "debugging_geometry_seams"
        )
        for (id in ids) {
            assertThat(debugging).contains("@+id/$id")
            assertThat(advanced).doesNotContain(id)
        }
    }

    /** #358: the read-only learned STT parameters and last test result panel. */

    private val sttTestedAtMs = Instant.parse("2026-12-30T09:05:00Z").toEpochMilli()

    private fun successResult(
        latencyMs: Long? = 120L,
        responseFields: List<String> = listOf("language", "text")
    ) = SttEndpointTestResult(
        cells = mapOf(
            SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON to SttEndpointTestOutcome.NOT_TESTED,
            SttEndpointTestOrchestrator.CELL_PARAM_PROMPT to SttEndpointTestOutcome.ACCEPTED,
            SttEndpointTestOrchestrator.CELL_FORMAT_OGG to SttEndpointTestOutcome.ACCEPTED
        ),
        acceptedFormat = "verbose_json",
        encoding = "ogg",
        responseFields = responseFields,
        transcript = "hello world",
        latencyMs = latencyMs,
        testedAtMs = sttTestedAtMs
    )

    private fun failureResult(name: String? = "AUTH") = SttEndpointTestResult(
        cells = mapOf(
            SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON to SttEndpointTestOutcome.REFUSED,
            SttEndpointTestOrchestrator.CELL_PARAM_PROMPT to SttEndpointTestOutcome.REFUSED,
            SttEndpointTestOrchestrator.CELL_FORMAT_OGG to SttEndpointTestOutcome.REFUSED
        ),
        testedAtMs = sttTestedAtMs,
        failure = name,
        errorMessage = "HTTP 401: unauthorized"
    )

    private val sttRowIds = listOf(
        R.id.debugging_stt_key, R.id.debugging_stt_learned_format,
        R.id.debugging_stt_learned_prompt, R.id.debugging_stt_default,
        R.id.debugging_stt_test_none, R.id.debugging_stt_test_time,
        R.id.debugging_stt_test_path, R.id.debugging_stt_test_latency,
        R.id.debugging_stt_test_fields
    )

    @Test
    fun `stt panel shows the no-provider hint and hides every row`() {
        val activity = launch()

        assertThat(activity.findViewById<View>(R.id.debugging_stt_no_provider).visibility)
            .isEqualTo(View.VISIBLE)
        for (id in sttRowIds) {
            assertThat(activity.findViewById<View>(id).visibility).isEqualTo(View.GONE)
        }
    }

    @Test
    fun `stt panel shows nothing learned and no result`() {
        seedProvider()
        val activity = launch()

        assertThat(activity.findViewById<View>(R.id.debugging_stt_no_provider).visibility)
            .isEqualTo(View.GONE)
        assertThat(text(activity, R.id.debugging_stt_key))
            .isEqualTo("STT endpoint: https://a/v1/ · Model: m")
        assertThat(text(activity, R.id.debugging_stt_learned_format))
            .isEqualTo("Response format: not learned")
        assertThat(text(activity, R.id.debugging_stt_learned_prompt))
            .isEqualTo("Prompt: not learned")
        assertThat(activity.findViewById<View>(R.id.debugging_stt_default).visibility)
            .isEqualTo(View.GONE)
        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_none).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_time).visibility)
            .isEqualTo(View.GONE)
        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_path).visibility)
            .isEqualTo(View.GONE)
    }

    @Test
    fun `stt panel shows the learned shape and the shipped default`() {
        seedProvider(baseUrl = "https://api.groq.com/openai/v1/", model = "whisper-large-v3")
        store.rememberShape(
            "https://api.groq.com/openai/v1/",
            "whisper-large-v3",
            LearnedSttShape("json", true)
        )
        val activity = launch()

        assertThat(text(activity, R.id.debugging_stt_key))
            .isEqualTo("STT endpoint: https://api.groq.com/openai/v1/ · Model: whisper-large-v3")
        assertThat(text(activity, R.id.debugging_stt_learned_format))
            .isEqualTo("Response format: json (learned)")
        assertThat(text(activity, R.id.debugging_stt_learned_prompt))
            .isEqualTo("Prompt: refused (learned)")
        assertThat(activity.findViewById<View>(R.id.debugging_stt_default).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(text(activity, R.id.debugging_stt_default))
            .isEqualTo("Shipped default: verbose_json, prompt accepted")
        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_none).visibility)
            .isEqualTo(View.VISIBLE)
    }

    @Test
    fun `stt panel shows an accepted prompt as learned`() {
        seedProvider()
        store.rememberShape("https://a/v1/", "m", LearnedSttShape("verbose_json", false))
        val activity = launch()

        assertThat(text(activity, R.id.debugging_stt_learned_prompt))
            .isEqualTo("Prompt: accepted (learned)")
    }

    @Test
    fun `stt panel hides latency and fields when the success record carries none`() {
        seedProvider()
        store.rememberEndpointTestResult(
            "https://a/v1/",
            "m",
            successResult(latencyMs = null, responseFields = emptyList())
        )
        val activity = launch()

        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_time).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_path).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_latency).visibility)
            .isEqualTo(View.GONE)
        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_fields).visibility)
            .isEqualTo(View.GONE)
    }

    @Test
    fun `stt panel hides the default line for an unknown pair`() {
        seedProvider(baseUrl = "https://unknown.example/v1/", model = "m")
        val activity = launch()

        assertThat(activity.findViewById<View>(R.id.debugging_stt_default).visibility)
            .isEqualTo(View.GONE)
        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_none).visibility)
            .isEqualTo(View.VISIBLE)
    }

    @Test
    fun `stt panel shows the stored success result with time path latency and fields`() {
        seedProvider()
        store.rememberEndpointTestResult("https://a/v1/", "m", successResult())
        val activity = launch()

        val expectedTime = SttParametersReport.timeLabel(
            sttTestedAtMs, ZoneId.systemDefault(), Locale.getDefault()
        )
        assertThat(text(activity, R.id.debugging_stt_test_time))
            .isEqualTo("Last test: $expectedTime")
        assertThat(text(activity, R.id.debugging_stt_test_path))
            .isEqualTo("Path: verbose_json OK")
        assertThat(text(activity, R.id.debugging_stt_test_latency))
            .isEqualTo("Latency: 120 ms")
        assertThat(text(activity, R.id.debugging_stt_test_fields))
            .isEqualTo("Fields: language, text")
        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_none).visibility)
            .isEqualTo(View.GONE)
    }

    @Test
    fun `stt panel shows a failure record as time and failure name only`() {
        seedProvider()
        store.rememberEndpointTestResult("https://a/v1/", "m", failureResult())
        val activity = launch()

        val expectedTime = SttParametersReport.timeLabel(
            sttTestedAtMs, ZoneId.systemDefault(), Locale.getDefault()
        )
        assertThat(text(activity, R.id.debugging_stt_test_time))
            .isEqualTo("Last test failed: $expectedTime")
        assertThat(text(activity, R.id.debugging_stt_test_path))
            .isEqualTo("Failure: Token rejected — update in Settings")
        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_latency).visibility)
            .isEqualTo(View.GONE)
        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_fields).visibility)
            .isEqualTo(View.GONE)
        assertThat(activity.findViewById<View>(R.id.debugging_stt_test_none).visibility)
            .isEqualTo(View.GONE)
    }

    @Test
    fun `stt panel spells out the generic error label for an unknown failure name`() {
        seedProvider()
        store.rememberEndpointTestResult("https://a/v1/", "m", failureResult("NO_SUCH_CLASS"))
        val activity = launch()

        assertThat(text(activity, R.id.debugging_stt_test_path))
            .isEqualTo("Failure: Transcription failed")
    }

    @Test
    fun `opening Debugging with stored STT knowledge and result writes no preference key`() {
        seedProvider()
        // One sample lets the store's pre-existing one-time profile version
        // migration write settle before the snapshot (#351 note).
        store.recordSttSample("https://a/v1/", "m", "audio/ogg", 21_000, 500L)
        store.rememberShape("https://a/v1/", "m", LearnedSttShape("json", true))
        store.rememberEndpointTestResult("https://a/v1/", "m", successResult())
        val before = prefs().all.toMap()
        val activity = launch()
        val after = prefs().all.toMap()

        assertThat(after).isEqualTo(before)
        assertThat(text(activity, R.id.debugging_stt_learned_format))
            .isEqualTo("Response format: json (learned)")
    }

    @Test
    fun `stt panel ids live in activity_debugging and not in activity_advanced`() {
        val debugging = layoutFile("activity_debugging.xml").readText()
        val advanced = layoutFile("activity_advanced.xml").readText()
        val ids = listOf(
            "debugging_stt_section", "debugging_stt_no_provider", "debugging_stt_key",
            "debugging_stt_learned_format", "debugging_stt_learned_prompt",
            "debugging_stt_default", "debugging_stt_test_none", "debugging_stt_test_time",
            "debugging_stt_test_path", "debugging_stt_test_latency",
            "debugging_stt_test_fields"
        )
        for (id in ids) {
            assertThat(debugging).contains("@+id/$id")
            assertThat(advanced).doesNotContain(id)
        }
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
