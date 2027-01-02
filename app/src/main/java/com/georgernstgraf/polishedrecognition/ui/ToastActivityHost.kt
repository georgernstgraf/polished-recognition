package com.georgernstgraf.polishedrecognition.ui

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import com.georgernstgraf.polishedrecognition.service.MaxHeightScrollView

private const val TOAST_OVERLAY_TAG = "polishedrecognition.toast_bubbles"

/**
 * #374: installs the owned toast bubble surface on a full-screen Activity
 * window — the shared helper every Activity that can raise a `Toasts.show`
 * bubble calls once in `onCreate` (after its insets call).
 *
 * Placement (owner decision F2, 2027-01-02): the column sits at the BOTTOM of
 * the usable window area and grows UPWARD, with 8dp margins. The overlay is
 * the last child of `android.R.id.content` (on top of the screen content) and
 * carries its own [ViewCompat.setOnApplyWindowInsetsListener]: it pads itself
 * by `systemBars | displayCutout | ime` (the #317 [ActivityInsets] arithmetic,
 * rebuilt from its base padding) so the bubbles stay above the navigation bar
 * and the keyboard. The insets stay unconsumed, so siblings still receive
 * them.
 *
 * The overlay attaches/detaches its [Toasts.ToastHost] through its
 * `OnAttachStateChangeListener`: window attach pushes, window detach removes
 * it, so a backgrounded Activity stops being the renderer as soon as a newer
 * host (another Activity or the IME) attaches (#374 decision 3: only the most
 * recently attached host renders).
 *
 * #374 N5: the column lives in a [MaxHeightScrollView] capped at half the
 * display height, so a full queue never covers the screen; it scrolls instead
 * of pushing content out. Empty → the whole overlay is `GONE`.
 */
fun Activity.installToastBubbles() {
    val content = findViewById<ViewGroup>(android.R.id.content) ?: return
    if (content.findViewWithTag<View>(TOAST_OVERLAY_TAG) != null) return
    val density = resources.displayMetrics.density
    val margin = (8 * density).toInt()
    val column = ToastColumn(this)
    val scroll = MaxHeightScrollView(this).apply {
        maxHeightPx = resources.displayMetrics.heightPixels / 2
        visibility = View.GONE
        tag = TOAST_OVERLAY_TAG
        addView(
            column,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        )
    }
    scroll.layoutParams = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
    ).apply {
        setMargins(margin, margin, margin, margin)
    }
    val base = ActivityInsets.baseOf(scroll)
    ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
        ActivityInsets.apply(view, base, insets)
        insets
    }
    val host = object : Toasts.ToastHost {
        override fun render(messages: List<ToastMessage>) {
            column.render(messages)
            scroll.visibility = if (messages.isEmpty()) View.GONE else View.VISIBLE
        }
    }
    scroll.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            Toasts.attachHost(host)
        }

        override fun onViewDetachedFromWindow(v: View) {
            Toasts.detachHost(host)
        }
    })
    content.addView(scroll)
    if (scroll.isAttachedToWindow) Toasts.attachHost(host)
}

/** #374: the bubble column of an installed overlay (the test seam). */
internal fun Activity.toastBubbleColumn(): ToastColumn? =
    findViewById<ViewGroup>(android.R.id.content)
        ?.findViewWithTag<View>(TOAST_OVERLAY_TAG)
        ?.let { overlay ->
            (overlay as? ViewGroup)?.getChildAt(0) as? ToastColumn
        }
