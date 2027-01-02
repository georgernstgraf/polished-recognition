package com.georgernstgraf.polishedrecognition.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * #374: the shared Activity host (`installToastBubbles`) — the overlay is the
 * last child of `android.R.id.content`, GONE while empty, bottom-centred with
 * 8dp margins (owner decision F2), pads itself by system bars / cutout / IME
 * (N7, the #317 arithmetic), renders the pending bubbles and attaches/detaches
 * its host with the window.
 */
@RunWith(RobolectricTestRunner::class)
class ToastHostTest {

    private lateinit var activity: SettingsActivity

    @Before
    fun setUp() {
        SettingsDraft.clear()
        Toasts.cancelAll()
        activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
    }

    @After
    fun tearDown() {
        Toasts.cancelAll()
        SettingsDraft.clear()
        runCatching { activity.finish() }
    }

    private fun overlay(): View {
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        return content.getChildAt(content.childCount - 1)
    }

    private fun column(): ToastColumn = activity.toastBubbleColumn()!!

    @Test
    fun `installToastBubbles adds the overlay as the last content child, GONE while empty`() {
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        val view = overlay()

        assertThat(view.tag).isEqualTo("polishedrecognition.toast_bubbles")
        assertThat(content.getChildAt(content.childCount - 1)).isSameInstanceAs(view)
        assertThat(view.visibility).isEqualTo(View.GONE)
        assertThat(column().rowCount()).isEqualTo(0)

        val params = view.layoutParams as FrameLayout.LayoutParams
        assertThat(params.gravity and Gravity.BOTTOM).isEqualTo(Gravity.BOTTOM)
        assertThat(params.gravity and Gravity.CENTER_HORIZONTAL).isEqualTo(Gravity.CENTER_HORIZONTAL)
        val expectedMargins = (8 * activity.resources.displayMetrics.density).toInt()
        assertThat(params.leftMargin).isEqualTo(expectedMargins)
        assertThat(params.topMargin).isEqualTo(expectedMargins)
        assertThat(params.rightMargin).isEqualTo(expectedMargins)
        assertThat(params.bottomMargin).isEqualTo(expectedMargins)
    }

    @Test
    fun `toasts show renders bubbles in the Activity overlay and OK dismisses them`() {
        Toasts.show(activity, "first message")
        Toasts.show(activity, "second message")
        val view = overlay()

        assertThat(view.visibility).isEqualTo(View.VISIBLE)
        val column = column()
        assertThat(column.rowCount()).isEqualTo(2)
        assertThat(column.rowText(0).toString()).isEqualTo("first message")
        assertThat(column.rowText(1).toString()).isEqualTo("second message")

        column.okButton(0).performClick()

        assertThat(Toasts.pendingTexts()).containsExactly("second message")
        assertThat(column.rowCount()).isEqualTo(1)
        assertThat(column.rowText(0).toString()).isEqualTo("second message")
    }

    @Test
    fun `the overlay pads itself by system bars and ime and returns the insets unconsumed`() {
        val view = overlay()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 63, 0, 48))
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 900))
            .build()

        val returned = ViewCompat.dispatchApplyWindowInsets(view, insets)

        assertThat(view.paddingTop).isEqualTo(63)
        assertThat(view.paddingBottom).isEqualTo(900)

        // The listener returns the dispatched insets unchanged: they stay
        // unconsumed for siblings and ancestors (captured return value of the
        // real dispatch through the installed listener).
        assertThat(returned.isConsumed).isFalse()

        // Probe: a listener that really consumes reports consumed — the
        // assertion above is not vacuous.
        val probe = View(activity)
        ViewCompat.setOnApplyWindowInsetsListener(probe) { _, _ -> WindowInsetsCompat.CONSUMED }
        assertThat(ViewCompat.dispatchApplyWindowInsets(probe, insets).isConsumed).isTrue()

        // Re-dispatch keeps the base padding arithmetic idempotent.
        val again = ViewCompat.dispatchApplyWindowInsets(view, insets)
        assertThat(view.paddingTop).isEqualTo(63)
        assertThat(view.paddingBottom).isEqualTo(900)
        assertThat(again.isConsumed).isFalse()
    }

    @Test
    fun `removing the overlay from the content detaches the host and clears its bubbles`() {
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        val view = overlay()
        val column = column()
        Toasts.show(activity, "shown")
        assertThat(view.visibility).isEqualTo(View.VISIBLE)
        assertThat(column.rowCount()).isEqualTo(1)

        content.removeView(view)

        // The window-detach path rendered the leaving host empty...
        assertThat(column.rowCount()).isEqualTo(0)
        assertThat(column.visibility).isEqualTo(View.GONE)
        // ...and the host left the stack: a later show no longer reaches the
        // removed column, the message stays pending for the next host.
        Toasts.show(activity, "after detach")
        assertThat(column.rowCount()).isEqualTo(0)
        assertThat(Toasts.pendingTexts()).containsExactly("shown", "after detach").inOrder()

        val next = object : Toasts.ToastHost {
            var last: List<ToastMessage> = emptyList()
            override fun render(messages: List<ToastMessage>) {
                last = messages
            }
        }
        Toasts.attachHost(next)
        try {
            assertThat(next.last.map { it.text })
                .containsExactly("shown", "after detach").inOrder()
        } finally {
            Toasts.detachHost(next)
        }
    }
}
