package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #329: the pure truth table of the Help WebView restore decision.
 *
 * Restoring the saved WebView state is allowed only when a WebView state is
 * present and the page was loaded under the same night mode; a live
 * day/night switch must load the page fresh with the new `?theme=`.
 */
class HelpStatePolicyTest {

    @Test
    fun `a saved state with the same night mode is restored`() {
        assertThat(HelpStatePolicy.shouldRestore(true, savedNight = false, currentNight = false)).isTrue()
        assertThat(HelpStatePolicy.shouldRestore(true, savedNight = true, currentNight = true)).isTrue()
    }

    @Test
    fun `no saved WebView state never restores`() {
        assertThat(HelpStatePolicy.shouldRestore(false, savedNight = false, currentNight = false)).isFalse()
        assertThat(HelpStatePolicy.shouldRestore(false, savedNight = null, currentNight = false)).isFalse()
    }

    @Test
    fun `a changed night mode loads fresh`() {
        assertThat(HelpStatePolicy.shouldRestore(true, savedNight = false, currentNight = true)).isFalse()
        assertThat(HelpStatePolicy.shouldRestore(true, savedNight = true, currentNight = false)).isFalse()
    }

    @Test
    fun `a saved bundle without the night marker loads fresh`() {
        assertThat(HelpStatePolicy.shouldRestore(true, savedNight = null, currentNight = false)).isFalse()
        assertThat(HelpStatePolicy.shouldRestore(true, savedNight = null, currentNight = true)).isFalse()
    }
}
