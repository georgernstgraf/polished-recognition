package com.georgernstgraf.polishedrecognition.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color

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
 */
internal fun Context.themeColorStateList(attr: Int): ColorStateList {
    val attrs = obtainStyledAttributes(intArrayOf(attr))
    return try {
        attrs.getColorStateList(0) ?: ColorStateList.valueOf(Color.GRAY)
    } finally {
        attrs.recycle()
    }
}

/*
 * #238: the app's colour PALETTE LAYER — the Kotlin-side map of a system that lives in
 * the resources, not in code.
 *
 * **Where the values are.** Every colour the UI paints is a named role in
 * `res/values/colors.xml` (light) and `res/values-night/colors.xml` (night
 * twin — parity is ENFORCED by `XmlColorPolicyTest`, PITFALLS #59). Kotlin never
 * hard-codes a colour; screens and drawables reference the roles:
 *
 *  - `surface` / `surface_card` / `card_outline` — the #238 warm ground, the card tone
 *    the two BAR PILLS are built from (`accent_pill` red / `neutral_pill` — the #238
 *    section cards are gone since #257), and the hairline that keeps the pill edges clear;
 *  - `accent_red` / `accent_on_red` — the signature red as an accent SURFACE (the
 *    Workbench's language pill) plus the one text colour that stays WCAG-clear on it;
 *  - `logo_chip` (#264) — the subtle disc under a remembered app's logo on the share
 *    pair; a background role that must stay perceptible on BOTH pills (red and neutral);
 *  - `text_primary_enabled` / `text_secondary_enabled` / `text_tertiary_enabled` /
 *    `text_disabled` — the #161 text palette, wired through the `res/color/text_*`
 *    selectors by the theme;
 *  - `recording_*` / `toast_strip_*` — the IME overlay, the #232 blink red and the
 *    owned toast strip, all deliberately theme-independent (the IME context carries no
 *    theme guarantee — see PITFALLS: never theme-derived colours in the IME).
 *
 * **Why resources and not constants here.** The app is resource-first by design
 * (#163's colour policy): a layout must not be able to name a colour the night palette
 * does not declare, and a palette swap must be a value change in two files, not a
 * hunt through Kotlin. This comment is the layer's map; the pairing gates live in
 * `ui/contrast/` — `TextPaletteContrastTest` (text on the app background),
 * `SurfacePaletteContrastTest` (#238: text on surface/card and on the accent red),
 * and the `ThemeContrastAudit*` walk of the real screens.
 */
