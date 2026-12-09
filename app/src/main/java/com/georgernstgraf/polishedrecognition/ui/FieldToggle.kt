package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.ImageView
import androidx.annotation.DrawableRes
import com.georgernstgraf.polishedrecognition.R

/**
 * #253: the access button of a field bar — `layout/workbench_field_toggle.xml`,
 * included as the FIRST child of `workbench_bar_raw.xml` and
 * `workbench_bar_polished.xml`, i.e. FOUR times on the page (two per field).
 * Because both includes inflate the same file, `field_toggle_icon` and
 * `field_toggle_chevron` exist four times in the document: this wrapper
 * resolves them from its OWN root — one instance per copy, created and owned by
 * [RawBar]/[PolishedBar] (the module pattern of #250/#251).
 *
 * A tap expands or collapses the field WITHOUT the keyboard (the tap target is
 * the toggle, never the field). The chevron points at the content: collapsed it
 * reads `>` in both copies, expanded the bar ABOVE the field reads `v` and the
 * one BELOW reads `^` (epic #249, rule 6) — the pure [rotation] rule, unit
 * tested without a view.
 *
 * The tint is the bar's, not this file's: the layout declares no colour (the
 * two bars legitimately differ — `accent_on_red` on the red pill,
 * `textColorSecondary` on the neutral one), the constructor copies the
 * `imageTintList` of an action button of the bar that owns the toggle.
 */
internal class FieldToggle(root: View, tintSource: ImageView) {

    private val handle: View = root
    private val icon: ImageView = root.findViewById(R.id.field_toggle_icon)
    private val chevron: ImageView = root.findViewById(R.id.field_toggle_chevron)

    /**
     * The state last applied to this copy — `updateChrome()` re-applies the
     * section state on every keystroke, and an unchanged state must not restart
     * the 200-ms turn on each one.
     */
    private var appliedExpanded: Boolean? = null
    private var appliedBelowField = false

    init {
        val tint = tintSource.imageTintList
        icon.imageTintList = tint
        chevron.imageTintList = tint
    }

    /** The field's own glyph — `ic_field_raw` / `ic_field_polished` (#252). */
    fun setIcon(@DrawableRes resId: Int) {
        icon.setImageResource(resId)
    }

    /**
     * The button's accessible name; it doubles as the long-press tooltip, like
     * every `WorkbenchIconButton` (#213).
     */
    fun setContent(description: String) {
        handle.contentDescription = description
        handle.tooltipText = description
    }

    /** The one action: expand or collapse THIS field. */
    fun setOnClickListener(onClick: () -> Unit) {
        handle.setOnClickListener { onClick() }
    }

    /**
     * Points the chevron at the content and turns it there in a short
     * animation (#253, task 6). [belowField] is the copy's own fact: the top
     * copy sits above the field, the bottom copy below it.
     */
    fun setExpanded(expanded: Boolean, belowField: Boolean) {
        if (appliedExpanded == expanded && appliedBelowField == belowField) return
        appliedExpanded = expanded
        appliedBelowField = belowField
        chevron.animate()
            .rotation(rotation(expanded, belowField))
            .setDuration(ROTATION_MS)
            .start()
    }

    companion object {

        /** The turn is a hint, not a show — short enough to read as "same icon". */
        const val ROTATION_MS = 200L

        /**
         * The chevron rule (#253, task 2): the drawable points DOWN. Collapsed
         * both copies read `>` (toward the leading edge, -90°); expanded both
         * point at the field — the bar above keeps DOWN (0°), the one below
         * turns UP (180°).
         */
        fun rotation(expanded: Boolean, belowField: Boolean): Float = when {
            !expanded -> -90f
            belowField -> 180f
            else -> 0f
        }
    }
}
