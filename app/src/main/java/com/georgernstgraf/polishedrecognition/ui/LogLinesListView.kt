package com.georgernstgraf.polishedrecognition.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.ListView
import kotlin.math.abs

/**
 * #360: the fixed-height log-line list inside the Debugging page `ScrollView`.
 *
 * Mechanism **unverified** (#360 review): the subclass assumes a plain
 * `ListView` traps a continued vertical drag at its edge
 * (`requestDisallowInterceptTouchEvent(true)` once it can scroll). The
 * framework source rather says that with a nested-scrolling parent
 * `AbsListView` delivers unconsumed deltas itself to the parent, and the
 * `ScrollView` consumes them (min SDK 29) — a plain `ListView` may already
 * hand the drag over. The subclass stays per plan; whether it can be removed
 * is decided only after the owner's device check of tester items 3/4.
 *
 * This subclass hands a vertical drag back to the parent when the list cannot
 * scroll further in the drag's direction, so the page takes over at the edge;
 * horizontal drags stay with the row's `HorizontalScrollView`.
 */
class LogLinesListView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ListView(context, attrs, defStyleAttr) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (abs(dy) > abs(dx) && abs(dy) > touchSlop) {
                    // Finger up (dy < 0) scrolls the list content down (direction 1)
                    // and vice versa; release to the page when the list cannot go on.
                    val direction = if (dy < 0) 1 else -1
                    if (!canScrollList(direction)) {
                        parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
            }
            else -> Unit
        }
        return super.dispatchTouchEvent(ev)
    }
}
