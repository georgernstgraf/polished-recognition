package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.ImageButton
import android.widget.Spinner
import com.georgernstgraf.polishedrecognition.R

/**
 * #250/#291/#295: the ONE Raw bar — `layout/workbench_bar_raw.xml`, included
 * ONCE (`raw_bar_top` above the field). It is the outer masking bar
 * (`@color/surface`) with exactly ONE pill `raw_bar_one_pill` (`ui/FlexRow`,
 * wrap=true) whose flat children are, in sketch order: access toggle,
 * language, delete-whole-dictation, Copy, Polish, wrap spinner, share pick,
 * share direct (#296: the spinner moved after ✦; the share pair are flat
 * siblings in both bars).
 *
 * This wrapper stays the module boundary: it resolves all children from its
 * OWN root and is the only handle the activity uses on a Raw bar's children.
 * The wrap arrangement is no longer this class's job — `ui/FlexRow` measures
 * and breaks the lines itself (#295; the #265 `WorkbenchBarPolicy.twoRows`
 * arithmetic and the two-row modules are gone).
 *
 * It stays a thin view wrapper (no rules of its own): which controls are
 * enabled comes from [WorkbenchActions.enabled], the share ICON rule lives in
 * [SharePair] (#264: the glyph opens the picker, the remembered app's logo
 * beside it sends directly).
 *
 * #242 (epic #249, rule 3) — the wrap-width spinner. It is a plain [Spinner]
 * over [WrapWidthPresets] and it reads/writes the SAME `SettingsStore.wrapWidth`
 * the Settings page's "Line wrap" field writes: the activity seeds the bar
 * from the store whenever the Workbench becomes visible and mirrors a pick in
 * it, exactly the discipline the language choice already follows. The pill
 * owns no value of its own.
 */
internal class RawBar(
    private val root: View,
) {

    /**
     * The bar itself. Public for the structural uses the activity owns: the
     * sticky arithmetic reads its measured height and top (#266) and lifts it
     * in Z above the field it sticks over.
     */
    val view: View get() = root

    /**
     * The language dropdown. Public because the activity seeds the shared
     * [LanguageDropdownAdapter], mirrors the pick and reads the shown text.
     */
    val language: AutoCompleteTextView = root.findViewById(R.id.raw_bar_language)

    private val polish: ImageButton = root.findViewById(R.id.raw_bar_polish)
    private val copy: ImageButton = root.findViewById(R.id.raw_bar_copy)

    /** #295: deletes the WHOLE dictation — touch and hold; a tap shows a hint. */
    private val trash: ImageButton = root.findViewById(R.id.raw_bar_trash)

    /**
     * #242: the wrap-width spinner of the pill (epic #249, rule 3). Public
     * because the activity seeds it from `SettingsStore.wrapWidth` — see
     * [showWrapWidth].
     */
    val wrap: Spinner = root.findViewById(R.id.raw_bar_wrap)

    /**
     * #264: the share pair of this copy — the glyph (chooser) and the
     * remembered app's slot (the #270 dummy until the first pick, the logo
     * after). Public because the activity paints the target on every pair.
     * Its tint is adopted from [polish], so the colour stays where it is
     * declared (the layout's `?android:attr/textColorPrimary`).
     */
    val share = SharePair(
        pick = root.findViewById(R.id.bar_share_pick),
        direct = root.findViewById(R.id.bar_share_direct),
        tintSource = polish,
    )

    /**
     * #253: the access button that heads this copy — chevron + Raw field icon
     * in ONE 48-dp target. It adopts its tint from [polish], so the colour
     * stays where it is declared (the layout's `?android:attr/textColorPrimary`).
     */
    private val toggle =
        FieldToggle(root.findViewById(R.id.raw_bar_toggle), tintSource = polish)

    /** #242: the widths the spinner offers right now, in adapter order. */
    private var wrapEntries: List<Int> = WrapWidthPresets.widths

    /** #242: the value the spinner currently SHOWS — picking it again is no choice. */
    private var wrapShown: Int = WrapWidthPresets.widths.first()

    /** #242: what a deliberate pick does — set by [bind], owned by the activity. */
    private var wrapPick: ((Int) -> Unit)? = null

    init {
        toggle.setIcon(R.drawable.ic_field_raw)
        toggle.setContent(root.context.getString(R.string.workbench_raw_toggle_desc))
        // #242: only a DELIBERATE pick writes the store. The render's own
        // selection notifications arrive late (an adapter swap posts one for
        // position 0 before `setSelection` takes effect), so the listener trusts
        // the spinner's CURRENT selection and the value it already displays —
        // never a "rendering" flag, which would race exactly those posts.
        wrap.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long,
            ) {
                if (position != wrap.selectedItemPosition) return
                val width = wrapEntries.getOrNull(position) ?: return
                if (width == wrapShown) return
                wrapShown = width
                wrapPick?.invoke(width)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        // The pill must never show an empty slot: a bar built without the
        // activity's seed (tests, a reinstantiated view) starts on the first
        // preset, and the seed corrects it before the first frame.
        showWrapWidth(WrapWidthPresets.widths.first())
    }

    /**
     * #242 (epic #249, rule 3): shows [stored] — the four presets, or the
     * stored value as its own entry when it is none of them
     * ([WrapWidthPresets.entries]: a stored 90 shows "90", never "80").
     *
     * The activity calls this on every [WorkbenchActivity.onResume] (so a
     * Settings detour lands here, task 4) and after every pick.
     */
    fun showWrapWidth(stored: Int) {
        val shown = WrapWidthPresets.normalised(stored)
        wrapEntries = WrapWidthPresets.entries(shown)
        wrapShown = shown
        wrap.adapter = ArrayAdapter(
            root.context,
            R.layout.workbench_wrap_spinner_item,
            wrapEntries.map(WrapWidthPresets::label),
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        val index = wrapEntries.indexOf(shown)
        if (index > 0) wrap.setSelection(index, false)
    }

    /**
     * Binds the access button and the actions of this copy (Polish, Copy raw,
     * Share, Delete whole dictation). The trash button's TAP only shows the
     * hint ([onTrashHint]); its LONG-PRESS deletes the whole dictation
     * ([onTrash]) — consumed, no dialog, no undo (#295 Q3).
     */
    fun bind(
        onToggle: () -> Unit,
        onPolish: () -> Unit,
        onCopy: () -> Unit,
        onShare: () -> Unit,
        onShareDirect: () -> Unit,
        onWrapWidth: (Int) -> Unit,
        onTrash: () -> Unit,
        onTrashHint: () -> Unit,
    ) {
        toggle.setOnClickListener(onToggle)
        polish.setOnClickListener { onPolish() }
        copy.setOnClickListener { onCopy() }
        trash.setOnClickListener { onTrashHint() }
        trash.setOnLongClickListener {
            onTrash()
            true
        }
        wrapPick = onWrapWidth
        share.bind(
            // #178: the enable truth arrives with the first updateChrome();
            // until then the pair is honest and disabled.
            enabled = false,
            pick = onShare,
            direct = onShareDirect,
        )
    }

    /**
     * #253: points the chevron at the Raw field. Called from the section's
     * apply, exactly where the caption row's chevron turns.
     */
    fun setExpanded(expanded: Boolean) {
        toggle.setExpanded(expanded)
    }

    /**
     * Applies the page's enable state and the in-flight polish alpha —
     * exactly the state the two hand-copied bars received before #250, with
     * the rule comments that belong to it:
     *
     * - The language spinner follows its OWN flag ([WorkbenchActions.Actions.language],
     *   #244 bugfix 1b): enabled wherever the page CAN carry text (disabled
     *   only on a leftover page), never coupled to `polish`.
     * - The share flag is the field's own flag ([WorkbenchActions.Actions.shareRaw],
     *   R2/B7): a page shares from exactly the field that carries text.
     * - [polishAlpha] is the #213 in-flight state: dimmed while a polish runs,
     *   full alpha once it settles.
     * - #295: the trash button (delete the WHOLE dictation) follows
     *   [WorkbenchActions.Actions.deleteDictation] = `hasRaw && !polishing` —
     *   disabled on the empty compose slot, on a leftover and while a polish
     *   is in flight.
     */
    fun apply(actions: WorkbenchActions.Actions, polishAlpha: Float) {
        copy.isEnabled = actions.copyRaw
        polish.isEnabled = actions.polish
        language.isEnabled = actions.language
        trash.isEnabled = actions.deleteDictation
        // #264: the pair shares ONE enable state — the field's own share flag.
        share.setEnabled(actions.shareRaw)
        polish.alpha = polishAlpha
        // #242: the wrap spinner stays enabled on EVERY page — the width is a
        // global OUTPUT setting (it wraps the text of all fields), not a
        // property of the shown dictation, so a leftover page must not lock it.
    }
}
