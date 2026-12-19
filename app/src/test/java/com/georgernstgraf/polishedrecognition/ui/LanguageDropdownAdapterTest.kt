package com.georgernstgraf.polishedrecognition.ui

import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.CustomLanguages
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * #244 (bugfix 1b): the shared language dropdown adapter.
 *
 * - The **filter** rule (`pitfalls/ime-field.md:45`): an empty constraint OR
 *   one exactly matching a list entry yields the FULL list — every trigger
 *   path (click, focus, the async filter landing after the click handler)
 *   then yields "all", so a set field text can never shrink the popup to the
 *   already chosen entry (the defect that killed the Workbench spinner). A
 *   partial query filters (Settings' search behaviour stays).
 * - The **row click**: the label's click calls the host's `onSelect` (the
 *   robust selection path, `pitfalls/ime-field.md:78`), never the internal
 *   ListView item-click machinery.
 * - The **trash**: GONE in every row when the host passes no delete callback
 *   (the Workbench), focusable=false (no focusable children in dropdown
 *   rows, `pitfalls/ime-field.md:41`).
 */
@RunWith(RobolectricTestRunner::class)
class LanguageDropdownAdapterTest {

    private val context get() = RuntimeEnvironment.getApplication()

    /** [LLM, English, Deutsch, Français] — the supplier's stand-in list. */
    private val all = listOf(
        CustomLanguages.NONE_TARGET_LANGUAGE,
        "English",
        "Deutsch",
        "Français",
    )

    private var selected: String? = null
    private var deleted: String? = null

    private fun adapter(onDelete: ((String) -> Unit)? = null) = LanguageDropdownAdapter(
        listSupplier = { all },
        onSelect = { item -> selected = item },
        onDelete = onDelete ?: { item -> deleted = item },
    )

    // ---------------------------------------------------------- the filter

    @Test
    fun `an empty constraint yields the full list`() {
        assertThat(LanguageDropdownAdapter.filtered(all, "")).isEqualTo(all)
        assertThat(LanguageDropdownAdapter.filtered(all, null)).isEqualTo(all)
        assertThat(LanguageDropdownAdapter.filtered(all, "   ")).isEqualTo(all)
    }

    @Test
    fun `a constraint exactly matching an entry yields the full list`() {
        // The #45 rule — exactly this case collapsed the Workbench popup to
        // the already chosen entry before, because the field's text IS the
        // constraint whenever the seed (or a pick) has set it.
        assertThat(LanguageDropdownAdapter.filtered(all, "English")).isEqualTo(all)
        assertThat(LanguageDropdownAdapter.filtered(all, "english")).isEqualTo(all)
        assertThat(LanguageDropdownAdapter.filtered(all, " Deutsch ")).isEqualTo(all)
        assertThat(LanguageDropdownAdapter.filtered(all, "LLM, keep language"))
            .isEqualTo(all)
    }

    @Test
    fun `a partial query filters and keeps the keep-language entry`() {
        val filtered = LanguageDropdownAdapter.filtered(all, "fra")

        assertThat(filtered).containsExactly(
            CustomLanguages.NONE_TARGET_LANGUAGE,
            "Français",
        ).inOrder()
    }

    @Test
    fun `a partial query matching nothing still offers the keep-language entry`() {
        val filtered = LanguageDropdownAdapter.filtered(all, "zzz")

        assertThat(filtered).containsExactly(CustomLanguages.NONE_TARGET_LANGUAGE)
    }

    // -------------------------------------------------------- the row click

    @Test
    fun `the row label click reports the selection to the host`() {
        val adapter = adapter()
        val row = adapter.getView(2, null, parent())

        row.findViewById<TextView>(R.id.language_name).performClick()

        assertThat(selected).isEqualTo("Deutsch")
        assertThat(deleted).isNull()
    }

    @Test
    fun `the row label click keeps the host free of adapter knowledge`() {
        // The same adapter instance, a second click on another row — the
        // callback always carries the row's item, never a position the host
        // has to resolve against its own list.
        val adapter = adapter()
        adapter.getView(3, null, parent()).findViewById<TextView>(R.id.language_name).performClick()
        assertThat(selected).isEqualTo("Français")
        adapter.getView(1, null, parent()).findViewById<TextView>(R.id.language_name).performClick()
        assertThat(selected).isEqualTo("English")
    }

    // -------------------------------------------------------------- trash

    @Test
    fun `without a delete callback the trash is gone in every row`() {
        val workbenchAdapter = LanguageDropdownAdapter(
            listSupplier = { all },
            onSelect = { item -> selected = item },
            onDelete = null,
        )

        for (position in all.indices) {
            val row = workbenchAdapter.getView(position, null, parent())
            val trash = row.findViewById<ImageButton>(R.id.delete_button)
            assertThat(trash.visibility).isEqualTo(android.view.View.GONE)
            // No focusable children in dropdown rows (pitfalls/ime-field.md:41).
            assertThat(trash.isFocusable).isFalse()
        }
    }

    @Test
    fun `with a delete callback custom rows carry the trash and built-ins do not`() {
        val adapter = adapter()

        val custom = adapter.getView(2, null, parent())
        assertThat(custom.findViewById<ImageButton>(R.id.delete_button).visibility)
            .isEqualTo(android.view.View.VISIBLE)

        val builtIn = adapter.getView(1, null, parent())
        assertThat(builtIn.findViewById<ImageButton>(R.id.delete_button).visibility)
            .isEqualTo(android.view.View.GONE)
    }

    @Test
    fun `the trash click reports the deletion to the host`() {
        val adapter = adapter()

        val row = adapter.getView(2, null, parent())
        row.findViewById<ImageButton>(R.id.delete_button).performClick()

        assertThat(deleted).isEqualTo("Deutsch")
        assertThat(selected).isNull()
    }

    // ------------------------------------------------------------- rebuild

    @Test
    fun `rebuild re-reads the supplier so the displayed list stays authoritative`() {
        var supplied = listOf("A", "B")
        val adapter = LanguageDropdownAdapter(
            listSupplier = { supplied },
            onSelect = { item -> selected = item },
            onDelete = null,
        )
        assertThat(adapter.count).isEqualTo(2)

        supplied = listOf("A", "B", "C")
        adapter.rebuild()

        assertThat(adapter.count).isEqualTo(3)
        assertThat(adapter.getItem(2)).isEqualTo("C")
    }

    /** #303: the activity measures the dropdown width from the shown list. */
    @Test
    fun `items exposes the current shown list`() {
        var supplied = listOf("A", "B")
        val adapter = LanguageDropdownAdapter(
            listSupplier = { supplied },
            onSelect = { item -> selected = item },
            onDelete = null,
        )
        assertThat(adapter.items()).containsExactly("A", "B").inOrder()

        supplied = listOf("A", "B", "C")
        adapter.rebuild()
        assertThat(adapter.items()).containsExactly("A", "B", "C").inOrder()
    }

    private fun parent(): ViewGroup {
        val root = android.widget.LinearLayout(context)
        root.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        return root
    }
}
