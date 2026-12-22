package com.georgernstgraf.polishedrecognition.ui

import android.app.Activity
import android.graphics.Rect
import android.view.View
import android.widget.ScrollView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * #317: the edge-to-edge inset treatment for the six Settings/Help screens
 * (`SettingsActivity`, `ProvidersActivity`, `PromptsActivity`,
 * `OutputControlActivity`, `AdvancedActivity`, `HelpActivity`).
 *
 * The arithmetic is the #169 Workbench pattern ([WorkbenchInsets] is the
 * template) applied to these screens; the rules are the same:
 *
 *  - the paddings are always rebuilt from the layout's XML base paddings,
 *    never from the current view padding (insets are dispatched repeatedly),
 *  - system bars and display cutout are merged per side with `max`, not
 *    summed (in landscape they occupy the same edge),
 *  - the IME inset shares the bottom edge with the navigation bar, so the
 *    content clears whichever is larger.
 *
 * No SDK gate: the Workbench pattern runs on every API level. On API 29–34
 * the bars stay opaque (the theme sets no bar colours; `Theme.DeviceDefault`
 * keeps its defaults), just like the Workbench.
 *
 * [WorkbenchInsets] stays in place for the Workbench until a separate cleanup
 * round merges the two small pure objects.
 */
object ActivityInsets {

    data class Paddings(val left: Int, val top: Int, val right: Int, val bottom: Int)

    fun paddings(
        base: Paddings,
        systemBars: Insets,
        displayCutout: Insets,
        ime: Insets,
    ): Paddings = Paddings(
        left = base.left + maxOf(systemBars.left, displayCutout.left),
        top = base.top + maxOf(systemBars.top, displayCutout.top),
        right = base.right + maxOf(systemBars.right, displayCutout.right),
        bottom = base.bottom + maxOf(systemBars.bottom, displayCutout.bottom, ime.bottom),
    )

    /** Reads the paddings the layout declares, i.e. the value [paddings] builds on. */
    fun baseOf(root: View) = Paddings(
        root.paddingLeft,
        root.paddingTop,
        root.paddingRight,
        root.paddingBottom
    )

    /**
     * Computes the paddings from [base] and the dispatched [insets], writes
     * them onto [root] and returns the target. The insets stay unconsumed.
     */
    fun apply(root: View, base: Paddings, insets: WindowInsetsCompat): Paddings {
        val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        val displayCutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        val target = paddings(base, systemBars, displayCutout, ime)
        root.setPadding(target.left, target.top, target.right, target.bottom)
        return target
    }

    /**
     * #317 (B1): keeps a focused field above the IME. Once
     * `setDecorFitsSystemWindows(window, false)` is active the platform does
     * not resize the window for the keyboard, so the IME arrives as root
     * padding. A `ScrollView` cannot bring the focused field into view on its
     * own there: `computeScrollDeltaToGetChildRectOnScreen` computes with
     * `getHeight()` and ignores padding, so a field inside `paddingBottom`
     * counts as visible. This helper does the padding-aware arithmetic
     * instead: the visible content bottom is `height - paddingTop -
     * paddingBottom`, and `ScrollView.scrollBy` clamps to the scroll range.
     */
    fun revealFocused(scrollView: ScrollView) {
        val focus = scrollView.findFocus() ?: return
        if (focus === scrollView) return
        val rect = Rect()
        focus.getDrawingRect(rect)
        scrollView.offsetDescendantRectToMyCoords(focus, rect)
        val visibleTop = scrollView.scrollY
        val visibleBottom = visibleTop + scrollView.height -
            scrollView.paddingTop - scrollView.paddingBottom
        val delta = when {
            rect.bottom > visibleBottom -> rect.bottom - visibleBottom
            rect.top < visibleTop -> rect.top - visibleTop
            else -> 0
        }
        if (delta != 0) scrollView.scrollBy(0, delta)
    }
}

/**
 * #317: installs the Workbench edge-to-edge pattern on a Settings/Help
 * activity root. [onInsetsApplied] runs after every padding update (the four
 * input screens use it to keep the focused field above the keyboard via
 * [ActivityInsets.revealFocused]).
 */
fun Activity.applyEdgeToEdgeInsets(root: View, onInsetsApplied: () -> Unit = {}) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    val base = ActivityInsets.baseOf(root)
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
        ActivityInsets.apply(view, base, insets)
        onInsetsApplied()
        insets
    }
}
