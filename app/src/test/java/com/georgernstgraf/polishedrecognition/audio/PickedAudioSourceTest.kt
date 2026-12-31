package com.georgernstgraf.polishedrecognition.audio

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/** #370: the streaming source copy and the leftover sweep of the picked file. */
@RunWith(RobolectricTestRunner::class)
class PickedAudioSourceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var cacheDir: File
    private var uriCounter = 0

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cacheDir = tmp.newFolder("cache")
    }

    private fun register(bytes: ByteArray): Uri {
        val uri = Uri.parse("content://test/audio-${uriCounter++}")
        val stream: InputStream = ByteArrayInputStream(bytes)
        shadowOf(context.contentResolver).registerInputStream(uri, stream)
        return uri
    }

    @Test
    fun `copies the document stream into the session directory`() {
        val bytes = ByteArray(200_000) { (it % 97).toByte() }
        val uri = register(bytes)
        val source = PickedAudioSource(context, cacheDir = cacheDir, newToken = { "job" })
        val dir = source.newSessionDir()
        assertThat(dir.name).isEqualTo("file-transcribe-job")
        assertThat(dir.isDirectory).isTrue()

        val copied = source.copy(uri, dir)

        assertThat(copied.isFile).isTrue()
        assertThat(copied.name).startsWith("source")
        assertThat(copied.readBytes()).isEqualTo(bytes)
    }

    @Test
    fun `the copy guard refuses a runaway stream`() {
        val uri = register(ByteArray(64))
        val source = PickedAudioSource(
            context,
            cacheDir = cacheDir,
            newToken = { "cap" },
            maxSourceBytes = 16
        )
        val dir = source.newSessionDir()
        assertThrows(FileAudioException::class.java) { source.copy(uri, dir) }
    }

    @Test
    fun `an unopenable document is a typed failure`() {
        val source = PickedAudioSource(context, cacheDir = cacheDir, newToken = { "missing" })
        val dir = source.newSessionDir()
        assertThrows(FileAudioException::class.java) {
            source.copy(Uri.parse("content://test/absent"), dir)
        }
    }

    @Test
    fun `the sweep removes only earlier file-transcribe directories`() {
        val leftover = File(cacheDir, "file-transcribe-111").apply { mkdirs() }
        File(leftover, "source.wav").writeBytes(byteArrayOf(1, 2, 3))
        val keep = File(cacheDir, "screenshots").apply { mkdirs() }
        File(keep, "keep.txt").writeText("keep")

        PickedAudioSource(context, cacheDir = cacheDir).sweepLeftoverSessions()

        assertThat(leftover.exists()).isFalse()
        assertThat(File(keep, "keep.txt").isFile).isTrue()
    }

    @Test
    fun `the sweep never throws when the cache directory is absent`() {
        val source = PickedAudioSource(context, cacheDir = File(tmp.root, "nope"))
        source.sweepLeftoverSessions()
    }
}
