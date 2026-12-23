package com.georgernstgraf.polishedrecognition.ui

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.widget.CheckBox
import android.widget.EditText
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.ConfigTransfer
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import android.os.Looper
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlertDialog
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * #212: the AdvancedActivity tests — the fragment-geometry auto/lock
 * mechanics, the FIFO field (default 3, #172) and the prune-on-apply.
 */
@RunWith(RobolectricTestRunner::class)
class AdvancedActivityTest {

    private lateinit var store: SettingsStore

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("polished_recognition_settings", 0)

    @Before
    fun setUp() {
        store = (RuntimeEnvironment.getApplication() as PolishedRecognitionApp).settingsStore
        prefs().edit().clear().commit()
        secretsPrefs().edit().clear().commit()
        promptsPrefs().edit().clear().commit()
        SettingsDraft.clear()
    }

    @After
    fun tearDown() {
        prefs().edit().clear().commit()
        secretsPrefs().edit().clear().commit()
        promptsPrefs().edit().clear().commit()
        SettingsDraft.clear()
        File(RuntimeEnvironment.getApplication().filesDir, DictationStore.DIR_NAME)
            .deleteRecursively()
    }

    private fun secretsPrefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences(SettingsStore.SECRETS_PREFS_NAME, 0)

    private fun promptsPrefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("polished_recognition_prompts", 0)

    private fun launch(): AdvancedActivity =
        Robolectric.buildActivity(AdvancedActivity::class.java).setup().get()

    private fun AdvancedActivity.field(id: Int): EditText = findViewById(id)
    private fun AdvancedActivity.checkbox(id: Int): CheckBox = findViewById(id)

    @Test
    fun `the fifo field shows the default 3 and edits land in the draft`() {
        val activity = launch()
        assertThat(activity.field(R.id.workbench_fifo_size).text.toString()).isEqualTo("3")
        assertThat(SettingsDraft.workbenchFifoSize).isNull()

        activity.field(R.id.workbench_fifo_size).setText("5")
        assertThat(SettingsDraft.workbenchFifoSize).isEqualTo("5")
        assertThat(store.workbenchFifoSize).isEqualTo(3) // not written by the sub-screen
    }

    @Test
    fun `auto checkboxes write the draft and unchecking keeps the resolved value`() {
        val activity = launch()
        // Auto is the default: the field shows the resolved bootstrap value.
        assertThat(activity.checkbox(R.id.slice_auto).isChecked).isTrue()
        val resolved = activity.field(R.id.slice_seconds).text.toString()
        assertThat(resolved).isNotEmpty()
        assertThat(activity.field(R.id.slice_seconds).isEnabled).isFalse()

        activity.checkbox(R.id.slice_auto).isChecked = false

        assertThat(SettingsDraft.sliceAuto).isFalse()
        // The displayed value became the editable start AND the pending value.
        assertThat(activity.field(R.id.slice_seconds).isEnabled).isTrue()
        assertThat(SettingsDraft.sliceSeconds).isEqualTo(resolved)
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .doesNotContain(SettingsValidation.CHECK_SLICE_SECONDS)
    }

    @Test
    fun `toggles write the draft without touching the store`() {
        val activity = launch()
        activity.checkbox(R.id.compress_audio).isChecked = true

        assertThat(SettingsDraft.compressAudio).isTrue()
        assertThat(store.compressAudio).isFalse()
    }

    /** #219: the cross-app keep checkbox follows the same draft/apply flow. */
    @Test
    fun `cross-app keep writes the draft without touching the store`() {
        val activity = launch()
        // Default ON.
        assertThat(activity.checkbox(R.id.cross_app_keep).isChecked).isTrue()

        activity.checkbox(R.id.cross_app_keep).isChecked = false

        assertThat(SettingsDraft.crossAppKeep).isFalse()
        assertThat(store.crossAppKeep).isTrue()

        // And the apply persists it.
        SettingsValidation.apply(
            RuntimeEnvironment.getApplication(),
            SettingsDraft,
            store,
            promptStore(),
            emptySet()
        )
        assertThat(store.crossAppKeep).isFalse()
    }

    /** #327: the audio-focus duck checkbox follows the same draft/apply flow. */
    @Test
    fun `audio focus duck writes the draft without touching the store`() {
        val activity = launch()
        // Default OFF (hard pause, #315).
        assertThat(activity.checkbox(R.id.audio_focus_duck).isChecked).isFalse()

        activity.checkbox(R.id.audio_focus_duck).isChecked = true

        assertThat(SettingsDraft.audioFocusDuck).isTrue()
        assertThat(store.audioFocusDuck).isFalse()

        // And the apply persists it.
        SettingsValidation.apply(
            RuntimeEnvironment.getApplication(),
            SettingsDraft,
            store,
            promptStore(),
            emptySet()
        )
        assertThat(store.audioFocusDuck).isTrue()

        // #327 review B1: a fresh screen reloads the persisted state (checklist 14).
        SettingsDraft.clear()
        val reloaded = launch()
        assertThat(reloaded.checkbox(R.id.audio_focus_duck).isChecked).isTrue()
    }

    /** #172: shrinking the cap prunes the dictation store ON APPLY. */
    @Test
    fun `fifo prune runs on apply when the cap shrinks`() {
        val context = RuntimeEnvironment.getApplication()
        val seeded = DictationStore(context, fifoSize = { 10 })
        repeat(4) { seeded.append("d-$it") }

        SettingsDraft.workbenchFifoSize = "2"
        SettingsValidation.apply(context, SettingsDraft, store, promptStore(), emptySet())

        assertThat(store.workbenchFifoSize).isEqualTo(2)
        assertThat(DictationStore(context).loadAll()).hasSize(2)
    }

    @Test
    fun `retention slider edits land in the draft as the position`() {
        val activity = launch()
        val slider = activity.findViewById<android.widget.SeekBar>(R.id.evidence_retention_slider)
        slider.progress = 4

        assertThat(SettingsDraft.evidenceRetentionPosition).isEqualTo(4)
    }

    // ------------------------------------------------- config transfer (#223)

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Confirms the latest shown dialog (the platform dispatches the button
     *  click via a Handler — the looper must idle first). */
    private fun confirmLatestDialog(): Boolean {
        val dialog = ShadowAlertDialog.getLatestAlertDialog() ?: return false
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        return true
    }

    private fun registerStream(uri: Uri, body: String) {
        shadowOf(RuntimeEnvironment.getApplication().contentResolver).registerInputStream(
            uri,
            ByteArrayInputStream(body.toByteArray(StandardCharsets.UTF_8))
        )
    }

    /** #223: the export flow warns about the plaintext keys, then opens SAF create. */
    @Test
    fun `export confirms the plaintext warning and starts the create-document picker`() {
        val activity = launch()

        activity.findViewById<android.widget.Button>(R.id.config_export).performClick()
        idle()
        assertThat(confirmLatestDialog()).isTrue()

        val started = shadowOf(activity).nextStartedActivity
        assertThat(started.action).isEqualTo(Intent.ACTION_CREATE_DOCUMENT)
        assertThat(started.type).isEqualTo(ConfigTransfer.MIME_TYPE)
        // The suggested file name is the second plaintext warning.
        assertThat(started.getStringExtra(Intent.EXTRA_TITLE))
            .isEqualTo(ConfigTransfer.SUGGESTED_FILE_NAME)
    }

    /** #223: the import flow — SAF open, file validated BEFORE the confirmation,
     *  then a REPLACE-ALL that discards the pending draft and re-loads the screen. */
    @Test
    fun `import replaces the whole config after the confirmation`() {
        // The exported config, produced by the REAL exporter.
        store.sttProvider = SttProviderConfig(
            displayName = "STT",
            baseUrl = "https://stt.example/v1",
            apiToken = "imported-secret",
            model = "whisper-1"
        )
        store.compressAudio = true
        store.workbenchFifoSize = 9
        val exported = ConfigTransfer.exportJson(RuntimeEnvironment.getApplication()).toString()

        // A different config + a pending draft edit are on the device now.
        prefs().edit().clear().commit()
        secretsPrefs().edit().clear().commit()
        store.sttProvider = SttProviderConfig(
            displayName = "Old",
            baseUrl = "https://old.example/v1",
            apiToken = "old-secret",
            model = "old"
        )
        SettingsDraft.compressAudio = false

        val activity = launch()
        val uri = Uri.parse("content://config/config.json")
        registerStream(uri, exported)

        activity.findViewById<android.widget.Button>(R.id.config_import).performClick()
        idle()
        val picker = shadowOf(activity).nextStartedActivity
        assertThat(picker.action).isEqualTo(Intent.ACTION_OPEN_DOCUMENT)
        shadowOf(activity).receiveResult(
            picker,
            android.app.Activity.RESULT_OK,
            Intent().setData(uri)
        )

        // The file was validated BEFORE the replace-all warning shows.
        assertThat(confirmLatestDialog()).isTrue()

        assertThat(store.sttProvider!!.displayName).isEqualTo("STT")
        assertThat(store.sttProvider!!.apiToken).isEqualTo("imported-secret")
        assertThat(store.compressAudio).isTrue()
        assertThat(store.workbenchFifoSize).isEqualTo(9)
        // The old config is gone (replace-all)...
        assertThat(store.vaultTokenFor("https://old.example/v1")).isNull()
        // ...the pending draft was discarded, and the screen re-loaded.
        assertThat(SettingsDraft.compressAudio).isNull()
        assertThat(activity.field(R.id.workbench_fifo_size).text.toString()).isEqualTo("9")
    }

    /** #223: a malformed file fails BEFORE the confirmation — nothing is replaced. */
    @Test
    fun `import of a malformed file shows no confirmation and changes nothing`() {
        val activity = launch()
        val uri = Uri.parse("content://config/broken.json")
        registerStream(uri, """{"version":99,"files":{}}""")

        activity.findViewById<android.widget.Button>(R.id.config_import).performClick()
        idle()
        val picker = shadowOf(activity).nextStartedActivity
        shadowOf(activity).receiveResult(
            picker,
            android.app.Activity.RESULT_OK,
            Intent().setData(uri)
        )

        assertThat(ShadowAlertDialog.getLatestAlertDialog()).isNull()
        assertThat(store.sttProvider).isNull()

        // And a GARBAGE file (no JSON at all) behaves the same.
        val garbage = Uri.parse("content://config/garbage.json")
        registerStream(garbage, "not json at all")
        activity.findViewById<android.widget.Button>(R.id.config_import).performClick()
        idle()
        val garbagePicker = shadowOf(activity).nextStartedActivity
        shadowOf(activity).receiveResult(
            garbagePicker,
            android.app.Activity.RESULT_OK,
            Intent().setData(garbage)
        )
        assertThat(ShadowAlertDialog.getLatestAlertDialog()).isNull()
        assertThat(store.sttProvider).isNull()
    }

    private fun promptStore() = (RuntimeEnvironment.getApplication() as PolishedRecognitionApp).promptStore
}
