package com.georgernstgraf.polishedrecognition.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAudioManager

/**
 * #315: the platform wrapper — transient (hard pause) focus on media/speech
 * attributes, and both lifecycle calls idempotent.
 */
@RunWith(RobolectricTestRunner::class)
class CaptureAudioFocusTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val audioManager: AudioManager = context.getSystemService(AudioManager::class.java)
    private val shadow: ShadowAudioManager = shadowOf(audioManager)

    @Test
    fun `acquire requests transient focus with media speech attributes and release abandons it`() {
        val focus = CaptureAudioFocus(context)
        focus.acquire()

        val requested = shadow.lastAudioFocusRequest.audioFocusRequest
        assertThat(requested).isNotNull()
        assertThat(requested.focusGain).isEqualTo(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        assertThat(requested.audioAttributes.usage).isEqualTo(AudioAttributes.USAGE_MEDIA)
        assertThat(requested.audioAttributes.contentType)
            .isEqualTo(AudioAttributes.CONTENT_TYPE_SPEECH)

        focus.release()
        assertThat(shadow.lastAbandonedAudioFocusRequest).isSameInstanceAs(requested)
    }

    @Test
    fun `release without a request is a no-op and repeated acquire keeps one request`() {
        val focus = CaptureAudioFocus(context)

        focus.release()
        assertThat(shadow.lastAbandonedAudioFocusRequest).isNull()

        focus.acquire()
        val requested = shadow.lastAudioFocusRequest.audioFocusRequest
        focus.acquire()
        assertThat(shadow.lastAudioFocusRequest.audioFocusRequest).isSameInstanceAs(requested)

        focus.release()
        val abandoned = shadow.lastAbandonedAudioFocusRequest
        assertThat(abandoned).isSameInstanceAs(requested)
        focus.release()
        assertThat(shadow.lastAbandonedAudioFocusRequest).isSameInstanceAs(abandoned)
    }

    /** #327: ducking is opt-in; the default stays a hard pause. */
    @Test
    fun `ducking requests transient duck focus and the default stays a hard pause`() {
        val ducking = CaptureAudioFocus(context, duck = { true })
        ducking.acquire()
        val duckedRequest = shadow.lastAudioFocusRequest.audioFocusRequest
        assertThat(duckedRequest.focusGain)
            .isEqualTo(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        assertThat(duckedRequest.audioAttributes.usage).isEqualTo(AudioAttributes.USAGE_MEDIA)
        assertThat(duckedRequest.audioAttributes.contentType)
            .isEqualTo(AudioAttributes.CONTENT_TYPE_SPEECH)
        ducking.release()
        assertThat(shadow.lastAbandonedAudioFocusRequest).isSameInstanceAs(duckedRequest)

        // Default constructor (no duck provider): a hard pause as in #315.
        val pausing = CaptureAudioFocus(context)
        pausing.acquire()
        val pausedRequest = shadow.lastAudioFocusRequest.audioFocusRequest
        assertThat(pausedRequest.focusGain).isEqualTo(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        pausing.release()
    }
}
