package com.georgernstgraf.polishedrecognition.service

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable

/**
 * #314 wave 0: one `theme-colors` line in the IME lifecycle trace, written on
 * service start and on `onConfigurationChanged`. It records the mode and the
 * ARGB values the IME context resolves for the colour roles the system theme
 * will provide — the device evidence behind the keyboard-theme probe.
 *
 * Every value is read through `obtainStyledAttributes` (the same resolution a
 * widget sees), never `TypedValue.data` — on OEM night skins the data of a
 * `textColorPrimary` is a resource id, not an ARGB value (#160).
 */
object ImeThemeTrace {

    fun log(context: Context, event: String) {
        val night = (context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val details = buildString {
            append("event=").append(event)
            append(" night=").append(if (night) "yes" else "no")
            append(" colorBackground=").append(colour(context, android.R.attr.colorBackground))
            append(" textColorPrimary=").append(colour(context, android.R.attr.textColorPrimary))
            append(" textColorSecondary=").append(colour(context, android.R.attr.textColorSecondary))
            append(" textColorTertiary=").append(colour(context, android.R.attr.textColorTertiary))
            append(" colorControlNormal=").append(colour(context, android.R.attr.colorControlNormal))
            append(" colorControlActivated=").append(colour(context, android.R.attr.colorControlActivated))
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
                val value = if (drawable is ColorDrawable) argb(drawable.color) else "drawable"
                "$value(res=${Integer.toHexString(resId)} name=$name" +
                    " class=${drawable?.javaClass?.simpleName}" +
                    " w=${drawable?.intrinsicWidth} h=${drawable?.intrinsicHeight})"
            }
        } catch (_: Throwable) {
            "error"
        } finally {
            attrs.recycle()
        }
    }

    private fun argb(value: Int): String = "#%08X".format(value)
}
