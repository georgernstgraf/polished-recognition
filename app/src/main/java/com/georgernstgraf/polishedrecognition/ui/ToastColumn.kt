package com.georgernstgraf.polishedrecognition.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.R

/**
 * #374: the bubble column — one row per pending [ToastMessage], oldest first,
 * drawn in the app theme colours (platform views only, no Material/AppCompat).
 * `GONE` while empty, so a host without bubbles is layout-identical to pre-#374
 * (the contrast audit skips it, like the #222 strip).
 *
 * The column owns no timer and no auto-hide: a bubble outlives its window
 * until the user taps its OK button, which calls [Toasts.dismiss] with the
 * message id. [render] rebuilds the rows from the current list; the queue's
 * change listener drives every re-render.
 */
class ToastColumn(context: Context) : LinearLayout(context) {

    init {
        orientation = VERTICAL
        visibility = GONE
    }

    /** Renders exactly [messages] as bubble rows (empty → `GONE`). */
    fun render(messages: List<ToastMessage>) {
        removeAllViews()
        if (messages.isEmpty()) {
            visibility = GONE
            return
        }
        val inflater = LayoutInflater.from(context)
        val density = resources.displayMetrics.density
        val gap = (8 * density).toInt()
        messages.forEachIndexed { index, message ->
            val row = inflater.inflate(R.layout.item_toast_bubble, this, false)
            row.findViewById<TextView>(R.id.toast_bubble_text).text = message.text
            row.findViewById<Button>(R.id.toast_bubble_ok).setOnClickListener {
                Toasts.dismiss(message.id)
            }
            if (index > 0) {
                (row.layoutParams as ViewGroup.MarginLayoutParams).topMargin = gap
            }
            addView(row)
        }
        visibility = VISIBLE
    }

    /** Rows currently rendered (the test seam). */
    internal fun rowCount(): Int = childCount

    /** The message text of the row at [index]. */
    internal fun rowText(index: Int): CharSequence =
        getChildAt(index).findViewById<TextView>(R.id.toast_bubble_text).text

    /** The OK button of the row at [index]. */
    internal fun okButton(index: Int): View =
        getChildAt(index).findViewById(R.id.toast_bubble_ok)
}
