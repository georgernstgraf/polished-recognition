package com.georgernstgraf.polishedrecognition.ui

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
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
    fun `a navigation bar taller than the ime wins the bottom edge`() {
        val result = ActivityInsets.paddings(
            base,
            systemBars = Insets.of(0, 0, 0, 48),
            displayCutout = Insets.NONE,
            ime = Insets.of(0, 0, 0, 20),
        )

        assertThat(result.bottom).isEqualTo(16 + 48)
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

    /**
     * #317 (review B2): the padded root is a FrameLayout with the ScrollView
     * match_parent inside, so the ScrollView shrinks by the insets padding and
     * the platform's own bring-into-view sees the real viewport: a rectangle
     * that lies in the IME padding area is scrolled above the keyboard bottom.
     */
    @Test
    fun `wrapped ScrollView viewport excludes the insets padding and brings a field above the ime`() {
        val context = RuntimeEnvironment.getApplication()
        val root = FrameLayout(context)
        val scroll = ScrollView(context)
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val spacer = View(context)
        column.addView(spacer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2000))
        val field = View(context)
        column.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 100))
        scroll.addView(
            column,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(
            scroll,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        root.setPadding(0, 63, 0, 400)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, 720, 1600)

        // The ScrollView is the real viewport: root height minus top/bottom padding.
        assertThat(scroll.height).isEqualTo(1600 - 63 - 400)
        assertThat(scroll.paddingTop).isEqualTo(0)
        assertThat(scroll.paddingBottom).isEqualTo(0)

        // The field spans column y 2000..2100 — inside what would have been
        // the IME padding area on the old ScrollView-root structure.
        val brought = scroll.requestChildRectangleOnScreen(
            column, Rect(0, 2000, 720, 2100), true
        )

        assertThat(brought).isTrue()
        assertThat(scroll.scrollY).isEqualTo(2100 - scroll.height)
        // Screen coordinate of the field's bottom edge: root paddingTop plus
        // the scrolled position — exactly the keyboard top (root height - IME).
        val screenBottomOfField = 63 + 2100 - scroll.scrollY
        assertThat(screenBottomOfField).isEqualTo(1600 - 400)
    }
}
