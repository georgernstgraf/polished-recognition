package com.georgernstgraf.polishedrecognition.ui

import android.animation.ObjectAnimator
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.ImageButton
import android.widget.Spinner
import androidx.core.view.isVisible
import com.georgernstgraf.polishedrecognition.R

/**
 * #302: the ONE (top) bar — `layout/workbench_bar_raw.xml`, included ONCE
 * (`raw_bar_top` above the Raw field). The #288/#291/#295 bottom bar is gone;
 * all actions live in this one bar. It is the outer masking bar (the theme
 * window background, #302 Q4) with two 2-dp foreground hairlines (30 % alpha,
 * #314 Q1) above and below and exactly ONE pill `raw_bar_one_pill` (`ui/FlexRow`,
 * wrap=true). Its flat children, in sketch order (#302 Q1): access toggle,
 * language, promote, Polish, wrap spinner, copy, share pick, share direct.
 * #303 adds the portrait-only row-break hairline `raw_bar_row_line` between
 * Polish and the wrap spinner (`setPortrait`), splitting the eight controls
 * into two lines in portrait; landscape keeps it GONE.
 *
 * This wrapper stays the module boundary: it resolves all children from its
 * OWN root and is the only handle the activity uses on the bar's children.
 * The wrap arrangement lives in `ui/FlexRow` (`ui/FlexRowPolicy`).
 *
 * It stays a thin view wrapper (no rules of its own): which controls are
 * enabled comes from [WorkbenchActions.enabled], the share ICON rule lives in
 * [SharePair].
 *
 * #242 (epic #249, rule 3) — the wrap-width spinner. It is a plain [Spinner]
 * over [WrapWidthPresets] and it reads/writes the SAME `SettingsStore.wrapWidth`
 * the Settings page's "Line wrap" field writes.
 */
internal class RawBar(
    private val root: View,
) {

    /**
     * The bar itself. Public for the structural uses the activity owns: the
     * sticky arithmetic reads its measured height and top and lifts it in Z
     * above the field it sticks over.
     */
    val view: View get() = root

    /**
     * The language dropdown. Public because the activity seeds the shared
     * [LanguageDropdownAdapter], mirrors the pick and reads the shown text.
     */
    val language: AutoCompleteTextView = root.findViewById(R.id.raw_bar_language)

    private val polish: ImageButton = root.findViewById(R.id.raw_bar_polish)
    private val copy: ImageButton = root.findViewById(R.id.raw_bar_copy)
    private val promote: ImageButton = root.findViewById(R.id.raw_bar_promote)
    private val rowLine: View = root.findViewById(R.id.raw_bar_row_line)

    /**
     * #242: the wrap-width spinner of the pill (epic #249, rule 3). Public
     * because the activity seeds it from `SettingsStore.wrapWidth` — see
     * [showWrapWidth].
     */
    val wrap: Spinner = root.findViewById(R.id.raw_bar_wrap)

    /**
     * #264: the share pair of this copy — the glyph (chooser) and the
     * remembered app's slot (the #270 dummy until the first pick, the logo
     * after). Its tint is adopted from [polish], so the colour stays where it
     * is declared (the layout's `?android:attr/textColorPrimary`).
     */
    val share = SharePair(
        pick = root.findViewById(R.id.bar_share_pick),
        direct = root.findViewById(R.id.bar_share_direct),
        tintSource = polish,
    )

    /**
     * #253/#303: the access button that heads this bar — ONE 48-dp target
     * carrying only the chevron. It adopts its tint from [polish].
     */
    private val toggle =
        FieldToggle(root.findViewById(R.id.raw_bar_toggle), tintSource = polish)

    /** #242: the widths the spinner offers right now, in adapter order. */
    private var wrapEntries: List<Int> = WrapWidthPresets.widths

    /** #242: the value the spinner currently SHOWS — picking it again is no choice. */
    private var wrapShown: Int = WrapWidthPresets.widths.first()

    /** #242: what a deliberate pick does — set by [bind], owned by the activity. */
    private var wrapPick: ((Int) -> Unit)? = null

    /**
     * #302 Q10: the in-flight rotation of the ✦ — a continuous 360° linear
     * animation while a polish request is running. [rotating] is the test
     * window into the animation state (Robolectric's animator clock is not
     * the contract; the start/stop idempotency is).
     */
    private var polishAnimator: ObjectAnimator? = null
    internal var rotating: Boolean = false
        private set

    init {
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
     * Binds the access button and the actions of this copy (Promote, Polish,
     * Copy, Share pair, wrap spinner). #302: the trash is gone; the copy is
     * the single Polished-else-Raw button; promote lives here now.
     */
    fun bind(
        onToggle: () -> Unit,
        onPromote: () -> Unit,
        onPolish: () -> Unit,
        onCopy: () -> Unit,
        onShare: () -> Unit,
        onShareDirect: () -> Unit,
        onWrapWidth: (Int) -> Unit,
    ) {
        toggle.setOnClickListener(onToggle)
        promote.setOnClickListener { onPromote() }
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
    }

    /**
     * #303: portrait shows the row-break hairline inside the pill, which
     * splits the eight controls into two lines (toggle · language · promote ·
     * polish / wrap · copy · share pick · share direct); landscape keeps it
     * GONE, so the fields wrap by width as before.
     */
    fun setPortrait(portrait: Boolean) {
        rowLine.isVisible = portrait
    }

    /**
     * #253: points the chevron at the Raw field. Called from the section's
     * apply, exactly where the caption row's chevron turns.
     */
    fun setExpanded(expanded: Boolean) {
        toggle.setExpanded(expanded)
    }

    /**
     * #302 Q12: re-measures the language field after every `setText`. The
     * hint that used to inflate the width measurement is gone (the label is
     * now the field's `contentDescription`); requesting a fresh layout makes
     * the underline end at the actual text and the next button move up.
     */
    fun refreshLanguageWidth() {
        language.requestLayout()
        language.invalidate()
    }

    /**
     * #302 Q10: starts/stops the endless 360° rotation of the ✦ together with
     * the in-flight dim. Idempotent: [updateChrome] runs on every keystroke
     * and must not restart the animation (which would snap the star to 0°).
     */
    fun setPolishing(polishing: Boolean) {
        if (polishing == rotating) return
        rotating = polishing
        if (polishing) {
            val animator = ObjectAnimator.ofFloat(polish, View.ROTATION, 0f, 360f).apply {
                duration = ROTATION_MS
                interpolator = LinearInterpolator()
                repeatCount = ObjectAnimator.INFINITE
            }
            polishAnimator = animator
            animator.start()
        } else {
            polishAnimator?.cancel()
            polishAnimator = null
            polish.rotation = 0f
        }
    }

    /** #302 Q10: the Activity calls this on destroy — never leave an animator behind. */
    fun stopRotation() {
        setPolishing(false)
    }

    /**
     * Applies the page's enable state and the in-flight polish alpha:
     * - the language spinner follows its own flag ([WorkbenchActions.Actions.language]);
     * - Copy and the share pair follow the shared text flag
     *   ([WorkbenchActions.Actions.copy] / [WorkbenchActions.Actions.share]):
     *   Polished when present, else Raw;
     * - Promote follows [WorkbenchActions.Actions.promote] (`hasPolished`);
     * - [polishAlpha] is the #213 in-flight dim (0.4) — the rotation is
     *   started separately through [setPolishing].
     */
    fun apply(actions: WorkbenchActions.Actions, polishAlpha: Float) {
        copy.isEnabled = actions.copy
        promote.isEnabled = actions.promote
        polish.isEnabled = actions.polish
        language.isEnabled = actions.language
        share.setEnabled(actions.share)
        polish.alpha = polishAlpha
        // #242: the wrap spinner stays enabled on EVERY page — the width is a
        // global OUTPUT setting, not a property of the shown dictation.
    }

    private companion object {
        /** #302 Q10: one rotation per second, linear, endless. */
        const val ROTATION_MS = 1000L
    }
}
