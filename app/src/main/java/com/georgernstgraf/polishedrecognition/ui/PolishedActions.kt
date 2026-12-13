package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.ImageButton
import com.georgernstgraf.polishedrecognition.R

/**
 * #288 — the two POLISHED actions of the SEAM bar: ✕ clear and ⇧ promote.
 *
 * The owner flattened the Workbench to three bars, and the seam bar between
 * the two fields is the Raw bar's head and action row plus exactly these two
 * buttons (`layout/workbench_bar_middle.xml`: `middle_bar_trash`,
 * `middle_bar_promote`, beside the included `raw_bar_actions`). They are the
 * same two actions the bottom Polished bar still carries — the same ids' worth
 * of behaviour, bound to the same handlers — so they live in their own tiny
 * wrapper instead of a second copy of the rule inside the activity.
 *
 * It is a view wrapper with no rule of its own (the [PolishedBar]/[RawBar]
 * pattern of #250/#251): WHICH of the two is enabled comes from
 * [WorkbenchActions.Actions] — [WorkbenchActions.Actions.clearPolished] and
 * [WorkbenchActions.Actions.promote] — and the handler is the activity's
 * (`::emptyPolished`, `::promotePolished`), never a second implementation.
 */
internal class PolishedActions(root: View) {

    private val trash: ImageButton = root.findViewById(R.id.middle_bar_trash)
    private val promote: ImageButton = root.findViewById(R.id.middle_bar_promote)

    /** Binds the two Polished handlers of the seam bar. */
    fun bind(onTrash: () -> Unit, onPromote: () -> Unit) {
        trash.setOnClickListener { onTrash() }
        promote.setOnClickListener { onPromote() }
    }

    /**
     * Applies the page's enable state — the SAME two flags the bottom bar's
     * bin and arrow receive, so the seam never contradicts the bar.
     */
    fun apply(actions: WorkbenchActions.Actions) {
        trash.isEnabled = actions.clearPolished
        promote.isEnabled = actions.promote
    }
}
