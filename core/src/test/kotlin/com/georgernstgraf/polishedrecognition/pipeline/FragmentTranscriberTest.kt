package com.georgernstgraf.polishedrecognition.pipeline

import com.georgernstgraf.polishedrecognition.api.OpenAiSttApiService
import com.georgernstgraf.polishedrecognition.api.dto.SttResponse
import com.georgernstgraf.polishedrecognition.audio.WavReader
import com.georgernstgraf.polishedrecognition.audio.WavWriter
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Call
import retrofit2.Response
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * #116: the live fragment transcription worker — ordered accumulation,
 * per-fragment failure isolation, drain semantics, cheap retries.
 */
class FragmentTranscriberTest {

    private val sttRunner: SttRequestRunner = mockk(relaxed = true)

    @get:Rule
    val tmp = TemporaryFolder()

    private val config = SttProviderConfig(
        displayName = "LAN",
        baseUrl = "http://10.8.0.16:11437/v1/",
        apiToken = "token",
        model = "large-v3"
    )

    private val progresses = mutableListOf<Int>()
    private lateinit var transcriber: FragmentTranscriber

    @Before
    fun setUp() {
        progresses.clear()
        // #355: the transcriber asks the runner for the starting shape; the
        // relaxed mock answers the richest shape by default.
        every { sttRunner.startingShape(any(), any()) } returns SttRequestShape()
        transcriber = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            onFragmentTranscribing = { progresses.add(it) }
        )
    }

    private fun fragment(
        index: Int,
        seconds: Int = 7,
        preRollSeconds: Int = 0, // pre-roll off unless a test opts in (#117 round 2)
        seamForced: Boolean = true, // #122: boundary cut type (evidence)
        stitched: Boolean = true // #128: the seam's stitch decision (prompt gate)
    ): FragmentTranscriber.CommittedFragment {
        // 16-bit mono @ 16 kHz = 32_000 bytes/s → one second of PCM per 32 kB
        val file = File(tmp.root, "frag_%06d.wav".format(index))
        file.writeBytes(WavWriter.write(ByteArray(seconds * 32_000), sampleRate = 16_000))
        val preRoll = if (preRollSeconds == 0) null else
            File(tmp.root, "preroll_%06d.wav".format(index)).apply {
                writeBytes(WavWriter.write(ByteArray(preRollSeconds * 32_000), sampleRate = 16_000))
            }
        return FragmentTranscriber.CommittedFragment(index, file, preRoll, seamForced, stitched)
    }

    private fun ok(
        text: String,
        language: String? = null,
        promptRefused: Boolean = false
    ): Result<SttRequestRunner.RunResult> =
        Result.success(
            SttRequestRunner.RunResult(
                response = SttResponse(text = text, language = language),
                promptRefused = promptRefused,
                sentAtMs = 1_000L,
                receivedAtMs = 1_050L
            )
        )

    @Test
    fun `transcripts accumulate in fragment order regardless of offer order`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            val index = firstArg<File>().name.substringAfter("frag_").takeWhile { it.isDigit() }.toInt()
            ok("f$index")
        }

        transcriber.start()
        transcriber.offer(fragment(2))
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1))
        val drained = transcriber.drain()

        assertThat(drained.text).isEqualTo("f0 f1 f2")
        assertThat(drained.chunkCount).isEqualTo(3)
        assertThat(drained.failedIndex).isNull()
    }

    @Test
    fun `language comes from the first fragment reporting one`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(ok("eins"), ok("zwei", language = "de", ), ok("drei", language = "fr"))

        transcriber.start()
        (0..2).forEach { transcriber.offer(fragment(it)) }
        val drained = transcriber.drain()

        assertThat(drained.language).isEqualTo("de")
        assertThat(drained.text).isEqualTo("eins zwei drei")
    }

    @Test
    fun `failed fragment is isolated and reported at the lowest failed index`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(
                ok("eins"),
                Result.failure(SttRequestRunner.SttRequestException("HTTP 429", httpCode = 429)),
                Result.failure(SttRequestRunner.SttRequestException("HTTP 500", httpCode = 500)),
                ok("vier")
            )

        transcriber.start()
        (0..3).forEach { transcriber.offer(fragment(it)) }
        val drained = transcriber.drain()

        // fragments 1 and 2 failed, 0 and 3 still transcribed in order
        assertThat(drained.text).isEqualTo("eins vier")
        assertThat(drained.failedIndex).isEqualTo(1)
        assertThat(drained.failure!!.message).isEqualTo("HTTP 429")
        assertThat(drained.chunkCount).isEqualTo(4)
    }

    @Test
    fun `offer is idempotent per index`() = runBlocking {
        var calls = 0
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            calls++
            ok("once")
        }

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(0))
        val drained = transcriber.drain()

        assertThat(calls).isEqualTo(1)
        assertThat(drained.text).isEqualTo("once")
        assertThat(drained.chunkCount).isEqualTo(1)
    }

    @Test
    fun `transcribing event reports the fragment's own audio seconds`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            ok("x")
        }

        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1))
        transcriber.drain()

        // #116 (owner decision 2026-11-12): one event per request START, each
        // carrying THAT fragment's audio length — never the backlog.
        assertThat(progresses).isEqualTo(listOf(7, 7))
    }

    @Test
    fun `drain after cancel returns an empty snapshot`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns ok("eins")

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.drain()
        transcriber.cancel()

        // #187: this is the ONLY cover for the transcriber's own `closed` flag
        // (it replaced the delicate `Channel.isClosedForSend`). Were the flag
        // not set, `drain()` would park forever on a drain signal no worker
        // can complete — so a regression here hangs instead of failing.
        val drained = transcriber.drain()
        assertThat(drained.chunkCount).isEqualTo(0)
        assertThat(drained.text).isEmpty()
    }

    // ---- #192: the non-destructive peek the salvage guard reads -------------

    /**
     * #192: the IME decides whether it may cancel a take by asking what the
     * cancel would hand over. `peek()` must be read-only — calling it twice
     * yields the same text and the following `cancel()` still returns exactly
     * that (a consuming peek would turn the guard into the silent loss it
     * exists to prevent, #152).
     */
    @Test
    fun `peek is non-destructive and cancel still returns the same text`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(ok("eins"), ok("zwei"))

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1))
        transcriber.drain()

        assertThat(transcriber.peek()?.text).isEqualTo("eins zwei")
        assertThat(transcriber.peek()?.text).isEqualTo("eins zwei")

        val drained = transcriber.cancel()
        assertThat(drained?.text).isEqualTo("eins zwei")
        // After the cancel nothing is left to look at.
        assertThat(transcriber.peek()).isNull()
    }

    /**
     * The guard's other input: a take whose fragments are still in flight (or
     * all failed) has no transcripts, so `peek()` is null — the caller must not
     * cancel it.
     */
    @Test
    fun `peek is null while nothing was transcribed`() = runBlocking {
        assertThat(transcriber.peek()).isNull()

        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(SttRequestRunner.SttRequestException("HTTP 500", httpCode = 500))
        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.drain()

        assertThat(transcriber.peek()).isNull()
    }

    // ---- #183: failure classes ---------------------------------------------

    private fun authFailure() = SttRequestRunner.SttRequestException(
        "HTTP 401",
        httpCode = 401,
        failure = SttFailure.AUTH
    )

    /** #246: the Android-17 LAN gate — no request was made, the audio is kept. */
    private fun localNetworkFailure() = SttRequestRunner.SttRequestException(
        SttRequestRunner.LOCAL_NETWORK_MESSAGE,
        httpCode = null,
        failure = SttFailure.LOCAL_NETWORK
    )

    /**
     * #75: the measured refusal — a 429 whose body names the provider's spend
     * cap. It carries the parsed error and the limits, exactly as the runner
     * builds it, so the bundle/journal assertions below see the real shape.
     */
    private fun budgetFailure() = SttRequestRunner.SttRequestException(
        "HTTP 429 — ExceededBudget: User=grafg over budget. Spend=5.0006, Budget=5.0",
        httpCode = 429,
        failure = SttFailure.BUDGET,
        providerError = ProviderError(
            type = "budget_exceeded",
            code = "429",
            message = "ExceededBudget: User=grafg over budget. Spend=5.0006, Budget=5.0"
        ),
        headers = mapOf("x-ratelimit-remaining-requests" to "0")
    )

    @Test
    fun `a budget failure stops the session's remaining fragments after one request`() = runBlocking {
        val journal = FragmentJournal(tmp.newFolder("journal"))
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(budgetFailure())

        val t = journaledTranscriber(journal)
        t.start()
        (0..2).forEach { t.offer(fragment(it)) }
        val drained = t.drain()

        // ONE request for a three-fragment session: a spend cap cannot clear
        // between attempts or between fragments
        coVerify(exactly = 1) { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) }
        assertThat(drained.failedIndex).isEqualTo(0)
        assertThat(drained.chunkCount).isEqualTo(3)
        assertThat(drained.failure!!.failure).isEqualTo(SttFailure.BUDGET)
        // the provider's own sentence survives the whole way to the user
        assertThat(drained.failure!!.message).contains("ExceededBudget:")

        // every fragment is journaled PENDING with its class — the audio of
        // the two skipped fragments is kept too, they merely never went out
        for (index in 0..2) {
            val record = journal.readRecord(journalSession, index)!!
            assertThat(record.state).isEqualTo(FragmentJournal.State.PENDING.name)
            assertThat(record.failureClass).isEqualTo(SttFailure.BUDGET.name)
            assertThat(File(journal.sessionDir(journalSession), record.uploadFile!!).length())
                .isGreaterThan(0L)
        }
        assertThat(journal.readRecord(journalSession, 1)!!.sttError)
            .isEqualTo(FragmentTranscriber.BUDGET_BLOCKED_MESSAGE)
    }

    @Test
    fun `the bundle records the provider's refusal for the failed fragment`() = runBlocking {
        val bundle = SessionBundle("test-session")
        val t = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            bundle = bundle
        )
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(budgetFailure())

        t.start()
        t.offer(fragment(0))
        t.drain()

        val rateLimit = bundle.fragments[0]!!.rateLimit!!
        assertThat(rateLimit["httpCode"]).isEqualTo(429)
        assertThat(rateLimit["type"]).isEqualTo("budget_exceeded")
        assertThat(rateLimit["message"] as String).contains("ExceededBudget:")
        assertThat((rateLimit["headers"] as Map<*, *>)["x-ratelimit-remaining-requests"])
            .isEqualTo("0")
    }

    @Test
    fun `a transport failure records no rate-limit block`() = runBlocking {
        val bundle = SessionBundle("test-session")
        val t = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            bundle = bundle
        )
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(SttRequestRunner.SttRequestException("read timeout", failure = SttFailure.TRANSIENT))

        t.start()
        t.offer(fragment(0))
        t.drain()

        // no response means no body and no headers — the field stays absent
        assertThat(bundle.fragments[0]!!.rateLimit).isNull()
        assertThat(bundle.toJson()).doesNotContain("rateLimit")
    }

    @Test
    fun `resetting failures clears the budget latch so a topped-up budget can retry`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(budgetFailure())
        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1))
        transcriber.drain()
        coVerify(exactly = 1) { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) }

        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns ok("zwei")
        transcriber.resetFailures()
        val drained = transcriber.drain()

        assertThat(drained.failure).isNull()
        assertThat(drained.text).isNotEmpty()
    }

    @Test
    fun `an auth failure stops the session's remaining fragments without requests`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(authFailure())

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1))
        transcriber.offer(fragment(2))
        val drained = transcriber.drain()

        // exactly ONE request: the latch turns the rest into immediate
        // failures instead of three more 401s against the provider
        coVerify(exactly = 1) { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) }
        assertThat(drained.failedIndex).isEqualTo(0)
        assertThat(drained.chunkCount).isEqualTo(3)
        assertThat(drained.failure!!.failure).isEqualTo(SttFailure.AUTH)
        assertThat(transcriber.pendingAudioSeconds()).isEqualTo(0)
    }

    @Test
    fun `resetting failures clears the auth latch so a fixed token can retry`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(authFailure())
        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1))
        transcriber.drain()
        coVerify(exactly = 1) { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) }

        // the user replaced the token and tapped Send again: resetFailures is
        // the moment the latch MUST be gone, or the retry would stay silent
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns ok("zwei")
        transcriber.resetFailures()
        val drained = transcriber.drain()

        coVerify(exactly = 3) { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) }
        assertThat(drained.failure).isNull()
        assertThat(drained.chunkCount).isEqualTo(2)
        assertThat(drained.text).isNotEmpty()
    }

    @Test
    fun `a protocol failure is journaled as needs manual`() = runBlocking<Unit> {
        val journal = FragmentJournal(File(tmp.root, "journal"))
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(
                SttRequestRunner.SttRequestException(
                    "HTTP 200 (unusable response body)",
                    httpCode = 200,
                    failure = SttFailure.PROTOCOL
                )
            )
        val j = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            journal = journal,
            sessionId = "s183"
        )
        j.start()
        j.offer(fragment(0))
        j.drain()

        val record = journal.readRecord("s183", 0)!!
        assertThat(record.state).isEqualTo(FragmentJournal.State.NEEDS_MANUAL.name)
        assertThat(record.failureClass).isEqualTo(SttFailure.PROTOCOL.name)
        assertThat(record.failureHttpCode).isEqualTo(200)
        // the audio is kept — a manual pass (#185) needs something to re-run
        assertThat(File(journal.sessionDir("s183"), record.uploadFile!!).isFile).isTrue()
        j.cancel()
    }

    /**
     * #186: a session recorded without a usable network is not a failure — no
     * request goes out at all (the gate answers first), and every fragment
     * keeps its audio and its reason, so the Workbench can transcribe it later.
     */
    @Test
    fun `an offline session makes zero requests and journals every fragment OFFLINE`() = runBlocking<Unit> {
        val sttApi = mockk<com.georgernstgraf.polishedrecognition.api.OpenAiSttApiService>(relaxed = true)
        val journal = FragmentJournal(File(tmp.root, "journal-offline"))
        val offlineRunner = SttRequestRunner(
            getSttApi = { sttApi },
            sleep = { },
            isOnline = { false }
        )
        val j = FragmentTranscriber(
            sttRunner = offlineRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            journal = journal,
            sessionId = "s186"
        )
        j.start()
        (0..2).forEach { j.offer(fragment(it)) }
        val drained = j.drain()

        // not one upload: the gate returned before the request
        io.mockk.verify(exactly = 0) {
            sttApi.transcribeAudioSync(any(), any(), any(), any(), any())
        }
        assertThat(drained.failedIndex).isEqualTo(0)
        assertThat(drained.failure!!.failure).isEqualTo(SttFailure.OFFLINE)
        assertThat(drained.failure!!.httpCode).isNull()

        // all three fragments are durable and retryable, with the reason on disk
        for (index in 0..2) {
            val record = journal.readRecord("s186", index)!!
            assertThat(record.state).isEqualTo(FragmentJournal.State.PENDING.name)
            assertThat(record.failureClass).isEqualTo(SttFailure.OFFLINE.name)
            assertThat(record.failureHttpCode).isNull()
            assertThat(File(journal.sessionDir("s186"), record.uploadFile!!).isFile).isTrue()
        }
        j.cancel()
    }

    @Test
    fun `unconfigured provider records a failure instead of crashing`() = runBlocking {        val unconfigured = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { null },
            scope = CoroutineScope(Dispatchers.Unconfined)
        )
        unconfigured.start()
        unconfigured.offer(fragment(0))
        val drained = unconfigured.drain()

        assertThat(drained.failedIndex).isEqualTo(0)
        assertThat(drained.failure!!.message).isEqualTo("STT provider not configured")
    }

    @Test
    fun `unexpected worker exception is recorded as fragment failure`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } throws RuntimeException("boom")

        transcriber.start()
        transcriber.offer(fragment(0))
        val drained = transcriber.drain()

        assertThat(drained.failedIndex).isEqualTo(0)
        assertThat(drained.failure!!.message).isEqualTo("boom")
    }

    @Test
    fun `resetFailures re-queues only the failed fragments`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(
                ok("eins"),
                Result.failure(SttRequestRunner.SttRequestException("read timeout")),
                ok("drei")
            )

        transcriber.start()
        (0..2).forEach { transcriber.offer(fragment(it)) }
        val first = transcriber.drain()
        assertThat(first.failedIndex).isEqualTo(1)

        // retry: fragment 1 gets a fresh attempt, 0 and 2 stay cached
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns ok("zwei")
        transcriber.resetFailures()
        val second = transcriber.drain()

        assertThat(second.text).isEqualTo("eins zwei drei")
        assertThat(second.failedIndex).isNull()
    }

    // ---- #117: prompt carry-over across fragment seams ---------------------

    /** The prompt argument (arg 4) of every runner call, in call order. */
    private val prompts = mutableListOf<String?>()

    /** Records every runner call's prompt and answers `t<fragmentIndex>`. */
    private fun stubPromptRecordingRunner(answer: (String?, Int) -> Result<SttRequestRunner.RunResult>) {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            val prompt = invocation.args[4] as String?
            prompts.add(prompt)
            val index = firstArg<File>().name.substringAfter("frag_").takeWhile { it.isDigit() }.toInt()
            answer(prompt, index)
        }
    }

    @Test
    fun `previous fragment transcript is passed as the prompt`() = runBlocking {
        stubPromptRecordingRunner { _, index -> ok("t$index") }

        transcriber.start()
        (0..2).forEach { transcriber.offer(fragment(it)) }
        val drained = transcriber.drain()

        assertThat(drained.text).isEqualTo("t0 t1 t2")
        // the first fragment is contextless; every later one is conditioned
        // on the previous transcript (which is NOT echoed into the output)
        assertThat(prompts).containsExactly(null, "t0", "t1").inOrder()
    }

    @Test
    fun `prompt carries a word-snapped seam-local tail of the previous transcript`() = runBlocking {
        val long = (1..500).joinToString(" ") { "wort$it" } // far beyond the window
        stubPromptRecordingRunner { _, _ -> ok(long) }

        transcriber.start()
        (0..1).forEach { transcriber.offer(fragment(it)) }
        transcriber.drain()

        val prompt = prompts[1]!!
        // #122: seam-local (≤ the window) AND starting on a word boundary.
        assertThat(prompt.length).isAtMost(FragmentTranscriber.DEFAULT_PROMPT_MAX_CHARS)
        assertThat(long.endsWith(prompt)).isTrue()
        val start = long.length - prompt.length
        assertThat(long[start - 1]).isEqualTo(' ')
    }

    @Test
    fun `forced seam collapses a looped transcript before it becomes the next prompt`() = runBlocking {
        val loop = List(30) { "me" }.joinToString(" ")
        stubPromptRecordingRunner { _, index ->
            ok(if (index == 0) loop else "t$index")
        }

        transcriber.start()
        (0..1).forEach { transcriber.offer(fragment(it, seamForced = true)) }
        val drained = transcriber.drain()

        // #123: the loop never reaches the next prompt and never reaches the join.
        assertThat(prompts[1]).isEqualTo("me")
        assertThat(drained.text).isEqualTo("me t1")
    }

    @Test
    fun `silence-aligned seam leaves a repetition untouched`() = runBlocking {
        val loop = List(30) { "me" }.joinToString(" ")
        stubPromptRecordingRunner { _, index ->
            ok(if (index == 0) loop else "t$index")
        }

        transcriber.start()
        (0..1).forEach { transcriber.offer(fragment(it, seamForced = false)) }
        val drained = transcriber.drain()

        // #123 owner decision: the guard runs ONLY behind a forced cut.
        assertThat(prompts[1]).isEqualTo(loop)
        assertThat(drained.text).isEqualTo("$loop t1")
    }

    @Test
    fun `HTTP 400 on a prompted request walks the ladder and disables prompts from the learned success`() =
        runBlocking {
            // #350: the runner walks verbose+prompt 400 → json+prompt 400 →
            // json without prompt 200 and learns the prompt refusal from that
            // success; the transcriber gates every later fragment on it.
            val api = mockk<OpenAiSttApiService>()
            val promptBody =
                """{"error":{"message":"unknown param 'prompt'","type":"invalid_request_error"}}"""
            val sentPrompts = mutableListOf<String?>()
            var successes = 0
            val call = mockk<Call<SttResponse>>()
            every { call.execute() } answers {
                if (sentPrompts.lastOrNull() != null) {
                    errorResponse(400, promptBody)
                } else {
                    Response.success(SttResponse(text = "t${successes++}"))
                }
            }
            every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
                sentPrompts.add(multipartText(invocation.args[4] as okhttp3.RequestBody?))
                call
            }
            val real = FragmentTranscriber(
                sttRunner = SttRequestRunner(getSttApi = { api }, sleep = { }),
                configProvider = { config },
                scope = CoroutineScope(Dispatchers.Unconfined)
            )

            real.start()
            (0..3).forEach { real.offer(fragment(it)) }
            val drained = real.drain()

            // fragment 0 (no prompt) succeeds; fragment 1 walks the ladder and
            // learns the prompt refusal; fragments 2..3 skip the prompt
            assertThat(sentPrompts)
                .containsExactly(null, "t0", "t0", null, null, null).inOrder()
            assertThat(drained.text).isEqualTo("t0 t1 t2 t3")
            assertThat(drained.failedIndex).isNull()
        }

    // ---- #117 round 2: acoustic pre-roll composition + echo trim -----------

    @Test
    fun `pre-roll is prepended to the upload and the composed file is deleted`() = runBlocking {
        val uploaded = mutableListOf<Pair<String, ByteArray>>() // name to bytes AT CALL TIME
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            val file = firstArg<File>()
            uploaded.add(file.name to file.readBytes())
            ok("t${thirdArg<Int>() - 1}")
        }

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1, preRollSeconds = 1))
        val drained = transcriber.drain()

        // fragment 0 uploads bare (no pre-roll); fragment 1 uploads the
        // pre-roll and the fragment combined (#119: a WAV is REBUILT into one
        // canonical header — a byte-concat would cap the decoded duration at
        // the 1-s pre-roll and drop the fragment).
        assertThat(uploaded[0].first).isEqualTo("frag_000000.wav")
        assertThat(uploaded[1].first).isEqualTo("upload_000001.wav")
        val composed = WavReader.read(uploaded[1].second)
        assertThat(composed.sampleRate).isEqualTo(16_000)
        assertThat(composed.data.size).isEqualTo((1 + 7) * 32_000)
        // the composed upload is single-use — deleted after the attempt
        assertThat(File(tmp.root, "upload_000001.wav").exists()).isFalse()
        // the preparer-owned sources survive
        assertThat(File(tmp.root, "frag_000001.wav").exists()).isTrue()
        assertThat(File(tmp.root, "preroll_000001.wav").exists()).isTrue()
        assertThat(drained.text).isEqualTo("t0 t1")
    }

    @Test
    fun `composed upload is copied into the audio evidence before deletion`() = runBlocking {
        // #127: the evidence copy must land BEFORE the finally-delete — the
        // post-mortem's view of exactly what the server saw (pre-roll included)
        val evidenceRoot = tmp.newFolder("evidence")
        val store = AudioEvidenceStore(evidenceRoot)
        val evidenceTranscriber = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            audioEvidenceStore = store,
            audioEvidenceEnabled = { true }
        )
        val uploaded = mutableListOf<Pair<String, ByteArray>>() // name to bytes AT CALL TIME
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            val file = firstArg<File>()
            uploaded.add(file.name to file.readBytes())
            ok("t${thirdArg<Int>() - 1}")
        }

        evidenceTranscriber.start()
        evidenceTranscriber.offer(fragment(0))
        evidenceTranscriber.offer(fragment(1, preRollSeconds = 1))
        evidenceTranscriber.drain()

        // the session id is the fragment session dir name (tmp.root here)
        val session = File(evidenceRoot, tmp.root.name)
        val retained = File(File(session, "uploads"), "upload_000001.wav")
        assertThat(retained.isFile).isTrue()
        assertThat(retained.readBytes()).isEqualTo(uploaded[1].second)
        // #142: fragment 0 uploaded BARE (no pre-roll) — the bare fragment is
        // retained too now (the #127 gap where bare uploads were lost is fixed)
        val bareRetained = File(File(session, "uploads"), "frag_000000.wav")
        assertThat(bareRetained.isFile).isTrue()
        assertThat(bareRetained.readBytes()).isEqualTo(uploaded[0].second)
        // the pipeline's own behaviour is unchanged: the composed file is gone,
        // the preparer-owned sources survive
        assertThat(File(tmp.root, "upload_000001.wav").exists()).isFalse()
        assertThat(File(tmp.root, "frag_000001.wav").exists()).isTrue()
        assertThat(File(tmp.root, "preroll_000001.wav").exists()).isTrue()
    }

    @Test
    fun `no upload evidence is written when the gate is off`() = runBlocking {
        val evidenceRoot = tmp.newFolder("evidence-gated")
        val store = AudioEvidenceStore(evidenceRoot)
        val gatedTranscriber = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            audioEvidenceStore = store, // store wired, toggle OFF (the release default)
            audioEvidenceEnabled = { false }
        )
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            ok("t${thirdArg<Int>() - 1}")
        }

        gatedTranscriber.start()
        gatedTranscriber.offer(fragment(0))
        gatedTranscriber.offer(fragment(1, preRollSeconds = 1))
        gatedTranscriber.drain()

        assertThat(evidenceRoot.listFiles().orEmpty()).isEmpty()
        assertThat(File(tmp.root, "upload_000001.wav").exists()).isFalse()
    }

    @Test
    fun `bundle records the successful attempt's timing and upload size`() = runBlocking {
        // #148: per-request STT timing forensics — the bundle carries the
        // wall-clock of the SUCCESSFUL attempt and the upload's byte size.
        // The size is captured at composition time: a composed (pre-roll)
        // upload is deleted in the finally-block BEFORE the outcome fold,
        // so a length() read there would record 0.
        val bundle = SessionBundle("test-session")
        val timingTranscriber = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            bundle = bundle
        )
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers { ok("text") }

        timingTranscriber.start()
        timingTranscriber.offer(fragment(0)) // bare upload
        timingTranscriber.offer(fragment(1, preRollSeconds = 1)) // composed upload
        timingTranscriber.drain()

        val f0 = bundle.fragments[0]!!
        assertThat(f0.uploadFile).isEqualTo("frag_000000.wav")
        assertThat(f0.uploadBytes).isEqualTo(File(tmp.root, "frag_000000.wav").length())
        assertThat(f0.sttSentAt).isNotNull()
        assertThat(f0.sttReceivedAt).isNotNull()
        assertThat(f0.sttReceivedAt!!).isAtLeast(f0.sttSentAt!!)
        val f1 = bundle.fragments[1]!!
        assertThat(f1.uploadFile).isEqualTo("upload_000001.wav")
        // pre-roll + fragment: strictly bigger than the bare fragment file
        assertThat(f1.uploadBytes!!).isGreaterThan(File(tmp.root, "frag_000001.wav").length())
        assertThat(f1.sttSentAt).isNotNull()
        assertThat(f1.sttReceivedAt).isNotNull()
    }

    @Test
    fun `bundle failure record carries the upload size without timing`() = runBlocking {
        // #148 minimal shape: the timing pair is the SUCCESSFUL attempt's —
        // a failed fragment records what was sent (uploadBytes) and the
        // error, but no sttSentAt/sttReceivedAt.
        val bundle = SessionBundle("test-session")
        val timingTranscriber = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            bundle = bundle
        )
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(SttRequestRunner.SttRequestException("HTTP 500", httpCode = 500))

        timingTranscriber.start()
        timingTranscriber.offer(fragment(0))
        timingTranscriber.drain()

        val f0 = bundle.fragments[0]!!
        assertThat(f0.uploadFile).isEqualTo("frag_000000.wav")
        assertThat(f0.uploadBytes).isEqualTo(File(tmp.root, "frag_000000.wav").length())
        assertThat(f0.sttSentAt).isNull()
        assertThat(f0.sttReceivedAt).isNull()
        assertThat(f0.sttError).isEqualTo("HTTP 500")
    }

    @Test
    fun `missing pre-roll file uploads the bare fragment`() = runBlocking {
        val uploaded = mutableListOf<File>()
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            uploaded.add(firstArg())
            ok("t${thirdArg<Int>() - 1}")
        }

        val f1 = fragment(1, preRollSeconds = 1)
        f1.preRoll!!.delete() // e.g. a failed pre-roll encode on-device
        transcriber.start()
        transcriber.offer(f1)
        val drained = transcriber.drain()

        assertThat(uploaded.single().name).isEqualTo("frag_000001.wav")
        assertThat(drained.text).isEqualTo("t1")
    }

    @Test
    fun `echoed pre-roll text is trimmed against the previous transcript tail`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            when (thirdArg<Int>() - 1) {
                0 -> ok("Der Patient klagt über Schmerzen")
                else -> ok("Der Patient klagt über Schmerzen und Fieber")
            }
        }

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1, preRollSeconds = 1))
        val drained = transcriber.drain()

        // the echoed 5 head words match the previous tail → trimmed;
        // only the fresh words are added
        assertThat(drained.text).isEqualTo("Der Patient klagt über Schmerzen und Fieber")
    }

    @Test
    fun `echo trim matches a single tail token`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            when (thirdArg<Int>() - 1) {
                0 -> ok("Der Patient klagt über Schmerzen")
                else -> ok("Schmerzen und Fieber")
            }
        }

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1, preRollSeconds = 1))
        val drained = transcriber.drain()

        // only the LAST tail token repeats at the head → k=1 match → trimmed
        assertThat(drained.text).isEqualTo("Der Patient klagt über Schmerzen und Fieber")
    }

    @Test
    fun `echo trim keeps everything when no match exists`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            when (thirdArg<Int>() - 1) {
                0 -> ok("Der Patient klagt über Schmerzen")
                else -> ok("Völlig neuer Gedanke beginnt hier")
            }
        }

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1, preRollSeconds = 1))
        val drained = transcriber.drain()

        // conservative: no match → keep everything (duplication beats loss)
        assertThat(drained.text)
            .isEqualTo("Der Patient klagt über Schmerzen Völlig neuer Gedanke beginnt hier")
    }

    @Test
    fun `a fully echoed fragment trims to empty`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            ok("Der Patient klagt über Schmerzen")
        }

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1, preRollSeconds = 1))
        val drained = transcriber.drain()

        // every token of fragment 1 matches the previous tail → trimmed empty;
        // blank transcripts join as nothing
        assertThat(drained.text).isEqualTo("Der Patient klagt über Schmerzen")
    }

    @Test
    fun `trim runs only when the upload carried a pre-roll`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            when (thirdArg<Int>() - 1) {
                0 -> ok("Der Patient klagt über Schmerzen")
                else -> ok("Der Patient klagt über Schmerzen und Fieber")
            }
        }

        transcriber.start()
        // NO pre-roll: the identical-looking repeat is real speech, not echo
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1))
        val drained = transcriber.drain()

        assertThat(drained.text).isEqualTo(
            "Der Patient klagt über Schmerzen Der Patient klagt über Schmerzen und Fieber"
        )
    }

    @Test
    fun `HTTP 400 retry uploads the same composed file`() = runBlocking {
        // #346: real runner + fake API — the prompt rung is inside the runner,
        // so the fake server sees both attempts on the same composed upload.
        val api = mockk<OpenAiSttApiService>()
        val promptBody =
            """{"error":{"message":"unknown param 'prompt'","type":"invalid_request_error"}}"""
        val sent = mutableListOf<Pair<String?, ByteArray>>() // prompt, file part bytes
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } returnsMany listOf(
            Response.success(SttResponse(text = "t0")),
            errorResponse(400, promptBody),
            Response.success(SttResponse(text = "t1"))
        )
        every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
            val part = invocation.args[1] as okhttp3.MultipartBody.Part
            val buffer = okio.Buffer()
            part.body.writeTo(buffer)
            sent.add(
                multipartText(invocation.args[4] as okhttp3.RequestBody?) to buffer.readByteArray()
            )
            call
        }
        val logDir = tmp.newFolder("logs-400")
        val runner = SttRequestRunner(
            getSttApi = { api },
            sleep = { },
            logger = RotatingJsonLogger(logDir)
        )
        val real = FragmentTranscriber(
            sttRunner = runner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined)
        )

        real.start()
        real.offer(fragment(0))
        real.offer(fragment(1, preRollSeconds = 1))
        val drained = real.drain()

        // fragment 1: attempt 1 with prompt → 400 → attempt 2 (the #350 format
        // rung keeps the prompt) on the SAME composed upload (the pre-roll
        // must survive a rung — the echo is acoustic). The wire's file part is
        // always named `audio.wav`; the attempts are identified by the
        // recorded source file name and identical bytes.
        assertThat(sent.map { it.first }).containsExactly(null, "t0", "t0").inOrder()
        assertThat(sent[1].second).isEqualTo(sent[2].second)
        assertThat(readLog(logDir, "stt-latency")["file"]).isEqualTo("upload_000001.wav")
        assertThat(readLog(logDir, "stt-latency_1")["file"]).isEqualTo("upload_000001.wav")
        assertThat(readLog(logDir, "stt-latency_2")["file"]).isEqualTo("frag_000000.wav")
        assertThat(drained.text).isEqualTo("t0 t1")
        assertThat(File(tmp.root, "upload_000001.wav").exists()).isFalse()
    }

    // ---- #128: the prompt follows the seam stitch decision ------------------

    /**
     * #128: the text prompt is gated on the SAME seam decision as the
     * acoustic pre-roll ([FragmentTranscriber.CommittedFragment.stitched],
     * made by the preparer under the active SeamPolicy) — a stitched seam
     * is conditioned on the previous transcript, a bare seam is not, and
     * the pattern resumes after a bare seam (fragment 3 is prompted from
     * fragment 2's transcript).
     */
    @Test
    fun `prompt is sent exactly across stitched seams`() = runBlocking {
        stubPromptRecordingRunner { _, index -> ok("t$index") }

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1, stitched = true))
        transcriber.offer(fragment(2, stitched = false)) // bare seam → no prompt
        transcriber.offer(fragment(3, stitched = true))
        transcriber.drain()

        assertThat(prompts).containsExactly(null, "t0", null, "t2").inOrder()
    }

    /**
     * #128 × #117: the HTTP-400 prompt fallback disables the PROMPT for the
     * session but never the STITCH — later stitched fragments keep their
     * composed pre-roll upload, only the text conditioning is dropped.
     */
    @Test
    fun `prompt-disabled session keeps composing pre-rolls at stitched seams`() = runBlocking {
        // #350: real runner + fake API — the prompt chain learns the refusal
        // and the still-stitched pre-rolls after it keep their composed upload.
        val api = mockk<OpenAiSttApiService>()
        val promptBody =
            """{"error":{"message":"unknown param 'prompt'","type":"invalid_request_error"}}"""
        val sent = mutableListOf<String?>() // prompt per request
        var successes = 0
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } answers {
            if (sent.lastOrNull() != null) {
                errorResponse(400, promptBody)
            } else {
                Response.success(SttResponse(text = "t${successes++}"))
            }
        }
        every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
            sent.add(multipartText(invocation.args[4] as okhttp3.RequestBody?))
            call
        }
        val logDir = tmp.newFolder("logs-seams")
        val runner = SttRequestRunner(
            getSttApi = { api },
            sleep = { },
            logger = RotatingJsonLogger(logDir)
        )
        val real = FragmentTranscriber(
            sttRunner = runner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined)
        )

        real.start()
        real.offer(fragment(0))
        real.offer(fragment(1, preRollSeconds = 1, stitched = true))
        real.offer(fragment(2, preRollSeconds = 1, stitched = true))
        val drained = real.drain()

        // fragment 1: verbose+prompt 400 → json+prompt 400 → json no prompt
        // 200 on the SAME composed upload; fragment 2: prompt learned refused
        // (no prompt) but the seam still stitches — the composed pre-roll
        // upload goes out
        assertThat(sent).containsExactly(null, "t0", "t0", null, null).inOrder()
        assertThat(readLog(logDir, "stt-latency")["file"]).isEqualTo("upload_000002.wav")
        assertThat(readLog(logDir, "stt-latency_1")["file"]).isEqualTo("upload_000001.wav")
        assertThat(readLog(logDir, "stt-latency_2")["file"]).isEqualTo("upload_000001.wav")
        assertThat(readLog(logDir, "stt-latency_3")["file"]).isEqualTo("upload_000001.wav")
        assertThat(readLog(logDir, "stt-latency_4")["file"]).isEqualTo("frag_000000.wav")
        assertThat(drained.text).isEqualTo("t0 t1 t2")
        assertThat(File(tmp.root, "upload_000001.wav").exists()).isFalse()
        assertThat(File(tmp.root, "upload_000002.wav").exists()).isFalse()
    }

    @Test
    fun `prompt window is configurable — the long variant stays reachable`() = runBlocking {
        val long = (1..400).joinToString(" ") { "wort$it" }
        transcriber = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            promptMaxChars = 800
        )
        stubPromptRecordingRunner { _, _ -> ok(long) }

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1))
        transcriber.drain()

        val prompt = prompts[1]!!
        assertThat(prompt.length).isAtMost(800)
        assertThat(long.endsWith(prompt)).isTrue()
    }

    @Test
    fun `seam evidence is one accumulating array when enabled`() = runBlocking {
        val logDir = tmp.newFolder("logs")
        transcriber = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            logger = RotatingJsonLogger(logDir),
            seamEvidence = true
        )
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            when (thirdArg<Int>() - 1) {
                0 -> ok("Der Patient klagt über Schmerzen und Fieber")
                else -> ok("und Fieber am Abend stärker")
            }
        }

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1))
        transcriber.drain()

        val json = File(logDir, "stt-fragment.json").readText()
        // both fragments in ONE array (rotation would otherwise keep only the
        // last 9), with the seam-overlap metric computed across the seam
        assertThat(json).contains("\"fragment\":0")
        assertThat(json).contains("\"fragment\":1")
        assertThat(json).contains("\"seamOverlapTokens\":2")
        assertThat(json).contains("\"words\":5")
        // #349: the removed SttResponse field no longer lands in the evidence
        assertThat(json).doesNotContain("languageProbability")
    }

    // ---- #182 durable journal --------------------------------------------

    private val journalSession = "20260101-1200-aaaaaaaa"

    private fun journaledTranscriber(
        journal: FragmentJournal,
        sessionId: String? = journalSession
    ): FragmentTranscriber = FragmentTranscriber(
        sttRunner = sttRunner,
        configProvider = { config },
        scope = CoroutineScope(Dispatchers.Unconfined),
        journal = journal,
        sessionId = sessionId
    )

    @Test
    fun `write-ahead runs before the request, so a kill mid-request keeps the audio`() = runBlocking {
        val journal = FragmentJournal(tmp.newFolder("journal"))
        var stateAtRequest: String? = null
        var audioAtRequest = 0L
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            stateAtRequest = journal.readRecord(journalSession, 0)?.state
            audioAtRequest = File(
                journal.sessionDir(journalSession),
                FragmentJournal.audioName(0, "wav")
            ).length()
            ok("hallo")
        }

        val t = journaledTranscriber(journal)
        t.start()
        t.offer(fragment(0))
        t.drain()

        assertThat(stateAtRequest).isEqualTo(FragmentJournal.State.PENDING.name)
        assertThat(audioAtRequest).isGreaterThan(0L)
    }

    @Test
    fun `a transcribed fragment is journaled DONE with its transcript`() = runBlocking {
        val journal = FragmentJournal(tmp.newFolder("journal"))
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns ok("hallo welt")

        val t = journaledTranscriber(journal)
        t.start()
        t.offer(fragment(0))
        t.drain()

        val record = journal.readRecord(journalSession, 0)!!
        assertThat(record.state).isEqualTo(FragmentJournal.State.DONE.name)
        assertThat(record.sttTrimmed).isEqualTo("hallo welt")
        assertThat(record.sttRaw).isEqualTo("hallo welt")
    }

    @Test
    fun `a finally-failed fragment stays PENDING with its error and its audio`() = runBlocking {
        val journal = FragmentJournal(tmp.newFolder("journal"))
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(SttRequestRunner.SttRequestException("HTTP 429", httpCode = 429))

        val t = journaledTranscriber(journal)
        t.start()
        t.offer(fragment(0))
        t.drain()

        val record = journal.readRecord(journalSession, 0)!!
        assertThat(record.state).isEqualTo(FragmentJournal.State.PENDING.name)
        assertThat(record.sttError).isEqualTo("HTTP 429")
        // the recovery path's whole point: the audio is still there
        assertThat(File(journal.sessionDir(journalSession), record.uploadFile!!).length())
            .isGreaterThan(0L)
    }

    @Test
    fun `a journal failure never fails the fragment`() = runBlocking {
        // an unwritable root: every journal call reports failure
        val journal = FragmentJournal(tmp.newFile("not-a-dir"))
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns ok("trotzdem")

        val t = journaledTranscriber(journal)
        t.start()
        t.offer(fragment(0))
        val drained = t.drain()

        assertThat(drained.failedIndex).isNull()
        assertThat(drained.text).isEqualTo("trotzdem")
    }

    @Test
    fun `without a session id nothing is journaled`() = runBlocking {
        val root = tmp.newFolder("journal")
        val journal = FragmentJournal(root)
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns ok("x")

        val t = journaledTranscriber(journal, sessionId = null)
        t.start()
        t.offer(fragment(0))
        t.drain()

        assertThat(root.listFiles().orEmpty()).isEmpty()
    }

    // ---- #184: idempotent fragment uploads --------------------------------

    @Test
    fun `each fragment request carries its session id and fragment index`() = runBlocking {
        val seen = mutableListOf<Pair<String?, Int?>>()
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            seen += arg<String?>(5) to arg<Int?>(6)
            ok(if (seen.size == 1) "eins" else "zwei")
        }

        val journal = FragmentJournal(tmp.newFolder("journal"))
        val t = journaledTranscriber(journal)
        t.start()
        t.offer(fragment(0))
        t.offer(fragment(1))
        t.drain()

        assertThat(seen).containsExactly(journalSession to 0, journalSession to 1).inOrder()
    }

    // ---- #205: the display join (marker join, display only) ----------------

    @Test
    fun `the display join keeps fragment order without markers when nothing failed`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            val index = firstArg<File>().name.substringAfter("frag_").takeWhile { it.isDigit() }.toInt()
            ok("f$index")
        }

        transcriber.start()
        transcriber.offer(fragment(0))
        transcriber.offer(fragment(1))
        val drained = transcriber.drain()

        assertThat(transcriber.displayText()).isEqualTo("f0 f1")
        assertThat(transcriber.pendingMarkerCount()).isEqualTo(0)
        assertThat(drained.text).isEqualTo("f0 f1")
    }

    @Test
    fun `one marker per contiguous failed gap - never per failed fragment`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(
                ok("eins"),
                Result.failure(SttRequestRunner.SttRequestException("HTTP 500", httpCode = 500)),
                Result.failure(SttRequestRunner.SttRequestException("HTTP 500", httpCode = 500)),
                ok("vier")
            )

        transcriber.start()
        (0..3).forEach { transcriber.offer(fragment(it)) }
        val drained = transcriber.drain()

        assertThat(transcriber.displayText())
            .isEqualTo("eins ${FragmentTranscriber.PENDING_MARKER} vier")
        assertThat(transcriber.pendingMarkerCount()).isEqualTo(1)
        // I7: the DELIVERED text never carries a marker.
        assertThat(drained.text).isEqualTo("eins vier")
        assertThat(drained.text).doesNotContain(FragmentTranscriber.PENDING_MARKER)
    }

    @Test
    fun `the display callback fires once per finished fragment`() = runBlocking {
        val ticks = mutableListOf<Pair<String, Int>>()
        val t = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            onDisplayChanged = { text, markers -> ticks += text to markers }
        )
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(
                ok("eins"),
                Result.failure(SttRequestRunner.SttRequestException("HTTP 500", httpCode = 500)),
                ok("drei")
            )

        t.start()
        (0..2).forEach { t.offer(fragment(it)) }
        t.drain()

        assertThat(ticks).containsExactly(
            "eins" to 0,
            "eins ${FragmentTranscriber.PENDING_MARKER}" to 1,
            "eins ${FragmentTranscriber.PENDING_MARKER} drei" to 1
        ).inOrder()
    }

    // ---- #371: display-only seam markers in the preview join ----------------

    @Test
    fun `a seam marker sits between consecutive fragments and never in the delivered text`() =
        runBlocking {
            val seen = mutableListOf<Triple<Int, Boolean, Boolean>>()
            val t = FragmentTranscriber(
                sttRunner = sttRunner,
                configProvider = { config },
                scope = CoroutineScope(Dispatchers.Unconfined),
                seamMarker = { index, stitched, seamForced ->
                    seen += Triple(index, stitched, seamForced)
                    when {
                        seamForced -> "F$index"
                        stitched -> "S$index"
                        else -> "B$index"
                    }
                }
            )
            coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
                listOf(ok("eins"), ok("zwei"), ok("drei"))

            t.start()
            t.offer(fragment(0, seamForced = false, stitched = false))
            t.offer(fragment(1, seamForced = false, stitched = true))
            t.offer(fragment(2, seamForced = true, stitched = true))
            val drained = t.drain()

            assertThat(t.displayText()).isEqualTo("eins S1 zwei F2 drei")
            assertThat(seen).containsExactly(
                Triple(1, true, false),
                Triple(2, true, true)
            ).inOrder()
            assertThat(t.pendingMarkerCount()).isEqualTo(0)
            // I7: the delivered text stays marker-free.
            assertThat(drained.text).isEqualTo("eins zwei drei")
        }

    @Test
    fun `no seam marker across a failed gap - the pending marker stays`() = runBlocking {
        val t = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            seamMarker = { index, _, _ -> "M$index" }
        )
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(
                ok("eins"),
                Result.failure(SttRequestRunner.SttRequestException("HTTP 500", httpCode = 500)),
                ok("vier")
            )

        t.start()
        (0..2).forEach { t.offer(fragment(it)) }
        t.drain()

        assertThat(t.displayText())
            .isEqualTo("eins ${FragmentTranscriber.PENDING_MARKER} vier")
        assertThat(t.pendingMarkerCount()).isEqualTo(1)
    }

    @Test
    fun `an empty successful fragment after a failed gap still gets no seam marker`() = runBlocking {
        val t = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            seamMarker = { index, _, _ -> "M$index" }
        )
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(
                ok("eins"),
                Result.failure(SttRequestRunner.SttRequestException("HTTP 500", httpCode = 500)),
                ok(" "),
                ok("vier")
            )

        t.start()
        (0..3).forEach { t.offer(fragment(it)) }
        val drained = t.drain()

        assertThat(t.displayText())
            .isEqualTo("eins ${FragmentTranscriber.PENDING_MARKER} vier")
        assertThat(t.pendingMarkerCount()).isEqualTo(1)
        assertThat(drained.text).isEqualTo("eins vier")
    }

    @Test
    fun `a throwing seam marker hook never fails the fragment or loses the tick`() = runBlocking {
        val ticks = mutableListOf<Pair<String, Int>>()
        val t = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            onDisplayChanged = { text, markers -> ticks += text to markers },
            seamMarker = { _, _, _ -> throw IllegalStateException("boom") }
        )
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(ok("eins"), ok("zwei"))

        t.start()
        t.offer(fragment(0))
        t.offer(fragment(1))
        val drained = t.drain()

        assertThat(drained.failedIndex).isNull()
        assertThat(drained.failure).isNull()
        assertThat(drained.text).isEqualTo("eins zwei")
        assertThat(t.displayText()).isEqualTo("eins zwei")
        assertThat(ticks).containsExactly("eins" to 0, "eins zwei" to 0).inOrder()
    }

    @Test
    fun `an empty successful fragment adds no marker of its own but the next fragment keeps its marker`() =
        runBlocking {
            val t = FragmentTranscriber(
                sttRunner = sttRunner,
                configProvider = { config },
                scope = CoroutineScope(Dispatchers.Unconfined),
                seamMarker = { index, _, _ -> "M$index" }
            )
            coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
                listOf(ok("eins"), ok(" "), ok("drei"))

            t.start()
            (0..2).forEach { t.offer(fragment(it)) }
            val drained = t.drain()

            assertThat(t.displayText()).isEqualTo("eins M2 drei")
            assertThat(t.pendingMarkerCount()).isEqualTo(0)
            assertThat(drained.text).isEqualTo("eins drei")
        }

    @Test
    fun `the seam marker never leaks into prompts or the delivered text`() = runBlocking {
        val t = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            seamMarker = { index, _, _ -> "⟿$index" }
        )
        stubPromptRecordingRunner { _, index -> ok("t$index") }

        t.start()
        t.offer(fragment(0))
        t.offer(fragment(1))
        val drained = t.drain()

        assertThat(prompts).containsExactly(null, "t0").inOrder()
        assertThat(t.displayText()).isEqualTo("t0 ⟿1 t1")
        assertThat(drained.text).isEqualTo("t0 t1")
    }

    /**
     * #246: an ungranted LAN permission is session-wide — the first fragment
     * latches the session, every further fragment fails WITHOUT a request and
     * carries its own reason so the audio and the journal survive.
     */
    @Test
    fun `a local-network failure latches the session without further requests`() = runBlocking {
        coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(localNetworkFailure())
        val journal = FragmentJournal(File(tmp.root, "journal-lan"))
        val lan = FragmentTranscriber(
            sttRunner = sttRunner,
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            journal = journal,
            sessionId = "s246"
        )
        lan.start()
        lan.offer(fragment(0))
        lan.offer(fragment(1))
        lan.offer(fragment(2))
        val drained = lan.drain()

        coVerify(exactly = 1) { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) }
        assertThat(drained.failedIndex).isEqualTo(0)
        assertThat(drained.chunkCount).isEqualTo(3)
        assertThat(drained.failure!!.failure).isEqualTo(SttFailure.LOCAL_NETWORK)
        // every fragment — the latched ones included — carries its class and
        // keeps its audio, so a granted permission can re-run them
        for (index in 0..2) {
            val record = journal.readRecord("s246", index)!!
            assertThat(record.state).isEqualTo(FragmentJournal.State.PENDING.name)
            assertThat(record.failureClass).isEqualTo(SttFailure.LOCAL_NETWORK.name)
        }
        lan.cancel()
        Unit
    }

    /**
     * #246: the latch heals — a granted permission is a new state, exactly
     * like a reconnect for OFFLINE, so Send re-runs the failed fragments.
     */
    @Test
    fun `resetting failures clears the local-network latch so a granted permission can retry`() =
        runBlocking {
            coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
                Result.failure(localNetworkFailure())
            transcriber.start()
            transcriber.offer(fragment(0))
            transcriber.offer(fragment(1))
            transcriber.drain()
            coVerify(exactly = 1) { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) }

            // the user granted the permission in Providers, then tapped Send
            coEvery { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns ok("zwei")
            transcriber.resetFailures()
            val drained = transcriber.drain()

            coVerify(exactly = 3) { sttRunner.run(any(), any(), any(), any(), any(), any(), any(), any()) }
            assertThat(drained.failure).isNull()
            assertThat(drained.chunkCount).isEqualTo(2)
            assertThat(drained.text).isNotEmpty()
        }

    // ---- #215 (follow-up): response_format fallback × prompt fallback --------

    private fun multipartText(body: okhttp3.RequestBody?): String? {
        if (body == null) return null
        val buffer = okio.Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }

    private fun readLog(logDir: File, baseName: String): Map<*, *> =
        com.google.gson.Gson().fromJson(File(logDir, "$baseName.json").readText(), Map::class.java)

    private fun errorResponse(code: Int, body: String): Response<SttResponse> =
        Response.error(code, body.toResponseBody("application/json".toMediaTypeOrNull()))

    /**
     * #215 (follow-up): a REAL SttRequestRunner + mocked API through the
     * FragmentTranscriber proves the two fallbacks compose: the format-400 on
     * fragment 0 switches to json and keeps the transcript, the learned json
     * is used directly by fragments 1+ (no prompt dropped), and a LATER
     * prompt-400 triggers the runner's own prompt rung (#346), which reports
     * `promptRefused` so the transcriber disables prompts from there on.
     */
    @Test
    fun `format fallback keeps the prompt and a later prompt 400 still disables prompts`() =
        runBlocking {
            val api = mockk<OpenAiSttApiService>()
            val openRouterBody =
                """{"error":{"message":"The selected model does not support response_format \"verbose_json\". Use \"json\" instead."}}"""
            val promptBody =
                """{"error":{"message":"unknown param 'prompt'","type":"invalid_request_error"}}"""
            val sent = mutableListOf<Pair<String?, String?>>() // responseFormat to prompt
            val call = mockk<Call<SttResponse>>()
            every { call.execute() } returnsMany listOf(
                errorResponse(400, openRouterBody),
                Response.success(SttResponse(text = "eins")),
                Response.success(SttResponse(text = "zwei")),
                errorResponse(400, promptBody),
                Response.success(SttResponse(text = "drei"))
            )
            every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
                sent.add(
                    multipartText(invocation.args[3] as okhttp3.RequestBody) to
                        multipartText(invocation.args[4] as okhttp3.RequestBody?)
                )
                call
            }
            val runner = SttRequestRunner(
                getSttApi = { api },
                sleep = { },
                ladderKnowledge = InMemorySttLadderKnowledge()
            )
            val real = FragmentTranscriber(
                sttRunner = runner,
                configProvider = { config },
                scope = CoroutineScope(Dispatchers.Unconfined)
            )

            real.start()
            (0..2).forEach { real.offer(fragment(it)) }
            val drained = real.drain()

            assertThat(drained.failedIndex).isNull()
            assertThat(drained.text).isEqualTo("eins zwei drei")
            // frag 0: verbose_json 400 → json 200; frag 1: json with prompt;
            // frag 2: json with prompt 400 → prompt fallback without prompt
            assertThat(sent.map { it.first })
                .containsExactly("verbose_json", "json", "json", "json", "json").inOrder()
            assertThat(sent.map { it.second })
                .containsExactly(null, null, "eins", "zwei", null).inOrder()
        }

    /**
     * #346: the bundle's #148 latency pair is the SUCCESSFUL attempt's window
     * alone — the refused 400 and a following transient 500 are excluded on
     * the prompted fragment (index >= 1). The format-retry pair is pinned by
     * `SttRequestRunnerTest` (`the success pair is the second attempt's
     * window after a transient or format retry`).
     */
    @Test
    fun `bundle latency excludes the refused prompt attempt and a transient retry`() =
        runBlocking {
            val bundle = SessionBundle("test-session")
            val api = mockk<OpenAiSttApiService>()
            val promptBody =
                """{"error":{"message":"unknown param 'prompt'","type":"invalid_request_error"}}"""
            val clock = longArrayOf(0L)
            val advances = listOf(300L, 4_000L, 2_000L, 100L)
            val sent = mutableListOf<String?>()
            var callIndex = 0
            val call = mockk<Call<SttResponse>>()
            every { call.execute() } answers {
                clock[0] += advances[callIndex]
                callIndex++
                when (callIndex) {
                    1 -> Response.success(SttResponse(text = "erster"))
                    2 -> errorResponse(400, promptBody)
                    3 -> errorResponse(500, "upstream unavailable")
                    else -> Response.success(SttResponse(text = "zweiter"))
                }
            }
            every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
                sent.add(multipartText(invocation.args[4] as okhttp3.RequestBody?))
                call
            }
            // #350: pre-learned json so fragment 1's 400 is the prompt rung
            val knowledge = InMemorySttLadderKnowledge()
            knowledge.rememberFormat(config.baseUrl, config.model, SttRequestShape.JSON)
            val runner = SttRequestRunner(
                getSttApi = { api },
                sleep = { },
                ladderKnowledge = knowledge,
                nowMs = { clock[0] }
            )
            val real = FragmentTranscriber(
                sttRunner = runner,
                configProvider = { config },
                scope = CoroutineScope(Dispatchers.Unconfined),
                bundle = bundle
            )

            real.start()
            real.offer(fragment(0))
            real.offer(fragment(1))
            val drained = real.drain()

            // fragment 1: prompt 400 (4 s), prompt-less 500 (2 s), prompt-less 200 (100 ms)
            assertThat(sent).containsExactly(null, "erster", null, null).inOrder()
            val f1 = bundle.fragments[1]!!
            assertThat(f1.sttSentAt).isEqualTo(6_300L)
            assertThat(f1.sttReceivedAt).isEqualTo(6_400L)
            assertThat(f1.sttReceivedAt!! - f1.sttSentAt!!).isEqualTo(100L)
            val f0 = bundle.fragments[0]!!
            assertThat(f0.sttSentAt).isEqualTo(0L)
            assertThat(f0.sttReceivedAt).isEqualTo(300L)
            assertThat(f0.sttReceivedAt!! - f0.sttSentAt!!).isEqualTo(300L)
            assertThat(drained.text).isEqualTo("erster zweiter")
        }

    /**
     * #350: a learned prompt refusal gates the prompt of a fresh transcriber
     * over the same runner — no per-session flag survives in the caller.
     */
    @Test
    fun `a learned prompt refusal gates the prompt of a fresh transcriber without a session flag`() =
        runBlocking {
            val knowledge = InMemorySttLadderKnowledge()
            knowledge.rememberPromptRefused(config.baseUrl, config.model)
            val api = mockk<OpenAiSttApiService>()
            val promptsSent = mutableListOf<String?>()
            var successes = 0
            val call = mockk<Call<SttResponse>>()
            every { call.execute() } answers {
                Response.success(SttResponse(text = "t${successes++}"))
            }
            every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
                promptsSent.add(multipartText(invocation.args[4] as okhttp3.RequestBody?))
                call
            }
            val real = FragmentTranscriber(
                sttRunner = SttRequestRunner(
                    getSttApi = { api },
                    sleep = { },
                    ladderKnowledge = knowledge
                ),
                configProvider = { config },
                scope = CoroutineScope(Dispatchers.Unconfined)
            )

            real.start()
            real.offer(fragment(0))
            real.offer(fragment(1))
            val drained = real.drain()

            assertThat(promptsSent).containsExactly(null, null).inOrder()
            assertThat(drained.text).isEqualTo("t0 t1")
        }

    /**
     * #350 guard (B1/N1): the transcriber is constructed exactly like
     * production — no `ladderKnowledge` argument — and derives the runner's
     * knowledge. With two separate objects fragment 2 would repeat the 400
     * walk (3 requests); with the shared object it sends at most one,
     * prompt-less request.
     */
    @Test
    fun `fragment 2 sends no prompt and no 400 walk because the transcriber inherits the runner knowledge`() =
        runBlocking {
            val api = mockk<OpenAiSttApiService>()
            val promptBody =
                """{"error":{"message":"unknown param 'prompt'","type":"invalid_request_error"}}"""
            val promptsSent = mutableListOf<String?>()
            var successes = 0
            val call = mockk<Call<SttResponse>>()
            every { call.execute() } answers {
                if (promptsSent.lastOrNull() != null) {
                    errorResponse(400, promptBody)
                } else {
                    Response.success(SttResponse(text = "t${successes++}"))
                }
            }
            every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
                promptsSent.add(multipartText(invocation.args[4] as okhttp3.RequestBody?))
                call
            }
            val logDir = tmp.newFolder("logs-shared")
            val runner = SttRequestRunner(
                getSttApi = { api },
                sleep = { },
                logger = RotatingJsonLogger(logDir)
            )
            val real = FragmentTranscriber(
                sttRunner = runner,
                configProvider = { config },
                scope = CoroutineScope(Dispatchers.Unconfined)
            )

            real.start()
            (0..2).forEach { real.offer(fragment(it)) }
            val drained = real.drain()

            // frag 0: 1 request (no prompt); frag 1: the 400 walk (3 requests:
            // "t0", "t0", null); frag 2: one prompt-less request.
            assertThat(promptsSent)
                .containsExactly(null, "t0", "t0", null, null).inOrder()
            assertThat(readLog(logDir, "stt-latency").containsKey("promptChars")).isFalse()
            assertThat(drained.text).isEqualTo("t0 t1 t2")
        }

    /**
     * #355: a shipped default that refuses the prompt gates a fresh
     * transcriber over a real runner — no prompt part leaves, without a prior
     * 400; the seam gate stays intact (a stitched fragment 1 would carry the
     * prompt when the shape allows it).
     */
    @Test
    fun `a shipped prompt refusal default gates the prompt without a prior 400`() =
        runBlocking {
            val api = mockk<OpenAiSttApiService>()
            val promptsSent = mutableListOf<String?>()
            var successes = 0
            val call = mockk<Call<SttResponse>>()
            every { call.execute() } answers {
                Response.success(SttResponse(text = "t${successes++}"))
            }
            every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
                promptsSent.add(multipartText(invocation.args[4] as okhttp3.RequestBody?))
                call
            }
            val defaults = SttDefaults(
                mapOf(
                    config.baseUrl to mapOf(
                        config.model to SttDefaultShape(promptRefused = true)
                    )
                )
            )
            val real = FragmentTranscriber(
                sttRunner = SttRequestRunner(
                    getSttApi = { api },
                    sleep = { },
                    sttDefaults = defaults
                ),
                configProvider = { config },
                scope = CoroutineScope(Dispatchers.Unconfined)
            )

            real.start()
            real.offer(fragment(0))
            real.offer(fragment(1))
            val drained = real.drain()

            assertThat(promptsSent).containsExactly(null, null).inOrder()
            assertThat(drained.text).isEqualTo("t0 t1")
        }

    // ---- #353: ladder steps forwarded to the caller -------------------------

    @Test
    fun `onLadderStep receives the step then null on a stepped success (#353)`() = runBlocking {
        val api = mockk<OpenAiSttApiService>()
        val formatBody =
            """{"error":{"message":"The selected model does not support response_format \"verbose_json\".","type":"invalid_request_error"}}"""
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } returnsMany listOf(
            errorResponse(400, formatBody),
            Response.success(SttResponse(text = "ok"))
        )
        every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } returns call
        val events = mutableListOf<SttRequestRunner.Step?>()
        val real = FragmentTranscriber(
            sttRunner = SttRequestRunner(getSttApi = { api }, sleep = { }),
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            onLadderStep = { events.add(it) }
        )

        real.start()
        real.offer(fragment(0))
        val drained = real.drain()

        assertThat(drained.text).isEqualTo("ok")
        assertThat(events).containsExactly(
            SttRequestRunner.Step(
                from = SttRequestShape(SttRequestShape.VERBOSE_JSON, false),
                to = SttRequestShape(SttRequestShape.JSON, false),
                httpCode = 400
            ),
            null
        ).inOrder()
    }

    @Test
    fun `onLadderStep receives only the closing null on a first-attempt success (#353)`() = runBlocking {
        val api = mockk<OpenAiSttApiService>()
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } returns Response.success(SttResponse(text = "ok"))
        every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } returns call
        val events = mutableListOf<SttRequestRunner.Step?>()
        val real = FragmentTranscriber(
            sttRunner = SttRequestRunner(getSttApi = { api }, sleep = { }),
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            onLadderStep = { events.add(it) }
        )

        real.start()
        real.offer(fragment(0))
        val drained = real.drain()

        assertThat(drained.text).isEqualTo("ok")
        assertThat(events).containsExactly(null)
        Unit
    }

    @Test
    fun `onLadderStep still receives the closing null on a failure (#353)`() = runBlocking {
        val api = mockk<OpenAiSttApiService>()
        val formatBody =
            """{"error":{"message":"The selected model does not support response_format \"verbose_json\".","type":"invalid_request_error"}}"""
        val call = mockk<Call<SttResponse>>()
        every { call.execute() } returnsMany listOf(
            errorResponse(400, formatBody),
            errorResponse(400, "no shape works")
        )
        every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } returns call
        val events = mutableListOf<SttRequestRunner.Step?>()
        val real = FragmentTranscriber(
            sttRunner = SttRequestRunner(getSttApi = { api }, sleep = { }),
            configProvider = { config },
            scope = CoroutineScope(Dispatchers.Unconfined),
            onLadderStep = { events.add(it) }
        )

        real.start()
        real.offer(fragment(0))
        val drained = real.drain()

        assertThat(drained.failedIndex).isEqualTo(0)
        assertThat(drained.failure!!.atBottomRung).isTrue()
        assertThat(events).containsExactly(
            SttRequestRunner.Step(
                from = SttRequestShape(SttRequestShape.VERBOSE_JSON, false),
                to = SttRequestShape(SttRequestShape.JSON, false),
                httpCode = 400
            ),
            null
        ).inOrder()
    }
}
