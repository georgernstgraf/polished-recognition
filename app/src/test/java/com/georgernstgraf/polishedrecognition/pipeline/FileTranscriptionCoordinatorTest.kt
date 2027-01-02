package com.georgernstgraf.polishedrecognition.pipeline

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.georgernstgraf.polishedrecognition.api.dto.SttResponse
import com.georgernstgraf.polishedrecognition.audio.FileAudioException
import com.georgernstgraf.polishedrecognition.audio.FileAudioSourceFactory
import com.georgernstgraf.polishedrecognition.audio.PcmAudioSource
import com.georgernstgraf.polishedrecognition.audio.PickedAudioSource
import com.georgernstgraf.polishedrecognition.audio.WavReader
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.ui.Toasts
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** #370: the app-scoped picked-file transcription job. */
@RunWith(RobolectricTestRunner::class)
class FileTranscriptionCoordinatorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var cacheDir: File
    private lateinit var settings: SettingsStore
    private lateinit var dictations: DictationStore
    private lateinit var pipeline: TranscriptionPipeline
    private lateinit var runner: SttRequestRunner
    private lateinit var picked: PickedAudioSource
    private val uriCounter = AtomicInteger(0)
    private val jobCounter = AtomicInteger(0)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        cacheDir = tmp.newFolder("cache")
        settings = SettingsStore(context)
        settings.sttProvider = SttProviderConfig(
            displayName = "STT",
            baseUrl = "https://stt.example/v1",
            apiToken = "t",
            model = "whisper-1"
        )
        dictations = DictationStore(context, fifoSize = { 10 })
        pipeline = mockk()
        runner = mockk()
        every { pipeline.sttRequestRunner } returns runner
        picked = PickedAudioSource(
            context,
            cacheDir = cacheDir,
            newToken = { "job-${jobCounter.getAndIncrement()}" }
        )
        Toasts.cancelAll()
        ShadowToast.reset()
        Toasts.cancelAll()
    }

    private class FakeSource(
        override val sampleRate: Int,
        private val data: ByteArray
    ) : PcmAudioSource {
        private var offset = 0
        override val estimatedDataBytes: Long? = data.size.toLong()
        override fun read(buffer: ByteArray, length: Int): Int {
            if (offset >= data.size) return -1
            val n = minOf(length, data.size - offset)
            System.arraycopy(data, offset, buffer, 0, n)
            offset += n
            return n
        }

        override fun close() = Unit
    }

    private fun uri(bytes: ByteArray = ByteArray(64)): Uri {
        val uri = Uri.parse("content://test/audio-${uriCounter.getAndIncrement()}")
        shadowOf(context.contentResolver)
            .registerInputStream(uri, ByteArrayInputStream(bytes))
        return uri
    }

    private fun ok(text: String) = Result.success(
        SttRequestRunner.RunResult(
            response = SttResponse(text = text, language = null),
            promptRefused = false,
            sentAtMs = 0L,
            receivedAtMs = 0L
        )
    )

    private fun coordinator(
        beforeChunk: suspend () -> Unit = {},
        open: (File) -> PcmAudioSource = { FileAudioSourceFactory.open(it) }
    ) = FileTranscriptionCoordinator(
        settingsStore = settings,
        dictationStore = dictations,
        pipeline = pipeline,
        pickedAudio = picked,
        context = context,
        scope = CoroutineScope(Dispatchers.Unconfined),
        beforeChunk = beforeChunk,
        openSource = open,
        ioDispatcher = Dispatchers.Unconfined,
        mainDispatcher = Dispatchers.Unconfined
    )

    private fun leftoverDirs(): List<File> =
        cacheDir.listFiles { f -> f.isDirectory && f.name.startsWith(PickedAudioSource.DIR_PREFIX) }
            ?.toList().orEmpty()

    @Test
    fun `a successful run stores one dictation whose raw is the joined transcript`() {
        val pcm = ByteArray(1_000) { (it % 101).toByte() }
        val captured = mutableListOf<WavReader.Pcm>()
        val capturedFiles = mutableListOf<File>()
        val capturedChunk = mutableListOf<Int?>()
        val capturedCount = mutableListOf<Int?>()
        coEvery { runner.run(any(), any(), any(), any()) } answers {
            val file = firstArg<File>()
            capturedFiles += file
            captured += WavReader.read(file.readBytes())
            capturedChunk += thirdArg<Int?>()
            capturedCount += arg<Int?>(3)
            ok("  hallo welt  ")
        }
        val coordinator = coordinator(open = { FakeSource(8_000, pcm) })

        val result = coordinator.start(uri())

        assertThat(result).isEqualTo(FileTranscriptionCoordinator.StartResult.Started)
        assertThat(coordinator.isRunning()).isFalse()
        assertThat(dictations.loadAll().map { it.raw }).containsExactly("hallo welt")
        assertThat(dictations.loadAll().single().polished).isNull()
        assertThat(captured).hasSize(1)
        assertThat(captured.single().sampleRate).isEqualTo(8_000)
        assertThat(captured.single().data).isEqualTo(pcm)
        assertThat(capturedChunk).containsExactly(1)
        assertThat(capturedCount).containsExactly(1)
        assertThat(capturedFiles.none { it.exists() }).isTrue()
        assertThat(leftoverDirs()).isEmpty()
    }

    @Test
    fun `several chunks are uploaded one at a time and each is deleted after its upload`() {
        // 10 Hz mono 16-bit = 20 B/s; 300 s = 6,000 bytes per chunk.
        val pcm = ByteArray(12_000) { (it % 89).toByte() }
        val uploaded = mutableListOf<WavReader.Pcm>()
        val uploadedPaths = mutableListOf<File>()
        // Snapshot per upload: the directory listing at the moment the runner
        // is called, and whether the chunk uploaded before still exists.
        val listings = mutableListOf<List<String>>()
        val previousStillExists = mutableListOf<Boolean>()
        var call = 0
        coEvery { runner.run(any(), any(), any(), any()) } answers {
            val file = firstArg<File>()
            uploadedPaths.lastOrNull()?.let { previousStillExists += it.exists() }
            listings += file.parentFile!!.listFiles()!!.map { it.name }.sorted()
            uploadedPaths += file
            uploaded += WavReader.read(file.readBytes())
            call++
            ok(if (call == 1) "first" else "second")
        }
        val coordinator = coordinator(open = { FakeSource(10, pcm) })

        coordinator.start(uri())

        assertThat(uploaded).hasSize(2)
        assertThat(uploaded.map { it.sampleRate }).containsExactly(10, 10)
        assertThat(uploaded.sumOf { it.data.size }).isEqualTo(12_000)
        assertThat(uploadedPaths.none { it.exists() }).isTrue()
        assertThat(dictations.loadAll().map { it.raw }).containsExactly("first second")
        // At the second upload the first chunk is already gone and the
        // directory holds exactly the source copy plus the current chunk.
        assertThat(previousStillExists).containsExactly(false)
        val sourceName = listings.first().single { it.startsWith("source.") }
        assertThat(listings).hasSize(2)
        assertThat(listings[0]).containsExactly(sourceName, "chunk-1.wav")
        assertThat(listings[1]).containsExactly(sourceName, "chunk-2.wav")
    }

    @Test
    fun `a blank transcript is no dictation - nothing stored, temp cleaned, in flight reset`() {
        coEvery { runner.run(any(), any(), any(), any()) } answers { ok("   ") }
        val coordinator = coordinator(open = { FakeSource(8_000, ByteArray(400)) })

        coordinator.start(uri())

        assertThat(coordinator.isRunning()).isFalse()
        assertThat(dictations.loadAll()).isEmpty()
        assertThat(leftoverDirs()).isEmpty()
        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo("No speech recognised — nothing stored")
    }

    @Test
    fun `a missing STT provider refuses without any work`() {
        settings.sttProvider = null
        coEvery { runner.run(any(), any(), any(), any()) } throws AssertionError("no request")
        val coordinator = coordinator(open = { FakeSource(8_000, ByteArray(400)) })

        val result = coordinator.start(uri())

        assertThat(result).isEqualTo(FileTranscriptionCoordinator.StartResult.NoProvider)
        assertThat(coordinator.isRunning()).isFalse()
        assertThat(dictations.loadAll()).isEmpty()
        assertThat(leftoverDirs()).isEmpty()
    }

    @Test
    fun `a STT failure stores nothing and cleans the temp directory`() {
        coEvery { runner.run(any(), any(), any(), any()) } returns
            Result.failure(SttRequestRunner.SttRequestException("HTTP 500"))
        val coordinator = coordinator(open = { FakeSource(8_000, ByteArray(400)) })

        coordinator.start(uri())

        assertThat(dictations.loadAll()).isEmpty()
        assertThat(leftoverDirs()).isEmpty()
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo("Could not transcribe the audio file")
    }

    @Test
    fun `a typed decoder failure is one toast and no dictation`() {
        coEvery { runner.run(any(), any(), any(), any()) } throws AssertionError("no request")
        val coordinator = coordinator(open = { throw FileAudioException("no decoder") })

        coordinator.start(uri())

        assertThat(dictations.loadAll()).isEmpty()
        assertThat(leftoverDirs()).isEmpty()
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo("Could not transcribe the audio file")
    }

    @Test
    fun `a second start is refused and the yield gate waits before the next chunk`() {
        val gate = CompletableDeferred<Unit>()
        var gateCalls = 0
        val uploaded = mutableListOf<Int>()
        coEvery { runner.run(any(), any(), any(), any()) } answers {
            uploaded += 1
            ok("chunk ${uploaded.size}")
        }
        val coordinator = coordinator(
            beforeChunk = {
                gateCalls++
                if (gateCalls == 2) gate.await()
            },
            open = { FakeSource(10, ByteArray(12_000)) }
        )

        assertThat(coordinator.start(uri()))
            .isEqualTo(FileTranscriptionCoordinator.StartResult.Started)
        assertThat(coordinator.isRunning()).isTrue()
        assertThat(uploaded).hasSize(1)
        assertThat(coordinator.start(uri()))
            .isEqualTo(FileTranscriptionCoordinator.StartResult.Busy)

        gate.complete(Unit)

        assertThat(coordinator.isRunning()).isFalse()
        assertThat(uploaded).hasSize(2)
        assertThat(gateCalls).isEqualTo(2)
        assertThat(dictations.loadAll().map { it.raw }).containsExactly("chunk 1 chunk 2")
    }

    @Test
    fun `the orphan sweep runs at the start of the next job`() {
        val orphan = File(cacheDir, "file-transcribe-dead").apply { mkdirs() }
        File(orphan, "source.wav").writeBytes(byteArrayOf(1, 2, 3))
        coEvery { runner.run(any(), any(), any(), any()) } answers { ok("text") }
        val coordinator = coordinator(open = { FakeSource(8_000, ByteArray(200)) })

        coordinator.start(uri())

        assertThat(orphan.exists()).isFalse()
        assertThat(dictations.loadAll().map { it.raw }).containsExactly("text")
    }

    @Test
    fun `a visible listener owns the write and the coordinator writes nothing`() {
        coEvery { runner.run(any(), any(), any(), any()) } answers { ok("claimed text") }
        val coordinator = coordinator(open = { FakeSource(8_000, ByteArray(200)) })
        var received: FileTranscriptionCoordinator.Outcome? = null
        coordinator.onResult = { outcome ->
            received = outcome
            true
        }

        coordinator.start(uri())

        assertThat(received).isEqualTo(FileTranscriptionCoordinator.Outcome.Success("claimed text"))
        assertThat(dictations.loadAll()).isEmpty()
        assertThat(leftoverDirs()).isEmpty()
    }

    @Test
    fun `a listener that does not claim leaves the background append to the coordinator`() {
        coEvery { runner.run(any(), any(), any(), any()) } answers { ok("background text") }
        val coordinator = coordinator(open = { FakeSource(8_000, ByteArray(200)) })
        var received: FileTranscriptionCoordinator.Outcome? = null
        coordinator.onResult = { outcome ->
            received = outcome
            false
        }

        coordinator.start(uri())

        assertThat(received).isInstanceOf(FileTranscriptionCoordinator.Outcome.Success::class.java)
        assertThat(dictations.loadAll().map { it.raw }).containsExactly("background text")
    }
}
