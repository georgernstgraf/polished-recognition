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
import com.georgernstgraf.polishedrecognition.config.SttLatencyProfile
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.georgernstgraf.polishedrecognition.pipeline.EvidenceLogs
import com.georgernstgraf.polishedrecognition.pipeline.LearnedSttShape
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
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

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
