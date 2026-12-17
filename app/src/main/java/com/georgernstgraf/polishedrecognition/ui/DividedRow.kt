package com.georgernstgraf.polishedrecognition.ui

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout

/**
 * #265 — a row that draws its OWN fine divider strokes between visible
 * neighbours (epic #249, rule 10: "die Zwischenräume treten durch feine
 * Trennstriche hervor (wie in der Tastaturleiste)").
 *
 * Why the row draws instead of declaring `<View>`s (the IME bar's approach,
 * `res/layout/ime_voice_input.xml`): a divider VIEW belongs to one gap of one
 * arrangement, needs a `layout_margin` on both sides, and — the issue's own
 * argument — would survive a re-arrangement as an orphaned stroke. A stroke
 * drawn over the live child list cannot: it exists exactly where two VISIBLE
 * neighbours meet, in every arrangement and in no other place. When a child is
 * `GONE` (the share pair's logo before the first pick, #264) its neighbours
 * simply become neighbours and get their stroke.
 *
 * Only a HORIZONTAL row draws. A vertical row stacks its children — a vertical
 * stroke between stacked children would be a stray mark, so the pill's outer
 * row (which turns vertical when it wraps) draws nothing.
 *
 * The colour is the EXISTING `@color/recording_divider` role of the keyboard
 * bar — light and night palette alike — never a new one. Proportions are the
 * IME bar's: 1 dp wide, 20 dp high, vertically centred in the row and
 * horizontally centred in the gap (the two children touch in a weighted row,
 * so there the stroke is the seam itself).
 */
internal class DividedRow @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    private val painter = RowDividerPainter(context)

    /**
     * #265: called with the width this row is about to be measured WITH, before
     * its children are measured. The Raw pill's owner ([RawBar]) settles the
     * wrap here, so the very first layout pass is already the right one — a
     * decision taken after layout (a layout listener) would cost one frame of
     * the wrong arrangement. Unset for the other rows, which have nothing to
     * arrange.
     */
    var onMeasuredWidth: ((Int) -> Unit)? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        onMeasuredWidth?.invoke(MeasureSpec.getSize(widthMeasureSpec))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (orientation != HORIZONTAL) return
        val centerY = height / 2f
        var previous: View? = null
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility != VISIBLE) continue
            previous?.let { left ->
                painter.drawBetween(canvas, left.right, child.left, centerY)
            }
            previous = child
        }
    }
}
