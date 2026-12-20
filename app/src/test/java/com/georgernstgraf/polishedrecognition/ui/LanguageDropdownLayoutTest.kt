package com.georgernstgraf.polishedrecognition.ui

import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.R
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * #308 — the shared language dropdown row measurement. The #303 measurement
 * fit "LLM, keep language" into the popup to the exact pixel (zero slack), so
 * another font or one pixel of rounding wrapped it. Since #308 the REAL row
 * layout is inflated and its label measured with the row's own paint and
 * padding, plus a documented safety margin.
 */
@RunWith(RobolectricTestRunner::class)
class LanguageDropdownLayoutTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val density get() = context.resources.displayMetrics.density

    private fun directLabelWidth(layoutRes: Int, text: String): Int {
        val row = LayoutInflater.from(context)
            .inflate(layoutRes, FrameLayout(context), false)
        val label = row.findViewById<TextView>(R.id.language_name)
        label.text = text
        label.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        return label.measuredWidth
    }

    @Test
    fun `the workbench row measurement includes the label padding and the safety margin`() {
        val text = "LLM, keep language"
        val direct = directLabelWidth(R.layout.item_language_dropdown, text)
        // The label's own `padding="12dp"` on both sides is part of the
        // natural width (Robolectric legacy text measure adds the padding).
        assertThat(direct).isAtLeast((24f * density).toInt())

        val measured = LanguageDropdownLayout.measureItemWidthPx(context, text)
        val margin = (LanguageDropdownLayout.SAFETY_MARGIN_DP * density).toInt()
        assertThat(margin).isGreaterThan(0)
        assertThat(measured).isEqualTo(direct + margin)

        // The IME row layout (14 sp, 12 dp horizontal padding) measures too.
        val imeDirect = directLabelWidth(R.layout.ime_spinner_dropdown_item, text)
        val imeMeasured = LanguageDropdownLayout.measureItemWidthPx(
            context,
            text,
            itemLayoutRes = R.layout.ime_spinner_dropdown_item,
        )
        assertThat(imeMeasured).isEqualTo(imeDirect + margin)
    }

    @Test
    fun `the closed field floor and the screen margin are the shared constants`() {
        assertThat(LanguageDropdownLayout.MIN_WIDTH_DP).isEqualTo(56f)
        assertThat(LanguageDropdownLayout.SCREEN_MARGIN_DP).isEqualTo(16f)
        val minWidthPx = (LanguageDropdownLayout.MIN_WIDTH_DP * density).toInt()
        assertThat(minWidthPx).isGreaterThan(0)
    }

    @Test
    fun `the opened width uses the injected row measurement and the field's floor`() {
        val field = android.widget.AutoCompleteTextView(context).apply {
            minWidth = (56f * density).toInt()
            setDropDownBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(0xFFFFFFFF.toInt())
            )
        }
        val options = listOf("English", "LLM, keep language")
        val width = LanguageDropdownLayout.dropDownWidthPx(field, options) { text ->
            text.length * 10
        }
        val metrics = context.resources.displayMetrics
        val maxWidth = metrics.widthPixels - (16f * density).toInt()
        assertThat(width).isEqualTo(
            LanguageDropdownWidthPolicy.maxOptionWidthPx(
                textWidthsPx = options.map { it.length * 10 },
                horizontalPaddingPx =
                    LanguageDropdownLayout.backgroundHorizontalPaddingPx(field),
                minWidthPx = field.minWidth,
                maxScreenWidthPx = maxWidth,
            )
        )
        assertThat(width).isGreaterThan(field.minWidth)
    }
}
