package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.view.ViewGroup
import androidx.core.view.isGone

/**
 * The collapsed Raw PREVIEW's height cap, pure and measured on demand.
 *
 * Carries exactly ONE cap since #267: the open Raw field is uncapped now — as
 * tall as its text, directly in the section, with the PAGE scrolling and the
 * caret kept between the bars ([WorkbenchCaretPolicy]). The #232/#239/#244
 * expanded cap, its 30 % keyboard floor and the `expandedCapPx` formula are
 * gone with that contract.
 *
 * - **Collapsed** (#244) shows the greyed PREVIEW area — capped at
 *   [previewCapPx], not at a fixed row count: the owner wanted a real reading
 *   surface ("maximal den halben Bildschirm"), and the #239 five-row stand-in
 *   made that impossible.
 * - The preview keeps its own scroller (`workbench_raw_preview_scroll`): it is
 *   a READING surface, not an editing one — the page scroll belongs to the
 *   open field's caret. That is the one place where an inner scroller still
 *   exists (#267).
 */
object WorkbenchRawHeights {

    /**
     * #266: the height basis the preview cap arithmetic plans against — the
     * MEASURED height of the page's ScrollView, i.e. the window the scrolled
     * content really owns (the Activity pads itself, so keyboard and system
     * bars are already gone from it). This replaces the #244 arithmetic
     * (display pixels minus the content's bottom clearance, the sticky bar
     * included): the bottom bar is INSIDE the page since #266, so nothing has
     * to be subtracted for it any more. Never negative.
     */
    fun visibleHeightPx(windowHeightPx: Int): Int = windowHeightPx.coerceAtLeast(0)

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
     * excludes the Raw preview scroller and, since #267, the OPEN RAW FIELD
     * itself (it is content of unbounded height now that it grows with its
     * text): the preview cap must plan against the chrome, never against the
     * field it alternates with. It also excludes the Polished field while
     * that carries text — a huge polished text must never collapse the
     * preview to nothing, the #239.2 contract is unconditional.
     *
     * #266: the page nests its fields in SECTIONS, so the caller sums the
     * content's own children (the sections excluded WHOLE — measuring a
     * section would measure its capped preview) with each section's fixed
     * children; the margins of an excluded section are occupied all the same
     * and are added separately ([marginsPx]).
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
            total += child.measuredHeight + marginsPx(child)
        }
        return total
    }

    /**
     * #266: the vertical margins one row occupies — a view EXCLUDED from the
     * fixed-rows sum still takes its margins out of the page, so the caller
     * adds them for the excluded sections.
     */
    fun marginsPx(view: View): Int {
        val margins = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return 0
        return margins.topMargin + margins.bottomMargin
    }
}
