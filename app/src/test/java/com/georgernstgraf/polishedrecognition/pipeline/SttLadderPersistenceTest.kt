package com.georgernstgraf.polishedrecognition.pipeline

import com.georgernstgraf.polishedrecognition.api.OpenAiSttApiService
import com.georgernstgraf.polishedrecognition.api.dto.SttResponse
import com.georgernstgraf.polishedrecognition.audio.WavWriter
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import retrofit2.Call
import retrofit2.Response
import java.io.File
import java.util.concurrent.Executor

/**
 * #350: the learned STT ladder knowledge (format and prompt refusal) lives in
 * the app-local SharedPreferences (`SettingsStore`), survives an app restart
 * (new store + new runner), is reset when the model list for that endpoint is
 * fetched again (`setSttModels`), and replaces the old #215 key
 * `stt_response_format_json` (never read, removed on the first write).
 */
@RunWith(RobolectricTestRunner::class)
class SttLadderPersistenceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val config = SttProviderConfig(
        displayName = "OpenRouter",
        baseUrl = "https://openrouter.ai/api/v1/",
        apiToken = "token",
        model = "meta/muse-voice-transcribe-1.0"
    )

    private val promptBody =
        """{"error":{"message":"unknown param 'prompt'","type":"invalid_request_error"}}"""

    @Before
    fun setUp() {
        prefs().edit().clear().commit()
    }

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences(SettingsStore.SETTINGS_PREFS_NAME, 0)

    private fun store() = SettingsStore(RuntimeEnvironment.getApplication(), Executor { it.run() })

    private fun wav(name: String): File =
        tmp.newFile(name).apply { writeBytes(WavWriter.write(ByteArray(16_000), sampleRate = 16_000)) }

    private fun bodyText(body: okhttp3.RequestBody?): String {
        if (body == null) return ""
        val buffer = okio.Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }

    private fun promptText(body: okhttp3.RequestBody?): String? {
        if (body == null) return null
        val buffer = okio.Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }

    private fun recordingApi(
        sent: MutableList<String>,
        vararg responses: Response<SttResponse>
    ): OpenAiSttApiService {
        val api = mockk<OpenAiSttApiService>()
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } returnsMany responses.toList()
        every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
            sent.add(bodyText(invocation.args[3] as okhttp3.RequestBody))
            call
        }
        return api
    }

    /** Answers 400 to any prompted request and 200 to an unprompted one. */
    private fun promptRefusingApi(sent: MutableList<String?>): OpenAiSttApiService {
        val api = mockk<OpenAiSttApiService>()
        val call = mockk<Call<SttResponse>>()
        var successes = 0
        every { call.execute() } answers {
            if (sent.lastOrNull() != null) {
                Response.error(
                    400,
                    promptBody.toResponseBody("application/json".toMediaTypeOrNull())
                )
            } else {
                Response.success(SttResponse(text = "text${successes++}"))
            }
        }
        every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
            sent.add(promptText(invocation.args[4] as okhttp3.RequestBody?))
            call
        }
        return api
    }

    @Test
    fun `learned json survives an app restart and is reset by a model list refresh`() = runBlocking {
        val store1 = store()
        val firstSent = mutableListOf<String>()
        val api1 = recordingApi(
            firstSent,
            Response.error(
                400,
                "bad request".toResponseBody("application/json".toMediaTypeOrNull())
            ),
            Response.success(SttResponse(text = "hallo welt"))
        )
        val runner1 = SttRequestRunner(
            getSttApi = { api1 },
            sleep = { },
            ladderKnowledge = store1
        )

        val first = runner1.run(wav("a.wav"), config)

        assertThat(first.isSuccess).isTrue()
        assertThat(first.getOrThrow().response.language).isNull()
        assertThat(firstSent).containsExactly("verbose_json", "json").inOrder()
        assertThat(store1.learned(config.baseUrl, config.model))
            .isEqualTo(LearnedSttShape(SttRequestShape.JSON, promptRefused = false))

        // simulated app restart: new store + new runner over the same prefs
        val store2 = store()
        val secondSent = mutableListOf<String>()
        val api2 = recordingApi(secondSent, Response.success(SttResponse(text = "zwei")))
        val runner2 = SttRequestRunner(
            getSttApi = { api2 },
            sleep = { },
            ladderKnowledge = store2
        )

        assertThat(runner2.run(wav("b.wav"), config).isSuccess).isTrue()
        assertThat(secondSent).containsExactly("json")
        assertThat(store2.learned(config.baseUrl, config.model).responseFormat)
            .isEqualTo(SttRequestShape.JSON)

        // successful Validate & Fetch Models writes the fresh list → reset
        store2.setSttModels(config.baseUrl, listOf(config.model))
        assertThat(store2.learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())

        val store3 = store()
        val thirdSent = mutableListOf<String>()
        val api3 = recordingApi(thirdSent, Response.success(SttResponse(text = "drei")))
        val runner3 = SttRequestRunner(
            getSttApi = { api3 },
            sleep = { },
            ladderKnowledge = store3
        )

        assertThat(runner3.run(wav("c.wav"), config).isSuccess).isTrue()
        assertThat(thirdSent).containsExactly("verbose_json")
        Unit
    }

    @Test
    fun `learned prompt refusal survives an app restart and is reset by a model list refresh`() =
        runBlocking {
            val store1 = store()
            val firstPrompts = mutableListOf<String?>()
            val api1 = promptRefusingApi(firstPrompts)
            val runner1 = SttRequestRunner(
                getSttApi = { api1 },
                sleep = { },
                ladderKnowledge = store1
            )

            val first = runner1.run(wav("a.wav"), config, prompt = "context tail")

            assertThat(first.isSuccess).isTrue()
            assertThat(first.getOrThrow().promptRefused).isTrue()
            assertThat(firstPrompts)
                .containsExactly("context tail", "context tail", null).inOrder()
            // a refused prompt with an accepted format keeps verbose_json
            assertThat(store1.learned(config.baseUrl, config.model))
                .isEqualTo(LearnedSttShape(SttRequestShape.VERBOSE_JSON, promptRefused = true))

            // simulated app restart reads the persisted knowledge
            val store2 = store()
            assertThat(store2.promptRefused(config.baseUrl, config.model)).isTrue()
            assertThat(store2.learned(config.baseUrl, config.model).responseFormat)
                .isEqualTo(SttRequestShape.VERBOSE_JSON)

            // a model-list refresh clears both dimensions
            store2.setSttModels(config.baseUrl, listOf(config.model))
            assertThat(store2.learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())
        }

    @Test
    fun `corrupted ladder knowledge reads as empty and can be rewritten`() {
        prefs().edit().putString("stt_ladder_knowledge", "not json{").commit()
        assertThat(store().learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())
        store().rememberPromptRefused(config.baseUrl, config.model)
        assertThat(store().promptRefused(config.baseUrl, config.model)).isTrue()
    }

    @Test
    fun `an unknown stored response format is treated as not learned`() {
        val normalized = SettingsStore.normalizeBaseUrl(config.baseUrl)
        prefs().edit().putString(
            "stt_ladder_knowledge",
            """{"$normalized":{"${config.model}":{"responseFormat":"srt","promptRefused":false}}}"""
        ).commit()

        assertThat(store().learned(config.baseUrl, config.model))
            .isEqualTo(LearnedSttShape(SttRequestShape.VERBOSE_JSON, promptRefused = false))
    }

    @Test
    fun `well-formed JSON of the wrong shape reads as empty knowledge`() {
        val normalized = SettingsStore.normalizeBaseUrl(config.baseUrl)
        val wrongShapes = listOf(
            "[]",
            "\"just a string\"",
            "123",
            """{"$normalized":null}""",
            """{"$normalized":{"${config.model}":null}}"""
        )
        wrongShapes.forEach { raw ->
            prefs().edit().putString("stt_ladder_knowledge", raw).commit()
            assertThat(store().learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())
            assertThat(store().promptRefused(config.baseUrl, config.model)).isFalse()
        }
        Unit
    }

    @Test
    fun `the old response format key is ignored on read and removed on the first write`() {
        val normalized = SettingsStore.normalizeBaseUrl(config.baseUrl)
        prefs().edit()
            .putString("stt_response_format_json", """{"$normalized":["${config.model}"]}""")
            .commit()

        assertThat(store().learned(config.baseUrl, config.model)).isEqualTo(LearnedSttShape())

        store().rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
        assertThat(prefs().getString("stt_response_format_json", null)).isNull()
        assertThat(prefs().getString("stt_ladder_knowledge", null)).isNotNull()
        assertThat(store().learned(config.baseUrl, config.model).responseFormat)
            .isEqualTo(SttRequestShape.JSON)
    }
}
