package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.ImageButton
import androidx.core.view.isVisible
import com.georgernstgraf.polishedrecognition.R

/**
 * #251: the ONE Polished bar — `layout/workbench_bar_polished.xml`, included
 * TWICE (polished_bar_top above the field, polished_bar_bottom below it, the
 * sticky bar). Because both includes inflate the same file, every child id
 * (`polished_bar_polish`, `polished_bar_trash`, `polished_bar_promote`,
 * `polished_bar_copy`, `polished_bar_share`) exists TWICE in the document: a
 * `findViewById(R.id.polished_bar_*)` from the activity root would always
 * return copy 1. This wrapper therefore resolves all children from its OWN
 * root — one instance per copy — and is the only handle the activity uses on
 * a Polished bar's children (the [RawBar] pattern of #250).
 *
 * It stays a thin view wrapper (no rules of its own): which controls are
 * enabled comes from [WorkbenchActions.enabled], the share ICON rule stays in
 * the activity (it spans all four share buttons).
 */
internal class PolishedBar(private val root: View) {

    /**
     * The share button. Public because the activity renders the last shared
     * app's icon and restores the captured layout tint per button.
     */
    val share: ImageButton = root.findViewById(R.id.polished_bar_share)

    private val polish: ImageButton = root.findViewById(R.id.polished_bar_polish)
    private val trash: ImageButton = root.findViewById(R.id.polished_bar_trash)
    private val promote: ImageButton = root.findViewById(R.id.polished_bar_promote)
    private val copy: ImageButton = root.findViewById(R.id.polished_bar_copy)

    /**
     * #253: the access button that heads this copy — chevron + Polished field
     * icon in ONE 48-dp target. It adopts its tint from [polish], so the colour
     * stays where it is declared (the layout's `textColorSecondary`).
     */
    private val toggle =
        FieldToggle(root.findViewById(R.id.polished_bar_toggle), tintSource = polish)

    init {
        toggle.setIcon(R.drawable.ic_field_polished)
        toggle.setContent(root.context.getString(R.string.workbench_polished_toggle_desc))
    }

    /**
     * The bar itself. Public for the two structural uses the activity owns:
     * the sticky copy's height (`stickyBarPx`) and its layout-change hook
     * that re-plans the Raw caps when the bar first measures (#244).
     */
    val view: View get() = root

    /**
     * #244/#251: only the TOP copy is ever switched — `updateChrome` sets it
     * to `polishedExpanded`; the sticky bottom copy is visible in EVERY field
     * state (it is the ONE Polished bar of the collapsed state).
     */
    var isVisible: Boolean
        get() = root.isVisible
        set(value) {
            root.isVisible = value
        }

    /**
     * Binds the access button and the five actions of this copy
     * (Polish, Trash, Promote, Copy, Share).
     */
    fun bind(
        onToggle: () -> Unit,
        onPolish: () -> Unit,
        onTrash: () -> Unit,
        onPromote: () -> Unit,
        onCopy: () -> Unit,
        onShare: () -> Unit,
    ) {
        toggle.setOnClickListener(onToggle)
        polish.setOnClickListener { onPolish() }
        trash.setOnClickListener { onTrash() }
        promote.setOnClickListener { onPromote() }
        copy.setOnClickListener { onCopy() }
        share.setOnClickListener { onShare() }
    }

    /**
     * #253: points this copy's chevron at the Polished field — [belowField] is
     * false for the top copy, true for the sticky bottom one. Called from the
     * section's apply, exactly where the caption row's chevron turns.
     */
    fun setExpanded(expanded: Boolean, belowField: Boolean) {
        toggle.setExpanded(expanded, belowField)
    }

    /**
     * Applies the page's enable state and the in-flight polish alpha —
     * exactly the state the two hand-copied bars received before #251, with
     * the rule comments that belong to it:
     *
     * - Polish (ask again) is the `polish` flag: it needs raw text and a free
     *   pipeline, the same flag the Raw bar's ✦ reads (one pipeline).
     * - Trash, Promote and Copy act on the polished slot: without one they
     *   would be silent no-ops, so they are disabled instead of lying
     *   ([WorkbenchActions.Actions.clearPolished], [WorkbenchActions.Actions.promote],
     *   [WorkbenchActions.Actions.copyPolished]).
     * - The share flag is the field's own flag ([WorkbenchActions.Actions.sharePolished],
     *   R2/B7): a page shares from exactly the field that carries text.
     * - [polishAlpha] is the #213 in-flight state: dimmed while a polish runs,
     *   full alpha once it settles.
     */
    fun apply(actions: WorkbenchActions.Actions, polishAlpha: Float) {
        polish.isEnabled = actions.polish
        trash.isEnabled = actions.clearPolished
        promote.isEnabled = actions.promote
        copy.isEnabled = actions.copyPolished
        share.isEnabled = actions.sharePolished
        polish.alpha = polishAlpha
    }
}
