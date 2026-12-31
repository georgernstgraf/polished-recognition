package com.georgernstgraf.polishedrecognition.pipeline

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.georgernstgraf.polishedrecognition.audio.AudioDuration
import com.georgernstgraf.polishedrecognition.audio.AudioFocus
import com.georgernstgraf.polishedrecognition.audio.AudioRecorder
import com.georgernstgraf.polishedrecognition.audio.CaptureAudioFocus
import com.georgernstgraf.polishedrecognition.audio.AudioTranscoder
import com.georgernstgraf.polishedrecognition.audio.FragmentPreparer
import com.georgernstgraf.polishedrecognition.audio.OpusOggTranscoder
import com.georgernstgraf.polishedrecognition.audio.SeamPolicy
import com.georgernstgraf.polishedrecognition.audio.WavChunker
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttLatencyProfile
import com.georgernstgraf.polishedrecognition.pipeline.RotatingJsonLogger
import com.georgernstgraf.polishedrecognition.service.LlmTargetPolicy
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

class VoiceSessionController(
    context: Context,
    private val pipeline: TranscriptionPipeline,
    private val settings: SettingsStore,
    private val transcoder: AudioTranscoder = OpusOggTranscoder(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    /** Upload-size limit per chunk in bytes (#115). */
    private val chunkMaxBytes: Int = WavChunker.MAX_CHUNK_BYTES,
    /** Upload-duration limit per chunk in seconds (#115). */
    private val chunkMaxSeconds: Double = WavChunker.MAX_CHUNK_SECONDS,
    /**
     * #124: the SLICE in PCM bytes — a fragment's maximum length. Tests
     * inject explicit values; production derives it from
     * [sliceSizeProvider].
     */
    private val sliceBytes: Int = FragmentPreparer.DEFAULT_SLICE_BYTES,
    /**
     * #124: the search window in PCM bytes — the last part of the slice, the
     * only region a cut may land in. Tests inject explicit values (0 =
     * legacy hard cut at the slice end); production derives it from the
     * resolved search-window percentage ([searchPercentProvider], default
     * 30 %) times the resolved slice — see [resolvedSearchWindowBytes].
     */
    private val searchWindowBytes: Int = FragmentPreparer.DEFAULT_SEARCH_WINDOW_BYTES,
    /**
     * Acoustic pre-roll prepended to each fragment's UPLOAD (#117 round 2):
     * PCM bytes of the previous fragment re-sent ahead of the current one so
     * Whisper gets real acoustic context at the seam (fragment files stay
     * gapless; the echoed pre-roll text is trimmed by token-matching in
     * [FragmentTranscriber]). Tests inject 0 (off), mirroring
     * [searchWindowBytes].
     */
    private val fragmentPreRollBytes: Int = FragmentPreparer.DEFAULT_PRE_ROLL_BYTES,
    /**
     * Seam mechanism policy (#122/#128): how a seam's stitch decision
     * (pre-roll + prompt + echo trim) is made — see
     * [FragmentPreparer.seamStitchedAt]. Production defaults to
     * [SeamPolicy.Q_GATE] (#128: stitch iff the seam's silence quality
     * `Q < fragmentQualityMin` — the cut is best-effort, the stitch is the
     * guarantee); ALL/FORCED_ONLY/OFF keep their exact pre-#128 semantics
     * as frozen study arms (#129) — the `:analyzer run --policy` knob
     * selects the arm per run.
     */
    private val seamPolicy: SeamPolicy = SeamPolicy.Q_GATE,
    /**
     * #124: pass-through of the preparer's quietest-frame forced-cut
     * fallback (see [FragmentPreparer.energyFallbackEnabled]). `true` in
     * production (the frozen config); the analyzer A/Bs it via its
     * knob options. **INERT since #126** — the silence-quality
     * metric always finds a best-effort cut; kept accepted for
     * call-site stability (#129 reworks the knobs).
     */
    private val fragmentEnergyFallback: Boolean = true,
    /**
     * #126 silence-quality axis: the multiplicative term k in `X = k·M + c`
     * (gain-invariant separation). Study-only knob — no Settings UI
     * (the `:analyzer` CLI drives it). FINAL default since #129
     * ([FragmentPreparer.DEFAULT_AXIS_K]).
     */
    private val fragmentAxisK: Double = FragmentPreparer.DEFAULT_AXIS_K,
    /**
     * #126 silence-quality axis: the absolute anchor c in `X = k·M + c`,
     * 16-bit amplitude units (whisper/quiet-room). Study-only knob — no
     * Settings UI (the `:analyzer` CLI drives it). FINAL since #129.
     */
    private val fragmentAxisC: Double = FragmentPreparer.DEFAULT_AXIS_C,
    /**
     * #126: the cut's minimum distance from the best candidate's over-axis
     * edges, in milliseconds. Study-only knob — no Settings UI
     * (the `:analyzer` CLI drives it). FINAL since #129.
     */
    private val fragmentMarginKMs: Int = FragmentPreparer.DEFAULT_MARGIN_K_MS,
    /**
     * #128 stitching gate: the minimum silence quality a seam must reach to
     * stay BARE (no pre-roll/prompt/trim) under [SeamPolicy.Q_GATE] —
     * stitch iff `Q < fragmentQualityMin`. Study-only knob — no Settings
     * UI (the `:analyzer` CLI drives it). FINAL default since #129
     * ([FragmentPreparer.DEFAULT_QUALITY_MIN]).
     */
    private val fragmentQualityMin: Double = FragmentPreparer.DEFAULT_QUALITY_MIN,
    /**
     * Whisper prompt window in characters (#122 study knob): passed through to
     * [FragmentTranscriber]. `<= 0` disables the prompt. Production keeps the
     * seam-local default.
     */
    private val promptMaxChars: Int = FragmentTranscriber.DEFAULT_PROMPT_MAX_CHARS,
    /**
     * #122: turn on the per-fragment `stt-fragment.json` seam evidence. Off
     * in production; the analyzer study builds its own controller with it on.
     */
    private val seamEvidence: Boolean = false,
    /**
     * Overrides the pipeline's shared [SttRequestRunner] for the live
     * fragment worker (#116); tests inject a fast-backoff runner. `null` in
     * production — the runner comes from the pipeline (same Retrofit cache
     * and evidence logger).
     */
    private val sttRunnerOverride: SttRequestRunner? = null,
    /** adb-readable encode evidence (fragment cadence), null in unit tests. */
    private val logger: RotatingJsonLogger? = null,
    /**
     * #127 audio-evidence retention: when non-null AND [audioEvidenceEnabled]
     * returns true, a FINISHED dictation session (success OR failure) copies
     * its full session PCM (`session.wav`) and its fragment session dir
     * (fragments + pre-rolls + manifest, under `fragments/`) into
     * `<externalFilesDir>/audio/<sessionId>/` — the composed `upload_<i>`
     * files are retained by [FragmentTranscriber] as they are used. The
     * store ring-buffers the evidence (newest ~3 sessions, ≤ 50 MB) and the
     * copies run BEFORE the pipeline deletes its own files, non-destructively
     * — the pipeline's behaviour is unchanged. Copy failures are best-effort
     * `Log.w` and can never fail a session. `null` in unit tests.
     */
    private val audioEvidenceStore: AudioEvidenceStore? = null,
    /** Gate for the #127 evidence retention: the Settings toggle, wired in [com.georgernstgraf.polishedrecognition.PolishedRecognitionApp]. */
    private val audioEvidenceEnabled: () -> Boolean = { false },
    /**
     * #182: the durable fragment journal (`filesDir/journal/<sessionId>/`).
     * INDEPENDENT of [audioEvidenceStore] and of the retention slider — the
     * journal is the recovery contract, the evidence store is the forensic
     * record. `null` in unit tests.
     */
    private val journal: FragmentJournal? = null,
    /**
     * Resolves the SLICE for a NEW session in SECONDS (#124): the
     * per-provider auto-sizer or the manual override. `null` (or a null
     * result) falls back to the constructor [sliceBytes]. Production wires
     * the profile-driven sizer; tests inject explicit [sliceBytes] and leave
     * this null, so their geometry expectations stay untouched.
     */
    private val sliceSizeProvider: (() -> Double?)? = null,
    /**
     * Resolves the SEARCH-WINDOW percentage (the last N % of the slice) for a
     * NEW session (#124): the per-provider adaptive rule or the manual
     * override. `null` (or a null result) falls back to
     * [FragmentPreparer.DEFAULT_SEARCH_PERCENT]. Production wires it; tests
     * leave it null and inject [searchWindowBytes] directly.
     */
    private val searchPercentProvider: (() -> Double?)? = null,
    /**
     * #315: audio focus during a RECORDING take — other apps' playback pauses
     * while this controller captures, and resumes on pause/send/cancel. Default
     * is the platform implementation; tests inject a fake to observe the calls.
     * #327: the duck mode is read from the settings at every acquire().
     */
    private val audioFocus: AudioFocus = CaptureAudioFocus(context, duck = { settings.audioFocusDuck })
) {

    enum class State { IDLE, RECORDING, PAUSED, PROCESSING }

    sealed class Event {
        data class StateChanged(val state: State) : Event()
        data class StageChanged(val stage: TranscriptionPipeline.TranscriptionStage) : Event()
        /**
         * #353: a live fragment's ladder stepped down to a simpler request
         * shape — the IME shows the step in its stage line while it runs.
         * Emitted on Main like [StageChanged]; IME-only.
         */
        data class LadderStep(val step: SttRequestRunner.Step) : Event()

        /**
         * #353: the live fragment's request ended — the IME returns to its
         * previous status text. Emitted on Main; IME-only.
         */
        object LadderStepEnded : Event()
        /**
         * A finished pipeline result (#118). [redelivered] is true when this
         * event came out of the [pendingResult] hold — nobody was bound when
         * it completed (rotation re-delivery, #83) — rather than a live emit.
         * [partial] is non-null for a raw-mode rescue delivery: the delivered
         * text is a join of fragments with one missing (see [PartialInfo]).
         */
        data class Completed(
            val result: Result<String>,
            val redelivered: Boolean = false,
            val partial: PartialInfo? = null,
        ) : Event()

        /**
         * #229: a finished fragment advanced the Mitschrift in the keyboard
         * bar. Display only — the DELIVERED text never contains a `<pending>`
         * marker. Emitted on Main like [StageChanged]; not replayed (the
         * next tick repaints the transcript).
         */
        data class DisplayChanged(
            val text: String,
            val pendingMarkers: Int
        ) : Event()

        /**
         * Raw-mode rescue detail (#116/#118): the delivered text joins
         * [chunkCount] fragments with the 1-based fragment [failedIndex]
         * missing, so the text is incomplete by construction.
         *
         * #186: the failed fragment's [failure] class and [message] ride along
         * so an observer can say WHY the rescue happened (the device case was
         * an OFFLINE session: every fragment failed, nothing was sent, and the
         * user saw neither text nor reason). Both are defaulted so every
         * pre-#186 construction site still compiles.
         */
        data class PartialInfo(
            val failedIndex: Int,
            val chunkCount: Int,
            val failure: SttFailure? = null,
            val message: String? = null
        )

        /**
         * A cancel destroyed a session whose fragments were already
         * transcribed (#113 salvage): the joined partial transcript. Emitted
         * BEFORE the terminal [StateChanged] to IDLE; observers can copy it
         * to the clipboard. Never sent when nothing was transcribed.
         */
        data class CancelledWithTranscripts(val text: String) : Event()
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    /** #136: capture PCM spools to disk — session RAM is O(1), not O(session). */
    private val recorder = AudioRecorder(File(appContext.cacheDir, CAPTURE_SPOOL))
    private val gson = Gson()

    init {
        // #198: a capture failure (spool write, a lost device, a read that
        // races the stop path) must never escape the capture thread — it would
        // reach the app's JVM-global crash handler and kill the process
        // mid-dictation. The take is parked PAUSED with its audio intact and
        // the failure delivered, exactly like a failed pipeline run (#84).
        recorder.onCaptureFailure = { t -> onCaptureFailure(t) }
    }

    /** Session-scoped fragment preparation (#115), only with `compress_audio` on. */
    private var preparer: FragmentPreparer? = null
    private var sessionId: String? = null

    /**
     * Live fragment transcription (#116), only with `compress_audio` on:
     * transcribes each committed fragment while the user is still dictating
     * and caches the transcripts for a cheap retry after a parked failure.
     */
    private var transcriber: FragmentTranscriber? = null

    /**
     * #142: the forensic session manifest — filled incrementally by the
     * preparer (cut metadata) and the transcriber (upload + STT outcomes),
     * finalized by the transcribe job (result + LLM pass) and written as
     * `session.json` into the evidence dir. `null` when evidence retention
     * is off (or a legacy flow without a session) — every collector treats
     * null as "no recording wanted".
     */
    private var sessionBundle: SessionBundle? = null

    init {
        // #142: the pipeline reports its per-session outcome (raw text + the
        // LLM pass) into whatever session bundle is CURRENT — the hook is set
        // once per controller and reads the live bundle. In unit tests the
        // pipeline is a mock whose stubbed methods never reach this hook.
        pipeline.onOutcome = { outcome -> sessionBundle?.recordOutcome(outcome) }
    }

    var state: State = State.IDLE
        private set

    /**
     * #230 (Vertrag C, Welle 2): the transcript gate — `!shared &&
     * imeTranscript`, read ONCE per session at session start. The composing
     * preview it once shared a session-start seam with is REMOVED (#231) —
     * the Mitschrift in the keyboard bar is the only display left. A restored
     * take never sets it (the pre-#229 behaviour for takes that outlive the
     * process); a pause/resume within the session keeps it.
     */
    var transcriptEnabled: Boolean = false
        internal set

    /**
     * #185: the session the controller currently owns (recording, parked or
     * processing). The recovery UI must hide it — the IME can still retry it,
     * and a recovery re-run of the same journal would race that retry.
     */
    fun activeSessionId(): String? = sessionId

    private var callback: ((Event) -> Unit)? = null
    private var pendingResult: Event.Completed? = null
    private var accumulatedMs = 0L
    private var segStartMs = 0L
    /**
     * #192: which package the paused take was dictated into. Cleared by
     * [resume] and [cancel], persisted in the process-death snapshot — the
     * entry decision compares it with the package bound next: the SAME app
     * continues the dictation, another app ends it through the #113 salvage.
     * No reason, no timestamp: every pause continues on a return into its own
     * app, however long ago it was (owner: "always continue, no exceptions").
     */
    private var pausePackage: String? = null

    /**
     * #233: the take saw a deliberate bar button (pause/resume, X). `false` at every
     * fresh take — an auto-start bind is the keyboard's own doing, not the
     * user's — and set by the IME's button handlers BEFORE the action, so a
     * pause button press is inside the snapshot the pause() writes. Persists in
     * the process-death snapshot; a pre-#233 snapshot (field absent) defaults
     * to `true`. **Since #281 this flag is INERT for the cross-app leftover
     * decision** — the flat seven-second floor in [ImeLeftoverPolicy] decides
     * (a touched sub-floor take is discarded silently like any other); the
     * flag stays as the take record (`markTouched()`), pinned by
     * `VoiceSessionControllerTest`.
     */
    @Volatile var touched: Boolean = false
        private set

    private var transcribeJob: Job? = null
    /**
     * #118 Phase A: the raw-mode rescue detail for the run currently
     * finishing — set when a finally-failed fragment did not fail the session
     * (raw mode returns the joined partial text). Consumed by [deliver]; reset
     * at the start of every [runTranscription] so it can never leak into a
     * later session.
     */
    private var rescuePartial: Event.PartialInfo? = null

    /**
     * #168 (epic #166 D7): this session is dictated into the app's own
     * Workbench, so the LLM is forced off for the whole run. Evaluated once at
     * [stopAndTranscribe] from the caller package; never persisted. Reset when
     * the next session begins so it can never leak into a foreign app.
     */
    private var sessionForcedRaw = false

    /**
     * #296: the package of the app being dictated into, captured at
     * [stopAndTranscribe] and reset when the next session begins (the same
     * lifecycle as [sessionForcedRaw]) so it can never leak into a later
     * session. The delivery boundary wraps the success text for every foreign
     * caller with `SettingsStore.wrapWidthFor`; the app's own package stays
     * unwrapped (Workbench fields and own settings text fields).
     */
    private var sessionCallerPackage: String? = null

    /** The raw decision this session actually runs with (#168). */
    private val effectiveRawMode: Boolean get() = settings.rawMode || sessionForcedRaw
    /**
     * Secondary observers (#82). The primary [callback] slot belongs to the
     * IME forever; a RecognitionService session observes the shared
     * singleton through these without deafening the keyboard. Secondary
     * listeners receive live events only — never held [pendingResult]
     * deliveries, which belong to the primary attach flow.
     */
    private val secondaryListeners = mutableSetOf<(Event) -> Unit>()

    /**
     * Registers a secondary observer without touching the primary callback
     * slot (#82). The observer owns its registration and must call
     * [removeSecondaryListener] when done.
     */
    fun addSecondaryListener(listener: (Event) -> Unit) {
        secondaryListeners += listener
    }

    fun removeSecondaryListener(listener: (Event) -> Unit) {
        secondaryListeners -= listener
    }

    fun start(onEvent: (Event) -> Unit) {
        if (state == State.RECORDING || state == State.PROCESSING) return
        callback = onEvent
        beginRecording(shared = false)
    }

    /**
     * Starts a session without touching the primary callback slot (#82,
     * service entry point): same guard and recording setup as [start], but
     * the caller observes via its secondary registration instead of
     * becoming primary.
     */
    fun startShared(secondary: (Event) -> Unit) {
        if (state == State.RECORDING || state == State.PROCESSING) return
        addSecondaryListener(secondary)
        beginRecording(shared = true)
    }

    private fun beginRecording(shared: Boolean) {
        accumulatedMs = 0L
        segStartMs = System.currentTimeMillis()
        // #168: a new session starts with the global rule; the target package
        // is resolved at stop time, when the field the user dictated into is
        // known for certain.
        sessionForcedRaw = false
        // #296: the delivery package is resolved at stop time, like the raw
        // decision; a new session starts without one.
        sessionCallerPackage = null
        // #233: a fresh take is born untouched — the auto-start bind is the
        // keyboard's own doing. Only the bar buttons mark it.
        touched = false
        // #231 (Vertrag C): a keyboard-less caller (RecognitionService, #82)
        // has no field of its own — only the IME's own session may fill the
        // Mitschrift in the keyboard bar.
        transcriptEnabled = !shared && settings.imeTranscript
        state = State.RECORDING
        // Fragment preparation starts BEFORE the capture so a recorder
        // failure can never leave the session without its preparer (#115).
        startFragmentPreparation(newSession = true)
        recorder.start()
        // #315: pause other apps' audio while the capture actually runs; a
        // recorder that failed to initialize holds no focus.
        if (recorder.isCapturing()) audioFocus.acquire()
        emit(Event.StateChanged(state))
    }

    /**
     * Fragment preparation lifecycle (#115/#116): a background worker encodes
     * 7-s fragments of the append-only buffer while the user is still
     * dictating, committing each one to `cacheDir/fragments/<sessionId>/`,
     * and the live transcription worker consumes them. Runs REGARDLESS of
     * `compress_audio` (#116, owner decision) — the setting only selects the
     * fragment format (`wavMode`): OGG/Opus when on, plain WAV when off.
     * A new session prunes other sessions' fragment dirs (max one live).
     */
    private fun startFragmentPreparation(newSession: Boolean) {
        val previous = preparer
        if (!newSession && previous != null) {
            // resume path: worker may be stopped after a failed pipeline run
            previous.startWorker()
            attachTranscriber(previous)
            return
        }
        previous?.stopWorker()
        // A new session discards the previous transcripts with the audio (#116).
        transcriber?.cancel()
        transcriber = null
        if (newSession || sessionId == null) {
            sessionId = newSessionId()
            // #142: the forensic manifest — only when retention is on
            sessionBundle = if (audioEvidenceEnabled()) SessionBundle(sessionId!!).apply {
                startedAt = System.currentTimeMillis()
            } else null
            // bound the fragment cache to one session: prune other sessions
            val root = File(appContext.cacheDir, FRAGMENTS_DIR)
            root.mkdirs()
            root.listFiles()?.forEach { if (it.name != sessionId) it.deleteRecursively() }
        }
        val p = buildPreparer(ensureSessionId())
        preparer = p
        attachTranscriber(p)
        p.startWorker()
    }

    /**
     * Wires the preparer's per-fragment commit hook into the live
     * transcription worker (#116) and reconciles any fragments already
     * committed before the wiring (fresh sessions have none; restored
     * sessions have the manifest prefix recovered by [FragmentPreparer]).
     */
    private fun attachTranscriber(p: FragmentPreparer) {
        val t = transcriber ?: buildTranscriber().also { transcriber = it }
        p.onFragmentCommitted = { index, file, preRoll, seamForced, stitched ->
            t.offer(FragmentTranscriber.CommittedFragment(index, file, preRoll, seamForced, stitched))
        }
        p.committedFragments().forEach { committed ->
            t.offer(
                FragmentTranscriber.CommittedFragment(
                    committed.index, committed.file, committed.preRoll, committed.seamForced, committed.stitched
                )
            )
        }
        t.start()
    }

    private fun buildTranscriber(): FragmentTranscriber = FragmentTranscriber(
        sttRunner = sttRunnerOverride ?: pipeline.sttRequestRunner,
        configProvider = { settings.sttProvider },
        scope = scope,
        onFragmentTranscribing = { audioSeconds ->
            // #116: one event per request start — the number is the audio
            // length of the fragment going out, never the queue.
            if (audioSeconds > 0) {
                emit(Event.StageChanged(
                    TranscriptionPipeline.TranscriptionStage.RequestingSttFragment(audioSeconds)
                ))
            }
        },
        logger = logger,
        seamEvidence = seamEvidence,
        promptMaxChars = promptMaxChars,
        bundle = sessionBundle,
        audioEvidenceStore = audioEvidenceStore,
        audioEvidenceEnabled = audioEvidenceEnabled,
        // #182: the journal's own session key — the same #132 id the fragment
        // dir uses, so a post-mortem can correlate journal, cache and bundle.
        journal = journal,
        sessionId = sessionId,
        // #229/#231: one display tick per finished fragment — the Mitschrift's
        // input. Not replayed; the next tick repaints the transcript.
        onDisplayChanged = { text, markers ->
            emit(Event.DisplayChanged(text, markers))
        },
        // #353: ladder steps are an IME-only stage display.
        onLadderStep = { step ->
            if (step == null) emit(Event.LadderStepEnded) else emit(Event.LadderStep(step))
        },
        // #371: display-only seam markers in the IME preview transcript. Read
        // at transcriber build (once per session); default off → null →
        // preview byte-identical. Never touches the delivery text.
        seamMarker = if (settings.seamMarkers) {
            { index, stitched, seamForced -> SeamMarkerPolicy.marker(index, stitched, seamForced) }
        } else {
            null
        }
    )

    /**
     * Creates the preparer without starting the worker — used on the
     * restore→send path (#115): a restored PAUSED session goes straight to
     * `stopAndTranscribe` without ever resuming recording, and must still
     * reuse the fragments committed before the process died.
     */
    private fun ensureFragmentPreparer() {
        if (preparer != null) return
        if (sessionId == null) {
            sessionId = newSessionId()
            // #142: restore-path sessions get their manifest too
            sessionBundle = if (audioEvidenceEnabled()) SessionBundle(sessionId!!).apply {
                startedAt = System.currentTimeMillis()
            } else null
        }
        File(appContext.cacheDir, FRAGMENTS_DIR).mkdirs()
        val p = buildPreparer(ensureSessionId())
        preparer = p
        attachTranscriber(p)
    }

    /**
     * The session id, created on first use. It names the fragment dir, the
     * #182 journal session and the #142 bundle, so every consumer must see
     * the SAME value — which is why the preparer takes it as a parameter
     * instead of reading the nullable field.
     */
    private fun ensureSessionId(): String = sessionId ?: newSessionId().also { sessionId = it }

    private fun buildPreparer(sid: String): FragmentPreparer {
        val preparer = FragmentPreparer(
            pcm = recorder,
            transcoder = transcoder,
            sessionDir = File(File(appContext.cacheDir, FRAGMENTS_DIR).apply { mkdirs() }, sid),
            sliceBytes = resolvedSliceBytes(),
            wavMode = !settings.compressAudio,
            chunkMaxBytes = chunkMaxBytes,
            chunkMaxSeconds = chunkMaxSeconds,
            searchWindowBytes = resolvedSearchWindowBytes(),
            preRollBytes = fragmentPreRollBytes,
            seamPolicy = seamPolicy,
            energyFallbackEnabled = fragmentEnergyFallback,
            axisK = fragmentAxisK,
            axisC = fragmentAxisC,
            marginKMs = fragmentMarginKMs,
            qualityMin = fragmentQualityMin,
            bundle = sessionBundle,
            logger = logger
        )
        // #124: feed the per-provider profile with the two signals the slice
        // model needs — the local encode rate and the forced-cut rate. Both
        // fire on the encoder thread; the writes are cheap and synchronized.
        val config = settings.sttProvider
        if (config != null) {
            val mediaType = if (settings.compressAudio) "audio/ogg" else "audio/wav"
            preparer.onSeamCut = { forced ->
                runCatching { settings.recordSeam(config.baseUrl, config.model, mediaType, forced) }
            }
            preparer.onFragmentEncoded = { audioMs, encodeMs ->
                runCatching {
                    settings.recordEncodeSample(config.baseUrl, config.model, mediaType, audioMs, encodeMs)
                }
            }
        }
        return preparer
    }

    /**
     * The SLICE in PCM bytes for this session (#124): the auto-sizer's
     * seconds when [sliceSizeProvider] is wired, the constructor [sliceBytes]
     * otherwise (tests). Defensively clamped to the upload cap — a bogus
     * resolved size must never exceed the 300-s chunk limit the preparer's
     * assembly relies on (#120).
     */
    private fun resolvedSliceBytes(): Int {
        val seconds = sliceSizeProvider?.invoke()
            ?: return sliceBytes
        val clamped = seconds.coerceIn(1.0, chunkMaxSeconds)
        return (clamped * FragmentPreparer.PCM_BYTES_PER_SECOND).toInt()
    }

    /**
     * The SEARCH WINDOW in PCM bytes for this session (#124): the resolved
     * percentage (adaptive per provider, or the manual override) of the
     * resolved slice, so the window can never exceed the slice — a fragment
     * is at least `slice − window` long. Without a [searchPercentProvider]
     * (tests, the analyzer's explicit values) the constructor
     * [searchWindowBytes] keeps its exact semantics; an injected 0 stays the
     * legacy hard cut at the slice end.
     */
    private fun resolvedSearchWindowBytes(): Int {
        val percent = searchPercentProvider?.invoke()
            ?: return searchWindowBytes
        val slice = resolvedSliceBytes()
        return (slice * percent / 100.0).toInt().coerceIn(0, slice)
    }

    /**
     * Drop the session's committed fragments (flush/cancel — audio
     * discarded). Returns the transcriber's accumulated transcripts when the
     * worker already transcribed anything (#113 salvage); the caller decides
     * what to do with them (cancel salvages, flush deliberately ignores).
     *
     * #186: [keepJournal] leaves the durable journal session on disk. A
     * raw-mode RESCUE reaches this method from the success branch, but it is
     * not a completion — the audio of the failed fragment only exists in the
     * journal, so deleting it would silently destroy the dictation.
     */
    private fun discardFragmentSession(keepJournal: Boolean = false): FragmentTranscriber.Drained? {
        // In-flight fragment transcriptions belong to the discarded audio
        // (#116). #113: the transcriber's cancel() hands back the completed
        // transcripts instead of voiding them.
        val drained = transcriber?.cancel()
        transcriber = null
        // #182: the session's audio is finished with — delivered, cancelled or
        // flushed — so its durable journal goes with it. The pipeline-FAILURE
        // path never reaches this method (it parks PAUSED), which is exactly
        // the contract: a failed session keeps its journal until it is either
        // delivered on a retry or explicitly discarded. #186: a rescue is the
        // third case — delivered, but INCOMPLETE, so it keeps its journal too.
        if (!keepJournal) sessionId?.let { sid -> journal?.deleteSession(sid) }
        preparer?.let {
            it.stopWorker()
            it.prune()
            return drained
        }
        // restored-but-not-yet-prepared session: the dir exists on disk only
        sessionId?.let { sid ->
            File(appContext.cacheDir, "$FRAGMENTS_DIR/$sid").deleteRecursively()
        }
        return drained
    }

    /**
     * (Re-)binds the UI callback. A transcription result that completed while
     * no UI was bound (e.g. display rotation during PROCESSING, #83) is held
     * in [pendingResult] and delivered now, so it is committed exactly as if
     * no rotation had happened. The re-emission is tagged
     * `redelivered = true` (#118) so the observer can tell a rotation
     * re-delivery from a live emit.
     */
    fun attach(onEvent: (Event) -> Unit) {
        callback = onEvent
        pendingResult?.let {
            pendingResult = null
            emit(it.copy(redelivered = true))
        }
    }

    fun detach() {
        callback = null
    }

    /**
     * #192: pauses a RECORDING take and remembers WHERE it was dictated into —
     * the bind decision must be able to tell "my own dictation" from a leftover
     * that has no business in the app bound next, or it resumes a stale take
     * into the wrong app.
     *
     * @param callerPackage package of the app being dictated into, recorded so
     *   a later bind can tell "same app → continue" from "another app →
     *   salvage".
     */
    fun pause(callerPackage: String? = null) {
        if (state != State.RECORDING) return
        accumulatedMs += System.currentTimeMillis() - segStartMs
        state = State.PAUSED
        pausePackage = callerPackage
        recorder.pause()
        // #315: the capture stopped — other apps' audio may resume.
        audioFocus.release()
        // Persist the session while it is safely stopped: if the process dies
        // (observed on Oplus across rotation), the next bind restores it via
        // restore() instead of losing the dictation (#67).
        snapshot()
        emit(Event.StateChanged(state))
    }

    /**
     * #192: the package the paused take was dictated into, or `null` when it is
     * not paused / unknown (cleared by [resume]/[cancel]). A restored
     * pre-#192 snapshot and a session with an unreadable caller fall back to
     * `null`, which the entry decision reads as "not this app".
     */
    fun pausedPackage(): String? = pausePackage

    /**
     * #233: a deliberate bar button (pause/resume, X) saw the take — it becomes part of
     * the take record. Called by the IME's button handlers BEFORE the
     * pause/resume, so a pause button press rides in the snapshot the pause()
     * writes. Inert for the cross-app leftover decision since #281 (the flat
     * seven-second floor decides), kept as the record.
     */
    fun markTouched() {
        touched = true
    }

    fun resume() {
        if (state != State.PAUSED) return
        segStartMs = System.currentTimeMillis()
        state = State.RECORDING
        clearPauseTarget()
        recorder.resume()
        // #315: the capture runs again — pause other apps' audio again.
        if (recorder.isCapturing()) audioFocus.acquire()
        // Fragment encoding resumes with the capture (#115); on a restored
        // session there is no preparer yet — it is created here, recovering
        // whatever the manifest already committed before the process died.
        startFragmentPreparation(newSession = false)
        emit(Event.StateChanged(state))
    }

    /** #192: the target belongs to the take — it dies with it. */
    private fun clearPauseTarget() {
        pausePackage = null
    }

    /**
     * #198: the capture thread failed mid-take (a spool write on a full disk,
     * a device that went away, a read racing the stop path). The throwable
     * must not reach the app's JVM-global crash handler — that path kills the
     * process, which on a device is a crash dialog mid-dictation and in the
     * unit-test JVM was a silent `exit value 2` (#198). The audio captured so
     * far stays in the spool: the take is parked PAUSED (exactly the failed
     * pipeline parking of #84 — send and resume stay live) and the failure is
     * delivered so the keyboard shows WHY.
     *
     * Called ON the capture thread; the state change is marshalled to the main
     * thread, where every other transition runs.
     */
    private fun onCaptureFailure(t: Throwable) {
        Log.w(TAG, "capture failed; parking the take PAUSED: ${t.message}", t)
        mainHandler.post {
            if (state != State.RECORDING) return@post
            pause()
            deliver(Result.failure(t))
        }
    }

    /**
     * @param callerPackage package of the app being dictated into (#100): used
     *   for the raw-mode decision (#168) and, since #296, as the delivery
     *   boundary's line-wrap key (`SettingsStore.wrapWidthFor`; per-app
     *   override, else global width). `null` for callers that cannot provide
     *   one (bound service) → global width. The app's own package stays
     *   unwrapped (Q2: Workbench fields and own settings text fields).
     */
    fun stopAndTranscribe(callerPackage: String? = null) {
        if (state != State.RECORDING && state != State.PAUSED) return
        // #192: the take is being delivered; the failure park below (#84) is a
        // park of the CURRENT app, so the old target must not survive it.
        clearPauseTarget()
        // #168 (epic #166 D7): dictating into our own Workbench is always raw.
        sessionForcedRaw = LlmTargetPolicy.forcesRaw(callerPackage, appContext.packageName)
        // #296: the line wrap of the delivered text is decided here too.
        sessionCallerPackage = callerPackage
        if (state == State.RECORDING) {
            accumulatedMs += System.currentTimeMillis() - segStartMs
        }
        segStartMs = 0L
        // Non-destructive stop (#84): the PCM stays SPOOLED ON DISK so a
        // failed pipeline can park the session as PAUSED with audio + timer
        // intact (#136 — RAM no longer holds the session). The spool is
        // discarded (flushBuffer) only after a successful upload below.
        val sessionWav = recorder.stopSessionWavFile()
        // The session is over — its bytes are in hand, so any process-death
        // snapshot is stale from here on.
        clearSnapshot()
        state = State.PROCESSING
        // #315: the capture ended — the upload runs without holding focus.
        audioFocus.release()
        emit(Event.StateChanged(state))

        transcribeJob = scope.launch {
            val result = try {
                // #168: the pipeline reads its own settings; the session
                // override is scoped to this run and cleared in the finally.
                pipeline.forceRawMode = sessionForcedRaw
                try {
                    runTranscription(sessionWav)
                } finally {
                    pipeline.forceRawMode = false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }.let(::wrapForDelivery)
            // #142: record the outcome + write the forensic session.json
            // (both success and failure — the retry overwrites it with the
            // final outcome) BEFORE clearPrepared() wipes the working dirs.
            // Copy-only for the audio (the transcriber retains each upload
            // as it is used); cancel/flush stay deliberate discards (#127).
            recordSessionOutcome(result)
            finalizeSessionEvidence()
            sessionWav.delete()
            // On success the prepared uploads are consumed; on failure
            // they stay committed so the retry reuses them instead of
            // re-encoding (#115 stage memoization).
            if (result.isSuccess) clearPrepared()
            if (result.isSuccess) {
                recorder.flushBuffer()
                // #186: a raw-mode rescue delivers text, but it is NOT a
                // completion — at least one fragment never made it. Marking it
                // complete would delete the only copy of that fragment's audio
                // and make the session vanish from the Workbench: the device
                // case was a fully offline session delivered as an empty
                // "success" (nothing inserted, nothing said, journal gone).
                // The rescue keeps the journal PENDING with every fragment's
                // recorded failure class, so the Workbench lists it as an
                // incomplete dictation and Retry STT can finish it.
                val rescue = rescuePartial
                if (rescue == null) {
                    // #185: mark the session COMPLETE before the dir goes — every
                    // fragment is DONE and the result is about to be delivered, so
                    // a delete that fails (or a process death in between) can never
                    // masquerade as an unfinished dictation and be re-transcribed.
                    sessionId?.let { sid -> journal?.markCompleted(sid) }
                } else {
                    Log.w(
                        TAG,
                        "raw-mode rescue: fragment ${rescue.failedIndex}/${rescue.chunkCount} " +
                            "failed (${rescue.failure}): ${rescue.message} — journal kept for the Workbench"
                    )
                }
                // #138: the transcripts are consumed the moment the result is
                // delivered — drop the transcriber cache + preparer WITHOUT
                // salvage (the return value is deliberately ignored). Before
                // this, a post-delivery `cancel()` (the #133 switch-back
                // destroys the IME → its onDestroy IDLE branch calls
                // `cancel()`) mistook the cached success transcripts for
                // undelivered work and emitted the #113 salvage event after
                // the text was already inserted. The transcriber is lazily
                // rebuilt for the next session.
                // #186: a rescue skips the journal delete (see above) — the
                // pending session is the recovery contract now. The controller
                // must FORGET the session id too: the IME's `onDestroy` calls
                // `cancel()` whenever the controller is IDLE, and
                // `discardFragmentSession()` would delete exactly the journal
                // this rescue just saved.
                discardFragmentSession(keepJournal = rescue != null)
                if (rescue != null) {
                    sessionId = null
                    preparer = null
                    sessionBundle = null
                }
                deliver(result)
                accumulatedMs = 0L
                segStartMs = 0L
                state = State.IDLE
                emit(Event.StateChanged(state))
            } else {
                // Pipeline failure (#84): park as ordinary PAUSED — the audio
                // stays buffered (retry re-sends, resume appends), the timer
                // is preserved, and the snapshot is re-written so process
                // death is covered by restore(). The IME stays visible, shows
                // the failure Toast, and offers send/resume plus editable
                // quick settings — as if the send had never happened.
                Log.w(TAG, "pipeline failed; parking PAUSED: ${result.exceptionOrNull()?.message}")
                // Snapshot FIRST (forced — the state is still PROCESSING
                // here): a PAUSED state visible to any observer must imply
                // the snapshot files exist. The old order (state first) was
                // the #117 flake's file-race mechanism.
                snapshot(force = true)
                state = State.PAUSED
                emit(Event.StateChanged(state))
                deliver(result)
            }
        }
    }

    /**
     * #192: what a [cancel] would salvage right now, without consuming it.
     * `null` when the fragments are still in flight (nothing transcribed yet) —
     * an automatic cancel must not run then, because it would delete the only
     * copy of the dictation (the durable journal goes with the session).
     */
    fun salvageableText(): String? = transcriber?.peek()?.text?.takeIf { it.isNotBlank() }

    /**
     * #217: `true` when untranscribed audio exists anywhere in the take — a
     * queued backlog the worker has not journaled yet, a PENDING/failed
     * fragment in the journal, or an un-committed tail after the last cut.
     * The cross-app entry decision reads it (#217): with untranscribed audio
     * the take must be RELEASED (the journal is the recovery contract and the
     * recovery produces the FULL raw text later), never cancelled — a cancel
     * would destroy exactly the half that has no transcript yet.
     */
    fun untranscribedAudioPending(): Boolean {
        if (state == State.IDLE) return false
        if (transcriber?.hasUnprocessed() == true) return true
        val prep = preparer
            // A restored-but-never-prepared take has no cut boundary — its
            // whole spool is untranscribed audio by definition (the probe
            // errs toward RELEASE, the direction that never loses audio).
            ?: return recorder.pcmSize() > 0L
        if (prep.tailBytes() > 0L) return true
        val sid = sessionId ?: return false
        val j = journal ?: return false
        return j.recoverableSessions().any { it.sessionId == sid && it.unfinishedCount > 0 }
    }

    /**
     * #281: [silent] = true suppresses the #113 salvage EVENT (and with it the
     * IME's clipboard copy + `cancelled_dictation_saved` toast) — the flat
     * sub-seven-second discard must not speak. The `stt-text` evidence line
     * stays: what was paid for is still recorded. Every other caller keeps the
     * default `false` (trash button, `onDestroy`, the error paths).
     */
    fun cancel(silent: Boolean = false) {
        transcribeJob?.cancel()
        transcribeJob = null
        // #113 salvage: fragments already uploaded + transcribed are paid-for
        // work — publish them (evidence log + observer event) before the
        // teardown voids the session. In-flight fragments are not counted
        // (their transcripts belong to the discarded audio's tail).
        // #138: salvage fires ONLY when a session actually exists. A cancel
        // on an already-IDLE controller (e.g. the IME's onDestroy teardown
        // after #133 switched the IME away post-success) must stay silent —
        // the transcripts of a SUCCESSFULLY delivered session are consumed
        // in the success path above, and any residual cache here is dropped
        // without the event (duplication beats loss never applies: nothing
        // was lost — the text is already in the field).
        val salvage = state != State.IDLE
        val drained = discardFragmentSession()
        if (salvage) drained?.takeIf { it.text.isNotBlank() }?.let { d ->
            logger?.log(
                "stt-text",
                gson.toJson(
                    mapOf(
                        "outcome" to "cancelled",
                        "chunkCount" to d.chunkCount,
                        "chunkLengths" to d.chunkLengths,
                        "language" to d.language,
                        "textLength" to d.text.length,
                        "text" to d.text
                    )
                )
            )
            // #281: a silent discard must not speak — no clipboard event, no
            // toast; the evidence line above still records what was paid for.
            if (!silent) emit(Event.CancelledWithTranscripts(d.text))
        }
        preparer = null
        sessionId = null
        // #142: the cancelled session is a deliberate discard (#127) — no
        // session.json; the bundle goes so nothing can write into it late.
        sessionBundle = null
        runCatching { recorder.cancel() }
        // #315: the take is discarded — no focus is held past it.
        audioFocus.release()
        // #136: the stop WAV of a failed in-flight attempt is garbage now.
        File(appContext.cacheDir, AudioRecorder.SESSION_WAV_NAME).delete()
        clearSnapshot()
        accumulatedMs = 0L
        segStartMs = 0L
        pendingResult = null
        // #192: the take is gone — so is the app it belonged to.
        clearPauseTarget()
        state = State.IDLE
        emit(Event.StateChanged(state))
        callback = null
    }

    /**
     * #217: ends a PAUSED take WITHOUT destroying anything — the hand-over to
     * the Workbench's recovery (#185). The cross-app entry calls it when the
     * take holds untranscribed audio ([untranscribedAudioPending]): the take
     * is released, its durable journal session SURVIVES as the recovery
     * contract, and the caller starts the fresh recording immediately while a
     * background run transcribes the chain.
     *
     * The flush makes the whole take recoverable:
     *
     * 1. a restored-but-never-resumed take builds its preparer first
     *    ([ensureFragmentPreparer] — the manifest prefix is recovered);
     * 2. `prepareTailSync()` cuts the spool remainder after the last committed
     *    fragment as the final fragment — the recovery can only ever see
     *    journaled fragments, so an un-flushed tail would be lost;
     * 3. every committed fragment WITHOUT a journal record (a queued backlog —
     *    its write-ahead write happens in the worker, which may never run) is
     *    journaled PENDING here, synchronously and race-free: [FragmentJournal]
     *    serializes the file ops, and the `readRecord` guard keeps an existing
     *    DONE record from ever being downgraded.
     *
     * Then the live machinery detaches WITHOUT the journal delete (the #186
     * `keepJournal` pattern — `cancel()` itself is untouched and stays the
     * trash button's destructive path): the controller forgets the session id
     * (the journal belongs to the recovery now; the next session must not
     * reuse or prune it), the snapshot is cleared so the take cannot
     * resurrect, and the state lands in IDLE.
     *
     * Returns the released session id — `null` when nothing was handed over
     * (not PAUSED, or the journal write failed so the audio is NOT secured and
     * the caller keeps the old kept-paused behaviour instead of losing it).
     */
    fun releaseToRecovery(): String? {
        if (state != State.PAUSED) return null
        val journal = journal ?: return null
        val sid = ensureSessionId()
        try {
            ensureFragmentPreparer()
            preparer?.prepareTailSync()
        } catch (t: Throwable) {
            Log.w(TAG, "release: tail flush failed for $sid", t)
        }
        val prep = preparer
        if (prep != null) {
            prep.committedFragments().forEach { c ->
                if (journal.readRecord(sid, c.index) == null) {
                    val record = FragmentJournal.FragmentRecord(
                        index = c.index,
                        createdAtMs = System.currentTimeMillis(),
                        durationMs = AudioDuration.estimateMs(c.file),
                        preRollMs = c.preRoll?.takeIf { it.isFile }?.let { AudioDuration.estimateMs(it) },
                        stitched = c.stitched,
                        seamForced = c.seamForced
                    )
                    if (!journal.writePending(sid, record, c.file)) {
                        Log.w(TAG, "release: journal write failed (fragment ${c.index} of $sid)")
                    }
                }
            }
        }
        // Nothing secured — the recovery contract does not exist, so releasing
        // would be the silent loss #152 forbids. The caller keeps the take.
        if (journal.readRecords(sid).isEmpty()) {
            Log.w(TAG, "release: no journal record survived for $sid — keeping the take")
            return null
        }
        transcriber?.cancel()
        transcriber = null
        preparer = null
        // #142: the evidence bundle belongs to the released take — nothing may
        // write into it late (same rule as cancel's deliberate discard).
        sessionBundle = null
        sessionId = null
        runCatching { recorder.cancel() }
        // #315: the take leaves the controller — release any held focus.
        audioFocus.release()
        File(appContext.cacheDir, AudioRecorder.SESSION_WAV_NAME).delete()
        clearSnapshot()
        accumulatedMs = 0L
        segStartMs = 0L
        pendingResult = null
        clearPauseTarget()
        state = State.IDLE
        emit(Event.StateChanged(state))
        return sid
    }

    /**
     * Discards the recorded audio but keeps the session mode (#86, flush
     * button): RECORDING keeps capturing into a fresh buffer, PAUSED stays
     * paused with an empty buffer and a zeroed timer. Unlike [cancel], the
     * UI callback stays attached and the IME stays open — closing the IME
     * is cancel's job. No-op in IDLE (nothing recorded) and PROCESSING
     * (the upload bytes are already extracted, the pipeline owns them).
     */
    fun flush() {
        if (state != State.RECORDING && state != State.PAUSED) return
        // #198: stop the fragment worker BEFORE the spool is truncated. The
        // old order (truncate, then discard) let a worker read land across the
        // truncation: `copyPcmRange` rejects a range that no longer exists
        // ("PCM range [x, y) beyond buffer (0B)") and that throwable escaped
        // the worker thread into the crash handler, killing the app — and the
        // test fork — mid-take.
        discardFragmentSession()
        recorder.flushBuffer()
        // The fragments encoded so far referenced the discarded audio (#115).
        preparer = null
        if (state == State.RECORDING) startFragmentPreparation(newSession = false)
        clearSnapshot()
        accumulatedMs = 0L
        if (state == State.RECORDING) segStartMs = System.currentTimeMillis()
        emit(Event.StateChanged(state))
    }

    /**
     * #165: true when the live capture is silenced by the platform (denied
     * mic app-op, privacy toggle) — the IME aborts such a take instead of
     * uploading noise. Meaningless unless [State.RECORDING].
     */
    fun isCaptureSilenced(): Boolean = recorder.isClientSilenced()

    /** #165: true while the live capture is actually running (see [AudioRecorder.isCapturing]). */
    fun isCaptureRunning(): Boolean = recorder.isCapturing()

    fun recordedDurationMs(): Long {
        val live = if (state == State.RECORDING) System.currentTimeMillis() - segStartMs else 0L
        return accumulatedMs + live
    }

    /**
     * Persists the live session (raw PCM + recorded duration) to `cacheDir`
     * so a dead process can pick it up via [restore]. Best-effort and
     * synchronous: called with the recorder stopped (pause/teardown), never
     * mid-capture. A failure must never break the in-memory session.
     *
     * `force` (#117 flake instrumentation): the pipeline-failure branch calls
     * this while still in PROCESSING — the snapshot must land BEFORE the
     * PAUSED state becomes externally visible, so every observer that sees
     * PAUSED also sees the snapshot files (the old order — state first,
     * snapshot second — let a fast observer race the write and lose the
     * session on a process death in that window).
     */
    fun snapshot(force: Boolean = false) {
        if (!force && state != State.RECORDING && state != State.PAUSED) return
        try {
            // #136: a pure disk copy — the spool never materializes in RAM,
            // however long the dictation.
            recorder.snapshotToFile(File(appContext.cacheDir, SNAP_PCM))
            writeSnapshotMeta()
            lastSnapshotError = null
        } catch (e: Throwable) {
            // Best-effort: snapshotting must never break the live session.
            // The swallow is VISIBLE (flake instrumentation, #117 watch
            // item): a silently missing `session.meta` cost two debug
            // rounds in the test suite. (#136: the copy is disk-to-disk —
            // the old OOM-on-absurd-buffers failure class is gone.)
            lastSnapshotError = "${e.javaClass.simpleName}: ${e.message}"
            Log.w(TAG, "session snapshot failed (state=$state, sessionId=$sessionId)", e)
        }
    }

    /**
     * #282: the take changes hands — the app it is dictated into becomes
     * `callerPackage`. The Workbench calls this when the IME's workbench
     * button moved a paused take into it: the next bind in OUR app then reads
     * "same target" and resumes the take ([AutoStartPolicy]) instead of
     * salvaging it. Only a PAUSED take can be retargeted (a live or idle
     * session has no parked target), and the write is meta-only: the PCM
     * spool was already copied when the take was paused — a second full copy
     * would be wasted disk I/O, not a stronger snapshot. No state change, no
     * event: nothing but the target moved.
     */
    fun retargetPause(callerPackage: String?) {
        if (state != State.PAUSED) return
        if (callerPackage == null || callerPackage == pausePackage) return
        pausePackage = callerPackage
        // Persist only when a snapshot pair exists: `restore()` consumes the
        // pair, so a take parked from a previous process death has no files
        // to update — a meta without its PCM would be a file restore() can
        // never use. The in-memory target still moves (the next bind reads
        // it) and the next pause writes the full pair again.
        if (File(appContext.cacheDir, SNAP_PCM).exists()) {
            try {
                writeSnapshotMeta()
                lastSnapshotError = null
            } catch (e: Throwable) {
                lastSnapshotError = "${e.javaClass.simpleName}: ${e.message}"
                Log.w(TAG, "pause retarget failed (state=$state, sessionId=$sessionId)", e)
            }
        }
    }

    /**
     * The process-death metadata of the current session ([snapshot] and
     * [retargetPause]): duration, session id, pause target, touched flag.
     * #115: the session id ties the snapshot to its committed fragment dir,
     * so a restored session reuses the already-encoded fragments. #192: the
     * pause target rides along, so an IME that dies mid-pause still knows
     * which app an automatic return continues.
     */
    private fun writeSnapshotMeta() {
        val total = accumulatedMs +
            if (state == State.RECORDING) System.currentTimeMillis() - segStartMs else 0L
        File(appContext.cacheDir, SNAP_META).writeText(
            gson.toJson(
                SessionMeta(
                    durationMs = total,
                    sessionId = sessionId,
                    pausePackage = pausePackage,
                    touched = touched
                )
            )
        )
    }

    /** Last [snapshot] failure cause (#117 flake instrumentation), null when the last snapshot succeeded. */
    @Volatile var lastSnapshotError: String? = null
        private set

    /**
     * Persisted session snapshot metadata (JSON since #115; was a bare
     * duration). #192 adds the pause target package — nullable, so a pre-#192
     * snapshot still parses (and behaves as before).
     */
    private data class SessionMeta(
        val durationMs: Long,
        val sessionId: String?,
        val pausePackage: String? = null,
        /** #233: a bar button saw the take; absent in a pre-#233 snapshot → parsed as `true`. */
        val touched: Boolean? = null
    )

    private fun parseSnapshotMeta(raw: String): SessionMeta? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        return try {
            @Suppress("UNCHECKED_CAST")
            val map = gson.fromJson(text, Map::class.java) as? Map<String, Any>
            if (map != null && map.containsKey("durationMs")) {
                SessionMeta(
                    durationMs = (map["durationMs"] as Double).toLong(),
                    sessionId = map["sessionId"] as String?,
                    pausePackage = map["pausePackage"] as String?,
                    // #233: a pre-#233 snapshot has no touched field — the
                    // take predates the criterion, so it stays securing-worthy.
                    touched = map["touched"] as? Boolean ?: true
                )
            } else {
                // legacy format: bare duration
                text.toLongOrNull()?.let { SessionMeta(it, null) }
            }
        } catch (_: Throwable) {
            text.toLongOrNull()?.let { SessionMeta(it, null) }
        }
    }

    /**
     * Restores a snapshot left by a dead process and parks the session as
     * PAUSED (resume appends to the restored audio, the timer continues from
     * the saved duration). Returns true when a snapshot was consumed; the
     * files are deleted so only the first bind after death restores. Emits
     * `StateChanged(PAUSED)` when a UI is already attached.
     */
    fun restore(): Boolean {
        if (state != State.IDLE) return false
        try {
            val meta = File(appContext.cacheDir, SNAP_META)
            val pcmFile = File(appContext.cacheDir, SNAP_PCM)
            if (!meta.exists() || !pcmFile.exists()) return false
            val parsed = parseSnapshotMeta(meta.readText()) ?: return false
            // #136: the snapshot is adopted as the capture spool (renamed
            // into place) — a restored session lives on disk, not in RAM.
            recorder.restoreFromFile(pcmFile)
            meta.delete()
            pcmFile.delete()
            accumulatedMs = parsed.durationMs.coerceAtLeast(0L)
            segStartMs = 0L
            sessionId = parsed.sessionId
            // #192: the restored pause keeps its target — a take from a dead
            // process still continues in its own app (absent in a pre-#192
            // snapshot: the entry decision then falls back to the last field).
            pausePackage = parsed.pausePackage
            // #233: the touched flag rides along (absent in a pre-#233
            // snapshot → `true`, the take predates the criterion).
            touched = parsed.touched ?: true
            // #142: the restored session gets its manifest — the original
            // bundle died with the process; `startedAt` becomes the restore
            // moment (the original Wall-Clock start is unrecoverable).
            sessionBundle = if (parsed.sessionId != null && audioEvidenceEnabled()) {
                SessionBundle(parsed.sessionId!!).apply { startedAt = System.currentTimeMillis() }
            } else null
            // Fragment state is recovered lazily: the preparer comes alive
            // on resume()/stopAndTranscribe() and picks the manifest up.
            preparer = null
            state = State.PAUSED
            emit(Event.StateChanged(state))
            return true
        } catch (_: Throwable) {
            return false
        }
    }

    private fun clearSnapshot() {
        try {
            File(appContext.cacheDir, SNAP_PCM).delete()
            File(appContext.cacheDir, SNAP_META).delete()
        } catch (_: Throwable) {
        }
    }

    /**
     * Runs the transcription for a stopped session (#116). With the fragment
     * pipeline active, the live worker has already transcribed the committed
     * fragments DURING dictation — only the tail fragment is encoded now
     * (fast even at the 21-s default size) and the ordered transcripts
     * drain. The single
     * full-context LLM pass then runs over the joined raw text (owner
     * decision: the polish always sees the transcript in one piece).
     *
     * Fragment failure semantics: the lowest-order finally-failed fragment
     * fails the session — EXCEPT in raw mode, where the partial joined text
     * is still delivered (the Raw toggle is the user's rescue path when the
     * polish pass fails, and it must not require a clean STT run). Without
     * fragments (compress off, or an empty recording) the legacy batch path
     * applies unchanged.
     */
    private suspend fun runTranscription(sessionWav: File): Result<String> {
        rescuePartial = null
        ensureFragmentPreparer()
        val p = preparer
        val t = transcriber
        if (p != null && t != null) {
            p.stopWorker()
            // A retry re-attempts the finally-failed fragments (#116); the
            // retry attempt sees fresh network conditions.
            t.resetFailures()
            emit(Event.StageChanged(TranscriptionPipeline.TranscriptionStage.CompressingAudio))
            withContext(Dispatchers.IO) { p.prepareTailSync() }
            // #116: no backlog emit here — the per-fragment event fires when
            // the tail's (or the in-flight fragment's) request actually starts.
            val drained = t.drain()
            if (drained.chunkCount > 0) {
                drained.failure?.let { failure ->
                    val failedIndex = drained.failedIndex!! + 1
                    val where = "fragment $failedIndex/${drained.chunkCount}"
                    if (!effectiveRawMode) {
                        // #142: the session failed at STT — record the partial
                        // join as the raw text (the LLM pass never ran)
                        sessionBundle?.recordOutcome(
                            // #146: PipelineOutcome is a top-level class in :core now.
                            PipelineOutcome(rawText = drained.text, rawMode = effectiveRawMode)
                        )
                        // #183: the failure CLASS rides along — the IME turns
                        // AUTH into "token rejected, fix it in Settings" instead
                        // of showing a bare "HTTP 401". #353: the prefix helper
                        // carries EVERY field (incl. atBottomRung) to the IME.
                        return Result.failure(failure.withMessagePrefix("$where: "))
                    }
                    rescuePartial = Event.PartialInfo(
                        failedIndex = failedIndex,
                        chunkCount = drained.chunkCount,
                        failure = failure.failure,
                        message = failure.message
                    )
                    logger?.log(
                        "prepare",
                        gson.toJson(
                            mapOf(
                                "rawRescue" to true,
                                "failed" to where,
                                "failedIndex" to failedIndex,
                                "chunkCount" to drained.chunkCount,
                                "error" to failure.message
                            )
                        )
                    )
                }
                return pipeline.finishTranscription(
                    Result.success(drained.toSttResult())
                ) { stage -> emit(Event.StageChanged(stage)) }
            }
            // empty recording → legacy single-file path below
        }

        val files = prepareAudioFiles(sessionWav)
        return pipeline.transcribe(files) { stage ->
            emit(Event.StageChanged(stage))
        }
    }

    /**
     * #296: the ONE delivery-boundary line wrap. A success text for a caller
     * outside the app's own package is wrapped with `settings.wrapWidthFor`
     * (global width for `null`/unknown callers, per-app override when known);
     * the app's own package stays unwrapped (Workbench fields and own settings
     * text fields). Failure results pass through untouched. Runs BEFORE
     * [recordSessionOutcome], so `session.json.finalText` shows the text
     * actually delivered; the wrapped result then feeds [deliver] unchanged.
     */
    private fun wrapForDelivery(result: Result<String>): Result<String> {
        val text = result.getOrNull() ?: return result
        if (LlmTargetPolicy.forcesRaw(sessionCallerPackage, appContext.packageName)) {
            return result
        }
        val width = settings.wrapWidthFor(sessionCallerPackage)
        return Result.success(LineWrapPolicy.wrap(text, width))
    }

    private fun FragmentTranscriber.Drained.toSttResult() = TranscriptionPipeline.SttResult(
        text = text,
        language = language,
        chunkCount = chunkCount,
        chunkLengths = chunkLengths
    )


    /**
     * Prepares the recording(s) for upload. With `compress_audio` enabled the
     * WAV is transcoded to Ogg/Opus; any transcoder failure falls back to the
     * original WAV so a recording is never lost over transcoding.
     *
     * Chunking (#115, port of aitranscribe's `chunk_audio`): uploads beyond
     * the STT limits (25 MB / 300 s, #120) are split at sample boundaries
     * BEFORE compression — an Ogg is never split (impossible without
     * re-encode), each chunk is compressed (or falls back to WAV)
     * individually.
     * Recordings within both limits keep the legacy single-file names
     * `recording.{wav,ogg}`.
     *
     * **Stage memoization (#115, owner request after the first on-device
     * long dictation):** every prepared upload file is committed under
     * `cacheDir/prepared/<sha256-of-wav>/` with a `manifest.json`. A failed
     * pipeline parks the session as PAUSED (the paused bar) and a retry recomputes
     * only the hash — matching prepared files are REUSED instead of being
     * re-encoded (a 3×400 s Opus transcode costs minutes of CPU; re-doing it
     * on every retry was pure waste). Files are reused only when the PCM is
     * byte-identical (resume appends change the hash → rebuild, which is
     * correct since chunk boundaries shift). The prepared dir is deleted
     * after a successful pipeline run and pruned when a different recording
     * is prepared, so at most one session's uploads ever sit in cacheDir.
     */
    private suspend fun prepareAudioFiles(sessionWav: File): List<File> {
        // Fragment path (#115/#116): the background worker has already encoded
        // 21-s fragments during the dictation — only the trailing partial
        // fragment and the chained-OGG assembly remain, both fast.
        // Reached only for empty recordings now (the live path handles
        // everything else); kept as the legacy safety net.
        ensureFragmentPreparer()
        val p = preparer
        if (p != null) {
            p.stopWorker()
            emit(Event.StageChanged(TranscriptionPipeline.TranscriptionStage.CompressingAudio))
            val files = withContext(Dispatchers.IO) {
                p.prepareTailSync()
                p.assembleChunks()
            }
            if (files.isNotEmpty()) return files
            // empty recording → legacy single-file path below
        }

        // #136: the legacy path below is reached only for EMPTY recordings
        // (the fragment path above handles everything else from disk) — the
        // session WAV is therefore tiny (a bare 44-byte header) and reading
        // it into RAM is safe. The spool file means a non-empty recording
        // never needs this branch.
        val wav = withContext(Dispatchers.IO) { sessionWav.readBytes() }
        val prepared = preparedDirFor(wav)
        if (prepared.reused) {
            Log.i(TAG, "Prepared upload reused from cache: ${prepared.dir.name} (${prepared.manifest.size} files)")
            return prepared.manifest.map { File(prepared.dir, it.name) }
        }

        val chunks = try {
            WavChunker.chunk(wav, chunkMaxBytes, chunkMaxSeconds)
        } catch (e: Exception) {
            Log.w(TAG, "Chunk planning failed; using the full recording for upload", e)
            listOf(wav)
        }

        if (chunks.size <= 1) {
            val file = prepareSingleAudioFile(wav, prepared.dir)
            prepared.writeManifest(listOf(file))
            return listOf(file)
        }

        Log.w(
            TAG,
            "Recording exceeds upload limits, splitting into ${chunks.size} chunks " +
                "(largest ${chunks.maxOf { it.size } / 1024} kB)"
        )
        if (settings.compressAudio) {
            emit(Event.StageChanged(TranscriptionPipeline.TranscriptionStage.CompressingAudio))
        }
        val files = mutableListOf<File>()
        chunks.forEachIndexed { index, chunkWav ->
            files.add(prepareChunkFile(chunkWav, index, chunks.size, prepared.dir))
        }
        prepared.writeManifest(files)
        return files
    }

    private suspend fun prepareChunkFile(chunkWav: ByteArray, index: Int, total: Int, dir: File): File {
        val target = File(dir, "recording_%d.%s".format(index + 1, if (settings.compressAudio) "ogg" else "wav"))
        if (!settings.compressAudio) {
            return target.apply { writeBytes(chunkWav) }
        }
        return withContext(Dispatchers.IO) {
            try {
                val ogg = transcoder.transcode(chunkWav, target)
                Log.i(TAG, "Chunk %d/%d compressed: wav=%dB ogg=%dB".format(index + 1, total, chunkWav.size, ogg.length()))
                ogg
            } catch (e: Exception) {
                Log.w(TAG, "Chunk %d/%d Opus transcoding failed, falling back to WAV".format(index + 1, total), e)
                File(dir, "recording_%d.wav".format(index + 1)).apply { writeBytes(chunkWav) }
            }
        }
    }

    private suspend fun prepareSingleAudioFile(wav: ByteArray, dir: File): File {
        if (!settings.compressAudio) return writeWavFile(wav, dir)
        emit(Event.StageChanged(TranscriptionPipeline.TranscriptionStage.CompressingAudio))
        return try {
            withContext(Dispatchers.IO) {
                val ogg = transcoder.transcode(wav, File(dir, "recording.ogg"))
                Log.i(TAG, "Audio compressed: wav=${wav.size}B ogg=${ogg.length()}B")
                ogg
            }
        } catch (e: Exception) {
            Log.w(TAG, "Opus transcoding failed, falling back to WAV", e)
            writeWavFile(wav, dir)
        }
    }

    private fun writeWavFile(wav: ByteArray, dir: File): File =
        File(dir, "recording.wav").apply { writeBytes(wav) }

    /** Upload manifest entry: file name + size, validated against disk on reuse. */
    private data class ManifestEntry(val name: String, val bytes: Long)

    /**
     * Gson shape of `prepared/<hash>/manifest.json` —
     * `{"files":[{"name":…,"bytes":…}]}`. Both fields are nullable ON PURPOSE:
     * a truncated or foreign manifest must make the whole entry list unusable
     * (the caller rebuilds the dir), never produce a half-valid entry whose
     * missing size a later length comparison would silently trust.
     *
     * Typed instead of `Map<String, Any>` so nothing has to be cast — the old
     * `bytes as Double` also pinned the JSON number to Gson's Map decoding.
     */
    private class ManifestJson(val files: List<Entry>? = null) {
        class Entry(val name: String? = null, val bytes: Long? = null)
    }

    /** A committed preparation: its directory, the upload manifest, and whether it was reused. */
    private class Prepared(
        val dir: File,
        val manifest: List<ManifestEntry>,
        val reused: Boolean
    ) {
        fun writeManifest(files: List<File>) {
            try {
                val json = ManifestJson(files.map { ManifestJson.Entry(it.name, it.length()) })
                File(dir, MANIFEST).writeText(com.google.gson.Gson().toJson(json))
            } catch (_: Throwable) {
            }
        }

        companion object {
            const val MANIFEST = "manifest.json"
        }
    }

    /**
     * Returns the prepared dir for `wav`: reused (manifest valid, all files
     * present with the recorded sizes) when the PCM is byte-identical to a
     * previous preparation, freshly created (previous dirs pruned) otherwise.
     */
    private fun preparedDirFor(wav: ByteArray): Prepared {
        val key = try {
            sha256Hex(wav).substring(0, 16)
        } catch (_: Throwable) {
            "fallback${System.currentTimeMillis()}"
        }
        val root = File(appContext.cacheDir, PREPARED_DIR)
        val dir = File(root, key)
        if (dir.isDirectory) {
            val entries = readManifest(dir)
            if (entries != null && entries.all { File(dir, it.name).let { f -> f.exists() && f.length() == it.bytes } }) {
                return Prepared(dir, entries, reused = true)
            }
            // stale or broken: rebuild in place
            dir.deleteRecursively()
        } else {
            // bound the cache to one session: prune other recordings' dirs
            root.listFiles()?.forEach { if (it.name != key) it.deleteRecursively() }
        }
        dir.mkdirs()
        return Prepared(dir, emptyList(), reused = false)
    }

    /**
     * Reads a prepared-upload manifest; `null` when it is missing, unreadable
     * or not trustworthy (the caller then rebuilds the dir). A single
     * incomplete entry invalidates the whole list — a manifest is our own
     * file, so a missing field means it was truncated.
     */
    private fun readManifest(dir: File): List<ManifestEntry>? = try {
        val raw = File(dir, Prepared.MANIFEST).readText()
        com.google.gson.Gson().fromJson(raw, ManifestJson::class.java)?.files?.map { entry ->
            ManifestEntry(checkNotNull(entry.name), checkNotNull(entry.bytes))
        }
    } catch (_: Throwable) {
        null
    }

    private fun sha256Hex(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /**
     * #142: records the session outcome into the forensic manifest — the
     * provider configuration (the state the session ran with), the raw
     * full text (from the pipeline outcome; the partial join when the STT
     * failed before the LLM pass), the final delivered text, the delivery
     * kind (`inserted` | `error`) and the Wall-Clock delivery time. Called
     * on the success AND the failure path; a later retry overwrites.
     */
    private fun recordSessionOutcome(result: Result<String>) {
        val bundle = sessionBundle ?: return
        val now = System.currentTimeMillis()
        bundle.endedAt = now
        val outcome = bundle.pipelineOutcome
        bundle.result = SessionBundle.ResultRecord(
            rawFullText = outcome?.rawText,
            finalText = result.getOrNull(),
            deliveredAt = now,
            deliveryKind = if (result.isSuccess) "inserted" else "error",
            error = result.exceptionOrNull()?.message
        )
        bundle.provider = SessionBundle.ProviderInfo(
            sttBaseUrl = settings.sttProvider?.baseUrl,
            sttModel = settings.sttProvider?.model,
            llmBaseUrl = settings.llmProvider?.baseUrl,
            llmModel = settings.llmProvider?.model,
            rawMode = effectiveRawMode,
            compressAudio = settings.compressAudio
        )
    }

    /**
     * #142: writes the forensic manifest as `session.json` into the
     * session's evidence dir (uploads/ is retained per-fragment by the
     * transcriber as it works). Best-effort — evidence retention can never
     * fail a session. A retention turn-OFF mid-session skips the write
     * (deliberate discard).
     */
    private suspend fun finalizeSessionEvidence() {
        val store = audioEvidenceStore ?: return
        val sid = sessionId ?: return
        val bundle = sessionBundle ?: return
        if (!audioEvidenceEnabled()) return
        try {
            val bytes = bundle.write().toByteArray(Charsets.UTF_8)
            withContext(Dispatchers.IO) {
                if (!store.retainBytes(sid, SessionBundle.FILE_NAME, bytes)) {
                    Log.w(TAG, "audio evidence: session.json write failed for $sid")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "audio evidence: session manifest write failed for $sid", e)
        }
    }

    /** Deletes the prepared-upload dirs after a successful pipeline run. */
    private fun clearPrepared() {
        try {
            File(appContext.cacheDir, PREPARED_DIR).deleteRecursively()
            File(appContext.cacheDir, FRAGMENTS_DIR).deleteRecursively()
        } catch (_: Throwable) {
        }
    }

    /**
     * Delivers a finished pipeline result to whichever consumer is attached
     * (#82). Both the primary (IME) callback and any secondary observers get
     * the live `Completed` event; only when nobody is listening is the result
     * held in [pendingResult] for the next primary [attach] (rotation, #83).
     * A raw-mode rescue partial (see [PartialInfo]) is carried on the event so
     * the observer can apply a delivery policy instead of committing it
     * blindly (#118).
     *
     * A secondary-only consumer — the bound `RecognitionService` — must be
     * served here too: otherwise its session falls through to
     * `StateChanged(IDLE)` and is reported to the caller as `ERROR_CLIENT`
     * even though the pipeline produced a good result.
     */
    private fun deliver(result: Result<String>) {
        // Consume-once: the rescue detail belongs to this delivery only.
        val partial = rescuePartial.also { rescuePartial = null }
        val completed = Event.Completed(result, partial = partial)
        if (callback != null || secondaryListeners.isNotEmpty()) {
            emit(completed)
        } else {
            pendingResult = completed
        }
    }

    private fun emit(event: Event) {
        val cb = callback
        // Snapshot: a listener removed between post and delivery must not
        // fire — re-read inside the posted block too.
        if (cb == null && secondaryListeners.isEmpty()) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cb?.invoke(event)
            secondaryListeners.toList().forEach { it.invoke(event) }
        } else {
            val posted = mainHandler.post {
                cb?.invoke(event)
                secondaryListeners.toList().forEach { it.invoke(event) }
            }
            // Flake instrumentation (#117 watch item): a rejected post
            // silently DROPS the event — the missing-`Completed` flake shape.
            // Never fatal (best-effort delivery), but never invisible either.
            if (!posted) {
                Log.w(TAG, "event dropped: main looper rejected the post ($event)")
            }
        }
    }

    companion object {
        private const val TAG = "VoiceSessionController"
        private const val SNAP_PCM = "session.pcm"
        private const val SNAP_META = "session.meta"
        private const val PREPARED_DIR = "prepared"
        private const val FRAGMENTS_DIR = "fragments"
        /** #136: the capture spool — PCM never accumulates in RAM. */
        private const val CAPTURE_SPOOL = "recording.pcm"
    }
}

/**
 * #132: session IDs carry a LOCAL-time prefix (`20261012-1415-abcd1234`)
 * so a retained audio-evidence dir (`files/audio/<sessionId>/`, #127) is
 * recognisable by dictation date/time at a glance — the owner analyses
 * retained evidence days later and remembers when he dictated, not the
 * UUID. The 8-hex UUID suffix keeps uniqueness within the same minute
 * and keeps every existing consumer (dir names, logs, pull tooling)
 * working: the id is still one path/JSON-safe token. Top-level + internal
 * so the format is unit-testable without driving a full session.
 */
internal fun newSessionId(now: Date = Date()): String {
    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(now)
    return "$stamp-${UUID.randomUUID().toString().substringBefore('-')}"
}
