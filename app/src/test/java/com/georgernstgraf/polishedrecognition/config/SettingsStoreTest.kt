package com.georgernstgraf.polishedrecognition.config

import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.pipeline.KnownSttShape
import com.georgernstgraf.polishedrecognition.pipeline.LearnedSttShape
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOutcome
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestResult
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestShape
import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
class SettingsStoreTest {

    private lateinit var store: SettingsStore

    /** Runs the learner inline so assertions see the result immediately. */
    private val directExecutor = Executor { it.run() }

    private fun freshStore() = SettingsStore(RuntimeEnvironment.getApplication(), directExecutor)

    /** Clears the settings prefs (the Robolectric sandbox shares the app's
     *  prefs across tests — a leaked key masquerades as a default, #142). */
    private fun clearPrefs() {
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("polished_recognition_settings", 0)
            .edit().clear().commit()
    }

    private fun knownAppsPrefs() =
        RuntimeEnvironment.getApplication().getSharedPreferences("known_apps", 0)

    private fun settingsPrefs() =
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("polished_recognition_settings", 0)

    /**
     * #200: the real Application's startup maintenance thread (evict/prune)
     * reads `evidenceRetentionSeconds`. Before the getter became a pure read,
     * that read migrated the default into the prefs file and could land
     * between `setUp`'s `clear()` and an assertion — the observed flake
     * (`expected: 0 but was : 2592000`). Joining the thread keeps the whole
     * class deterministic even if a stray migration path ever returns.
     */
    private fun awaitStartupMaintenance() {
        runCatching {
            Thread.getAllStackTraces().keys
                .filter { it.name == PolishedRecognitionApp.STARTUP_MAINTENANCE_THREAD_NAME }
                .forEach { it.join(5_000) }
        }
    }

    private fun seedKnownApp(pkg: String, lastSeenMs: Long, wrapWidth: Int? = null) {
        val type = object : TypeToken<MutableMap<String, KnownApp>>() {}.type
        val current: MutableMap<String, KnownApp> =
            knownAppsPrefs().getString("known_apps", null)
                ?.let { Gson().fromJson<MutableMap<String, KnownApp>>(it, type) }
                ?: mutableMapOf()
        current[pkg] = KnownApp("Seeded", lastSeenMs, wrapWidth)
        knownAppsPrefs().edit().putString("known_apps", Gson().toJson(current)).commit()
    }

    @Before
    fun setUp() {
        awaitStartupMaintenance()
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("polished_recognition_settings", 0)
            .edit().clear().commit()
        knownAppsPrefs().edit().clear().commit()
        store = freshStore()
    }

    @Test
    fun `save and load SttProviderConfig round-trips all fields`() {
        val config = SttProviderConfig(
            displayName = "Test STT",
            baseUrl = "https://example.com/v1/",
            apiToken = "test-token",
            model = "test-model"
        )
        store.sttProvider = config
        val loaded = store.sttProvider
        assertThat(loaded).isNotNull()
        assertThat(loaded!!.displayName).isEqualTo("Test STT")
        assertThat(loaded.baseUrl).isEqualTo("https://example.com/v1/")
        assertThat(loaded.apiToken).isEqualTo("test-token")
        assertThat(loaded.model).isEqualTo("test-model")
    }

    @Test
    fun `save and load LlmProviderConfig round-trips all fields`() {
        val config = LlmProviderConfig(
            displayName = "Test LLM",
            baseUrl = "https://example.com/v1/",
            apiToken = "llm-token",
            model = "gpt-4"
        )
        store.llmProvider = config
        val loaded = store.llmProvider
        assertThat(loaded).isNotNull()
        assertThat(loaded!!.displayName).isEqualTo("Test LLM")
        assertThat(loaded.baseUrl).isEqualTo("https://example.com/v1/")
        assertThat(loaded.apiToken).isEqualTo("llm-token")
        assertThat(loaded.model).isEqualTo("gpt-4")
    }

    @Test
    fun `rawMode defaults to false`() {
        assertThat(store.rawMode).isFalse()
    }

    @Test
    fun `rawMode save and load true`() {
        store.rawMode = true
        assertThat(store.rawMode).isTrue()
    }

    // ---- #229: the dictation-transcript kill switch --------------------------

    @Test
    fun `imeTranscript defaults to on`() {
        clearPrefs()
        assertThat(freshStore().imeTranscript).isTrue()
    }

    @Test
    fun `imeTranscript saves and loads off`() {
        store.imeTranscript = false
        assertThat(store.imeTranscript).isFalse()
        assertThat(settingsPrefs().getBoolean("ime_transcript", true)).isFalse()
    }

    // ---- #219: keep cross-app leftover takes in the Workbench ---------------

    @Test
    fun `crossAppKeep defaults to on`() {
        clearPrefs()
        assertThat(freshStore().crossAppKeep).isTrue()
    }

    @Test
    fun `crossAppKeep saves and loads off`() {
        store.crossAppKeep = false
        assertThat(store.crossAppKeep).isFalse()
        assertThat(settingsPrefs().getBoolean("cross_app_keep", true)).isFalse()
    }

    // ---- #327: audio-focus ducking ------------------------------------------

    @Test
    fun `audioFocusDuck defaults to off`() {
        clearPrefs()
        assertThat(freshStore().audioFocusDuck).isFalse()
        // #200: a mere default is a pure read — no key may be materialised.
        assertThat(settingsPrefs().contains("audio_focus_duck")).isFalse()
    }

    @Test
    fun `audioFocusDuck saves and loads on`() {
        store.audioFocusDuck = true
        assertThat(store.audioFocusDuck).isTrue()
        assertThat(settingsPrefs().getBoolean("audio_focus_duck", false)).isTrue()
    }

    // ---- #371: preview-only seam markers ------------------------------------

    @Test
    fun `seamMarkers defaults to off`() {
        clearPrefs()
        assertThat(freshStore().seamMarkers).isFalse()
        // #200: a pure read — no key may be materialised.
        assertThat(settingsPrefs().contains("debug_seam_markers")).isFalse()
    }

    @Test
    fun `seamMarkers saves and loads on`() {
        store.seamMarkers = true
        assertThat(store.seamMarkers).isTrue()
        assertThat(settingsPrefs().getBoolean("debug_seam_markers", false)).isTrue()
    }

    // ---- #142: audio-evidence retention (0→50-years slider) -------------------

    @Test
    fun `evidenceRetentionSeconds defaults to 0 (audioEvidence false)`() {
        clearPrefs() // the migration tests persist 30 days — leak-safe reset
        assertThat(freshStore().evidenceRetentionSeconds).isEqualTo(0L)
        assertThat(freshStore().audioEvidence).isFalse()
    }

    @Test
    fun `reading the default does not persist it (#200)`() {
        clearPrefs()
        assertThat(freshStore().evidenceRetentionSeconds).isEqualTo(0L)
        assertThat(freshStore().audioEvidence).isFalse()
        // #200: a mere default is a pure read — no key may be materialised.
        assertThat(settingsPrefs().contains("evidence_retention_seconds")).isFalse()
    }

    @Test
    fun `reading an injected default does not persist it (#200)`() {
        clearPrefs()
        val store = SettingsStore(
            RuntimeEnvironment.getApplication(), directExecutor,
            evidenceRetentionDefaultSeconds = SettingsStore.THIRTY_DAYS_SECONDS
        )
        assertThat(store.evidenceRetentionSeconds).isEqualTo(SettingsStore.THIRTY_DAYS_SECONDS)
        assertThat(store.audioEvidence).isTrue()
        assertThat(settingsPrefs().contains("evidence_retention_seconds")).isFalse()
    }

    @Test
    fun `retention default is honored until the user chooses`() {
        clearPrefs() // the migration tests persist 30 days — leak-safe reset
        // the debug build-type default (BuildConfig.AUDIO_EVIDENCE_
        // RETENTION_DEFAULT_SECONDS): 30 days
        val store = SettingsStore(
            RuntimeEnvironment.getApplication(), directExecutor,
            evidenceRetentionDefaultSeconds = SettingsStore.THIRTY_DAYS_SECONDS
        )
        assertThat(store.evidenceRetentionSeconds).isEqualTo(SettingsStore.THIRTY_DAYS_SECONDS)
        assertThat(store.audioEvidence).isTrue()
        // the user's explicit 0 wins over the default
        store.evidenceRetentionSeconds = 0L
        assertThat(store.audioEvidence).isFalse()
    }

    @Test
    fun `legacy audio_evidence toggle migrates ON to 30 days`() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        ctx.getSharedPreferences("polished_recognition_settings", 0).edit()
            .putBoolean("audio_evidence", true).commit()
        val migrated = SettingsStore(ctx, directExecutor)
        assertThat(migrated.evidenceRetentionSeconds).isEqualTo(SettingsStore.THIRTY_DAYS_SECONDS)
        assertThat(migrated.audioEvidence).isTrue()
    }

    @Test
    fun `legacy audio_evidence toggle migrates OFF to 0`() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        ctx.getSharedPreferences("polished_recognition_settings", 0).edit()
            .putBoolean("audio_evidence", false).commit()
        val migrated = SettingsStore(ctx, directExecutor)
        assertThat(migrated.evidenceRetentionSeconds).isEqualTo(0L)
    }

    @Test
    fun `evidenceRetentionSeconds save and load round-trips`() {
        store.evidenceRetentionSeconds = 7_776_000L // 3 months
        assertThat(store.evidenceRetentionSeconds).isEqualTo(7_776_000L)
        assertThat(store.audioEvidence).isTrue()
    }

    @Test
    fun `negative retention is clamped to 0`() {
        store.evidenceRetentionSeconds = -5L
        assertThat(store.evidenceRetentionSeconds).isEqualTo(0L)
    }

    @Test
    fun `slider position mapping covers the 0-to-50-years scale`() {
        // 0 → off; 30 days → 1 month; 50 years → the top position
        assertThat(EvidenceRetention.positionFor(0L)).isEqualTo(0)
        assertThat(EvidenceRetention.positionFor(2_592_000L)).isEqualTo(9)
        assertThat(EvidenceRetention.positionFor(1_576_800_000L)).isEqualTo(EvidenceRetention.MAX_POSITION)
        assertThat(EvidenceRetention.positionFor(4_000_000_000_000L)).isEqualTo(EvidenceRetention.MAX_POSITION)
        // round-trip: every position's seconds map back to itself
        for (p in 0..EvidenceRetention.MAX_POSITION) {
            assertThat(EvidenceRetention.positionFor(EvidenceRetention.secondsFor(p))).isEqualTo(p)
        }
        assertThat(EvidenceRetention.labelFor(0)).isEqualTo("No retention")
        assertThat(EvidenceRetention.labelFor(EvidenceRetention.MAX_POSITION)).isEqualTo("50 years")
    }

    @Test
    fun `targetLanguage defaults to null`() {
        assertThat(store.targetLanguage).isNull()
    }

    @Test
    fun `targetLanguage save and load`() {
        store.targetLanguage = "German"
        assertThat(store.targetLanguage).isEqualTo("German")
    }

    @Test
    fun `set and get STT models keyed per URL`() {
        store.setSttModels("https://a.example.com/v1", listOf("model-a1", "model-a2"))
        store.setSttModels("https://b.example.com/v1", listOf("model-b1"))
        assertThat(store.getSttModels("https://a.example.com/v1"))
            .containsExactly("model-a1", "model-a2").inOrder()
        assertThat(store.getSttModels("https://b.example.com/v1")).containsExactly("model-b1")
    }

    @Test
    fun `getSttModels returns empty for unknown URL`() {
        assertThat(store.getSttModels("https://none.example.com")).isEmpty()
    }

    @Test
    fun `getSttModels drops cached batch suffix ids at read and leaves the LLM cache alone`() {
        store.setSttModels("https://a.example.com/v1", listOf("m1", "x:batch", "m2"))
        store.setLlmModels("https://a.example.com/v1", listOf("l1", "x:batch"))
        assertThat(store.getSttModels("https://a.example.com/v1"))
            .containsExactly("m1", "m2").inOrder()
        store.setSttModels("https://b.example.com/v1", listOf("x:batch-v2"))
        assertThat(store.getSttModels("https://b.example.com/v1"))
            .containsExactly("x:batch-v2")
        assertThat(store.getLlmModels("https://a.example.com/v1"))
            .containsExactly("l1", "x:batch").inOrder()
    }

    @Test
    fun `overwriting URL updates models in place`() {
        store.setSttModels("https://a.example.com/v1", listOf("old"))
        store.setSttModels("https://a.example.com/v1", listOf("new"))
        assertThat(store.getSttModels("https://a.example.com/v1")).containsExactly("new")
        assertThat(store.getSttModels("https://b.example.com/v1")).isEmpty()
    }

    // ---- #215: base URL normalization + normalized model-cache keys ----------

    @Test
    fun `normalizeBaseUrl canonicalizes and appends exactly one trailing slash`() {
        assertThat(SettingsStore.normalizeBaseUrl("https://OpenRouter.ai/api/v1"))
            .isEqualTo("https://openrouter.ai/api/v1/")
        assertThat(SettingsStore.normalizeBaseUrl(" https://openrouter.ai/api/v1/ "))
            .isEqualTo("https://openrouter.ai/api/v1/")
        assertThat(SettingsStore.normalizeBaseUrl("https://openrouter.ai/api/v1///"))
            .isEqualTo("https://openrouter.ai/api/v1/")
        assertThat(SettingsStore.normalizeBaseUrl("")).isEmpty()
        assertThat(SettingsStore.normalizeBaseUrl("   ")).isEmpty()
        // Other invalid URLs stay invalid (Retrofit rejects them).
        assertThat(SettingsStore.normalizeBaseUrl("not a url")).isEqualTo("not a url/")
    }

    @Test
    fun `model cache key is normalized on read and write`() {
        store.setSttModels("https://OpenRouter.ai/api/v1", listOf("m1"))
        assertThat(store.getSttModels("https://openrouter.ai/api/v1/")).containsExactly("m1")
        assertThat(store.getSttModels("https://openrouter.ai/api/v1")).containsExactly("m1")
        assertThat(settingsPrefs().getString("stt_model_lists", null))
            .contains("\"https://openrouter.ai/api/v1/\"")

        store.setLlmModels(
            "https://OpenRouter.ai/api/v1/",
            listOf("x"),
            reasoningEfforts = mapOf("x" to listOf("low"))
        )
        assertThat(store.getLlmModels("https://openrouter.ai/api/v1")).containsExactly("x")
        assertThat(store.getLlmReasoningEfforts("https://openrouter.ai/api/v1"))
            .containsExactlyEntriesIn(mapOf("x" to listOf("low")))
    }

    @Test
    fun `set and get LLM models keyed per URL`() {
        store.setLlmModels("https://llm.example.com/v1", listOf("x", "y", "z"))
        assertThat(store.getLlmModels("https://llm.example.com/v1")).containsExactly("x", "y", "z").inOrder()
        assertThat(store.getLlmModels("https://other.example.com")).isEmpty()
    }

    // ---- #350: persisted STT ladder knowledge --------------------------------

    @Test
    fun `ladder knowledge persists across store instances, normalizes urls and merges dimensions`() {
        store.rememberFormat("https://OpenRouter.ai/api/v1", "meta/muse-voice-transcribe-1.0", SttRequestShape.JSON)
        store.rememberPromptRefused("https://OpenRouter.ai/api/v1", "meta/muse-voice-transcribe-1.0")

        val expected = LearnedSttShape(SttRequestShape.JSON, promptRefused = true)
        assertThat(store.learned("https://openrouter.ai/api/v1/", "meta/muse-voice-transcribe-1.0"))
            .isEqualTo(expected)
        assertThat(store.learned("https://openrouter.ai/api/v1", "meta/muse-voice-transcribe-1.0"))
            .isEqualTo(expected)
        assertThat(store.promptRefused("https://openrouter.ai/api/v1/", "meta/muse-voice-transcribe-1.0"))
            .isTrue()
        assertThat(store.learned("https://openrouter.ai/api/v1/", "other-model"))
            .isEqualTo(LearnedSttShape())
        assertThat(store.learned("https://other.example/v1/", "meta/muse-voice-transcribe-1.0"))
            .isEqualTo(LearnedSttShape())

        // a fresh store (app/store restart) reads the persisted knowledge
        val fresh = freshStore()
        assertThat(fresh.learned("https://openrouter.ai/api/v1/", "meta/muse-voice-transcribe-1.0"))
            .isEqualTo(expected)
        assertThat(settingsPrefs().getString("stt_ladder_knowledge", null)).isNotNull()
    }

    @Test
    fun `rememberFormat and rememberPromptRefused merge without clearing the other dimension`() {
        store.rememberPromptRefused("https://a.example/v1", "m1")
        store.rememberFormat("https://a.example/v1", "m1", SttRequestShape.JSON)
        assertThat(store.learned("https://a.example/v1", "m1"))
            .isEqualTo(LearnedSttShape(SttRequestShape.JSON, promptRefused = true))

        store.rememberFormat("https://a.example/v1", "m2", SttRequestShape.JSON)
        store.rememberPromptRefused("https://a.example/v1", "m2")
        assertThat(store.learned("https://a.example/v1", "m2"))
            .isEqualTo(LearnedSttShape(SttRequestShape.JSON, promptRefused = true))
    }

    @Test
    fun `setSttModels clears the ladder knowledge only for that endpoint`() {
        store.rememberFormat("https://a.example/v1", "m1", SttRequestShape.JSON)
        store.rememberPromptRefused("https://a.example/v1", "m1")
        store.rememberFormat("https://b.example/v1", "m2", SttRequestShape.JSON)
        store.rememberPromptRefused("https://b.example/v1", "m2")

        // the normalized URL variants hit the same endpoint entry
        store.setSttModels("https://A.example/v1/", listOf("m1"))

        assertThat(store.learned("https://a.example/v1", "m1")).isEqualTo(LearnedSttShape())
        assertThat(freshStore().learned("https://a.example/v1", "m1")).isEqualTo(LearnedSttShape())
        assertThat(store.learned("https://b.example/v1", "m2"))
            .isEqualTo(LearnedSttShape(SttRequestShape.JSON, promptRefused = true))
    }

    @Test
    fun `LLM model refresh keeps STT ladder knowledge`() {
        store.rememberFormat("https://same.example/v1", "m1", SttRequestShape.JSON)
        store.rememberPromptRefused("https://same.example/v1", "m1")
        store.setLlmModels("https://same.example/v1", listOf("llm-model"))
        assertThat(store.learned("https://same.example/v1", "m1"))
            .isEqualTo(LearnedSttShape(SttRequestShape.JSON, promptRefused = true))
    }

    @Test
    fun `corrupted ladder knowledge reads as empty and can be rewritten`() {
        settingsPrefs().edit().putString("stt_ladder_knowledge", "not json{").commit()
        assertThat(store.learned("https://a.example/v1", "m1")).isEqualTo(LearnedSttShape())
        store.rememberFormat("https://a.example/v1", "m1", SttRequestShape.JSON)
        assertThat(store.learned("https://a.example/v1", "m1").responseFormat)
            .isEqualTo(SttRequestShape.JSON)
    }

    @Test
    fun `the old response format key is ignored on read and removed on the first write`() {
        settingsPrefs().edit()
            .putString("stt_response_format_json", """{"https://a.example/v1/":["m1"]}""")
            .commit()
        assertThat(store.learned("https://a.example/v1", "m1")).isEqualTo(LearnedSttShape())

        store.rememberFormat("https://a.example/v1", "m1", SttRequestShape.JSON)
        assertThat(settingsPrefs().getString("stt_response_format_json", null)).isNull()
        assertThat(store.learned("https://a.example/v1", "m1").responseFormat)
            .isEqualTo(SttRequestShape.JSON)
    }

    // ---- #153: the reasoning-effort capability cache --------------------------

    @Test
    fun `LlmProviderConfig reasoningEffort round-trips`() {
        store.llmProvider = LlmProviderConfig(
            displayName = "LLM",
            baseUrl = "https://llm.example.com/v1",
            apiToken = "tok",
            model = "glm-5.3",
            reasoningEffort = "high"
        )
        val loaded = store.llmProvider
        assertThat(loaded!!.reasoningEffort).isEqualTo("high")
    }

    @Test
    fun `LlmProviderConfig reasoningEffort defaults to null`() {
        store.llmProvider = LlmProviderConfig(
            displayName = "LLM",
            baseUrl = "https://llm.example.com/v1",
            apiToken = "tok",
            model = "glm-5.3"
        )
        assertThat(store.llmProvider!!.reasoningEffort).isNull()
    }

    @Test
    fun `LLM reasoning efforts are keyed per URL and model`() {        store.setLlmModels(
            "https://llm.example.com/v1",
            listOf("glm-5.3", "hungerg-free"),
            reasoningEfforts = mapOf("glm-5.3" to listOf("low", "high", "max"))
        )
        assertThat(store.getLlmReasoningEfforts("https://llm.example.com/v1"))
            .containsExactlyEntriesIn(mapOf("glm-5.3" to listOf("low", "high", "max")))
        assertThat(store.getLlmReasoningEfforts("https://other.example.com/v1")).isEmpty()
        // The id list is untouched by the enrichment.
        assertThat(store.getLlmModels("https://llm.example.com/v1")).containsExactly("glm-5.3", "hungerg-free")
    }

    @Test
    fun `LLM cache without capability info reads as empty reasoning efforts`() {
        // A pre-#153 cache JSON carries no reasoningEfforts member (Gson leaves
        // the field null) — the reader normalizes to an empty map.
        store.setLlmModels("https://llm.example.com/v1", listOf("m"))
        assertThat(store.getLlmReasoningEfforts("https://llm.example.com/v1")).isEmpty()
    }

    @Test
    fun `expired LLM cache entry drops the reasoning efforts too`() {
        store.setLlmModels(
            "https://llm.example.com/v1",
            listOf("glm-5.3"),
            reasoningEfforts = mapOf("glm-5.3" to listOf("low", "high", "max"))
        )
        val prefs = settingsPrefs()
        val json = prefs.getString("llm_model_lists", null)!!
        val aged = json.replace("\"timestamp\":", "\"timestamp\":${System.currentTimeMillis() - SettingsStore.MODEL_CACHE_TTL_MS - 1000},\"ignored\":")
        prefs.edit().putString("llm_model_lists", aged).commit()

        assertThat(store.getLlmReasoningEfforts("https://llm.example.com/v1")).isEmpty()
        val fresh = SettingsStore(RuntimeEnvironment.getApplication(), directExecutor)
        assertThat(fresh.getLlmReasoningEfforts("https://llm.example.com/v1")).isEmpty()
    }

    @Test
    fun `opencodeSessionId is created once and stays stable across stores (#153)`() {
        val id = store.opencodeSessionId
        assertThat(id).isNotEmpty()
        // Same store and a fresh store both read the persisted value.
        assertThat(store.opencodeSessionId).isEqualTo(id)
        assertThat(freshStore().opencodeSessionId).isEqualTo(id)
    }

    @Test
    fun `stt and llm caches are independent`() {
        store.setSttModels("https://same.example.com/v1", listOf("stt-model"))
        store.setLlmModels("https://same.example.com/v1", listOf("llm-model"))
        assertThat(store.getSttModels("https://same.example.com/v1")).containsExactly("stt-model")
        assertThat(store.getLlmModels("https://same.example.com/v1")).containsExactly("llm-model")
    }

    @Test
    fun `expired cache entry is pruned and returns empty`() {
        store.setSttModels("https://old.example.com/v1", listOf("stale"))
        val prefs = RuntimeEnvironment.getApplication()
            .getSharedPreferences("polished_recognition_settings", 0)
        // Age the stored timestamp beyond the 6-week TTL.
        val json = prefs.getString("stt_model_lists", null)!!
        val aged = json.replace("\"timestamp\":", "\"timestamp\":${System.currentTimeMillis() - SettingsStore.MODEL_CACHE_TTL_MS - 1000},\"ignored\":")
        prefs.edit().putString("stt_model_lists", aged).commit()

        assertThat(store.getSttModels("https://old.example.com/v1")).isEmpty()
        // Pruned — a fresh store no longer has it either.
        val fresh = SettingsStore(RuntimeEnvironment.getApplication())
        assertThat(fresh.getSttModels("https://old.example.com/v1")).isEmpty()
    }

    @Test
    fun `fresh cache entry survives read`() {
        store.setSttModels("https://a.example.com/v1", listOf("m"))
        assertThat(store.getSttModels("https://a.example.com/v1")).containsExactly("m")
    }

    @Test
    fun `legacy model list migrates under saved provider baseUrl`() {
        val prefs = RuntimeEnvironment.getApplication()
            .getSharedPreferences("polished_recognition_settings", 0)
        store.sttProvider = SttProviderConfig(displayName = "Groq", baseUrl = "https://api.groq.com/openai/v1", apiToken = "t", model = "whisper-large-v3")
        prefs.edit().putString("stt_model_list", "[\"whisper-large-v3\",\"whisper-large-v3-turbo\"]").commit()

        assertThat(store.getSttModels("https://api.groq.com/openai/v1"))
            .containsExactly("whisper-large-v3", "whisper-large-v3-turbo").inOrder()
        // Legacy key removed after migration.
        assertThat(prefs.getString("stt_model_list", null)).isNull()
    }

    @Test
    fun `legacy model list without saved provider is dropped`() {
        val prefs = RuntimeEnvironment.getApplication()
            .getSharedPreferences("polished_recognition_settings", 0)
        prefs.edit().putString("stt_model_list", "[\"orphan\"]").commit()

        assertThat(store.getSttModels("https://any.example.com")).isEmpty()
        assertThat(prefs.getString("stt_model_list", null)).isNull()
    }

    @Test
    fun `sttProvider null removes key`() {
        store.sttProvider = SttProviderConfig(displayName = "A", baseUrl = "url", apiToken = "tok", model = "mod")
        store.sttProvider = null
        assertThat(store.sttProvider).isNull()
    }

    @Test
    fun `new SettingsStore reads previously saved data`() {
        store.sttProvider = SttProviderConfig(displayName = "X", baseUrl = "url", apiToken = "tok", model = "mod")

        val fresh = SettingsStore(RuntimeEnvironment.getApplication())
        assertThat(fresh.sttProvider!!.displayName).isEqualTo("X")
    }

    @Test
    fun `customLanguages defaults to empty`() {
        assertThat(store.customLanguages).isEmpty()
    }

    @Test
    fun `customLanguages save and load`() {
        val languages = listOf("German", "French", "Italian")
        store.customLanguages = languages
        assertThat(store.customLanguages).containsExactly("German", "French", "Italian").inOrder()
    }

    @Test
    fun `customLanguages round-trips empty list`() {
        store.customLanguages = emptyList()
        assertThat(store.customLanguages).isEmpty()
    }

    @Test
    fun `wrapWidth defaults to 80`() {
        assertThat(store.wrapWidth).isEqualTo(80)
    }

    @Test
    fun `wrapWidth save and load round-trips`() {
        store.wrapWidth = 200
        assertThat(store.wrapWidth).isEqualTo(200)
        store.wrapWidth = 0
        assertThat(store.wrapWidth).isEqualTo(0)
    }

    @Test
    fun `wrapWidthFor falls back to global for null and unknown packages`() {
        store.wrapWidth = 35
        assertThat(store.wrapWidthFor(null)).isEqualTo(35)
        assertThat(store.wrapWidthFor("com.unknown.app")).isEqualTo(35)
    }

    @Test
    fun `wrapWidthFor returns the per-app override`() {
        store.wrapWidth = 35
        seedKnownApp("com.microsoft.office.outlook", System.currentTimeMillis(), wrapWidth = 120)
        val fresh = freshStore()
        assertThat(fresh.wrapWidthFor("com.microsoft.office.outlook")).isEqualTo(120)
        assertThat(fresh.wrapWidthFor("com.whatsapp")).isEqualTo(35)
    }

    @Test
    fun `wrapWidthFor returns 0 to disable wrapping for an app`() {
        seedKnownApp("com.whatsapp", System.currentTimeMillis(), wrapWidth = 0)
        val fresh = freshStore()
        assertThat(fresh.wrapWidthFor("com.whatsapp")).isEqualTo(0)
    }

    @Test
    fun `recordKnownApp learns a new app with package fallback label`() {
        store.recordKnownApp("com.example.chat")
        val learned = store.knownAppsByRecency()
        assertThat(learned).hasSize(1)
        assertThat(learned[0].first).isEqualTo("com.example.chat")
        // Not installed under Robolectric -> label falls back to the package.
        assertThat(learned[0].second.label).isEqualTo("com.example.chat")
    }

    @Test
    fun `recordKnownApp ignores own package and blank input`() {
        val app = RuntimeEnvironment.getApplication()
        store.recordKnownApp(app.packageName)
        store.recordKnownApp("")
        assertThat(store.knownAppsByRecency()).isEmpty()
    }

    @Test
    fun `recordKnownApp throttles rewrites within 24 hours`() {
        store.recordKnownApp("com.example.chat")
        val firstSeen = store.knownAppsByRecency()[0].second.lastSeenMs
        store.recordKnownApp("com.example.chat")
        assertThat(store.knownAppsByRecency()[0].second.lastSeenMs).isEqualTo(firstSeen)
    }

    @Test
    fun `recordKnownApp rewrites after 24 hours and keeps the override`() {
        val old = System.currentTimeMillis() - SettingsStore.KNOWN_APP_REWRITE_INTERVAL_MS - 1000
        seedKnownApp("com.example.chat", old, wrapWidth = 120)
        val fresh = freshStore()
        fresh.recordKnownApp("com.example.chat")
        val learned = fresh.knownAppsByRecency()[0].second
        assertThat(learned.lastSeenMs).isGreaterThan(old)
        assertThat(learned.wrapWidth).isEqualTo(120)
    }

    @Test
    fun `saveKnownAppWidths sets and clears overrides without dropping learned apps`() {
        seedKnownApp("com.a", System.currentTimeMillis())
        seedKnownApp("com.b", System.currentTimeMillis())
        val fresh = freshStore()
        fresh.saveKnownAppWidths(mapOf("com.a" to 120, "com.b" to null))
        assertThat(fresh.wrapWidthFor("com.a")).isEqualTo(120)
        assertThat(fresh.wrapWidthFor("com.b")).isEqualTo(fresh.wrapWidth)
        assertThat(fresh.knownAppsByRecency()).hasSize(2)
    }

    @Test
    fun `forgetKnownApp removes the app and its override`() {
        seedKnownApp("com.a", System.currentTimeMillis(), wrapWidth = 120)
        val fresh = freshStore()
        fresh.forgetKnownApp("com.a")
        assertThat(fresh.knownAppsByRecency()).isEmpty()
        assertThat(fresh.wrapWidthFor("com.a")).isEqualTo(fresh.wrapWidth)
    }

    @Test
    fun `known apps are ordered most recently used first`() {
        val now = System.currentTimeMillis()
        seedKnownApp("com.old", now - 10_000)
        seedKnownApp("com.new", now)
        val fresh = freshStore()
        assertThat(fresh.knownAppsByRecency().map { it.first })
            .containsExactly("com.new", "com.old").inOrder()
    }

    @Test
    fun `recording an app moves it to the top even inside the 24 hour throttle`() {
        val now = System.currentTimeMillis()
        seedKnownApp("com.recent", now)
        seedKnownApp("com.other", now - 5_000)
        val fresh = freshStore()
        // Both are within 24 h, so no rewrite is scheduled — the order must
        // still reflect the just-used app (#102).
        fresh.recordKnownApp("com.other")
        assertThat(fresh.knownAppsByRecency().map { it.first })
            .containsExactly("com.other", "com.recent").inOrder()
    }

    @Test
    fun `recording the target at dictation start makes a new app the top entry immediately`() {
        // #102 amendment: the entry points record the target when the dictation
        // starts, so the currently active app is on top before any insertion.
        seedKnownApp("com.previous", System.currentTimeMillis())
        val fresh = freshStore()
        fresh.recordKnownApp("com.target")
        assertThat(fresh.knownAppsByRecency().map { it.first })
            .containsExactly("com.target", "com.previous").inOrder()
    }

    @Test
    fun `repeated use restores the last-used app to the top`() {
        val now = System.currentTimeMillis()
        seedKnownApp("com.a", now)
        seedKnownApp("com.b", now)
        val fresh = freshStore()
        fresh.recordKnownApp("com.a")
        fresh.recordKnownApp("com.b")
        fresh.recordKnownApp("com.a")
        assertThat(fresh.knownAppsByRecency().map { it.first })
            .containsExactly("com.a", "com.b").inOrder()
    }

    @Test
    fun `forgetting an app also drops it from the in-memory MRU order`() {
        val now = System.currentTimeMillis()
        seedKnownApp("com.a", now)
        seedKnownApp("com.b", now - 5_000)
        val fresh = freshStore()
        fresh.recordKnownApp("com.a")
        fresh.forgetKnownApp("com.a")
        assertThat(fresh.knownAppsByRecency().map { it.first })
            .containsExactly("com.b")
    }

    @Test
    fun `known apps persist across store instances`() {
        store.recordKnownApp("com.example.chat")
        val fresh = freshStore()
        assertThat(fresh.knownAppsByRecency().map { it.first }).containsExactly("com.example.chat")
    }

    /** #116 Phase 2: the per-provider latency-profile storage. */

    @Test
    fun `stt profile round-trips samples keyed by baseUrl model and mediaType`() {
        store.recordSttSample("https://a/v1/", "whisper", "audio/ogg", 21_000, 700)
        store.recordSttSample("https://a/v1/", "whisper", "audio/wav", 21_000, 900)
        store.recordSttSample("https://b/v1/", "whisper", "audio/ogg", 21_000, 5_000)

        val ogg = store.sttProfile("https://a/v1/", "whisper", "audio/ogg")!!
        assertThat(ogg.samples).hasSize(1)
        assertThat(ogg.samples[0].durationMs).isEqualTo(21_000)
        assertThat(ogg.samples[0].elapsedMs).isEqualTo(700)
        // media types and endpoints never mix
        assertThat(store.sttProfile("https://a/v1/", "whisper", "audio/wav")!!.samples[0].elapsedMs)
            .isEqualTo(900)
        assertThat(store.sttProfile("https://b/v1/", "whisper", "audio/ogg")!!.samples[0].elapsedMs)
            .isEqualTo(5_000)
        assertThat(store.sttProfile("https://a/v1/", "other-model", "audio/ogg")).isNull()
    }

    @Test
    fun `stt profile keeps only the newest sample window`() {
        repeat(SttLatencyProfile.MAX_SAMPLES + 10) { i ->
            store.recordSttSample("https://a/v1/", "m", "audio/ogg", 1_000L + i, i.toLong())
        }
        val samples = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!.samples
        assertThat(samples).hasSize(SttLatencyProfile.MAX_SAMPLES)
        assertThat(samples.last().durationMs).isEqualTo(1_000L + SttLatencyProfile.MAX_SAMPLES + 9)
        assertThat(samples.first().durationMs).isEqualTo(1_010L)
    }

    @Test
    fun `encode samples accumulate into a rate (#124)`() {
        store.recordEncodeSample("https://a/v1/", "m", "audio/ogg", 18_000, 1_300)
        store.recordEncodeSample("https://a/v1/", "m", "audio/ogg", 18_000, 1_500)
        val fresh = freshStore()
        val profile = fresh.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        assertThat(profile.encodeAudioMsTotal).isEqualTo(36_000)
        assertThat(profile.encodeRate()!!).isWithin(1e-9).of(2_800.0 / 36_000)
    }

    @Test
    fun `seam counters accumulate and the percentage step re-anchors (#124)`() {
        store.recordSeam("https://a/v1/", "m", "audio/ogg", forced = false)
        store.recordSeam("https://a/v1/", "m", "audio/ogg", forced = true)
        var profile = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        assertThat(profile.seamsTotal).isEqualTo(2)
        assertThat(profile.seamsForced).isEqualTo(1)
        store.setSttProfileSearchPercent("https://a/v1/", "m", "audio/ogg", 35.0)
        profile = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        assertThat(profile.searchPercent).isEqualTo(35.0)
        assertThat(profile.seamsTotalAtStep).isEqualTo(2)
        assertThat(profile.seamsForcedAtStep).isEqualTo(1)
    }

    @Test
    fun `clearSttProfiles wipes every learned profile`() {
        store.recordSttSample("https://a/v1/", "m", "audio/ogg", 1_000, 100)
        store.clearSttProfiles()
        assertThat(store.sttProfile("https://a/v1/", "m", "audio/ogg")).isNull()
    }

    @Test
    fun `profiles written before the version guard are discarded (#119)`() {
        // Simulate a pre-#119 store: samples present, no version key. Their
        // durationMs came from the corrupt WAV pre-roll header and poisoned
        // the auto-sizer's fit, so they must be dropped exactly once.
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("polished_recognition_settings", 0)
            .edit()
            .putString(
                "stt_profiles",
                "{\"https://a/v1/|m|audio/ogg\":{\"samples\":[{\"durationMs\":1000,\"elapsedMs\":900}]}}"
            )
            .remove("stt_profiles_version")
            .commit()

        assertThat(store.sttProfile("https://a/v1/", "m", "audio/ogg")).isNull()
        // the guard stamps the version, so a new sample survives the read
        store.recordSttSample("https://a/v1/", "m", "audio/ogg", 21_000, 700)
        assertThat(store.sttProfile("https://a/v1/", "m", "audio/ogg")!!.samples).hasSize(1)
    }

    @Test
    fun `sliceSecondsOverride defaults to null and round-trips`() {
        assertThat(store.sliceSecondsOverride).isNull()
        store.sliceSecondsOverride = 30f
        assertThat(store.sliceSecondsOverride).isEqualTo(30f)
        store.sliceSecondsOverride = null
        assertThat(store.sliceSecondsOverride).isNull()
    }

    @Test
    fun `legacy fragment override migrates x2 into the slice (#124)`() {
        // the pre-#124 model produced fragments of 2 x the nominal size
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("polished_recognition_settings", 0)
            .edit().putString("fragment_seconds_override", "30").commit()
        assertThat(store.sliceSecondsOverride).isEqualTo(60f)
        // one-shot: the legacy key is gone afterwards
        assertThat(store.sliceSecondsOverride).isEqualTo(60f)
        assertThat(
            RuntimeEnvironment.getApplication()
                .getSharedPreferences("polished_recognition_settings", 0)
                .getString("fragment_seconds_override", null)
        ).isNull()
    }

    @Test
    fun `searchPercentOverride defaults to null and round-trips`() {
        assertThat(store.searchPercentOverride).isNull()
        store.searchPercentOverride = 40f
        assertThat(store.searchPercentOverride).isEqualTo(40f)
        store.searchPercentOverride = null
        assertThat(store.searchPercentOverride).isNull()
    }

    /** #116 Phase 2: the sizer resolves override > profile fit > null. */

    @Test
    fun `sizer returns the manual override and skips the profile`() {
        store.sliceSecondsOverride = 30f
        repeat(SttLatencyProfile.MIN_SAMPLES + 5) {
            store.recordSttSample("https://a/v1/", "m", "audio/ogg", 21_000, 700)
        }
        assertThat(SttFragmentSizer(store).sliceSeconds()).isEqualTo(30.0)
    }

    @Test
    fun `sizer returns null without a provider or a ready profile`() {
        assertThat(SttFragmentSizer(store).sliceSeconds()).isNull()
        store.sttProvider = SttProviderConfig(displayName = "A", baseUrl = "https://a/v1/", apiToken = "t", model = "m")
        store.compressAudio = true // key the samples on the OGG media type
        repeat(SttLatencyProfile.MIN_SAMPLES - 1) {
            store.recordSttSample("https://a/v1/", "m", "audio/ogg", 21_000, 700)
        }
        assertThat(SttFragmentSizer(store).sliceSeconds()).isNull()
    }

    @Test
    fun `sizer derives the slice from the profile and persists nothing (#124)`() {
        store.sttProvider = SttProviderConfig(displayName = "A", baseUrl = "https://a/v1/", apiToken = "t", model = "m")
        store.compressAudio = true // the sizer keys the profile on the OGG media type
        // t = 0.06 + 0.02·S — a slow provider: the cost model must settle below
        // the 180-s cap and above the quality floor.
        repeat(SttLatencyProfile.MIN_SAMPLES) { i ->
            val s = 10.0 + i * 3.0
            store.recordSttSample("https://a/v1/", "m", "audio/ogg",
                (s * 1000).toLong(), ((0.06 + 0.02 * s) * 1000).toLong())
        }
        val first = SttFragmentSizer(store).sliceSeconds()!!
        assertThat(first >= SttLatencyProfile.MIN_SLICE_SECONDS && first <= SttLatencyProfile.MAX_SLICE_SECONDS)
            .isTrue()
        // pure read: resolving twice yields the same value, nothing is anchored
        assertThat(SttFragmentSizer(store).sliceSeconds()).isEqualTo(first)
        assertThat(store.sttProfile("https://a/v1/", "m", "audio/ogg")!!.searchPercent).isNull()
    }

    @Test
    fun `search window falls back to the bootstrap and honours the override (#124)`() {
        assertThat(SttFragmentSizer(store).searchPercent()).isNull()
        store.searchPercentOverride = 45f
        assertThat(SttFragmentSizer(store).searchPercent()).isEqualTo(45.0)
    }

    /**
     * #351: a fit-ready OGG profile (t = 0.06 + 0.02·S) at 30 % with 12
     * seams since the last step and a forced rate above 2 % — the adaptive
     * rule is due to step to 35 %.
     */
    private fun seedReadyProfileWithDueStep() {
        store.sttProvider = SttProviderConfig(
            displayName = "A", baseUrl = "https://a/v1/", apiToken = "t", model = "m"
        )
        store.compressAudio = true
        repeat(SttLatencyProfile.MIN_SAMPLES) { i ->
            val s = 10.0 + i * 3.0
            store.recordSttSample(
                "https://a/v1/", "m", "audio/ogg",
                (s * 1000).toLong(), ((0.06 + 0.02 * s) * 1000).toLong()
            )
        }
        store.setSttProfileSearchPercent("https://a/v1/", "m", "audio/ogg", 30.0)
        repeat(12) { store.recordSeam("https://a/v1/", "m", "audio/ogg", forced = it == 0) }
    }

    @Test
    fun `sizer keeps the manual search override and persists nothing (#351)`() {
        seedReadyProfileWithDueStep()
        store.searchPercentOverride = 45f
        val profile = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        val fit = SttLatencyProfile.fit(profile.samples)!!
        val encodeRate = profile.encodeRate() ?: SttLatencyProfile.DEFAULT_ENCODE_RATE_OGG
        assertThat(SttFragmentSizer(store).sliceSeconds())
            .isWithin(1e-9).of(SttLatencyProfile.chooseSlice(fit, encodeRate, 45.0))
        val after = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        assertThat(after.searchPercent).isEqualTo(30.0)
        assertThat(after.seamsTotalAtStep).isEqualTo(0)
        assertThat(after.seamsForcedAtStep).isEqualTo(0)
    }

    @Test
    fun `sizer sliceSeconds anchors the due step and uses the stepped percentage (#351)`() {
        seedReadyProfileWithDueStep()
        val profile = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        val fit = SttLatencyProfile.fit(profile.samples)!!
        val encodeRate = profile.encodeRate() ?: SttLatencyProfile.DEFAULT_ENCODE_RATE_OGG
        val slice = SttFragmentSizer(store).sliceSeconds()
        assertThat(slice).isWithin(1e-9)
            .of(SttLatencyProfile.chooseSlice(fit, encodeRate, 35.0))
        val anchored = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        assertThat(anchored.searchPercent).isEqualTo(35.0)
        assertThat(anchored.seamsTotalAtStep).isEqualTo(12)
        assertThat(anchored.seamsForcedAtStep).isEqualTo(1)
        assertThat(SttFragmentSizer(store).searchPercent()).isEqualTo(35.0)
    }

    @Test
    fun `resolve returns the due step and seam window without writing (#351)`() {
        seedReadyProfileWithDueStep()
        val sizer = SttFragmentSizer(store)
        val snapshot = sizer.resolve()
        assertThat(snapshot.configured).isTrue()
        assertThat(snapshot.endpoint).isEqualTo("https://a/v1/")
        assertThat(snapshot.model).isEqualTo("m")
        assertThat(snapshot.mediaType).isEqualTo("audio/ogg")
        assertThat(snapshot.currentSearchPercent).isEqualTo(30.0)
        assertThat(snapshot.dueSearchPercent).isEqualTo(35.0)
        assertThat(snapshot.autoSearchPercent).isEqualTo(35.0)
        assertThat(snapshot.seamsTotalInWindow).isEqualTo(12)
        assertThat(snapshot.seamsForcedInWindow).isEqualTo(1)
        assertThat(snapshot.dueSearchPercent).isNotNull()
        val fit = snapshot.fit!!
        assertThat(snapshot.autoSliceSeconds).isWithin(1e-9)
            .of(SttLatencyProfile.chooseSlice(fit, snapshot.encodeRate, 35.0))

        // resolve alone changes nothing in the store
        val untouched = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        assertThat(untouched.searchPercent).isEqualTo(30.0)
        assertThat(untouched.seamsTotalAtStep).isEqualTo(0)

        // searchPercent returns the due step and anchors as before
        assertThat(sizer.searchPercent()).isEqualTo(35.0)
        val anchored = store.sttProfile("https://a/v1/", "m", "audio/ogg")!!
        assertThat(anchored.searchPercent).isEqualTo(35.0)
        assertThat(anchored.seamsTotalAtStep).isEqualTo(12)
        assertThat(anchored.seamsForcedAtStep).isEqualTo(1)
    }

    @Test
    fun `resolve keeps the slice override and the bootstrap without a provider (#351)`() {
        val empty = SttFragmentSizer(store).resolve()
        assertThat(empty.configured).isFalse()
        assertThat(empty.profile).isNull()
        assertThat(empty.autoSliceSeconds).isNull()
        assertThat(empty.autoSearchPercent).isNull()
        assertThat(empty.seamsTotalInWindow).isEqualTo(0)
        assertThat(empty.seamsForcedInWindow).isEqualTo(0)

        seedReadyProfileWithDueStep()
        store.sliceSecondsOverride = 30f
        val overridden = SttFragmentSizer(store).resolve()
        assertThat(overridden.sliceOverrideSeconds).isEqualTo(30.0)
        assertThat(SttFragmentSizer(store).sliceSeconds()).isEqualTo(30.0)
        // the automatic slice is still what auto would choose (35 % due step)
        val fit = overridden.fit!!
        assertThat(overridden.autoSliceSeconds).isWithin(1e-9)
            .of(SttLatencyProfile.chooseSlice(fit, overridden.encodeRate, 35.0))
    }

    @Test
    fun `workbench fifo size defaults to three and clamps to the documented range (#167)`() {
        clearPrefs()
        val s = freshStore()

        assertThat(s.workbenchFifoSize).isEqualTo(3)
        s.workbenchFifoSize = 0
        assertThat(s.workbenchFifoSize).isEqualTo(1)
        s.workbenchFifoSize = 99
        assertThat(s.workbenchFifoSize).isEqualTo(10)
        s.workbenchFifoSize = 5
        assertThat(s.workbenchFifoSize).isEqualTo(5)
    }

    // ---- #357: endpoint test results per endpoint and model -------------------

    private fun sampleEndpointTestResult(
        format: String = SttRequestShape.VERBOSE_JSON,
        failure: String? = null
    ) = SttEndpointTestResult(
        cells = mapOf(
            "response_format_json" to SttEndpointTestOutcome.ACCEPTED,
            "param_prompt" to SttEndpointTestOutcome.ACCEPTED,
            "format_ogg" to SttEndpointTestOutcome.ACCEPTED
        ),
        acceptedFormat = format,
        encoding = "ogg",
        responseFields = listOf("language", "text"),
        transcript = "hello",
        latencyMs = 42L,
        testedAtMs = 1_700_000_000_000L,
        failure = failure,
        errorMessage = if (failure != null) "HTTP 401: unauthorized" else null
    )

    @Test
    fun `endpoint test result round-trips per endpoint and model without touching the ladder`() {
        val a1 = sampleEndpointTestResult()
        val a2 = sampleEndpointTestResult(format = SttRequestShape.JSON)
        val b1 = sampleEndpointTestResult(failure = "AUTH")
        store.rememberEndpointTestResult("https://a.example/v1", "m1", a1)
        store.rememberEndpointTestResult("https://a.example/v1", "m2", a2)
        store.rememberEndpointTestResult("https://b.example/v1", "m1", b1)

        assertThat(store.endpointTestResult("https://a.example/v1", "m1")).isEqualTo(a1)
        assertThat(store.endpointTestResult("https://a.example/v1", "m2")).isEqualTo(a2)
        assertThat(store.endpointTestResult("https://b.example/v1", "m1")).isEqualTo(b1)
        assertThat(settingsPrefs().getString("stt_ladder_knowledge", null)).isNull()
    }

    @Test
    fun `endpoint test result normalizes the base url`() {
        val result = sampleEndpointTestResult()
        store.rememberEndpointTestResult("https://a.example/v1", "m", result)

        assertThat(store.endpointTestResult("https://a.example/v1/", "m")).isEqualTo(result)
        assertThat(store.endpointTestResult("https://A.example/v1/", "m")).isEqualTo(result)
    }

    @Test
    fun `replacing an endpoint test result keeps other models and endpoints`() {
        val first = sampleEndpointTestResult()
        val other = sampleEndpointTestResult(format = SttRequestShape.JSON)
        store.rememberEndpointTestResult("https://a.example/v1", "m1", first)
        store.rememberEndpointTestResult("https://a.example/v1", "m2", other)

        val replacement = sampleEndpointTestResult(failure = "TERMINAL")
        store.rememberEndpointTestResult("https://a.example/v1", "m1", replacement)

        assertThat(store.endpointTestResult("https://a.example/v1", "m1")).isEqualTo(replacement)
        assertThat(store.endpointTestResult("https://a.example/v1", "m2")).isEqualTo(other)
    }

    @Test
    fun `corrupt endpoint test result json reads as null`() {
        settingsPrefs().edit().putString("stt_endpoint_test_results", "not json").commit()
        assertThat(store.endpointTestResult("https://a.example/v1", "m")).isNull()

        settingsPrefs().edit()
            .putString("stt_endpoint_test_results", """{"https://a.example/v1/":[]}""")
            .commit()
        assertThat(store.endpointTestResult("https://a.example/v1", "m")).isNull()

        // An unknown `cells` enum value is corruption, not a usable result.
        settingsPrefs().edit().putString(
            "stt_endpoint_test_results",
            """{"https://a.example/v1/":{"m":{"cells":{"format_ogg":"maybe"},"testedAtMs":1}}}"""
        ).commit()
        assertThat(store.endpointTestResult("https://a.example/v1", "m")).isNull()
    }

    @Test
    fun `blank url is ignored and a model-list refresh keeps the stored endpoint test result`() {
        store.rememberEndpointTestResult("   ", "m", sampleEndpointTestResult())
        store.rememberEndpointTestResult("", "m", sampleEndpointTestResult())
        assertThat(settingsPrefs().contains("stt_endpoint_test_results")).isFalse()
        assertThat(store.endpointTestResult("", "m")).isNull()

        val result = sampleEndpointTestResult()
        store.rememberEndpointTestResult("https://a.example/v1", "m", result)
        store.rememberFormat("https://a.example/v1", "m", SttRequestShape.JSON)
        store.setSttModels("https://a.example/v1", listOf("m"))

        assertThat(store.known("https://a.example/v1", "m")).isEqualTo(KnownSttShape())
        assertThat(store.endpointTestResult("https://a.example/v1", "m")).isEqualTo(result)
    }
}
