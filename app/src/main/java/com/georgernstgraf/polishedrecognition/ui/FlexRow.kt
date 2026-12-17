package com.georgernstgraf.polishedrecognition.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import com.georgernstgraf.polishedrecognition.R

/**
 * #295 — the one flex row of the Workbench bars: the CSS
 * `display: flex; flex-wrap: wrap|nowrap; justify-content: space-between;
 * align-items: center` without a new dependency.
 *
 * The arithmetic lives in the pure [FlexRowPolicy] (unit-tested with numbers,
 * `pitfalls/testing.md`); this view only measures its children (fixed 48-dp
 * buttons, the language field with `wrap_content` + `minWidth` 56 dp), hands
 * their widths to the policy and lays them out. The decision happens in
 * `onMeasure`, so the very first layout pass is already the right one — no
 * layout listener and no `onMeasuredWidth` hook.
 *
 * `app:flexWrap="true"` for the Raw pill (`raw_bar_one_pill`) — lines break
 * and every line is `space-between`; `app:flexWrap="false"` for the Polished
 * bar — one line, `space-between`. `GONE`/invisible children are skipped and
 * count for neither lines nor gaps nor strokes.
 *
 * Divider strokes between visible neighbours of the SAME line are drawn in
 * `dispatchDraw` through the shared [RowDividerPainter] (1 dp × 20 dp,
 * `@color/recording_divider`, vertically centred on the line) — never between
 * lines and never as child views.
 */
internal class FlexRow @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : ViewGroup(context, attrs, defStyleAttr) {

    /** `true` — wrap into lines; `false` — one line, space-between. */
    var flexWrap: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private val painter = RowDividerPainter(context)

    /** The lines built by the last measure pass, in visual order. */
    private var measuredRows: List<MeasuredRow> = emptyList()

    private data class MeasuredRow(val children: List<View>, val height: Int)

    init {
        val typed = context.obtainStyledAttributes(attrs, R.styleable.FlexRow)
        try {
            flexWrap = typed.getBoolean(R.styleable.FlexRow_flexWrap, true)
        } finally {
            typed.recycle()
        }
    }

    // The per-pass line/placement lists are the measurement's own result and
    // die with the pass; keeping them as fields would leak stale views.
    @SuppressLint("DrawAllocation")
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val heightSize = MeasureSpec.getSize(heightMeasureSpec)
        val available = when (widthMode) {
            MeasureSpec.UNSPECIFIED -> MAX_AVAILABLE
            else -> (widthSize - paddingLeft - paddingRight).coerceAtLeast(0)
        }

        val children = (0 until childCount).map { getChildAt(it) }
        val visible = children.filter { it.isVisible }
        val widths = IntArray(childCount)

        for (child in visible) {
            val lp = child.layoutParams
            val widthSpec = when {
                lp.width >= 0 -> MeasureSpec.makeMeasureSpec(
                    FlexRowPolicy.fittedWidth(lp.width, available),
                    MeasureSpec.EXACTLY,
                )
                lp.width == LayoutParams.MATCH_PARENT -> MeasureSpec.makeMeasureSpec(
                    available,
                    MeasureSpec.EXACTLY,
                )
                else -> MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST)
            }
            val heightSpec = when {
                lp.height >= 0 -> MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY)
                lp.height == LayoutParams.MATCH_PARENT && heightMode == MeasureSpec.EXACTLY ->
                    MeasureSpec.makeMeasureSpec(
                        (heightSize - paddingTop - paddingBottom).coerceAtLeast(0),
                        MeasureSpec.EXACTLY,
                    )
                heightMode == MeasureSpec.UNSPECIFIED ->
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                else -> MeasureSpec.makeMeasureSpec(
                    (heightSize - paddingTop - paddingBottom).coerceAtLeast(0),
                    MeasureSpec.AT_MOST,
                )
            }
            child.measure(widthSpec, heightSpec)
            widths[children.indexOf(child)] = child.measuredWidth
        }

        val policyWidths = widths.toList()
        val indexRows = if (flexWrap) {
            FlexRowPolicy.rows(policyWidths, available)
        } else {
            val indices = policyWidths.indices.filter { policyWidths[it] > 0 }
            if (indices.isEmpty()) emptyList() else listOf(FlexRowPolicy.Row(indices))
        }

        val rows = mutableListOf<MeasuredRow>()
        var totalHeight = 0
        var widest = 0
        for (row in indexRows) {
            val rowChildren = row.items.map { children[it] }
            val rowWidths = row.items.map { FlexRowPolicy.fittedWidth(widths[it], available) }
            val starts = FlexRowPolicy.positions(rowWidths, available)
            val rowHeight = rowChildren.maxOfOrNull { it.measuredHeight } ?: 0
            for (i in rowChildren.indices) {
                val child = rowChildren[i]
                val childLp = child.layoutParams
                val left = paddingLeft + starts[i]
                val centered = paddingTop + totalHeight + (rowHeight - child.measuredHeight) / 2
                // Placement is carried through the view's layout tag-free path:
                // onLayout reads the same starts from measuredRows and re-derives.
                placements[child] = Placement(left, centered)
                if (starts[i] + child.measuredWidth > widest) {
                    widest = starts[i] + child.measuredWidth
                }
            }
            rows += MeasuredRow(rowChildren, rowHeight)
            totalHeight += rowHeight
        }
        measuredRows = rows
        placements.keys.retainAll(visible.toSet())

        val desiredWidth = widest + paddingLeft + paddingRight
        val desiredHeight = totalHeight + paddingTop + paddingBottom
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec),
        )
    }

    private data class Placement(val left: Int, val top: Int)

    private val placements = HashMap<View, Placement>()

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for ((child, placement) in placements) {
            child.layout(
                placement.left,
                placement.top,
                placement.left + child.measuredWidth,
                placement.top + child.measuredHeight,
            )
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        for (row in measuredRows) {
            if (row.children.isEmpty()) continue
            val first = row.children.first()
            val centerY = first.top + first.measuredHeight / 2f
            var previous: View? = null
            for (child in row.children) {
                previous?.let { left ->
                    painter.drawBetween(canvas, left.right, child.left, centerY)
                }
                previous = child
            }
        }
    }

    private companion object {
        const val MAX_AVAILABLE = 1 shl 20
    }
}
