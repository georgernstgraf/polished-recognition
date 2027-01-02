package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.PromptStore
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * #212: the abort-check-name contract of the old `saveAndClose()` — the same
 * checks run in the same order over the draft-or-store effective values, and
 * `apply` skips exactly the entries whose check failed.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsValidationTest {

    private lateinit var store: SettingsStore
    private lateinit var promptStore: PromptStore

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("polished_recognition_settings", 0)

    private fun secrets() = RuntimeEnvironment.getApplication()
        .getSharedPreferences(SettingsStore.SECRETS_PREFS_NAME, 0)

    @Before
    fun setUp() {
        store = (RuntimeEnvironment.getApplication() as PolishedRecognitionApp).settingsStore
        promptStore = (RuntimeEnvironment.getApplication() as PolishedRecognitionApp).promptStore
        prefs().edit().clear().commit()
        secrets().edit().clear().commit()
        SettingsDraft.clear()
    }

    @After
    fun tearDown() {
        prefs().edit().clear().commit()
        secrets().edit().clear().commit()
        SettingsDraft.clear()
    }

    private fun seedProviders() {
        prefs().edit()
            .putString("stt_provider", STT_SEED)
            .putString("llm_provider", LLM_SEED)
            .commit()
    }

    @Test
    fun `a fresh draft is empty`() {
        assertThat(SettingsDraft.isEmpty).isTrue()
        SettingsDraft.sttUrl = "https://x/v1"
        assertThat(SettingsDraft.isEmpty).isFalse()
    }

    @Test
    fun `emptySttModel aborts naming the check`() {
        seedProviders()
        SettingsDraft.sttModel = ""
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .contains(SettingsValidation.CHECK_STT_MODEL_EMPTY)
    }

    @Test
    fun `emptyLlmModel aborts naming the check`() {
        seedProviders()
        SettingsDraft.llmModel = ""
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .contains(SettingsValidation.CHECK_LLM_MODEL_EMPTY)
    }

    @Test
    fun `sttModelOutsideFetchedList is no longer blocking and yields a hint`() {
        seedProviders()
        store.setSttModels("https://seed.example/v1", listOf("only-this-one"))
        try {
            assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
                .doesNotContain(SettingsValidation.CHECK_STT_MODEL_NOT_IN_LIST)
            assertThat(SettingsValidation.nonBlockingModelHints(SettingsDraft, store))
                .contains(SettingsValidation.CHECK_STT_MODEL_NOT_IN_LIST)
        } finally {
            store.setSttModels("https://seed.example/v1", emptyList())
        }
    }

    @Test
    fun `llmModelOutsideFetchedList is no longer blocking and yields a hint`() {
        seedProviders()
        store.setLlmModels("https://seedllm.example/v1", listOf("only-this-one"))
        try {
            assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
                .doesNotContain(SettingsValidation.CHECK_LLM_MODEL_NOT_IN_LIST)
            assertThat(SettingsValidation.nonBlockingModelHints(SettingsDraft, store))
                .contains(SettingsValidation.CHECK_LLM_MODEL_NOT_IN_LIST)
        } finally {
            store.setLlmModels("https://seedllm.example/v1", emptyList())
        }
    }

    @Test
    fun `a model inside the fetched list yields no hint`() {
        seedProviders()
        store.setSttModels("https://seed.example/v1", listOf("seed-model"))
        try {
            assertThat(SettingsValidation.nonBlockingModelHints(SettingsDraft, store)).isEmpty()
        } finally {
            store.setSttModels("https://seed.example/v1", emptyList())
        }
    }

    @Test
    fun `appWrapWidth aborts naming the check`() {
        seedProviders()
        SettingsDraft.pendingAppWrap = "com.example" to "5"
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .contains(SettingsValidation.CHECK_APP_WRAP_WIDTH)
        // The legacy empty / 0 / >= MIN rule (#100).
        SettingsDraft.pendingAppWrap = "com.example" to ""
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .doesNotContain(SettingsValidation.CHECK_APP_WRAP_WIDTH)
        SettingsDraft.pendingAppWrap = "com.example" to "0"
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .doesNotContain(SettingsValidation.CHECK_APP_WRAP_WIDTH)
        SettingsDraft.pendingAppWrap = "com.example" to "20"
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .doesNotContain(SettingsValidation.CHECK_APP_WRAP_WIDTH)
    }

    @Test
    fun `invalidWrapWidth aborts naming the check`() {
        seedProviders()
        SettingsDraft.wrapWidth = "5"
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .contains(SettingsValidation.CHECK_WRAP_WIDTH)
        SettingsDraft.wrapWidth = "0"
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .doesNotContain(SettingsValidation.CHECK_WRAP_WIDTH)
    }

    @Test
    fun `invalidSliceSeconds aborts naming the check`() {
        seedProviders()
        SettingsDraft.sliceAuto = false
        SettingsDraft.sliceSeconds = "2"
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .contains(SettingsValidation.CHECK_SLICE_SECONDS)
        SettingsDraft.sliceSeconds = "21"
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .doesNotContain(SettingsValidation.CHECK_SLICE_SECONDS)
    }

    @Test
    fun `invalidSearchPercent aborts naming the check`() {
        seedProviders()
        SettingsDraft.searchAuto = false
        SettingsDraft.searchPercent = "90"
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .contains(SettingsValidation.CHECK_SEARCH_PERCENT)
        SettingsDraft.searchPercent = "30"
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .doesNotContain(SettingsValidation.CHECK_SEARCH_PERCENT)
    }

    @Test
    fun `invalidWorkbenchFifoSize aborts naming the check`() {
        seedProviders()
        SettingsDraft.workbenchFifoSize = "0"
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .contains(SettingsValidation.CHECK_WORKBENCH_FIFO_SIZE)
        SettingsDraft.workbenchFifoSize = "3"
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store))
            .doesNotContain(SettingsValidation.CHECK_WORKBENCH_FIFO_SIZE)
    }

    @Test
    fun `a fully valid draft passes every check`() {
        seedProviders()
        SettingsDraft.workbenchFifoSize = "5"
        SettingsDraft.wrapWidth = "120"
        SettingsDraft.compressAudio = true
        assertThat(SettingsValidation.failedChecks(SettingsDraft, store)).isEmpty()
    }

    @Test
    fun `apply writes the pending provider config into the SECRETS file only for the token`() {
        seedProviders()
        SettingsDraft.sttUrl = "https://stt.example/v1"
        SettingsDraft.sttModel = "whisper-card"
        SettingsDraft.sttToken = "super-secret-token"

        val context = RuntimeEnvironment.getApplication()
        SettingsValidation.apply(context, SettingsDraft, store, promptStore, emptyList())

        val sttJson = prefs().getString("stt_provider", null)!!
        assertThat(sttJson).contains("whisper-card")
        // #215: the persisted base URL is normalized (one trailing slash).
        assertThat(sttJson).contains("https://stt.example/v1/")
        // #101: the token never lives in the backed-up settings file.
        assertThat(sttJson).doesNotContain("super-secret-token")
        assertThat(secrets().getString("stt_token", null)).isEqualTo("super-secret-token")
    }

    @Test
    fun `apply skips the failing field and applies the rest`() {
        seedProviders()
        SettingsDraft.workbenchFifoSize = "0" // fails workbench-fifo-size
        SettingsDraft.wrapWidth = "120" // valid

        val failed = SettingsValidation.failedChecks(SettingsDraft, store)
        assertThat(failed).contains(SettingsValidation.CHECK_WORKBENCH_FIFO_SIZE)
        SettingsValidation.apply(RuntimeEnvironment.getApplication(), SettingsDraft, store, promptStore, failed.toSet())

        assertThat(store.wrapWidth).isEqualTo(120)
        assertThat(store.workbenchFifoSize).isEqualTo(3) // the previous persisted value
    }

    /**
     * #375: shrinking "Keep last N dictations" prunes through the app's cap —
     * stored dictations only (fix round 1, owner override of Q2: unhealed
     * leftovers never count and are never evicted).
     */
    @Test
    fun `a shrunk FIFO depth evicts stored dictations only and keeps leftovers (#375)`() {
        seedProviders()
        val app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        val audio = File(app.cacheDir, "fifo-seed.wav").apply { writeBytes(ByteArray(64)) }
        app.fragmentJournal.writePending(
            "20250101-1200-aaaaaaaa",
            FragmentJournal.FragmentRecord(index = 0),
            audio
        )
        app.fragmentJournal.writePending(
            "20250201-1200-bbbbbbbb",
            FragmentJournal.FragmentRecord(index = 0),
            audio
        )
        app.dictationStore.clear()
        app.dictationStore.append("alt", prune = false)
        app.dictationStore.append("mittel", prune = false)
        app.dictationStore.append("bleibt", prune = false)
        SettingsDraft.workbenchFifoSize = "1"
        SettingsDraft.wrapWidth = "120"

        val failed = SettingsValidation.failedChecks(SettingsDraft, store)
        assertThat(failed).doesNotContain(SettingsValidation.CHECK_WORKBENCH_FIFO_SIZE)
        SettingsValidation.apply(
            RuntimeEnvironment.getApplication(), SettingsDraft, store, promptStore, failed.toSet()
        )

        assertThat(store.workbenchFifoSize).isEqualTo(1)
        // three dictations, cap 1 → only the newest dictation survives
        assertThat(app.dictationStore.loadAll().map { it.raw }).containsExactly("bleibt")
        // the two unhealed leftovers never counted and are untouched
        assertThat(app.fragmentJournal.recoverableSessions().map { it.sessionId })
            .containsExactly("20250101-1200-aaaaaaaa", "20250201-1200-bbbbbbbb")
    }

    @Test
    fun `apply saves a typed stt model outside the fetched list and normalizes the url`() {
        seedProviders()
        store.setSttModels("https://seed.example/v1", listOf("only-this-one"))
        SettingsDraft.sttModel = "typed-model"
        SettingsDraft.sttUrl = "https://Seed.Example/v1"
        SettingsDraft.wrapWidth = "120"
        try {
            val failed = SettingsValidation.failedChecks(SettingsDraft, store)
            assertThat(failed).isEmpty()
            assertThat(SettingsValidation.nonBlockingModelHints(SettingsDraft, store))
                .contains(SettingsValidation.CHECK_STT_MODEL_NOT_IN_LIST)
            SettingsValidation.apply(
                RuntimeEnvironment.getApplication(), SettingsDraft, store, promptStore, failed.toSet()
            )
            val json = prefs().getString("stt_provider", null)!!
            assertThat(json).contains("typed-model")
            assertThat(json).contains("https://seed.example/v1/")
            assertThat(store.wrapWidth).isEqualTo(120)
        } finally {
            store.setSttModels("https://seed.example/v1", emptyList())
        }
    }

    @Test
    fun `empty stt model still blocks the provider write and keeps the stored config`() {
        seedProviders()
        SettingsDraft.sttModel = ""
        SettingsDraft.wrapWidth = "120"
        val failed = SettingsValidation.failedChecks(SettingsDraft, store)
        assertThat(failed).contains(SettingsValidation.CHECK_STT_MODEL_EMPTY)
        SettingsValidation.apply(
            RuntimeEnvironment.getApplication(), SettingsDraft, store, promptStore, failed.toSet()
        )
        // The failing entry keeps its previous persisted value (the token
        // may have migrated into the secrets file on the first read — the
        // #101 behavior): the seed model is still there.
        assertThat(prefs().getString("stt_provider", null)).contains("seed-model")
        // ...while the rest applied.
        assertThat(store.wrapWidth).isEqualTo(120)
    }

    @Test
    fun `apply persists the normalized llm base url`() {
        seedProviders()
        SettingsDraft.llmUrl = "https://OpenRouter.ai/api/v1/"
        SettingsValidation.apply(
            RuntimeEnvironment.getApplication(), SettingsDraft, store, promptStore, emptySet()
        )
        val json = prefs().getString("llm_provider", null)!!
        assertThat(json).contains("https://openrouter.ai/api/v1/")
    }

    @Test
    fun `apply writes only pending prompts and leaves the store untouched otherwise`() {
        val beforeSystem = promptStore.get(PromptStore.KEY_SYSTEM)
        val beforeTranslate = promptStore.get(PromptStore.KEY_TRANSLATE)
        val beforeSummary = promptStore.get(PromptStore.KEY_SUMMARY)
        SettingsDraft.systemPrompt = "edited prompt"
        SettingsValidation.apply(
            RuntimeEnvironment.getApplication(), SettingsDraft, store, promptStore, emptySet()
        )
        assertThat(promptStore.get(PromptStore.KEY_SYSTEM)).isEqualTo("edited prompt")
        assertThat(promptStore.get(PromptStore.KEY_TRANSLATE)).isEqualTo(beforeTranslate)
        assertThat(promptStore.get(PromptStore.KEY_SUMMARY)).isEqualTo(beforeSummary)

        SettingsDraft.clear()
        SettingsDraft.targetLanguageClause = "edited clause"
        SettingsValidation.apply(
            RuntimeEnvironment.getApplication(), SettingsDraft, store, promptStore, emptySet()
        )
        assertThat(promptStore.get(PromptStore.KEY_SYSTEM)).isEqualTo("edited prompt")
        assertThat(promptStore.get(PromptStore.KEY_TRANSLATE)).isEqualTo("edited clause")
        assertThat(beforeSystem).isNotEqualTo("edited prompt")

        // #271: the third prompt is written the same way — verbatim, and an
        // empty value is persisted as the off switch.
        SettingsDraft.clear()
        SettingsDraft.summaryPrompt = ""
        SettingsValidation.apply(
            RuntimeEnvironment.getApplication(), SettingsDraft, store, promptStore, emptySet()
        )
        assertThat(promptStore.get(PromptStore.KEY_SUMMARY)).isEmpty()
    }

    // ---- #327: audio-focus ducking effective value ---------------------------

    @Test
    fun `audioFocusDuck draft wins over store and null falls back`() {
        store.audioFocusDuck = false
        assertThat(SettingsValidation.audioFocusDuck(SettingsDraft, store)).isFalse()
        SettingsDraft.audioFocusDuck = true
        assertThat(SettingsValidation.audioFocusDuck(SettingsDraft, store)).isTrue()
        SettingsDraft.clear()
        store.audioFocusDuck = true
        assertThat(SettingsValidation.audioFocusDuck(SettingsDraft, store)).isTrue()
        SettingsDraft.audioFocusDuck = false
        assertThat(SettingsValidation.audioFocusDuck(SettingsDraft, store)).isFalse()
    }

    @Test
    fun `a pending audio focus duck alone makes the draft non-empty`() {
        assertThat(SettingsDraft.isEmpty).isTrue()
        SettingsDraft.audioFocusDuck = true
        assertThat(SettingsDraft.isEmpty).isFalse()
        SettingsDraft.clear()
        assertThat(SettingsDraft.isEmpty).isTrue()
    }

    // ---- #371: preview-only seam markers in the draft/apply flow -------------

    @Test
    fun `seamMarkers draft wins over store and null falls back`() {
        store.seamMarkers = false
        assertThat(SettingsValidation.seamMarkers(SettingsDraft, store)).isFalse()
        SettingsDraft.seamMarkers = true
        assertThat(SettingsValidation.seamMarkers(SettingsDraft, store)).isTrue()
        SettingsDraft.clear()
        store.seamMarkers = true
        assertThat(SettingsValidation.seamMarkers(SettingsDraft, store)).isTrue()
        SettingsDraft.seamMarkers = false
        assertThat(SettingsValidation.seamMarkers(SettingsDraft, store)).isFalse()
    }

    @Test
    fun `a pending seam markers toggle alone makes the draft non-empty`() {
        assertThat(SettingsDraft.isEmpty).isTrue()
        SettingsDraft.seamMarkers = true
        assertThat(SettingsDraft.isEmpty).isFalse()
        SettingsDraft.clear()
        assertThat(SettingsDraft.isEmpty).isTrue()
    }

    @Test
    fun `apply persists the pending seam markers and an untouched draft keeps the stored value`() {
        store.seamMarkers = false
        SettingsDraft.seamMarkers = true
        SettingsValidation.apply(
            RuntimeEnvironment.getApplication(), SettingsDraft, store, promptStore, emptySet()
        )
        assertThat(store.seamMarkers).isTrue()

        SettingsDraft.clear()
        SettingsValidation.apply(
            RuntimeEnvironment.getApplication(), SettingsDraft, store, promptStore, emptySet()
        )
        assertThat(store.seamMarkers).isTrue()
    }

    // ---- #153: the reasoning effort in the draft/apply flow -------------------

    @Test
    fun `a pending reasoning effort alone makes the draft non-empty`() {
        assertThat(SettingsDraft.isEmpty).isTrue()
        SettingsDraft.llmReasoningEffort = "low"
        assertThat(SettingsDraft.isEmpty).isFalse()
    }

    @Test
    fun `apply persists the pending reasoning effort when the model advertises it`() {
        seedProviders()
        store.setLlmModels(
            "https://seedllm.example/v1",
            listOf("seed-llm-model"),
            reasoningEfforts = mapOf("seed-llm-model" to listOf("low", "high", "max"))
        )
        SettingsDraft.llmReasoningEffort = "high"

        SettingsValidation.apply(RuntimeEnvironment.getApplication(), SettingsDraft, store, promptStore, emptySet())

        assertThat(store.llmProvider!!.reasoningEffort).isEqualTo("high")
    }

    @Test
    fun `apply normalizes a stale reasoning effort to null (nothing sent)`() {
        seedProviders()
        // No capability info in the cache (pre-#153 shape or a provider
        // without the extension): the stored choice must not go on the wire.
        store.setLlmModels("https://seedllm.example/v1", listOf("seed-llm-model"))
        SettingsDraft.llmReasoningEffort = "high"

        SettingsValidation.apply(RuntimeEnvironment.getApplication(), SettingsDraft, store, promptStore, emptySet())

        assertThat(store.llmProvider!!.reasoningEffort).isNull()
    }

    private companion object {
        const val STT_SEED =
            """{"displayName":"seed","baseUrl":"https://seed.example/v1","apiToken":"t","model":"seed-model"}"""
        const val LLM_SEED =
            """{"displayName":"seedLlm","baseUrl":"https://seedllm.example/v1","apiToken":"t","model":"seed-llm-model"}"""
    }
}
