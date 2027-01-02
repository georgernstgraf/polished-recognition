package com.georgernstgraf.polishedrecognition.pipeline

import android.content.Context
import android.net.Uri
import android.util.Log
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.audio.FileAudioChunkStream
import com.georgernstgraf.polishedrecognition.audio.FileAudioException
import com.georgernstgraf.polishedrecognition.audio.FileAudioSourceFactory
import com.georgernstgraf.polishedrecognition.audio.PcmAudioSource
import com.georgernstgraf.polishedrecognition.audio.PickedAudioSource
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.dictation.Dictation
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.ui.Toasts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * #370: the app-scoped job behind the Workbench header's long-press ＋ —
 * transcribes a picked audio file STT-only and lands the transcript as the
 * Raw of a NEW stored dictation.
 *
 * ## One job at a time, STT only
 *
 * One job runs at a time ([StartResult.Busy]); a dictation session or a
 * recovery run is handled by the injected [beforeChunk] gate (production:
 * [ChunkYieldGate]), so an upload never competes with the live path — the job
 * waits at the next chunk boundary. The chunks go through the app's ONE
 * request path ([TranscriptionPipeline.sttRequestRunner]); there is NO LLM
 * pass, no `forceRawMode`, no polished text and no summary (`F4`).
 *
 * ## Streaming, one chunk at a time (`F3`)
 *
 * The source is copied stream-wise, decoded lazily into one canonical WAV
 * chunk at a time ([FileAudioChunkStream]), each chunk uploaded and deleted
 * right after, the temp directory removed in a `finally`. The temp directory
 * is swept at the start of the next job if the process died mid-run (`F6`:
 * the job survives rotation and Back, not process death — no foreground
 * service in v1).
 *
 * ## Where the result goes (write ownership, review N1)
 *
 * The job reports the outcome once on the main dispatcher. A visible
 * Workbench listener ([onResult]) claims it (returns `true`) and does the
 * append with its save-failure toast and reload; without a visible listener
 * the coordinator appends the verified dictation itself so a background
 * completion still lands at the top of the ring on the next entry. A blank
 * joined transcript is a negative case, never a dictation.
 */
class FileTranscriptionCoordinator(
    private val settingsStore: SettingsStore,
    private val dictationStore: DictationStore,
    private val pipeline: TranscriptionPipeline,
    private val pickedAudio: PickedAudioSource,
    private val context: Context,
    private val scope: CoroutineScope,
    /** The yield gate before every chunk upload (production: [ChunkYieldGate]). */
    private val beforeChunk: suspend () -> Unit,
    private val openSource: (File) -> PcmAudioSource = FileAudioSourceFactory::open,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    /**
     * #375: the ONE dictation write — production passes the app's helper (the
     * ring cap runs around the append, dictations only since fix round 1); the
     * default is the plain verified store write for the tests.
     */
    private val storeDictation: (String) -> Dictation? = { text ->
        dictationStore.appendVerified(text)
    }
) {

    sealed interface StartResult {
        data object Started : StartResult
        data object Busy : StartResult
        data object NoProvider : StartResult
    }

    sealed interface Outcome {
        data class Success(val text: String) : Outcome
        data object NoSpeech : Outcome
        data class Failed(val message: String) : Outcome
    }

    private val running = AtomicBoolean(false)

    /**
     * The visible surface's claim on the outcome. Returns `true` when the
     * listener handled storage and feedback (a visible Workbench); a `null`
     * listener or `false` leaves the completion to this coordinator.
     */
    @Volatile
    var onResult: ((Outcome) -> Boolean)? = null

    fun isRunning(): Boolean = running.get()

    /**
     * Starts the job for the picked document. Refuses without any work when
     * the STT provider is missing or another job is running.
     */
    fun start(uri: Uri): StartResult {
        if (settingsStore.sttProvider == null) return StartResult.NoProvider
        if (!running.compareAndSet(false, true)) return StartResult.Busy
        scope.launch {
            var outcome: Outcome = Outcome.Failed("cancelled")
            try {
                outcome = transcribe(uri)
            } catch (c: CancellationException) {
                outcome = Outcome.Failed("cancelled")
                throw c
            } catch (t: Throwable) {
                Log.w(TAG, "file transcription failed", t)
                outcome = Outcome.Failed(t.message ?: t.javaClass.simpleName)
            } finally {
                running.set(false)
            }
            withContext(mainDispatcher) { deliver(outcome) }
        }
        return StartResult.Started
    }

    private suspend fun transcribe(uri: Uri): Outcome {
        val config = settingsStore.sttProvider
            ?: return Outcome.Failed("STT provider not configured")
        pickedAudio.sweepLeftoverSessions()
        val sessionDir = withContext(ioDispatcher) { pickedAudio.newSessionDir() }
        try {
            val copied = withContext(ioDispatcher) { pickedAudio.copy(uri, sessionDir) }
            val source = withContext(ioDispatcher) { openSource(copied) }
            val stream = try {
                withContext(ioDispatcher) { FileAudioChunkStream(source, sessionDir) }
            } catch (t: Throwable) {
                withContext(NonCancellable + ioDispatcher) { runCatching { source.close() } }
                throw t
            }
            val chunkCount = stream.estimatedChunkCount
            val transcripts = mutableListOf<String>()
            var index = 0
            try {
                while (true) {
                    val chunk = withContext(ioDispatcher) { stream.nextChunk() } ?: break
                    try {
                        beforeChunk()
                        val chunkNo = index + 1
                        val text = withContext(ioDispatcher) {
                            val result = pipeline.sttRequestRunner.run(
                                audioFile = chunk,
                                config = config,
                                chunk = chunkNo,
                                chunkCount = chunkCount
                            )
                            val run = result.getOrElse { error ->
                                throw FileAudioException(
                                    error.message ?: "STT request failed"
                                )
                            }
                            run.response.text
                        }
                        index = chunkNo
                        transcripts.add(text)
                    } finally {
                        withContext(NonCancellable + ioDispatcher) { runCatching { chunk.delete() } }
                    }
                }
            } finally {
                withContext(NonCancellable + ioDispatcher) {
                    runCatching { stream.close() }
                }
            }
            val text = transcripts.filter { it.isNotBlank() }.joinToString(" ").trim()
            if (text.isBlank()) return Outcome.NoSpeech
            return Outcome.Success(text)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            return Outcome.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            withContext(NonCancellable + ioDispatcher) {
                runCatching { sessionDir.deleteRecursively() }
            }
        }
    }

    private fun deliver(outcome: Outcome) {
        val listener = onResult
        val claimed = listener != null && runCatching { listener(outcome) }.getOrDefault(false)
        if (claimed) return
        when (outcome) {
            is Outcome.Success -> {
                val created = storeDictation(outcome.text)
                if (created == null) {
                    Log.w(TAG, "background file transcription could not be stored")
                }
            }
            Outcome.NoSpeech -> Toasts.short(
                context,
                context.getString(R.string.workbench_audio_no_speech)
            )
            is Outcome.Failed -> {
                Log.w(TAG, "file transcription failed: ${outcome.message}")
                Toasts.show(context, context.getString(R.string.workbench_audio_failed))
            }
        }
    }

    private companion object {
        const val TAG = "FileTranscriptionCoordinator"
    }
}

/**
 * #370: the yield gate before every chunk upload — waits while a live
 * dictation session is not idle or a recovery run is active, resuming at the
 * next chunk boundary. Never runs an upload next to another session.
 */
class ChunkYieldGate(
    private val controller: () -> VoiceSessionController,
    private val recoveryRunning: () -> Boolean,
    private val pollMs: Long = 250L,
    private val sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }
) {
    suspend fun await() {
        while (controller().state != VoiceSessionController.State.IDLE || recoveryRunning()) {
            sleep(pollMs)
        }
    }
}
