package com.georgernstgraf.polishedrecognition.ui

import android.app.Activity
import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * #317: the edge-to-edge inset treatment for the seven Settings/Help screens
 * (`SettingsActivity`, `ProvidersActivity`, `PromptsActivity`,
 * `OutputControlActivity`, `AdvancedActivity`, `DebuggingActivity`,
 * `HelpActivity`).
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
 * **Structure (review round 1, B1/B2):** the padded root of the six
 * scrollable screens is a `FrameLayout` (`*_root`) that carries the insets
 * padding, with the `ScrollView` `match_parent` inside. The ScrollView
 * therefore shrinks to the real viewport instead of extending under the
 * keyboard, so the platform's own bring-into-view — focus, caret while typing
 * in a growing multiline field (`TextView.bringPointIntoView`), and a size
 * change — works against `getHeight()` without padding and clears the IME.
 * Padding on the ScrollView itself would be blind to
 * `computeScrollDeltaToGetChildRectOnScreen` (which uses `getHeight()` and
 * ignores padding), and a manual scroll helper would still miss the caret
 * path; the wrapper is correct by construction. `HelpActivity` has no
 * scrolling input, so its `WebView` root (`help_webview`) carries the padding
 * directly (verified: the WebView honours it).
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
}

/**
 * #317: installs the Workbench edge-to-edge pattern on a Settings/Help
 * activity root ([root] is the padded root view: the `*_root` FrameLayout on
 * the six scrollable screens, the WebView on Help). Named
 * `applyActivityInsets` to stay distinct from the Workbench's private
 * `applyEdgeToEdgeInsets()` until the two inset objects are merged.
 * [onInsetsApplied] runs after every padding update.
 */
fun Activity.applyActivityInsets(root: View, onInsetsApplied: () -> Unit = {}) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    val base = ActivityInsets.baseOf(root)
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
        ActivityInsets.apply(view, base, insets)
        onInsetsApplied()
        insets
    }
}
