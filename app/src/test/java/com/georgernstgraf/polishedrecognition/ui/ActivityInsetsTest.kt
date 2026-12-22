package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * #317: the pure arithmetic of the Settings/Help inset helper — max per side,
 * never a sum, IME on the bottom edge, rebuilt from the XML base.
 */
@RunWith(RobolectricTestRunner::class)
class ActivityInsetsTest {

    private val base = ActivityInsets.Paddings(16, 16, 16, 16)

    private fun systemBarsInsets(
        systemBars: Insets,
        ime: Insets = Insets.NONE,
    ): WindowInsetsCompat = WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.systemBars(), systemBars)
        .setInsets(WindowInsetsCompat.Type.ime(), ime)
        .build()

    @Test
    fun `system bars are added to the base padding`() {
        val result = ActivityInsets.paddings(
            base,
            systemBars = Insets.of(0, 63, 0, 48),
            displayCutout = Insets.NONE,
            ime = Insets.NONE,
        )

        assertThat(result).isEqualTo(ActivityInsets.Paddings(16, 79, 16, 64))
    }

    @Test
    fun `the ime inset clears the keyboard when it is taller than the navigation bar`() {
        val result = ActivityInsets.paddings(
            base,
            systemBars = Insets.of(0, 0, 0, 48),
            displayCutout = Insets.NONE,
            ime = Insets.of(0, 0, 0, 900),
        )

        assertThat(result.bottom).isEqualTo(916)
    }

    @Test
    fun `bar and cutout on the same edge are merged with max, not summed`() {
        val result = ActivityInsets.paddings(
            base,
            systemBars = Insets.of(20, 0, 0, 0),
            displayCutout = Insets.of(88, 0, 0, 0),
            ime = Insets.NONE,
        )

        assertThat(result.left).isEqualTo(16 + 88)
    }

    @Test
    fun `repeated dispatch from the base never grows the padding`() {
        val first = ActivityInsets.paddings(
            base,
            systemBars = Insets.of(0, 63, 0, 48),
            displayCutout = Insets.NONE,
            ime = Insets.of(0, 0, 0, 900),
        )
        val second = ActivityInsets.paddings(
            base,
            systemBars = Insets.of(0, 63, 0, 48),
            displayCutout = Insets.NONE,
            ime = Insets.of(0, 0, 0, 900),
        )

        assertThat(second).isEqualTo(first)
    }

    @Test
    fun `apply writes base plus insets and repeated dispatch keeps the padding`() {
        val root = View(RuntimeEnvironment.getApplication())
        root.setPadding(16, 16, 16, 16)
        val declared = ActivityInsets.baseOf(root)

        val target = ActivityInsets.apply(
            root, declared, systemBarsInsets(Insets.of(0, 63, 0, 48), Insets.of(0, 0, 0, 900))
        )
        assertThat(target).isEqualTo(ActivityInsets.Paddings(16, 79, 16, 916))
        assertThat(root.paddingLeft).isEqualTo(16)
        assertThat(root.paddingTop).isEqualTo(79)
        assertThat(root.paddingRight).isEqualTo(16)
        assertThat(root.paddingBottom).isEqualTo(916)

        // #317: the base is captured once; redispatch does not grow the padding.
        ActivityInsets.apply(
            root, declared, systemBarsInsets(Insets.of(0, 63, 0, 48), Insets.of(0, 0, 0, 900))
        )
        assertThat(root.paddingTop).isEqualTo(79)
        assertThat(root.paddingBottom).isEqualTo(916)

        ActivityInsets.apply(root, declared, systemBarsInsets(Insets.of(0, 63, 0, 48)))
        assertThat(root.paddingTop).isEqualTo(79)
        assertThat(root.paddingBottom).isEqualTo(64)
    }
}
