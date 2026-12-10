package com.georgernstgraf.polishedrecognition.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.widget.ScrollView
import androidx.core.graphics.withClip

/**
 * #240: the Workbench page never scrolls itself. A bring-into-view request
 * (the caret of the growing raw field, an IME insertion) used to walk up to
 * this ScrollView and push the WHOLE page into a "komische Scrollposition"
 * while the dictation grew. Growth is handled INSIDE the raw area instead
 * (#239 — the capped inner scroller keeps the caret in view), so the request
 * is refused here: only the user's own touch scrolls the page.
 *
 * #270 (owner finding 2026-12-10): the page's VISIBLE area is the band
 * between the sticking bars — "genau den Platz zw. den Leisten". While
 * [StickyBars] pins a bar to a window edge, that bar occupies the edge and
 * the content must not slip beneath it: [setContentBand] receives the band
 * (computed by [StickyBars.topBand]/[StickyBars.bottomBand] from the same
 * geometry the translations use) and every draw is CLIPPED to it. The scroll
 * RANGE is untouched — the page still scrolls its full length, and at the
 * extremes (no bar pinned, or a bar resting at the page's end) the band is
 * open, so the text's tail stays reachable. Nothing is ever painted under a
 * bar, translucent or not.
 */
class StableScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ScrollView(context, attrs) {

    /** The band's top edge in this view's coordinates; 0 = open. */
    internal var bandTop = 0
        private set

    /** The band's bottom edge in this view's coordinates; `height` = open. */
    internal var bandBottom = 0
        private set

    override fun requestChildRectangleOnScreen(
        child: View,
        rectangle: Rect,
        immediate: Boolean,
    ): Boolean = false

    /**
     * #270: narrows the drawable area to the band between the sticking bars.
     * An unset band (`bandBottom == 0`) or a degenerate one draws unclipped.
     */
    fun setContentBand(top: Int, bottom: Int) {
        if (top == bandTop && bottom == bandBottom) return
        bandTop = top
        bandBottom = bottom
        invalidate()
    }

    override fun draw(canvas: Canvas) {
        val clip = bandBottom > bandTop && (bandTop > 0 || bandBottom < height)
        if (!clip) {
            super.draw(canvas)
            return
        }
        // The canvas this view draws into is in CONTENT coordinates: the
        // parent applies this view's OWN scroll offsets when it draws it
        // (the child's mScrollX/mScrollY are part of the child's draw
        // translation), so every child of the scroll paints at its content
        // position — the clipRect must be expressed there too. The band is
        // measured in THIS view's coordinates, hence the +scrollY. At
        // scrollY = 0 the two spaces coincide — which is exactly why the
        // missing offset hid until the first deep scroll and fell out as the
        // owner's black screen on ◀ (finding 9 of #270, diagnosed live on
        // the opo: scrollY 5891, band 270..1146, overlap of the viewport
        // with the clip in the WRONG space: none — everything black,
        // including the pinned bars).
        canvas.withClip(0, bandTop + scrollY, width, bandBottom + scrollY) {
            super.draw(canvas)
        }
    }
}
