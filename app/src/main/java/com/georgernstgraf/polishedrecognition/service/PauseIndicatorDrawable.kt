package com.georgernstgraf.polishedrecognition.service

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * #304/#308 — the pause/resume indicator of the IME bar: a static concentric
 * ring in the full foreground colour around a filled inner disc.
 *
 * The drawable paints in a 24-dp viewport (the ImageButton scales it like its
 * four neighbour icons via `scaleX/Y = 1.5`); the ring keeps the #95 stroke of
 * 1.6 dp. The inner disc carries the state colour and the #232 alpha pulse:
 * red ([PolishedVoiceInputIME] passes `recording_pulse_red`) with the breath
 * alpha in RECORDING, the `colorForeground` calm disc at 30 % in IDLE and
 * PAUSED (#334), and the foreground colour pulsing at half opacity in
 * PROCESSING. The ring itself never pulses or changes colour.
 *
 * **Tint is deliberately ignored** (#304, B1): the ImageButton keeps a
 * theme tint for the PROCESSING vector glyph / XML fallback (`ic_pause`),
 * but this drawable draws exclusively with its own paints.
 * `setTintList`/`setTint`/`setColorFilter` are no-ops so the XML tint cannot
 * distort the ring or the disc colour.
 *
 * #314: the start colours are [Color.TRANSPARENT] until [setRingColour] /
 * [setInnerColour] configure them; `applyAlpha()` runs before every draw, so
 * the unconfigured paints are never on screen.
 */
class PauseIndicatorDrawable(private val density: Float) : Drawable() {

    companion object {
        /** The drawing viewport in dp; the ImageButton scales it ×1.5. */
        const val VIEWPORT_DP = 24f

        /** #95/#304: the bottom-row stroke (same as the vector icons). */
        const val RING_STROKE_DP = 1.6f

        /**
         * #308: the ring is fully opaque like the other icons (it was 50 %
         * alpha in #304).
         */
        const val RING_ALPHA = 0xFF

        /** Concentric geometry inside the 24-dp viewport. */
        const val RING_RADIUS_DP = 10.4f

        /** The disc fills the ring flush — no padding between ring and disc. */
        const val INNER_RADIUS_DP = RING_RADIUS_DP - RING_STROKE_DP / 2f
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private var ringColour = Color.TRANSPARENT
    private var innerColour = Color.TRANSPARENT
    private var innerAlpha = 1f

    init {
        ringPaint.color = ringColour
        ringPaint.alpha = RING_ALPHA
        discPaint.color = innerColour
        applyDiscAlpha()
    }

    /**
     * The ring colour (the full foreground colour; the ring always paints it
     * at [RING_ALPHA]). The alpha is derived here so the palette needs no
     * second `#xxyyzz..` role (#304, F2; opaque since #308).
     */
    fun setRingColour(colour: Int) {
        ringColour = colour
        ringPaint.color = colour
        ringPaint.alpha = RING_ALPHA
        invalidateSelf()
    }

    /** The inner disc's base colour (opaque); [setInnerAlpha] drives opacity. */
    fun setInnerColour(colour: Int) {
        innerColour = colour
        discPaint.color = colour
        applyDiscAlpha()
        invalidateSelf()
    }

    /** The inner disc's alpha (0..1) — the ONLY thing that pulses (#304/F6). */
    fun setInnerAlpha(alpha: Float) {
        innerAlpha = alpha.coerceIn(0f, 1f)
        applyDiscAlpha()
        invalidateSelf()
    }

    private fun applyDiscAlpha() {
        discPaint.alpha = (innerAlpha * 255f).roundToInt()
    }

    internal val ringColourValue: Int get() = ringColour
    internal val innerColourValue: Int get() = innerColour
    internal val innerAlphaFactor: Float get() = innerAlpha

    /** The ring's effective ARGB (`foreground` at full opacity since #308). */
    internal val ringArgb: Int
        get() = (ringPaint.color and 0x00FFFFFF) or (ringPaint.alpha shl 24)

    /** The inner disc's effective ARGB (base colour with the breath alpha). */
    internal val innerArgb: Int
        get() = (discPaint.color and 0x00FFFFFF) or (discPaint.alpha shl 24)

    internal val ringStrokeWidthPx: Float get() = ringPaint.strokeWidth

    override fun getIntrinsicWidth(): Int = (VIEWPORT_DP * density).roundToInt()

    override fun getIntrinsicHeight(): Int = (VIEWPORT_DP * density).roundToInt()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val scale = min(b.width(), b.height()) / VIEWPORT_DP
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        ringPaint.strokeWidth = RING_STROKE_DP * scale
        canvas.drawCircle(cx, cy, RING_RADIUS_DP * scale, ringPaint)
        canvas.drawCircle(cx, cy, INNER_RADIUS_DP * scale, discPaint)
    }

    // #304 (B1): the ImageView tint applies to the vector glyph only; the
    // indicator owns its paints and must never be recoloured from outside.
    override fun setTintList(tint: ColorStateList?) = Unit

    override fun setTint(tintColor: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    override fun setAlpha(alpha: Int) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
