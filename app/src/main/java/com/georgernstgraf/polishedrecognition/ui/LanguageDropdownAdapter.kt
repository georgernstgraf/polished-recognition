package com.georgernstgraf.polishedrecognition.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable
import android.widget.ImageButton
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.CustomLanguages
import com.georgernstgraf.polishedrecognition.config.LanguageOptions

/**
 * #244 (bugfix wave): the language dropdown adapter, shared by the Workbench,
 * the IME and Settings — the Workbench spinner was a plain `ArrayAdapter`, and THAT
 * is why it "does not work at all" (owner): a plain ArrayAdapter FILTERS the
 * list against the field's own text. The seed sets that text on every visit
 * (`seedLanguageSpinner`), so the popup showed only the already chosen entry.
 * The documented fix is `pitfalls/ime-field.md:45` (the #50 round-2 finding):
 *
 * > return the full list from `performFiltering` when the constraint exactly
 * > matches a list entry — every trigger path then yields "all".
 *
 * So this adapter's filter yields the FULL list when the constraint is empty
 * OR exactly matches one entry (case-insensitive); only a non-exact,
 * non-empty constraint filters with `contains` (Settings' search behaviour
 * stays). The Settings reference implementation did NOT copy cleanly — it
 * filters on EVERY non-empty constraint and writes the global
 * `settings.targetLanguage` directly; both defects are avoided through the
 * callbacks instead (the host decides what "selected" means):
 *
 * - `listSupplier` — each screen supplies its own list. The Workbench uses
 *   [LanguageOptions.buildLanguageList], Settings
 *   [CustomLanguages.displayList]; [rebuild] re-reads it after a foregrounding
 *   so the displayed list is always authoritative (the #37 tap-to-open rule).
 * - `onSelect` — the ROW LABEL's click (the robust selection path after
 *   `pitfalls/ime-field.md:78`; the internal ListView item-click machinery is
 *   unreliable on Oplus). Settings keeps `settings.targetLanguage = …; setText;
 *   dismissDropDown`; the Workbench writes ONLY the per-visit
 *   `polishLanguage` — never `settings.targetLanguage` (CONVENTIONS:
 *   the per-visit language rule).
 * - `onDelete` — `null` hides the trash icon in EVERY row (the Workbench has
 *   nothing to delete); Settings passes its `deleteCustomLanguage`. The trash
 *   stays `focusable=false` (`pitfalls/ime-field.md:41` — no focusable
 *   children in dropdown rows).
 * - `itemLayoutRes` — the row layout (#308). The Workbench uses the themed
 *   `item_language_dropdown.xml` (label + optional trash); the IME passes the
 *   theme-coloured `ime_spinner_dropdown_item.xml` (a single TextView with
 *   the `language_name` id, `?android:attr/textColorPrimary`, no own
 *   background — the popup supplies it; the old #44 fixed-row workaround is
 *   retired since the keyboard carries the app theme, #314) and has no trash
 *   button. Both layouts carry `language_name`; a missing `delete_button`
 *   simply means "no trash".
 */
class LanguageDropdownAdapter(
    private val listSupplier: () -> List<String>,
    private val onSelect: (String) -> Unit,
    private val onDelete: ((String) -> Unit)? = null,
    private val itemLayoutRes: Int = R.layout.item_language_dropdown,
) : BaseAdapter(), Filterable {

    /** The rows the dropdown shows right now — refreshed from the supplier. */
    private var shown: List<String> = listSupplier()

    /** Re-reads the supplier — call whenever the underlying list may have changed. */
    fun rebuild() {
        shown = listSupplier()
        notifyDataSetChanged()
    }

    /**
     * #303: the options currently shown (after any filter/rebuild) — the
     * activity measures the dropdown width from THIS list, never from a
     * stale copy.
     */
    fun items(): List<String> = shown

    override fun getCount(): Int = shown.size

    override fun getItem(position: Int): String = shown[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val item = shown[position]
        val view = convertView
            ?: LayoutInflater.from(parent.context).inflate(itemLayoutRes, parent, false)
        val label = view.findViewById<TextView>(R.id.language_name)
        val delete: ImageButton? = view.findViewById(R.id.delete_button)
        label.text = item
        label.setOnClickListener {
            onSelect(item)
        }
        if (delete != null) {
            // pitfalls/ime-field.md:41 — no focusable children in dropdown
            // rows. Set in code as well: the XML attribute is verified
            // on-device (#59), but Robolectric's inflation drops it, and the
            // invariant is the one that keeps AbsListView's item-click
            // machinery working.
            delete.isFocusable = false
            delete.isFocusableInTouchMode = false
            when {
                onDelete == null -> delete.visibility = View.GONE
                CustomLanguages.isBuiltIn(item) -> delete.visibility = View.GONE
                else -> {
                    delete.visibility = View.VISIBLE
                    delete.imageTintList = label.textColors
                    delete.setOnClickListener {
                        onDelete(item)
                    }
                }
            }
        }
        return view
    }

    override fun getFilter(): Filter = object : Filter() {
        override fun performFiltering(constraint: CharSequence?): FilterResults {
            val filtered = filtered(listSupplier(), constraint?.toString())
            val results = FilterResults()
            results.values = ArrayList(filtered)
            results.count = filtered.size
            return results
        }

        @Suppress("UNCHECKED_CAST")
        override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
            shown = (results?.values as? List<*>)?.filterIsInstance<String>() ?: return
            notifyDataSetChanged()
        }
    }

    companion object {

        /**
         * #244: the filter decision, pure — the FULL list when the constraint
         * is empty OR exactly matches one entry (case-insensitive); a partial
         * query keeps the "LLM, keep language" entry and filters the rest by
         * `contains` (the Settings search behaviour). Pure so the #45 rule is
         * pinnable without the framework Filter's async plumbing.
         */
        internal fun filtered(all: List<String>, constraint: String?): List<String> {
            val query = constraint?.trim().orEmpty()
            if (query.isEmpty() || all.any { it.equals(query, ignoreCase = true) }) {
                // pitfalls/ime-field.md:45 — the FULL list when the constraint
                // is empty OR exactly matches one entry. Every trigger path
                // (click, focus, the async filter that lands AFTER the click
                // handler) then yields "all", so a set field text can never
                // shrink the list back down to the already chosen entry.
                return all
            }
            return all.filter { item ->
                item == LanguageOptions.NONE_TARGET_LANGUAGE ||
                    item.lowercase().contains(query.lowercase())
            }
        }
    }
}
