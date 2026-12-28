package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.api.HttpTokenProbe
import com.georgernstgraf.polishedrecognition.api.OpenCodeSessionInterceptor
import com.georgernstgraf.polishedrecognition.config.LlmProviderConfig
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.common.truth.Truth.assertThat
import io.mockk.CapturingSlot
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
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
 *
 * The second owner test (2026-12-12, build `8ded45c`) failed: the toast said
 * "the previous token is kept" while the rejected token stayed effective.
 * Tests 1, 2, 3 and 5 below pin the two causes — a rollback that reports a
 * setter call instead of a read-back, and a shared-endpoint vault entry the
 * rollback never overwrote. On `8ded45c` the BEHAVIOUR of tests 1 and 5 is
 * red; they are also not compilable there (they use
 * `SettingsStore.rollbackSttToken`, `Verdict` and `SavedTokenGuard.rollback`,
 * which did not exist), so "red" means the behaviour, not the build.
 */
@RunWith(RobolectricTestRunner::class)
class SavedTokenGuardTest {

    private lateinit var store: SettingsStore

    private val context get() = RuntimeEnvironment.getApplication()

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
        SavedTokenGuard.testOverride = null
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
    fun `an answered non-2xx status is http answered and never offline or rejected`() {
        // #338: any server answer other than 2xx/401/403 proves nothing about
        // the token but IS an answer — 404/405 from a server without /models
        // (stock whisper-server), 400 (#153), 429, 5xx, a leftover 3xx.
        listOf(404, 405, 400, 429, 500, 503, 302).forEach { code ->
            assertThat(SavedTokenGuard.classifyStatus(code))
                .isEqualTo(SavedTokenGuard.Outcome.HTTP_ANSWERED(code))
            assertThat(SavedTokenGuard.classifyStatus(code))
                .isNotEqualTo(SavedTokenGuard.Outcome.AUTH_REJECTED)
            assertThat(SavedTokenGuard.classifyStatus(code))
                .isNotEqualTo(SavedTokenGuard.Outcome.UNREACHABLE)
        }
        // No server answer at all (synthetic sentinel) stays unreachable.
        assertThat(SavedTokenGuard.classifyStatus(0))
            .isEqualTo(SavedTokenGuard.Outcome.UNREACHABLE)
    }

    @Test
    fun `a 400 from the opencode-go model listing is not a rejection`() {
        // The Go endpoint answers 400 when `x-opencode-session` is missing
        // (#153). That is "we learned nothing", never "the token is wrong" —
        // otherwise the predecessor probe would delete a valid token.
        assertThat(SavedTokenGuard.classifyStatus(400))
            .isEqualTo(SavedTokenGuard.Outcome.HTTP_ANSWERED(400))
        assertThat(SavedTokenGuard.classifyStatus(400))
            .isNotEqualTo(SavedTokenGuard.Outcome.AUTH_REJECTED)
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
        // the ping needs the effective model (owner decision F5)
        assertThat(attempts.single().model).isEqualTo("gpt-x")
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

    @Test
    fun `an unchanged endpoint takes the active token as previous`() {
        // The draft URL differs only by the trailing slash — same provider.
        SettingsDraft.sttUrl = "https://stt.example/v1"
        SettingsDraft.sttToken = "typed-stt"

        val attempt = SavedTokenGuard.attempts(SettingsDraft, store).single()

        assertThat(attempt.previous).isEqualTo("old-stt")
    }

    @Test
    fun `a changed endpoint takes the vault entry of the new url as previous`() {
        // The vault remembers one credential per endpoint (#214).
        store.sttProvider = store.sttProvider!!.copy(
            baseUrl = "https://other.example/v1",
            apiToken = "other-token"
        )
        store.sttProvider = store.sttProvider!!.copy(
            baseUrl = "https://stt.example/v1/",
            apiToken = "old-stt"
        )
        SettingsDraft.sttUrl = "https://other.example/v1/"
        SettingsDraft.sttToken = "typed-stt"

        val attempt = SavedTokenGuard.attempts(SettingsDraft, store).single()

        // NOT the old active token — that one belongs to a different endpoint.
        assertThat(attempt.previous).isEqualTo("other-token")
        assertThat(attempt.baseUrl).isEqualTo("https://other.example/v1/")
    }

    // ---------------------------------------------------------------- the matrix

    @Test
    fun `a provider-rejected token is rolled back and reported as reverted`() = runBlocking {
        // apply() wrote the new token; the probe runs afterwards. The stored
        // predecessor is valid, so it is restored and verified (F3).
        store.sttProvider = store.sttProvider!!.copy(apiToken = "new-stt")
        val verdicts = mutableListOf<SavedTokenGuard.Verdict>()
        val attempt = attempt("new-stt", "old-stt")

        SavedTokenGuard.run(
            attempts = listOf(attempt),
            probe = { a ->
                if (a.token == "old-stt") SavedTokenGuard.Outcome.VERIFIED
                else SavedTokenGuard.Outcome.AUTH_REJECTED
            },
            store = store,
            onResult = { _, verdict -> verdicts += verdict }
        )

        assertThat(store.sttProvider!!.apiToken).isEqualTo("old-stt")
        assertThat(verdicts.single().rollback).isEqualTo(SettingsStore.RollbackResult.APPLIED)
        assertThat(verdicts.single().previousOutcome)
            .isEqualTo(SavedTokenGuard.Outcome.VERIFIED)
        assertThat(verdicts.single().cleared).isFalse()
        // "kept" is rendered only because the read-back proves it.
        assertThat(SavedTokenGuard.messageFor(context, attempt, verdicts.single()))
            .isEqualTo(
                context.getString(R.string.settings_token_rejected_reverted, "Transcription")
            )
    }

    @Test
    fun `a rejected token whose previous token is also rejected is cleared, not kept`() = runBlocking {
        store.sttProvider = store.sttProvider!!.copy(apiToken = "invalid2")
        val verdicts = mutableListOf<SavedTokenGuard.Verdict>()
        val attempt = attempt("invalid2", "invalid1")

        SavedTokenGuard.run(
            attempts = listOf(attempt),
            probe = { SavedTokenGuard.Outcome.AUTH_REJECTED },
            store = store,
            onResult = { _, verdict -> verdicts += verdict }
        )

        // The rollback itself landed (verified) …
        assertThat(verdicts.single().rollback).isEqualTo(SettingsStore.RollbackResult.APPLIED)
        // … but the predecessor it restored is rejected as well (F4): GONE.
        assertThat(store.sttProvider!!.apiToken).isEmpty()
        assertThat(store.vaultTokenFor("https://stt.example/v1/")).isNull()
        assertThat(verdicts.single().cleared).isTrue()
        assertThat(SavedTokenGuard.messageFor(context, attempt, verdicts.single()))
            .isEqualTo(
                context.getString(R.string.settings_token_previous_dead, "Transcription")
            )
    }

    @Test
    fun `an unreachable provider keeps the typed token`() = runBlocking {
        store.sttProvider = store.sttProvider!!.copy(apiToken = "new-stt")
        SavedTokenGuard.run(
            attempts = listOf(attempt("new-stt", "old-stt")),
            probe = { SavedTokenGuard.Outcome.UNREACHABLE },
            store = store,
            onResult = { _, _ -> }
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
            onResult = { _, _ -> }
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
            onResult = { _, _ -> }
        )

        assertThat(store.sttProvider!!.apiToken).isEqualTo("new-stt")
    }

    @Test
    fun `a newer token typed during the probe is left alone`() = runBlocking {
        // The save wrote "new-stt"; while the probe is in flight the owner
        // re-entered Providers and saved "newest-stt". The late 401 must not
        // clobber that newer value, and the guard must stay silent about it.
        store.sttProvider = store.sttProvider!!.copy(apiToken = "newest-stt")
        val attempt = attempt("new-stt", "old-stt")

        val verdict = SavedTokenGuard.verdict(
            attempt,
            SavedTokenGuard.Outcome.AUTH_REJECTED,
            { SavedTokenGuard.Outcome.AUTH_REJECTED },
            store
        )

        assertThat(verdict.rollback).isEqualTo(SettingsStore.RollbackResult.SUPERSEDED)
        assertThat(SavedTokenGuard.messageFor(context, attempt, verdict)).isNull()
        assertThat(store.sttProvider!!.apiToken).isEqualTo("newest-stt")
    }

    @Test
    fun `the LLM token rolls back independently of the STT token`() = runBlocking {
        store.llmProvider = store.llmProvider!!.copy(apiToken = "new-llm")

        SavedTokenGuard.rollback(
            SavedTokenGuard.Attempt(
                SavedTokenGuard.Kind.LLM,
                "https://llm.example/v1/",
                "new-llm",
                "old-llm"
            ),
            store
        )

        assertThat(store.llmProvider!!.apiToken).isEqualTo("old-llm")
        assertThat(store.sttProvider!!.apiToken).isEqualTo("old-stt")
    }

    // ------------------------------------------------- verified end state (#278)

    @Test
    fun `the rollback is verified by read-back`() {
        // Secret and vault had drifted apart — the old rollback wrote only one
        // of them and reported success anyway.
        store.sttProvider = store.sttProvider!!.copy(apiToken = "bad-stt")
        secrets().edit()
            .putString("token_vault", """{"https://stt.example/v1":"old-stt"}""")
            .commit()

        val result = store.rollbackSttToken("bad-stt", "old-stt")

        assertThat(result).isEqualTo(SettingsStore.RollbackResult.APPLIED)
        assertThat(store.sttProvider!!.apiToken).isEqualTo("old-stt")
        assertThat(store.vaultTokenFor("https://stt.example/v1/")).isEqualTo("old-stt")
    }

    @Test
    fun `a rollback that the store cannot land is reported as failed`() {
        // FAILED is not constructible against the real store (the rollback is
        // one synchronized write-and-read block, and readProvider is private),
        // so only the message level is pinned — see plan review N2.
        val attempt = attempt("new-stt", "old-stt")
        val verdict = SavedTokenGuard.Verdict(
            outcome = SavedTokenGuard.Outcome.AUTH_REJECTED,
            rollback = SettingsStore.RollbackResult.FAILED,
            resolvedToken = "new-stt"
        )

        assertThat(SavedTokenGuard.messageFor(context, attempt, verdict))
            .isEqualTo(
                context.getString(R.string.settings_token_rollback_failed, "Transcription")
            )
    }

    @Test
    fun `the kept message requires the read-back, not the write call`() {
        // The shipped build rendered "the previous token is kept" from the
        // return of a setter. A store that still resolves the REJECTED token
        // must never produce that sentence, whatever the rollback reported.
        val attempt = attempt("new-stt", "old-stt")
        val verdict = SavedTokenGuard.Verdict(
            outcome = SavedTokenGuard.Outcome.AUTH_REJECTED,
            rollback = SettingsStore.RollbackResult.APPLIED,
            previousOutcome = SavedTokenGuard.Outcome.VERIFIED,
            resolvedToken = "new-stt"
        )

        assertThat(SavedTokenGuard.messageFor(context, attempt, verdict))
            .isEqualTo(
                context.getString(R.string.settings_token_rollback_failed, "Transcription")
            )
        assertThat(SavedTokenGuard.messageFor(context, attempt, verdict))
            .isNotEqualTo(
                context.getString(R.string.settings_token_rejected_reverted, "Transcription")
            )
    }

    @Test
    fun `a verified predecessor is reported as kept`() {
        val attempt = attempt("new-stt", "old-stt")
        val verdict = SavedTokenGuard.Verdict(
            outcome = SavedTokenGuard.Outcome.AUTH_REJECTED,
            rollback = SettingsStore.RollbackResult.APPLIED,
            previousOutcome = SavedTokenGuard.Outcome.VERIFIED,
            resolvedToken = "old-stt"
        )

        assertThat(SavedTokenGuard.messageFor(context, attempt, verdict))
            .isEqualTo(
                context.getString(R.string.settings_token_rejected_reverted, "Transcription")
            )
    }

    @Test
    fun `an unverified predecessor is reported as restored but not verified`() {
        val attempt = attempt("new-stt", "old-stt")
        val verdict = SavedTokenGuard.Verdict(
            outcome = SavedTokenGuard.Outcome.AUTH_REJECTED,
            rollback = SettingsStore.RollbackResult.APPLIED,
            previousOutcome = SavedTokenGuard.Outcome.UNREACHABLE,
            resolvedToken = "old-stt"
        )

        assertThat(SavedTokenGuard.messageFor(context, attempt, verdict))
            .isEqualTo(
                context.getString(R.string.settings_token_previous_unverified, "Transcription")
            )
    }

    @Test
    fun `an empty predecessor asks for a valid token`() {
        val attempt = attempt("new-stt", "")
        val verdict = SavedTokenGuard.Verdict(
            outcome = SavedTokenGuard.Outcome.AUTH_REJECTED,
            rollback = SettingsStore.RollbackResult.APPLIED,
            resolvedToken = ""
        )

        assertThat(SavedTokenGuard.messageFor(context, attempt, verdict))
            .isEqualTo(
                context.getString(R.string.settings_token_no_previous, "Transcription")
            )
    }

    @Test
    fun `a superseded rollback says nothing`() {
        val attempt = attempt("new-stt", "old-stt")
        val verdict = SavedTokenGuard.Verdict(
            outcome = SavedTokenGuard.Outcome.AUTH_REJECTED,
            rollback = SettingsStore.RollbackResult.SUPERSEDED,
            resolvedToken = "newest-stt"
        )

        assertThat(SavedTokenGuard.messageFor(context, attempt, verdict)).isNull()
    }

    @Test
    fun `an unreachable provider warns without claiming anything was kept`() {
        val attempt = attempt("new-stt", "old-stt")
        val verdict = SavedTokenGuard.Verdict(
            outcome = SavedTokenGuard.Outcome.UNREACHABLE,
            resolvedToken = "new-stt"
        )

        assertThat(SavedTokenGuard.messageFor(context, attempt, verdict))
            .isEqualTo(context.getString(R.string.settings_token_unverified, "Transcription"))
    }

    @Test
    fun `an http-answered probe warns with the status and never says offline`() {
        val attempt = attempt("new-stt", "old-stt")
        val verdict = SavedTokenGuard.Verdict(
            outcome = SavedTokenGuard.Outcome.HTTP_ANSWERED(404),
            resolvedToken = "new-stt"
        )

        val message = SavedTokenGuard.messageFor(context, attempt, verdict)
        assertThat(message)
            .isEqualTo(
                context.getString(R.string.settings_token_http_unverified, "Transcription", 404)
            )
        assertThat(message!!).doesNotContain("offline")
    }

    @Test
    fun `a 404 probe keeps the token and never probes the predecessor`() = runBlocking {
        // #338: a whisper-server answers 404 on GET /models while its
        // transcription works — the token stays saved and the old value is
        // never probed or cleared.
        store.sttProvider = store.sttProvider!!.copy(apiToken = "new-stt")
        val attempt = attempt("new-stt", "old-stt")
        var probes = 0
        val verdict = SavedTokenGuard.verdict(
            attempt,
            SavedTokenGuard.Outcome.HTTP_ANSWERED(404),
            { probes++; SavedTokenGuard.Outcome.VERIFIED },
            store
        )

        assertThat(verdict.rollback).isNull()
        assertThat(verdict.previousOutcome).isNull()
        assertThat(verdict.resolvedToken).isEqualTo("new-stt")
        assertThat(probes).isEqualTo(0)
        assertThat(store.sttProvider!!.apiToken).isEqualTo("new-stt")
        assertThat(SavedTokenGuard.messageFor(context, attempt, verdict))
            .isEqualTo(
                context.getString(R.string.settings_token_http_unverified, "Transcription", 404)
            )
    }

    // ------------------------------------------------------------ the LLM probe

    @Test
    fun `the LLM probe pings the chat endpoint and a 2xx listing without a model is not verified`() {
        assertThat(HttpTokenProbe.usesPing("gpt-x")).isTrue()
        assertThat(HttpTokenProbe.usesPing("")).isFalse()
        assertThat(HttpTokenProbe.usesPing(null)).isFalse()

        // An unauthenticated /models proves nothing (OpenRouter returns
        // models for any token) — 2xx must read as "not verified" with the
        // honest HTTP status (#338), never VERIFIED and never offline.
        assertThat(HttpTokenProbe.classifyListingWithoutModel(200))
            .isEqualTo(SavedTokenGuard.Outcome.HTTP_ANSWERED(200))
        assertThat(HttpTokenProbe.classifyListingWithoutModel(204))
            .isEqualTo(SavedTokenGuard.Outcome.HTTP_ANSWERED(204))
        assertThat(HttpTokenProbe.classifyListingWithoutModel(200))
            .isNotEqualTo(SavedTokenGuard.Outcome.VERIFIED)
        // A 401/403 still proves the rejection without a model.
        assertThat(HttpTokenProbe.classifyListingWithoutModel(401))
            .isEqualTo(SavedTokenGuard.Outcome.AUTH_REJECTED)
        assertThat(HttpTokenProbe.classifyListingWithoutModel(403))
            .isEqualTo(SavedTokenGuard.Outcome.AUTH_REJECTED)
        assertThat(HttpTokenProbe.classifyListingWithoutModel(404))
            .isEqualTo(SavedTokenGuard.Outcome.HTTP_ANSWERED(404))
        assertThat(HttpTokenProbe.classifyListingWithoutModel(500))
            .isEqualTo(SavedTokenGuard.Outcome.HTTP_ANSWERED(500))
    }

    @Test
    fun `the probe client carries the OpenCode session header`() {
        val app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        val expectedSession = store.opencodeSessionId

        val client = app.tokenProbeClient()

        // (a) the probe rides on the CHAT client — without the interceptor the
        // Go endpoint answers 400 and every token would read "not verified".
        assertThat(client.interceptors.any { it is OpenCodeSessionInterceptor }).isTrue()

        // (b) a Go request gets the stable session id …
        val interceptor = client.interceptors.filterIsInstance<OpenCodeSessionInterceptor>().single()
        val goRequest = Request.Builder()
            .url("https://opencode.ai/inference/go/openai/v1/models")
            .build()
        val (goChain, goCaptured) = chainFor(goRequest)
        interceptor.intercept(goChain)
        assertThat(goCaptured.captured.header(OpenCodeSessionInterceptor.SESSION_HEADER))
            .isEqualTo(expectedSession)

        // … and a foreign host stays byte-identical.
        val foreign = Request.Builder()
            .url("https://api.groq.com/openai/v1/models")
            .build()
        val (foreignChain, foreignCaptured) = chainFor(foreign)
        interceptor.intercept(foreignChain)
        assertThat(foreignCaptured.captured).isSameInstanceAs(foreign)
    }

    /** A minimal chain that records the request it is asked to proceed with. */
    private fun chainFor(request: Request): Pair<Interceptor.Chain, CapturingSlot<Request>> {
        val chain = mockk<Interceptor.Chain>()
        val captured = slot<Request>()
        every { chain.request() } returns request
        every { chain.proceed(capture(captured)) } answers {
            Response.Builder()
                .request(captured.captured)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .build()
        }
        return chain to captured
    }

    private fun attempt(token: String, previous: String) =
        SavedTokenGuard.Attempt(SavedTokenGuard.Kind.STT, "https://stt.example/v1/", token, previous)
}
