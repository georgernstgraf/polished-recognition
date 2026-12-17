package com.georgernstgraf.polishedrecognition.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.content.ContextCompat
import com.georgernstgraf.polishedrecognition.R

/**
 * #295 — the ONE divider-stroke painter shared by [DividedRow] and [FlexRow]:
 * the fine stroke between two visible neighbours (epic #249, rule 10), in the
 * EXISTING `@color/recording_divider` role of the keyboard bar — never a new
 * colour. Proportions are the IME bar's: 1 dp wide, 20 dp high, vertically
 * centred on the row and horizontally centred in the gap between the two
 * neighbours (which is the seam itself when they touch).
 */
internal class RowDividerPainter(context: Context) {

    private val strokePx = ((1 * context.resources.displayMetrics.density).toInt()).coerceAtLeast(1)
    private val strokeHeightPx = (20 * context.resources.displayMetrics.density).toInt()
    private val paint = Paint().apply {
        isAntiAlias = true
        color = ContextCompat.getColor(context, R.color.recording_divider)
    }

    /** Draws one stroke in the gap between [left]'s right edge and [right]'s left edge. */
    fun drawBetween(canvas: Canvas, left: Int, right: Int, centerY: Float) {
        val x = (left + right) / 2f
        val top = centerY - strokeHeightPx / 2f
        canvas.drawRect(x - strokePx / 2f, top, x + strokePx / 2f, top + strokeHeightPx, paint)
    }
}
