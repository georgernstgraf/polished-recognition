package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.AutoCompleteTextView
import android.widget.ImageButton
import com.georgernstgraf.polishedrecognition.R

/**
 * #250: the ONE Raw bar — `layout/workbench_bar_raw.xml`, included TWICE
 * (raw_bar_top above the field, raw_bar_bottom below it). Because both
 * includes inflate the same file, every child id (`raw_bar_language`,
 * `raw_bar_polish`, `raw_bar_copy`, `raw_bar_share`) exists TWICE in the
 * document: a `findViewById(R.id.raw_bar_*)` from the activity root would
 * always return copy 1. This wrapper therefore resolves all children from
 * its OWN root — one instance per copy — and is the only handle the
 * activity uses on a Raw bar's children.
 *
 * It stays a thin view wrapper (no rules of its own): which controls are
 * enabled comes from [WorkbenchActions.enabled], the share ICON rule lives in
 * [SharePair] (#264: the glyph opens the picker, the remembered app's logo
 * beside it sends directly).
 */
internal class RawBar(private val root: View) {

    /**
     * The language dropdown. Public because the activity seeds the shared
     * [LanguageDropdownAdapter], mirrors the pick and reads the shown text.
     */
    val language: AutoCompleteTextView = root.findViewById(R.id.raw_bar_language)

    private val polish: ImageButton = root.findViewById(R.id.raw_bar_polish)
    private val copy: ImageButton = root.findViewById(R.id.raw_bar_copy)

    /**
     * #264: the share pair of this copy — the glyph (chooser) and the
     * remembered app's logo (direct send). Public because the activity paints
     * the target on all four pairs. Its tint is adopted from [polish], so the
     * colour stays where it is declared (the layout's `accent_on_red`).
     */
    val share = SharePair(root.findViewById(R.id.raw_bar_share), tintSource = polish)

    /**
     * #253: the access button that heads this copy — chevron + Raw field icon
     * in ONE 48-dp target. It adopts its tint from [polish], so the colour
     * stays where it is declared (the layout's `accent_on_red`).
     */
    private val toggle =
        FieldToggle(root.findViewById(R.id.raw_bar_toggle), tintSource = polish)

    init {
        toggle.setIcon(R.drawable.ic_field_raw)
        toggle.setContent(root.context.getString(R.string.workbench_raw_toggle_desc))
    }

    /** Binds the access button and the three actions of this copy (Polish, Copy raw, Share). */
    fun bind(
        onToggle: () -> Unit,
        onPolish: () -> Unit,
        onCopy: () -> Unit,
        onShare: () -> Unit,
        onShareDirect: () -> Unit,
    ) {
        toggle.setOnClickListener(onToggle)
        polish.setOnClickListener { onPolish() }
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
     * #253: points this copy's chevron at the Raw field — [belowField] is false
     * for the top copy, true for the bottom one. Called from the section's
     * apply, exactly where the caption row's chevron turns.
     */
    fun setExpanded(expanded: Boolean, belowField: Boolean) {
        toggle.setExpanded(expanded, belowField)
    }

    /**
     * Applies the page's enable state and the in-flight polish alpha —
     * exactly the state the two hand-copied bars received before #250, with
     * the rule comments that belong to it:
     *
     * - The language spinner follows its OWN flag ([WorkbenchActions.Actions.language],
     *   #244 bugfix 1b): enabled wherever the page CAN carry text (disabled
     *   only on a leftover page), never coupled to `polish`.
     * - The share flag is the field's own flag ([WorkbenchActions.Actions.shareRaw],
     *   R2/B7): a page shares from exactly the field that carries text.
     * - [polishAlpha] is the #213 in-flight state: dimmed while a polish runs,
     *   full alpha once it settles.
     */
    fun apply(actions: WorkbenchActions.Actions, polishAlpha: Float) {
        copy.isEnabled = actions.copyRaw
        polish.isEnabled = actions.polish
        language.isEnabled = actions.language
        // #264: the pair shares ONE enable state — the field's own share flag.
        share.setEnabled(actions.shareRaw)
        polish.alpha = polishAlpha
    }
}
