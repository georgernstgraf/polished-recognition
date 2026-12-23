package com.georgernstgraf.polishedrecognition.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.util.Log

/**
 * #315: audio focus while the app captures. By default the platform pauses
 * other apps' playback (music, video) for the duration of the request — a
 * HARD pause (`AUDIOFOCUS_GAIN_TRANSIENT`). #327: ducking is opt-in via the
 * `duck` provider — when it returns true, the request asks for
 * `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` instead (quieter playback, not paused).
 *
 * The lifecycle lives in
 * [com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController]:
 * acquired while the state is RECORDING, released on pause, send, cancel and
 * recovery hand-over. This class only wraps the platform request and is
 * injectable so the controller tests can observe the calls.
 */
interface AudioFocus {
    fun acquire()
    fun release()
}

/**
 * Platform implementation of [AudioFocus].
 *
 * [acquire] is idempotent: one [AudioFocusRequest] is built once and kept until
 * [release] abandons exactly that object. Both calls are best-effort — a focus
 * refusal (or a platform exception) is logged and never propagates, because a
 * dictation must never fail on the focus result. A focus LOSS from another app
 * is logged only: it does not end the capture and is not re-requested.
 *
 * The focus gain is resolved ONCE per [acquire] (#327): an already-held
 * request is never rebuilt mid-take — the next acquire (next start or
 * Pause→Resume) picks up the current setting.
 */
class CaptureAudioFocus(
    context: Context,
    private val duck: () -> Boolean = { false }
) : AudioFocus {

    private val appContext = context.applicationContext
    private val lock = Any()
    private var request: AudioFocusRequest? = null

    override fun acquire() {
        synchronized(lock) {
            if (request != null) return
            val manager = appContext.getSystemService(AudioManager::class.java) ?: return
            val gain = if (runCatching { duck() }.getOrDefault(false)) {
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            } else {
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            }
            val focusRequest = AudioFocusRequest.Builder(gain)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener { change ->
                    // Focus loss never stops the capture (owner decision).
                    Log.d(TAG, "focus change: $change — capture continues")
                }
                .build()
            request = focusRequest
            runCatching {
                val result = manager.requestAudioFocus(focusRequest)
                Log.d(TAG, "requestAudioFocus -> $result")
            }.onFailure { Log.w(TAG, "requestAudioFocus failed", it) }
        }
    }

    override fun release() {
        synchronized(lock) {
            val pending = request ?: return
            request = null
            runCatching {
                val result = appContext.getSystemService(AudioManager::class.java)
                    ?.abandonAudioFocusRequest(pending)
                Log.d(TAG, "abandonAudioFocusRequest -> $result")
            }.onFailure { Log.w(TAG, "abandonAudioFocusRequest failed", it) }
        }
    }

    companion object {
        private const val TAG = "CaptureAudioFocus"
    }
}
