package com.georgernstgraf.polishedrecognition.service

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.ScrollView

/**
 * #232: a ScrollView with a height cap — the platform `ScrollView` has no
 * `maxHeight`, so the transcript's growth limit ("half of the remaining
 * screen space") is implemented here: while `maxHeightPx > 0` the incoming
 * height spec is clamped to at most that many pixels, so the view grows with
 * its content up to the cap and scrolls beyond it. The cap is set
 * programmatically (`applyTranscriptMaxHeight`) from the measured fixed bar
 * rows; 0 means uncapped.
 */
class MaxHeightScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ScrollView(context, attrs) {

    var maxHeightPx: Int = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (maxHeightPx <= 0) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        // The CHILD measures to its full content height (unbounded) — clamping
        // its own measure spec would cap the text too and leave the scroller
        // nothing to scroll. The VIEW clamps instead.
        super.onMeasure(
            widthMeasureSpec,
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        if (measuredHeight > maxHeightPx) {
            setMeasuredDimension(measuredWidth, maxHeightPx)
        }
    }
}
