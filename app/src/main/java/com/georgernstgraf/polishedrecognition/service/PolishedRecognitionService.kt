package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.ui.Toasts
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestRunner
import com.georgernstgraf.polishedrecognition.pipeline.TranscriptionPipeline
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.ui.PermissionTrampolineActivity
import com.georgernstgraf.polishedrecognition.ui.SettingsActivity

/**
 * Bound `RecognitionService` entry point (#82) for keyboard-less
 * `SpeechRecognizer` callers (Duolingo, Corvus, assistive tools) that honor
 * the system default voice-input service.
 *
 * Additive by design: it drives the shared [VoiceSessionController]
 * singleton as a *secondary* listener, so the IME keeps its primary
 * callback forever and can never go deaf. No pause UI in v1 (client apps
 * offer no pause affordance); settings edits apply automatically because
 * the pipeline resolves them at transcription time.
 */
class PolishedRecognitionService : RecognitionService() {

    private lateinit var controller: VoiceSessionController
    private lateinit var settings: SettingsStore
    private var clientCallback: Callback? = null
    private var awaitingResult = false
    /**
     * Caller app of the current session (#100), resolved from
     * [Callback.getCallingUid] — used for the per-app line-wrap width and the
     * learned-apps list. `null` when the uid has no single package.
     */
    private var callerPackage: String? = null

    private val secondaryListener: (VoiceSessionController.Event) -> Unit = { handleEvent(it) }

    override fun onCreate() {
        super.onCreate()
        val app = application as PolishedRecognitionApp
        controller = app.voiceSessionController
        settings = app.settingsStore
        createNotificationChannel()
    }

    override fun onStartListening(intent: Intent, listener: Callback) {
        if (!hasMicPermission()) {
            startActivity(PermissionTrampolineActivity.microphone(this))
            listener.error(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
            return
        }
        // Busy-discard (#82, owner decision): a live IME dictation is
        // discarded — mirroring the IME's own field-change cancel — and the
        // service session starts fresh on the shared singleton.
        if (controller.state != VoiceSessionController.State.IDLE) {
            controller.cancel()
        }
        clientCallback = listener
        callerPackage = resolveCallerPackage(listener)
        // Learn the dictation target when the dictation starts, not only on
        // delivery (#102 amendment): the currently active app must be the
        // top/pre-selected entry of the per-app dropdown while dictating.
        callerPackage?.let { settings.recordKnownApp(it) }
        awaitingResult = true
        startServiceForeground()
        listener.readyForSpeech(Bundle.EMPTY)
        listener.beginningOfSpeech()
        controller.startShared(secondaryListener)
        if (controller.state != VoiceSessionController.State.RECORDING) {
            finishWithError(listener, SpeechRecognizer.ERROR_CLIENT)
        }
    }

    override fun onStopListening(listener: Callback) {
        listener.let { clientCallback = it }
        if (!awaitingResult) return
        if (controller.state != VoiceSessionController.State.RECORDING &&
            controller.state != VoiceSessionController.State.PAUSED
        ) {
            // Session died without a result (e.g. foreign cancel).
            finishWithError(listener, SpeechRecognizer.ERROR_CLIENT)
            return
        }
        controller.stopAndTranscribe(callerPackage)
    }

    override fun onCancel(listener: Callback) {
        awaitingResult = false
        controller.removeSecondaryListener(secondaryListener)
        if (controller.state != VoiceSessionController.State.IDLE) {
            controller.cancel()
        }
        Bundle().apply {
            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, ArrayList())
        }.let {
            listener.results(it)
            runCatching { listener.endOfSpeech() }
        }
        clientCallback = null
        stopServiceForeground()
        stopSelf()
    }

    override fun onDestroy() {
        controller.removeSecondaryListener(secondaryListener)
        if (awaitingResult) {
            // System tore us down mid-session: never leak a live mic.
            awaitingResult = false
            runCatching { controller.cancel() }
            runCatching { stopServiceForeground() }
        }
        clientCallback = null
        super.onDestroy()
    }

    /**
     * #118 Phase A breadcrumb for the RecognitionService surface: the IME
     * insertion site cannot see this flow (the caller — Gboard etc. — inserts
     * our returned result itself). Records the delivery reason, length and any
     * raw-mode rescue detail so both flows from #118 question 1 are covered by
     * evidence. Best-effort: logging must never break delivery.
     */
    /**
     * #375: a CLEAN live delivery on the service surface wakes the healer.
     * The guard is `partial == null`, NOT "non-blank rescue": [isBlankRescue]
     * only catches the EMPTY rescue, so a non-empty partial rescue travels
     * through the success branch and must not wake (a rescue really missed a
     * fragment). `internal` for the trigger test.
     */
    internal fun wakeHealerAfterDelivery(event: VoiceSessionController.Event.Completed) {
        if (event.partial == null) {
            (application as PolishedRecognitionApp).wakeRecovery("service-delivered")
        }
    }

    private fun logServiceInsertion(
        text: String,
        event: VoiceSessionController.Event.Completed
    ) {
        try {
            val reason = InsertionTrace.reason(
                redelivered = event.redelivered,
                partial = event.partial != null
            ).name
            (application as PolishedRecognitionApp).jsonLogger.log(
                "insertion",
                com.google.gson.Gson().toJson(
                    mapOf(
                        "surface" to "service",
                        "reason" to reason,
                        "length" to text.length,
                        "failedIndex" to event.partial?.failedIndex,
                        "chunkCount" to event.partial?.chunkCount,
                        "callerPackage" to callerPackage
                    )
                )
            )
        } catch (_: Throwable) {
        }
    }

    private fun handleEvent(event: VoiceSessionController.Event) {
        val cb = clientCallback ?: return
        try {
            when (event) {
                is VoiceSessionController.Event.StateChanged -> when (event.state) {
                    VoiceSessionController.State.PROCESSING ->
                        updateNotification(getString(R.string.processing_notification))
                    VoiceSessionController.State.PAUSED ->
                        // #230 (stiller Park): same mapping as the IME — the
                        // parked take holds no foreground service; the
                        // snapshot + journal + restore() contract covers the
                        // pause (the deliberate #83 deviation).
                        stopServiceForeground()
                    VoiceSessionController.State.IDLE ->
                        if (awaitingResult) {
                            // Session died without a result (foreign cancel).
                            finishWithError(cb, SpeechRecognizer.ERROR_CLIENT)
                        }
                    else -> Unit
                }
                is VoiceSessionController.Event.StageChanged ->
                    updateNotification(stageText(event.stage))
                // #113 salvage is an IME-only affordance (clipboard + toast);
                // the service session's cancels are system-driven and have
                // no salvage surface. Nothing to do here.
                is VoiceSessionController.Event.CancelledWithTranscripts -> Unit
                // #205: the live preview is an IME-only surface; a
                // keyboard-less SpeechRecognizer caller has no editor field
                // of its own to grow the text in.
                is VoiceSessionController.Event.DisplayChanged -> Unit
                // #353: ladder steps are an IME-only stage display — nothing
                // for a secondary caller (its toast path carries no hint).
                is VoiceSessionController.Event.LadderStep,
                is VoiceSessionController.Event.LadderStepEnded -> Unit
                is VoiceSessionController.Event.Completed -> {
                    awaitingResult = false
                    controller.removeSecondaryListener(secondaryListener)
                    event.result.fold(
                        onSuccess = { text ->
                            if (isBlankRescue(event.partial, text)) {
                                // #186: a raw-mode rescue that recovered NOTHING
                                // is not a success — reporting an empty result
                                // would look like a silent, complete delivery
                                // while the audio waits in the journal. Report
                                // the reason instead. Deliberately NO
                                // controller.cancel(): the rescued journal
                                // session must survive for the Workbench (cancel
                                // would delete it and the audio with it).
                                logServiceInsertion(text, event)
                                // #333 (Q6): short error-class label in the
                                // system toast; the technical cause goes to
                                // the log only. The caller's error mapping may
                                // still inspect the technical message.
                                val technical = event.partial?.message
                                if (technical != null) {
                                    Log.w(
                                        TAG,
                                        "blank rescue (class=${event.partial?.failure}): $technical"
                                    )
                                }
                                val label = SttFailureText.resFor(event.partial?.failure)
                                    ?.let { getString(it) }
                                    ?: getString(R.string.ime_error)
                                Toasts.show(this, label)
                                cb.error(mapRecognitionError(technical ?: label))
                                clientCallback = null
                                stopServiceForeground()
                                stopSelf()
                            } else {
                                logServiceInsertion(text, event)
                                wakeHealerAfterDelivery(event)
                                // Re-learn on successful delivery (#100): the session
                                // already recorded the target at start (#102 amendment);
                                // this captures the actual delivery and is throttled.
                                callerPackage?.let { settings.recordKnownApp(it) }
                                cb.results(buildResultBundle(text))
                                runCatching { cb.endOfSpeech() }
                                clientCallback = null
                                stopServiceForeground()
                                stopSelf()
                            }
                        },
                        onFailure = { e ->
                            // #333 (Q6): short error-class label in the
                            // system toast; the technical cause goes to the
                            // log only. The caller's error mapping may still
                            // inspect the technical message.
                            val technical = e.message
                            Log.w(TAG, "transcription failed: ${technical ?: "(no message)"}", e)
                            val failure = (e as? SttRequestRunner.SttRequestException)?.failure
                            val label = SttFailureText.resFor(failure)
                                ?.let { getString(it) }
                                ?: getString(R.string.ime_error)
                            Toasts.show(this, label)
                            cb.error(mapRecognitionError(technical ?: label))
                            // Back to IDLE, no PAUSED residue for the IME
                            // (#82, owner decision). This nulls the IME's
                            // primary slot too — harmless in IDLE (no async
                            // events); its next tap re-attaches via start{}.
                            controller.cancel()
                            clientCallback = null
                            stopServiceForeground()
                            stopSelf()
                        }
                    )
                }
            }
        } catch (_: Exception) {
            finishWithError(cb, SpeechRecognizer.ERROR_CLIENT)
        }
    }

    /**
     * Resolves the caller app's package from [Callback.getCallingUid] (#100).
     * The framework captures the client uid on the binder thread, so this is
     * reliable even though [onStartListening] runs on the main thread.
     */
    private fun resolveCallerPackage(listener: Callback): String? =
        packageForUid(packageManager, listener.callingUid)

    private fun finishWithError(cb: Callback, code: Int) {
        awaitingResult = false
        controller.removeSecondaryListener(secondaryListener)
        clientCallback = null
        runCatching { cb.error(code) }
        stopServiceForeground()
        stopSelf()
    }

    private fun stageText(stage: TranscriptionPipeline.TranscriptionStage): String =
        when (val s = stage) {
            is TranscriptionPipeline.TranscriptionStage.CompressingAudio ->
                getString(R.string.ime_stage_compressing)
            is TranscriptionPipeline.TranscriptionStage.RequestingStt ->
                getString(R.string.ime_stage_stt)
            // #116: same per-fragment stage line as the IME.
            is TranscriptionPipeline.TranscriptionStage.RequestingSttFragment ->
                getString(R.string.ime_stage_stt_seconds, s.audioSeconds)
            is TranscriptionPipeline.TranscriptionStage.RequestingLlm ->
                resources.getQuantityString(
                    R.plurals.ime_stage_llm_words,
                    s.wordCount,
                    s.wordCount
                )
        }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun createNotificationChannel() {
        NotificationChannel(
            CHANNEL_ID,
            getString(R.string.ime_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = getString(R.string.ime_channel_desc) }.let {
            getSystemService(NotificationManager::class.java).createNotificationChannel(it)
        }
    }

    /**
     * Neutral ongoing notification (owner decision — no colorful buttons):
     * same shape as the IME's, own channel + id so the two never clobber
     * each other.
     */
    private fun buildNotification(
        text: String,
        icon: Int = R.drawable.ic_notification_mic
    ) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setContentTitle(getString(R.string.app_name))
        .setContentText(text)
        .setSmallIcon(icon)
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 0,
                Intent(this, SettingsActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE
            )
        )
        .build()

    private fun startServiceForeground() {
        try {
            // Same shape as the IME (#245, minSdk 29): type 0 below 30, the
            // microphone type from 30 up (mandatory on Android 14+).
            val type = if (Build.VERSION.SDK_INT >= 30) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(getString(R.string.listening_notification)),
                type
            )
        } catch (_: Exception) {
        }
    }

    private fun updateNotification(text: String, icon: Int = R.drawable.ic_notification_mic) {
        try {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(text, icon))
        } catch (_: Exception) {
        }
    }

    private fun stopServiceForeground() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            // #280: same defensive pair as the IME — a message that in
            // principle outlives the foreground release is cancelled by id
            // (1003) here too; the mechanism is unproven on our devices (see
            // docs/ai/pitfalls/device-lab.md), the cancel is idempotent.
            getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "PolishedRecognitionService"
        private const val CHANNEL_ID = "voice_recognition_service"
        private const val NOTIFICATION_ID = 1003

        /**
         * Package of the client uid for the per-app line-wrap width (#100).
         * Best-effort: shared/unknown uids and exceptions yield null.
         */
        internal fun packageForUid(packageManager: PackageManager, uid: Int): String? = try {
            packageManager.getPackagesForUid(uid)?.firstOrNull()
        } catch (_: Exception) {
            null
        }

        internal fun mapRecognitionError(message: String): Int = when {
            message.contains("network", ignoreCase = true) ->
                SpeechRecognizer.ERROR_NETWORK
            message.contains("timeout", ignoreCase = true) ->
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT
            else -> SpeechRecognizer.ERROR_SERVER
        }

        /**
         * #186: is this a raw-mode rescue that recovered nothing? Such a
         * delivery must reach a delegated caller as an ERROR (with its
         * reason), never as an empty successful transcript — the same rule the
         * IME applies. Pure so the rule is testable without a bound session.
         */
        internal fun isBlankRescue(
            partial: VoiceSessionController.Event.PartialInfo?,
            text: String?
        ): Boolean = partial != null && text != null && text.isBlank()

        internal fun buildResultBundle(text: String): Bundle = Bundle().apply {
            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
            putStringArrayList(RecognizerIntent.EXTRA_RESULTS, arrayListOf(text))
        }
    }
}
