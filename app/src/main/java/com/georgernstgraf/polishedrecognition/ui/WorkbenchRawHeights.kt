package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.view.ViewGroup
import androidx.core.view.isGone
import com.georgernstgraf.polishedrecognition.service.ImeTranscriptHeightPolicy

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
 *   remains after the page's fixed rows — floored by the owner decision at
 *   [minExpandedCapFraction] of the visible window ([expandedCapPx]), so a
 *   large system keyboard can never squeeze the field into an unusable
 *   sliver. The conservative half keeps the
 *   action bars above and below the field on the page while it is being
 *   edited — no fullscreen editor, no scrolling the action rows out of
 *   reach.
 */
object WorkbenchRawHeights {

    /**
     * #266: the height basis the page's cap arithmetic plans against — the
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
     * #244 (the keyboard-open floor, owner decision): the expanded field's
     * cap never falls below this fraction of the VISIBLE window height — the
     * same basis [expandedCapPx] plans against, so the floor scales with the
     * window and carries no hardcoded pixel value.
     */
    const val minExpandedCapFraction = 0.3

    /**
     * #244: the floor itself — [minExpandedCapFraction] of the visible
     * window height. Never negative.
     */
    fun expandedCapFloorPx(visibleHeightPx: Int): Int =
        (visibleHeightPx * minExpandedCapFraction).toInt().coerceAtLeast(0)

    /**
     * #244 (owner decision, the FLOOR variant): the expanded field's cap —
     * the #232 "half of the remaining space" whenever that stays above the
     * floor, the floor otherwise. ONE blanket rule, no keyboard-regime
     * branching.
     *
     * Why the floor exists: the computed cap collapses when a large SYSTEM
     * keyboard shares the window. Measured on the OnePlus (2400 px, font
     * 1.15) during the #244 device gate: the system keyboard's ime inset
     * (~1100 px with the nav bar) plus the sticky bar and ~1074 px of fixed
     * chrome left a computed cap of ~22 px — an unusable sliver the owner
     * escalated. With the voice bar (the owner's primary flow) the computed
     * cap (~450-500 px) stays above the floor (~330 px at 30% of the ~1124 px
     * keyboard-open window), so nothing changes there; with a large system
     * keyboard the sliver rises to the floor. The field keeps its internal
     * scrolling ([com.georgernstgraf.polishedrecognition.service
     * .MaxHeightScrollView] measures the child unbounded and scrolls), so a
     * floored cap never hides content — it only guarantees a usable reading
     * and editing area.
     */
    fun expandedCapPx(visibleHeightPx: Int, fixedRowsPx: Int): Int =
        maxOf(
            ImeTranscriptHeightPolicy.maxHeight(visibleHeightPx, fixedRowsPx),
            expandedCapFloorPx(visibleHeightPx),
        )

    /**
     * The page's fixed rows: every visible child of [content] except the
     * views in [exclude], measured with [widthPx] and summed with their
     * margins plus the content's own vertical padding. GONE children are
     * skipped — a LinearLayout would skip them too.
     *
     * #232 measures the FIXED rows — chrome, not content. The Workbench
     * excludes the Raw scrollers AND the Polished field (content of
     * unbounded height): a huge polished text must never collapse the Raw
     * cap to "uncapped", the #239.2 contract is unconditional.
     *
     * #266: the page nests its fields in SECTIONS, so the caller sums the
     * content's own children (the sections excluded WHOLE — measuring a
     * section would measure its capped scrollers) with each section's fixed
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
