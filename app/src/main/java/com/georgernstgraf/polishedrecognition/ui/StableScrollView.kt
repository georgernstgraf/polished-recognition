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
 *
 * #270 (retired 2026-12-10, owner finding 12): this class briefly carried a
 * draw-time clip ("the band" between the sticking bars) that was supposed to
 * keep the content under the bars hidden. The bars are the band's edges and
 * children of this very ScrollView, so the clip painted the bars themselves
 * away whenever the band was closed (deep scroll) — and the masking job was
 * already done by the 100 % opaque pills. The clip is gone; this class is
 * again the plain refusing scroller.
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
