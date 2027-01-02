package com.georgernstgraf.polishedrecognition.ui.contrast

import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #161 — theme colour audit, LIGHT mode, numbers + mechanics. (#314)
 *
 * Measures every painted text view of SettingsActivity, CrashDialogActivity,
 * SettingsHintActivity, the IME layout and MicrophonePermissionActivity under the app theme
 * and under the OEM-shaped platform theme (`Theme_Material_Light`, whose `textColor*`
 * attributes are `@color` selectors — the OxygenOS shape that hid #160).
 *
 * #314 owner decision 1: readability is inherited from the system theme, so the
 * WCAG ratios are measured and printed for the owner checklist, not gated. The
 * mechanics stay gated ([ContrastGate]): every text view measured, no invisible
 * text, an unresolved background excused only on a platform `Button`.
 *
 * The night counterpart is [ThemeContrastAuditNightTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "notnight")
class ThemeContrastAuditTest {

    @Before
    fun setUp() {
        Toasts.cancelAll()
        ContrastMatrix.clearPrefs()
    }

    @After
    fun tearDown() {
        ContrastMatrix.clearPrefs()
    }

    @Test
    fun `light mode - numbers printed, mechanics gated`() {
        val results = listOf(ContrastMatrix.THEME_APP, ContrastMatrix.THEME_OEM)
            .flatMap { ContrastMatrix.audits(ContrastMatrix.MODE_LIGHT, it) }

        ContrastMatrix.writeReport(ContrastMatrix.MODE_LIGHT, results)
        ContrastGate.report(results)

        ContrastGate.assertWalkMatched(results)
        ContrastGate.assertNoInvisibleText(results)
        ContrastGate.assertUnmeasuredOnlyButtons(results)
        ContrastGate.assertOemRunsAreMeasured(results)
        ContrastGate.assertAppThemeGate(results)
    }
}
