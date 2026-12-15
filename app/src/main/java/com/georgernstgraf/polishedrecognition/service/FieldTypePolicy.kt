package com.georgernstgraf.polishedrecognition.service

import android.text.InputType

/**
 * #290: does the focused field accept dictated text at all?
 *
 * The trigger is the FIELD CLASS, never the app — there is deliberately no
 * package exception: even our own numeric settings fields (`wrap_width`,
 * `slice_seconds`, `search_percent`, `workbench_fifo_size`) hand the field
 * over to the typing keyboard when tapped.
 *
 * Only the digit-only classes ({@code NUMBER}, {@code PHONE}, {@code DATETIME})
 * refuse dictation. `TYPE_NULL`/`0` stays accepted: the system usually binds
 * no IME there anyway, and a false positive would silently strand dictation
 * in a field that does take text.
 *
 * Masked with [InputType.TYPE_MASK_CLASS] so fields carrying flags
 * (`TYPE_NUMBER_FLAG_DECIMAL`, `TYPE_NUMBER_FLAG_SIGNED`, e.g.
 * `android:inputType="numberDecimal"`) are classified by their class too.
 */
object FieldTypePolicy {
    /** #290: the field takes digits only, so our voice bar cannot serve it. */
    fun acceptsDictation(inputType: Int): Boolean =
        when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_PHONE,
            InputType.TYPE_CLASS_DATETIME -> false
            else -> true
        }
}
