package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttFragmentSizer
import com.georgernstgraf.polishedrecognition.config.SttLatencyProfile
import java.util.Locale

/**
 * #351: thin read-only mapping of ONE [SttFragmentSizer.resolve] snapshot for
 * the Debugging panel. It calls the sizer once, computes no fit, slice,
 * percentage or seam window of its own, and writes nothing.
 */
object AutoSizingReport {

    /** Cause of the measurement basis the panel explains. */
    enum class BasisState { NO_MEASUREMENTS, PARTIAL, NO_USABLE_LINE, READY }

    data class Report(
        val configured: Boolean,
        val endpoint: String,
        val model: String,
        val encoding: String,
        val samples: Int,
        val minSamples: Int,
        val fitA: Double?,
        val fitB: Double?,
        val encodeRate: Double,
        val encodeRateMeasured: Boolean,
        val sliceManual: Double?,
        val sliceAuto: Double?,
        val sliceEffective: Double,
        val searchManual: Double?,
        val searchAuto: Double?,
        val searchEffective: Double,
        val basisState: BasisState,
        val seamsTotalInWindow: Int,
        val seamsForcedInWindow: Int,
        val minSeamSamples: Int
    )

    fun build(settings: SettingsStore): Report {
        val snapshot = SttFragmentSizer(settings).resolve()
        val samples = snapshot.profile?.samples?.size ?: 0
        val fit = snapshot.fit
        val basisState = when {
            fit != null -> BasisState.READY
            samples == 0 -> BasisState.NO_MEASUREMENTS
            samples < SttLatencyProfile.MIN_SAMPLES -> BasisState.PARTIAL
            else -> BasisState.NO_USABLE_LINE
        }
        val sliceManual = snapshot.sliceOverrideSeconds
        val searchManual = snapshot.searchOverridePercent
        return Report(
            configured = snapshot.configured,
            endpoint = snapshot.endpoint,
            model = snapshot.model,
            encoding = snapshot.mediaType,
            samples = samples,
            minSamples = SttLatencyProfile.MIN_SAMPLES,
            fitA = fit?.interceptSeconds,
            fitB = fit?.slopeSecondsPerSecond,
            encodeRate = snapshot.encodeRate,
            encodeRateMeasured = snapshot.encodeRateMeasured,
            sliceManual = sliceManual,
            sliceAuto = snapshot.autoSliceSeconds,
            sliceEffective = sliceManual
                ?: snapshot.autoSliceSeconds
                ?: SttLatencyProfile.BOOTSTRAP_SLICE_SECONDS,
            searchManual = searchManual,
            searchAuto = snapshot.autoSearchPercent,
            searchEffective = searchManual
                ?: snapshot.autoSearchPercent
                ?: SttLatencyProfile.BOOTSTRAP_SEARCH_PERCENT,
            basisState = basisState,
            seamsTotalInWindow = snapshot.seamsTotalInWindow,
            seamsForcedInWindow = snapshot.seamsForcedInWindow,
            minSeamSamples = SttLatencyProfile.MIN_SEAM_SAMPLES
        )
    }

    /**
     * #351: the encode rate as the panel shows it — the seconds-per-audio-
     * second ratio times 100 with one decimal, locale-independent (0.079 →
     * `7.9`).
     */
    fun encodeRateDisplay(rate: Double): String =
        String.format(Locale.ROOT, "%.1f", rate * 100.0)
}
