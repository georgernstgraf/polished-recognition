package com.georgernstgraf.polishedrecognition.service

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * #232: the scrolling clamp of the transcript's scroller. Robolectric's
 * legacy text measuring cannot represent a tall text, so the child here is a
 * synthetic fixed-height view — the pin is the clamp arithmetic: the child
 * measures to its FULL content height (the scroll range survives the cap)
 * while the scroller itself never exceeds the cap.
 */
@RunWith(RobolectricTestRunner::class)
class MaxHeightScrollViewTest {

    /** A child that always measures `fixedHeight` tall — the "transcript". */
    private class FixedChild(context: Context, private val fixedHeight: Int) : View(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(
                View.getDefaultSize(0, widthMeasureSpec), fixedHeight
            )
        }
    }

    private fun scrollWithChild(cap: Int, childHeight: Int): MaxHeightScrollView {
        val context = RuntimeEnvironment.getApplication()
        val scroll = MaxHeightScrollView(context)
        scroll.maxHeightPx = cap
        scroll.addView(
            FixedChild(context, childHeight),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            )
        )
        return scroll
    }

    @Test
    fun `the view clamps to the cap while the child keeps its content height`() {
        val scroll = scrollWithChild(cap = 170, childHeight = 500)
        scroll.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(8000, View.MeasureSpec.AT_MOST),
        )
        assertThat(scroll.measuredHeight).isEqualTo(170)
        assertThat(scroll.getChildAt(0).measuredHeight).isEqualTo(500)
    }

    @Test
    fun `short content stays uncapped`() {
        val scroll = scrollWithChild(cap = 170, childHeight = 100)
        scroll.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(8000, View.MeasureSpec.AT_MOST),
        )
        assertThat(scroll.measuredHeight).isEqualTo(100)
    }

    @Test
    fun `zero cap is uncapped`() {
        val scroll = scrollWithChild(cap = 0, childHeight = 500)
        scroll.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(8000, View.MeasureSpec.AT_MOST),
        )
        assertThat(scroll.measuredHeight).isEqualTo(500)
    }
}
