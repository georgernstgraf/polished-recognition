package com.georgernstgraf.polishedrecognition.ui

import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import com.georgernstgraf.polishedrecognition.R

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
 */
internal class SharePair(root: View, tintSource: ImageView) {

    /** The one always-present button: the share glyph in the bar's tint. */
    private val pick: ImageButton = root.findViewById(R.id.bar_share_pick)

    /** The remembered-app button: starts GONE, gets the logo and the chip. */
    private val direct: ImageButton = root.findViewById(R.id.bar_share_direct)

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
     * Paints the remembered app's logo — or hides the direct button entirely
     * ([icon] `null`: nothing shared yet, or no icon for the remembered
     * package). The glyph is untouched either way: the picker is the fallback,
     * and it is never the logo.
     */
    fun showTarget(icon: Drawable?) {
        if (icon == null) {
            direct.setImageDrawable(null)
            direct.visibility = View.GONE
            return
        }
        direct.setImageDrawable(icon)
        // R2/N2: the logo keeps its own colours — the one-colour silhouette
        // of a tinted foreign icon is never acceptable.
        direct.imageTintList = null
        direct.visibility = View.VISIBLE
    }
}
