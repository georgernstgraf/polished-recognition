package com.georgernstgraf.polishedrecognition.service

import android.text.InputType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #290: the field-class decision behind the digit-field hand-over.
 * NUMBER / PHONE / DATETIME refuse dictation; TEXT and TYPE_NULL accept it.
 * The class is read through TYPE_MASK_CLASS, so flags like numberDecimal do
 * not slip through.
 */
class FieldTypePolicyTest {

    @Test
    fun `number, phone and datetime fields refuse dictation`() {
        assertThat(FieldTypePolicy.acceptsDictation(InputType.TYPE_CLASS_NUMBER)).isFalse()
        assertThat(FieldTypePolicy.acceptsDictation(InputType.TYPE_CLASS_PHONE)).isFalse()
        assertThat(FieldTypePolicy.acceptsDictation(InputType.TYPE_CLASS_DATETIME)).isFalse()
    }

    @Test
    fun `number flags do not hide the number class`() {
        assertThat(
            FieldTypePolicy.acceptsDictation(
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            )
        ).isFalse()
        assertThat(
            FieldTypePolicy.acceptsDictation(
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            )
        ).isFalse()
    }

    @Test
    fun `text fields accept dictation including variations and flags`() {
        assertThat(FieldTypePolicy.acceptsDictation(InputType.TYPE_CLASS_TEXT)).isTrue()
        assertThat(
            FieldTypePolicy.acceptsDictation(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            )
        ).isTrue()
        assertThat(
            FieldTypePolicy.acceptsDictation(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            )
        ).isTrue()
        assertThat(
            FieldTypePolicy.acceptsDictation(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            )
        ).isTrue()
    }

    @Test
    fun `TYPE_NULL and zero stay accepted`() {
        assertThat(FieldTypePolicy.acceptsDictation(InputType.TYPE_NULL)).isTrue()
        assertThat(FieldTypePolicy.acceptsDictation(0)).isTrue()
    }
}
