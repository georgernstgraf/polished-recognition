package com.georgernstgraf.polishedrecognition.ui

/**
 * #329: the pure restore decision for [HelpActivity]'s WebView.
 *
 * The Activity saves the WebView's own state (`WebView.saveState`) plus the
 * night mode it loaded the page with. On recreation the saved WebView state is
 * restored ONLY when the night mode is unchanged: a live day/night switch
 * recreates the Activity with the same `savedInstanceState`, and restoring the
 * old page would show it with the stale `?theme=` parameter. In that case the
 * page is loaded fresh with the new theme (the scroll position is deliberately
 * not carried across a theme switch).
 */
object HelpStatePolicy {

    /**
     * @param hasSavedState whether the saved bundle carries a WebView state
     * @param savedNight the night mode recorded when the page was loaded
     *        (`null` when the bundle has no marker — e.g. a foreign bundle)
     * @param currentNight the night mode of the current configuration
     */
    fun shouldRestore(
        hasSavedState: Boolean,
        savedNight: Boolean?,
        currentNight: Boolean,
    ): Boolean = hasSavedState && savedNight != null && savedNight == currentNight
}
