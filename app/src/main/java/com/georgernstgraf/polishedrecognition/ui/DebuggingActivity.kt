package com.georgernstgraf.polishedrecognition.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.DocumentsContract
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.SeekBar
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.EvidenceRetention
import com.georgernstgraf.polishedrecognition.config.SttLatencyProfile
import com.georgernstgraf.polishedrecognition.pipeline.LogTimeline
import com.georgernstgraf.polishedrecognition.service.SttFailureText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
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
 * #360: the Logs section shows the app's real log as aggregated lines
 * ([LogTimeline]: one line per record file of the log folder and per line of
 * the keyboard lifecycle trace), newest first, read on a background thread
 * each time the screen opens and independent of the retention slider. The
 * old session-file list and tail view are gone.
 *
 * #362: the explorer slot under the slider shows, while the effective
 * retention is on, the "Open session files in a file manager" button when a
 * file manager resolves the session-folder directory link
 * (`com.android.externalstorage.documents` VIEW intent, no grant flags —
 * backed by the `<queries>` entry in the manifest for Android 11+ package
 * visibility), otherwise the session-folder path as text (also after a
 * launch failure). While retention is off the retention-off hint shows
 * instead. The slot states are mutually exclusive.
 *
 * #371: the checkbox `debugging_seam_markers` shows the display-only seam
 * markers in the IME dictation preview (preview only — the committed text
 * never carries a marker); its edit lands in [SettingsDraft] too.
 *
 * The slider and checkbox edits land in [SettingsDraft] like every column
 * control; the store is written only by the Settings back-exit
 * ([SettingsValidation.apply]). Opening the screen writes nothing at all: no
 * preference, no file and no folder is created, and nothing is shared. It
 * reads the log folder through `PolishedRecognitionApp.logDir` only and never
 * touches `jsonLogger` (whose lazy init creates the folder).
 */
class DebuggingActivity : Activity() {

    private lateinit var settings: com.georgernstgraf.polishedrecognition.config.SettingsStore

    /** #142: the 0→50-years log slider (0 = no retention, complete off). */
    private val evidenceRetentionSlider: SeekBar by lazy { findViewById(R.id.evidence_retention_slider) }
    private val evidenceRetentionLabel: TextView by lazy { findViewById(R.id.evidence_retention_label) }
    private val retentionOffHint: TextView by lazy { findViewById(R.id.debugging_log_retention_off) }
    private val sessionFilesPath: TextView by lazy { findViewById(R.id.debugging_session_files_path) }

    /** #362: the file-manager button of the explorer slot. */
    private val openButton: Button by lazy { findViewById(R.id.debugging_open_session_files) }

    /** #371: preview-only seam markers (draft only; store written on the Settings back-exit). */
    private val seamMarkersCheckbox: CheckBox by lazy { findViewById(R.id.debugging_seam_markers) }

    /** #360: the aggregated log lines and their note. */
    private val logNote: TextView by lazy { findViewById(R.id.debugging_log_note) }
    private val logLines: LogLinesListView by lazy { findViewById(R.id.debugging_log_lines) }
    private val logAdapter = LogLinesAdapter()
    private var loadScope: CoroutineScope? = null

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

    /** Last rendered effective retention state (on/off) — avoids re-rendering the slot per drag tick. */
    private var lastRetentionOn: Boolean? = null

    /** #362: a launch failed for this visit — the slot stays on the path text. */
    private var openFailed = false

    private val draft: SettingsDraft get() = SettingsDraft

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_debugging)
        applyActivityInsets(findViewById(R.id.debugging_root))
        installToastBubbles()

        settings = (application as PolishedRecognitionApp).settingsStore
        sessionFilesPath.text = getString(
            R.string.debugging_session_files_path,
            (application as PolishedRecognitionApp).audioEvidenceStore.rootDir.absolutePath
        )
        logLines.layoutParams = logLines.layoutParams.apply {
            height = resources.displayMetrics.heightPixels / 2
        }
        logLines.adapter = logAdapter
        logLines.requestLayout()

        setupListeners()
        reloadFromStore()
        loadLogLines()
    }

    /** Re-loads the slider from the effective value and refreshes the panels. */
    private fun reloadFromStore() {
        silenceDraftWatchers = true
        val position = SettingsValidation.evidenceRetentionPosition(draft, settings)
        evidenceRetentionSlider.max = EvidenceRetention.MAX_POSITION
        evidenceRetentionSlider.progress = position
        evidenceRetentionLabel.text = EvidenceRetention.labelFor(position)
        seamMarkersCheckbox.isChecked = SettingsValidation.seamMarkers(draft, settings)
        silenceDraftWatchers = false
        refreshExplorerSlot()
        refreshGeometryPanel()
        refreshSttPanel()
    }

    /**
     * #362/#360: the explorer slot under the slider. Mutually exclusive states:
     * retention off → the retention-off hint only; retention on and the
     * session-folder directory link resolves → the file-manager button only;
     * retention on and nothing resolves (or the launch failed) → the
     * session-folder path text only. Never writes anything.
     */
    private fun refreshExplorerSlot() {
        val position = SettingsValidation.evidenceRetentionPosition(draft, settings)
        val retentionOn = EvidenceRetention.secondsFor(position) > 0L
        lastRetentionOn = retentionOn
        retentionOffHint.visibility = if (retentionOn) View.GONE else View.VISIBLE
        val intent = if (retentionOn && !openFailed) sessionFilesIntent() else null
        val showButton = intent != null && directoryResolvable(intent)
        openButton.visibility = if (showButton) View.VISIBLE else View.GONE
        sessionFilesPath.visibility = if (retentionOn && !showButton) View.VISIBLE else View.GONE
    }

    /**
     * #362: the DocumentsUI directory link to the session folder
     * (`files/audio`). Returns `null` when the evidence root is not the
     * external app folder (the `filesDir` fallback of
     * `PolishedRecognitionApp.audioEvidenceStore` cannot be addressed by the
     * `primary:` URI) — the slot then shows the path text. No grant flags.
     */
    private fun sessionFilesIntent(): Intent? {
        val root = (application as PolishedRecognitionApp).audioEvidenceStore.rootDir
        return buildSessionFilesIntent(root, getExternalFilesDir(null), packageName)
    }

    /** #362: the only resolver guard — no allow/deny list, no package pin. */
    private fun directoryResolvable(intent: Intent): Boolean =
        testDirectoryResolvable?.invoke(intent)
            ?: (packageManager.resolveActivity(intent, 0) != null)

    /**
     * #360: reads the log folder on a background thread each time the screen
     * is created and renders the aggregated lines; the read is cancelled with
     * the screen. The folder comes from `PolishedRecognitionApp.logDir` and is
     * never created here. Independent of the retention slider.
     */
    private fun loadLogLines() {
        logNote.visibility = View.VISIBLE
        logNote.text = getString(R.string.debugging_log_loading)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        loadScope = scope
        val logDir = (application as PolishedRecognitionApp).logDir
        scope.launch {
            val result = withContext(Dispatchers.IO) { LogTimeline.read(logDir) }
            if (isFinishing || isDestroyed) return@launch
            renderLogLines(result)
        }
    }

    private fun renderLogLines(result: LogTimeline.Result) {
        logAdapter.submit(result.lines)
        when {
            result.lines.isEmpty() -> {
                logNote.visibility = View.VISIBLE
                logNote.text = getString(R.string.debugging_log_empty)
            }
            result.omittedCount > 0 -> {
                logNote.visibility = View.VISIBLE
                logNote.text = resources.getQuantityString(
                    R.plurals.debugging_log_omitted,
                    result.omittedCount,
                    result.omittedCount
                )
            }
            else -> {
                logNote.visibility = View.GONE
                logNote.text = ""
            }
        }
    }

    override fun onDestroy() {
        loadScope?.cancel()
        loadScope = null
        super.onDestroy()
    }

    /**
     * #351: renders the stored auto-sizer resolution. Read-only: builds one
     * [AutoSizingReport], writes no draft and no store key.
     */
    private fun refreshGeometryPanel() {
        // #351: read-only geometry panel.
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
                if (!silenceDraftWatchers && retentionOn != lastRetentionOn) refreshExplorerSlot()
            }

            override fun onStartTrackingTouch(bar: SeekBar?) = Unit

            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
        seamMarkersCheckbox.setOnCheckedChangeListener { _, checked ->
            if (!silenceDraftWatchers) draft.seamMarkers = checked
        }
        openButton.setOnClickListener {
            val intent = sessionFilesIntent() ?: return@setOnClickListener
            try {
                startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "no file manager for the session folder", e)
                openFailed = true
                refreshExplorerSlot()
            }
        }
    }

    internal companion object {
        /** #362: log tag for the launch failure. */
        private const val TAG = "DebuggingActivity"
        /** #362: test seam for the directory-intent resolution; `null` in production. */
        internal var testDirectoryResolvable: ((Intent) -> Boolean)? = null

        /**
         * #362: pure builder of the DocumentsUI directory link to the session
         * folder (`files/audio`). Returns `null` when there is no external app
         * folder or the root is not directly under it (the `filesDir` fallback
         * of `PolishedRecognitionApp.audioEvidenceStore` cannot be addressed
         * by the `primary:` URI). No grant flags.
         */
        internal fun buildSessionFilesIntent(
            root: File,
            external: File?,
            packageName: String,
        ): Intent? {
            if (external == null) return null
            if (root.parentFile?.canonicalPath != external.canonicalPath) return null
            val uri = DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Android/data/$packageName/files/${root.name}"
            )
            return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "vnd.android.document/directory")
        }
    }
}
