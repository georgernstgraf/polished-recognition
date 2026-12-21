package com.georgernstgraf.polishedrecognition.service

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import kotlin.math.max

/**
 * #314 wave 0: one `theme-colors` line in the IME lifecycle trace, written on
 * service start and on `onConfigurationChanged`. It records the mode and the
 * ARGB values the IME context resolves for the colour roles the system theme
 * will provide — the device evidence behind the keyboard-theme probe.
 *
 * Every value is read through `obtainStyledAttributes` (the same resolution a
 * widget sees), never `TypedValue.data` — on OEM night skins the data of a
 * `textColorPrimary` is a resource id, not an ARGB value (#160).
 *
 * `listDivider` is a DRAWABLE on most skins, so it is rasterised at its
 * intrinsic size and sampled: coverage, painted rows, a representative colour
 * and the optical insets are the measurable line the Q1 decision needs.
 */
object ImeThemeTrace {

    fun log(context: Context, event: String) {
        val night = (context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val details = buildString {
            append("event=").append(event)
            append(" night=").append(if (night) "yes" else "no")
            append(" density=").append(context.resources.displayMetrics.density)
            append(" colorBackground=").append(colour(context, android.R.attr.colorBackground))
            append(" textColorPrimary=").append(colour(context, android.R.attr.textColorPrimary))
            append(" textColorSecondary=").append(colour(context, android.R.attr.textColorSecondary))
            append(" textColorTertiary=").append(colour(context, android.R.attr.textColorTertiary))
            append(" textColorPrimaryInverse=").append(
                colour(context, android.R.attr.textColorPrimaryInverse)
            )
            append(" colorControlNormal=").append(colour(context, android.R.attr.colorControlNormal))
            append(" colorControlActivated=").append(
                colour(context, android.R.attr.colorControlActivated)
            )
            append(" colorAccent=").append(colour(context, android.R.attr.colorAccent))
            append(" colorForeground=").append(colour(context, android.R.attr.colorForeground))
            append(" listDivider=").append(divider(context))
        }
        ImeLifecycleTrace.log(context, "theme-colors", details)
    }

    private fun colour(context: Context, attr: Int): String {
        val attrs = context.obtainStyledAttributes(intArrayOf(attr))
        return try {
            val states = attrs.getColorStateList(0)
            when {
                states != null -> argb(states.defaultColor)
                attrs.hasValue(0) -> argb(attrs.getColor(0, 0))
                else -> "none"
            }
        } catch (_: Throwable) {
            "error"
        } finally {
            attrs.recycle()
        }
    }

    private fun divider(context: Context): String {
        val attrs = context.obtainStyledAttributes(intArrayOf(android.R.attr.listDivider))
        return try {
            if (!attrs.hasValue(0)) {
                "none"
            } else {
                val resId = attrs.getResourceId(0, 0)
                val name = if (resId != 0) {
                    try {
                        context.resources.getResourceName(resId)
                    } catch (_: Throwable) {
                        "?"
                    }
                } else {
                    ""
                }
                val drawable: Drawable? = attrs.getDrawable(0)
                val raster = drawable?.let { sample(context, it) } ?: "none"
                "$raster(res=${Integer.toHexString(resId)} name=$name" +
                    " class=${drawable?.javaClass?.simpleName})"
            }
        } catch (_: Throwable) {
            "error"
        } finally {
            attrs.recycle()
        }
    }

    /**
     * Rasterises a small drawable (its intrinsic size, or 64×4 px when it has
     * none) and reports what a viewer would actually see: painted coverage, the
     * painted row range, the strongest pixel's ARGB and the optical insets.
     */
    private fun sample(context: Context, drawable: Drawable): String {
        val density = context.resources.displayMetrics.density
        val w = drawable.intrinsicWidth.takeIf { it in 1..256 } ?: 64
        val h = drawable.intrinsicHeight.takeIf { it in 1..64 } ?: 4
        val bitmap = createBitmap(w, h)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(Canvas(bitmap))
        var painted = 0
        var strongest = 0
        var minRow = h
        var maxRow = -1
        for (y in 0 until h) {
            for (x in 0 until w) {
                val pixel = bitmap[x, y]
                if (Color.alpha(pixel) == 0) continue
                painted++
                minRow = minOf(minRow, y)
                maxRow = max(maxRow, y)
                if (Color.alpha(pixel) > Color.alpha(strongest)) strongest = pixel
            }
        }
        bitmap.recycle()
        val optical = try {
            drawable.opticalInsets
        } catch (_: Throwable) {
            null
        }
        val opticalText = if (optical == null) "none" else "${optical.left}/${optical.top}/${optical.right}/${optical.bottom}"
        val total = w * h
        val coverage = if (total == 0) 0 else (painted * 100) / total
        return "coverage=${coverage}% rows=${if (painted == 0) "none" else "$minRow..$maxRow"}" +
            " sample=${if (painted == 0) "none" else argb(strongest)}" +
            " px=${w}x${h} dp=${"%.1f".format(w / density)}x${"%.1f".format(h / density)}" +
            " optical=$opticalText" +
            if (drawable is ColorDrawable) " colorDrawable=#%08X".format(drawable.color) else ""
    }

    private fun argb(value: Int): String = "#%08X".format(value)
}
