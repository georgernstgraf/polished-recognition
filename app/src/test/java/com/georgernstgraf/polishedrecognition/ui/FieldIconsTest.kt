package com.georgernstgraf.polishedrecognition.ui

import android.graphics.drawable.VectorDrawable
import com.georgernstgraf.polishedrecognition.R
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * #252 — the two FIELD icons of the sandwich editor.
 *
 * The icons are handed to the layouts only by #253, so this test is what keeps
 * them alive until then: an unparsable or mistyped vector would otherwise sit
 * unnoticed in `res/drawable` (aapt2 validates the XML, but not that the
 * resource LOADS as the drawable type the bars expect).
 *
 * Both are checked the way the UI consumes them — through the application
 * context, i.e. the same resource table and the same runtime parser the
 * activities see.
 */
@RunWith(RobolectricTestRunner::class)
class FieldIconsTest {

    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun `the Raw field icon loads as a vector drawable`() {
        assertVector(R.drawable.ic_field_raw, "Raw")
    }

    @Test
    fun `the Polished field icon loads as a vector drawable`() {
        assertVector(R.drawable.ic_field_polished, "Polished")
    }

    private fun assertVector(resId: Int, field: String) {
        val drawable = context.getDrawable(resId)
        assertWithMessage("$field field icon (resId $resId) does not load")
            .that(drawable).isNotNull()
        assertWithMessage("$field field icon must be a VectorDrawable, was ${drawable!!::class.java.name}")
            .that(drawable).isInstanceOf(VectorDrawable::class.java)
    }
}
