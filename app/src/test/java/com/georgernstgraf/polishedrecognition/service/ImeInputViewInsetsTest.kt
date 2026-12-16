package com.georgernstgraf.polishedrecognition.service

import android.view.LayoutInflater
import android.view.View
import android.view.ContextThemeWrapper
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.georgernstgraf.polishedrecognition.R
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.RuntimeEnvironment

/**
 * #157/#216: the real IME layout under dispatched window insets.
 *
 * On API 35 the window is edge-to-edge (verified on an emulator: IME window
 * `[0,2058][1080,2400]`, navigation bar `[0,2274][1080,2400]`), so the bottom
 * row is covered by the system buttons unless the root takes the inset. #216
 * adds the One UI case: the visible navigation inset is zero while the
 * ignoring-visibility navigation inset still reports the bar. This test drives
 * the same [ImeWindowInsets.apply] call the IME makes and fails if the padding
 * is dropped — or applied twice.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 34])
class ImeInputViewInsetsTest {

    private fun root(): View {
        val context = ContextThemeWrapper(
            RuntimeEnvironment.getApplication(),
            android.R.style.Theme_Material_Light
        )
        val view = LayoutInflater.from(context).inflate(R.layout.ime_voice_input, null)
        return view.findViewById(R.id.ime_root)
    }

    private fun insets(
        navigationBars: Insets = Insets.NONE,
        displayCutout: Insets = Insets.NONE,
        ignoringVisibilityNav: Insets? = null,
    ): WindowInsetsCompat {
        val builder = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), navigationBars)
            .setInsets(WindowInsetsCompat.Type.displayCutout(), displayCutout)
        if (ignoringVisibilityNav != null) {
            builder.setInsetsIgnoringVisibility(
                WindowInsetsCompat.Type.navigationBars(), ignoringVisibilityNav
            )
        }
        return builder.build()
    }

    @Test
    fun `three button navigation bar moves the bottom row above the system buttons`() {
        val root = root()
        val base = ImeWindowInsets.baseOf(root)

        ImeWindowInsets.apply(root, base, insets(navigationBars = Insets.of(0, 0, 0, 126)))

        assertThat(root.paddingBottom).isEqualTo(base.bottom + 126)
        assertThat(root.paddingLeft).isEqualTo(base.left)
        assertThat(root.paddingRight).isEqualTo(base.right)
    }

    @Test
    fun `repeated inset dispatch does not grow the padding`() {
        val root = root()
        val base = ImeWindowInsets.baseOf(root)
        val dispatched = insets(navigationBars = Insets.of(0, 0, 0, 126))

        ImeWindowInsets.apply(root, base, dispatched)
        val once = root.paddingBottom
        ImeWindowInsets.apply(root, base, dispatched)
        ImeWindowInsets.apply(root, base, dispatched)

        assertThat(root.paddingBottom).isEqualTo(once)
        assertThat(once).isEqualTo(base.bottom + 126)
    }

    @Test
    fun `hiding the navigation bar restores the declared padding`() {
        val root = root()
        val base = ImeWindowInsets.baseOf(root)
        ImeWindowInsets.apply(root, base, insets(navigationBars = Insets.of(0, 0, 0, 126)))

        ImeWindowInsets.apply(root, base, insets())

        assertThat(root.paddingBottom).isEqualTo(base.bottom)
    }

    @Test
    // #245: no API-29 leg. androidx's WindowInsetsCompat.Builder cannot express
    // a display-cutout inset on API 29 — the compat builder maps type masks
    // through WindowInsets.Builder#setInsets, which only exists from API 30
    // (api-versions: since="30"), so the cutout inset arrives as zero here.
    // The rules themselves run on 29 through the sibling tests; the cutout
    // dispatch is covered on 34 and on the API-29 emulator (matrix, #245).
    @Config(sdk = [34])
    fun `landscape cutout pads the sides`() {
        val root = root()
        val base = ImeWindowInsets.baseOf(root)

        ImeWindowInsets.apply(
            root, base,
            insets(
                navigationBars = Insets.of(0, 0, 126, 0),
                displayCutout = Insets.of(100, 0, 0, 0)
            )
        )

        assertThat(root.paddingLeft).isEqualTo(base.left + 100)
        assertThat(root.paddingRight).isEqualTo(base.right + 126)
    }

    @Test
    fun `the listener applies the same rule via dispatch`() {
        // Guards the wiring, not just the helper: the real listener path must
        // produce the inset-aware padding.
        val root = root()
        val base = ImeWindowInsets.baseOf(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
            ImeWindowInsets.apply(view, base, windowInsets)
            windowInsets
        }

        ViewCompat.dispatchApplyWindowInsets(
            root, insets(navigationBars = Insets.of(0, 0, 0, 126))
        )

        assertThat(root.paddingBottom).isEqualTo(base.bottom + 126)
    }

    @Test
    // #216 (N12): the ignoring-visibility dispatch is a compat Builder feature
    // that needs API 30+; the SDK-29 leg cannot express it (same caveat as the
    // cutout case above).
    @Config(sdk = [34, 35])
    fun `zero visible navigation inset with ignoring-visibility 126 lifts the bottom row`() {
        val root = root()
        val base = ImeWindowInsets.baseOf(root)

        ImeWindowInsets.apply(
            root, base,
            insets(ignoringVisibilityNav = Insets.of(0, 0, 0, 126))
        )

        assertThat(root.paddingBottom).isEqualTo(base.bottom + 126)
        assertThat(root.paddingLeft).isEqualTo(base.left)
        assertThat(root.paddingRight).isEqualTo(base.right)
    }

    @Test
    @Config(sdk = [34, 35])
    fun `repeated ignoring-visibility dispatch does not grow the padding`() {
        val root = root()
        val base = ImeWindowInsets.baseOf(root)
        val dispatched = insets(ignoringVisibilityNav = Insets.of(0, 0, 0, 126))

        ImeWindowInsets.apply(root, base, dispatched)
        val once = root.paddingBottom
        ImeWindowInsets.apply(root, base, dispatched)
        ImeWindowInsets.apply(root, base, dispatched)

        assertThat(root.paddingBottom).isEqualTo(once)
        assertThat(once).isEqualTo(base.bottom + 126)
    }

    @Test
    @Config(sdk = [34, 35])
    fun `landscape dispatch with zeros leaves the base padding`() {
        val root = root()
        val base = ImeWindowInsets.baseOf(root)

        ImeWindowInsets.apply(
            root, base,
            insets(
                navigationBars = Insets.of(0, 0, 0, 0),
                ignoringVisibilityNav = Insets.of(0, 0, 0, 0)
            )
        )

        assertThat(root.paddingBottom).isEqualTo(base.bottom)
    }

    @Test
    @Config(sdk = [34, 35])
    fun `base is restored when the ignoring-visibility inset goes away`() {
        val root = root()
        val base = ImeWindowInsets.baseOf(root)
        ImeWindowInsets.apply(
            root, base, insets(ignoringVisibilityNav = Insets.of(0, 0, 0, 126))
        )

        ImeWindowInsets.apply(root, base, insets(ignoringVisibilityNav = Insets.of(0, 0, 0, 0)))

        assertThat(root.paddingBottom).isEqualTo(base.bottom)
    }

    @Test
    // #216 (N3): the real service wiring, not just the helper — onCreateInputView
    // registers the listener on ime_root and the dispatch must reach the padding
    // and the trace.
    @Config(sdk = [35])
    fun `the real IME service wires the inset dispatch into padding and trace`() {
        val app = RuntimeEnvironment.getApplication()
        val logFile = File(app.getExternalFilesDir(null) ?: app.filesDir, "logs/ime-lifecycle.log")
        logFile.delete()
        val service = Robolectric.buildService(PolishedVoiceInputIME::class.java).create().get()
        try {
            val view = service.onCreateInputView()
            val root = view.findViewById<View>(R.id.ime_root)
            val base = ImeWindowInsets.baseOf(root)

            ViewCompat.dispatchApplyWindowInsets(
                root, insets(ignoringVisibilityNav = Insets.of(0, 0, 0, 126))
            )
            val expectedBottom = base.bottom + 126
            assertThat(root.paddingBottom).isEqualTo(expectedBottom)

            service.onInputViewDrawn()
            val lines = logFile.readLines()
            assertThat(lines.filter { it.contains("insets sdk=35") }).isNotEmpty()
            assertThat(lines.filter { it.contains("ignoreNav=0/0/126") }).isNotEmpty()
            assertThat(
                lines.filter {
                    it.contains("applied=${base.left}/${base.right}/$expectedBottom")
                }
            ).isNotEmpty()
            assertThat(lines.filter { it.contains("insetSources sdk=35") }).isNotEmpty()
        } finally {
            service.onDestroy()
        }
    }
}
