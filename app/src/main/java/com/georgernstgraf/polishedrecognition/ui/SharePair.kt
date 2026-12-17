package com.georgernstgraf.polishedrecognition.ui

import android.graphics.drawable.Drawable
import android.widget.ImageButton
import android.widget.ImageView
import androidx.core.view.isVisible
import com.georgernstgraf.polishedrecognition.R

/**
 * #264/#295: the share PAIR of a field bar — two buttons, two meanings
 * (epic #249, rule 12):
 *  - the GLYPH always opens the app chooser — the share path of #244, unchanged;
 *  - the slot beside it sends the same text straight to the app the user
 *    picked last time. #270: the slot NEVER disappears — before the first
 *    choice it wears the DUMMY (`ic_share_target_placeholder`, the paper
 *    airplane since #295), and when Android no longer resolves the app the
 *    activity forgets the target and re-renders (the dummy returns, the picker
 *    stays one tap away).
 *
 * #295: the pair takes its two buttons directly — the Raw pill has them as
 * flat sketch siblings in `workbench_bar_raw.xml`, the Polished bar still
 * includes the module `workbench_bar_share.xml`. Either way the ids
 * `bar_share_pick`/`bar_share_direct` exist twice in the document, so the bar
 * classes (`RawBar`/`PolishedBar`) hand in the buttons resolved from their OWN
 * bar root — never from the activity root. The column/weight arrangement of
 * #265 is gone (option A: fixed 48-dp buttons, no columns).
 *
 * The tint is the bar's, not this file's: the constructor copies the
 * `imageTintList` of an action button of the bar that owns this copy (the
 * [FieldToggle] rule of #253). Only the glyph is ever tinted: a foreign app's
 * logo — and its placeholder — keep their own colours (rule R2/N2).
 */
internal class SharePair(
    private val pick: ImageButton,
    private val direct: ImageButton,
    tintSource: ImageView,
) {

    init {
        pick.imageTintList = tintSource.imageTintList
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
     * hides. The placeholder stays untinted like the logo (its colour lives
     * in the drawable). The glyph is untouched either way: the picker is the
     * fallback, and it is never the logo.
     *
     * #270 (finding 14): a real logo is PINNED to the icon area (the 48-dp
     * button minus its 8-dp padding = 32 dp) whenever its bounds are empty
     * or larger — an oversized launcher drawable (an `AdaptiveIconDrawable`
     * has no fixed intrinsic size) can never paint past the button.
     */
    fun showTarget(icon: Drawable?) {
        if (icon == null) {
            direct.setImageResource(R.drawable.ic_share_target_placeholder)
        } else {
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
    }

    companion object {
        /**
         * #270 (finding 14): the icon area inside the button — the 48-dp
         * square minus the 8-dp padding on each side (`workbench_bar_share.xml`).
         */
        private const val ICON_DP = 48 - 2 * 8
    }
}
