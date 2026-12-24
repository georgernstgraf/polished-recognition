package com.georgernstgraf.polishedrecognition.service

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

/**
 * #304/#334: the pause/resume button stays a plain `ImageButton` with the
 * same id, 72-dp height, weight 1, scale 1.5, borderless ripple and the XML
 * foreground tint — the custom drawable is swapped in at runtime for EVERY
 * state (RECORDING, PAUSED, PROCESSING, IDLE), and the tint keeps the XML
 * fallback glyph visible on any overlay (B1; #314: the tint is the theme text
 * role). Static XML guard in the `ImeSwitchGlyphTest` pattern: pure JUnit, no
 * Robolectric.
 */
class ImePauseButtonLayoutTest {

    private val layout: File = File(
        System.getProperty("user.dir") ?: ".",
        "src/main/res/layout/ime_voice_input.xml"
    )

    private fun buttonBlock(): String {
        val lines = layout.readText().lines()
        val idIndex = lines.indexOfFirst { it.contains("ime_pause_resume_button") }
        assertThat(idIndex).isAtLeast(0)
        val openIndex = (idIndex - 1 downTo 0).first { lines[it].contains("<") }
        val closeIndex = (idIndex until lines.size).first { lines[it].contains("/>") }
        return lines.subList(openIndex, closeIndex + 1).joinToString("\n")
    }

    @Test
    fun `the pause button keeps its ImageButton geometry, ripple and tint`() {
        val block = buttonBlock()
        assertThat(block).contains("<ImageButton")
        assertThat(block).contains("""android:id="@+id/ime_pause_resume_button"""")
        assertThat(block).contains("""android:layout_width="0dp"""")
        assertThat(block).contains("""android:layout_weight="1"""")
        assertThat(block).contains("""android:layout_height="72dp"""")
        assertThat(block).contains("""android:scaleType="centerInside"""")
        assertThat(block).contains("""android:scaleX="1.5"""")
        assertThat(block).contains("""android:scaleY="1.5"""")
        assertThat(block)
            .contains("""android:background="?android:attr/selectableItemBackgroundBorderless"""")
        assertThat(block).contains("""android:tint="?android:attr/textColorPrimary"""")
        // XML fallback src stays the pause glyph (replaced at runtime).
        assertThat(block).contains("""android:src="@drawable/ic_pause"""")
    }
}
