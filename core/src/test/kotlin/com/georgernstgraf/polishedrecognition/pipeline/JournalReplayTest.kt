package com.georgernstgraf.polishedrecognition.pipeline

import com.georgernstgraf.polishedrecognition.api.OpenAiSttApiService
import com.georgernstgraf.polishedrecognition.api.dto.SttResponse
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Call as RetrofitCall
import retrofit2.Response
import java.io.File

/**
 * #185: the recovery re-run — only the missing fragments go out, byte-identical
 * and with the recorded prompt; stored text is spliced; the journal stays
 * resumable.
 */
class JournalReplayTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var journal: FragmentJournal
    private lateinit var runner: SttRequestRunner
    private var clock = 1_700_000_000_000L

    private val session = "20260101-1200-aaaaaaaa"
    private val config = SttProviderConfig(
        displayName = "LAN",
        baseUrl = "http://10.8.0.16:11437/v1/",
        apiToken = "token",
        model = "large-v3"
    )

    private data class Call(
        val file: File,
        val prompt: String?,
        val sessionId: String?,
        val fragmentIndex: Int?
    )

    private val calls = mutableListOf<Call>()

    @Before
    fun setUp() {
        calls.clear()
        root = tmp.newFolder("journal")
        journal = FragmentJournal(root, now = { clock++ })
        runner = mockk()
        every { runner.startingShape(any(), any()) } returns SttRequestShape()
    }

    private fun audio(name: String, bytes: Int = 96): File =
        tmp.newFile(name).apply { writeBytes(ByteArray(bytes) { (it % 251).toByte() }) }

    private fun pending(
        index: Int,
        prompt: String? = "letzte Worte",
        preRollMs: Long? = 1_000L,
        seamForced: Boolean = false,
        file: String = "upload_%06d.wav".format(index)
    ) {
        journal.writePending(
            session,
            FragmentJournal.FragmentRecord(
                index = index,
                durationMs = 7_000L,
                preRollMs = preRollMs,
                stitched = true,
                seamForced = seamForced,
                prompt = prompt
            ),
            audio(file)
        )
    }

    private fun replay(): JournalReplay = JournalReplay(journal, runner, { config })

    private fun answerWith(vararg texts: String) {
        coEvery { runner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            calls += Call(
                file = firstArg<File>(),
                prompt = arg<String?>(4),
                sessionId = arg<String?>(5),
                fragmentIndex = arg<Int?>(6)
            )
            Result.success(
                SttRequestRunner.RunResult(
                    response = SttResponse(text = texts[calls.size - 1]),
                    promptRefused = false,
                    sentAtMs = 1_000L,
                    receivedAtMs = 1_050L
                )
            )
        }
    }

    private fun runResult(text: String): Result<SttRequestRunner.RunResult> =
        Result.success(
            SttRequestRunner.RunResult(
                response = SttResponse(text = text),
                promptRefused = false,
                sentAtMs = 1_000L,
                receivedAtMs = 1_050L
            )
        )

    /** Real runner over a mocked API; records the multipart prompt of every call. */
    private fun recordingApi(
        sent: MutableList<String?>,
        vararg responses: Response<SttResponse>
    ): OpenAiSttApiService {
        val api = mockk<OpenAiSttApiService>()
        val call = mockk<RetrofitCall<SttResponse>>()
        every { call.execute() } returnsMany responses.toList()
        every { api.transcribeAudioSync(any(), any(), any(), any(), any()) } answers {
            val body = invocation.args[4] as okhttp3.RequestBody?
            sent.add(
                body?.let {
                    val buffer = okio.Buffer()
                    it.writeTo(buffer)
                    buffer.readUtf8()
                }
            )
            call
        }
        return api
    }

    private fun promptRefusal(): Response<SttResponse> = Response.error(
        400,
        """{"error":{"message":"unknown param 'prompt'","type":"invalid_request_error"}}"""
            .toResponseBody("application/json".toMediaTypeOrNull())
    )

    @Test
    fun `only the missing fragments are sent and the stored text is spliced`() = runBlocking {
        pending(0)
        pending(1)
        pending(2)
        journal.markDone(session, 0, "roh0", "erster")
        answerWith("zweiter", "dritter")

        val result = replay().replay(session).getOrThrow()

        assertThat(calls.map { it.fragmentIndex }).containsExactly(1, 2).inOrder()
        assertThat(result.text).isEqualTo("erster zweiter dritter")
        assertThat(result.fragmentCount).isEqualTo(3)
        assertThat(result.replayedCount).isEqualTo(2)
    }

    @Test
    fun `the replayed audio is the journal upload, byte for byte`() = runBlocking {
        pending(0, file = "upload_000000.wav")
        val original = File(journal.sessionDir(session), "upload_000000.wav").readBytes()
        answerWith("text")

        replay().replay(session).getOrThrow()

        assertThat(calls.single().file.name).isEqualTo("upload_000000.wav")
        assertThat(calls.single().file.readBytes()).isEqualTo(original)
    }

    @Test
    fun `the recorded prompt and the durable identity go out`() = runBlocking {
        pending(3, prompt = "Der Patient klagt")
        answerWith("und Fieber")

        replay().replay(session).getOrThrow()

        assertThat(calls.single().prompt).isEqualTo("Der Patient klagt")
        assertThat(calls.single().sessionId).isEqualTo(session)
        assertThat(calls.single().fragmentIndex).isEqualTo(3)
    }

    @Test
    fun `a successful re-run flips the record to DONE, so a second run sends nothing`() = runBlocking {
        pending(0)
        answerWith("text")

        replay().replay(session).getOrThrow()
        calls.clear()
        val second = replay().replay(session).getOrThrow()

        assertThat(journal.readRecord(session, 0)!!.state).isEqualTo(FragmentJournal.State.DONE.name)
        assertThat(calls).isEmpty()
        assertThat(second.replayedCount).isEqualTo(0)
        assertThat(second.text).isEqualTo("text")
    }

    @Test
    fun `the echoed pre-roll is trimmed against the previous stored transcript`() = runBlocking {
        pending(0, preRollMs = null)
        pending(1)
        journal.markDone(session, 0, "roh", "Der Patient klagt über Schmerzen")
        answerWith("Der Patient klagt über Schmerzen und Fieber")

        replay().replay(session).getOrThrow()

        val record = journal.readRecord(session, 1)!!
        assertThat(record.sttRaw).isEqualTo("Der Patient klagt über Schmerzen und Fieber")
        assertThat(record.sttTrimmed).isEqualTo("und Fieber")
    }

    @Test
    fun `a forced seam collapses a decoder loop before it is stored`() = runBlocking {
        val loop = "das ist ein test"
        pending(0, preRollMs = null)
        pending(1, seamForced = true)
        journal.markDone(session, 0, "roh", "vorher")
        answerWith("$loop $loop $loop $loop und dann noch was")

        replay().replay(session).getOrThrow()

        assertThat(journal.readRecord(session, 1)!!.sttTrimmed).isEqualTo("$loop und dann noch was")
    }

    @Test
    fun `a failure records its class and keeps the journal as it is`() = runBlocking {
        pending(0)
        pending(1)
        coEvery { runner.run(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            calls += Call(firstArg<File>(), arg<String?>(4), arg<String?>(5), arg<Int?>(6))
            if (calls.size == 1) {
                runResult("eins")
            } else {
                Result.failure(
                    SttRequestRunner.SttRequestException("HTTP 401", httpCode = 401, failure = SttFailure.AUTH)
                )
            }
        }

        val result = replay().replay(session)

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()!!.message).contains("fragment 1")
        val failed = journal.readRecord(session, 1)!!
        assertThat(failed.state).isEqualTo(FragmentJournal.State.PENDING.name)
        assertThat(failed.failureClass).isEqualTo(SttFailure.AUTH.name)
        assertThat(failed.failureHttpCode).isEqualTo(401)
        // the successful fragment before the failure stays DONE (resumable)
        assertThat(journal.readRecord(session, 0)!!.state).isEqualTo(FragmentJournal.State.DONE.name)
    }

    @Test
    fun `a protocol failure is marked NEEDS_MANUAL`() = runBlocking {
        pending(0)
        coEvery { runner.run(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            Result.failure(
                SttRequestRunner.SttRequestException(
                    "HTTP 200 without a transcript",
                    failure = SttFailure.PROTOCOL
                )
            )

        replay().replay(session)

        assertThat(journal.readRecord(session, 0)!!.state)
            .isEqualTo(FragmentJournal.State.NEEDS_MANUAL.name)
    }

    @Test
    fun `a provider rejecting the prompt retries without it and stores the transcript`() = runBlocking {
        // #350: real runner + mocked API — the wording-independent ladder walks
        // verbose+prompt 400 → json+prompt 400 → json without prompt 200.
        pending(0, prompt = "alter Text")
        val sent = mutableListOf<String?>()
        val api = recordingApi(
            sent,
            promptRefusal(),
            promptRefusal(),
            Response.success(SttResponse(text = "text"))
        )

        JournalReplay(journal, SttRequestRunner(getSttApi = { api }, sleep = { }), { config })
            .replay(session)
            .getOrThrow()

        assertThat(sent).containsExactly("alter Text", "alter Text", null).inOrder()
        val record = journal.readRecord(session, 0)!!
        assertThat(record.state).isEqualTo(FragmentJournal.State.DONE.name)
        assertThat(record.sttTrimmed).isEqualTo("text")
    }

    @Test
    fun `a prompt refusal in the first fragment disables the prompt for later fragments`() =
        runBlocking {
            pending(0, prompt = "alter Text")
            pending(1, prompt = "zweiter Prompt")
            val sent = mutableListOf<String?>()
            val api = recordingApi(
                sent,
                promptRefusal(),
                promptRefusal(),
                Response.success(SttResponse(text = "eins")),
                Response.success(SttResponse(text = "zwei"))
            )

            val result = JournalReplay(
                journal,
                SttRequestRunner(getSttApi = { api }, sleep = { }),
                { config }
            ).replay(session).getOrThrow()

            // fragment 0: verbose+prompt 400 → json+prompt 400 → json no prompt
            // 200 (learns the prompt as refused); fragment 1 goes out without
            // a prompt directly because it asks the learned knowledge
            assertThat(sent).containsExactly("alter Text", "alter Text", null, null).inOrder()
            assertThat(result.replayedCount).isEqualTo(2)
            assertThat(result.text).isEqualTo("eins zwei")
        }

    /**
     * #350/#355 guard (B1/N1): the replay is constructed exactly like
     * production and gates the prompt on the runner's `startingShape`, which
     * reads the runner's own knowledge. Record 0 learns the refusal on the
     * runner, so record 1 goes out prompt-less directly instead of repeating
     * the 400 walk.
     */
    @Test
    fun `the second record sends no prompt and no 400 walk because the replay inherits the runner knowledge`() =
        runBlocking {
            pending(0, prompt = "erster Prompt")
            pending(1, prompt = "zweiter Prompt")
            val sent = mutableListOf<String?>()
            val api = recordingApi(
                sent,
                promptRefusal(),
                promptRefusal(),
                Response.success(SttResponse(text = "eins")),
                Response.success(SttResponse(text = "zwei"))
            )

            val result = JournalReplay(
                journal,
                SttRequestRunner(getSttApi = { api }, sleep = { }),
                { config }
            ).replay(session).getOrThrow()

            assertThat(sent)
                .containsExactly("erster Prompt", "erster Prompt", null, null).inOrder()
            assertThat(result.replayedCount).isEqualTo(2)
            assertThat(result.text).isEqualTo("eins zwei")
        }

    @Test
    fun `a missing audio file fails the run without a request`() = runBlocking {
        pending(0)
        File(journal.sessionDir(session), "upload_000000.wav").delete()

        val result = replay().replay(session)

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()!!.message).contains("journal audio is missing")
        assertThat(calls).isEmpty()
    }

    @Test
    fun `an unconfigured provider fails before touching the journal`() = runBlocking {
        pending(0)

        val result = JournalReplay(journal, runner, { null }).replay(session)

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()!!.message).contains("not configured")
        assertThat(calls).isEmpty()
    }

    @Test
    fun `progress is reported once per fragment`() = runBlocking {
        pending(0)
        pending(1)
        journal.markDone(session, 0, "roh", "eins")
        answerWith("zwei")
        val progress = mutableListOf<JournalReplay.Progress>()

        replay().replay(session) { progress += it }

        assertThat(progress.map { it.processed }).containsExactly(1, 2).inOrder()
        assertThat(progress.map { it.total }.distinct()).containsExactly(2)
        assertThat(progress.size).isEqualTo(2)
    }

    /**
     * #355: a shipped default that refuses the prompt drops the recorded
     * prompt on a fresh replay — no prompt part leaves, without a prior 400.
     */
    @Test
    fun `a shipped prompt refusal default drops the recorded prompt without a prior 400`() =
        runBlocking {
            pending(0, prompt = "alter Text")
            val sent = mutableListOf<String?>()
            val api = recordingApi(sent, Response.success(SttResponse(text = "text")))
            val defaults = SttDefaults(
                mapOf(
                    config.baseUrl to mapOf(
                        config.model to SttDefaultShape(promptRefused = true)
                    )
                )
            )

            val result = JournalReplay(
                journal,
                SttRequestRunner(getSttApi = { api }, sleep = { }, sttDefaults = defaults),
                { config }
            ).replay(session).getOrThrow()

            assertThat(sent).containsExactly(null)
            assertThat(result.text).isEqualTo("text")
        }

    /**
     * #375 fix round 1: the app's yield gate throws when the live path stays
     * busy past its deadline. The exception must surface as a BLOCKED replay
     * failure (never escape `replay`), with zero requests and the journal
     * untouched — the session stays recoverable.
     */
    @Test
    fun `a throwing before-fragment gate becomes a blocked replay with zero requests (#375)`() =
        runBlocking {
            pending(0)

            val result = JournalReplay(
                journal,
                runner,
                { config },
                beforeFragment = { throw IllegalStateException("live path busy after 30 s") }
            ).replay(session)

            assertThat(result.isFailure).isTrue()
            val error = result.exceptionOrNull()!!
            assertThat(error).isInstanceOf(JournalReplay.ReplayBlocked::class.java)
            assertThat(error.message).contains("fragment 0")
            assertThat(error.message).contains("live path busy after 30 s")
            assertThat(calls).isEmpty()
            // nothing was flipped: the fragment stays pending and sends again next time
            assertThat(journal.readRecords(session).single().state)
                .isEqualTo(FragmentJournal.State.PENDING.name)
            assertThat(journal.recoverableSessions().single().completed).isFalse()
        }
}
