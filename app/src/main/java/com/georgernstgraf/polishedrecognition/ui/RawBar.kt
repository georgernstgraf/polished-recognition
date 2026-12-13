package com.georgernstgraf.polishedrecognition.ui

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Spinner
import com.georgernstgraf.polishedrecognition.R
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * #250: the ONE Raw bar — `layout/workbench_bar_raw.xml`, included TWICE
 * (raw_bar_top above the field, raw_bar_middle below it — the SEAM bar since
 * #288, which is the Raw bar plus the two Polished actions). Because both
 * includes inflate the same ids, every child id (`raw_bar_language`,
 * `raw_bar_polish`, `raw_bar_copy`, `raw_bar_share`) exists TWICE in the
 * document: a `findViewById(R.id.raw_bar_*)` from the activity root would
 * always return copy 1. This wrapper therefore resolves all children from
 * its OWN root — one instance per copy — and is the only handle the
 * activity uses on a Raw bar's children.
 *
 * It stays a thin view wrapper (no rules of its own): which controls are
 * enabled comes from [WorkbenchActions.enabled], the share ICON rule lives in
 * [SharePair] (#264: the glyph opens the picker, the remembered app's logo
 * beside it sends directly).
 *
 * #265 (epic #249, rule 10) — the ONE rule this class owns: the pill's
 * arrangement. `WorkbenchBarPolicy.twoRows` decides from the MEASURED width,
 * the fixed button columns and the language choice's own width, and this class
 * only carries the decision out:
 *  - one row — the head row (access button + language) takes the remaining
 *    width, the action row keeps its natural 48-dp buttons;
 *  - two rows — the head row is a full line of its own, the action buttons
 *    become equal columns (and the pill's pill-shaped background grows with
 *    the second line).
 * The re-decision runs on every layout pass of the pill (width change) and on
 * every language change (a longer name wraps, a shorter one unwraps), applied
 * only when the answer actually flips — a layout pass must not be given a
 * reason to repeat itself.
 *
 * #242 (epic #249, rule 3) — the wrap-width spinner of row 1. It is a plain
 * [Spinner] over [WrapWidthPresets] and it reads/writes the SAME
 * `SettingsStore.wrapWidth` the Settings page's "Line wrap" field writes: the
 * activity seeds every copy from the store whenever the Workbench becomes
 * visible and mirrors a pick into both copies, exactly the discipline the
 * language choice already follows. The pill owns no value of its own.
 */
internal class RawBar(
    private val root: View,
    /**
     * #288 — the SEAM bar's extra fixed columns: the two Polished actions
     * (✕ clear, ⇧ promote) that sit BESIDE this bar's action row
     * (`layout/workbench_bar_middle.xml`, `middle_bar_actions`). They are
     * fixed columns of the pill, so the wrap rule must COUNT them
     * ([fixedWidthPx] — the plan's `extraFixedColumns = 2`) and the one-row
     * arrangement must shrink them to 48-dp squares exactly like ✦/Copy.
     * The views travel with the count because that second half needs them;
     * `size` is the number the arithmetic reads.
     */
    private val extraColumns: List<View> = emptyList(),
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

    /**
     * #242: the wrap-width spinner of row 1 (epic #249, rule 3). Public because
     * the activity seeds it from `SettingsStore.wrapWidth` and mirrors a pick
     * into the other copy — see [showWrapWidth].
     */
    val wrap: Spinner = root.findViewById(R.id.raw_bar_wrap)

    /** #265: row 1 of the pill — the access button and the language choice. */
    private val head: View = root.findViewById(R.id.raw_bar_head)

    /** #265: row 2 of the pill — the action buttons as equal columns. */
    private val actions: View = root.findViewById(R.id.raw_bar_actions)

    /**
     * #264: the share pair of this copy — the glyph (chooser) and the
     * remembered app's slot (the #270 dummy until the first pick, the logo
     * after). Public because the activity paints the target on every
     * pairs. Its tint is adopted from [polish], so the colour stays where it
     * is declared (the layout's `pill_content`).
     */
    val share = SharePair(root.findViewById(R.id.raw_bar_share), tintSource = polish)

    /**
     * #253: the access button that heads this copy — chevron + Raw field icon
     * in ONE 48-dp target. It adopts its tint from [polish], so the colour
     * stays where it is declared (the layout's `pill_content`).
     */
    private val toggle =
        FieldToggle(root.findViewById(R.id.raw_bar_toggle), tintSource = polish)

    /** The arrangement last applied; `null` until the pill has been measured. */
    private var appliedTwoRows: Boolean? = null

    /** #242: the widths the spinner offers right now, in adapter order. */
    private var wrapEntries: List<Int> = WrapWidthPresets.widths

    /** #242: the value the spinner currently SHOWS — picking it again is no choice. */
    private var wrapShown: Int = WrapWidthPresets.widths.first()

    /** #242: what a deliberate pick does — set by [bind], owned by the activity. */
    private var wrapPick: ((Int) -> Unit)? = null

    init {
        toggle.setIcon(R.drawable.ic_field_raw)
        toggle.setContent(root.context.getString(R.string.workbench_raw_toggle_desc))
        // #265: the arrangement follows the width and the language name. The
        // MEASURE hook settles it in the very first layout pass (the pill's own
        // width arrives there); the layout listener catches every later change
        // (rotation, window resize, resizable windows).
        (root as? DividedRow)?.onMeasuredWidth = { width ->
            applyArrangement(width - root.paddingLeft - root.paddingRight)
        }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyArrangement() }
        language.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = applyArrangement()
        })
        // #270: the share slot is ALWAYS there (the dummy before the first
        // pick), so the pair's column count never moves — the hook stays for
        // the arrangement re-application on a target swap.
        share.onButtonsChanged = { applyArrangement() }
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
     * Settings detour lands here, task 4) and after every pick, on BOTH copies.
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

    /** Binds the access button and the three actions of this copy (Polish, Copy raw, Share). */
    fun bind(
        onToggle: () -> Unit,
        onPolish: () -> Unit,
        onCopy: () -> Unit,
        onShare: () -> Unit,
        onShareDirect: () -> Unit,
        onWrapWidth: (Int) -> Unit,
    ) {
        toggle.setOnClickListener(onToggle)
        polish.setOnClickListener { onPolish() }
        copy.setOnClickListener { onCopy() }
        wrapPick = onWrapWidth
        share.bind(
            // #178: the enable truth arrives with the first updateChrome();
            // until then the pair is honest and disabled.
            enabled = false,
            pick = onShare,
            direct = onShareDirect,
        )
        // #265: at bind time the pill may already be measured (a page rebuild
        // does not re-inflate the bars); without a width the first layout pass
        // does it.
        applyArrangement()
    }

    /**
     * #253: points this copy's chevron at the Raw field — [belowField] is false
     * for the top copy, true for the bottom one. Called from the section's
     * apply, exactly where the caption row's chevron turns.
     */
    fun setExpanded(expanded: Boolean, belowField: Boolean) {
        toggle.setExpanded(expanded, belowField)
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
     */
    fun apply(actions: WorkbenchActions.Actions, polishAlpha: Float) {
        copy.isEnabled = actions.copyRaw
        polish.isEnabled = actions.polish
        language.isEnabled = actions.language
        // #264: the pair shares ONE enable state — the field's own share flag.
        share.setEnabled(actions.shareRaw)
        polish.alpha = polishAlpha
        // #242: the wrap spinner stays enabled on EVERY page — the width is a
        // global OUTPUT setting (it wraps the text of all fields), not a
        // property of the shown dictation, so a leftover page must not lock it.
    }

    // ------------------------------------------------ #265: the arrangement

    /**
     * Re-decides the pill's arrangement against the measured width and applies
     * it when the answer flips. Nothing happens before the first measurement
     * (no width, no honest arithmetic) or when the answer is the applied one.
     *
     * Called from three places, and all three matter: the pill's MEASURE hook
     * (the first layout pass already needs the right arrangement — see
     * [DividedRow.onMeasuredWidth]), its layout listener (a later resize) and
     * the language's text watcher (a longer name wraps, a shorter one unwraps).
     */
    private fun applyArrangement(
        availablePx: Int = root.width - root.paddingLeft - root.paddingRight,
    ) {
        if (availablePx <= 0) return
        val density = root.resources.displayMetrics.density
        val twoRows = WorkbenchBarPolicy.twoRows(
            availablePx = availablePx,
            fixedPx = fixedWidthPx(density),
            languageMinPx = WorkbenchBarPolicy.languageWidthPx(languageNeededPx(), density),
        )
        if (twoRows == appliedTwoRows) return
        appliedTwoRows = twoRows
        (root as LinearLayout).orientation =
            if (twoRows) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        // Both lines span the pill when it wraps; in one row the head takes the
        // REST of the width (so the language does, `weight` inside it) and the
        // action row hugs its buttons.
        head.layoutParams = rowParams(
            width = if (twoRows) ViewGroup.LayoutParams.MATCH_PARENT else 0,
            weight = if (twoRows) 0f else 1f,
        )
        // #288: on the SEAM bar the action row is not a line of the pill but
        // ONE weighted column of `middle_bar_actions`, which carries the two
        // Polished actions beside it — so it is always the row that spans (or
        // hugs), and the action row keeps its share of the columns.
        val extrasRow = if (extraColumns.isEmpty()) null else actions.parent as? View
        actions.layoutParams = if (extrasRow == null) {
            rowParams(
                width = if (twoRows) {
                    ViewGroup.LayoutParams.MATCH_PARENT
                } else {
                    ViewGroup.LayoutParams.WRAP_CONTENT
                },
                weight = 0f,
            )
        } else {
            rowParams(
                width = if (twoRows) 0 else ViewGroup.LayoutParams.WRAP_CONTENT,
                weight = if (twoRows) ACTION_COLUMNS.toFloat() else 0f,
            )
        }
        extrasRow?.layoutParams = rowParams(
            width = if (twoRows) {
                ViewGroup.LayoutParams.MATCH_PARENT
            } else {
                ViewGroup.LayoutParams.WRAP_CONTENT
            },
            weight = 0f,
        )
        setColumn(polish, twoRows)
        setColumn(copy, twoRows)
        for (extra in extraColumns) setColumn(extra, twoRows)
        share.distributeAsColumns(twoRows)
    }

    private fun rowParams(width: Int, weight: Float): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, weight)

    /**
     * #265/#242: the pill's fixed columns for the wrap rule — the access
     * button and the two single action buttons, plus the share pair's TWO
     * slots (#270: dummy or logo, the pair always spans both), plus the wrap
     * spinner's own slot in row 1 (#242), plus the SEAM bar's two extra
     * columns (#288: ✕/⇧ — nine slots must never share one line). The
     * spinner's width is read from the layout `workbench_bar_raw_head.xml`
     * inflated (44 dp), never repeated as a constant here: one definition, no
     * drift.
     */
    private fun fixedWidthPx(density: Float): Int {
        val wrapPx = wrap.layoutParams?.width?.takeIf { it > 0 } ?: 0
        return ((BUTTON_DP * density).roundToInt()) *
            (3 + share.visibleButtonCount() + extraColumns.size) + wrapPx
    }

    /** A button as an equal column ([column]) or as its natural 48-dp square. */
    private fun setColumn(button: View, column: Boolean) {
        val params = button.layoutParams as LinearLayout.LayoutParams
        params.width =
            if (column) 0 else (BUTTON_DP * button.resources.displayMetrics.density).roundToInt()
        params.weight = if (column) 1f else 0f
        button.layoutParams = params
    }

    /**
     * What the language choice needs to show its name in full: the text (or the
     * hint while nothing is chosen) plus the field's own horizontal padding.
     * The floor below that — [WorkbenchBarPolicy.LANGUAGE_FLOOR_DP] — belongs to
     * the rule, not here.
     */
    private fun languageNeededPx(): Int {
        val shown = language.text?.toString().orEmpty()
            .ifEmpty { language.hint?.toString().orEmpty() }
        val textPx = if (shown.isEmpty()) 0 else ceil(language.paint.measureText(shown)).toInt()
        return textPx + language.paddingLeft + language.paddingRight
    }

    private companion object {
        /** The 48-dp square every bar button gets from `@style/WorkbenchIconButton` (#213). */
        const val BUTTON_DP = 48

        /**
         * #288: the column weights the action row itself carries — ✦ 1 · Copy 1
         * · share pair 2 (declared in `workbench_bar_raw_actions.xml`). The seam
         * bar gives that row exactly this weight so its six targets (four here
         * plus ✕ and ⇧) read as six EQUAL columns.
         */
        const val ACTION_COLUMNS = 4
    }
}
