package com.georgernstgraf.polishedrecognition.service

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * #304: the pause/resume indicator. The ring derives its 50 % alpha from the
 * passed foreground colour (`#xxyyzz` → `#xxyyzz80`, F2 — no second colour
 * role), the inner disc takes the state colour (red in RECORDING, foreground
 * in PAUSED) and the alpha breath; the ring itself is static.
 *
 * The draw test records the two `drawCircle` calls through a Canvas subclass
 * (a pure Robolectric shadow run, no NATIVE graphics — a NATIVE sandbox would
 * swap the fork-wide CaptureThreadGuard instance for the later default
 * sandbox, see `ForkWideCaptureShadows`): it asserts what is painted
 * (concentric ring + disc, stroke 1.6 in the 24-dp viewport, colours/alphas)
 * and that an ImageView tint is ignored (B1).
 */
@RunWith(RobolectricTestRunner::class)
class PauseIndicatorDrawableTest {

    private val fg = 0xFF123456.toInt()
    private val red = 0xFFD50000.toInt()

    private class Circle(
        val cx: Float,
        val cy: Float,
        val radius: Float,
        val colour: Int,
        val alpha: Int,
        val style: Paint.Style,
        val strokeWidth: Float,
    )

    private class RecordingCanvas : Canvas() {
        val circles = mutableListOf<Circle>()

        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {
            circles += Circle(
                cx, cy, radius, paint.color, paint.alpha, paint.style, paint.strokeWidth
            )
        }
    }

    @Test
    fun `the ring derives fifty percent alpha from any foreground colour`() {
        val drawable = PauseIndicatorDrawable(2f)
        drawable.setRingColour(fg)
        drawable.setRingColour(0xFFABCDEF.toInt())

        assertThat(drawable.ringColourValue).isEqualTo(0xFFABCDEF.toInt())
        assertThat(drawable.ringArgb).isEqualTo(0x80ABCDEF.toInt())
        // Changing the foreground again follows the derivation.
        drawable.setRingColour(0xFF000000.toInt())
        assertThat(drawable.ringArgb).isEqualTo(0x80000000.toInt())
        assertThat(drawable.ringArgb ushr 24).isEqualTo(0x80)
    }

    @Test
    fun `the inner disc takes the state colour and alpha`() {
        val drawable = PauseIndicatorDrawable(2f)
        drawable.setInnerColour(red)
        drawable.setInnerAlpha(0.3f)
        assertThat(drawable.innerColourValue).isEqualTo(red)
        assertThat(drawable.innerAlphaFactor).isEqualTo(0.3f)
        assertThat(drawable.innerArgb ushr 24).isEqualTo(77)

        // PAUSED: foreground colour at full opacity.
        drawable.setInnerColour(fg)
        drawable.setInnerAlpha(1f)
        assertThat(drawable.innerColourValue).isEqualTo(fg)
        assertThat(drawable.innerArgb).isEqualTo(fg)
    }

    @Test
    fun `the intrinsic size is the 24 dp viewport at the given density`() {
        assertThat(PauseIndicatorDrawable(1f).intrinsicWidth).isEqualTo(24)
        assertThat(PauseIndicatorDrawable(1f).intrinsicHeight).isEqualTo(24)
        assertThat(PauseIndicatorDrawable(2f).intrinsicWidth).isEqualTo(48)
        assertThat(PauseIndicatorDrawable(2f).intrinsicHeight).isEqualTo(48)
        assertThat(PauseIndicatorDrawable.VIEWPORT_DP).isEqualTo(24f)
        assertThat(PauseIndicatorDrawable.RING_STROKE_DP).isEqualTo(1.6f)
    }

    @Test
    fun `draws a static ring around the filled inner disc in the 24 dp viewport`() {
        val drawable = PauseIndicatorDrawable(10f)
        drawable.setRingColour(fg)
        drawable.setInnerColour(red)
        drawable.setInnerAlpha(0.5f)
        drawable.setBounds(0, 0, 240, 240)
        val canvas = RecordingCanvas()
        drawable.draw(canvas)

        assertThat(canvas.circles).hasSize(2)
        val ring = canvas.circles[0]
        val disc = canvas.circles[1]
        // Concentric in the centre; ring radius = 10.4 * (240 / 24) = 104.
        assertThat(ring.cx).isWithin(1e-3f).of(120f)
        assertThat(ring.cy).isWithin(1e-3f).of(120f)
        assertThat(ring.radius).isWithin(1e-3f).of(
            PauseIndicatorDrawable.RING_RADIUS_DP * 10f
        )
        assertThat(disc.cx).isEqualTo(ring.cx)
        assertThat(disc.cy).isEqualTo(ring.cy)
        assertThat(disc.radius).isWithin(1e-3f).of(
            PauseIndicatorDrawable.INNER_RADIUS_DP * 10f
        )
        // The ring: stroke 1.6 in the 24-dp viewport (16 px at scale 10),
        // foreground colour at 50 % alpha, static style.
        assertThat(ring.style).isEqualTo(Paint.Style.STROKE)
        assertThat(ring.radius).isGreaterThan(disc.radius)
        // Clear padding between the ring's inner edge and the inner disc.
        val gap = ring.radius - ring.strokeWidth / 2f - disc.radius
        assertThat(gap).isWithin(1e-3f).of(PauseIndicatorDrawable.INNER_PADDING_DP * 10f)
        assertThat(ring.strokeWidth).isWithin(1e-3f).of(16f)
        assertThat(ring.colour).isEqualTo(fg)
        assertThat(ring.alpha).isEqualTo(0x80)
        // The filled inner disc: red with the breath alpha (0.5 → 128).
        assertThat(disc.style).isEqualTo(Paint.Style.FILL)
        assertThat(disc.colour).isEqualTo(red)
        assertThat(disc.alpha).isEqualTo(128)
    }

    @Test
    fun `an image tint never recolours the ring or the inner disc`() {
        val drawable = PauseIndicatorDrawable(10f)
        drawable.setRingColour(fg)
        drawable.setInnerColour(fg)
        drawable.setInnerAlpha(1f)

        drawable.setTintList(ColorStateList.valueOf(Color.GREEN))
        drawable.setTint(Color.GREEN)
        drawable.setColorFilter(PorterDuffColorFilter(Color.GREEN, PorterDuff.Mode.SRC_IN))
        assertThat(drawable.ringArgb).isEqualTo(0x80123456.toInt())
        assertThat(drawable.innerArgb).isEqualTo(0xFF123456.toInt())

        drawable.setBounds(0, 0, 240, 240)
        val canvas = RecordingCanvas()
        drawable.draw(canvas)
        val ring = canvas.circles[0]
        val disc = canvas.circles[1]
        assertThat(ring.colour).isEqualTo(fg)
        assertThat(ring.alpha).isEqualTo(0x80)
        assertThat(disc.colour).isEqualTo(fg)
        assertThat(disc.alpha).isEqualTo(255)
    }
}
