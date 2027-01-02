package com.georgernstgraf.polishedrecognition.ui

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.view.View
import com.google.gson.Gson
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.api.dto.ChatMessage
import com.georgernstgraf.polishedrecognition.api.dto.ChatRequest
import com.georgernstgraf.polishedrecognition.api.dto.ModelEntry
import com.georgernstgraf.polishedrecognition.config.SttModelListPolicy
import com.georgernstgraf.polishedrecognition.config.SttModelListPolicy.FetchResult
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.georgernstgraf.polishedrecognition.network.LocalNetworkGate
import com.georgernstgraf.polishedrecognition.network.LocalNetworkPermission
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestResult
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.service.SttFailureText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * #212: the Providers & Tokens sub-screen — the STT + LLM provider sections
 * moved verbatim from the old single-screen SettingsActivity. Every live
 * behavior is preserved (preset → overwrite URL + clear model; model fetch +
 * write-through cache; eye toggles; focus-loss cache reload); the only
 * change is where the EDITED values go: into [SettingsDraft], never straight
 * into `SettingsStore` — the overview's back-exit validates and applies.
 */
class ProvidersActivity : Activity() {

    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var settings: com.georgernstgraf.polishedrecognition.config.SettingsStore
    private lateinit var presets: com.georgernstgraf.polishedrecognition.config.ProviderPresetLoader
    private lateinit var app: PolishedRecognitionApp

    private val sttProviderDropdown: AutoCompleteTextView by lazy { findViewById<AutoCompleteTextView>(R.id.stt_provider) }
    private val sttUrlField: EditText by lazy { findViewById(R.id.stt_url) }
    private val sttTokenField: EditText by lazy { findViewById(R.id.stt_token) }
    private val sttTokenToggle: ImageButton by lazy { findViewById(R.id.stt_token_toggle) }
    private val sttModelDropdown: AutoCompleteTextView by lazy { findViewById<AutoCompleteTextView>(R.id.stt_model) }
    private val validateSttButton: Button by lazy { findViewById(R.id.validate_stt) }
    private val testSttButton: Button by lazy { findViewById(R.id.test_stt) }
    private val testSttHint: TextView by lazy { findViewById(R.id.test_stt_hint) }
    private val testSttResult: TextView by lazy { findViewById(R.id.test_stt_result) }

    private val llmProviderDropdown: AutoCompleteTextView by lazy { findViewById<AutoCompleteTextView>(R.id.llm_provider) }
    private val llmUrlField: EditText by lazy { findViewById(R.id.llm_url) }
    private val llmTokenField: EditText by lazy { findViewById(R.id.llm_token) }
    private val llmTokenToggle: ImageButton by lazy { findViewById(R.id.llm_token_toggle) }
    private val llmModelDropdown: AutoCompleteTextView by lazy { findViewById<AutoCompleteTextView>(R.id.llm_model) }
    private val llmReasoningDropdown: AutoCompleteTextView by lazy { findViewById<AutoCompleteTextView>(R.id.llm_reasoning_effort) }
    private val fetchLlmModelsButton: Button by lazy { findViewById(R.id.fetch_llm_models) }
    private val testLlmTokenButton: Button by lazy { findViewById(R.id.test_llm_token) }

    /** Guards the programmatic loads: only USER edits write the draft. */
    private var silenceDraftWatchers = false

    /** #246: the action to resume after the local-network dialog answered. */
    private var pendingLanResume: (() -> Unit)? = null

    /** #357: true while the endpoint test runs — button disabled, result area shows the progress text. */
    private var testRunning = false

    /**
     * #357: observes the session controller while the screen is resumed so a
     * dictation that starts or ends re-evaluates the Test STT button at once.
     */
    private val sessionListener: (VoiceSessionController.Event) -> Unit = { event ->
        if (event is VoiceSessionController.Event.StateChanged) updateTestSttButtonState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_providers)
        applyActivityInsets(findViewById(R.id.providers_root))
        installToastBubbles()

        app = application as PolishedRecognitionApp
        settings = app.settingsStore
        presets = app.providerPresetLoader

        setupListeners()
        silenceDraftWatchers = true
        loadFields()
        silenceDraftWatchers = false
        setupDropdowns()
    }

    private fun setupListeners() {
        validateSttButton.setOnClickListener { validateSttProvider() }
        testSttButton.setOnClickListener { testSttProvider() }
        fetchLlmModelsButton.setOnClickListener { fetchLlmModels() }
        testLlmTokenButton.setOnClickListener { testLlmToken() }

        sttTokenToggle.setOnClickListener { togglePassword(sttTokenField, sttTokenToggle) }
        llmTokenToggle.setOnClickListener { togglePassword(llmTokenField, llmTokenToggle) }

        // Every user edit lands in the draft (displayable raw) and clears the
        // red error as the user corrects (the #45 contract, restored #214).
        sttTokenField.addTextChangedListener(draftWatcher(
            sttTokenField,
            write = { draft.sttToken = it },
            onEdit = { refreshTestStt() }
        ))
        sttUrlField.addTextChangedListener(draftWatcher(
            sttUrlField,
            write = { draft.sttUrl = it },
            onEdit = { refreshTestStt() }
        ))
        sttModelDropdown.addTextChangedListener(draftWatcher(
            sttModelDropdown,
            write = {
                draft.sttModel = it
                // #153: the model decides the capability vocabulary — every model
                // edit re-evaluates whether the reasoning row exists and what it
                // offers.
                updateReasoningRow()
            },
            onEdit = { refreshTestStt() }
        ))

        llmTokenField.addTextChangedListener(
            draftWatcher(llmTokenField, write = { draft.llmToken = it })
        )
        llmUrlField.addTextChangedListener(
            draftWatcher(llmUrlField, write = { draft.llmUrl = it })
        )
        llmModelDropdown.addTextChangedListener(draftWatcher(
            llmModelDropdown,
            write = {
                draft.llmModel = it
                // #153: the model decides the capability vocabulary — every model
                // edit re-evaluates whether the reasoning row exists and what it
                // offers.
                updateReasoningRow()
            }
        ))
    }

    private val draft: SettingsDraft get() = SettingsDraft

    /**
     * TextWatcher that clears the field's error and writes the raw text into
     * the draft — the #45 contract (restored by #214): editing a field must
     * dismiss its own stale error immediately, Android never auto-clears
     * `setError`. The silenced loads (programmatic `setText` in
     * [loadFields]/fetch) never write the draft nor touch the error.
     */
    private fun draftWatcher(
        field: EditText,
        write: (String) -> Unit,
        onEdit: (() -> Unit)? = null
    ): TextWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            if (silenceDraftWatchers) return
            field.error = null
            write(s?.toString() ?: "")
            onEdit?.invoke()
        }
        override fun afterTextChanged(s: Editable?) {}
    }

    private fun loadFields() {
        val stt = settings.sttProvider
        val sttHasDraft = draft.sttProviderName != null || draft.sttUrl != null ||
            draft.sttToken != null || draft.sttModel != null
        if (stt != null || sttHasDraft) {
            sttProviderDropdown.setText(draft.sttProviderName ?: stt?.displayName ?: "", false)
            sttUrlField.setText(draft.sttUrl ?: stt?.baseUrl ?: "")
            sttTokenField.setText(draft.sttToken ?: stt?.apiToken ?: "")
            sttModelDropdown.setText(draft.sttModel ?: stt?.model ?: "", false)
            updateModelDropdown(sttModelDropdown, settings.getSttModels(sttUrlField.text.toString()))
        }

        val llm = settings.llmProvider
        val llmHasDraft = draft.llmProviderName != null || draft.llmUrl != null ||
            draft.llmToken != null || draft.llmModel != null
        if (llm != null || llmHasDraft) {
            llmProviderDropdown.setText(draft.llmProviderName ?: llm?.displayName ?: "", false)
            llmUrlField.setText(draft.llmUrl ?: llm?.baseUrl ?: "")
            llmTokenField.setText(draft.llmToken ?: llm?.apiToken ?: "")
            llmModelDropdown.setText(draft.llmModel ?: llm?.model ?: "", false)
            updateModelDropdown(llmModelDropdown, settings.getLlmModels(llmUrlField.text.toString()))
        }
        updateReasoningRow()
        // #357: the button state and the stored result follow the fields as loaded.
        updateTestSttButtonState()
        renderStoredResult()
    }

    override fun onResume() {
        super.onResume()
        app.voiceSessionController.addSecondaryListener(sessionListener)
        updateTestSttButtonState()
        renderStoredResult()
    }

    override fun onPause() {
        app.voiceSessionController.removeSecondaryListener(sessionListener)
        super.onPause()
    }

    private fun setupDropdowns() {
        val sttNames = presets.sttPresetNames() + getString(R.string.custom_provider)
        val llmNames = presets.llmPresetNames() + getString(R.string.custom_provider)

        sttProviderDropdown.setAdapter(ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, sttNames.sorted()))
        llmProviderDropdown.setAdapter(ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, llmNames.sorted()))

        sttProviderDropdown.setOnItemClickListener { _, _, position, _ ->
            val name = sttProviderDropdown.adapter.getItem(position) as String
            val changed = name != settings.sttProvider?.displayName
            if (!silenceDraftWatchers) draft.sttProviderName = name
            val preset = presets.findSttPreset(name)
            if (preset != null) {
                sttUrlField.setText(preset.base_url)
                // #214: the preset's endpoint may already have a validated
                // token in the vault — fill it in (or start empty).
                refreshTokenFieldFor(isStt = true)
            }
            if (changed) {
                sttModelDropdown.text.clear()
                sttModelDropdown.error = null
                reloadModelDropdown(sttModelDropdown)
            }
            // This dropdown isn't focusable (inputType=none), so selecting an item never moves
            // focus away from the model fields — re-run model validation explicitly (#50).
            validateModelField(sttModelDropdown)
            refreshTestStt()
        }

        llmProviderDropdown.setOnItemClickListener { _, _, position, _ ->
            val name = llmProviderDropdown.adapter.getItem(position) as String
            val changed = name != settings.llmProvider?.displayName
            if (!silenceDraftWatchers) draft.llmProviderName = name
            val preset = presets.findLlmPreset(name)
            if (preset != null) {
                llmUrlField.setText(preset.base_url)
                // #214: same refill rule for the LLM endpoint.
                refreshTokenFieldFor(isStt = false)
            }
            if (changed) {
                llmModelDropdown.text.clear()
                llmModelDropdown.error = null
                reloadModelDropdown(llmModelDropdown)
            }
            validateModelField(llmModelDropdown)
        }

        // Provider dropdowns use inputType=none; the Material exposed-dropdown arrow is gone,
        // so we wire tap -> showDropDown() and raise the threshold to Int.MAX_VALUE so typing
        // (which can't happen, inputType=none) never filters the list away. See PITFALLS #37.
        listOf(sttProviderDropdown, llmProviderDropdown).forEach { dropdown ->
            dropdown.threshold = Int.MAX_VALUE
            dropdown.setOnClickListener { dropdown.showDropDown() }
        }

        // #153: the reasoning spinner behaves like the provider dropdowns —
        // inputType=none (never filters, tap opens), and the selection lands
        // in the draft, applied on the overview's back-exit.
        llmReasoningDropdown.threshold = Int.MAX_VALUE
        llmReasoningDropdown.setOnClickListener { llmReasoningDropdown.showDropDown() }
        llmReasoningDropdown.setOnItemClickListener { _, _, position, _ ->
            if (!silenceDraftWatchers) {
                draft.llmReasoningEffort = llmReasoningDropdown.adapter.getItem(position) as String
            }
        }

        sttModelDropdown.threshold = 1
        llmModelDropdown.threshold = 1

        listOf(sttModelDropdown, llmModelDropdown).forEach { dropdown ->
            dropdown.setOnClickListener {
                val adapter = dropdown.adapter as? ModelFilterAdapter
                if (adapter == null) {
                    Toasts.show(this, getString(R.string.no_models_yet))
                    return@setOnClickListener
                }
                adapter.showAll()
                dropdown.showDropDown()
            }
            dropdown.setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus) validateModelField(dropdown)
            }
        }

        // When the endpoint URL changes (manual edit or provider switch), the cached model
        // list belongs to a different endpoint — reload the dropdown from the store —
        // and so does the token (#214): refill the field from the vault.
        listOf(sttUrlField, llmUrlField).forEach { urlField ->
            urlField.setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus) {
                    reloadModelDropdown(if (urlField === sttUrlField) sttModelDropdown else llmModelDropdown)
                    refreshTokenFieldFor(urlField === sttUrlField)
                    if (urlField === sttUrlField) refreshTestStt()
                }
            }
        }
    }

    /**
     * #214 (owner decision): the token belongs to the provider URL, not to
     * the screen session. On a URL change the field is ALWAYS refilled from
     * the vault for the new endpoint — or emptied when the vault has none.
     * An unvalidated token the user fiddled in is worthless by definition
     * and never survives a provider switch; a validated one comes back from
     * the vault on the way back. The draft records `""` (never `null`) for
     * the emptied case, so the apply cannot fall back to the previous
     * provider's stored token.
     */
    private fun refreshTokenFieldFor(isStt: Boolean) {
        val urlField = if (isStt) sttUrlField else llmUrlField
        val tokenField = if (isStt) sttTokenField else llmTokenField
        val vaultToken = settings.vaultTokenFor(urlField.text.toString())
        silenceDraftWatchers = true
        tokenField.setText(vaultToken ?: "")
        silenceDraftWatchers = false
        if (isStt) draft.sttToken = vaultToken ?: "" else draft.llmToken = vaultToken ?: ""
    }

    private fun reloadModelDropdown(dropdown: AutoCompleteTextView) {
        val baseUrl = if (dropdown === sttModelDropdown) sttUrlField.text.toString() else llmUrlField.text.toString()
        val models = if (dropdown === sttModelDropdown) settings.getSttModels(baseUrl) else settings.getLlmModels(baseUrl)
        updateModelDropdown(dropdown, models)
        // #153: a URL change swaps the capability cache too — re-evaluate the
        // reasoning row against the new endpoint's vocabulary.
        if (dropdown === llmModelDropdown) updateReasoningRow()
    }

    private fun validateModelField(dropdown: AutoCompleteTextView) {
        val text = dropdown.text.toString().trim()
        // #215 (F1): only an EMPTY model is a field error; a typed name
        // outside the fetched list is accepted (non-blocking hint on save).
        dropdown.error = if (text.isEmpty()) {
            getString(R.string.select_or_enter_model)
        } else {
            null
        }
    }

    private fun validateSttProvider() {
        val token = sttTokenField.text.toString()
        val baseUrl = sttUrlField.text.toString()

        if (token.isBlank()) {
            Toasts.show(this, "Enter an API token first")
            return
        }

        if (baseUrl.isBlank()) {
            Toasts.show(this, "Enter an API URL first")
            return
        }

        // #246: a LAN endpoint needs Android 17's local-network grant — this
        // screen is the primary request site (owner decision). On a denial the
        // action is not resumed and the hint names the missing grant.
        if (!ensureLocalNetworkAccess(baseUrl) { validateSttProvider() }) return

        validateSttButton.isEnabled = false
        scope.launch {
            try {
                val result = fetchSttModels(baseUrl, token)
                when (result) {
                    is FetchResult.Success -> {
                        val models = result.value
                        settings.setSttModels(baseUrl, models)
                        updateModelDropdown(sttModelDropdown, models)
                        // #215 (F1): a typed model name is preserved across a fetch;
                        // the preset default applies only to an EMPTY field.
                        val currentPresetName = sttProviderDropdown.text.toString()
                        val defaultModel = presets.findSttPreset(currentPresetName)?.default_model
                        when (val update = SttModelListPolicy.modelFieldAfterFetch(
                            sttModelDropdown.text.toString(), defaultModel, models
                        )) {
                            SttModelListPolicy.ModelFieldUpdate.Keep -> {}
                            is SttModelListPolicy.ModelFieldUpdate.SetText ->
                                sttModelDropdown.setText(update.text, false)
                            SttModelListPolicy.ModelFieldUpdate.Clear -> sttModelDropdown.text.clear()
                        }
                        sttTokenField.error = null
                        // #357: the fetch may have filled in the model field.
                        refreshTestStt()
                        Toasts.short(this@ProvidersActivity, getString(R.string.token_valid))
                        Toasts.show(
                            this@ProvidersActivity,
                            getResources().getQuantityString(R.plurals.models_fetched, models.size, models.size)
                        )
                    }
                    // #338: no /models route is not a token error — say the list
                    // is missing, leave the field clean, write no cache.
                    is FetchResult.ListingUnavailable -> {
                        sttTokenField.error = null
                        Toasts.show(
                            this@ProvidersActivity,
                            getString(R.string.model_list_unavailable, result.code)
                        )
                    }
                    is FetchResult.Failure -> {
                        sttTokenField.error = result.detail
                            ?: getString(R.string.token_invalid)
                    }
                }
            } catch (e: Exception) {
                sttTokenField.error = e.message ?: getString(R.string.token_invalid)
            } finally {
                validateSttButton.isEnabled = true
            }
        }
    }

    /** #357: refreshes the button state and shows the stored result of the fields' pair. */
    private fun refreshTestStt() {
        updateTestSttButtonState()
        renderStoredResult()
    }

    /**
     * #357: enabled only when URL, token and model are non-blank, no dictation
     * is active (state non-IDLE, AFK decision 4) and no test runs. The hint
     * appears only when one of the three fields is missing (AFK decision 10).
     */
    private fun updateTestSttButtonState() {
        val missing = sttUrlField.text.isBlank() ||
            sttTokenField.text.isBlank() ||
            sttModelDropdown.text.isBlank()
        val idle = app.voiceSessionController.state == VoiceSessionController.State.IDLE
        testSttButton.isEnabled = !missing && idle && !testRunning
        testSttHint.visibility = if (missing) View.VISIBLE else View.GONE
    }

    /**
     * #357: runs the #354 endpoint test for the values currently entered on
     * the screen (AFK decision 9). Stores the result BEFORE rendering; after a
     * run the result area goes through [renderStoredResult] for the pair
     * currently in the fields; while a new test runs the progress text
     * replaces the old result (AFK decision 5).
     */
    private fun testSttProvider() {
        val baseUrl = sttUrlField.text.toString()
        val token = sttTokenField.text.toString()
        val model = sttModelDropdown.text.toString()
        if (baseUrl.isBlank() || token.isBlank() || model.isBlank()) {
            updateTestSttButtonState()
            return
        }
        if (testRunning || app.voiceSessionController.state != VoiceSessionController.State.IDLE) {
            updateTestSttButtonState()
            return
        }
        // #246: same LAN grant gate as the validation button.
        if (!ensureLocalNetworkAccess(baseUrl) { testSttProvider() }) return

        val config = SttProviderConfig(
            displayName = sttProviderDropdown.text.toString(),
            baseUrl = baseUrl,
            apiToken = token,
            model = model
        )
        testRunning = true
        testSttResult.text = getString(R.string.test_stt_progress)
        updateTestSttButtonState()
        scope.launch {
            try {
                val result = testEndpointTest?.invoke(config)
                    ?: app.endpointTestRunner.run(config)
                settings.rememberEndpointTestResult(config.baseUrl, config.model, result)
                testRunning = false
                renderStoredResult()
            } catch (e: Exception) {
                testRunning = false
                renderExceptionResult(e.message)
            } finally {
                testRunning = false
                updateTestSttButtonState()
            }
        }
    }

    /**
     * #357: renders the stored result for the endpoint and model currently in
     * the fields; an empty area when none is stored (AFK decision 8). While a
     * test runs it does nothing, so an edit during the run cannot show an old
     * pair's result (N2).
     */
    private fun renderStoredResult() {
        if (testRunning) return
        val url = sttUrlField.text.toString()
        val model = sttModelDropdown.text.toString()
        val result = if (url.isBlank() || model.isBlank()) {
            null
        } else {
            settings.endpointTestResult(url, model)
        }
        testSttResult.text = if (result == null) "" else resultText(result)
    }

    private fun resultText(result: SttEndpointTestResult): String {
        if (result.failure != null) {
            val failure = EndpointTestReport.failureName(result)
            val base = SttFailureText.resFor(failure)?.let { getString(it) }
                ?: getString(R.string.ime_error)
            val detail = result.errorMessage
            return if (detail.isNullOrBlank()) base else base + "\n" + detail
        }
        val lines = mutableListOf<String>()
        EndpointTestReport.path(result)?.let { lines += it }
        EndpointTestReport.latency(result)?.let {
            lines += getString(R.string.test_stt_latency, it)
        }
        EndpointTestReport.fields(result)?.let {
            lines += getString(R.string.test_stt_fields, it)
        }
        EndpointTestReport.transcript(result)?.let {
            lines += getString(R.string.test_stt_transcript, it)
        }
        return lines.joinToString("\n")
    }

    private fun renderExceptionResult(message: String?) {
        val base = getString(R.string.ime_error)
        testSttResult.text = if (message.isNullOrBlank()) base else base + "\n" + message
    }

    private fun fetchLlmModels() {
        val token = llmTokenField.text.toString()
        val baseUrl = llmUrlField.text.toString()

        if (token.isBlank()) {
            Toasts.show(this, "Enter an API token first")
            return
        }

        if (baseUrl.isBlank()) {
            Toasts.show(this, "Enter an API URL first")
            return
        }

        // #246: same LAN grant for the LLM endpoint (the endpoint may be
        // Ollama/LM Studio on another LAN host).
        if (!ensureLocalNetworkAccess(baseUrl) { fetchLlmModels() }) return

        fetchLlmModelsButton.isEnabled = false
        scope.launch {
            try {
                val result = fetchLlmModels(baseUrl, token)
                when (result) {
                    is FetchResult.Success -> {
                        val entries = result.value
                        val models = entries.map { it.id }
                        // #153: the capability vocabulary rides along — per model,
                        // the effort list the provider communicated (absent when
                        // it did not).
                        val efforts = entries.mapNotNull { entry ->
                            entry.capabilities?.reasoning?.effort
                                ?.takeIf { it.isNotEmpty() }
                                ?.let { entry.id to it }
                        }.toMap()
                        settings.setLlmModels(baseUrl, models, efforts)
                        updateModelDropdown(llmModelDropdown, models)
                        // #215 (F1): same preservation rule for the LLM model.
                        val currentPresetName = llmProviderDropdown.text.toString()
                        val defaultModel = presets.findLlmPreset(currentPresetName)?.default_model
                        when (val update = SttModelListPolicy.modelFieldAfterFetch(
                            llmModelDropdown.text.toString(), defaultModel, models
                        )) {
                            SttModelListPolicy.ModelFieldUpdate.Keep -> {}
                            is SttModelListPolicy.ModelFieldUpdate.SetText ->
                                llmModelDropdown.setText(update.text, false)
                            SttModelListPolicy.ModelFieldUpdate.Clear -> llmModelDropdown.text.clear()
                        }
                        // The model text may be unchanged (watcher silent) while
                        // the capability cache is not — always re-evaluate.
                        updateReasoningRow()
                        llmTokenField.error = null
                        Toasts.show(
                            this@ProvidersActivity,
                            getResources().getQuantityString(R.plurals.models_fetched, models.size, models.size)
                        )
                    }
                    // #338: same hint as STT — not a token error, no cache write.
                    is FetchResult.ListingUnavailable -> {
                        llmTokenField.error = null
                        Toasts.show(
                            this@ProvidersActivity,
                            getString(R.string.model_list_unavailable, result.code)
                        )
                    }
                    is FetchResult.Failure -> {
                        llmTokenField.error = result.detail
                            ?: getString(R.string.token_invalid)
                    }
                }
            } catch (e: Exception) {
                llmTokenField.error = e.message ?: getString(R.string.token_invalid)
            } finally {
                fetchLlmModelsButton.isEnabled = true
            }
        }
    }

    private fun testLlmToken() {
        val token = llmTokenField.text.toString()
        val baseUrl = llmUrlField.text.toString()
        val model = llmModelDropdown.text.toString()

        if (token.isBlank()) {
            Toasts.show(this, "Enter an API token first")
            return
        }

        if (model.isBlank()) {
            Toasts.show(this, "Select a model first")
            return
        }

        if (baseUrl.isBlank()) {
            Toasts.show(this, "Enter an API URL first")
            return
        }

        // #246: same LAN grant for the LLM endpoint.
        if (!ensureLocalNetworkAccess(baseUrl) { testLlmToken() }) return

        testLlmTokenButton.isEnabled = false
        scope.launch {
            try {
                val result = testLlmTokenCall(
                    baseUrl,
                    token,
                    model,
                    reasoningEffort = draft.llmReasoningEffort ?: settings.llmProvider?.reasoningEffort
                )
                if (result.isSuccess) {
                    llmTokenField.error = null
                    Toasts.short(this@ProvidersActivity, getString(R.string.token_valid))
                } else {
                    llmTokenField.error = result.exceptionOrNull()?.message
                        ?: getString(R.string.token_invalid)
                }
            } catch (e: Exception) {
                llmTokenField.error = e.message ?: getString(R.string.token_invalid)
            } finally {
                testLlmTokenButton.isEnabled = true
            }
        }
    }

    private suspend fun fetchLlmModels(baseUrl: String, token: String): FetchResult<List<ModelEntry>> =
        withContext(Dispatchers.IO) {
            testModelFetcher?.let { return@withContext it.fetchLlmModels(baseUrl, token) }
            try {
                val api = app.getChatApi(baseUrl)
                val response = api.listModelsSync("Bearer $token").execute()
                if (response.isSuccessful && response.body() != null) {
                    FetchResult.Success(response.body()!!.data)
                } else {
                    SttModelListPolicy.classifyFailure(
                        code = response.code(),
                        detail = extractErrorDetail(response.errorBody())
                    )
                }
            } catch (e: Exception) {
                FetchResult.Failure(e.message)
            }
        }

    /**
     * #153: shows the reasoning-effort spinner ONLY when the selected model's
     * fetched capability list advertises effort levels — a provider that says
     * nothing leaves the Settings surface exactly as it was. The entries are
     * exactly the communicated levels (no app-side vocabulary, no synthetic
     * "default" entry): the spinner starts WITHOUT a selection and nothing is
     * sent until the user picks one, so the provider's own default stays
     * intact for an untouched row.
     *
     * Invariants enforced here (the apply normalizes defensively against the
     * same cache):
     *  - no levels (no fetch, capability-less model, expired cache) → the row
     *    is GONE and any pending choice is dropped;
     *  - a stored choice survives a re-render only while the current model
     *    still lists it.
     */
    private fun updateReasoningRow() {
        val baseUrl = llmUrlField.text.toString()
        val model = llmModelDropdown.text.toString().trim()
        val levels = settings.getLlmReasoningEfforts(baseUrl)[model].orEmpty()
        if (levels.isEmpty()) {
            llmReasoningDropdown.visibility = View.GONE
            if (draft.llmReasoningEffort != null) draft.llmReasoningEffort = null
            return
        }
        llmReasoningDropdown.visibility = View.VISIBLE
        llmReasoningDropdown.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, levels)
        )
        val effective = draft.llmReasoningEffort ?: settings.llmProvider?.reasoningEffort
        if (effective != null && effective in levels) {
            llmReasoningDropdown.setText(effective, false)
        } else {
            if (draft.llmReasoningEffort != null) draft.llmReasoningEffort = null
            llmReasoningDropdown.setText("", false)
        }
    }

    private suspend fun testLlmTokenCall(
        baseUrl: String,
        token: String,
        model: String,
        reasoningEffort: String? = null
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val api = app.getChatApi(baseUrl)
                val request = ChatRequest(
                    model = model,
                    messages = listOf(ChatMessage(role = "user", content = "ping")),
                    maxTokens = 1,
                    reasoningEffort = reasoningEffort
                )
                val response = api.chatSync("Bearer $token", request).execute()
                if (response.isSuccessful) {
                    Result.success(Unit)
                } else {
                    val detail = extractErrorDetail(response.errorBody())
                    val msg = if (detail.isNotEmpty()) "HTTP ${response.code()}: $detail" else "HTTP ${response.code()}"
                    Result.failure(Exception(msg))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private suspend fun fetchSttModels(baseUrl: String, token: String): FetchResult<List<String>> =
        withContext(Dispatchers.IO) {
            testModelFetcher?.let { return@withContext it.fetchSttModels(baseUrl, token) }
            try {
                val api = app.getSttApi(baseUrl)
                // #215: OpenRouter gets ?output_modalities=transcription with a
                // ONE-SHOT fallback to the parameter-less listing on non-2xx;
                // every other host stays on the parameter-less request.
                val attempt = SttModelListPolicy.fetchSttModelList(
                    baseUrl = baseUrl,
                    fetch = { modality -> api.listModelsSync("Bearer $token", modality).execute() },
                    isSuccess = { it.isSuccessful && it.body() != null }
                )
                val response = attempt.response
                if (response.isSuccessful && response.body() != null) {
                    val allModels = response.body()!!.data.map { it.id }
                    FetchResult.Success(
                        SttModelListPolicy.selectModels(allModels, attempt.transcriptionQuerySucceeded)
                    )
                } else {
                    // #338: a 404/405 on the final response (after the
                    // OpenRouter fallback) is a missing /models route.
                    SttModelListPolicy.classifyFailure(
                        code = response.code(),
                        detail = extractErrorDetail(response.errorBody())
                    )
                }
            } catch (e: Exception) {
                FetchResult.Failure(e.message)
            }
        }

    private fun extractErrorDetail(errorBody: okhttp3.ResponseBody?): String {
        if (errorBody == null) return ""
        return try {
            val json = Gson().fromJson(errorBody.string(), Map::class.java)
            val error = json["error"] as? Map<*, *>
            error?.get("message") as? String ?: ""
        } catch (_: Exception) { "" }
    }

    private fun updateModelDropdown(dropdown: AutoCompleteTextView, models: List<String>) {
        if (models.isNotEmpty()) {
            val adapter = ModelFilterAdapter(models.sorted())
            dropdown.setAdapter(adapter)
        } else {
            dropdown.setAdapter(null)
        }
    }

    /**
     * #246: Android 17 requires `ACCESS_LOCAL_NETWORK` for non-loopback
     * private-range targets. When the URL entered here resolves to such a
     * target and the grant is missing, the system dialog is shown and
     * [resume] re-runs the same action afterwards (a recursion that is
     * idempotent: `requestPermissions` returns immediately once decided).
     *
     * @return `true` when the caller may proceed right now; `false` when the
     *   dialog was started (or the grant was denied — then a hint is shown).
     */
    private fun ensureLocalNetworkAccess(baseUrl: String, resume: () -> Unit): Boolean {
        // Below API 37 the permission does not exist — never gate on it there.
        if (Build.VERSION.SDK_INT < 37) return true
        if (!LocalNetworkGate.isLocalTarget(LocalNetworkGate.hostOf(baseUrl))) return true
        if (checkSelfPermission(LocalNetworkPermission.ACCESS_LOCAL_NETWORK) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return true
        }
        pendingLanResume = resume
        requestPermissions(
            arrayOf(LocalNetworkPermission.ACCESS_LOCAL_NETWORK), RC_LOCAL_NETWORK
        )
        return false
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != RC_LOCAL_NETWORK) return
        val resume = pendingLanResume
        pendingLanResume = null
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            resume?.invoke()
        } else if (resume != null) {
            // Denied: the one visible place names the missing grant.
            Toasts.show(this, getString(R.string.ime_stt_local_network))
        }
    }

    /**
     * #338: test seam for the model-list fetchers. Production leaves
     * [testModelFetcher] `null` and uses the real Retrofit calls; tests replace
     * it to drive the 404/405 and failure branches deterministically without
     * sockets and reset it in `@After`.
     */
    internal interface ModelFetcher {
        suspend fun fetchSttModels(baseUrl: String, token: String): FetchResult<List<String>>
        suspend fun fetchLlmModels(baseUrl: String, token: String): FetchResult<List<ModelEntry>>
    }

    internal companion object {
        /** #246: the local-network dialog's request code. */
        const val RC_LOCAL_NETWORK = 43

        /** #338: test override for [ModelFetcher]; `null` in production. */
        internal var testModelFetcher: ModelFetcher? = null

        /**
         * #357: test seam for the endpoint test call; production leaves it
         * `null` and runs [PolishedRecognitionApp.endpointTestRunner]. Tests
         * replace it and reset it in `@After`.
         */
        internal var testEndpointTest: (suspend (SttProviderConfig) -> SttEndpointTestResult)? = null
    }
}
