package com.georgernstgraf.polishedrecognition.pipeline

import com.georgernstgraf.polishedrecognition.api.OpenAiChatApiService
import com.georgernstgraf.polishedrecognition.api.OpenAiSttApiService
import com.georgernstgraf.polishedrecognition.api.dto.ChatChoice
import com.georgernstgraf.polishedrecognition.api.dto.ChatMessage
import com.georgernstgraf.polishedrecognition.api.dto.ChatRequest
import com.georgernstgraf.polishedrecognition.api.dto.ChatResponse
import com.georgernstgraf.polishedrecognition.api.dto.SttResponse
import com.georgernstgraf.polishedrecognition.audio.WavWriter
import com.georgernstgraf.polishedrecognition.config.LlmProviderConfig
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.common.truth.Truth.assertThat
import com.google.gson.GsonBuilder
import io.mockk.CapturingSlot
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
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

@RunWith(RobolectricTestRunner::class)
class TranscriptionPipelineTest {

    private val sttApi = mockk<OpenAiSttApiService>(relaxed = true)
    private val chatApi = mockk<OpenAiChatApiService>(relaxed = true)

    private val getSttApi: (String) -> OpenAiSttApiService = { sttApi }
    private val getChatApi: (String) -> OpenAiChatApiService = { chatApi }

    private lateinit var settingsStore: SettingsStore
    private lateinit var promptStore: PromptStore
    private lateinit var pipeline: TranscriptionPipeline
    private lateinit var lincolnFile: File

    @get:Rule
    val tmp = TemporaryFolder()

    private val lincolnGermanText =
        "Abraham Lincoln war der 16. Präsident der Vereinigten Staaten von 1861 bis 1865. " +
        "Er führte die Union durch den amerikanischen Bürgerkrieg, erließ die Emanzipationsproklamation, " +
        "die die Abschaffung der Sklaverei einleitete, und hielt die Gettysburg-Rede. " +
        "Er wurde im April 1865 von John Wilkes Booth ermordet."

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        ctx.getSharedPreferences("polished_recognition_prompts", 0).edit().clear().commit()
        ctx.getSharedPreferences("known_apps", 0).edit().clear().commit()

        settingsStore = SettingsStore(ctx)
        promptStore = PromptStore(ctx)
        // Fast-backoff runner: the #116 retry policy (1 s / 2 s) must not
        // slow the failure-path tests; production keeps the real default.
        pipeline = TranscriptionPipeline(
            getSttApi, getChatApi, promptStore, settingsStore,
            sttRunner = SttRequestRunner(getSttApi, backoffMs = listOf(0L, 0L))
        )

        val mp3Resource = javaClass.classLoader?.getResource("lincoln.mp3")
        val tempFile = File.createTempFile("lincoln", ".mp3")
        mp3Resource!!.openStream().use { input ->
            tempFile.outputStream().use { output -> input.copyTo(output) }
        }
        lincolnFile = tempFile

        settingsStore.sttProvider = SttProviderConfig(
            displayName = "GROQ",
            baseUrl = "https://api.groq.com/openai/v1/",
            apiToken = "gsk_test",
            model = "whisper-large-v3-turbo"
        )
        settingsStore.llmProvider = LlmProviderConfig(
            displayName = "GROQ LLM",
            baseUrl = "https://api.groq.com/openai/v1/",
            apiToken = "gsk_test",
            model = "llama-3.3-70b-versatile"
        )
        // Existing tests assert exact (unwrapped) text — wrapping is covered by
        // the dedicated tests below, so disable it by default here (#81).
        settingsStore.wrapWidth = 0
    }

    @After
    fun tearDown() {
        lincolnFile.delete()
    }

    private fun <T> mockCall(response: Response<T>): Call<T> {
        val call = mockk<Call<T>>()
        every { call.execute() } returns response
        return call
    }

    private fun mockSttSuccess() {
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns
            mockCall(Response.success(SttResponse(text = lincolnGermanText, language = "german")))
    }

    private fun mockSttSuccessNoLanguage() {
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns
            mockCall(Response.success(SttResponse(text = lincolnGermanText, language = null)))
    }

    private fun mockSttSuccessWithLanguageProbability() {
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns
            mockCall(Response.success(SttResponse(text = lincolnGermanText, language = "german", languageProbability = 0.87f)))
    }

    private fun mockSttSuccessIsoCodeWithProbability() {
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns
            mockCall(Response.success(SttResponse(text = lincolnGermanText, language = "de", languageProbability = 0.99f)))
    }

    private fun mockSttSuccessPadded() {
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns
            mockCall(Response.success(SttResponse(text = "  \n$lincolnGermanText\n  ", language = "german")))
    }

    private fun mockChatSuccess(content: String = "Cleaned text") {
        every { chatApi.chatSync(any(), any<ChatRequest>()) } returns
            mockCall(Response.success(ChatResponse(listOf(ChatChoice(ChatMessage("assistant", content))))))
    }

    private fun mockChatSuccessWithCapture(requestSlot: CapturingSlot<ChatRequest>) {
        every { chatApi.chatSync(any(), capture(requestSlot)) } returns
            mockCall(Response.success(ChatResponse(listOf(ChatChoice(ChatMessage("assistant", "ok"))))))
    }

    private fun chatOk(content: String): Response<ChatResponse> =
        Response.success(ChatResponse(listOf(ChatChoice(ChatMessage("assistant", content)))))

    private fun chatError(code: Int = 500): Response<ChatResponse> =
        Response.error(code, "Server Error".toResponseBody())

    /**
     * Answers successive chat calls from [responses] (the last one repeats)
     * and returns the captured requests in call order.
     */
    private fun mockChatQueue(vararg responses: Response<ChatResponse>): MutableList<ChatRequest> {
        val requests = mutableListOf<ChatRequest>()
        var index = 0
        every { chatApi.chatSync(any(), any<ChatRequest>()) } answers {
            requests += secondArg<ChatRequest>()
            val response = responses[minOf(index, responses.lastIndex)]
            index++
            mockCall(response)
        }
        return requests
    }

    @Test
    fun `STT success with raw mode returns whisper text directly`() = runBlocking {
        settingsStore.rawMode = true
        mockSttSuccess()

        val result = pipeline.transcribe(listOf(lincolnFile))

        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrNull()).isEqualTo(lincolnGermanText)
    }

    @Test
    fun `STT text is trimmed before raw mode return`() = runBlocking {
        settingsStore.rawMode = true
        mockSttSuccessPadded()

        val result = pipeline.transcribe(listOf(lincolnFile))

        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrNull()).isEqualTo(lincolnGermanText)
    }

    /**
     * #168 (epic #166 D7): a session-scoped force overrides the global
     * setting for that run only — the transcript is returned unpolished and
     * the LLM is never called.
     */
    @Test
    fun `forced raw mode returns the transcript and never calls the LLM (#168)`() = runBlocking {        settingsStore.rawMode = false
        mockSttSuccess()
        val outcomes = mutableListOf<PipelineOutcome>()
        pipeline.onOutcome = { outcomes += it }
        pipeline.forceRawMode = true
        try {
            val result = pipeline.transcribe(listOf(lincolnFile))

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrNull()).isEqualTo(lincolnGermanText)
        } finally {
            pipeline.forceRawMode = false
        }

        verify(exactly = 0) { chatApi.chatSync(any(), any()) }
        assertThat(outcomes.single().rawMode).isTrue()
        assertThat(settingsStore.rawMode).isFalse()
    }

    /**
     * #171 (epic #166 D9): the Workbench's re-polish reuses the pipeline's
     * prompt assembly and chat call with an explicit text + language.
     */
    @Test
    fun `manual polish sends the raw text with the chosen language (#171)`() = runBlocking {
        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        val result = pipeline.polish("Hallo Welt", "English")

        assertThat(result.getOrNull()).isEqualTo("ok")
        val request = requestSlot.captured
        assertThat(request.messages.last().content).contains("Hallo Welt")
        assertThat(request.messages.first().content).contains("English")
        // per-dictation only: the global setting is untouched
        assertThat(settingsStore.targetLanguage).isNull()
    }

    @Test
    fun `manual polish drops the source-language clause and keeps a null target open (#171)`() = runBlocking {
        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        pipeline.polish("Hallo Welt", null)

        val system = requestSlot.captured.messages.first().content
        assertThat(system).doesNotContain("detected the recognized language")
        assertThat(system).doesNotContain("{{target_language_clause}}")
        assertThat(system).doesNotContain("{{source_language_clause}}")
    }

    // ---- #153: the reasoning effort rides every LLM chat request --------------

    @Test
    fun `LLM chat request carries the configured reasoning effort (#153)`() = runBlocking {
        settingsStore.llmProvider = settingsStore.llmProvider!!.copy(reasoningEffort = "high")
        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)
        mockSttSuccess()

        pipeline.transcribe(listOf(lincolnFile))

        assertThat(requestSlot.captured.reasoningEffort).isEqualTo("high")
    }

    @Test
    fun `LLM chat request sends no reasoning effort when none is configured (#153)`() = runBlocking {
        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)
        mockSttSuccess()

        pipeline.transcribe(listOf(lincolnFile))

        assertThat(requestSlot.captured.reasoningEffort).isNull()
    }

    @Test
    fun `manual polish carries the reasoning effort too (#153)`() = runBlocking {
        settingsStore.llmProvider = settingsStore.llmProvider!!.copy(reasoningEffort = "max")
        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        pipeline.polish("Hallo Welt", null)

        assertThat(requestSlot.captured.reasoningEffort).isEqualTo("max")
    }

    @Test
    fun `manual polish fails loudly on an http error (#171)`() = runBlocking {
        every { chatApi.chatSync(any(), any()) } returns
            mockCall(Response.error(500, "Server Error".toResponseBody()))

        val result = pipeline.polish("Hallo Welt", null)

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message).contains("HTTP 500")
    }

    @Test
    fun `manual polish refuses an empty text (#171)`() = runBlocking {
        val result = pipeline.polish("   ", null)

        assertThat(result.isFailure).isTrue()
        verify(exactly = 0) { chatApi.chatSync(any(), any()) }
    }

    // ---- #271: the summary/headline request --------------------------------

    @Test
    fun `summarize sends the summary prompt as the system message (#271)`() = runBlocking {
        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        val result = pipeline.summarize("Hallo Welt")

        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrNull()).isEqualTo("ok")
        val request = requestSlot.captured
        // The editable summary prompt is the instruction …
        assertThat(request.messages.first().role).isEqualTo("system")
        assertThat(request.messages.first().content).isEqualTo(promptStore.summaryPrompt)
        // … and the shared user carrier carries the text.
        assertThat(request.messages.last().role).isEqualTo("user")
        assertThat(request.messages.last().content).isEqualTo("Hallo Welt")
        assertThat(request.reasoningEffort).isEqualTo(settingsStore.llmProvider!!.reasoningEffort)
    }

    @Test
    fun `summarize honours an edited prompt override (#271)`() = runBlocking {
        promptStore.set(PromptStore.KEY_SUMMARY, "Give me a headline")
        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        pipeline.summarize("Hallo Welt")

        assertThat(requestSlot.captured.messages.first().content).isEqualTo("Give me a headline")
    }

    @Test
    fun `an empty summary prompt spends no request (#271)`() = runBlocking {
        promptStore.set(PromptStore.KEY_SUMMARY, "")

        val result = pipeline.summarize("Hallo Welt")

        assertThat(result.isFailure).isTrue()
        verify(exactly = 0) { chatApi.chatSync(any(), any()) }
    }

    @Test
    fun `summarize refuses an empty text (#271)`() = runBlocking {
        val result = pipeline.summarize("   ")

        assertThat(result.isFailure).isTrue()
        verify(exactly = 0) { chatApi.chatSync(any(), any()) }
    }

    @Test
    fun `summarize needs a configured llm provider (#271)`() = runBlocking {
        settingsStore.llmProvider = null

        val result = pipeline.summarize("Hallo Welt")

        assertThat(result.isFailure).isTrue()
        verify(exactly = 0) { chatApi.chatSync(any(), any()) }
    }

    @Test
    fun `an offline summarize is OFFLINE and sends nothing (#271)`() = runBlocking {
        val offline = TranscriptionPipeline(
            getSttApi, getChatApi, promptStore, settingsStore,
            isOnline = { false }
        )

        val result = offline.summarize("Hallo Welt")

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message)
            .contains(SttRequestRunner.OFFLINE_MESSAGE)
        verify(exactly = 0) { chatApi.chatSync(any(), any()) }
    }

    @Test
    fun `a blocked local-network summarize is LOCAL_NETWORK and sends nothing (#271)`() = runBlocking {
        val gated = TranscriptionPipeline(
            getSttApi, getChatApi, promptStore, settingsStore,
            canReach = { false }
        )

        val result = gated.summarize("Hallo Welt")

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message)
            .contains(SttRequestRunner.LOCAL_NETWORK_MESSAGE)
        verify(exactly = 0) { chatApi.chatSync(any(), any()) }
    }

    @Test
    fun `a refused summarize call carries the http status (#271)`() = runBlocking {
        every { chatApi.chatSync(any(), any()) } returns
            mockCall(Response.error(500, "Server Error".toResponseBody()))

        val result = pipeline.summarize("Hallo Welt")

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message).contains("HTTP 500")
    }

    // ---- #305: combined polish + summary request ----------------------------

    @Test
    fun `polishWithSummary sends polish, summary and contract in ONE request (#305)`() = runBlocking {
        settingsStore.llmProvider = settingsStore.llmProvider!!.copy(reasoningEffort = "high")
        val requestSlot = slot<ChatRequest>()
        every { chatApi.chatSync(any(), capture(requestSlot)) } returns
            mockCall(chatOk("""{"text":"Cleaned text","summary":"A headline"}"""))

        val result = pipeline.polishWithSummary("Hallo Welt", "English")

        val polishResult = result.getOrNull()
        assertThat(polishResult).isEqualTo(
            TranscriptionPipeline.PolishResult("Cleaned text", "A headline")
        )
        verify(exactly = 1) { chatApi.chatSync(any(), any()) }
        val request = requestSlot.captured
        val system = request.messages.first().content
        // Polish prompt (with the target-language clause resolved), then the
        // editable summary prompt, then the final JSON contract.
        assertThat(system).contains("English")
        assertThat(system).doesNotContain("{{target_language_clause}}")
        assertThat(system).doesNotContain("{{source_language_clause}}")
        val polishIndex = system.indexOf("Write your output in English")
        val summaryIndex = system.indexOf(promptStore.summaryPrompt.trim())
        val contractIndex = system.indexOf("OUTPUT CONTRACT")
        assertThat(polishIndex).isAtLeast(0)
        assertThat(summaryIndex).isGreaterThan(polishIndex)
        assertThat(contractIndex).isGreaterThan(summaryIndex)
        // The contract is language-neutral and binds the summary to the text
        // field (not to the raw input); no hard-coded "single-line headline".
        assertThat(system).contains("same language as the \"text\" field")
        assertThat(system.substring(contractIndex)).doesNotContain("single-line headline")
        // The user carrier carries the raw text.
        assertThat(request.messages.last().role).isEqualTo("user")
        assertThat(request.messages.last().content).isEqualTo("Hallo Welt")
        assertThat(request.reasoningEffort).isEqualTo("high")
    }

    @Test
    fun `polishWithSummary accepts plain fenced and prose-wrapped JSON (#305)`() = runBlocking {
        val plain = mockChatQueue(chatOk("""{"text":"Cleaned","summary":"Head"}"""))
        assertThat(pipeline.polishWithSummary("raw", null).getOrNull())
            .isEqualTo(TranscriptionPipeline.PolishResult("Cleaned", "Head"))

        val fenced = mockChatQueue(
            chatOk("```json\n{\"text\":\"Cleaned\",\"summary\":\"Head\"}\n```")
        )
        assertThat(pipeline.polishWithSummary("raw", null).getOrNull())
            .isEqualTo(TranscriptionPipeline.PolishResult("Cleaned", "Head"))

        val prose = mockChatQueue(
            chatOk("Here is the result:\n{\"text\":\"Cleaned\",\"summary\":\"Head\"}\nThanks")
        )
        assertThat(pipeline.polishWithSummary("raw", null).getOrNull())
            .isEqualTo(TranscriptionPipeline.PolishResult("Cleaned", "Head"))

        // Several candidates: the first one without a text field is skipped.
        mockChatQueue(
            chatOk("""{"summary":"no text"} and then {"text":"Cleaned","summary":"Head"}""")
        )
        assertThat(pipeline.polishWithSummary("raw", null).getOrNull())
            .isEqualTo(TranscriptionPipeline.PolishResult("Cleaned", "Head"))
        assertThat(plain).hasSize(1)
        assertThat(fenced).hasSize(1)
        assertThat(prose).hasSize(1)
    }

    @Test
    fun `polishWithSummary normalizes unescaped newlines in the text field (#305)`() = runBlocking {
        mockChatSuccess("{\"text\":\"line one\nline two\ttabbed\",\"summary\":\"Head\"}")

        val result = pipeline.polishWithSummary("raw", null)

        assertThat(result.getOrNull()).isEqualTo(
            TranscriptionPipeline.PolishResult("line one\nline two\ttabbed", "Head")
        )
    }

    @Test
    fun `polishWithSummary stores a missing blank or null summary as null (#305)`() = runBlocking {
        mockChatSuccess("""{"text":"Cleaned"}""")
        assertThat(pipeline.polishWithSummary("raw", null).getOrNull())
            .isEqualTo(TranscriptionPipeline.PolishResult("Cleaned", null))

        mockChatSuccess("""{"text":"Cleaned","summary":"   "}""")
        assertThat(pipeline.polishWithSummary("raw", null).getOrNull())
            .isEqualTo(TranscriptionPipeline.PolishResult("Cleaned", null))

        mockChatSuccess("""{"text":"Cleaned","summary":null}""")
        assertThat(pipeline.polishWithSummary("raw", null).getOrNull())
            .isEqualTo(TranscriptionPipeline.PolishResult("Cleaned", null))
    }

    /** #305 N3: a valid blank text with blank summary is the hallucination answer. */
    @Test
    fun `polishWithSummary accepts a valid JSON answer with blank text and summary (#305)`() = runBlocking {
        mockChatSuccess("""{"text":"  ","summary":"  "}""")

        val result = pipeline.polishWithSummary("raw", null)

        assertThat(result.getOrNull()).isEqualTo(TranscriptionPipeline.PolishResult("", null))
        verify(exactly = 1) { chatApi.chatSync(any(), any()) }
    }

    @Test
    fun `an unparseable combined answer falls back to plain polish plus summary (#305)`() = runBlocking {
        val requests = mockChatQueue(
            chatOk("This is not JSON at all"),
            chatOk("Cleaned text"),
            chatOk("Fallback headline")
        )

        val result = pipeline.polishWithSummary("Hallo Welt", null)

        assertThat(result.getOrNull()).isEqualTo(
            TranscriptionPipeline.PolishResult("Cleaned text", "Fallback headline")
        )
        // One combined attempt + the two fallback requests.
        assertThat(requests).hasSize(3)
        assertThat(requests[0].messages.first().content).contains("OUTPUT CONTRACT")
        assertThat(requests[1].messages.first().content).doesNotContain("OUTPUT CONTRACT")
        assertThat(requests[2].messages.first().content).isEqualTo(promptStore.summaryPrompt.trim())
        // The summary fallback sees the polished text.
        assertThat(requests[2].messages.last().content).isEqualTo("Cleaned text")
    }

    @Test
    fun `a malformed object or empty 2xx answer triggers the same single fallback (#305)`() = runBlocking {
        val malformed = mockChatQueue(chatOk("""{"text": }"""), chatOk("Cleaned"), chatOk("Head"))
        assertThat(pipeline.polishWithSummary("raw", null).getOrNull())
            .isEqualTo(TranscriptionPipeline.PolishResult("Cleaned", "Head"))
        assertThat(malformed).hasSize(3)

        val missingText = mockChatQueue(chatOk("""{"summary":"Head"}"""), chatOk("Cleaned"), chatOk("Head"))
        assertThat(pipeline.polishWithSummary("raw", null).getOrNull())
            .isEqualTo(TranscriptionPipeline.PolishResult("Cleaned", "Head"))
        assertThat(missingText).hasSize(3)

        val emptyBody = mockChatQueue(chatOk("   "), chatOk("Cleaned"), chatOk("Head"))
        assertThat(pipeline.polishWithSummary("raw", null).getOrNull())
            .isEqualTo(TranscriptionPipeline.PolishResult("Cleaned", "Head"))
        assertThat(emptyBody).hasSize(3)
    }

    @Test
    fun `a failed polish in the fallback fails the run and writes nothing (#305)`() = runBlocking {
        val requests = mockChatQueue(chatOk("not JSON"), chatError(500))

        val result = pipeline.polishWithSummary("Hallo Welt", null)

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message).contains("HTTP 500")
        // Combined attempt + the failed plain-polish fallback; no summary call.
        assertThat(requests).hasSize(2)
    }

    /** #305 F1: the plain polish succeeds, the separate summary call fails. */
    @Test
    fun `a failed summary in the fallback returns the polish without a summary (#305)`() = runBlocking {
        val requests = mockChatQueue(
            chatOk("not JSON"),
            chatOk("Cleaned text"),
            chatError(500)
        )

        val result = pipeline.polishWithSummary("Hallo Welt", null)

        assertThat(result.getOrNull()).isEqualTo(
            TranscriptionPipeline.PolishResult("Cleaned text", null)
        )
        assertThat(requests).hasSize(3)
    }

    @Test
    fun `an empty summary prompt sends one plain polish request and no contract (#305)`() = runBlocking {
        promptStore.set(PromptStore.KEY_SUMMARY, "")
        val requestSlot = slot<ChatRequest>()
        every { chatApi.chatSync(any(), capture(requestSlot)) } returns
            mockCall(chatOk("Cleaned text"))

        val result = pipeline.polishWithSummary("Hallo Welt", "English")

        assertThat(result.getOrNull()).isEqualTo(
            TranscriptionPipeline.PolishResult("Cleaned text", null)
        )
        verify(exactly = 1) { chatApi.chatSync(any(), any()) }
        val system = requestSlot.captured.messages.first().content
        assertThat(system).doesNotContain("OUTPUT CONTRACT")
        assertThat(system).doesNotContain("headline")
        assertThat(system).contains("English")
    }

    @Test
    fun `polishWithSummary checks the gates once and sends nothing when refused (#305)`() = runBlocking {
        var onlineChecks = 0
        var reachChecks = 0
        mockChatSuccess("""{"text":"Cleaned","summary":"Head"}""")
        val counting = TranscriptionPipeline(
            getSttApi, getChatApi, promptStore, settingsStore,
            isOnline = { onlineChecks++; true },
            canReach = { reachChecks++; true }
        )

        counting.polishWithSummary("Hallo Welt", null)

        assertThat(onlineChecks).isEqualTo(1)
        assertThat(reachChecks).isEqualTo(1)

        val empty = counting.polishWithSummary("   ", null)
        assertThat(empty.isFailure).isTrue()
        assertThat(empty.exceptionOrNull()?.message).isEqualTo("nothing to polish")

        settingsStore.llmProvider = null
        val noProvider = counting.polishWithSummary("Hallo Welt", null)
        assertThat(noProvider.isFailure).isTrue()
        assertThat(noProvider.exceptionOrNull()?.message).isEqualTo("LLM provider not configured")
        settingsStore.llmProvider = LlmProviderConfig(
            displayName = "GROQ LLM",
            baseUrl = "https://api.groq.com/openai/v1/",
            apiToken = "gsk_test",
            model = "llama-3.3-70b-versatile"
        )

        val offline = TranscriptionPipeline(
            getSttApi, getChatApi, promptStore, settingsStore,
            isOnline = { false }
        ).polishWithSummary("Hallo Welt", null)
        assertThat(offline.isFailure).isTrue()
        assertThat((offline.exceptionOrNull() as SttRequestRunner.SttRequestException).failure)
            .isEqualTo(SttFailure.OFFLINE)

        val gated = TranscriptionPipeline(
            getSttApi, getChatApi, promptStore, settingsStore,
            canReach = { false }
        ).polishWithSummary("Hallo Welt", null)
        assertThat(gated.isFailure).isTrue()
        assertThat((gated.exceptionOrNull() as SttRequestRunner.SttRequestException).failure)
            .isEqualTo(SttFailure.LOCAL_NETWORK)

        // Only the counting happy path spent one request.
        verify(exactly = 1) { chatApi.chatSync(any(), any()) }
    }

    @Test
    fun `an HTTP error of the combined request fails without a fallback (#305)`() = runBlocking {
        val requests = mockChatQueue(chatError(500))

        val result = pipeline.polishWithSummary("Hallo Welt", null)

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()?.message).contains("HTTP 500")
        assertThat(requests).hasSize(1)
    }

    /**
     * #186: the polish is a network request too. Offline it must not be sent —
     * and the raw transcript, the half that cost the recording, still comes
     * out as the session's text with the OFFLINE class for the ring.
     */
    @Test
    fun `an offline polish keeps the raw text and reports OFFLINE (#186)`() = runBlocking {
        mockSttSuccess()
        val offline = TranscriptionPipeline(
            getSttApi, getChatApi, promptStore, settingsStore,
            isOnline = { false }
        )
        val outcomes = mutableListOf<PipelineOutcome>()
        offline.onOutcome = { outcomes += it }

        val result = offline.transcribe(listOf(lincolnFile))

        assertThat(result.isFailure).isTrue()
        val failure = result.exceptionOrNull() as SttRequestRunner.SttRequestException
        assertThat(failure.failure).isEqualTo(SttFailure.OFFLINE)
        assertThat(failure.httpCode).isNull()
        assertThat(failure.message).isEqualTo("No usable network — saved for later")
        // nothing was asked of the LLM
        verify(exactly = 0) { chatApi.chatSync(any(), any()) }
        // ...and the raw transcript is what the session keeps
        assertThat(outcomes.single().rawText).isEqualTo(lincolnGermanText)
        assertThat(outcomes.single().llmError).isEqualTo("No usable network — saved for later")
    }

    @Test
    fun `a manual re-polish offline is OFFLINE instead of a provider error (#186)`() = runBlocking {
        val offline = TranscriptionPipeline(
            getSttApi, getChatApi, promptStore, settingsStore,
            isOnline = { false }
        )

        val result = offline.polish("Hallo Welt", null)

        assertThat(result.isFailure).isTrue()
        assertThat((result.exceptionOrNull() as SttRequestRunner.SttRequestException).failure)
            .isEqualTo(SttFailure.OFFLINE)
        verify(exactly = 0) { chatApi.chatSync(any(), any()) }
    }

    /**
     * #337: the online gate is endpoint-aware — a loopback LLM endpoint is
     * reachable while the device has no validated network.
     */
    @Test
    fun `a loopback LLM endpoint is attempted while offline (#337)`() = runBlocking {
        mockSttSuccess()
        settingsStore.llmProvider = settingsStore.llmProvider!!.copy(
            baseUrl = "http://127.0.0.1:11434/v1/"
        )
        mockChatSuccess("Cleaned text")
        val loopback = TranscriptionPipeline(
            getSttApi, getChatApi, promptStore, settingsStore,
            sttRunner = SttRequestRunner(getSttApi, backoffMs = listOf(0L, 0L)),
            isOnline = { url -> url.contains("127.0.0.1") }
        )

        val result = loopback.transcribe(listOf(lincolnFile))

        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrThrow()).isEqualTo("Cleaned text")
        verify(exactly = 1) { chatApi.chatSync(any(), any()) }
    }

    @Test
    fun `the online gate receives the llm base url (#337)`() = runBlocking {
        val checked = mutableListOf<String>()
        mockChatSuccess("Cleaned text")
        val counting = TranscriptionPipeline(
            getSttApi, getChatApi, promptStore, settingsStore,
            isOnline = { url -> checked += url; true }
        )

        counting.polish("Hallo Welt", null)
        promptStore.set(PromptStore.KEY_SUMMARY, "")
        counting.polishWithSummary("Hallo Welt", null)
        promptStore.set(PromptStore.KEY_SUMMARY, "Summarize")
        counting.summarize("Hallo Welt")

        val llmBaseUrl = settingsStore.llmProvider!!.baseUrl
        assertThat(checked).containsExactly(llmBaseUrl, llmBaseUrl, llmBaseUrl).inOrder()
        Unit
    }

    /**
     * #246: a LAN LLM endpoint without Android 17's local-network grant is a
     * request the gate must stop BEFORE the round-trip — the raw text stays
     * the session's outcome, exactly like the offline case.
     */
    @Test
    fun `a blocked local-network polish keeps the raw text and reports LOCAL_NETWORK (#246)`() =
        runBlocking {
            mockSttSuccess()
            val gated = TranscriptionPipeline(
                getSttApi, getChatApi, promptStore, settingsStore,
                canReach = { false }
            )
            val outcomes = mutableListOf<PipelineOutcome>()
            gated.onOutcome = { outcomes += it }

            val result = gated.transcribe(listOf(lincolnFile))

            assertThat(result.isFailure).isTrue()
            val failure = result.exceptionOrNull() as SttRequestRunner.SttRequestException
            assertThat(failure.failure).isEqualTo(SttFailure.LOCAL_NETWORK)
            assertThat(failure.httpCode).isNull()
            assertThat(failure.message).isEqualTo(SttRequestRunner.LOCAL_NETWORK_MESSAGE)
            verify(exactly = 0) { chatApi.chatSync(any(), any()) }
            assertThat(outcomes.single().rawText).isEqualTo(lincolnGermanText)
            assertThat(outcomes.single().llmError).isEqualTo(SttRequestRunner.LOCAL_NETWORK_MESSAGE)
        }

    @Test
    fun `a manual re-polish at a blocked local-network target is LOCAL_NETWORK (#246)`() =
        runBlocking {
            val gated = TranscriptionPipeline(
                getSttApi, getChatApi, promptStore, settingsStore,
                canReach = { false }
            )

            val result = gated.polish("Hallo Welt", null)

            assertThat(result.isFailure).isTrue()
            assertThat((result.exceptionOrNull() as SttRequestRunner.SttRequestException).failure)
                .isEqualTo(SttFailure.LOCAL_NETWORK)
            verify(exactly = 0) { chatApi.chatSync(any(), any()) }
        }

    @Test
    fun `raw mode writes stt-text log but no llm-prompt log`() = runBlocking {
        settingsStore.rawMode = true
        mockSttSuccess()

        val logDir = tmp.newFolder("rawlogs")
        val loggingPipeline = TranscriptionPipeline(getSttApi, getChatApi, promptStore, settingsStore, RotatingJsonLogger(logDir))
        loggingPipeline.transcribe(listOf(lincolnFile))

        val llmFiles = logDir.listFiles().orEmpty().filter { it.name.startsWith("llm-prompt") }
        assertThat(llmFiles).isEmpty()
        val sttLog = File(logDir, "stt-text.json").readText()
        assertThat(sttLog).contains("\"chunkCount\": 1")
        assertThat(sttLog).contains(lincolnGermanText.trim())
    }

    @Test
    fun `stt-text log carries chunk evidence and language`() = runBlocking {
        settingsStore.rawMode = false
        mockSttSuccessWithLanguageProbability()
        mockChatSuccess()

        val logDir = tmp.newFolder("sttlogs")
        val loggingPipeline = TranscriptionPipeline(getSttApi, getChatApi, promptStore, settingsStore, RotatingJsonLogger(logDir))
        loggingPipeline.transcribe(listOf(lincolnFile))

        val sttLog = File(logDir, "stt-text.json").readText()
        assertThat(sttLog).contains("\"chunkCount\": 1")
        assertThat(sttLog).contains("\"language\": \"german\"")
        assertThat(sttLog).contains("0.87")
        assertThat(sttLog).contains(lincolnGermanText.trim())
    }

    @Test
    fun `LLM mode logs the exact ChatRequest sent to the LLM`() = runBlocking {
        settingsStore.rawMode = false
        mockSttSuccess()
        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        val logDir = tmp.newFolder("llmlogs")
        val loggingPipeline = TranscriptionPipeline(getSttApi, getChatApi, promptStore, settingsStore, RotatingJsonLogger(logDir))
        loggingPipeline.transcribe(listOf(lincolnFile))

        val logged = File(logDir, "llm-prompt.json").readText()
        assertThat(logged).isEqualTo(GsonBuilder().setPrettyPrinting().create().toJson(requestSlot.captured))
        assertThat(logged).contains("The STT service transcribed audio spoken in German.")
        assertThat(logged).contains(lincolnGermanText)
    }

    @Test
    fun `STT text is trimmed before substitution into user prompt`() = runBlocking {
        settingsStore.rawMode = false
        mockSttSuccessPadded()

        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        pipeline.transcribe(listOf(lincolnFile))

        val userMessage = requestSlot.captured.messages.find { it.role == "user" }?.content ?: ""
        assertThat(userMessage).isEqualTo(lincolnGermanText)
    }

    @Test
    fun `STT success with LLM mode returns processed text`() = runBlocking {
        settingsStore.rawMode = false
        mockSttSuccess()
        mockChatSuccess("Cleaned text")

        val result = pipeline.transcribe(listOf(lincolnFile))

        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrNull()).isEqualTo("Cleaned text")
    }

    @Test
    fun `source_language_clause resolved from Whisper language field`() = runBlocking {
        settingsStore.rawMode = false
        mockSttSuccess()

        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        pipeline.transcribe(listOf(lincolnFile))

        val systemMessage = requestSlot.captured.messages.find { it.role == "system" }?.content ?: ""
        assertThat(systemMessage).contains("The STT service transcribed audio spoken in German.")
        val userMessage = requestSlot.captured.messages.find { it.role == "user" }?.content ?: ""
        assertThat(userMessage).doesNotContain("STT service")
    }

    @Test
    fun `source_language_clause omitted when Whisper returns no language`() = runBlocking {
        settingsStore.rawMode = false
        mockSttSuccessNoLanguage()

        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        pipeline.transcribe(listOf(lincolnFile))

        val systemMessage = requestSlot.captured.messages.find { it.role == "system" }?.content ?: ""
        assertThat(systemMessage).doesNotContain("transcribed audio spoken in")
        assertThat(systemMessage).doesNotContain("{{source_language_clause}}")
    }

    @Test
    fun `source_language_clause maps ISO code to display name with probability`() = runBlocking {
        settingsStore.rawMode = false
        mockSttSuccessIsoCodeWithProbability()

        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        pipeline.transcribe(listOf(lincolnFile))

        val systemMessage = requestSlot.captured.messages.find { it.role == "system" }?.content ?: ""
        assertThat(systemMessage).contains("The Whisper service detected the recognized language as German with a probability of 99 percent.")
    }

    @Test
    fun `source_language_clause uses probability when provider returns full name`() = runBlocking {
        settingsStore.rawMode = false
        mockSttSuccessWithLanguageProbability()

        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        pipeline.transcribe(listOf(lincolnFile))

        val systemMessage = requestSlot.captured.messages.find { it.role == "system" }?.content ?: ""
        assertThat(systemMessage).contains("The Whisper service detected the recognized language as German with a probability of 87 percent.")
    }

    @Test
    fun `target_language_clause injected when targetLanguage is set`() = runBlocking {
        settingsStore.rawMode = false
        settingsStore.targetLanguage = "English"
        mockSttSuccess()

        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        pipeline.transcribe(listOf(lincolnFile))

        val systemMessage = requestSlot.captured.messages.find { it.role == "system" }?.content ?: ""
        assertThat(systemMessage).contains("IMPORTANT: Write your output in English")
    }

    @Test
    fun `target_language_clause not injected when targetLanguage is null`() = runBlocking {
        settingsStore.rawMode = false
        settingsStore.targetLanguage = null
        mockSttSuccess()

        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        pipeline.transcribe(listOf(lincolnFile))

        val systemMessage = requestSlot.captured.messages.find { it.role == "system" }?.content ?: ""
        assertThat(systemMessage).doesNotContain("IMPORTANT: Write your output in")
        assertThat(systemMessage).contains("German")
    }

    @Test
    fun `user message contains only the Whisper output`() = runBlocking {
        settingsStore.rawMode = false
        mockSttSuccess()

        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        pipeline.transcribe(listOf(lincolnFile))

        val userMessage = requestSlot.captured.messages.find { it.role == "user" }?.content ?: ""
        assertThat(userMessage).isEqualTo(lincolnGermanText)
    }

    @Test
    fun `system prompt passed as system message to chat API`() = runBlocking {
        settingsStore.rawMode = false
        mockSttSuccess()

        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        pipeline.transcribe(listOf(lincolnFile))

        val systemMessage = requestSlot.captured.messages.find { it.role == "system" }?.content ?: ""
        assertThat(systemMessage).contains("post-process voice dictation")
        assertThat(systemMessage).contains("Return only the cleaned-up transcription")
    }

    @Test
    fun `STT HTTP error returns failure`() = runBlocking {
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returns
            mockCall(Response.error(500, "Server Error".toResponseBody()))

        val result = pipeline.transcribe(listOf(lincolnFile))

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()!!.message!!).contains("HTTP 500")
    }

    @Test
    fun `ogg file is uploaded as ogg with ogg filename`() = runBlocking {
        settingsStore.rawMode = true
        mockSttSuccess()
        val partSlot = slot<MultipartBody.Part>()
        every { sttApi.transcribeAudioSync(any(), capture(partSlot), any(), any(), any()) } returns
            mockCall(Response.success(SttResponse(text = lincolnGermanText, language = null)))
        val oggFile = File(tmp.root, "recording.ogg").apply { writeBytes(ByteArray(8)) }

        pipeline.transcribe(listOf(oggFile))

        assertThat(partSlot.captured.body.contentType()).isEqualTo("audio/ogg".toMediaTypeOrNull())
        assertThat(partSlot.captured.headers.toString()).contains("filename=\"audio.ogg\"")
    }

    @Test
    fun `wav file is uploaded as wav with wav filename`() = runBlocking {
        settingsStore.rawMode = true
        mockSttSuccess()
        val partSlot = slot<MultipartBody.Part>()
        every { sttApi.transcribeAudioSync(any(), capture(partSlot), any(), any(), any()) } returns
            mockCall(Response.success(SttResponse(text = lincolnGermanText, language = null)))
        val wavFile = File(tmp.root, "recording.wav").apply { writeBytes(ByteArray(8)) }

        pipeline.transcribe(listOf(wavFile))

        assertThat(partSlot.captured.body.contentType()).isEqualTo("audio/wav".toMediaTypeOrNull())
        assertThat(partSlot.captured.headers.toString()).contains("filename=\"audio.wav\"")
    }

    @Test
    fun `LLM HTTP error returns failure`() = runBlocking {
        settingsStore.rawMode = false
        mockSttSuccess()
        every { chatApi.chatSync(any(), any<ChatRequest>()) } returns
            mockCall(Response.error(503, "Unavailable".toResponseBody()))

        val result = pipeline.transcribe(listOf(lincolnFile))

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()!!.message!!).contains("HTTP 503")
    }

    @Test
    fun `a budget refusal on the polish call carries the provider's sentence and class`() =
        runBlocking {
            settingsStore.rawMode = false
            mockSttSuccess()
            every { chatApi.chatSync(any(), any<ChatRequest>()) } returns
                mockCall(
                    Response.error(
                        429,
                        """{"error":{"message":"ExceededBudget: User=grafg over budget. Spend=5.0006, Budget=5.0","type":"budget_exceeded","code":"429"}}"""
                            .toResponseBody("application/json".toMediaTypeOrNull())
                    )
                )

            val outcomes = mutableListOf<PipelineOutcome>()
            pipeline.onOutcome = { outcomes += it }
            val result = pipeline.transcribe(listOf(lincolnFile))
            pipeline.onOutcome = null

            assertThat(result.isFailure).isTrue()
            // #75: both endpoints sit behind the same gateway and the same
            // spend cap, so the polish call raises the STT path's carrier
            val failure = result.exceptionOrNull() as SttRequestRunner.SttRequestException
            assertThat(failure.failure).isEqualTo(SttFailure.BUDGET)
            assertThat(failure.httpCode).isEqualTo(429)
            assertThat(failure.message).isEqualTo(
                "LLM post-processing failed: HTTP 429 — " +
                    "ExceededBudget: User=grafg over budget. Spend=5.0006, Budget=5.0"
            )
            // a failed polish never costs the dictation: the RAW text is stored
            assertThat(outcomes.single().rawText).isEqualTo(lincolnGermanText)
            assertThat(outcomes.single().llmError).isEqualTo(failure.message)
        }

    /**
     * #296: the line wrap moved out of the pipeline to the delivery boundary
     * (`VoiceSessionController`), so both branches return the unwrapped text
     * even with a wrap width configured — the controller's wrap tests cover
     * the foreign/own/null package rules.
     */
    @Test
    fun `raw mode returns the unwrapped text regardless of wrap width`() = runBlocking {
        settingsStore.rawMode = true
        settingsStore.wrapWidth = 80
        mockSttSuccess()

        val result = pipeline.transcribe(listOf(lincolnFile))

        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrNull()).isEqualTo(lincolnGermanText)
        assertThat(result.getOrNull()).doesNotContain("\n")
    }

    @Test
    fun `LLM mode returns the unwrapped text regardless of wrap width`() = runBlocking {
        settingsStore.rawMode = false
        settingsStore.wrapWidth = 90
        mockSttSuccess()
        mockChatSuccess(lincolnGermanText)

        val result = pipeline.transcribe(listOf(lincolnFile))

        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrNull()).isEqualTo(lincolnGermanText)
    }

    @Test
    fun `manual polish returns the unwrapped model answer`() = runBlocking {
        settingsStore.wrapWidth = 35
        mockChatSuccess(lincolnGermanText)

        val result = pipeline.polish("raw input", null)

        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrNull()).isEqualTo(lincolnGermanText)
    }

    /**
     * Chunked uploads (#115): each chunk gets its own STT call, chunk texts
     * join with a single space, one LLM call runs over the joined text, and
     * the language clause comes from the first chunk reporting a language.
     */
    @Test
    fun `chunked files are transcribed per chunk and joined`() = runBlocking {
        settingsStore.rawMode = false
        var callIndex = 0
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
            callIndex++
            val text = if (callIndex == 1) "Part one." else "Part two."
            val language = if (callIndex == 1) "german" else null
            mockCall(Response.success(SttResponse(text = text, language = language)))
        }
        val requestSlot = slot<ChatRequest>()
        mockChatSuccessWithCapture(requestSlot)

        val file1 = File(tmp.root, "chunk1.mp3").apply { writeBytes(ByteArray(8)) }
        val file2 = File(tmp.root, "chunk2.mp3").apply { writeBytes(ByteArray(8)) }

        val result = pipeline.transcribe(listOf(file1, file2))

        assertThat(result.isSuccess).isTrue()
        verify(exactly = 2) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
        val userMessage = requestSlot.captured.messages.find { it.role == "user" }?.content ?: ""
        assertThat(userMessage).isEqualTo("Part one. Part two.")
        val systemMessage = requestSlot.captured.messages.find { it.role == "system" }?.content ?: ""
        assertThat(systemMessage).contains("The STT service transcribed audio spoken in German.")
    }

    @Test
    fun `chunked STT failure names the failing chunk`() = runBlocking {
        settingsStore.rawMode = true
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returnsMany
            listOf(
                mockCall(Response.success(SttResponse(text = "part one", language = null))),
                mockCall(
                    Response.error(500, "Server Error".toResponseBody())
                )
            )

        val file1 = File(tmp.root, "chunk1.mp3").apply { writeBytes(ByteArray(8)) }
        val file2 = File(tmp.root, "chunk2.mp3").apply { writeBytes(ByteArray(8)) }

        val result = pipeline.transcribe(listOf(file1, file2))

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()!!.message!!).contains("chunk 2/2")
        assertThat(result.exceptionOrNull()!!.message!!).contains("HTTP 500")
    }

    @Test
    fun `chunked upload logs per-chunk evidence in stt-text`() = runBlocking {
        settingsStore.rawMode = true
        var callIndex = 0
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
            callIndex++
            val text = if (callIndex == 1) "Part one." else "Part two."
            mockCall(Response.success(SttResponse(text = text, language = null)))
        }

        val logDir = tmp.newFolder("chunklogs")
        val loggingPipeline = TranscriptionPipeline(getSttApi, getChatApi, promptStore, settingsStore, RotatingJsonLogger(logDir))
        val file1 = File(tmp.root, "chunk1.mp3").apply { writeBytes(ByteArray(8)) }
        val file2 = File(tmp.root, "chunk2.mp3").apply { writeBytes(ByteArray(8)) }

        loggingPipeline.transcribe(listOf(file1, file2))

        val sttLog = File(logDir, "stt-text.json").readText()
        val parsed = com.google.gson.Gson().fromJson(sttLog, com.google.gson.JsonObject::class.java)
        assertThat(parsed["chunkCount"].asDouble.toInt()).isEqualTo(2)
        assertThat(parsed["chunkLengths"].asJsonArray.map { it.asDouble.toInt() })
            .containsExactly(9, 9)
        assertThat(parsed["text"].asString).isEqualTo("Part one. Part two.")
    }

    /**
     * Upload evidence (#115): each chunk upload records file name + size +
     * model + endpoint to `stt-upload.json` (rotated) — on a read-timeout no
     * response ever arrives, so this is the only proof the request was sent.
     */
    @Test
    fun `each chunk upload is logged with its size and endpoint`() = runBlocking {
        settingsStore.rawMode = true
        var callIndex = 0
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
            callIndex++
            mockCall(Response.success(SttResponse(text = "part $callIndex", language = null)))
        }

        val logDir = tmp.newFolder("uploadlogs")
        val loggingPipeline = TranscriptionPipeline(getSttApi, getChatApi, promptStore, settingsStore, RotatingJsonLogger(logDir))
        val file1 = File(tmp.root, "recording_1.ogg").apply { writeBytes(ByteArray(8)) }
        val file2 = File(tmp.root, "recording_2.ogg").apply { writeBytes(ByteArray(8)) }

        loggingPipeline.transcribe(listOf(file1, file2))

        val second = com.google.gson.Gson().fromJson(File(logDir, "stt-upload.json").readText(), Map::class.java)
        val first = com.google.gson.Gson().fromJson(File(logDir, "stt-upload_1.json").readText(), Map::class.java)
        assertThat(second["chunk"]).isEqualTo(2.0)
        assertThat(first["chunk"]).isEqualTo(1.0)
        assertThat(first["file"]).isEqualTo("recording_1.ogg")
        assertThat(first["bytes"]).isEqualTo(8.0)
        assertThat(first["mediaType"]).isEqualTo("audio/ogg")
        assertThat(first["model"]).isEqualTo("whisper-large-v3-turbo")
        assertThat(first["baseUrl"]).isEqualTo("https://api.groq.com/openai/v1/")
    }

    /**
     * #116: a transient HTTP 500 is retried inside the pipeline (1 attempt
     * here thanks to the fast-backoff test runner) and the second call wins.
     */
    @Test
    fun `transient STT failure retries then succeeds through the pipeline`() = runBlocking {
        settingsStore.rawMode = true
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returnsMany
            listOf(
                mockCall(
                    Response.error(500, "Server Error".toResponseBody())
                ),
                mockCall(Response.success(SttResponse(text = lincolnGermanText, language = null)))
            )

        val result = pipeline.transcribe(listOf(lincolnFile))

        assertThat(result.isSuccess).isTrue()
        verify(exactly = 2) { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) }
    }

    /**
     * #116: per-attempt completion records land in the dedicated
     * `stt-latency.json` stream — `durationMs` from the WAV header, HTTP
     * code and attempt number; the pre-send `stt-upload.json` entry stays
     * unchanged (#115 semantics).
     */
    @Test
    fun `stt latency log records duration and http code per attempt`() = runBlocking {
        settingsStore.rawMode = true
        val wav = File(tmp.root, "chunk.wav")
            .apply { writeBytes(WavWriter.write(ByteArray(16_000), sampleRate = 16_000)) }
        every { sttApi.transcribeAudioSync(any(), any(), any(), any(), any()) } returnsMany
            listOf(
                mockCall(
                    Response.error(500, "Server Error".toResponseBody())
                ),
                mockCall(Response.success(SttResponse(text = "ok", language = null)))
            )

        val logDir = tmp.newFolder("latencylogs")
        val loggingPipeline = TranscriptionPipeline(
            getSttApi, getChatApi, promptStore, settingsStore,
            RotatingJsonLogger(logDir),
            SttRequestRunner(getSttApi, RotatingJsonLogger(logDir), backoffMs = listOf(0L, 0L))
        )

        val result = loggingPipeline.transcribe(listOf(wav))

        assertThat(result.isSuccess).isTrue()
        val latest = com.google.gson.Gson()
            .fromJson(File(logDir, "stt-latency.json").readText(), Map::class.java)
        assertThat(latest["event"]).isEqualTo("complete")
        assertThat((latest["durationMs"] as Double).toLong()).isEqualTo(500L)
        assertThat((latest["httpCode"] as Double).toInt()).isEqualTo(200)
        assertThat((latest["attempt"] as Double).toInt()).isEqualTo(2)
        val first = com.google.gson.Gson()
            .fromJson(File(logDir, "stt-latency_1.json").readText(), Map::class.java)
        assertThat((first["httpCode"] as Double).toInt()).isEqualTo(500)
        // the upload stream keeps its legacy shape
        assertThat(File(logDir, "stt-upload.json").readText()).contains("chunk")
        assertThat(File(logDir, "stt-upload.json").readText()).doesNotContain("durationMs")
    }
}
