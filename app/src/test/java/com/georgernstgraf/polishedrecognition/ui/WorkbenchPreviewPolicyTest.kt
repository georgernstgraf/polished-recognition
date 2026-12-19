package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * The preview cap arithmetic — pure, never Robolectric text measurement
 * (`pitfalls/testing.md`).
 *
 * #302 Q5: seven visible lines are the floor in every collapsed state; both
 * collapsed grow equally, capped by natural text height, leftover to the
 * other field; one expanded leaves the collapsed one the rest to the window
 * bottom; never 0; fixed point (N10).
 */
class WorkbenchPreviewPolicyTest {

    private val line = 41
    private val pad = 24
    private val base = 7 * line + pad // 311

    @Test
    fun `the seven-line floor is capPx and is never zero`() {
        assertThat(WorkbenchPreviewPolicy.PREVIEW_MAX_LINES).isEqualTo(7)
        assertThat(WorkbenchPreviewPolicy.capPx(line, pad)).isEqualTo(base)
        assertThat(WorkbenchPreviewPolicy.capPx(line, 0)).isEqualTo(287)
        assertThat(WorkbenchPreviewPolicy.capPx(0, pad)).isEqualTo(24)
        assertThat(WorkbenchPreviewPolicy.capPx(-3, pad)).isEqualTo(24)
        assertThat(WorkbenchPreviewPolicy.capPx(41, -8)).isEqualTo(287)
        assertThat(WorkbenchPreviewPolicy.capPx(0, 0)).isAtLeast(1)
    }

    @Test
    fun `both collapsed grow equally from the seven-line floor when both texts are long`() {
        // Free combined = 2000 - 16 - 400 - 20 = 1564; extra = 1564 - 622 = 942.
        val caps = WorkbenchPreviewPolicy.bothCollapsedCaps(
            windowHeightPx = 2000,
            contentPaddingBottomPx = 16,
            rawPreviewTopPx = 400,
            betweenPx = 20,
            rawLineHeightPx = line,
            rawPaddingPx = pad,
            rawNaturalPx = 5000,
            polishedLineHeightPx = line,
            polishedPaddingPx = pad,
            polishedNaturalPx = 5000,
        )
        assertThat(caps.rawPx).isEqualTo(base + 942 - 942 / 2)
        assertThat(caps.polishedPx).isEqualTo(base + 942 / 2)
        assertThat(caps.rawPx + caps.polishedPx).isEqualTo(1564)
        assertThat(caps.rawPx - caps.polishedPx).isAtMost(1)
    }

    @Test
    fun `the odd extra pixel goes to the raw preview and both stay simultaneous`() {
        // Free = 1500 - 0 - 400 - 20 = 1080; extra = 1080 - 622 = 458.
        val caps = WorkbenchPreviewPolicy.bothCollapsedCaps(
            windowHeightPx = 1500,
            contentPaddingBottomPx = 0,
            rawPreviewTopPx = 400,
            betweenPx = 20,
            rawLineHeightPx = line,
            rawPaddingPx = pad,
            rawNaturalPx = 5000,
            polishedLineHeightPx = line,
            polishedPaddingPx = pad,
            polishedNaturalPx = 5000,
        )
        assertThat(caps.rawPx).isEqualTo(base + 229)
        assertThat(caps.polishedPx).isEqualTo(base + 229)
        // An odd extra with a free amount of 1081.
        val odd = WorkbenchPreviewPolicy.bothCollapsedCaps(
            windowHeightPx = 1501,
            contentPaddingBottomPx = 0,
            rawPreviewTopPx = 400,
            betweenPx = 20,
            rawLineHeightPx = line,
            rawPaddingPx = pad,
            rawNaturalPx = 5000,
            polishedLineHeightPx = line,
            polishedPaddingPx = pad,
            polishedNaturalPx = 5000,
        )
        assertThat(odd.rawPx).isEqualTo(base + 230)
        assertThat(odd.polishedPx).isEqualTo(base + 229)
    }

    @Test
    fun `a short field leaves its unused share to the other field`() {
        // Extra 942 over the two bases; polished natural only 10 lines
        // (growth cap 3 * 41 = 123) — the rest falls to raw.
        val polishedNatural = 10 * line + pad
        val caps = WorkbenchPreviewPolicy.bothCollapsedCaps(
            windowHeightPx = 2000,
            contentPaddingBottomPx = 16,
            rawPreviewTopPx = 400,
            betweenPx = 20,
            rawLineHeightPx = line,
            rawPaddingPx = pad,
            rawNaturalPx = 5000,
            polishedLineHeightPx = line,
            polishedPaddingPx = pad,
            polishedNaturalPx = polishedNatural,
        )
        assertThat(caps.polishedPx).isEqualTo(polishedNatural)
        assertThat(caps.rawPx).isEqualTo(base + 942 - (polishedNatural - base))
        assertThat(caps.rawPx + caps.polishedPx).isEqualTo(1564)
    }

    @Test
    fun `a field shorter than seven lines keeps the seven-line floor and gives the rest away`() {
        val caps = WorkbenchPreviewPolicy.bothCollapsedCaps(
            windowHeightPx = 2000,
            contentPaddingBottomPx = 0,
            rawPreviewTopPx = 400,
            betweenPx = 20,
            rawLineHeightPx = line,
            rawPaddingPx = pad,
            rawNaturalPx = 2 * line + pad,
            polishedLineHeightPx = line,
            polishedPaddingPx = pad,
            polishedNaturalPx = 5000,
        )
        assertThat(caps.rawPx).isEqualTo(base)
        assertThat(caps.polishedPx).isEqualTo(base + (2000 - 400 - 20 - 2 * base))
    }

    @Test
    fun `a small window keeps the seven-line floor for both and never shrinks to the old two-line floor`() {
        val caps = WorkbenchPreviewPolicy.bothCollapsedCaps(
            windowHeightPx = 500,
            contentPaddingBottomPx = 16,
            rawPreviewTopPx = 400,
            betweenPx = 20,
            rawLineHeightPx = line,
            rawPaddingPx = pad,
            rawNaturalPx = 5000,
            polishedLineHeightPx = line,
            polishedPaddingPx = pad,
            polishedNaturalPx = 5000,
        )
        assertThat(caps.rawPx).isEqualTo(base)
        assertThat(caps.polishedPx).isEqualTo(base)
        // Both are above 0 — MaxHeightScrollView reads 0 as uncapped.
        assertThat(caps.rawPx).isGreaterThan(0)
        assertThat(caps.polishedPx).isGreaterThan(0)
    }

    @Test
    fun `one expanded gives the collapsed preview the rest to the window bottom`() {
        // Raw expanded, polished collapsed: rest = 1600 - 16 - 700 = 884.
        assertThat(
            WorkbenchPreviewPolicy.polishedCollapsedWithRawExpandedCap(
                windowHeightPx = 1600,
                contentPaddingBottomPx = 16,
                polishedPreviewTopPx = 700,
                polishedLineHeightPx = line,
                polishedPaddingPx = pad,
            )
        ).isEqualTo(884)
        // Less than seven lines left: the floor wins.
        assertThat(
            WorkbenchPreviewPolicy.polishedCollapsedWithRawExpandedCap(
                windowHeightPx = 800,
                contentPaddingBottomPx = 16,
                polishedPreviewTopPx = 700,
                polishedLineHeightPx = line,
                polishedPaddingPx = pad,
            )
        ).isEqualTo(base)
        // A preview below the window never yields 0.
        assertThat(
            WorkbenchPreviewPolicy.polishedCollapsedWithRawExpandedCap(
                windowHeightPx = 0,
                contentPaddingBottomPx = 0,
                polishedPreviewTopPx = 0,
                polishedLineHeightPx = 0,
                polishedPaddingPx = 0,
            )
        ).isAtLeast(1)
    }

    @Test
    fun `polished expanded gives raw the rest above the open field without its own height`() {
        // rest = 1600 - 16 - 300 - 20 - 400 = 864.
        assertThat(
            WorkbenchPreviewPolicy.rawCollapsedWithPolishedExpandedCap(
                windowHeightPx = 1600,
                contentPaddingBottomPx = 16,
                rawPreviewTopPx = 300,
                betweenPx = 20,
                polishedFieldHeightPx = 400,
                rawLineHeightPx = line,
                rawPaddingPx = pad,
            )
        ).isEqualTo(864)
        // Too little room: the seven-line floor holds.
        assertThat(
            WorkbenchPreviewPolicy.rawCollapsedWithPolishedExpandedCap(
                windowHeightPx = 600,
                contentPaddingBottomPx = 16,
                rawPreviewTopPx = 300,
                betweenPx = 20,
                polishedFieldHeightPx = 400,
                rawLineHeightPx = line,
                rawPaddingPx = pad,
            )
        ).isEqualTo(base)
    }

    /**
     * N10: feeding the freshly laid-out height back into the formula (the
     * Polished field moved down by the Raw cap) must reproduce the identical
     * cap — the formula uses the Raw preview's top and the open field's
     * height, never the field's page position.
     */
    @Test
    fun `the polished-expanded raw cap is a fixed point`() {
        val rawTop = 300
        val between = 20
        val polishedHeight = 400
        val first = WorkbenchPreviewPolicy.rawCollapsedWithPolishedExpandedCap(
            windowHeightPx = 1600,
            contentPaddingBottomPx = 16,
            rawPreviewTopPx = rawTop,
            betweenPx = between,
            polishedFieldHeightPx = polishedHeight,
            rawLineHeightPx = line,
            rawPaddingPx = pad,
        )
        // The polished field's new page position contains the raw cap:
        // rawTop + cap + between — a naive formula would subtract it again.
        val newPolishedFieldTop = rawTop + first + between
        val second = WorkbenchPreviewPolicy.rawCollapsedWithPolishedExpandedCap(
            windowHeightPx = 1600,
            contentPaddingBottomPx = 16,
            rawPreviewTopPx = rawTop,
            betweenPx = between,
            polishedFieldHeightPx = polishedHeight,
            rawLineHeightPx = line,
            rawPaddingPx = pad,
        )
        assertThat(second).isEqualTo(first)
        // And the resulting layout still ends at the window bottom:
        assertThat(newPolishedFieldTop + polishedHeight)
            .isEqualTo(1600 - 16)
        assertThat(first).isEqualTo(864)
    }
}
