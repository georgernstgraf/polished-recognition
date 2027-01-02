package com.georgernstgraf.polishedrecognition.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.georgernstgraf.polishedrecognition.service.MaxHeightScrollView

/**
 * #374: the IME surface of the owned toast bubbles — docked as the FIRST
 * child of `ime_root` (the #219/#222 strip pattern: the IME window does the
 * anchoring, no screen math), `MATCH_PARENT × WRAP_CONTENT`, `GONE` while
 * empty so the layout stays identical to pre-#374 without bubbles.
 *
 * Built with the IME's fresh theme wrapper (`uiContext`, #314 OxygenOS
 * pitfall): theme attributes must never be resolved from the long-lived
 * service context.
 *
 * The attach window mirrors #219/#222: the IME wires [attach] in
 * `onCreateInputView` and on `onStartInputView`, [detach] in
 * `onFinishInputView` and first in `onDestroy`. Both are idempotent per host
 * instance; a newly created input view detaches the old host first.
 *
 * #374 N5: the column lives in a [MaxHeightScrollView] whose cap the IME sets
 * (`applyToastColumnCap`) so a full queue scrolls in landscape instead of
 * pushing the button row out of the window. A column change notifies the IME
 * ([onColumnChanged]) so `applyTranscriptMaxHeight` can account for the
 * measured bubble height.
 */
class ImeToastHost(
    context: Context,
    private val root: ViewGroup,
    private val onColumnChanged: () -> Unit = {},
) : Toasts.ToastHost {

    /** The bubble column inside [scroll]. */
    val column: ToastColumn = ToastColumn(context)

    /** The docked host view (child 0 of `ime_root`), `GONE` while empty. */
    val scroll: MaxHeightScrollView = MaxHeightScrollView(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        visibility = View.GONE
        addView(
            column,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        )
    }

    private var attached = false

    init {
        root.addView(scroll, 0)
    }

    /** Pushes the host to the top of the registry (no-op duplicate). */
    fun attach() {
        Toasts.attachHost(this)
        attached = true
    }

    /** Removes the host from the registry (idempotent). */
    fun detach() {
        if (!attached) return
        Toasts.detachHost(this)
        attached = false
    }

    override fun render(messages: List<ToastMessage>) {
        column.render(messages)
        scroll.visibility = if (messages.isEmpty()) View.GONE else View.VISIBLE
        onColumnChanged()
    }
}
