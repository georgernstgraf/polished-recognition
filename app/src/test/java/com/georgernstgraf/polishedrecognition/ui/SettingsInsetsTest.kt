package com.georgernstgraf.polishedrecognition.ui

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.georgernstgraf.polishedrecognition.R
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * #317: the seven Settings/Help activities wire the shared inset listener onto
 * their root. The dispatch sequence proves the full contract: system bars
 * alone, system bars + IME together (IME wins the bottom), the IME gone again
 * (bottom returns to the system-bar value) and redispatch idempotency.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34, 35])
class SettingsInsetsTest {

    @Before
    fun setUp() {
        Toasts.cancelAll()
        SettingsDraft.clear()
    }

    @After
    fun tearDown() {
        SettingsDraft.clear()
    }

    private fun dispatch(root: View, systemBars: Insets, ime: Insets = Insets.NONE) {
        val builder = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), systemBars)
        if (ime != Insets.NONE) builder.setInsets(WindowInsetsCompat.Type.ime(), ime)
        ViewCompat.dispatchApplyWindowInsets(root, builder.build())
    }

    private fun assertInsetSequence(
        activityClass: Class<out Activity>,
        rootId: Int,
        scrollable: Boolean = true,
    ) {
        val activity = Robolectric.buildActivity(activityClass).setup().get()
        val root = activity.findViewById<View>(rootId)
        // #317 (review B1/B2): the padded root of the six scrollable screens
        // is a FrameLayout with the ScrollView match_parent inside, so the
        // viewport shrinks by the padding (and the platform's own bring-into-
        // view clears the IME for focus and caret).
        if (scrollable) {
            assertThat(root).isInstanceOf(FrameLayout::class.java)
            val child = (root as ViewGroup).getChildAt(0)
            assertThat(child).isInstanceOf(ScrollView::class.java)
            assertThat(child.layoutParams.height).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
        }
        // The padded roots declare no padding in XML.
        assertThat(root.paddingTop).isEqualTo(0)
        assertThat(root.paddingBottom).isEqualTo(0)

        dispatch(root, Insets.of(0, 63, 0, 48))
        assertThat(root.paddingLeft).isEqualTo(0)
        assertThat(root.paddingTop).isEqualTo(63)
        assertThat(root.paddingRight).isEqualTo(0)
        assertThat(root.paddingBottom).isEqualTo(48)

        dispatch(root, Insets.of(0, 63, 0, 48), Insets.of(0, 0, 0, 900))
        assertThat(root.paddingTop).isEqualTo(63)
        assertThat(root.paddingBottom).isEqualTo(900)

        dispatch(root, Insets.of(0, 63, 0, 48))
        assertThat(root.paddingTop).isEqualTo(63)
        assertThat(root.paddingBottom).isEqualTo(48)

        dispatch(root, Insets.of(0, 63, 0, 48), Insets.of(0, 0, 0, 900))
        val before = listOf(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingBottom)
        dispatch(root, Insets.of(0, 63, 0, 48), Insets.of(0, 0, 0, 900))
        assertThat(
            listOf(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingBottom)
        ).isEqualTo(before)
        assertThat(root.paddingTop).isEqualTo(63)
        assertThat(root.paddingBottom).isEqualTo(900)
    }

    @Test
    fun `SettingsActivity applies the inset contract to its root`() {
        assertInsetSequence(SettingsActivity::class.java, R.id.settings_root)
    }

    @Test
    fun `AdvancedActivity applies the inset contract to its root`() {
        assertInsetSequence(AdvancedActivity::class.java, R.id.advanced_root)
    }

    @Test
    fun `DebuggingActivity applies the inset contract to its root`() {
        assertInsetSequence(DebuggingActivity::class.java, R.id.debugging_root)
    }

    @Test
    fun `OutputControlActivity applies the inset contract to its root`() {
        assertInsetSequence(OutputControlActivity::class.java, R.id.output_control_root)
    }

    @Test
    fun `PromptsActivity applies the inset contract to its root`() {
        assertInsetSequence(PromptsActivity::class.java, R.id.prompts_root)
    }

    @Test
    fun `ProvidersActivity applies the inset contract to its root`() {
        assertInsetSequence(ProvidersActivity::class.java, R.id.providers_root)
    }

    @Test
    fun `HelpActivity applies the inset contract to its root`() {
        assertInsetSequence(HelpActivity::class.java, R.id.help_webview, scrollable = false)
    }
}
