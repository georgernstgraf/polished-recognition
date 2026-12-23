package com.georgernstgraf.polishedrecognition.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.ConfigTransfer
import com.georgernstgraf.polishedrecognition.config.EvidenceRetention
import com.georgernstgraf.polishedrecognition.config.SttFragmentSizer
import com.georgernstgraf.polishedrecognition.config.SttLatencyProfile
import com.google.gson.JsonObject

/**
 * #212: the Advanced / Debugging sub-screen — fragment geometry (#124), the
 * Workbench FIFO depth (#172), compression, the live-preview kill switch
 * (#205), the audio-evidence retention slider (#142) and the cross-app keep
 * checkbox (#219) and the plaintext config export/import (#223), moved
 * verbatim from the old single-screen SettingsActivity (the transfer is
 * new). Edits land in [SettingsDraft].
 */
class AdvancedActivity : Activity() {

    private lateinit var settings: com.georgernstgraf.polishedrecognition.config.SettingsStore

    private val compressAudioCheckbox: CheckBox by lazy { findViewById(R.id.compress_audio) }
    /** #229: the dictation-transcript kill switch (read once per session since #230). */
    private val transcriptCheckbox: CheckBox by lazy { findViewById(R.id.ime_transcript) }
    /** #219: keep cross-app leftover takes in the Workbench. */
    private val crossAppKeepCheckbox: CheckBox by lazy { findViewById(R.id.cross_app_keep) }
    /** #327: duck other apps' audio instead of pausing it while capturing. */
    private val audioFocusDuckCheckbox: CheckBox by lazy { findViewById(R.id.audio_focus_duck) }
    /** #142: the 0→50-years log slider (0 = no retention, complete off). */
    private val evidenceRetentionSlider: SeekBar by lazy { findViewById(R.id.evidence_retention_slider) }
    private val evidenceRetentionLabel: TextView by lazy { findViewById(R.id.evidence_retention_label) }
    private val sliceAutoCheckbox: CheckBox by lazy { findViewById(R.id.slice_auto) }
    private val sliceSecondsField: EditText by lazy { findViewById(R.id.slice_seconds) }
    private val searchAutoCheckbox: CheckBox by lazy { findViewById(R.id.search_auto) }
    private val searchPercentField: EditText by lazy { findViewById(R.id.search_percent) }
    /** #172: Workbench FIFO depth (epic #166 D2). */
    private val workbenchFifoSizeField: EditText by lazy { findViewById(R.id.workbench_fifo_size) }
    /** #223: the plaintext config transfer buttons. */
    private val configExportButton: Button by lazy { findViewById(R.id.config_export) }
    private val configImportButton: Button by lazy { findViewById(R.id.config_import) }

    /** Guards the programmatic loads: only USER edits write the draft. */
    private var silenceDraftWatchers = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_advanced)
        applyActivityInsets(findViewById(R.id.advanced_root))

        settings = (application as PolishedRecognitionApp).settingsStore

        setupListeners()
        reloadFromStore()
    }

    /** Re-loads every control from the persisted config (create + after an import, #223). */
    private fun reloadFromStore() {
        silenceDraftWatchers = true
        loadToggles()
        loadRetentionSlider()
        loadGlobalNumbers()
        loadFragmentGeometry()
        silenceDraftWatchers = false
    }

    private val draft: SettingsDraft get() = SettingsDraft

    private fun setupListeners() {
        compressAudioCheckbox.setOnCheckedChangeListener { _, checked ->
            if (!silenceDraftWatchers) draft.compressAudio = checked
            // The resolved values depend on provider + model + FORMAT — the format
            // is switched on this very screen, so re-resolve when it flips.
            refreshAutoValues()
        }
        transcriptCheckbox.setOnCheckedChangeListener { _, checked ->
            if (!silenceDraftWatchers) draft.imeTranscript = checked
        }
        crossAppKeepCheckbox.setOnCheckedChangeListener { _, checked ->
            if (!silenceDraftWatchers) draft.crossAppKeep = checked
        }
        audioFocusDuckCheckbox.setOnCheckedChangeListener { _, checked ->
            if (!silenceDraftWatchers) draft.audioFocusDuck = checked
        }

        evidenceRetentionSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                evidenceRetentionLabel.text = EvidenceRetention.labelFor(progress)
                if (!silenceDraftWatchers) draft.evidenceRetentionPosition = progress
            }

            override fun onStartTrackingTouch(bar: SeekBar?) = Unit

            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })

        // #124: the auto checkboxes own the fields — checked = locked, showing
        // the RESOLVED value in grey; unchecking keeps that value as the start.
        sliceAutoCheckbox.setOnCheckedChangeListener { _, checked ->
            if (!silenceDraftWatchers) {
                draft.sliceAuto = checked
                // Unchecking keeps the displayed (resolved) value as the editable
                // start — it must enter the draft, or the back-exit would
                // validate an EMPTY manual field instead of the shown one.
                if (!checked) draft.sliceSeconds = sliceSecondsField.text.toString()
            }
            setFieldLocked(sliceSecondsField, checked)
        }
        searchAutoCheckbox.setOnCheckedChangeListener { _, checked ->
            if (!silenceDraftWatchers) {
                draft.searchAuto = checked
                if (!checked) draft.searchPercent = searchPercentField.text.toString()
            }
            setFieldLocked(searchPercentField, checked)
        }

        sliceSecondsField.addTextChangedListener(clearErrorWatcher { draft.sliceSeconds = it })
        searchPercentField.addTextChangedListener(clearErrorWatcher { draft.searchPercent = it })
        // #172: clear the red error as soon as the user corrects the value.
        workbenchFifoSizeField.addTextChangedListener(clearErrorWatcher { draft.workbenchFifoSize = it })

        // #223: the plaintext config transfer.
        configExportButton.setOnClickListener { showExportWarning() }
        configImportButton.setOnClickListener { startImportPicker() }
    }

    /** TextWatcher that writes the raw text into the draft. */
    private fun clearErrorWatcher(write: (String) -> Unit): TextWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            if (!silenceDraftWatchers) write(s?.toString() ?: "")
        }
        override fun afterTextChanged(s: Editable?) {}
    }

    private fun loadToggles() {
        compressAudioCheckbox.isChecked = SettingsValidation.compressAudio(draft, settings)
        transcriptCheckbox.isChecked = SettingsValidation.imeTranscript(draft, settings)
        crossAppKeepCheckbox.isChecked = SettingsValidation.crossAppKeep(draft, settings)
        audioFocusDuckCheckbox.isChecked = SettingsValidation.audioFocusDuck(draft, settings)
    }

    /** #142: the retention slider — the label tracks the position. */
    private fun loadRetentionSlider() {
        evidenceRetentionSlider.max = EvidenceRetention.MAX_POSITION
        val retentionPosition = SettingsValidation.evidenceRetentionPosition(draft, settings)
        evidenceRetentionSlider.progress = retentionPosition
        evidenceRetentionLabel.text = EvidenceRetention.labelFor(retentionPosition)
    }

    private fun loadGlobalNumbers() {
        workbenchFifoSizeField.setText(SettingsValidation.fifoText(draft, settings))
    }

    /**
     * #124: loads the fragment geometry. Auto (the default) shows the
     * RESOLVED value in grey — the same value the next session will use, from
     * the auto-sizer or the adaptive percentage rule. Unchecking auto keeps
     * that value as the editable starting point.
     */
    private fun loadFragmentGeometry() {
        sliceAutoCheckbox.isChecked = SettingsValidation.sliceAuto(draft, settings)
        searchAutoCheckbox.isChecked = SettingsValidation.searchAuto(draft, settings)
        val sliceText = SettingsValidation.sliceSecondsText(draft, settings)
        if (sliceText.isNotEmpty()) sliceSecondsField.setText(sliceText)
        val searchText = SettingsValidation.searchPercentText(draft, settings)
        if (searchText.isNotEmpty()) searchPercentField.setText(searchText)
        refreshAutoValues()
    }

    /** Re-resolves the grey auto values (provider/model/format dependent). */
    private fun refreshAutoValues() {
        val sizer = SttFragmentSizer(settings)
        if (sliceAutoCheckbox.isChecked) {
            val slice = sizer.sliceSeconds() ?: SttLatencyProfile.BOOTSTRAP_SLICE_SECONDS
            sliceSecondsField.setText(SettingsValidation.formatNumber(slice.toFloat()))
        }
        if (searchAutoCheckbox.isChecked) {
            val percent = sizer.searchPercent() ?: SttLatencyProfile.BOOTSTRAP_SEARCH_PERCENT
            searchPercentField.setText(SettingsValidation.formatNumber(percent.toFloat()))
        }
        setFieldLocked(sliceSecondsField, sliceAutoCheckbox.isChecked)
        setFieldLocked(searchPercentField, searchAutoCheckbox.isChecked)
    }

    private fun setFieldLocked(field: EditText, locked: Boolean) {
        field.isEnabled = !locked
        // #160: never take the theme colour as an Int — an OEM night skin resolves these
        // attributes to a ColorStateList, whose resource id would be read as ARGB (alpha
        // 0x01) and made the field invisible.
        val colors = themeColorStateList(
            if (locked) android.R.attr.textColorTertiary else android.R.attr.textColorPrimary
        )
        // Locked = read-only display of the resolved value. `isEnabled = false` makes the
        // selector apply its DISABLED entry on top, which stacks a second dimming on the
        // already-secondary tertiary colour (measured 2.12:1 on the OnePlus in dark mode).
        // Take the enabled variant so the greyed value stays readable.
        val state = if (locked) intArrayOf(android.R.attr.state_enabled) else field.drawableState
        field.setTextColor(colors.getColorForState(state, colors.defaultColor))
    }

    // ------------------------------------------------------------- config transfer (#223)

    /**
     * The export warning BEFORE the SAF dialog: the file will contain the API
     * keys in plaintext (the suggested file name carries the second warning).
     * Nothing is written until the user confirms here AND picks a target.
     */
    private fun showExportWarning() {
        AlertDialog.Builder(this)
            .setTitle(R.string.config_export_title)
            .setMessage(R.string.config_export_warning)
            .setPositiveButton(android.R.string.ok) { _, _ -> startExportPicker() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun startExportPicker() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = ConfigTransfer.MIME_TYPE
            putExtra(Intent.EXTRA_TITLE, ConfigTransfer.SUGGESTED_FILE_NAME)
        }
        runCatching { startActivityForResult(intent, REQUEST_EXPORT) }
            .onFailure { reportExportFailure(it) }
    }

    private fun exportTo(uri: Uri?) {
        if (uri == null) return
        runCatching {
            val json = ConfigTransfer.exportJson(this)
            val count = ConfigTransfer.settingsCount(json)
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(ConfigTransfer.pretty(json).toByteArray(Charsets.UTF_8))
            } ?: throw ConfigTransfer.TransferException("cannot open the target file")
            Toasts.show(
                this,
                resources.getQuantityString(
                    R.plurals.config_exported_settings,
                    count,
                    count
                )
            )
        }.onFailure { reportExportFailure(it) }
    }

    private fun reportExportFailure(cause: Throwable) {
        Log.w(TAG, "config export failed", cause)
        Toasts.show(this, getString(R.string.config_export_failed, cause.message ?: "unknown error"))
    }

    /**
     * The SAF open-document picker — the filters are deliberately loose (an
     * all-files picker; the file is validated by CONTENT after the pick,
     * before the replace-all confirmation shows).
     */
    private fun startImportPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        runCatching { startActivityForResult(intent, REQUEST_IMPORT) }
            .onFailure { reportImportFailure(it) }
    }

    /**
     * Reads and validates the picked file FIRST (a malformed file fails with
     * a toast, before any "everything is replaced" warning), then asks for
     * the explicit replace-all confirmation.
     */
    private fun readImport(uri: Uri?) {
        if (uri == null) return
        val json = runCatching { readImportDocument(uri) }
            .getOrElse { reportImportFailure(it); return }
        runCatching { ConfigTransfer.validate(json) }
            .getOrElse { reportImportFailure(it); return }
        AlertDialog.Builder(this)
            .setTitle(R.string.config_import_title)
            .setMessage(R.string.config_import_warning)
            .setPositiveButton(android.R.string.ok) { _, _ -> applyImport(json) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun applyImport(json: JsonObject) {
        runCatching {
            val count = ConfigTransfer.importJson(this, json)
            // The imported config must not be overwritten by the pending
            // edits of this Settings visit — replace-all discards them, and
            // the screen re-loads from the persisted values.
            SettingsDraft.clear()
            reloadFromStore()
            Toasts.show(
                this,
                resources.getQuantityString(
                    R.plurals.config_imported_settings,
                    count,
                    count
                )
            )
        }.onFailure { reportImportFailure(it) }
    }

    private fun readImportDocument(uri: Uri): JsonObject {
        val text = contentResolver.openInputStream(uri)?.use { stream ->
            stream.bufferedReader().readText()
        } ?: throw ConfigTransfer.TransferException("cannot open the selected file")
        return com.google.gson.JsonParser().parse(text).asJsonObject
    }

    private fun reportImportFailure(cause: Throwable) {
        Log.w(TAG, "config import failed", cause)
        Toasts.show(this, getString(R.string.config_import_failed, cause.message ?: "unknown error"))
    }

    // The classic Activity result route — no androidx ActivityResult API
    // exists in this Material-free app (plain Activity, #61).
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQUEST_EXPORT -> if (resultCode == RESULT_OK) exportTo(data?.data)
            REQUEST_IMPORT -> if (resultCode == RESULT_OK) readImport(data?.data)
        }
    }

    companion object {
        private const val TAG = "AdvancedActivity"
        private const val REQUEST_EXPORT = 2231
        private const val REQUEST_IMPORT = 2232
    }
}
