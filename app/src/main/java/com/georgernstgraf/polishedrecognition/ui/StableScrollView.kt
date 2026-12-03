package com.georgernstgraf.polishedrecognition.ui

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.widget.ScrollView

/**
 * #240: the Workbench page never scrolls itself. A bring-into-view request
 * (the caret of the growing raw field, an IME insertion) used to walk up to
 * this ScrollView and push the WHOLE page into a "komische Scrollposition"
 * while the dictation grew. Growth is handled INSIDE the raw area instead
 * (#239 — the capped inner scroller keeps the caret in view), so the request
 * is refused here: only the user's own touch scrolls the page.
 */
class StableScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ScrollView(context, attrs) {

    override fun requestChildRectangleOnScreen(
        child: View,
        rectangle: Rect,
        immediate: Boolean,
    ): Boolean = false
}
