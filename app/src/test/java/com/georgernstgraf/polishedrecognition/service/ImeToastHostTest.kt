package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.testing.CaptureThreadGuard
import com.georgernstgraf.polishedrecognition.ui.ImeToastHost
import com.georgernstgraf.polishedrecognition.ui.ToastColumn
import com.georgernstgraf.polishedrecognition.ui.ToastMessage
import com.georgernstgraf.polishedrecognition.ui.Toasts
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File

/**
 * #374: the IME host of the owned toast bubbles — docked as the FIRST child
 * of `ime_root`, `GONE` while empty, fed by the shared pending queue; the
 * `onFinishInputView` / `onDestroy` detach leaves the message pending so the
 * next host that attaches renders it again.
 */
@RunWith(RobolectricTestRunner::class)
class ImeToastHostTest {

    private class RecordingIme : PolishedVoiceInputIME() {
        override fun fieldReadable(): Boolean = true
        override fun insertResultText(text: String) = Unit
        override fun startIfPermitted() = Unit
        override fun requestHideSelf(flags: Int) = Unit
    }

    private class RecordingHost : Toasts.ToastHost {
        var last: List<ToastMessage> = emptyList()
        override fun render(messages: List<ToastMessage>) {
            last = messages
        }
    }

    private lateinit var app: PolishedRecognitionApp
    private lateinit var service: RecordingIme

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        app.imeConfigChangeMs = 0L
        app.imeLastField = null
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        Toasts.cancelAll()
        service = Robolectric.buildService(RecordingIme::class.java).create().get()
    }

    @After
    fun tearDown() {
        runCatching { service.onDestroy() }
        Toasts.cancelAll()
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        CaptureThreadGuard.restoreAndFail()
    }

    private fun sessionFile(name: String) = File(app.cacheDir, name)

    private fun field() = EditorInfo().apply {
        packageName = "com.example.chat"
        fieldId = 1
    }

    private fun hostView(root: View): View = (root as ViewGroup).getChildAt(0)

    private fun column(root: View): ToastColumn {
        val host = hostView(root)
        return (host as ViewGroup).getChildAt(0) as ToastColumn
    }

    @Test
    fun `the host is child 0 of ime_root, GONE when empty, and shows a bubble row`() {
        val root = service.onCreateInputView()
        service.onStartInputView(field(), false)

        // Docked first child of ime_root (with no bubbles it stays GONE).
        assertThat(root).isInstanceOf(ViewGroup::class.java)
        val imeRoot = root.findViewById<View>(R.id.ime_root) as ViewGroup
        val host = imeRoot.getChildAt(0)
        assertThat(host).isInstanceOf(MaxHeightScrollView::class.java)
        assertThat(host.visibility).isEqualTo(View.GONE)
        assertThat(imeRoot.getChildAt(1).id).isEqualTo(R.id.dictation_transcript_scroll)

        Toasts.show(service, "A persistent message")

        assertThat(host.visibility).isEqualTo(View.VISIBLE)
        val column = (host as ViewGroup).getChildAt(0) as ToastColumn
        assertThat(column.visibility).isEqualTo(View.VISIBLE)
        assertThat(column.rowCount()).isEqualTo(1)
        assertThat(column.rowText(0).toString()).isEqualTo("A persistent message")
    }

    @Test
    fun `onFinishInputView detaches the host but the message stays pending`() {
        val root = service.onCreateInputView()
        service.onStartInputView(field(), false)
        Toasts.show(service, "remembered")
        val column = column(root)
        assertThat(column.rowCount()).isEqualTo(1)

        service.onFinishInputView(true)

        // The detached host no longer renders: the bubbling column is empty.
        assertThat(column.rowCount()).isEqualTo(0)
        assertThat(column.visibility).isEqualTo(View.GONE)
        // The message itself stays in the shared queue...
        assertThat(Toasts.pendingTexts()).containsExactly("remembered")

        // ...and the next host that attaches shows it again.
        val next = RecordingHost()
        Toasts.attachHost(next)
        try {
            assertThat(next.last.map { it.text }).containsExactly("remembered")
        } finally {
            Toasts.detachHost(next)
        }
    }

    @Test
    fun `onDestroy detaches the host and keeps the message pending`() {
        val root = service.onCreateInputView()
        service.onStartInputView(field(), false)
        Toasts.show(service, "survives destroy")
        val column = column(root)

        service.onDestroy()

        assertThat(Toasts.pendingTexts()).containsExactly("survives destroy")
        assertThat(column.rowCount()).isEqualTo(0)
    }

    @Test
    fun `a newly created input view replaces the old host`() {
        val first = service.onCreateInputView()
        service.onStartInputView(field(), false)
        Toasts.show(service, "one bubble")

        val second = service.onCreateInputView()

        assertThat(column(first).rowCount()).isEqualTo(0)
        assertThat(column(second).rowCount()).isEqualTo(1)
        assertThat(Toasts.pendingTexts()).containsExactly("one bubble")
    }
}
