package com.georgernstgraf.polishedrecognition.service

import com.georgernstgraf.polishedrecognition.R

/**
 * Fixed long-press hints for the IME buttons (#88), shown as an overlay
 * Toast at the top of the screen while pressed. (Two dropped attempts:
 * framework tooltips pop up under the thumb; stage-line text shifts the
 * bar mid-tap and breaks single taps.) The send button is send-only —
 * recording auto-starts, so no microphone wording remains. Returns the
 * string resource for the hint, or null for views without one. Since #286
 * the top-row Workbench button carries its hint like the bottom row —
 * the #107 contract ("long-press opens Help") is dissolved for that
 * button; Help lives in Settings → About. Since #155 the bottom-row X is
 * the keyboard switch, so it carries the keyboard hint.
 */
object ImeHintPolicy {
    fun hintFor(viewId: Int): Int? = when (viewId) {
        R.id.ime_workbench_button -> R.string.ime_workbench_hint
        R.id.ime_switch_button -> R.string.ime_switch_hint
        R.id.ime_flush_button -> R.string.ime_flush_hint
        R.id.ime_pause_resume_button -> R.string.ime_pause_resume_hint
        R.id.ime_send_button -> R.string.ime_send_hint
        else -> null
    }
}
