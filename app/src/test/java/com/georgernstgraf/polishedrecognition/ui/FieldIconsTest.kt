package com.georgernstgraf.polishedrecognition.ui

import android.graphics.drawable.VectorDrawable
import com.georgernstgraf.polishedrecognition.R
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * #252 — the FIELD icon of the sandwich editor.
 *
 * The icon is handed to the layout only by #253, so this test is what keeps it
 * alive: an unparsable or mistyped vector would otherwise sit unnoticed in
 * `res/drawable` (aapt2 validates the XML, but not that the resource LOADS as
 * the drawable type the bars expect).
 *
 * It is checked the way the UI consumes it — through the application context,
 * i.e. the same resource table and the same runtime parser the activities see.
 *
 * #288 (owner decision Q6): the POLISHED half is gone with its access button.
 * `ic_field_polished.xml` is deleted — the Polished field toggles on a tap on
 * its own text now, so no bar heads it with a chevron-plus-icon target. The
 * precedent for deleting a drawable whose only caller died is `ic_keyboard.xml`
 * in #155.
 */
@RunWith(RobolectricTestRunner::class)
class FieldIconsTest {

    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun `the Raw field icon loads as a vector drawable`() {
        assertVector(R.drawable.ic_field_raw, "Raw")
    }

    /** #302 Q9: the new promote silhouette loads as a 24-dp vector. */
    @Test
    fun `the promote icon loads as a 24dp vector drawable`() {
        assertVector(R.drawable.ic_promote, "Promote")
        val drawable = context.getDrawable(R.drawable.ic_promote) as VectorDrawable
        val px = (24 * context.resources.displayMetrics.density).toInt()
        assertWithMessage("the promote icon must be 24 dp")
            .that(drawable.intrinsicWidth).isEqualTo(px)
        assertWithMessage("the promote icon must be 24 dp")
            .that(drawable.intrinsicHeight).isEqualTo(px)
    }

    private fun assertVector(resId: Int, field: String) {
        val drawable = context.getDrawable(resId)
        assertWithMessage("$field field icon (resId $resId) does not load")
            .that(drawable).isNotNull()
        assertWithMessage("$field field icon must be a VectorDrawable, was ${drawable!!::class.java.name}")
            .that(drawable).isInstanceOf(VectorDrawable::class.java)
    }
}
