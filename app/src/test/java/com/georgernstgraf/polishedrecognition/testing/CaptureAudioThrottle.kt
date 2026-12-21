package com.georgernstgraf.polishedrecognition.testing

import android.media.AudioRecord
import org.robolectric.shadows.ShadowAudioRecord
import java.nio.ByteBuffer
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * #276: Robolectric's default ShadowAudioRecord returns a full buffer on
 * EVERY read with no delay, so a live capture loop under test writes at full
 * CPU speed while the test thread contends for the CPU. Measured in the
 * forced full suite: one live-resume IME test wrote ~9.7 GB into
 * java.io.tmpdir and took ~8-10 s, filling the 16-GB /tmp tmpfs and the
 * ZFS build tree just as fast.
 *
 * Give each shadow AudioRecord a realistic pacing instead: the first read is
 * immediate (AudioRecorderTest's `sleep(10)` + non-empty WAV assertions stay
 * stable), every later read waits 5 ms. At the shadow's ~16 KB buffer that
 * is ~3 MB/s — far above real-time 16-kHz mono (~32 KB/s) but ~1000x slower
 * than the default, so a 0.1 s test writes only a few hundred KB.
 *
 * ShadowAudioRecord asks the provider for a source on EVERY read, so the
 * source is cached per AudioRecord instance; a fresh source per read would
 * make every read "the first read" and disable the pacing.
 */
object CaptureAudioThrottle {
    private const val READ_DELAY_MS = 5L

    private val sources =
        Collections.synchronizedMap(WeakHashMap<AudioRecord, ShadowAudioRecord.AudioRecordSource>())

    fun install() {
        ShadowAudioRecord.setSourceProvider { record ->
            synchronized(sources) {
                sources.getOrPut(record) { newSource() }
            }
        }
    }

    private fun newSource(): ShadowAudioRecord.AudioRecordSource =
        object : ShadowAudioRecord.AudioRecordSource {
            private val firstRead = AtomicBoolean(true)

            private fun pace() {
                if (firstRead.compareAndSet(true, false)) return
                try {
                    Thread.sleep(READ_DELAY_MS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }

            override fun readInByteArray(
                buffer: ByteArray,
                offset: Int,
                size: Int,
                blocking: Boolean
            ): Int {
                pace()
                return size
            }

            override fun readInShortArray(
                buffer: ShortArray,
                offset: Int,
                size: Int,
                blocking: Boolean
            ): Int {
                pace()
                return size
            }

            override fun readInFloatArray(
                buffer: FloatArray,
                offset: Int,
                size: Int,
                blocking: Boolean
            ): Int {
                pace()
                return size
            }

            override fun readInDirectBuffer(
                buffer: ByteBuffer,
                size: Int,
                blocking: Boolean
            ): Int {
                pace()
                val n = minOf(buffer.remaining(), size)
                buffer.position(buffer.position() + n)
                return n
            }
        }
}
