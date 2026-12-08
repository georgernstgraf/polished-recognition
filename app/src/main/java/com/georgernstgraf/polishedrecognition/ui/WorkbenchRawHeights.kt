package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.view.ViewGroup
import androidx.core.view.isGone

/**
 * #239/#244: the Raw area's height caps, pure and measured on demand.
 *
 * - **Collapsed** (#244, amending #239) shows the greyed PREVIEW area —
 *   capped at [previewCapPx], not at a fixed row count any more: the owner
 *   wanted a real reading surface ("maximal den halben Bildschirm"), and the
 *   #239 five-row stand-in made that impossible. The superseded
 *   `collapsedCapPx` is gone with the contract it served.
 * - **Expanded** reuses the #232 cap ([com.georgernstgraf.polishedrecognition
 *   .service.ImeTranscriptHeightPolicy.maxHeight]): half of the space that
 *   remains after the page's fixed rows. The conservative half keeps the
 *   action bars above and below the field on the page while it is being
 *   edited — no fullscreen editor, no scrolling the action rows out of
 *   reach.
 */
object WorkbenchRawHeights {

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
     * #244: the collapsed preview's cap — HALF of the height remaining after
     * the page's fixed rows while the Polished field carries text, the FULL
     * remaining height when it does not (the preview may run down to the
     * sticky bar, the owner's dictation). Never negative.
     */
    fun previewCapPx(contentHeightPx: Int, fixedRowsPx: Int, polishedPresent: Boolean): Int =
        if (polishedPresent) {
            (contentHeightPx - fixedRowsPx) / 2
        } else {
            contentHeightPx - fixedRowsPx
        }.coerceAtLeast(0)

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
