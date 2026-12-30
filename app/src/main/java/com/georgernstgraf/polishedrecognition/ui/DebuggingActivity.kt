package com.georgernstgraf.polishedrecognition.ui

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.EvidenceRetention
import com.georgernstgraf.polishedrecognition.config.SttLatencyProfile
import com.georgernstgraf.polishedrecognition.pipeline.EvidenceLogs
import com.georgernstgraf.polishedrecognition.service.SttFailureText
import java.time.ZoneId
import java.util.Locale

/**
 * #348: the Debugging sub-screen — the audio-evidence retention slider
 * (moved verbatim from [AdvancedActivity], view ids unchanged, #212 pattern)
 * and the read-only log viewer over the evidence root. #351: the read-only
 * panel for the automatic fragment size and search window with the
 * measurements they derive from (it only renders [AutoSizingReport], writes
 * nothing). #358: the read-only panel for the learned STT parameters of the
 * active endpoint and model, the shipped default and the last endpoint test
 * result (it only renders [SttParametersReport], writes nothing).
 *
 * The slider edits land in [SettingsDraft] like every column control; the
 * store is written only by the Settings back-exit ([SettingsValidation.apply]).
 * The viewer writes nothing at all: it lists the text files of the evidence
 * root newest first, shows one selected file's tail, and never lists or
 * opens audio. With retention off it shows a hint instead of the list and
 * never turns retention on.
 */
class DebuggingActivity : Activity() {

    private lateinit var settings: com.georgernstgraf.polishedrecognition.config.SettingsStore

    /** #142: the 0→50-years log slider (0 = no retention, complete off). */
    private val evidenceRetentionSlider: SeekBar by lazy { findViewById(R.id.evidence_retention_slider) }
    private val evidenceRetentionLabel: TextView by lazy { findViewById(R.id.evidence_retention_label) }
    private val retentionOffHint: TextView by lazy { findViewById(R.id.debugging_log_retention_off) }
    private val emptyHint: TextView by lazy { findViewById(R.id.debugging_log_empty) }
    private val logList: LinearLayout by lazy { findViewById(R.id.debugging_log_list) }
    private val truncatedHint: TextView by lazy { findViewById(R.id.debugging_log_truncated) }
    private val logContent: TextView by lazy { findViewById(R.id.debugging_log_content) }

    /** #351: the read-only geometry panel. */
    private val geometryKey: TextView by lazy { findViewById(R.id.debugging_geometry_key) }
    private val geometryNoProvider: TextView by lazy { findViewById(R.id.debugging_geometry_no_provider) }
    private val geometryNote: TextView by lazy { findViewById(R.id.debugging_geometry_note) }
    private val geometrySliceMode: TextView by lazy { findViewById(R.id.debugging_geometry_slice_mode) }
    private val geometrySliceAuto: TextView by lazy { findViewById(R.id.debugging_geometry_slice_auto) }
    private val geometrySamples: TextView by lazy { findViewById(R.id.debugging_geometry_samples) }
    private val geometryFit: TextView by lazy { findViewById(R.id.debugging_geometry_fit) }
    private val geometryEncodeRate: TextView by lazy { findViewById(R.id.debugging_geometry_encode_rate) }
    private val geometrySearchMode: TextView by lazy { findViewById(R.id.debugging_geometry_search_mode) }
    private val geometrySearchAuto: TextView by lazy { findViewById(R.id.debugging_geometry_search_auto) }
    private val geometrySearchBasis: TextView by lazy { findViewById(R.id.debugging_geometry_search_basis) }
    private val geometrySeams: TextView by lazy { findViewById(R.id.debugging_geometry_seams) }

    /** #358: the read-only learned STT parameters and last test result panel. */
    private val sttKey: TextView by lazy { findViewById(R.id.debugging_stt_key) }
    private val sttNoProvider: TextView by lazy { findViewById(R.id.debugging_stt_no_provider) }
    private val sttLearnedFormat: TextView by lazy { findViewById(R.id.debugging_stt_learned_format) }
    private val sttLearnedPrompt: TextView by lazy { findViewById(R.id.debugging_stt_learned_prompt) }
    private val sttDefault: TextView by lazy { findViewById(R.id.debugging_stt_default) }
    private val sttTestNone: TextView by lazy { findViewById(R.id.debugging_stt_test_none) }
    private val sttTestTime: TextView by lazy { findViewById(R.id.debugging_stt_test_time) }
    private val sttTestPath: TextView by lazy { findViewById(R.id.debugging_stt_test_path) }
    private val sttTestLatency: TextView by lazy { findViewById(R.id.debugging_stt_test_latency) }
    private val sttTestFields: TextView by lazy { findViewById(R.id.debugging_stt_test_fields) }

    /** Guards the programmatic loads: only USER edits write the draft. */
    private var silenceDraftWatchers = false

    /** Last rendered effective retention state (on/off) — avoids rebuilding the list per drag tick. */
    private var lastRetentionOn: Boolean? = null

    /** The row the user opened, kept across recreation (saved in onSaveInstanceState). */
    private var selectedPath: String? = null

    private val draft: SettingsDraft get() = SettingsDraft

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_debugging)
        applyActivityInsets(findViewById(R.id.debugging_root))

        settings = (application as PolishedRecognitionApp).settingsStore
        logContent.typeface = Typeface.MONOSPACE
        selectedPath = savedInstanceState?.getString(KEY_SELECTED)

        setupListeners()
        reloadFromStore()
    }

    /** Re-loads the slider from the effective value and rebuilds the viewer. */
    private fun reloadFromStore() {
        silenceDraftWatchers = true
        val position = SettingsValidation.evidenceRetentionPosition(draft, settings)
        evidenceRetentionSlider.max = EvidenceRetention.MAX_POSITION
        evidenceRetentionSlider.progress = position
        evidenceRetentionLabel.text = EvidenceRetention.labelFor(position)
        silenceDraftWatchers = false
        refreshViewer()
        refreshGeometryPanel()
        refreshSttPanel()
    }

    /**
     * #351: renders the stored auto-sizer resolution. Read-only: builds one
     * [AutoSizingReport], writes no draft and no store key.
     */
    private fun refreshGeometryPanel() {
        val report = AutoSizingReport.build(settings)
        val basisViews = listOf(
            geometryNote, geometrySliceMode, geometrySliceAuto, geometrySamples,
            geometryFit, geometryEncodeRate, geometrySearchMode, geometrySearchAuto,
            geometrySearchBasis, geometrySeams
        )
        if (!report.configured) {
            geometryKey.visibility = View.GONE
            geometryNoProvider.visibility = View.VISIBLE
            basisViews.forEach { it.visibility = View.GONE }
            return
        }
        geometryKey.visibility = View.VISIBLE
        geometryNoProvider.visibility = View.GONE
        geometryKey.text = getString(
            R.string.debugging_geometry_key,
            report.endpoint,
            report.model,
            report.encoding
        )
        basisViews.forEach { it.visibility = View.VISIBLE }

        val noteVisible = report.basisState != AutoSizingReport.BasisState.READY
        geometryNote.visibility = if (noteVisible) View.VISIBLE else View.GONE
        geometryNote.text = when (report.basisState) {
            AutoSizingReport.BasisState.NO_MEASUREMENTS -> resources.getQuantityString(
                R.plurals.debugging_geometry_no_measurements,
                report.minSamples,
                report.minSamples
            )
            AutoSizingReport.BasisState.PARTIAL -> resources.getQuantityString(
                R.plurals.debugging_geometry_not_enough,
                report.minSamples,
                report.minSamples
            )
            AutoSizingReport.BasisState.NO_USABLE_LINE ->
                getString(R.string.debugging_geometry_no_fit)
            AutoSizingReport.BasisState.READY -> ""
        }

        geometrySamples.text = getString(R.string.debugging_geometry_samples, report.samples)

        geometrySliceMode.text = report.sliceManual?.let {
            getString(R.string.debugging_geometry_slice_mode_manual, formatNumber(it))
        } ?: getString(R.string.debugging_geometry_slice_mode)
        val sliceAuto = report.sliceAuto
        geometrySliceAuto.text = if (sliceAuto != null) {
            getString(R.string.debugging_geometry_slice_auto, formatNumber(sliceAuto))
        } else {
            getString(
                R.string.debugging_geometry_slice_auto_bootstrap,
                formatNumber(SttLatencyProfile.BOOTSTRAP_SLICE_SECONDS)
            )
        }

        val fitA = report.fitA
        val fitB = report.fitB
        if (fitA != null && fitB != null) {
            geometryFit.visibility = View.VISIBLE
            geometryFit.text = getString(
                R.string.debugging_geometry_fit,
                String.format(Locale.ROOT, "%.3f", fitA),
                String.format(Locale.ROOT, "%.3f", fitB)
            )
        } else {
            geometryFit.visibility = View.GONE
        }

        geometryEncodeRate.text = getString(
            R.string.debugging_geometry_encode_rate,
            AutoSizingReport.encodeRateDisplay(report.encodeRate),
            if (report.encodeRateMeasured) "" else getString(R.string.debugging_geometry_encode_rate_default)
        )

        geometrySearchMode.text = report.searchManual?.let {
            getString(R.string.debugging_geometry_search_mode_manual, formatNumber(it))
        } ?: getString(R.string.debugging_geometry_search_mode)
        val searchAuto = report.searchAuto
        geometrySearchAuto.text = if (searchAuto != null) {
            getString(R.string.debugging_geometry_search_auto, formatNumber(searchAuto))
        } else {
            getString(
                R.string.debugging_geometry_search_auto_bootstrap,
                formatNumber(SttLatencyProfile.BOOTSTRAP_SEARCH_PERCENT)
            )
        }
        geometrySearchBasis.text =
            getString(R.string.debugging_geometry_search_basis, formatNumber(report.searchEffective))
        geometrySeams.text = resources.getQuantityString(
            R.plurals.debugging_geometry_seams,
            report.seamsTotalInWindow,
            report.seamsTotalInWindow,
            report.seamsForcedInWindow,
            report.minSeamSamples
        )
    }

    /**
     * #358: renders what the app knows about the active STT endpoint and
     * model — the learned request shape, the shipped default when one exists
     * and the last endpoint test result with its time. Read-only: builds one
     * [SttParametersReport], writes no draft and no store key.
     */
    private fun refreshSttPanel() {
        val report = SttParametersReport.build(settings)
        val rows = listOf(
            sttKey, sttLearnedFormat, sttLearnedPrompt, sttDefault,
            sttTestNone, sttTestTime, sttTestPath, sttTestLatency, sttTestFields
        )
        rows.forEach { it.visibility = View.GONE }
        if (!report.configured) {
            sttNoProvider.visibility = View.VISIBLE
            return
        }
        sttNoProvider.visibility = View.GONE

        sttKey.visibility = View.VISIBLE
        sttKey.text = getString(R.string.debugging_stt_key, report.endpoint, report.model)

        sttLearnedFormat.visibility = View.VISIBLE
        sttLearnedFormat.text = report.learnedFormat?.let {
            getString(R.string.debugging_stt_learned_format, it)
        } ?: getString(R.string.debugging_stt_learned_format_none)

        sttLearnedPrompt.visibility = View.VISIBLE
        sttLearnedPrompt.text = when (report.learnedPromptRefused) {
            true -> getString(R.string.debugging_stt_learned_prompt_refused)
            false -> getString(R.string.debugging_stt_learned_prompt_accepted)
            null -> getString(R.string.debugging_stt_learned_prompt_none)
        }

        val defaultDisplay = SttParametersReport.defaultDisplay(
            report.defaultFormat,
            report.defaultPromptRefused
        )
        if (report.hasDefault && defaultDisplay != null) {
            sttDefault.visibility = View.VISIBLE
            sttDefault.text = getString(R.string.debugging_stt_default, defaultDisplay)
        }

        val result = report.testResult
        if (result == null) {
            sttTestNone.visibility = View.VISIBLE
            return
        }
        val time = SttParametersReport.timeLabel(
            result.testedAtMs,
            ZoneId.systemDefault(),
            Locale.getDefault()
        )
        if (result.failure != null) {
            // AFK decision 5: a failure shows the time and the failure name
            // only; the provider screen's fallback label is spelled out.
            sttTestTime.visibility = View.VISIBLE
            sttTestTime.text = getString(R.string.debugging_stt_test_failed, time)
            val failure = EndpointTestReport.failureName(result)
            val label = SttFailureText.resFor(failure)?.let { getString(it) }
                ?: getString(R.string.ime_error)
            sttTestPath.visibility = View.VISIBLE
            sttTestPath.text = getString(R.string.debugging_stt_test_failure, label)
            return
        }
        sttTestTime.visibility = View.VISIBLE
        sttTestTime.text = getString(R.string.debugging_stt_test_time, time)
        EndpointTestReport.path(result)?.let {
            sttTestPath.visibility = View.VISIBLE
            sttTestPath.text = getString(R.string.debugging_stt_test_path, it)
        }
        EndpointTestReport.latency(result)?.let {
            sttTestLatency.visibility = View.VISIBLE
            sttTestLatency.text = getString(R.string.test_stt_latency, it)
        }
        EndpointTestReport.fields(result)?.let {
            sttTestFields.visibility = View.VISIBLE
            sttTestFields.text = getString(R.string.test_stt_fields, it)
        }
    }

    private fun formatNumber(value: Double): String =
        SettingsValidation.formatNumber(value.toFloat())

    private fun setupListeners() {
        evidenceRetentionSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                evidenceRetentionLabel.text = EvidenceRetention.labelFor(progress)
                if (!silenceDraftWatchers) draft.evidenceRetentionPosition = progress
                val retentionOn = EvidenceRetention.secondsFor(progress) > 0L
                if (!silenceDraftWatchers && retentionOn != lastRetentionOn) refreshViewer()
            }

            override fun onStartTrackingTouch(bar: SeekBar?) = Unit

            override fun onStopTrackingTouch(bar: SeekBar?) {
                refreshViewer()
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selectedPath?.let { outState.putString(KEY_SELECTED, it) }
    }

    /**
     * Rebuilds the viewer from the effective retention state and the evidence
     * root. Never writes anything: no evict, no mkdirs, no prefs.
     */
    private fun refreshViewer() {
        val root = (application as PolishedRecognitionApp).audioEvidenceStore.rootDir
        val position = SettingsValidation.evidenceRetentionPosition(draft, settings)
        val retentionOn = EvidenceRetention.secondsFor(position) > 0L
        lastRetentionOn = retentionOn

        logList.removeAllViews()
        truncatedHint.visibility = View.GONE
        logContent.text = ""
        emptyHint.visibility = View.GONE

        if (!retentionOn) {
            retentionOffHint.visibility = View.VISIBLE
            return
        }
        retentionOffHint.visibility = View.GONE

        val entries = EvidenceLogs.list(root)
        if (entries.isEmpty()) {
            emptyHint.visibility = View.VISIBLE
            return
        }
        val pad = (4 * resources.displayMetrics.density).toInt()
        for (entry in entries) {
            val row = TextView(this).apply {
                text = entry.relativePath
                textSize = 14f
                isClickable = true
                isFocusable = true
                setTextColor(themeColorStateList(android.R.attr.textColorPrimary))
                setPadding(pad, pad, pad, pad)
                setOnClickListener { showEntry(entry) }
            }
            logList.addView(row)
        }
        // Review note 1: a rebuild keeps the file the user is reading open.
        val selected = selectedPath
        if (selected != null) {
            entries.firstOrNull { it.relativePath == selected }?.let { showEntry(it) }
        }
    }

    /** Shows the tail of [entry] in the read-only content view. */
    private fun showEntry(entry: EvidenceLogs.Entry) {
        val root = (application as PolishedRecognitionApp).audioEvidenceStore.rootDir
        val tail = EvidenceLogs.readTail(entry.file, root) ?: return
        selectedPath = entry.relativePath
        truncatedHint.visibility = if (tail.truncated) View.VISIBLE else View.GONE
        logContent.text = tail.text
    }

    companion object {
        private const val KEY_SELECTED = "debugging_selected_path"
    }
}
