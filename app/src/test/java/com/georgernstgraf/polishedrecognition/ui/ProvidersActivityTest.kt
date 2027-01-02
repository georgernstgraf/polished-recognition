package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.api.dto.ModelEntry
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttModelListPolicy.FetchResult
import com.georgernstgraf.polishedrecognition.pipeline.LearnedSttShape
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOrchestrator
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOutcome
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestResult
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestShape
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.google.common.truth.Truth.assertThat
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowToast
import java.net.InetSocketAddress

/**
 * #212: the ProvidersActivity tests — field ids, draft-not-prefs semantics,
 * the preset overwrite behavior and the token secret-file separation.
 */
@RunWith(RobolectricTestRunner::class)
class ProvidersActivityTest {

    private lateinit var store: SettingsStore
    private lateinit var presets: com.georgernstgraf.polishedrecognition.config.ProviderPresetLoader
    private var server: HttpServer? = null

    @Volatile
    private var serverRequests = 0

    private val app get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("polished_recognition_settings", 0)

    @Before
    fun setUp() {
        Toasts.cancelAll()
        store = (RuntimeEnvironment.getApplication() as PolishedRecognitionApp).settingsStore
        presets = (RuntimeEnvironment.getApplication() as PolishedRecognitionApp).providerPresetLoader
        prefs().edit().clear().commit()
        SettingsDraft.clear()
    }

    @After
    fun tearDown() {
        ProvidersActivity.testModelFetcher = null
        ProvidersActivity.testEndpointTest = null
        server?.stop(0)
        server = null
        prefs().edit().clear().commit()
        SettingsDraft.clear()
    }

    private fun idle() = Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

    private fun awaitCondition(timeoutMs: Long = 5_000, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            idle()
            if (predicate()) return
            Thread.sleep(10)
        }
        error("condition never became true")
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
        Toasts.cancelAll()

        activity.findViewById<Button>(R.id.validate_stt).performClick()
        awaitToast(activity.getString(R.string.model_list_unavailable, 404))

        assertThat(calls).isEqualTo(1)
        assertThat(tokenField.error).isNull()
        // The typed model name survives and the model cache stays empty.
        assertThat(activity.field(R.id.stt_model).text.toString()).isEqualTo("seed-model")
        assertThat(store.getSttModels("https://seed.example/v1")).isEmpty()
        assertThat(Toasts.pendingTexts().lastOrNull()).isNotNull()
        assertThat(Toasts.pendingTexts().lastOrNull().toString()).doesNotContain("seed-model")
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
        Toasts.cancelAll()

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
        Toasts.cancelAll()

        activity.findViewById<Button>(R.id.fetch_llm_models).performClick()
        awaitToast(activity.getString(R.string.model_list_unavailable, 404))

        assertThat(tokenField.error).isNull()
        assertThat(activity.field(R.id.llm_model).text.toString()).isEqualTo("seed-llm-model")
        assertThat(store.getLlmModels("https://seedllm.example/v1")).isEmpty()
    }

    // ---- #357: Test STT button and stored result ------------------------------

    private fun successResult(
        transcript: String = "hello world",
        acceptedFormat: String = SttRequestShape.VERBOSE_JSON,
        promptRefused: Boolean = false
    ) = SttEndpointTestResult(
        cells = mapOf(
            SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON to
                if (acceptedFormat == SttRequestShape.VERBOSE_JSON) {
                    SttEndpointTestOutcome.NOT_TESTED
                } else {
                    SttEndpointTestOutcome.ACCEPTED
                },
            SttEndpointTestOrchestrator.CELL_PARAM_PROMPT to
                if (promptRefused) SttEndpointTestOutcome.REFUSED else SttEndpointTestOutcome.ACCEPTED,
            SttEndpointTestOrchestrator.CELL_FORMAT_OGG to SttEndpointTestOutcome.ACCEPTED
        ),
        acceptedFormat = acceptedFormat,
        encoding = "ogg",
        responseFields = listOf("language", "text"),
        transcript = transcript,
        latencyMs = 120L,
        testedAtMs = 1L
    )

    private fun authFailureResult() = SttEndpointTestResult(
        cells = mapOf(
            SttEndpointTestOrchestrator.CELL_RESPONSE_FORMAT_JSON to SttEndpointTestOutcome.REFUSED,
            SttEndpointTestOrchestrator.CELL_PARAM_PROMPT to SttEndpointTestOutcome.REFUSED,
            SttEndpointTestOrchestrator.CELL_FORMAT_OGG to SttEndpointTestOutcome.REFUSED
        ),
        testedAtMs = 1L,
        failure = "AUTH",
        errorMessage = "HTTP 401: unauthorized"
    )

    private fun seedProvider(baseUrl: String, model: String = "test-model", token: String = "token") {
        prefs().edit().putString(
            "stt_provider",
            """{"displayName":"Fake","baseUrl":"$baseUrl","apiToken":"$token","model":"$model"}"""
        ).commit()
    }

    private fun startServer(respond: (Int) -> Pair<Int, String>): String {
        serverRequests = 0
        val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        srv.createContext("/v1/audio/transcriptions") { exchange ->
            exchange.requestBody.readBytes()
            serverRequests++
            val (status, body) = respond(serverRequests)
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        srv.start()
        server = srv
        return "http://127.0.0.1:${srv.address.port}/v1/"
    }

    private fun ProvidersActivity.testButton() = findViewById<Button>(R.id.test_stt)
    private fun ProvidersActivity.testHint() = findViewById<TextView>(R.id.test_stt_hint)
    private fun ProvidersActivity.testResult() = findViewById<TextView>(R.id.test_stt_result)

    @Test
    fun `test stt is disabled with a hint when the url is missing`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        var calls = 0
        ProvidersActivity.testEndpointTest = { calls++; successResult() }
        val activity = launch()
        activity.field(R.id.stt_url).setText("")
        idle()

        assertThat(activity.testButton().isEnabled).isFalse()
        assertThat(activity.testHint().visibility).isEqualTo(View.VISIBLE)
        activity.testButton().performClick()
        idle()
        assertThat(calls).isEqualTo(0)
    }

    @Test
    fun `test stt is disabled with a hint when the token is missing`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        var calls = 0
        ProvidersActivity.testEndpointTest = { calls++; successResult() }
        val activity = launch()
        activity.field(R.id.stt_token).setText("")
        idle()

        assertThat(activity.testButton().isEnabled).isFalse()
        assertThat(activity.testHint().visibility).isEqualTo(View.VISIBLE)
        activity.testButton().performClick()
        idle()
        assertThat(calls).isEqualTo(0)
    }

    @Test
    fun `test stt is disabled with a hint when the model is missing`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        var calls = 0
        ProvidersActivity.testEndpointTest = { calls++; successResult() }
        val activity = launch()
        activity.field(R.id.stt_model).setText("")
        idle()

        assertThat(activity.testButton().isEnabled).isFalse()
        assertThat(activity.testHint().visibility).isEqualTo(View.VISIBLE)
        activity.testButton().performClick()
        idle()
        assertThat(calls).isEqualTo(0)
    }

    @Test
    fun `a url focus loss without editing refreshes the button after the silenced token refill`() {
        RuntimeEnvironment.getApplication()
            .getSharedPreferences(SettingsStore.SECRETS_PREFS_NAME, 0)
            .edit().clear().commit()
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        // The displayed token is blank (draft wins); the vault holds the
        // seed endpoint's token, so the focus-loss refill is the only change.
        SettingsDraft.sttToken = ""
        val activity = launch()
        idle()
        assertThat(activity.field(R.id.stt_token).text.toString()).isEmpty()
        assertThat(activity.testButton().isEnabled).isFalse()
        assertThat(activity.testHint().visibility).isEqualTo(View.VISIBLE)

        activity.field(R.id.stt_url).requestFocus()
        idle()
        // Moving focus away without editing triggers the silenced refill.
        activity.field(R.id.stt_model).requestFocus()
        idle()

        assertThat(activity.field(R.id.stt_token).text.toString()).isEqualTo("t")
        assertThat(activity.testButton().isEnabled).isTrue()
        assertThat(activity.testHint().visibility).isEqualTo(View.GONE)
    }

    @Test
    fun `a preset switch without a vault token disables test stt and shows the hint`() {
        RuntimeEnvironment.getApplication()
            .getSharedPreferences(SettingsStore.SECRETS_PREFS_NAME, 0)
            .edit().clear().commit()
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        val presetName = presets.sttPresetNames().first()
        val activity = launch()
        idle()
        assertThat(activity.testButton().isEnabled).isTrue()

        val dropdown = activity.findViewById<android.widget.AutoCompleteTextView>(R.id.stt_provider)
        val position = (0 until dropdown.adapter.count)
            .first { dropdown.adapter.getItem(it) == presetName }
        dropdown.onItemClickListener!!.onItemClick(null, null, position, position.toLong())
        idle()

        assertThat(activity.field(R.id.stt_token).text.toString()).isEmpty()
        assertThat(activity.field(R.id.stt_model).text.toString()).isEmpty()
        assertThat(activity.testButton().isEnabled).isFalse()
        assertThat(activity.testHint().visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    fun `test stt is disabled without a hint during a recording dictation`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        var calls = 0
        ProvidersActivity.testEndpointTest = { calls++; successResult() }
        val controller = app.voiceSessionController
        try {
            try {
                controller.start { }
            } catch (_: Throwable) {
            }
            assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
            val activity = launch()
            idle()

            assertThat(activity.testButton().isEnabled).isFalse()
            assertThat(activity.testHint().visibility).isEqualTo(View.GONE)
            activity.testButton().performClick()
            idle()
            assertThat(calls).isEqualTo(0)
        } finally {
            if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        }
    }

    @Test
    fun `test stt is disabled without a hint during a paused dictation`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        var calls = 0
        ProvidersActivity.testEndpointTest = { calls++; successResult() }
        val controller = app.voiceSessionController
        try {
            try {
                controller.start { }
            } catch (_: Throwable) {
            }
            controller.pause()
            assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
            val activity = launch()
            idle()

            assertThat(activity.testButton().isEnabled).isFalse()
            assertThat(activity.testHint().visibility).isEqualTo(View.GONE)
            activity.testButton().performClick()
            idle()
            assertThat(calls).isEqualTo(0)
        } finally {
            if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        }
    }

    @Test
    fun `the button follows the session state in both directions while resumed`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        val controller = app.voiceSessionController
        try {
            val activity = launch()
            idle()
            assertThat(activity.testButton().isEnabled).isTrue()

            try {
                controller.start { }
            } catch (_: Throwable) {
            }
            idle()
            assertThat(activity.testButton().isEnabled).isFalse()

            controller.pause()
            idle()
            assertThat(activity.testButton().isEnabled).isFalse()

            controller.cancel()
            idle()
            assertThat(activity.testButton().isEnabled).isTrue()

            // A new dictation disables it again.
            try {
                controller.start { }
            } catch (_: Throwable) {
            }
            idle()
            assertThat(activity.testButton().isEnabled).isFalse()
        } finally {
            if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        }
    }

    @Test
    fun `progress text replaces the result and a field edit during the run shows no stale result`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        store.rememberEndpointTestResult(
            "https://seed.example/v1", "seed-model", successResult(transcript = "old")
        )
        val gate = CompletableDeferred<SttEndpointTestResult>()
        var calls = 0
        ProvidersActivity.testEndpointTest = { calls++; gate.await() }
        val activity = launch()
        idle()
        assertThat(activity.testResult().text.toString()).contains("old")

        activity.testButton().performClick()
        idle()
        assertThat(activity.testResult().text.toString())
            .isEqualTo(activity.getString(R.string.test_stt_progress))
        assertThat(activity.testButton().isEnabled).isFalse()
        assertThat(calls).isEqualTo(1)

        // A field edit during the run must not bring an old pair's result back.
        activity.field(R.id.stt_model).setText("other-model")
        idle()
        assertThat(activity.testResult().text.toString())
            .isEqualTo(activity.getString(R.string.test_stt_progress))

        gate.complete(successResult(transcript = "fresh"))
        awaitCondition { activity.testResult().text.toString() != activity.getString(R.string.test_stt_progress) }

        // The run stored the clicked pair; the edited pair has no stored result.
        assertThat(activity.testResult().text.toString()).isEmpty()
        assertThat(store.endpointTestResult("https://seed.example/v1", "seed-model")?.transcript)
            .isEqualTo("fresh")
        assertThat(activity.testButton().isEnabled).isTrue()
    }

    @Test
    fun `a successful result renders path, latency, fields and transcript`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        ProvidersActivity.testEndpointTest = { successResult() }
        val activity = launch()
        activity.testButton().performClick()
        awaitCondition { activity.testResult().text.toString().contains("Transcript:") }

        val text = activity.testResult().text.toString()
        assertThat(text).contains("verbose_json OK")
        assertThat(text).contains("Latency: 120 ms")
        assertThat(text).contains("Fields: language, text")
        assertThat(text).contains("Transcript: hello world")
        assertThat(text).doesNotContain("remembered")
    }

    @Test
    fun `a fallback result renders the path with remembered`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        ProvidersActivity.testEndpointTest = {
            successResult(acceptedFormat = SttRequestShape.JSON, promptRefused = false)
        }
        val activity = launch()
        activity.testButton().performClick()
        awaitCondition { activity.testResult().text.toString().contains("Transcript:") }

        assertThat(activity.testResult().text.toString())
            .contains("verbose_json refused, json OK, remembered")
    }

    @Test
    fun `a failure result renders the classified label and detail without path or remembered`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        ProvidersActivity.testEndpointTest = { authFailureResult() }
        val activity = launch()
        activity.testButton().performClick()
        awaitCondition {
            activity.testResult().text.toString()
                .contains(activity.getString(R.string.ime_stt_token_rejected))
        }

        val text = activity.testResult().text.toString()
        assertThat(text).contains(activity.getString(R.string.ime_stt_token_rejected))
        assertThat(text).contains("HTTP 401: unauthorized")
        assertThat(text).doesNotContain("remembered")
        assertThat(text).doesNotContain("verbose_json")
        assertThat(text).doesNotContain("OK")
    }

    @Test
    fun `the stored result survives leaving and re-entering the screen`() {
        prefs().edit().putString("stt_provider", STT_SEED).commit()
        ProvidersActivity.testEndpointTest = { successResult(transcript = "persisted") }
        val activity = launch()
        activity.testButton().performClick()
        awaitCondition { activity.testResult().text.toString().contains("persisted") }
        val expected = activity.testResult().text.toString()
        activity.finish()

        ProvidersActivity.testEndpointTest = null
        val relaunched = launch()
        idle()
        assertThat(relaunched.testResult().text.toString()).isEqualTo(expected)
    }

    @Test
    fun `end to end success stores the result and the learned shape`() {
        val baseUrl = startServer { 200 to """{"text":"hallo welt","language":"en"}""" }
        seedProvider(baseUrl)
        val activity = launch()
        activity.testButton().performClick()
        awaitCondition(10_000) { activity.testResult().text.toString().contains("Transcript:") }

        val text = activity.testResult().text.toString()
        assertThat(text).contains("verbose_json OK")
        assertThat(text).contains("Fields: language, text")
        assertThat(text).contains("Transcript: hallo welt")
        assertThat(serverRequests).isEqualTo(1)
        val stored = store.endpointTestResult(baseUrl, "test-model")
        assertThat(stored).isNotNull()
        assertThat(stored!!.failure).isNull()
        assertThat(stored.acceptedFormat).isEqualTo(SttRequestShape.VERBOSE_JSON)
        assertThat(store.learned(baseUrl, "test-model"))
            .isEqualTo(LearnedSttShape(SttRequestShape.VERBOSE_JSON, promptRefused = false))
    }

    @Test
    fun `end to end json fallback makes three requests and remembers the json shape`() {
        val baseUrl = startServer { request ->
            if (request <= 2) {
                400 to """{"error":{"message":"bad request","type":"invalid_request_error"}}"""
            } else {
                200 to """{"text":"fallback text","language":"de"}"""
            }
        }
        seedProvider(baseUrl)
        val activity = launch()
        activity.testButton().performClick()
        awaitCondition(10_000) {
            activity.testResult().text.toString().contains("Transcript:")
        }

        assertThat(activity.testResult().text.toString())
            .contains("verbose_json refused, json OK, remembered")
        assertThat(serverRequests).isEqualTo(3)
        assertThat(store.learned(baseUrl, "test-model"))
            .isEqualTo(LearnedSttShape(SttRequestShape.JSON, promptRefused = false))
    }

    @Test
    fun `end to end auth failure stores the failure record and leaves the learned shape untouched`() {
        val baseUrl = startServer {
            401 to """{"error":{"message":"invalid api key","type":"invalid_request_error"}}"""
        }
        seedProvider(baseUrl)
        store.rememberShape(baseUrl, "test-model", LearnedSttShape(SttRequestShape.JSON, promptRefused = true))
        val activity = launch()
        activity.testButton().performClick()
        awaitCondition(10_000) {
            activity.testResult().text.toString()
                .contains(activity.getString(R.string.ime_stt_token_rejected))
        }

        assertThat(serverRequests).isEqualTo(1)
        val stored = store.endpointTestResult(baseUrl, "test-model")
        assertThat(stored).isNotNull()
        assertThat(stored!!.failure).isEqualTo("AUTH")
        assertThat(store.learned(baseUrl, "test-model"))
            .isEqualTo(LearnedSttShape(SttRequestShape.JSON, promptRefused = true))
        val text = activity.testResult().text.toString()
        assertThat(text).contains(activity.getString(R.string.ime_stt_token_rejected))
        assertThat(text).doesNotContain("remembered")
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
            if (Toasts.pendingTexts().lastOrNull()?.toString() == expected) return
            Thread.sleep(10)
        }
        error("toast '$expected' never arrived; latest: ${Toasts.pendingTexts().lastOrNull()}")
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
