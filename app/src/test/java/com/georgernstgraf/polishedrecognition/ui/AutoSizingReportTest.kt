package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttFragmentSizer
import com.georgernstgraf.polishedrecognition.config.SttLatencyProfile
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * #351: the thin read-only report behind the Debugging geometry panel — every
 * measurement state, the manual override, the encode-rate display and the
 * read-only pin (no SharedPreferences key changes even with a due step).
 */
@RunWith(RobolectricTestRunner::class)
class AutoSizingReportTest {

    private lateinit var app: PolishedRecognitionApp
    private lateinit var store: SettingsStore

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("polished_recognition_settings", 0)

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        store = app.settingsStore
        prefs().edit().clear().commit()
    }

    @After
    fun tearDown() {
        prefs().edit().clear().commit()
    }

    private fun seedProvider(baseUrl: String = "https://a/v1/", model: String = "m") {
        store.sttProvider = SttProviderConfig(
            displayName = "A", baseUrl = baseUrl, apiToken = "t", model = model
        )
        store.compressAudio = true
    }

    private fun seedLinearSamples(
        baseUrl: String = "https://a/v1/",
        model: String = "m",
        count: Int = SttLatencyProfile.MIN_SAMPLES
    ) {
        repeat(count) { i ->
            val s = 10.0 + i * 3.0
            store.recordSttSample(
                baseUrl, model, "audio/ogg",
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

    @Test
    fun `no measurements reports the bootstrap and the sample gate`() {
        seedProvider()
        val report = AutoSizingReport.build(store)
        assertThat(report.configured).isTrue()
        assertThat(report.endpoint).isEqualTo("https://a/v1/")
        assertThat(report.model).isEqualTo("m")
        assertThat(report.encoding).isEqualTo("audio/ogg")
        assertThat(report.samples).isEqualTo(0)
        assertThat(report.minSamples).isEqualTo(12)
        assertThat(report.fitA).isNull()
        assertThat(report.fitB).isNull()
        assertThat(report.sliceAuto).isNull()
        assertThat(report.searchAuto).isNull()
        assertThat(report.sliceEffective).isEqualTo(SttLatencyProfile.BOOTSTRAP_SLICE_SECONDS)
        assertThat(report.searchEffective).isEqualTo(SttLatencyProfile.BOOTSTRAP_SEARCH_PERCENT)
        assertThat(report.basisState).isEqualTo(AutoSizingReport.BasisState.NO_MEASUREMENTS)
        assertThat(report.seamsTotalInWindow).isEqualTo(0)
        assertThat(report.seamsForcedInWindow).isEqualTo(0)
        assertThat(report.encodeRateMeasured).isFalse()
        assertThat(report.encodeRate).isEqualTo(SttLatencyProfile.DEFAULT_ENCODE_RATE_OGG)
    }

    @Test
    fun `partially filled samples report the partial state and the gate wording`() {
        seedProvider()
        seedLinearSamples(count = 5)
        val report = AutoSizingReport.build(store)
        assertThat(report.basisState).isEqualTo(AutoSizingReport.BasisState.PARTIAL)
        assertThat(report.samples).isEqualTo(5)
        assertThat(report.fitA).isNull()
        assertThat(report.sliceAuto).isNull()
        val wording = app.resources.getQuantityString(
            R.plurals.debugging_geometry_not_enough, report.minSamples, report.minSamples
        )
        assertThat(wording).contains("12 samples")
    }

    @Test
    fun `enough samples without a usable line report the no-fit state`() {
        seedProvider()
        repeat(SttLatencyProfile.MIN_SAMPLES + 2) { i ->
            store.recordSttSample("https://a/v1/", "m", "audio/ogg", 21_000, 500L + i * 10)
        }
        val report = AutoSizingReport.build(store)
        assertThat(report.basisState).isEqualTo(AutoSizingReport.BasisState.NO_USABLE_LINE)
        assertThat(report.samples).isEqualTo(SttLatencyProfile.MIN_SAMPLES + 2)
        assertThat(report.fitA).isNull()
        assertThat(report.fitB).isNull()
        assertThat(report.sliceAuto).isNull()
    }

    @Test
    fun `auto ready reports the fit, the auto resolution and the encode rate display`() {
        seedProvider()
        seedLinearSamples()
        store.recordEncodeSample("https://a/v1/", "m", "audio/ogg", 18_000, 1_422)
        repeat(3) { store.recordSeam("https://a/v1/", "m", "audio/ogg", forced = it == 0) }
        val report = AutoSizingReport.build(store)
        assertThat(report.basisState).isEqualTo(AutoSizingReport.BasisState.READY)
        assertThat(report.samples).isEqualTo(SttLatencyProfile.MIN_SAMPLES)
        assertThat(report.fitA).isNotNull()
        assertThat(report.fitB).isNotNull()
        assertThat(report.encodeRateMeasured).isTrue()
        assertThat(report.encodeRate).isWithin(1e-9).of(0.079)
        assertThat(AutoSizingReport.encodeRateDisplay(report.encodeRate)).isEqualTo("7.9")
        assertThat(report.sliceAuto).isNotNull()
        assertThat(report.searchAuto).isEqualTo(30.0)
        assertThat(report.seamsTotalInWindow).isEqualTo(3)
        assertThat(report.seamsForcedInWindow).isEqualTo(1)
        val sizer = SttFragmentSizer(store)
        assertThat(report.sliceAuto).isWithin(1e-9).of(sizer.sliceSeconds()!!)
        // auto resolution persisted nothing (only 3 seams in the window)
        assertThat(store.sttProfile("https://a/v1/", "m", "audio/ogg")!!.searchPercent).isNull()
        val fit = sizer.resolve().fit!!
        assertThat(report.sliceAuto).isWithin(1e-9)
            .of(SttLatencyProfile.chooseSlice(fit, report.encodeRate, 30.0))
    }

    @Test
    fun `manual overrides keep the auto resolution and the normalised key`() {
        seedProvider(baseUrl = "https://A.Example/v1/", model = "m")
        seedLinearSamples(baseUrl = "https://a.example/v1/")
        repeat(3) { store.recordSeam("https://a.example/v1/", "m", "audio/ogg", forced = false) }
        store.sliceSecondsOverride = 30f
        store.searchPercentOverride = 45f
        val report = AutoSizingReport.build(store)
        assertThat(report.endpoint).isEqualTo("https://a.example/v1/")
        assertThat(report.encoding).isEqualTo("audio/ogg")
        assertThat(report.sliceManual).isEqualTo(30.0)
        assertThat(report.searchManual).isEqualTo(45.0)
        assertThat(report.sliceEffective).isEqualTo(30.0)
        assertThat(report.searchEffective).isEqualTo(45.0)
        assertThat(report.searchAuto).isEqualTo(30.0)
        assertThat(report.sliceAuto).isNotNull()
        val snapshot = SttFragmentSizer(store).resolve()
        assertThat(report.sliceAuto).isEqualTo(snapshot.autoSliceSeconds)
        val fit = snapshot.fit!!
        // slice auto uses the manual 45 % search percentage (like sliceSeconds())
        assertThat(report.sliceAuto).isWithin(1e-9)
            .of(SttLatencyProfile.chooseSlice(fit, snapshot.encodeRate, 45.0))

        prefs().edit().clear().commit()
        val unconfigured = AutoSizingReport.build(store)
        assertThat(unconfigured.configured).isFalse()
    }

    @Test
    fun `building the report with a due step writes no preference (#351 read-only pin)`() {
        seedReadyProfileWithDueStep()
        val before = prefs().all.toMap()
        val report = AutoSizingReport.build(store)
        val after = prefs().all.toMap()
        assertThat(after).isEqualTo(before)
        assertThat(report.searchAuto).isEqualTo(35.0)
        val profile = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        assertThat(profile.searchPercent).isEqualTo(30.0)
        assertThat(profile.seamsTotalAtStep).isEqualTo(0)
    }
}
