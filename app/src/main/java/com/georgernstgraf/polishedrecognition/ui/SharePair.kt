package com.georgernstgraf.polishedrecognition.ui

import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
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
 * #296: the pair takes its two buttons directly in BOTH bars — the Raw pill
 * and the Polished bar carry them as flat sketch siblings (no module
 * `workbench_bar_share.xml` any more). The ids `bar_share_pick`/
 * `bar_share_direct` therefore exist twice in the document, so the bar classes
 * (`RawBar`/`PolishedBar`) hand in the buttons resolved from their OWN bar
 * root — never from the activity root. The column/weight arrangement of #265
 * is gone (option A: fixed 48-dp buttons, no columns).
 *
 * The tint is the bar's, not this file's: the constructor copies the
 * `imageTintList` of an action button of the bar that owns this copy (the
 * [FieldToggle] rule of #253). A foreign app's logo keeps its own colours
 * (rule R2/N2, `imageTintList = null`); the monochrome placeholder is tinted
 * with the theme text role (#314: `?android:attr/textColorPrimary`, also
 * declared on `bar_share_direct` so the first frame is right).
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
     * hides. #314: the mono placeholder takes the theme text role
     * (`?android:attr/textColorPrimary`); a real logo stays untinted (R2/N2).
     * The glyph is untouched either way: the picker is the fallback, and it
     * is never the logo.
     *
     * #270 (finding 14) / #296: a real logo is PINNED to the 24-dp icon box of
     * the 48-dp button (no padding any more). `ImageView` re-bounds the
     * drawable to its content rect whenever it sets one — after the 8-dp
     * padding went away that would blow an intrinsicless logo up to 48 dp —
     * so the logo rides inside a [BoundedIcon] whose intrinsic size is the
     * 24-dp box and whose child bounds are centred in it. The placeholder is
     * a 24-dp vector in the same `centerInside` button; without extra code it
     * lands on the same visual size.
     */
    fun showTarget(icon: Drawable?) {
        if (icon == null) {
            direct.setImageResource(R.drawable.ic_share_target_placeholder)
            direct.imageTintList = direct.context.themeColorStateList(
                android.R.attr.textColorPrimary
            )
        } else {
            val iconPx = (ICON_DP * direct.resources.displayMetrics.density).toInt()
            direct.setImageDrawable(BoundedIcon(icon, iconPx))
            // R2/N2: a foreign app's logo keeps its own colours; the
            // one-colour silhouette of a tinted icon is never acceptable.
            direct.imageTintList = null
        }
        direct.isVisible = true
    }

    /**
     * #296: wraps a remembered app's logo (or any drawable whose intrinsic
     * size is missing or huge) so `ImageView`'s `centerInside` sees the
     * 24-dp box as its intrinsic size and the child is centred in it.
     */
    private class BoundedIcon(
        icon: Drawable,
        private val sizePx: Int,
    ) : DrawableWrapper(icon) {

        override fun getIntrinsicWidth(): Int = sizePx

        override fun getIntrinsicHeight(): Int = sizePx

        override fun onBoundsChange(bounds: Rect) {
            val side = minOf(bounds.width(), bounds.height(), sizePx)
            val left = bounds.left + (bounds.width() - side) / 2
            val top = bounds.top + (bounds.height() - side) / 2
            drawable?.setBounds(left, top, left + side, top + side)
        }
    }

    companion object {
        /**
         * #270 (finding 14) / #296: the icon box matches the other 24-dp bar
         * icons; the button's style scale (1.2×) applies on top of it.
         */
        private const val ICON_DP = 24
    }
}
