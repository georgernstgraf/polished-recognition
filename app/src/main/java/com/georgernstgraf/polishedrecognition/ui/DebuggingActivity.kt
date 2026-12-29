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
import com.georgernstgraf.polishedrecognition.pipeline.EvidenceLogs

/**
 * #348: the Debugging sub-screen — the audio-evidence retention slider
 * (moved verbatim from [AdvancedActivity], view ids unchanged, #212 pattern)
 * and the read-only log viewer over the evidence root.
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
    }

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
