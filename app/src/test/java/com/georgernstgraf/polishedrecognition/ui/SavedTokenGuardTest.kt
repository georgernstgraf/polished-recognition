package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.config.LlmProviderConfig
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * #278: the owner's save-path report — an invalid token was stored with
 * "Settings saved" and only the next dictation failed. The guard probes the
 * changed tokens AFTER the save and rolls back only what the provider itself
 * rejected (401/403); offline/unreachable keeps the token (owner decision).
 */
@RunWith(RobolectricTestRunner::class)
class SavedTokenGuardTest {

    private lateinit var store: SettingsStore

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("polished_recognition_settings", 0)

    private fun secrets() = RuntimeEnvironment.getApplication()
        .getSharedPreferences(SettingsStore.SECRETS_PREFS_NAME, 0)

    @Before
    fun setUp() {
        store = (RuntimeEnvironment.getApplication() as PolishedRecognitionApp).settingsStore
        prefs().edit().clear().commit()
        secrets().edit().clear().commit()
        SettingsDraft.clear()
        store.sttProvider = SttProviderConfig(
            displayName = "Whisper",
            baseUrl = "https://stt.example/v1/",
            apiToken = "old-stt",
            model = "whisper-1"
        )
        store.llmProvider = LlmProviderConfig(
            displayName = "Polish",
            baseUrl = "https://llm.example/v1/",
            apiToken = "old-llm",
            model = "gpt-x"
        )
    }

    @After
    fun tearDown() {
        SettingsDraft.clear()
        prefs().edit().clear().commit()
        secrets().edit().clear().commit()
    }

    // ------------------------------------------------------------ classification

    @Test
    fun `2xx is verified and never reverts`() {
        assertThat(SavedTokenGuard.classifyStatus(200)).isEqualTo(SavedTokenGuard.Outcome.VERIFIED)
        assertThat(SavedTokenGuard.classifyStatus(204)).isEqualTo(SavedTokenGuard.Outcome.VERIFIED)
    }

    @Test
    fun `401 and 403 are the only rejecting outcomes`() {
        assertThat(SavedTokenGuard.classifyStatus(401)).isEqualTo(SavedTokenGuard.Outcome.AUTH_REJECTED)
        assertThat(SavedTokenGuard.classifyStatus(403)).isEqualTo(SavedTokenGuard.Outcome.AUTH_REJECTED)
    }

    @Test
    fun `timeout, server errors and redirects prove nothing about the token`() {
        listOf(0, 400, 404, 429, 500, 503).forEach { code ->
            assertThat(SavedTokenGuard.classifyStatus(code))
                .isEqualTo(SavedTokenGuard.Outcome.UNREACHABLE)
        }
    }

    // ------------------------------------------------------------------ attempts

    @Test
    fun `only a changed token with a base URL is probed`() {
        SettingsDraft.sttToken = "old-stt"
        SettingsDraft.llmToken = "new-llm"

        val attempts = SavedTokenGuard.attempts(SettingsDraft, store)

        assertThat(attempts).hasSize(1)
        assertThat(attempts.single().kind).isEqualTo(SavedTokenGuard.Kind.LLM)
        assertThat(attempts.single().token).isEqualTo("new-llm")
        assertThat(attempts.single().previous).isEqualTo("old-llm")
    }

    @Test
    fun `an untouched draft probes nothing`() {
        assertThat(SavedTokenGuard.attempts(SettingsDraft, store)).isEmpty()
    }

    @Test
    fun `a blank token is not probed`() {
        SettingsDraft.sttToken = "   "
        assertThat(SavedTokenGuard.attempts(SettingsDraft, store)).isEmpty()
    }

    @Test
    fun `a token without any base URL is not probed`() {
        store.sttProvider = store.sttProvider!!.copy(baseUrl = "")
        SettingsDraft.sttToken = "new-stt"
        SettingsDraft.sttUrl = ""

        assertThat(SavedTokenGuard.attempts(SettingsDraft, store)).isEmpty()
    }

    @Test
    fun `a token whose provider write a model check blocked is not probed`() {
        SettingsDraft.sttToken = "new-stt"

        val attempts = SavedTokenGuard.attempts(
            SettingsDraft,
            store,
            failed = listOf(SettingsValidation.CHECK_STT_MODEL_EMPTY)
        )

        assertThat(attempts).isEmpty()
    }

    // ---------------------------------------------------------------- the matrix

    @Test
    fun `a provider-rejected token is rolled back and reported as reverted`() = runBlocking {
        // apply() wrote the new token; the probe runs afterwards.
        store.sttProvider = store.sttProvider!!.copy(apiToken = "new-stt")
        val results = mutableListOf<Triple<SavedTokenGuard.Attempt, SavedTokenGuard.Outcome, Boolean>>()

        SavedTokenGuard.run(
            attempts = listOf(attempt("new-stt", "old-stt")),
            probe = { SavedTokenGuard.Outcome.AUTH_REJECTED },
            store = store,
            onResult = { a, o, reverted -> results += Triple(a, o, reverted) }
        )

        assertThat(store.sttProvider!!.apiToken).isEqualTo("old-stt")
        assertThat(results.single().third).isTrue()
    }

    @Test
    fun `an unreachable provider keeps the typed token`() = runBlocking {
        store.sttProvider = store.sttProvider!!.copy(apiToken = "new-stt")
        SavedTokenGuard.run(
            attempts = listOf(attempt("new-stt", "old-stt")),
            probe = { SavedTokenGuard.Outcome.UNREACHABLE },
            store = store,
            onResult = { _, _, _ -> }
        )

        assertThat(store.sttProvider!!.apiToken).isEqualTo("new-stt")
    }

    @Test
    fun `a verified token stays saved`() = runBlocking {
        store.sttProvider = store.sttProvider!!.copy(apiToken = "new-stt")
        SavedTokenGuard.run(
            attempts = listOf(attempt("new-stt", "old-stt")),
            probe = { SavedTokenGuard.Outcome.VERIFIED },
            store = store,
            onResult = { _, _, _ -> }
        )

        assertThat(store.sttProvider!!.apiToken).isEqualTo("new-stt")
    }

    @Test
    fun `a throwing probe counts as unreachable and never reverts`() = runBlocking {
        store.sttProvider = store.sttProvider!!.copy(apiToken = "new-stt")
        SavedTokenGuard.run(
            attempts = listOf(attempt("new-stt", "old-stt")),
            probe = { error("boom") },
            store = store,
            onResult = { _, _, _ -> }
        )

        assertThat(store.sttProvider!!.apiToken).isEqualTo("new-stt")
    }

    @Test
    fun `a newer token typed during the probe wins over the rollback`() = runBlocking {
        // The save wrote "new-stt"; while the probe is in flight the owner
        // re-entered Providers and saved "newest-stt". The late 401 must not
        // clobber that newer value.
        store.sttProvider = store.sttProvider!!.copy(apiToken = "newest-stt")

        val reverted = SavedTokenGuard.revert(attempt("new-stt", "old-stt"), store)

        assertThat(reverted).isFalse()
        assertThat(store.sttProvider!!.apiToken).isEqualTo("newest-stt")
    }

    @Test
    fun `the LLM token rolls back independently of the STT token`() = runBlocking {
        store.llmProvider = store.llmProvider!!.copy(apiToken = "new-llm")

        SavedTokenGuard.revert(
            SavedTokenGuard.Attempt(SavedTokenGuard.Kind.LLM, "https://llm.example/v1/", "new-llm", "old-llm"),
            store
        )

        assertThat(store.llmProvider!!.apiToken).isEqualTo("old-llm")
        assertThat(store.sttProvider!!.apiToken).isEqualTo("old-stt")
    }

    private fun attempt(token: String, previous: String) =
        SavedTokenGuard.Attempt(SavedTokenGuard.Kind.STT, "https://stt.example/v1/", token, previous)
}
