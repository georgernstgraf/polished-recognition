package com.georgernstgraf.polishedrecognition.api

import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.api.dto.ChatMessage
import com.georgernstgraf.polishedrecognition.api.dto.ChatRequest
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.ui.SavedTokenGuard
import com.google.gson.GsonBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

/**
 * #278: the background token probe behind [SavedTokenGuard].
 *
 * **STT** reuses the exact request the "Fetch Models" button uses (the
 * OpenAI-compatible model listing), so "rejected" means what the provider
 * says on that same wire. A real transcription would cost audio and money.
 *
 * **LLM** uses the same mini chat the "Test Token" button sends
 * (`chat/completions`, `max_tokens = 1`, owner decision F5) — a `/models`
 * listing is unauthenticated on some providers (OpenRouter returns models for
 * any token), so it cannot prove an LLM token either way
 * (`docs/ai/decisions/stt-providers.md`). Without a model there is nothing to
 * chat with: the probe falls back to the listing and then can only ever
 * report "not verified" — a 2xx listing is NOT `VERIFIED`
 * ([classifyListingWithoutModel]). Only 401/403 is a rejection (#338: a
 * modelless listing answer is always `HTTP_ANSWERED(status)`, never
 * `VERIFIED` and never "offline").
 *
 * Only the STATUS CODE is classified; the error body is irrelevant here (the
 * guard never shows provider text). Exceptions never escape: a thrown
 * IOException/DNS/timeout IS the `UNREACHABLE` outcome, which by the owner's
 * matrix keeps the token.
 *
 * ⚠ The client comes from [PolishedRecognitionApp.tokenProbeClient] — the
 * CHAT client (it carries `OpenCodeSessionInterceptor`, without which the Go
 * endpoint answers HTTP 400 and every token would read as "not verified",
 * #153) with short probe timeouts instead of the 600-s dictation ones (#115:
 * a dead provider must not hang the verdict for ten minutes). Foreign hosts
 * stay byte-identical — the interceptor only touches
 * `opencode.ai/inference/go/…`.
 *
 * The predecessor probe (owner decision F3) runs on this same instance, so
 * the worst case is two sequential probes — but only after a rejection.
 */
class HttpTokenProbe(private val app: PolishedRecognitionApp) {

    private val client = app.tokenProbeClient()

    suspend fun probe(attempt: SavedTokenGuard.Attempt): SavedTokenGuard.Outcome =
        withContext(Dispatchers.IO) {
            try {
                val code = when (attempt.kind) {
                    SavedTokenGuard.Kind.STT ->
                        api<OpenAiSttApiService>(attempt.baseUrl)
                            .listModelsSync("Bearer ${attempt.token}").execute().code()

                    SavedTokenGuard.Kind.LLM ->
                        if (usesPing(attempt.model)) {
                            api<OpenAiChatApiService>(attempt.baseUrl)
                                .chatSync("Bearer ${attempt.token}", ping(attempt.model.orEmpty()))
                                .execute().code()
                        } else {
                            return@withContext classifyListingWithoutModel(
                                api<OpenAiChatApiService>(attempt.baseUrl)
                                    .listModelsSync("Bearer ${attempt.token}").execute().code()
                            )
                        }
                }
                SavedTokenGuard.classifyStatus(code)
            } catch (e: Exception) {
                SavedTokenGuard.Outcome.UNREACHABLE
            }
        }

    /** The "Test Token" ping, verbatim (`max_tokens = 1`, no reasoning effort). */
    private fun ping(model: String): ChatRequest = ChatRequest(
        model = model,
        messages = listOf(ChatMessage(role = "user", content = "ping")),
        maxTokens = 1,
        reasoningEffort = null
    )

    private inline fun <reified T> api(baseUrl: String): T {
        // #215 (F3): normalized endpoint (exactly one trailing slash).
        val url = SettingsStore.normalizeBaseUrl(baseUrl)
        return Retrofit.Builder()
            .baseUrl(url)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create(GsonBuilder().create()))
            .build()
            .create(T::class.java)
    }

    companion object {

        /** #278: an LLM token can only be proven by a chat call — with a model (F5). */
        fun usesPing(model: String?): Boolean = !model.isNullOrBlank()

        /**
         * #278: the fallback classification when no LLM model is configured.
         * A listing 2xx proves nothing (unauthenticated `/models`), so it is
         * "not verified" — never `VERIFIED`. #338: every other server answer
         * (incl. a 2xx listing, 404/405 on a server without `/models`, 5xx) is
         * `HTTP_ANSWERED(status)` with the honest HTTP warning; a 401/403 still
         * proves the rejection without a model.
         */
        fun classifyListingWithoutModel(code: Int): SavedTokenGuard.Outcome =
            if (code == 401 || code == 403) {
                SavedTokenGuard.Outcome.AUTH_REJECTED
            } else {
                SavedTokenGuard.Outcome.HTTP_ANSWERED(code)
            }
    }
}
