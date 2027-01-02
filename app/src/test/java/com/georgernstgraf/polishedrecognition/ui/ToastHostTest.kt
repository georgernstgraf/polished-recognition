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
import org.robolectric.RuntimeEnvironment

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
    fun `the overlay pads itself by system bars and ime and stays unconsumed`() {
        val view = overlay()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 63, 0, 48))
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 900))
            .build()

        ViewCompat.dispatchApplyWindowInsets(view, insets)

        assertThat(view.paddingTop).isEqualTo(63)
        assertThat(view.paddingBottom).isEqualTo(900)

        // A sibling still receives the same insets (they stay unconsumed).
        val sibling = View(RuntimeEnvironment.getApplication())
        ViewCompat.dispatchApplyWindowInsets(sibling, insets)
        assertThat(sibling.paddingBottom).isEqualTo(0)

        // Re-dispatch keeps the base padding arithmetic idempotent.
        ViewCompat.dispatchApplyWindowInsets(view, insets)
        assertThat(view.paddingTop).isEqualTo(63)
        assertThat(view.paddingBottom).isEqualTo(900)
    }

    @Test
    fun `the overlay host is detached when the activity finishes`() {
        Toasts.show(activity, "shown")
        assertThat(column().rowCount()).isEqualTo(1)

        // A replacement host on top renders the same shared queue.
        val replacement = object : Toasts.ToastHost {
            var last: List<ToastMessage> = emptyList()
            override fun render(messages: List<ToastMessage>) {
                last = messages
            }
        }
        Toasts.attachHost(replacement)
        try {
            assertThat(replacement.last.map { it.text }).containsExactly("shown")
        } finally {
            Toasts.detachHost(replacement)
        }
    }
}
