package com.georgernstgraf.polishedrecognition

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import com.georgernstgraf.polishedrecognition.api.OpenAiChatApiService
import com.georgernstgraf.polishedrecognition.api.OpenAiSttApiService
import com.georgernstgraf.polishedrecognition.config.ProviderPresetLoader
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttFragmentSizer
import com.georgernstgraf.polishedrecognition.dictation.Dictation
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.dictation.WorkbenchFifoEnforcer
import com.georgernstgraf.polishedrecognition.network.AndroidNetworkStatus
import com.georgernstgraf.polishedrecognition.network.AndroidReconnectMonitor
import com.georgernstgraf.polishedrecognition.network.LocalNetworkGate
import com.georgernstgraf.polishedrecognition.network.LocalNetworkPermission
import com.georgernstgraf.polishedrecognition.network.NetworkGate
import com.georgernstgraf.polishedrecognition.network.NetworkStatus
import com.georgernstgraf.polishedrecognition.network.ReconnectMonitor
import com.georgernstgraf.polishedrecognition.pipeline.PromptStore
import com.georgernstgraf.polishedrecognition.pipeline.AudioEvidenceStore
import com.georgernstgraf.polishedrecognition.pipeline.ChunkYieldGate
import com.georgernstgraf.polishedrecognition.pipeline.CoreLog
import com.georgernstgraf.polishedrecognition.pipeline.CoreOs
import com.georgernstgraf.polishedrecognition.pipeline.FileTranscriptionCoordinator
import com.georgernstgraf.polishedrecognition.audio.PickedAudioSource
import com.georgernstgraf.polishedrecognition.pipeline.EndpointTestRunner
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.JournalReplay
import com.georgernstgraf.polishedrecognition.api.OpenCodeSessionInterceptor
import com.georgernstgraf.polishedrecognition.pipeline.ResponseLoggerInterceptor
import com.georgernstgraf.polishedrecognition.pipeline.RotatingJsonLogger
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOrchestrator
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestRunner
import com.georgernstgraf.polishedrecognition.pipeline.TranscriptionPipeline
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.recovery.LivePathGate
import com.georgernstgraf.polishedrecognition.recovery.RecoveryCoordinator
import com.georgernstgraf.polishedrecognition.recovery.RecoveryPacing
import com.georgernstgraf.polishedrecognition.ui.CrashDialogActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

open class PolishedRecognitionApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // #146: :core no longer imports android.util.Log directly — route its
        // output through the same android.util.Log (identical tags/priorities)
        // so behavior is unchanged. Must happen before any pipeline code logs.
        CoreLog.install(object : CoreLog.Backend {
            override fun d(tag: String, message: String) {
                Log.d(tag, message)
            }

            override fun i(tag: String, message: String) {
                Log.i(tag, message)
            }

            override fun w(tag: String, message: String) {
                Log.w(tag, message)
            }

            override fun e(tag: String, message: String, throwable: Throwable?) {
                if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
            }
        })
        // #146: :core worker threads get their os-level priority through the
        // CoreOs hook — same call FragmentPreparer made inline before the move.
        CoreOs.install(object : CoreOs.Backend {
            override fun setThreadPriority(priority: Int) {
                android.os.Process.setThreadPriority(priority)
            }
        })
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        val crashHandler = object : Thread.UncaughtExceptionHandler {
            override fun uncaughtException(thread: Thread, throwable: Throwable) {
                val type = throwable.javaClass.name
                val message = throwable.message ?: ""
                val stackTrace = StringWriter().let { sw ->
                    throwable.printStackTrace(PrintWriter(sw))
                    sw.toString()
                }
                // #198: report it in logcat before the process dies. The
                // dialog activity told the USER, but nothing reached logcat —
                // and in the unit-test JVM an uncaught background throwable
                // killed the whole fork with exit value 2 leaving no trace at
                // all, which is what made #198 unreadable for so long.
                Log.e(TAG, "uncaught in ${thread.name}: $type — the app is ending", throwable)

                Intent(this@PolishedRecognitionApp, CrashDialogActivity::class.java).apply {
                    putExtra(CrashDialogActivity.EXTRA_EXCEPTION_TYPE, type)
                    putExtra(CrashDialogActivity.EXTRA_EXCEPTION_MESSAGE, message)
                    putExtra(CrashDialogActivity.EXTRA_STACK_TRACE, stackTrace)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }.also { startActivity(it) }

                // #194: chain onto the handler that was installed before ours
                // (the platform's own in a plain install) so a crash reporter
                // registered earlier still sees the throwable — but never onto
                // ourselves, should onCreate ever install this handler twice.
                if (previousHandler != null && previousHandler !== this) {
                    previousHandler.uncaughtException(thread, throwable)
                }

                Process.killProcess(Process.myPid())
                System.exit(2)
            }
        }
        Thread.setDefaultUncaughtExceptionHandler(crashHandler)
        // #142: time-based evidence eviction at startup — a retention-horizon
        // change takes effect even when no dictation follows. Best-effort and
        // off the main thread (deleteRecursively on old bundles may take a
        // moment); failures are silent by store contract.
        // #182: the fragment journal prunes its SIZE cap here too (no age rule
        // — unfinished dictations are never aged away).
        Thread {
            try {
                audioEvidenceStore.evict()
            } catch (_: Throwable) {
            }
            try {
                fragmentJournal.prune()
            } catch (_: Throwable) {
            }
        }.apply {
            name = STARTUP_MAINTENANCE_THREAD_NAME
            priority = Thread.MIN_PRIORITY
            start()
        }
        // #375: the event-driven healer — no recovery runs on process start
        // any more; the FIRST Activity that starts is the foreground wake-up
        // (IME use, a reconnect and a clean live delivery wake the same
        // entry point).
        registerActivityLifecycleCallbacks(foregroundCallbacks)
    }

    /** #375: how many Activities are between onStart and onStop (foreground count). */
    private var startedActivities = 0

    /**
     * #375: the foreground wake-up — a 0 → 1 transition of the started-Activity
     * count. A second Activity in the same foreground (a Settings detour, a
     * dialog) does not fire; after all Activities stopped the next start
     * does.
     */
    private val foregroundCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            startedActivities++
            if (startedActivities == 1) wakeRecovery("foreground")
        }

        override fun onActivityStopped(activity: Activity) {
            if (startedActivities > 0) startedActivities--
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    /**
     * #246: is Android 17's `ACCESS_LOCAL_NETWORK` granted? Only ever
     * consulted from API 37 on — below it the permission does not exist, so
     * asking would report "denied" for a gate that never applies (the #245
     * InlinedApi lesson, inverted). The string literal lives in
     * [LocalNetworkPermission].
     */
    private fun hasLocalNetworkPermission(): Boolean =
        Build.VERSION.SDK_INT >= 37 &&
            checkSelfPermission(LocalNetworkPermission.ACCESS_LOCAL_NETWORK) ==
            PackageManager.PERMISSION_GRANTED

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * #375: the ONE wake-up entry point of the healer. Every trigger calls
     * this — app foreground entry, the IME (bind, recording start, a released
     * take), the Workbench's reconnect and rescan, a clean live delivery —
     * and production code never calls [RecoveryCoordinator.startAuto]
     * directly. Reads the journal off the main thread on [appScope], passes
     * the list to the coordinator (which filters, orders and paces) and logs
     * one line. Cheap when nothing is recoverable: an empty journal directory
     * is one `listFiles` and the coordinator refuses to start.
     *
     * `internal open` is the TEST SEAM (#276/#375): the Robolectric suite's
     * [TestPolishedRecognitionApp] overrides it, records the trigger and with
     * its default suppression calls no super — a seeded session never starts
     * a coordinator run and never writes the journal.
     */
    internal open fun wakeRecovery(trigger: String) {
        appScope.launch {
            val coordinator = recoveryCoordinator
            if (coordinator.isRunning()) {
                // #375 fix round 1: log the TRUTH of the in-flight run (its
                // start instant) — the old hardcoded `candidates=0` / `started=false`
                // printed a lie and cost a full mis-debugging round on the
                // owner's device. A run older than ten minutes gets a wedge
                // warning (the wedge signal: a controller parked in PROCESSING).
                val since = coordinator.runStartedAtMs
                Log.i(TAG, "recovery wake trigger=$trigger skipped: run in flight since=$since")
                if (since != null) {
                    val ageMs = System.currentTimeMillis() - since
                    if (ageMs > WEDGE_HINT_AFTER_MS) {
                        Log.w(
                            TAG,
                            "recovery wake trigger=$trigger: run in flight for ${ageMs / 1_000}s — possible wedge"
                        )
                    }
                }
                return@launch
            }
            val recoverable = fragmentJournal.recoverableSessions()
            val candidates = recoverable.count { coordinator.shouldAutoRecover(it) }
            val started = coordinator.startAuto(recoverable)
            Log.i(TAG, "recovery wake trigger=$trigger candidates=$candidates started=$started")
        }
    }

    /**
     * #360: the ONE log folder path (`<externalFilesDir>/logs`), shared by
     * [jsonLogger] and the Debugging log reader (`LogTimeline`). Side-effect
     * free: no `mkdirs`, the folder is created only by the logger, never by a
     * reader.
     */
    val logDir: File by lazy { File(getExternalFilesDir(null) ?: filesDir, "logs") }

    /**
     * #132: the per-stream log history — since #142 a SINGLE unified depth
     * for every build type (the streams are live debugging only; the
     * forensic record lives in `session.json` per session).
     */
    val jsonLogger by lazy {
        RotatingJsonLogger(logDir, maxCount = BuildConfig.LOG_ROTATION_DEPTH)
    }

    val okHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(ResponseLoggerInterceptor(jsonLogger))
            // Read/write 600 s = OpenAI-SDK parity with aitranscribe (#115):
            // a CPU-only LAN Whisper server can need several minutes per
            // 10-min chunk; the old 120 s read timeout aborted the call and
            // parked the session as PAUSED while the server was still working.
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(600, TimeUnit.SECONDS)
            .writeTimeout(600, TimeUnit.SECONDS)
            .build()
    }

    val settingsStore by lazy {
        SettingsStore(this, evidenceRetentionDefaultSeconds = BuildConfig.AUDIO_EVIDENCE_RETENTION_DEFAULT_SECONDS)
    }

    /**
     * #153: the chat client derives from [okHttpClient] with the OpenCode
     * session header — OpenCode Go answers HTTP 400 without it (device
     * finding 2026-11-26). Only [getChatApi] uses this client; the STT path
     * and every other host stay untouched.
     */
    private val chatOkHttpClient by lazy {
        okHttpClient.newBuilder()
            .addInterceptor(OpenCodeSessionInterceptor(settingsStore.opencodeSessionId))
            .build()
    }
    val promptStore by lazy { PromptStore(this) }
    val providerPresetLoader by lazy { ProviderPresetLoader(this) }

    /**
     * #186: the app's ONE answer to "is there a usable network?". A plain read
     * of `ConnectivityManager` (VALIDATED, not merely connected) — no
     * registration, no listener, so asking it per fragment costs nothing.
     * Everything that issues a request reads it through [NetworkGate]. #343:
     * an active VPN network needs a validated non-VPN underlay, so a stale
     * always-on VPN in airplane mode reads as offline.
     */
    val networkStatus: NetworkStatus by lazy {
        AndroidNetworkStatus(getSystemService(ConnectivityManager::class.java))
    }

    /**
     * #186: the foreground-only reconnect trigger. Owned by
     * [ui.WorkbenchActivity] (started in `onResume`, stopped in `onPause`) —
     * deliberately not a service and not a background upload: a dictation
     * recorded offline transcribes when the user is back in the Workbench.
     */
    val reconnectMonitor: ReconnectMonitor by lazy {
        AndroidReconnectMonitor(getSystemService(ConnectivityManager::class.java), networkStatus)
    }

    /**
     * #127/#142: per-session audio-evidence retention
     * (`files/audio/<sessionId>/`, next to `logs/` — the adb-readable root
     * on release devices). The forensic bundle is `uploads/` + `session.json`
     * (#142); the retention horizon is a USER setting (the 0→50-years log
     * slider, default `BuildConfig.AUDIO_EVIDENCE_RETENTION_DEFAULT_SECONDS`:
     * 0 in release — privacy —, 30 days in debug). Age-based eviction
     * + the invisible storage safety valve live in the store.
     */
    val audioEvidenceStore by lazy {
        AudioEvidenceStore(
            File(getExternalFilesDir(null) ?: filesDir, "audio"),
            // #142: the retention horizon is a USER setting (SettingsStore),
            // read live so a slider change takes effect immediately; the
            // storage safety valve is a constant, invisible to the user.
            retentionSeconds = { settingsStore.evidenceRetentionSeconds }
        )
    }

    /**
     * #182: the durable fragment journal (`filesDir/journal/<sessionId>/`) —
     * write-ahead audio + transcript per fragment, independent of the evidence
     * retention (#127/#142) and outside `cacheDir`, which the OS may clear at
     * any time. It holds private audio AND text, so BOTH backup rule files
     * exclude the directory (`BackupRulesTest` pins it). Bounded by a size cap
     * only, never by age — an unfinished dictation is never aged away.
     */
    val fragmentJournal by lazy {
        FragmentJournal(File(filesDir, FragmentJournal.DIR_NAME))
    }

    /**
     * #246: the Android-17 local-network gate. Both the STT runner and the
     * polish call — and since #357 the endpoint test — share this ONE lambda:
     * a LAN target without the grant is blocked (fail-open everywhere else —
     * public and loopback targets are never affected, and below API 37 the
     * permission does not exist).
     */
    private val canReach: (String) -> Boolean = { baseUrl ->
        !LocalNetworkGate.blocked(
            LocalNetworkGate.hostOf(baseUrl),
            hasLocalNetworkPermission()
        )
    }

    /**
     * #337: the endpoint-aware online gate — ONE lambda for the pipeline, the
     * runner and (since #357) the endpoint test. Public targets need a
     * validated network; loopback and LAN targets pass without one (owner
     * decision Q1). #343: networkStatus.isValidated() itself requires a
     * validated non-VPN underlay under an active VPN network, so a stale
     * always-on VPN in airplane mode reads as offline here too.
     */
    private val isOnline: (String) -> Boolean = { baseUrl ->
        NetworkGate.shouldAttempt(
            online = networkStatus.isValidated(),
            host = LocalNetworkGate.hostOf(baseUrl)
        )
    }

    val transcriptionPipeline by lazy {
        TranscriptionPipeline(
            getSttApi = { baseUrl -> getSttApi(baseUrl) },
            getChatApi = { baseUrl -> getChatApi(baseUrl) },
            promptStore = promptStore,
            settingsStore = settingsStore,
            logger = jsonLogger,
            // #186: the polish call is a request too — offline it must not go
            // out, and the raw text is what the session keeps. #337: the gate
            // is endpoint-aware, so a loopback/LAN LLM endpoint still works.
            isOnline = isOnline,
            // #246: the polish call may target a LAN LLM endpoint as well.
            canReach = canReach,
            sttRunner = SttRequestRunner(
                getSttApi = { baseUrl -> getSttApi(baseUrl) },
                logger = jsonLogger,
                // #186: the gate every fragment, retry and recovery re-run
                // reads. This ONE runner is shared by the live path, the
                // journal replay and the legacy chunk path, so one wiring
                // covers all three. #337: endpoint-aware (loopback/LAN pass).
                isOnline = isOnline,
                // #246: Android 17's ACCESS_LOCAL_NETWORK gate.
                canReach = canReach,
                // #350: learned STT ladder knowledge (format and prompt
                // refusal), persisted app-local across restarts and reset when
                // the model list for an endpoint is fetched again. The ONE
                // wiring point: FragmentTranscriber and JournalReplay default
                // to this runner's instance.
                ladderKnowledge = settingsStore,
                // Per-provider latency profile feed (#116 Phase 2): every
                // successful evidenced request is a (S, t) sample. The
                // runner invokes this only on success with duration parsed.
                onCompletion = { completion ->
                    val durationMs = completion.durationMs
                    if (durationMs != null) {
                        runCatching {
                            settingsStore.recordSttSample(
                                baseUrl = completion.config.baseUrl,
                                model = completion.config.model,
                                mediaType = completion.mediaType,
                                durationMs = durationMs,
                                elapsedMs = completion.elapsedMs
                            )
                        }.onFailure {
                            android.util.Log.w("PolishedRecognitionApp", "stt sample recording failed", it)
                        }
                    }
                }
            )
        )
    }

    /**
     * #357: the endpoint test orchestrator of #354, wired with the app's own
     * STT client, the shared learned-shape store and the SAME online/local
     * network gates as the dictation path.
     */
    val endpointTestOrchestrator by lazy {
        SttEndpointTestOrchestrator(
            getSttApi = { baseUrl -> getSttApi(baseUrl) },
            ladderKnowledge = settingsStore,
            isOnline = isOnline,
            canReach = canReach
        )
    }

    /** #357: app-side probe materialisation around [endpointTestOrchestrator]. */
    val endpointTestRunner by lazy {
        EndpointTestRunner(endpointTestOrchestrator, cacheDir)
    }

    val voiceSessionController by lazy {
        val fragmentSizer = SttFragmentSizer(settingsStore)
        VoiceSessionController(this, transcriptionPipeline, settingsStore, logger = jsonLogger,
            // #124: the slice + search-window percentage resolved per session
            // (manual override → auto model → bootstrap defaults).
            sliceSizeProvider = { fragmentSizer.sliceSeconds() },
            searchPercentProvider = { fragmentSizer.searchPercent() },
            // #127: audio-evidence retention (Settings toggle; the default
            // comes from BuildConfig.AUDIO_EVIDENCE_DEFAULT — OFF in
            // release, ON in debug).
            audioEvidenceStore = audioEvidenceStore,
            audioEvidenceEnabled = { settingsStore.audioEvidence },
            // #182: the durable journal — always on, never gated by a setting.
            journal = fragmentJournal)
    }

    /**
     * #185: the recovery re-run over the durable journal. Shares the STT
     * runner with the live path, uses the CURRENT provider config (never a
     * historical one) and pauses at fragment boundaries while a dictation is
     * recording or processing — a recovery must never compete with the
     * latency-critical live path. Since #375 fix round 1 the yield gate has a
     * 30-s deadline ([LivePathGate]): a live path parked in PROCESSING turns
     * the attempt into a blocked replay failure instead of wedging the healer.
     */
    val journalReplay by lazy {
        JournalReplay(
            journal = fragmentJournal,
            runner = transcriptionPipeline.sttRequestRunner,
            configProvider = { settingsStore.sttProvider },
            // #375 fix round 1: the yield gate has a 30-s deadline — a live
            // path parked in PROCESSING must never wedge the healer for the
            // rest of the process (the owner's device). On the deadline the
            // gate throws; JournalReplay maps it to a blocked replay failure.
            beforeFragment = {
                LivePathGate(state = { voiceSessionController.state }).await()
            }
        )
    }

    /**
     * #217: the ONE Workbench store — the recovery coordinator and the IME's
     * cross-app raw-text salvage (#217) share it. The store is stateless
     * beyond its `filesDir` FIFO (every call re-reads), but one instance keeps
     * the `@Synchronized` discipline single.
     */
    val dictationStore by lazy {
        DictationStore(this, fifoSize = { settingsStore.workbenchFifoSize })
    }

    /**
     * #375: the process-wide healer pacing — at most one FAILED real network
     * request per 60 s, shared by every wake-up trigger. One instance for the
     * process, exactly like the coordinator.
     */
    val recoveryPacing = RecoveryPacing()

    /**
     * #375: the Workbench's ring cap over stored dictations only (owner
     * override of Q2, fix round 1: unhealed leftovers never enter the cap).
     */
    val workbenchFifo by lazy {
        WorkbenchFifoEnforcer(
            store = dictationStore,
            cap = { settingsStore.workbenchFifoSize }
        )
    }

    /**
     * #375: the ONE dictation write of the app — the ring cap runs around it:
     * `enforce(1)` BEFORE the append (leaving room for it), the append with
     * `prune = false` (one rule at a time), `enforce(0)` after. Since fix
     * round 1 the cap covers stored dictations only.
     */
    fun storeDictation(raw: String): Dictation {
        workbenchFifo.enforce(1)
        val created = dictationStore.append(raw, prune = false)
        workbenchFifo.enforce(0)
        return created
    }

    /** #375: [storeDictation] plus the #341 read-back — `null` when it did not land. */
    fun storeDictationVerified(raw: String): Dictation? {
        val created = storeDictation(raw)
        return created.takeIf { dictationStore.loadAll().any { it.id == created.id } }
    }

    /** #185: owns the automatic re-runs of leftover sessions (#375: the only path). */
    val recoveryCoordinator by lazy {
        RecoveryCoordinator(
            journal = fragmentJournal,
            replay = journalReplay,
            pipeline = transcriptionPipeline,
            dictationStore = dictationStore,
            controller = { voiceSessionController },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            pacing = recoveryPacing,
            storeDictation = { text -> storeDictationVerified(text) }
        )
    }

    /**
     * #370: the app-scoped audio-file transcription job of the Workbench ＋
     * long-press — survives rotation and Back, not process death (no
     * foreground service). Yields to a live dictation or a recovery run at
     * every chunk boundary through [ChunkYieldGate].
     */
    val fileTranscriptionCoordinator by lazy {
        FileTranscriptionCoordinator(
            settingsStore = settingsStore,
            dictationStore = dictationStore,
            pipeline = transcriptionPipeline,
            pickedAudio = PickedAudioSource(this),
            context = this,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            beforeChunk = {
                ChunkYieldGate(
                    controller = { voiceSessionController },
                    recoveryRunning = { recoveryCoordinator.isRunning() }
                ).await()
            },
            // #375: the background append runs the ring cap too (dictations only since fix round 1).
            storeDictation = { text -> storeDictationVerified(text) }
        )
    }

    /**
     * Last IME rotation signal, monotonic uptime ms written by
     * `PolishedVoiceInputIME.onConfigurationChanged` and judged by
     * `RotationGate`. App-scoped so it survives IME service recreation on
     * rotation (#83 follow-up) — the old instance-flag never reached the new
     * instance on ROMs that destroy the service (Oplus), wiping the session
     * on every rotation.
     */
    @Volatile
    var imeConfigChangeMs: Long = 0L

    /**
     * Last field served by the voice IME (`packageName` + `fieldId`), judged
     * by `RotationGate` together with [imeConfigChangeMs]. A client-app
     * recreation on rotation keeps both, so the same field is recognized
     * even when Oplus rebinds input with `restarting=false`.
     */
    @Volatile
    var imeLastField: com.georgernstgraf.polishedrecognition.service.RotationGate.FieldId? = null

    /**
     * #284: uptime ms of the last Back out of the Workbench, or `0` when no
     * exit is pending. Armed by `WorkbenchActivity.onBackPressed`, consumed by
     * the NEXT IME bind (`AutoStartPolicy.workbenchExitFresh` decides whether
     * it is still within the window, then the bind clears it), and a stale
     * mark self-cleans through that same window. App-scoped for the same
     * reason as [imeConfigChangeMs]: the IME service instance can die between
     * the Workbench and the destination app (Oplus), and an instance flag
     * would never reach the instance that sees the destination's bind.
     */
    @Volatile
    var workbenchExitMs: Long = 0L

    /**
     * The field the current dictation was SENT from (#118), captured by
     * `PolishedVoiceInputIME` at send time. The insertion breadcrumb compares
     * it against the field at delivery: a pendingResult re-delivery across a
     * rotation that lands in a *changed* field is the prime suspect for
     * "text appeared on rotate". App-scoped so it survives IME recreation.
     */
    @Volatile
    var imeSessionField: com.georgernstgraf.polishedrecognition.service.RotationGate.FieldId? = null

    private val sttApiCache = ConcurrentHashMap<String, OpenAiSttApiService>()
    private val chatApiCache = ConcurrentHashMap<String, OpenAiChatApiService>()

    fun getSttApi(baseUrl: String): OpenAiSttApiService {
        // #215 (F3): normalized endpoint = cache key AND Retrofit baseUrl
        // (always exactly one trailing slash; invalid URLs still rejected).
        val url = SettingsStore.normalizeBaseUrl(baseUrl)
        return sttApiCache.getOrPut(url) {
            Retrofit.Builder()
                .baseUrl(url)
                .client(okHttpClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(OpenAiSttApiService::class.java)
        }
    }

    /**
     * #278: the token probe's client — the CHAT client (it carries the
     * OpenCode session header, which the Go endpoint refuses to answer
     * without, #153) with the short probe timeouts instead of the 600-s
     * dictation ones. `chatOkHttpClient` stays private, so the long timeouts
     * never leak into the probe and the probe's short ones never into a
     * dictation.
     */
    fun tokenProbeClient(): OkHttpClient = chatOkHttpClient.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    fun getChatApi(baseUrl: String): OpenAiChatApiService {
        // #215 (F3): same normalized endpoint for the chat client.
        val url = SettingsStore.normalizeBaseUrl(baseUrl)
        return chatApiCache.getOrPut(url) {
            Retrofit.Builder()
                .baseUrl(url)
                .client(chatOkHttpClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(OpenAiChatApiService::class.java)
        }
    }

    internal companion object {
        /** #198: logcat tag for the crash-handler line in [onCreate]. */
        private const val TAG = "PolishedRecognitionApp"

        /**
         * #375 fix round 1: a recovery run in flight for longer than this logs
         * a wedge warning on the next wake (a healthy run takes seconds).
         */
        private const val WEDGE_HINT_AFTER_MS = 10 * 60_000L

        /**
         * #200: name of the startup maintenance thread (evidence eviction +
         * journal prune). Named so a test can JOIN it instead of racing a
         * background prefs read — it used to be an anonymous `Thread{}`.
         */
        const val STARTUP_MAINTENANCE_THREAD_NAME = "app-startup-maintenance"
    }
}
