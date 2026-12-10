package com.georgernstgraf.polishedrecognition.ui

import android.content.ComponentName
import android.content.Intent
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * #263 (share wave): the remembered share target as a full component.
 *
 * The intent factory and the parser are the whole contract between the
 * chooser callback (#244) and the direct send (#264); starting the intent is
 * deliberately not here.
 */
@RunWith(RobolectricTestRunner::class)
class ShareTargetTest {

    private val component = ComponentName("com.example.app", "com.example.app.ShareActivity")

    @Test
    fun `directIntent carries the component, the action, the type and the text`() {
        val intent = ShareTarget.directIntent(component, "hello world")

        assertThat(intent.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(intent.type).isEqualTo("text/plain")
        assertThat(intent.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("hello world")
        assertThat(intent.component).isEqualTo(component)
        // A direct intent setPackage()s nothing — the component is the address.
        assertThat(intent.`package`).isNull()
    }

    @Test
    fun `fallbackIntent carries the package and no component`() {
        val intent = ShareTarget.fallbackIntent("com.example.app", "hello world")

        assertThat(intent.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(intent.type).isEqualTo("text/plain")
        assertThat(intent.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("hello world")
        assertThat(intent.`package`).isEqualTo("com.example.app")
        assertThat(intent.component).isNull()
    }

    @Test
    fun `parse returns null for an absent or blank value`() {
        assertThat(ShareTarget.parse(null)).isNull()
        assertThat(ShareTarget.parse("")).isNull()
        assertThat(ShareTarget.parse("   ")).isNull()
    }

    @Test
    fun `parse returns null for a broken value`() {
        assertThat(ShareTarget.parse("not-a-component")).isNull()
        assertThat(ShareTarget.parse("com.example.app/")).isNull()
        assertThat(ShareTarget.parse("/com.example.app.Activity")).isNull()
        assertThat(ShareTarget.parse("com.example.app")).isNull()
    }

    @Test
    fun `parse round-trips the flattened component`() {
        assertThat(ShareTarget.parse(component.flattenToString()))
            .isEqualTo(component)
        // The stored value of #263 is exactly ComponentName.flattenToString().
        assertThat(component.flattenToString())
            .isEqualTo("com.example.app/com.example.app.ShareActivity")
    }
}
