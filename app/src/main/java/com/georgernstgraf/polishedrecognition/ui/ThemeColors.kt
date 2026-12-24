package com.georgernstgraf.polishedrecognition.ui

import android.content.Context
import android.content.res.ColorStateList

/**
 * #160: resolves a theme attribute to a [ColorStateList] — the only safe way to take a
 * text colour out of the current theme.
 *
 * Why not `TypedValue.data`: `Theme.resolveAttribute(..., resolveRefs = true)` only
 * yields an ARGB literal when the attribute VALUE is a literal. `Theme.DeviceDefault`
 * does that on AOSP, but OEM night skins (OxygenOS/ColorOS) point `textColorPrimary` /
 * `textColorTertiary` at `@color` selectors — then `data` is a RESOURCE ID
 * (`0x01xxxxxx`), and `setTextColor(int)` reads its high byte as ALPHA: `0x01` →
 * 0.4 % opacity → invisible. The id-as-colour also destroys the state list, so the
 * disabled (dimmed) variant is lost.
 *
 * [android.content.res.Resources.Theme.obtainStyledAttributes] applies the same
 * resolution rules as a real widget and returns the selector itself, so both the OEM
 * colour and the enabled/disabled states survive.
 *
 * #314: a missing colour attribute is a programming error — the fallback to
 * `Color.GRAY` would paint a colour the theme never chose. Fail fast instead.
 */
internal fun Context.themeColorStateList(attr: Int): ColorStateList {
    val attrs = obtainStyledAttributes(intArrayOf(attr))
    return try {
        attrs.getColorStateList(0) ?: error(
            "theme attribute ${resources.getResourceEntryName(attr)} did not resolve to a colour"
        )
    } finally {
        attrs.recycle()
    }
}

/*
 * #314: the colour model — colours belong to the operating system.
 *
 * The app knows the colour NAMES of the platform, not their values: screens and
 * drawables take text, controls, background and icons from the public framework
 * attributes (`?android:attr/textColorPrimary`, `…/colorBackground`,
 * `…/colorControlNormal`, `…/colorForeground`, …) of `Theme.DeviceDefault.DayNight`
 * (owner decision 1: readability is inherited, not guaranteed). Day/night, OEM skins
 * and custom themes reach us through those attributes exactly like the system apps.
 *
 * The allow-list of own colours is tiny and lives in `values/colors.xml` /
 * `values-night/colors.xml`: the recording red (`recording_pulse_red`, owner
 * decision 3). #333: the former toast colour pair is gone (all toasts are system
 * toasts, owner Q1); dividers and borders use the theme-derived role
 * `res/color/line.xml` (foreground at 30 % alpha). The keyboard's LLM
 * checkbox is native (owner decision 4: checked shows the system accent,
 * unchecked the quiet control colour).
 *
 * Enforced by `ui/contrast/XmlColorPolicyTest` rules 1-7 (no raw literals, only
 * `?android:attr/`, the allow-listed `@color/` references, palette allow-list, theme
 * neutrality against `Theme.DeviceDefault.DayNight` day and night, the Kotlin scan,
 * and no lint baseline) plus `DeleteIconTintPolicyTest` (every monochrome vector is
 * tinted at its usage site, XML theme tint or pinned code tint). `ThemeContrastAudit*`
 * still walk the real screens and print the measured numbers; the WCAG floors are no
 * longer a gate (the mechanic — measurable ink, no invisible text — stays).
 */
