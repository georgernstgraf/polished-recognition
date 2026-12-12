package com.georgernstgraf.polishedrecognition.api

import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.ui.SavedTokenGuard
import com.google.gson.GsonBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

/**
 * #278: the background token probe behind [SavedTokenGuard]. It reuses the
 * exact request the "Fetch Models" buttons use (the OpenAI-compatible model
 * listing), so "rejected" means what the provider says on that same wire.
 *
 * Only the STATUS CODE is classified; the error body is irrelevant here (the
 * guard never shows provider text). Exceptions never escape: a thrown
 * IOException/DNS/timeout IS the `UNREACHABLE` outcome, which by the owner's
 * matrix keeps the token.
 *
 * ⚠ It does NOT reuse the app's client: that one carries the 600 s read
 * timeout of the long dictation uploads (#115). A dead provider would hang
 * the verdict for ten minutes — and a late "rejected" toast is worse than
 * none. The probe therefore gets its own short-timeout derivation.
 */
class HttpTokenProbe(private val app: PolishedRecognitionApp) {

    private val client by lazy {
        app.okHttpClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    suspend fun probe(attempt: SavedTokenGuard.Attempt): SavedTokenGuard.Outcome =
        withContext(Dispatchers.IO) {
            try {
                val response = when (attempt.kind) {
                    SavedTokenGuard.Kind.STT ->
                        api<OpenAiSttApiService>(attempt.baseUrl).listModelsSync("Bearer ${attempt.token}").execute()
                    SavedTokenGuard.Kind.LLM ->
                        api<OpenAiChatApiService>(attempt.baseUrl).listModelsSync("Bearer ${attempt.token}").execute()
                }
                SavedTokenGuard.classifyStatus(response.code())
            } catch (e: Exception) {
                SavedTokenGuard.Outcome.UNREACHABLE
            }
        }

    private inline fun <reified T> api(baseUrl: String): T =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create(GsonBuilder().create()))
            .build()
            .create(T::class.java)
}
