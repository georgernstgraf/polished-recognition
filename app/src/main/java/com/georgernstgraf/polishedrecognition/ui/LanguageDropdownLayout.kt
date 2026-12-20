package com.georgernstgraf.polishedrecognition.ui

import android.content.Context
import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View
import android.widget.AutoCompleteTextView
import android.widget.FrameLayout
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.R

/**
 * #308 — the one measurement behind the opened language dropdown's width,
 * shared by the Workbench and the IME.
 *
 * #303 measured the label with a bare `TextView` probe (`measureText + 1`)
 * and added the row padding by hand. On the A03 the popup then fits the
 * longest entry ("LLM, keep language") to the exact pixel — zero slack — so
 * another system font or one pixel of rounding wraps it (the Owner saw that
 * on the IME/Workbench). Since #308 the REAL row layout is inflated and its
 * label is measured with the row's own paint, text size and padding, plus a
 * small documented safety margin. Only the popup background padding still
 * comes on top in [LanguageDropdownWidthPolicy]; the policy stays pure and
 * number-tested.
 */
internal object LanguageDropdownLayout {

    /** The opened list never reaches past the screen minus this. */
    const val SCREEN_MARGIN_DP = 16f

    /**
     * #308: extra width on top of the measured row. The #303 width had zero
     * slack, which is why the longest entry could wrap on another font/device.
     */
    const val SAFETY_MARGIN_DP = 2f

    /** The closed field's floor (Workbench and IME both use 56 dp). */
    const val MIN_WIDTH_DP = 56f

    /**
     * The natural width of [text] in the real dropdown row layout, including
     * the row label's own padding and the safety margin. The label is
     * measured with `UNSPECIFIED` width so the row's text size, typeface,
     * letter spacing and font scale apply — never a second, hand-built paint
     * that can drift from the row.
     */
    fun measureItemWidthPx(
        context: Context,
        text: String,
        itemLayoutRes: Int = R.layout.item_language_dropdown,
        labelId: Int = R.id.language_name,
    ): Int {
        val row = LayoutInflater.from(context)
            .inflate(itemLayoutRes, FrameLayout(context), false)
        val label = row.findViewById<TextView>(labelId) ?: return 0
        label.text = text
        label.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val margin = (SAFETY_MARGIN_DP * context.resources.displayMetrics.density).toInt()
        return label.measuredWidth + margin
    }

    /**
     * The popup background's left/right padding. `ListPopupWindow` wraps the
     * list in a background view whose padding narrows the rows — without it
     * the longest item would wrap (#303 N1).
     */
    fun backgroundHorizontalPaddingPx(field: AutoCompleteTextView): Int {
        val background = field.dropDownBackground ?: return 0
        val rect = Rect()
        background.getPadding(rect)
        return rect.left + rect.right
    }

    /**
     * The width to hand to `setDropDownWidth` for [options], measured through
     * [measureOption] (the injectable seam — Robolectric measures every text
     * as the same 18 px, `pitfalls/testing.md`). Floor is the field's
     * `minWidth`, ceiling the screen width minus [SCREEN_MARGIN_DP].
     */
    fun dropDownWidthPx(
        field: AutoCompleteTextView,
        options: List<String>,
        measureOption: (String) -> Int,
    ): Int {
        val metrics = field.resources.displayMetrics
        val maxWidthPx = metrics.widthPixels - (SCREEN_MARGIN_DP * metrics.density).toInt()
        return LanguageDropdownWidthPolicy.maxOptionWidthPx(
            textWidthsPx = options.map(measureOption),
            horizontalPaddingPx = backgroundHorizontalPaddingPx(field),
            minWidthPx = field.minWidth,
            maxScreenWidthPx = maxWidthPx,
        )
    }
}
