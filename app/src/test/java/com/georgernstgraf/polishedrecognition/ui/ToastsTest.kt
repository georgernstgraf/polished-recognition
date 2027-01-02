package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

/**
 * #207/#374: the central toast facade. Every Robolectric case pins the
 * runtime contract: [Toasts.show] raises a persistent bubble in the pending
 * queue (no system toast, no chain), a message raised with no host is shown
 * to the next attached host, only the top host renders, [Toasts.short] stays
 * one unchanged LENGTH_SHORT system toast that leaves the queue alone, and
 * the #88 hint stays a reused, cancellable system-toast instance.
 */
@RunWith(RobolectricTestRunner::class)
class ToastsTest {

    private class RecordingHost : Toasts.ToastHost {
        val renders = mutableListOf<List<ToastMessage>>()
        override fun render(messages: List<ToastMessage>) {
            renders += messages
        }
        val last: List<ToastMessage> get() = renders.last()
    }

    @Before
    fun setUp() {
        ShadowToast.reset()
        Toasts.cancelAll()
        ShadowToast.reset()
    }

    @After
    fun tearDown() {
        Toasts.cancelAll()
    }

    private fun runToEnd() = shadowOf(android.os.Looper.getMainLooper()).runToEndOfTasks()

    // ---- show: persistent bubbles, no system toast ------------------------

    @Test
    fun `show raises a bubble in the queue and no system toast`() {
        val context = RuntimeEnvironment.getApplication()
        Toasts.show(context, "one informative message")
        runToEnd()

        assertThat(ShadowToast.shownToastCount()).isEqualTo(0)
        assertThat(Toasts.pendingTexts()).containsExactly("one informative message")
    }

    @Test
    fun `show keeps the order and stacks two messages as two entries`() {
        val context = RuntimeEnvironment.getApplication()
        Toasts.show(context, "first message")
        Toasts.show(context, "second message")

        assertThat(Toasts.pendingTexts())
            .containsExactly("first message", "second message").inOrder()
    }

    @Test
    fun `show deduplicates an identical still-pending text`() {
        val context = RuntimeEnvironment.getApplication()
        Toasts.show(context, "No network")
        Toasts.show(context, "No network")

        assertThat(Toasts.pendingTexts()).containsExactly("No network")
    }

    @Test
    fun `cancelAll dismisses every pending bubble`() {
        val context = RuntimeEnvironment.getApplication()
        Toasts.show(context, "first")
        Toasts.show(context, "second")

        Toasts.cancelAll()

        assertThat(Toasts.pendingTexts()).isEmpty()
    }

    // ---- the short variant (unchanged system toast) -----------------------

    @Test
    fun `the short variant is one unchained system toast and leaves the queue untouched`() {
        val context = RuntimeEnvironment.getApplication()
        Toasts.show(context, "queued bubble")
        Toasts.short(context, "Saved")
        runToEnd()

        assertThat(ShadowToast.shownToastCount()).isEqualTo(1)
        assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo("Saved")
        assertThat(Toasts.pendingTexts()).containsExactly("queued bubble")
    }

    // ---- the #88 hint (unchanged system toast) ----------------------------

    @Test
    fun `the hint reuses one instance and dismissHint cancels it`() {
        val context = RuntimeEnvironment.getApplication()
        Toasts.hint(context, "first hint", 120)
        Toasts.hint(context, "second hint", 120)

        assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo("second hint")
        assertThat(ShadowToast.shownToastCount()).isEqualTo(2)

        Toasts.dismissHint()
        runToEnd()

        // No chain ever existed for a hint — nothing re-shows after cancel.
        assertThat(ShadowToast.shownToastCount()).isEqualTo(2)
    }

    @Test
    fun `a message shown after a hint is not killed by dismissHint`() {
        val context = RuntimeEnvironment.getApplication()
        Toasts.hint(context, "long-press hint", 120)
        Toasts.show(context, "the delivery message")

        Toasts.dismissHint()

        assertThat(Toasts.pendingTexts()).containsExactly("the delivery message")
    }

    /** Reads the private hint slot — the reused #88 instance lives there. */
    private fun hintSlot(): Any? =
        Toasts::class.java.getDeclaredField("hint").apply { isAccessible = true }.get(Toasts)

    @Test
    fun `a show dismisses a live hint - the hint slot is empty`() {
        val context = RuntimeEnvironment.getApplication()
        Toasts.hint(context, "long-press hint", 120)
        Toasts.show(context, "the delivery message")

        assertThat(hintSlot()).isNull()
    }

    @Test
    fun `a short dismisses a live hint too`() {
        val context = RuntimeEnvironment.getApplication()
        Toasts.hint(context, "long-press hint", 120)
        Toasts.short(context, "Saved")

        assertThat(hintSlot()).isNull()
        assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo("Saved")
    }

    @Test
    fun `hint keeps its instance - it reuses, never cancels, the hint`() {
        val context = RuntimeEnvironment.getApplication()
        Toasts.hint(context, "long-press hint", 120)

        // hint() must NOT churn the reused #88 instance away.
        assertThat(hintSlot()).isNotNull()
    }

    // ---- host attach / detach ---------------------------------------------

    @Test
    fun `a message raised with no host is shown to the next attached host`() {
        val context = RuntimeEnvironment.getApplication()
        Toasts.show(context, "while away")
        val host = RecordingHost()

        Toasts.attachHost(host)
        try {
            assertThat(host.last.map { it.text }).containsExactly("while away")
        } finally {
            Toasts.detachHost(host)
        }
    }

    @Test
    fun `only the most recently attached host renders the pending messages`() {
        val context = RuntimeEnvironment.getApplication()
        val older = RecordingHost()
        val newer = RecordingHost()
        Toasts.attachHost(older)
        Toasts.attachHost(newer)
        try {
            Toasts.show(context, "hello")

            assertThat(newer.last.map { it.text }).containsExactly("hello")
            assertThat(older.last).isEmpty()
        } finally {
            Toasts.detachHost(newer)
            Toasts.detachHost(older)
        }
    }

    @Test
    fun `detaching the top host hands the rendering back to the previous host`() {
        val context = RuntimeEnvironment.getApplication()
        val older = RecordingHost()
        val newer = RecordingHost()
        Toasts.attachHost(older)
        Toasts.attachHost(newer)
        try {
            Toasts.show(context, "hello")
            Toasts.detachHost(newer)

            assertThat(older.last.map { it.text }).containsExactly("hello")
        } finally {
            Toasts.detachHost(older)
        }
    }

    @Test
    fun `detaching a host that is not the top removes it anywhere and is idempotent`() {
        val context = RuntimeEnvironment.getApplication()
        val older = RecordingHost()
        val newer = RecordingHost()
        Toasts.attachHost(older)
        Toasts.attachHost(newer)
        try {
            // The bottom host may die while the top host is still alive.
            Toasts.detachHost(older)
            Toasts.detachHost(older) // idempotent

            Toasts.show(context, "still rendered")
            assertThat(newer.last.map { it.text }).containsExactly("still rendered")
        } finally {
            Toasts.detachHost(newer)
        }
    }

    @Test
    fun `re-attaching an already attached host moves it back to the top`() {
        val context = RuntimeEnvironment.getApplication()
        val ime = RecordingHost()
        val activity = RecordingHost()
        Toasts.attachHost(ime)
        Toasts.attachHost(activity)
        try {
            Toasts.attachHost(ime) // e.g. the next onStartInputView

            Toasts.show(context, "io")
            assertThat(ime.last.map { it.text }).containsExactly("io")
            assertThat(activity.last).isEmpty()
        } finally {
            Toasts.detachHost(ime)
            Toasts.detachHost(activity)
        }
    }

    @Test
    fun `dismiss re-renders every attached host and removes the bubble everywhere`() {
        val context = RuntimeEnvironment.getApplication()
        val host = RecordingHost()
        Toasts.attachHost(host)
        try {
            Toasts.show(context, "one")
            Toasts.show(context, "two")
            val firstId = ToastQueue.list().first().id

            Toasts.dismiss(firstId)

            assertThat(Toasts.pendingTexts()).containsExactly("two")
            assertThat(host.last.map { it.text }).containsExactly("two")
        } finally {
            Toasts.detachHost(host)
        }
    }
}
