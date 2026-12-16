package com.georgernstgraf.polishedrecognition.service

import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat

/**
 * #157/#216: the IME window keeps its content clear of the navigation bar
 * and the display cutout.
 *
 * Up to Android 14 the platform applied the navigation bar inset to the IME
 * content itself, so the keyboard layout could ignore insets completely
 * (verified on API 31: the IME window frame reaches the display bottom, the
 * content does not). From Android 15 (API 35) the IME window is laid out
 * edge-to-edge and the content must handle the insets — otherwise the bottom
 * control row is drawn underneath the navigation bar, where the system
 * buttons are (verified on API 35: IME window `[0,2058][1080,2400]`,
 * navigation bar `[0,2274][1080,2400]`).
 *
 * #216: a Samsung Galaxy S23 on One UI (Android 15+, 3-button navigation)
 * reports a navigation-bar inset that is zero or smaller than the bar One UI
 * draws while a keyboard is shown. The bottom floor is therefore the
 * window-relative navigation-bar inset taken from
 * `getInsetsIgnoringVisibility(navigationBars())`: AOSP computes it from the
 * SAME source frame as the visible inset (`InsetsState.java:128, 145–159`,
 * `relativeFrameMax = window frame, ignoreVisibility = true`) and only skips
 * the visibility check, so it is always measured against the IME window
 * itself — portrait 3-button 126 dp-px (a no-op vs the visible nav inset),
 * gesture 63, landscape 3-button / "window already placed above the bar" 0.
 * It is merged per side with `max` against the visible navigation-bar inset
 * and the display cutout.
 *
 * Deliberately NOT padding inputs (diagnostic-only, logged as `insetSources`):
 * - `mandatorySystemGestures` (measured 84 px > nav 63 px in gesture mode —
 *   would add 21 px of dead space),
 * - `tappableElement` (would grow over the gesture inset),
 * - `currentWindowMetrics.windowInsets` (the inset a MATCH_PARENT window would
 *   have — display-wide: landscape cutout left 136 / nav right 126 against
 *   dispatched zeros would double-pad the sides),
 * - the `navigation_bar_height` / `_landscape` resource values (a resource
 *   floor would leave dead space on an OEM that puts the window above the bar
 *   and dispatches zeros).
 *
 * The padding is always computed from the XML base paddings plus the current
 * insets — never from the previous view padding — because insets are
 * dispatched repeatedly (show, split, rotation, theme changes) and a growing
 * padding would eat the keyboard alive. A platform that already inset the
 * content reports the consumed inset as zero, so the same rule is harmless
 * there.
 *
 * Known risk (accepted, documented in `pitfalls/ime-field.md`): in immersive
 * mode on API >= 35 `getInsetsIgnoringVisibility` reports the bar even while
 * it is hidden, so the IME could get bottom dead space there.
 */
object ImeWindowInsets {

    data class Paddings(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /**
     * Adds the system insets to [base].
     *
     * The visible navigation bar, the navigation bar reported while it is
     * hidden ([ignoringVisibilityNav], the #216 floor), and the display cutout
     * are merged per side with `max` instead of being summed: in landscape the
     * 3-button navigation bar sits where the cutout is, and adding both would
     * over-pad; the ignoring-visibility value is normally equal to the visible
     * one and must never double it.
     */
    fun paddings(
        base: Paddings,
        navigationBars: Insets,
        displayCutout: Insets,
        ignoringVisibilityNav: Insets = Insets.NONE,
    ): Paddings = Paddings(
        left = base.left + maxOf(
            navigationBars.left, displayCutout.left, ignoringVisibilityNav.left
        ),
        top = base.top + maxOf(
            navigationBars.top, displayCutout.top, ignoringVisibilityNav.top
        ),
        right = base.right + maxOf(
            navigationBars.right, displayCutout.right, ignoringVisibilityNav.right
        ),
        bottom = base.bottom + maxOf(
            navigationBars.bottom, displayCutout.bottom, ignoringVisibilityNav.bottom
        ),
    )

    /** Reads the paddings the layout declares, i.e. the value [apply] builds on. */
    fun baseOf(root: View) = Paddings(
        root.paddingLeft,
        root.paddingTop,
        root.paddingRight,
        root.paddingBottom
    )

    /**
     * Applies [base] plus the navigation-bar (visible and ignoring-visibility,
     * #216) and cutout insets to [root].
     *
     * The insets stay unconsumed: the IME window itself is still placed by the
     * platform from them.
     */
    fun apply(root: View, base: Paddings, insets: WindowInsetsCompat): Paddings {
        val target = paddings(
            base = base,
            navigationBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars()),
            displayCutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout()),
            ignoringVisibilityNav = insets.getInsetsIgnoringVisibility(
                WindowInsetsCompat.Type.navigationBars()
            ),
        )
        root.setPadding(target.left, target.top, target.right, target.bottom)
        return target
    }
}
