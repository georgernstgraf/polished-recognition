package com.georgernstgraf.polishedrecognition.ui

import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.georgernstgraf.polishedrecognition.R
import kotlin.math.roundToInt

/**
 * #264: the share PAIR of a field bar — `layout/workbench_bar_share.xml`,
 * included by BOTH bar modules, i.e. FOUR times on the page (Raw top/bottom,
 * Polished top/bottom). Because both bars inflate the same file, `bar_share_pick`
 * and `bar_share_direct` exist twice per bar type: this wrapper resolves them
 * from its OWN root — one instance per copy, created and owned by
 * [RawBar]/[PolishedBar] (the #250/#251/#253 module pattern).
 *
 * Two buttons, two meanings (epic #249, rule 12):
 *  - the GLYPH always opens the app chooser — the share path of #244, unchanged;
 *  - the APP LOGO beside it sends the same text straight to the app the user
 *    picked last time. It only exists AFTER that first choice: without a
 *    remembered target it is GONE, and when Android no longer resolves the app
 *    the activity forgets the target and re-renders (the picker stays).
 *
 * The tint is the bar's, not this file's: the layout declares no colour (the two
 * bars legitimately differ — `accent_on_red` on the red pill,
 * `textColorSecondary` on the neutral one), the constructor copies the
 * `imageTintList` of an action button of the bar that owns this copy (the
 * [FieldToggle] rule of #253). Only the glyph is ever tinted: a foreign app's
 * logo keeps its own colours on the chip (rule R2/N2).
 *
 * #265: the pair is also one COLUMN of its bar. Which width that column has
 * depends on the bar's arrangement (the Raw pill's wrap, the Polished bar's
 * even distribution), so both bar classes ask [distributeAsColumns] for it:
 * as columns, the pair spans one column per VISIBLE button — glyph alone while
 * nothing is remembered, glyph + logo afterwards (epic #249, wireframes D/E).
 * A pair that spans two columns and holds one button would leave the glyph
 * floating in half a column.
 */
internal class SharePair(private val root: View, tintSource: ImageView) {

    /** The one always-present button: the share glyph in the bar's tint. */
    private val pick: ImageButton = root.findViewById(R.id.bar_share_pick)

    /** The remembered-app button: starts GONE, gets the logo and the chip. */
    private val direct: ImageButton = root.findViewById(R.id.bar_share_direct)

    /** The arrangement last asked for — re-applied when a button appears (#265). */
    private var columns = false

    /**
     * #265: called after a button appeared or disappeared, so the OWNING bar can
     * re-decide its arrangement — a remembered logo adds a 48-dp column to the
     * fixed width the wrap rule plans with.
     */
    var onButtonsChanged: (() -> Unit)? = null

    init {
        pick.imageTintList = tintSource.imageTintList
    }

    /** How many buttons this pair currently shows — 1 (glyph) or 2 (glyph + logo). */
    fun visibleButtonCount(): Int = if (direct.isVisible) 2 else 1

    /**
     * #265: the pair as equal columns ([on]) or as natural 48-dp squares
     * (off — the one-row Raw pill). In column mode the pair spans one column
     * per visible button and each button fills one column; the bar classes
     * call this on every arrangement change, [showTarget] whenever a logo
     * appears or goes.
     */
    fun distributeAsColumns(on: Boolean) {
        columns = on
        setColumn(pick, on)
        setColumn(direct, on)
        val params = root.layoutParams as LinearLayout.LayoutParams
        params.width = if (on) 0 else ViewGroup.LayoutParams.WRAP_CONTENT
        params.weight = if (on) visibleButtonCount().toFloat() else 0f
        root.layoutParams = params
    }

    private fun setColumn(button: View, column: Boolean) {
        val params = button.layoutParams as LinearLayout.LayoutParams
        params.width =
            if (column) 0 else (BUTTON_DP * button.resources.displayMetrics.density).roundToInt()
        params.weight = if (column) 1f else 0f
        button.layoutParams = params
    }

    /**
     * Binds both buttons and their ONE enable state — the field's own share
     * flag ([WorkbenchActions.Actions.shareRaw] / `sharePolished`), never a
     * rule of this file.
     */
    fun bind(enabled: Boolean, pick: () -> Unit, direct: () -> Unit) {
        this.pick.setOnClickListener { pick() }
        this.direct.setOnClickListener { direct() }
        setEnabled(enabled)
    }

    /** Re-applies the field's share flag on every page change (`updateChrome`). */
    fun setEnabled(enabled: Boolean) {
        pick.isEnabled = enabled
        direct.isEnabled = enabled
    }

    /**
     * Paints the remembered app's logo — or hides the direct button entirely
     * ([icon] `null`: nothing shared yet, or no icon for the remembered
     * package). The glyph is untouched either way: the picker is the fallback,
     * and it is never the logo.
     */
    fun showTarget(icon: Drawable?) {
        if (icon == null) {
            direct.setImageDrawable(null)
            direct.isVisible = false
        } else {
            direct.setImageDrawable(icon)
            // R2/N2: the logo keeps its own colours — the one-colour silhouette
            // of a tinted foreign icon is never acceptable.
            direct.imageTintList = null
            direct.isVisible = true
        }
        // #265: the column weight follows the VISIBLE buttons — and the bar may
        // have to wrap differently now (one 48-dp column more or less).
        distributeAsColumns(columns)
        onButtonsChanged?.invoke()
    }

    companion object {
        /** The 48-dp square every bar button gets from `@style/WorkbenchIconButton` (#213). */
        private const val BUTTON_DP = 48
    }
}
