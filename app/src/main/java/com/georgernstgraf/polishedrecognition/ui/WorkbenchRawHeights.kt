package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.view.ViewGroup
import androidx.core.view.isGone

/**
 * #239: the Raw area's height caps, pure and measured on demand.
 *
 * - **Collapsed** stands in for the #189 one-line preview: about
 *   [COLLAPSED_LINES] text rows of the field stay visible, scrollable but
 *   not editable. The row height is measured from the field's paint — no
 *   completed layout pass needed, the #232 pattern measures fixed rows on
 *   demand — and the field's own vertical padding rides on top, because the
 *   cap clamps the scroll container and the container has no padding of its
 *   own.
 * - **Expanded** reuses the #232 cap ([com.georgernstgraf.polishedrecognition
 *   .service.ImeTranscriptHeightPolicy.maxHeight]): half of the screen space
 *   that remains after the page's fixed rows. The conservative half keeps
 *   the action zones (A above Raw, the bar above Polished) on the page while
 *   the field is being edited — no fullscreen editor, no scrolling the
 *   action rows out of reach.
 */
object WorkbenchRawHeights {

    /** #239.1: the collapsed area keeps about this many text rows visible. */
    const val COLLAPSED_LINES = 5

    /**
     * The collapsed cap: [COLLAPSED_LINES] rows of [rowHeightPx] plus the
     * field's vertical padding. Never negative.
     */
    fun collapsedCapPx(rowHeightPx: Int, fieldVerticalPaddingPx: Int): Int =
        (rowHeightPx * COLLAPSED_LINES + fieldVerticalPaddingPx).coerceAtLeast(0)

    /**
     * #244: the height basis the page's cap arithmetic plans against — the
     * display height minus the CONTENT's bottom clearance (the system inset
     * at the bottom plus the sticky action bar, [WorkbenchInsets
     * .contentBottomPx]). The old arithmetic planned against the FULL
     * `displayMetrics.heightPixels`: with the keyboard open the expanded cap
     * could exceed the visible window and push the action zones under the
     * keyboard — the owner could not reach the expanded text (#244 bugfix
     * 1a). Never negative.
     */
    fun visibleHeightPx(displayHeightPx: Int, contentBottomPx: Int): Int =
        (displayHeightPx - contentBottomPx).coerceAtLeast(0)

    /**
     * The page's fixed rows: every visible child of [content] except the
     * views in [exclude], measured with [widthPx] and summed with their
     * margins plus the content's own vertical padding. GONE children are
     * skipped — a LinearLayout would skip them too.
     *
     * #232 measures the FIXED rows — chrome, not content. The Workbench
     * excludes the Raw scroller itself AND the Polished field (content of
     * unbounded height): a huge polished text must never collapse the Raw
     * cap to "uncapped", the #239.2 contract is unconditional.
     */
    fun fixedRowsPx(content: ViewGroup, widthPx: Int, exclude: List<View>): Int {
        if (widthPx <= 0) return 0
        val widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        var total = content.paddingTop + content.paddingBottom
        for (i in 0 until content.childCount) {
            val child = content.getChildAt(i)
            if (child in exclude || child.isGone) continue
            child.measure(widthSpec, heightSpec)
            val margins = child.layoutParams as? ViewGroup.MarginLayoutParams
            total += child.measuredHeight + (margins?.topMargin ?: 0) + (margins?.bottomMargin ?: 0)
        }
        return total
    }
}
