package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.ImageButton
import com.georgernstgraf.polishedrecognition.R

/**
 * #251: the ONE Polished bar — `layout/workbench_bar_polished.xml`, included
 * TWICE (polished_bar_top above the field, polished_bar_bottom below it, the
 * sticky bar). Because both includes inflate the same file, every child id
 * (`polished_bar_trash`, `polished_bar_promote`, `polished_bar_copy`,
 * `polished_bar_share`) exists TWICE in the document: a
 * `findViewById(R.id.polished_bar_*)` from the activity root would always
 * return copy 1. This wrapper therefore resolves all children from its OWN
 * root — one instance per copy — and is the only handle the activity uses on
 * a Polished bar's children (the [RawBar] pattern of #250).
 *
 * #259: the bar carries no polish button any more — "polish again" is the Raw
 * bar's ✦ (the one pipeline).
 *
 * It stays a thin view wrapper (no rules of its own): which controls are
 * enabled comes from [WorkbenchActions.enabled], the share ICON rule lives in
 * [SharePair] (#264: the glyph opens the picker, the remembered app's logo
 * beside it sends directly). #265 adds exactly one structural fact: the bar's
 * buttons are equal columns over the full width (epic #249, rule 10), which
 * lives in the layout plus the pair's dynamic column weight.
 */
internal class PolishedBar(private val root: View) {

    private val trash: ImageButton = root.findViewById(R.id.polished_bar_trash)
    private val promote: ImageButton = root.findViewById(R.id.polished_bar_promote)
    private val copy: ImageButton = root.findViewById(R.id.polished_bar_copy)

    /**
     * #264: the share pair of this copy — the glyph (chooser) and the
     * remembered app's logo (direct send). Public because the activity paints
     * the target on all four pairs. Its tint is adopted from [trash], so the
     * colour stays where it is declared (the layout's `textColorSecondary`).
     */
    val share = SharePair(root.findViewById(R.id.polished_bar_share), tintSource = trash)

    /**
     * #253: the access button that heads this copy — chevron + Polished field
     * icon in ONE 48-dp target. It adopts its tint from [trash], so the colour
     * stays where it is declared (the layout's `textColorSecondary`).
     */
    private val toggle =
        FieldToggle(root.findViewById(R.id.polished_bar_toggle), tintSource = trash)

    init {
        toggle.setIcon(R.drawable.ic_field_polished)
        toggle.setContent(root.context.getString(R.string.workbench_polished_toggle_desc))
        // #265 (epic #249, rule 10): this bar never wraps — its buttons are
        // equal columns over the full width (declared as `0dp` + weight in the
        // layout, the access button as the first column). Only the share pair's
        // column weight is dynamic: one column per VISIBLE button (glyph, or
        // glyph + remembered logo), so the six slots of wireframe C stay equal
        // and the five of wireframe E stay equal too.
        share.distributeAsColumns(true)
    }

    /**
     * The bar itself. Public for the two structural uses the activity owns:
     * the sticky copy's measured height and top (#266 — [ui.StickyBars] reads
     * them from the real layout on every scroll and layout pass) and its
     * Z-lift above the field it sticks over.
     */
    val view: View get() = root

    /**
     * Binds the access button and the four actions of this copy
     * (Trash, Promote, Copy, Share — the last one a PAIR since #264).
     */
    fun bind(
        onToggle: () -> Unit,
        onTrash: () -> Unit,
        onPromote: () -> Unit,
        onCopy: () -> Unit,
        onShare: () -> Unit,
        onShareDirect: () -> Unit,
    ) {
        toggle.setOnClickListener(onToggle)
        trash.setOnClickListener { onTrash() }
        promote.setOnClickListener { onPromote() }
        copy.setOnClickListener { onCopy() }
        share.bind(
            // #178: the enable truth arrives with the first updateChrome();
            // until then the pair is honest and disabled.
            enabled = false,
            pick = onShare,
            direct = onShareDirect,
        )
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
     * Applies the page's enable state — exactly the state the two hand-copied
     * bars received before #251, with the rule comments that belong to it:
     *
     * - Trash, Promote and Copy act on the polished slot: without one they
     *   would be silent no-ops, so they are disabled instead of lying
     *   ([WorkbenchActions.Actions.clearPolished], [WorkbenchActions.Actions.promote],
     *   [WorkbenchActions.Actions.copyPolished]).
     * - The share flag is the field's own flag ([WorkbenchActions.Actions.sharePolished],
     *   R2/B7): a page shares from exactly the field that carries text.
     *
     * #259: the in-flight polish alpha no longer applies here — this bar
     * carries no polish button; the Raw bar's ✦ shows it.
     */
    fun apply(actions: WorkbenchActions.Actions) {
        trash.isEnabled = actions.clearPolished
        promote.isEnabled = actions.promote
        copy.isEnabled = actions.copyPolished
        // #264: the pair shares ONE enable state — the field's own share flag.
        share.setEnabled(actions.sharePolished)
    }
}
