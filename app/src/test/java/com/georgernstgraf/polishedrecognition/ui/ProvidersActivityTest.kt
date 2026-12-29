package com.georgernstgraf.polishedrecognition.ui

import android.widget.Button
import android.widget.EditText
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.api.dto.ModelEntry
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttModelListPolicy.FetchResult
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowToast

/**
 * #212: the ProvidersActivity tests — field ids, draft-not-prefs semantics,
 * the preset overwrite behavior and the token secret-file separation.
 */
@RunWith(RobolectricTestRunner::class)
class ProvidersActivityTest {

    private lateinit var store: SettingsStore
    private lateinit var presets: com.georgernstgraf.polishedrecognition.config.ProviderPresetLoader

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("polished_recognition_settings", 0)

    @Before
    fun setUp() {
        store = (RuntimeEnvironment.getApplication() as PolishedRecognitionApp).settingsStore
        presets = (RuntimeEnvironment.getApplication() as PolishedRecognitionApp).providerPresetLoader
        prefs().edit().clear().commit()
        SettingsDraft.clear()
    }

    @After
    fun tearDown() {
        ProvidersActivity.testModelFetcher = null
        prefs().edit().clear().commit()
        SettingsDraft.clear()
    }

    private fun launch(): ProvidersActivity =
        Robolectric.buildActivity(ProvidersActivity::class.java).setup().get()

    private fun ProvidersActivity.field(id: Int): EditText = findViewById(id)

    @Test
    fun `fields are loaded from the stored provider config`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        val activity = launch()

        assertThat(activity.field(R.id.stt_url).text.toString()).isEqualTo("https://seed.example/v1")
        assertThat(activity.field(R.id.stt_token).text.toString()).isEqualTo("t")
        assertThat(activity.field(R.id.stt_model).text.toString()).isEqualTo("seed-model")
    }

    @Test
    fun `edits land in the draft and never in the prefs`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        val activity = launch()
        // Reading the config once may MIGRATE a legacy in-JSON token into the
        // secrets file (the #101 behavior) — compare against the post-read
        // JSON, which is the stable state the edits must not touch.
        val beforeEdits = prefs().getString("stt_provider", null)!!

        activity.field(R.id.stt_url).setText("https://changed.example/v1")
        activity.field(R.id.stt_model).setText("changed-model")
        activity.field(R.id.stt_token).setText("changed-token")

        assertThat(SettingsDraft.sttUrl).isEqualTo("https://changed.example/v1")
        assertThat(SettingsDraft.sttModel).isEqualTo("changed-model")
        assertThat(SettingsDraft.sttToken).isEqualTo("changed-token")
        // The store was NOT written by the sub-screen (only the apply does).
        assertThat(prefs().getString("stt_provider", null)).isEqualTo(beforeEdits)
    }

    @Test
    fun `a pending draft value wins over the store on entry`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        SettingsDraft.sttUrl = "https://other.example/v1"
        val activity = launch()

        assertThat(activity.field(R.id.stt_url).text.toString()).isEqualTo("https://other.example/v1")
    }

    @Test
    fun `no provider config and no draft shows empty fields`() {
        val activity = launch()
        assertThat(activity.field(R.id.stt_url).text.toString()).isEmpty()
        assertThat(activity.field(R.id.llm_url).text.toString()).isEmpty()
        assertThat(SettingsDraft.isEmpty).isTrue()
    }

    @Test
    fun `selecting a preset overwrites the URL and clears the model`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        val activity = launch()
        val presetName = presets.sttPresetNames().first()
        val position = (0 until activity.findViewById<android.widget.AutoCompleteTextView>(R.id.stt_provider).adapter.count)
            .first { activity.findViewById<android.widget.AutoCompleteTextView>(R.id.stt_provider).adapter.getItem(it) == presetName }

        activity.findViewById<android.widget.AutoCompleteTextView>(R.id.stt_provider)
            .onItemClickListener!!.onItemClick(null, null, position, position.toLong())

        assertThat(activity.field(R.id.stt_url).text.toString())
            .isEqualTo(presets.findSttPreset(presetName)!!.base_url)
        assertThat(SettingsDraft.sttProviderName).isEqualTo(presetName)
        // The model field was cleared with the provider switch (old behavior).
        assertThat(activity.field(R.id.stt_model).text.toString()).isEmpty()
        assertThat(SettingsDraft.sttModel).isEmpty()
    }

    // ---- #153: the conditional reasoning-effort spinner -----------------------

    @Test
    fun `reasoning row stays hidden when the model has no capability info`() {
        prefs().edit().putString("llm_provider", LLM_SEED).commit()
        store.setLlmModels("https://seedllm.example/v1", listOf("seed-llm-model"))
        val activity = launch()

        assertThat(activity.findViewById<android.widget.AutoCompleteTextView>(R.id.llm_reasoning_effort).visibility)
            .isEqualTo(android.view.View.GONE)
        // And nothing is pending — a provider that says nothing sends nothing.
        assertThat(SettingsDraft.isEmpty).isTrue()
    }

    @Test
    fun `reasoning spinner offers exactly the communicated levels and starts unselected`() {
        prefs().edit().putString("llm_provider", LLM_SEED).commit()
        store.setLlmModels(
            "https://seedllm.example/v1",
            listOf("seed-llm-model"),
            reasoningEfforts = mapOf("seed-llm-model" to listOf("low", "high", "max"))
        )
        val activity = launch()
        val spinner = activity.findViewById<android.widget.AutoCompleteTextView>(R.id.llm_reasoning_effort)

        assertThat(spinner.visibility).isEqualTo(android.view.View.VISIBLE)
        assertThat((0 until spinner.adapter.count).map { spinner.adapter.getItem(it) as String })
            .containsExactly("low", "high", "max").inOrder()
        // No preselection: an untouched row sends nothing (the provider's own
        // default applies) — there is no synthetic "default" entry.
        assertThat(spinner.text.toString()).isEmpty()
        assertThat(SettingsDraft.llmReasoningEffort).isNull()
    }

    @Test
    fun `picking a reasoning level writes the draft and never the prefs`() {
        prefs().edit().putString("llm_provider", LLM_SEED).commit()
        store.setLlmModels(
            "https://seedllm.example/v1",
            listOf("seed-llm-model"),
            reasoningEfforts = mapOf("seed-llm-model" to listOf("low", "high", "max"))
        )
        val activity = launch()
        val spinner = activity.findViewById<android.widget.AutoCompleteTextView>(R.id.llm_reasoning_effort)
        val beforeEdits = prefs().getString("llm_provider", null)!!

        val position = (0 until spinner.adapter.count).first { spinner.adapter.getItem(it) == "high" }
        spinner.onItemClickListener!!.onItemClick(null, null, position, position.toLong())

        assertThat(SettingsDraft.llmReasoningEffort).isEqualTo("high")
        assertThat(prefs().getString("llm_provider", null)).isEqualTo(beforeEdits)
    }

    @Test
    fun `switching the model to one without levels clears the pending choice`() {
        prefs().edit().putString("llm_provider", LLM_SEED).commit()
        store.setLlmModels(
            "https://seedllm.example/v1",
            listOf("seed-llm-model", "plain-model"),
            reasoningEfforts = mapOf("seed-llm-model" to listOf("low", "high", "max"))
        )
        val activity = launch()
        val spinner = activity.findViewById<android.widget.AutoCompleteTextView>(R.id.llm_reasoning_effort)
        val position = (0 until spinner.adapter.count).first { spinner.adapter.getItem(it) == "high" }
        spinner.onItemClickListener!!.onItemClick(null, null, position, position.toLong())
        assertThat(SettingsDraft.llmReasoningEffort).isEqualTo("high")

        // The user picks a model whose cached entry carries no levels — the
        // row disappears and the stale choice must not survive it.
        activity.field(R.id.llm_model).setText("plain-model")

        assertThat(spinner.visibility).isEqualTo(android.view.View.GONE)
        assertThat(SettingsDraft.llmReasoningEffort).isNull()
    }

    // ---- #214: editing a field clears its own stale error ---------------------

    @Test
    fun `editing the token clears its stale error (#214)`() {
        prefs().edit().putString("llm_provider", LLM_SEED).commit()
        val activity = launch()
        activity.field(R.id.llm_token).error = "HTTP 400: stale failure"

        activity.field(R.id.llm_token).setText("correct-token")

        assertThat(activity.field(R.id.llm_token).error).isNull()
    }

    @Test
    fun `editing one field leaves other fields' errors untouched (#214)`() {
        prefs().edit().putString("llm_provider", LLM_SEED).commit()
        val activity = launch()
        activity.field(R.id.llm_token).error = "stale"
        activity.field(R.id.llm_url).error = "stale-url"

        activity.field(R.id.llm_token).setText("correct-token")

        assertThat(activity.field(R.id.llm_token).error).isNull()
        assertThat(activity.field(R.id.llm_url).error).isEqualTo("stale-url")
    }

    @Test
    fun `the silenced programmatic load clears neither draft nor error (#214)`() {
        prefs().edit().putString("llm_provider", LLM_SEED).commit()
        SettingsDraft.llmToken = "pending-draft"
        val activity = launch()

        // loadFields ran silenced: the draft value is re-displayed, no draft
        // churn, and (nothing had set an error) none appears.
        assertThat(activity.field(R.id.llm_token).text.toString()).isEqualTo("pending-draft")
        assertThat(SettingsDraft.llmToken).isEqualTo("pending-draft")
        assertThat(activity.field(R.id.llm_token).error).isNull()
    }

    // ---- #214: the token field follows the provider URL -----------------------

    @Test
    fun `a url change refills the token field from the vault (#214)`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        val activity = launch()
        // the launch read seeded the vault for the seed endpoint
        assertThat(activity.field(R.id.stt_token).text.toString()).isEqualTo("t")

        // switching to an endpoint the vault does not know EMPTIES the field —
        // the previous provider's token must not leak into the new one —
        // and a fiddled (unvalidated) token never survives the switch.
        activity.field(R.id.stt_token).setText("fiddled")
        activity.field(R.id.stt_url).setText("https://other.example/v1")
        activity.field(R.id.stt_url).requestFocus()
        activity.field(R.id.stt_url).clearFocus()

        assertThat(activity.field(R.id.stt_token).text.toString()).isEmpty()
        assertThat(SettingsDraft.sttToken).isEmpty()

        // returning — even via a trailing-slash variant — restores the token
        activity.field(R.id.stt_url).setText("https://SEED.example/v1/")
        activity.field(R.id.stt_url).requestFocus()
        activity.field(R.id.stt_url).clearFocus()

        assertThat(activity.field(R.id.stt_token).text.toString()).isEqualTo("t")
        assertThat(SettingsDraft.sttToken).isEqualTo("t")
    }

    @Test
    fun `selecting a preset fills the token from the vault when known (#214)`() {
        val presetName = presets.sttPresetNames().first()
        val presetUrl = presets.findSttPreset(presetName)!!.base_url
        // the endpoint was configured before: its token is in the vault
        store.sttProvider = com.georgernstgraf.polishedrecognition.config.SttProviderConfig(
            displayName = presetName,
            baseUrl = presetUrl,
            apiToken = "vault-token",
            model = "m"
        )
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        val activity = launch()
        val dropdown = activity.findViewById<android.widget.AutoCompleteTextView>(R.id.stt_provider)
        val position = (0 until dropdown.adapter.count)
            .first { dropdown.adapter.getItem(it) == presetName }

        dropdown.onItemClickListener!!.onItemClick(null, null, position, position.toLong())

        assertThat(activity.field(R.id.stt_url).text.toString()).isEqualTo(presetUrl)
        assertThat(activity.field(R.id.stt_token).text.toString()).isEqualTo("vault-token")
        assertThat(SettingsDraft.sttToken).isEqualTo("vault-token")
    }

    // ---- #215: typed model names are accepted (no blocking field error) -------

    @Test
    fun `focus loss on a typed model outside the list sets no error (#215)`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        store.setSttModels("https://seed.example/v1", listOf("seed-model"))
        try {
            val activity = launch()
            val model = activity.findViewById<android.widget.AutoCompleteTextView>(R.id.stt_model)
            model.setText("typed-model")
            model.requestFocus()
            model.clearFocus()

            assertThat(model.error).isNull()
            assertThat(SettingsDraft.sttModel).isEqualTo("typed-model")
        } finally {
            store.setSttModels("https://seed.example/v1", emptyList())
        }
    }

    @Test
    fun `focus loss on an empty model still sets the select-or-enter error (#215)`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        val activity = launch()
        val model = activity.findViewById<android.widget.AutoCompleteTextView>(R.id.stt_model)
        model.setText("")
        model.requestFocus()
        model.clearFocus()

        assertThat(model.error.toString()).isEqualTo(activity.getString(R.string.select_or_enter_model))
    }

    // ---- #349: cached model list offers no :batch ids --------------------------

    @Test
    fun `stt model dropdown from a cached list offers no batch suffix id`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        store.setSttModels("https://seed.example/v1", listOf("seed-model", "foo:batch"))
        try {
            val activity = launch()
            val model = activity.findViewById<android.widget.AutoCompleteTextView>(R.id.stt_model)

            assertThat((0 until model.adapter.count).map { model.adapter.getItem(it) as String })
                .containsExactly("seed-model")
        } finally {
            store.setSttModels("https://seed.example/v1", emptyList())
        }
    }

    // ---- #338: endpoints without a /models route ------------------------------

    @Test
    fun `validate stt with a 404 listing shows the model hint and writes no cache`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        var calls = 0
        ProvidersActivity.testModelFetcher = fakeFetcher(
            stt = {
                calls++
                FetchResult.ListingUnavailable(404)
            }
        )
        val activity = launch()
        val tokenField = activity.field(R.id.stt_token)
        tokenField.error = "stale error"
        ShadowToast.reset()

        activity.findViewById<Button>(R.id.validate_stt).performClick()
        awaitToast(activity.getString(R.string.model_list_unavailable, 404))

        assertThat(calls).isEqualTo(1)
        assertThat(tokenField.error).isNull()
        // The typed model name survives and the model cache stays empty.
        assertThat(activity.field(R.id.stt_model).text.toString()).isEqualTo("seed-model")
        assertThat(store.getSttModels("https://seed.example/v1")).isEmpty()
        assertThat(ShadowToast.getTextOfLatestToast()).doesNotContain("seed-model")
    }

    @Test
    fun `validate stt with a 401 listing keeps the token field error`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        ProvidersActivity.testModelFetcher = fakeFetcher(
            stt = { FetchResult.Failure("HTTP 401: unauthorized") }
        )
        val activity = launch()
        val tokenField = activity.field(R.id.stt_token)
        ShadowToast.reset()

        val button = activity.findViewById<Button>(R.id.validate_stt)
        button.performClick()
        awaitButtonEnabled(button)

        assertThat(tokenField.error.toString()).isEqualTo("HTTP 401: unauthorized")
        assertThat(store.getSttModels("https://seed.example/v1")).isEmpty()
    }

    @Test
    fun `fetch llm models with a 404 listing shows the model hint and writes no cache`() {
        prefs().edit().putString("llm_provider", LLM_SEED).commit()
        ProvidersActivity.testModelFetcher = fakeFetcher(
            llm = { FetchResult.ListingUnavailable(404) }
        )
        val activity = launch()
        val tokenField = activity.field(R.id.llm_token)
        ShadowToast.reset()

        activity.findViewById<Button>(R.id.fetch_llm_models).performClick()
        awaitToast(activity.getString(R.string.model_list_unavailable, 404))

        assertThat(tokenField.error).isNull()
        assertThat(activity.field(R.id.llm_model).text.toString()).isEqualTo("seed-llm-model")
        assertThat(store.getLlmModels("https://seedllm.example/v1")).isEmpty()
    }

    private fun fakeFetcher(
        stt: (suspend () -> FetchResult<List<String>>)? = null,
        llm: (suspend () -> FetchResult<List<ModelEntry>>)? = null,
    ) = object : ProvidersActivity.ModelFetcher {
        override suspend fun fetchSttModels(baseUrl: String, token: String): FetchResult<List<String>> =
            stt?.invoke() ?: FetchResult.Failure("unexpected stt fetch")

        override suspend fun fetchLlmModels(baseUrl: String, token: String): FetchResult<List<ModelEntry>> =
            llm?.invoke() ?: FetchResult.Failure("unexpected llm fetch")
    }

    /** Idles the main looper until the fetch coroutine delivers its toast. */
    private fun awaitToast(expected: String, timeoutMs: Long = 5_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            if (ShadowToast.getTextOfLatestToast() == expected) return
            Thread.sleep(10)
        }
        error("toast '$expected' never arrived; latest: ${ShadowToast.getTextOfLatestToast()}")
    }

    /** Idles the main looper until the fetch coroutine re-enables the button. */
    private fun awaitButtonEnabled(button: Button, timeoutMs: Long = 5_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            if (button.isEnabled) return
            Thread.sleep(10)
        }
        error("button never re-enabled")
    }

    private companion object {
        const val STT_SEED =
            """{"displayName":"seed","baseUrl":"https://seed.example/v1","apiToken":"t","model":"seed-model"}"""
        const val LLM_SEED =
            """{"displayName":"seedLlm","baseUrl":"https://seedllm.example/v1","apiToken":"t","model":"seed-llm-model"}"""
    }
}
