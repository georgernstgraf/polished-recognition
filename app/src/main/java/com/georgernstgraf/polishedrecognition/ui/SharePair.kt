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
 * included by the Raw action row and the Polished bar, i.e. THREE times on the
 * page since #288 (Raw top, the seam bar, Polished bottom). Because they inflate
 * the same file, `bar_share_pick` and `bar_share_direct` exist once per bar:
 * this wrapper resolves them from its OWN root — one instance per bar, created
 * and owned by [RawBar]/[PolishedBar] (the #250/#251/#253 module pattern).
 *
 * Two buttons, two meanings (epic #249, rule 12):
 *  - the GLYPH always opens the app chooser — the share path of #244, unchanged;
 *  - the slot beside it sends the same text straight to the app the user
 *    picked last time. #270 (owner: "das icon ... fehlt auf allen 4 Leisten"):
 *    the slot NEVER disappears — before the first choice it wears the DUMMY
 *    (`ic_share_target_placeholder`, the darkened app silhouette), and when
 *    Android no longer resolves the app the activity forgets the target and
 *    re-renders (the dummy returns, the picker stays one tap away).
 *
 * The tint is the bar's, not this file's: the layout declares no colour (all
 * every bar pins `pill_content` since #270), the constructor copies the
 * `imageTintList` of an action button of the bar that owns this copy (the
 * [FieldToggle] rule of #253). Only the glyph is ever tinted: a foreign app's
 * logo — and its placeholder — keep their own colours (rule R2/N2).
 *
 * #265: the pair is also one COLUMN of its bar. Which width that column has
 * depends on the bar's arrangement (the Raw pill's wrap, the Polished bar's
 * even distribution), so both bar classes ask [distributeAsColumns] for it:
 * as columns, the pair spans one column per button — and #270 makes that
 * ALWAYS two (the dummy keeps the second slot alive; "one column per VISIBLE
 * button" is retired). A pair that spans two columns and holds one button
 * would leave the glyph floating in half a column.
 */
internal class SharePair(private val root: View, tintSource: ImageView) {

    /** The one always-present button: the share glyph in the bar's tint. */
    private val pick: ImageButton = root.findViewById(R.id.bar_share_pick)

    /**
     * The remembered-app button: starts on the #270 DUMMY, gets the real logo
     * on the first pick — and never goes away again.
     */
    private val direct: ImageButton = root.findViewById(R.id.bar_share_direct)

    /** The arrangement last asked for — re-applied when a button appears (#265). */
    private var columns = false

    /**
     * #265: called after the target changed (dummy → logo → dummy), so the
     * OWNING bar can re-apply its arrangement. #270: the slot count no longer
     * moves, but the bar classes keep the hook for the re-distribute.
     */
    var onButtonsChanged: (() -> Unit)? = null

    init {
        pick.imageTintList = tintSource.imageTintList
    }

    /** How many buttons this pair spans — #270: always both (glyph + slot). */
    fun visibleButtonCount(): Int = BUTTONS_PER_PAIR

    /**
     * #265: the pair as equal columns ([on]) or as natural 48-dp squares
     * (off — the one-row Raw pill). In column mode the pair spans one column
     * per button — #270: ALWAYS two — and each button fills one column; the
     * bar classes call this on every arrangement change, [showTarget] on
     * every target change.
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
     * Paints the remembered app's logo — or, with [icon] `null` (nothing
     * shared yet, no target, or no icon for the remembered package), the
     * #270 DUMMY (`ic_share_target_placeholder`). #270: the slot NEVER
     * hides — the owner wants the "share to the last app" place visible on
     * every bar from the first start, and a placeholder only needs to
     * say "an app logo will sit here", so it stays untinted like the logo
     * (its colour lives in the drawable). The glyph is untouched either way:
     * the picker is the fallback, and it is never the logo.
     *
     * #270 (finding 14): a real logo is PINNED to the icon area (the 48-dp
     * button minus its 8-dp padding = 32 dp) whenever its bounds are empty
     * or larger — an oversized launcher drawable (an `AdaptiveIconDrawable`
     * has no fixed intrinsic size) can never paint past the button. The
     * owner remembers the logo "was there before, it was just too large":
     * the pin is exactly that guarantee, in the same 32-dp size as today.
     */
    fun showTarget(icon: Drawable?) {
        if (icon == null) {
            // #270: the darkened app silhouette — a placeholder, never an
            // imitation logo.
            direct.setImageResource(R.drawable.ic_share_target_placeholder)
        } else {
            // #270 (finding 14): keep the logo inside the icon area.
            val iconPx = (ICON_DP * direct.resources.displayMetrics.density).toInt()
            if (icon.bounds.isEmpty ||
                icon.bounds.width() > iconPx || icon.bounds.height() > iconPx
            ) {
                icon.setBounds(0, 0, iconPx, iconPx)
            }
            direct.setImageDrawable(icon)
        }
        // R2/N2: a foreign app's logo — and its placeholder — keep their own
        // colours; the one-colour silhouette of a tinted icon is never
        // acceptable.
        direct.imageTintList = null
        direct.isVisible = true
        // #265: the bar re-applies its arrangement on a target change (the
        // slot count no longer moves, #270, but the distribute is idempotent).
        distributeAsColumns(columns)
        onButtonsChanged?.invoke()
    }

    companion object {
        /** The 48-dp square every bar button gets from `@style/WorkbenchIconButton` (#213). */
        private const val BUTTON_DP = 48

        /**
         * #270 (finding 14): the icon area inside the button — the 48-dp
         * square minus the 8-dp padding on each side (`workbench_bar_share.xml`).
         */
        private const val ICON_DP = BUTTON_DP - 2 * 8

        /** #270: the pair always spans both buttons — the dummy keeps the slot. */
        private const val BUTTONS_PER_PAIR = 2
    }
}
