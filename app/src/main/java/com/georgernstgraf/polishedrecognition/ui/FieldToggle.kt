package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.ImageView
import androidx.annotation.DrawableRes
import com.georgernstgraf.polishedrecognition.R

/**
 * #253: the access button of a field bar — `layout/workbench_field_toggle.xml`,
 * included as the FIRST child of the Raw pill `raw_bar_one_pill`
 * (`workbench_bar_raw.xml`, #295), ONCE on the page since #291 (`raw_bar_top`;
 * the #288 seam bar is gone). The wrapper resolves its children from its OWN
 * root, created and owned by [RawBar] (the module pattern of #250/#251).
 *
 * #288 (owner decision Q1): the POLISHED field lost its access button — a tap
 * on its own text toggles it — so only Raw keeps this button (the explicit
 * toggle-close the owner asked for). #291: there is only ONE Raw bar, above
 * the field, so the chevron has exactly two states, not four copies.
 *
 * A tap expands or collapses the field WITHOUT the keyboard (the tap target is
 * the toggle, never the field). The chevron points at the content: collapsed it
 * reads `>` (toward the leading edge), expanded the bar ABOVE the field reads
 * `v` (epic #249, rule 6) — the pure [rotation] rule, unit tested without a
 * view.
 *
 * The tint is the bar's, not this file's: the layout declares no colour (every
 * bar pins `?android:attr/textColorPrimary` on its action buttons since #295),
 * the constructor copies the `imageTintList` of an action button of the bar
 * that owns the toggle.
 */
internal class FieldToggle(root: View, tintSource: ImageView) {

    private val handle: View = root
    private val icon: ImageView = root.findViewById(R.id.field_toggle_icon)
    private val chevron: ImageView = root.findViewById(R.id.field_toggle_chevron)

    /**
     * The state last applied — `updateChrome()` re-applies the section state on
     * every keystroke, and an unchanged state must not restart the 200-ms turn
     * on each one.
     */
    private var appliedExpanded: Boolean? = null

    init {
        val tint = tintSource.imageTintList
        icon.imageTintList = tint
        chevron.imageTintList = tint
    }

    /** The field's own glyph — `ic_field_raw` (#252; the Polished twin is gone since #288). */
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
     * animation (#253, task 6). The toggle always sits ABOVE its field since
     * #291 (the seam bar below is gone), so there is one two-case rule.
     */
    fun setExpanded(expanded: Boolean) {
        if (appliedExpanded == expanded) return
        appliedExpanded = expanded
        chevron.animate()
            .rotation(rotation(expanded))
            .setDuration(ROTATION_MS)
            .start()
    }

    companion object {

        /** The turn is a hint, not a show — short enough to read as "same icon". */
        const val ROTATION_MS = 200L

        /**
         * The chevron rule (#253, task 2, narrowed to one bar by #291): the
         * drawable points DOWN. Collapsed it reads `>` (toward the leading
         * edge, -90°); expanded it points at the field — DOWN (0°).
         */
        fun rotation(expanded: Boolean): Float = if (expanded) 0f else -90f
    }
}
