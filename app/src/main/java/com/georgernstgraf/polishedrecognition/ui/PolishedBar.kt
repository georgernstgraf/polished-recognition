package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.ImageButton
import com.georgernstgraf.polishedrecognition.R

/**
 * #251/#295: the ONE Polished bar — `layout/workbench_bar_polished.xml`,
 * included ONCE (`polished_bar_bottom`, the sticky bottom bar). The ids are
 * unique in the document here, and the wrapper stays the module boundary (the
 * [RawBar] pattern of #250): the activity never reaches into a bar's children
 * directly.
 *
 * #259: the bar carries no polish button any more — "polish again" is the Raw
 * bar's ✦ (the one pipeline).
 *
 * #288/#291 (owner decision Q1): the bar carries no ACCESS BUTTON either. A
 * TAP on the Polished text toggles it ([WorkbenchActivity]). Its actions live
 * here: Trash · Promote · Copy · Share pair.
 *
 * #295 (option A of the sketch): the root is a `ui/FlexRow` (`wrap=false`,
 * `justify-content: space-between`) with fixed 48-dp children — no `0dp`/weight
 * columns any more, no green pill: the bar carries the opaque page colour
 * `@color/surface` as its sticky mask. #296: the five flat children are Trash ·
 * Promote · Copy · share pick · share direct (no share module any more); the
 * share pair is resolved from THIS bar's own root.
 */
internal class PolishedBar(private val root: View) {

    private val trash: ImageButton = root.findViewById(R.id.polished_bar_trash)
    private val promote: ImageButton = root.findViewById(R.id.polished_bar_promote)
    private val copy: ImageButton = root.findViewById(R.id.polished_bar_copy)

    /**
     * #264: the share pair of this copy — the glyph (chooser) and the
     * remembered app's logo (direct send). Public because the activity paints
     * the target on both pairs (#291). Its tint is adopted from [trash], so
     * the colour stays where it is declared (the layout's
     * `?android:attr/textColorPrimary`).
     */
    val share = SharePair(
        pick = root.findViewById(R.id.bar_share_pick),
        direct = root.findViewById(R.id.bar_share_direct),
        tintSource = trash,
    )

    /**
     * The bar itself. Public for the two structural uses the activity owns:
     * the sticky copy's measured height and top (#266 — [ui.StickyBars] reads
     * them from the real layout on every scroll and layout pass) and its
     * Z-lift above the field it sticks over.
     */
    val view: View get() = root

    /**
     * Binds the four actions of this copy (Trash, Promote, Copy, Share — the
     * last one a PAIR since #264). #288: no access button to bind — the
     * Polished field toggles on a tap on its own text.
     */
    fun bind(
        onTrash: () -> Unit,
        onPromote: () -> Unit,
        onCopy: () -> Unit,
        onShare: () -> Unit,
        onShareDirect: () -> Unit,
    ) {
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
