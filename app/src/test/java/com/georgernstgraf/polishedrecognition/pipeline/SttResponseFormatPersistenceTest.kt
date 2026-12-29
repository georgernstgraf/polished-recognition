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
 * #215 (follow-up): the learned `response_format=json` capability lives in the
 * app-local SharedPreferences (`SettingsStore`), survives an app restart (new
 * store + new runner), and is reset when the model list for that endpoint is
 * fetched again (`setSttModels`).
 */
@RunWith(RobolectricTestRunner::class)
class SttResponseFormatPersistenceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val config = SttProviderConfig(
        displayName = "OpenRouter",
        baseUrl = "https://openrouter.ai/api/v1/",
        apiToken = "token",
        model = "meta/muse-voice-transcribe-1.0"
    )

    private val openRouterBody =
        """{"error":{"message":"The selected model does not support response_format \"verbose_json\". Use \"json\" instead."}}"""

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

    @Test
    fun `learned json survives an app restart and is reset by a model list refresh`() = runBlocking {
        val store1 = store()
        val firstSent = mutableListOf<String>()
        val api1 = recordingApi(
            firstSent,
            Response.error(400, openRouterBody.toResponseBody("application/json".toMediaTypeOrNull())),
            Response.success(SttResponse(text = "hallo welt"))
        )
        val runner1 = SttRequestRunner(
            getSttApi = { api1 },
            sleep = { },
            responseFormatKnowledge = store1
        )

        val first = runner1.run(wav("a.wav"), config)

        assertThat(first.isSuccess).isTrue()
        assertThat(first.getOrThrow().response.language).isNull()
        assertThat(firstSent).containsExactly("verbose_json", "json").inOrder()
        assertThat(store1.requiresJson(config.baseUrl, config.model)).isTrue()

        // simulated app restart: new store + new runner over the same prefs
        val store2 = store()
        val secondSent = mutableListOf<String>()
        val api2 = recordingApi(secondSent, Response.success(SttResponse(text = "zwei")))
        val runner2 = SttRequestRunner(
            getSttApi = { api2 },
            sleep = { },
            responseFormatKnowledge = store2
        )

        assertThat(runner2.run(wav("b.wav"), config).isSuccess).isTrue()
        assertThat(secondSent).containsExactly("json")
        assertThat(store2.requiresJson(config.baseUrl, config.model)).isTrue()

        // successful Validate & Fetch Models writes the fresh list → reset
        store2.setSttModels(config.baseUrl, listOf(config.model))
        assertThat(store2.requiresJson(config.baseUrl, config.model)).isFalse()

        val store3 = store()
        val thirdSent = mutableListOf<String>()
        val api3 = recordingApi(thirdSent, Response.success(SttResponse(text = "drei")))
        val runner3 = SttRequestRunner(
            getSttApi = { api3 },
            sleep = { },
            responseFormatKnowledge = store3
        )

        assertThat(runner3.run(wav("c.wav"), config).isSuccess).isTrue()
        assertThat(thirdSent).containsExactly("verbose_json")
        Unit
    }
}
