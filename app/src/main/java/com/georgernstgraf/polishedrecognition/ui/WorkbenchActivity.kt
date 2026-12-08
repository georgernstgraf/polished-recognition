package com.georgernstgraf.polishedrecognition.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.LanguageOptions
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.delivery.ClipboardDelivery
import com.georgernstgraf.polishedrecognition.dictation.Dictation
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.network.ReconnectMonitor
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.recovery.RecoveryCoordinator
import com.georgernstgraf.polishedrecognition.recovery.RecoveryReason
import com.georgernstgraf.polishedrecognition.recovery.RecoveryRestore
import com.georgernstgraf.polishedrecognition.recovery.RecoveryShare
import android.service.chooser.ChooserResult
import androidx.core.content.ContextCompat
import com.georgernstgraf.polishedrecognition.service.ImeTranscriptHeightPolicy
import com.georgernstgraf.polishedrecognition.service.MaxHeightScrollView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.ceil

/**
 * #169 (epic #166): the Workbench — the app's own window. A FIFO of
 * dictations, each one raw transcript plus at most one polished transcript,
 * navigated with ◀ / ▶.
 *
 * The IME stays the dictation surface: the Workbench only supplies a focused,
 * editable field for it (D10 — the insertion lands at the caret) and observes
 * the shared [VoiceSessionController] through a **secondary** listener (D3:
 * only Workbench dictations enter the FIFO). It must never call `attach()` —
 * that would overwrite the IME's primary callback and consume the held
 * `pendingResult`, i.e. deafen the keyboard.
 *
 * #173 amends the entry model:
 *  - **the visible page decides the target** (decision 1): compose slot ⇒ NEW,
 *    a stored dictation ⇒ RAW_EDIT. A stored page never creates an entry.
 *  - the **compose slot** is transient: shown on entry, never persisted while
 *    empty, outside the ring, materialised on pause / ＋ / a navigation with
 *    content (decision 2).
 *  - the ring is **last-touched (MRU)** order with wrap-around (decisions 5/7).
 *
 * #178 redesigns the surface:
 *  - the header carries **icons only** (◀ position ⚙ ＋ ▶), no title;
 *  - **Polished is read-only** ([TextView], never a dictation target): the
 *    pipeline produces it, the user only promotes or empties it;
 *  - the actions sit in **three zones** — A above Raw, B below Raw, C below
 *    Polished — with two Polish sites sharing one per-visit language;
 *  - every enable state comes from [WorkbenchActions], never from a rule
 *    written here; promote/clear go through [DictationStore] only.
 *
 * Delivery (D11/#170): the completed transcript goes to the clipboard on a
 * send; a **changed** raw field that loses focus delivers itself; the per-field
 * copy button always delivers what is visible. The clipboard is marked
 * sensitive on API 33+ (D12).
 *
 * #188 merges the leftovers into the ring: a page is a [WorkbenchPage.Stored]
 * dictation **or** a [WorkbenchPage.Leftover] (an unfinished journal session,
 * ordered by its start — [WorkbenchPages]). A leftover page has no text at all:
 * Raw is read-only and non-focusable (the IME must never commit into it),
 * [DictationTarget] is NEW there, the stamp line carries its reason, and the
 * four recovery actions sit on the page itself. The #185 recovery screen is retired
 * with that; the Workbench is the only screen and the only owner of
 * [RecoveryCoordinator.onFinished].
 *
 * #191 puts the actions DIRECTLY under the when-line (reason and way out
 * together at the top, found by paging 1/3 · 2/3 · 3/3 on a device otherwise)
 * and makes the banner the one affordance that leads there: accent bar under
 * the header, count + newest stamp + "tap to open", GONE at zero.
 *
 * #189 brings the `<summary>`-style accordion back for BOTH sections (Raw and
 * Polished): the label row collapses its field and shows a one-line preview,
 * the state lives for one visit, and a take always opens Raw (a collapsed
 * field has no input connection). The two action rows below are identical —
 * promote + empty Polished at both Polish sites, with promote as an up arrow.
 *
 * #239/#240 give the Raw section its own contract, AMENDED by #244: the
 * collapsed state is a real greyed PREVIEW area again ([rawPreview] inside
 * its own capped scroller — never the editable field), capped at half of the
 * VISIBLE window's remaining space while Polished carries text and at the
 * full remaining height when it does not; the expanded state is editable
 * inside a height cap (half of the visible window's remaining space — the
 * #232 pattern), so the action bars above and below stay on the page, and
 * the page never scrolls itself (a bring-into-view request is refused by
 * [StableScrollView]; growth is handled inside the Raw area with the
 * layout-change caret hook, which fires only on real text/caret changes).
 * Polished keeps the #189 shape. Each expanded field carries its action bar
 * TWICE, a collapsed one exactly once; the Polished bar's bottom copy is the
 * sticky bar below the scroll view.
 */
class WorkbenchActivity : Activity() {

    private lateinit var app: PolishedRecognitionApp
    private lateinit var settings: SettingsStore
    private lateinit var store: DictationStore
    private lateinit var controller: VoiceSessionController

    private lateinit var root: View
    private lateinit var rawField: EditText

    /**
     * #222: the owned toast strip host — attached in onCreate, detached in
     * onDestroy. Internal: the test window into the owned toasts (the
     * ShadowToast shadow never sees a strip message).
     */
    internal var toastStripHost: WorkbenchToastStripHost? = null

    /** #178: Polished is read-only — the pipeline owns it, the user promotes it. */
    private lateinit var polishedField: TextView
    private lateinit var positionLabel: TextView
    private lateinit var emptyHint: TextView

    /** #188: the page's "when" line — empty on the compose slot, so GONE there. */
    private lateinit var stampLabel: TextView

    /** #188: the four actions of a leftover page — GONE on every other page. */
    private lateinit var leftoverActions: LinearLayout
    private lateinit var retryButton: Button
    private lateinit var restoreButton: Button
    private lateinit var shareButton: Button
    private lateinit var dismissButton: Button

    private lateinit var prevButton: ImageButton
    private lateinit var nextButton: ImageButton
    private lateinit var newButton: ImageButton
    private lateinit var settingsButton: ImageButton

    /**
     * #244: the field bars. Every EXPANDED field carries its bar TWICE
     * (above and below the field — "vollkommen dupliziert"); every COLLAPSED
     * field carries exactly ONE: Raw keeps its top copy (the row's
     * Collapse-Preview control lives there), Polished keeps only the sticky
     * bar — its bottom copy, a SIBLING below the scroll view, visible in
     * every state. Both copies of a bar have identical children and are
     * bound together in [updateChrome].
     */
    private lateinit var actionsRawTop: LinearLayout
    private lateinit var actionsRawBottom: LinearLayout
    private lateinit var actionsPolishedTop: LinearLayout
    private lateinit var actionsPolishedBottom: LinearLayout

    private lateinit var copyRawButton: ImageButton
    private lateinit var copyRawTopButton: ImageButton
    private lateinit var copyRawBottomButton: ImageButton
    private lateinit var copyPolishedButton: ImageButton
    private lateinit var copyPolishedTopButton: ImageButton
    private lateinit var copyPolishedBottomButton: ImageButton
    private lateinit var promoteBButton: ImageButton
    private lateinit var clearPolishedBButton: ImageButton
    private lateinit var promoteTopButton: ImageButton
    private lateinit var clearPolishedTopButton: ImageButton
    private lateinit var promoteBottomButton: ImageButton
    private lateinit var clearPolishedBottomButton: ImageButton
    // #213 icon wave: Polish is an icon-only ImageButton now — the in-flight
    // state reads from the icon's alpha (see the bind), not from a text swap.
    private lateinit var polishA: ImageButton
    private lateinit var polishB: ImageButton
    private lateinit var repolishTopButton: ImageButton
    private lateinit var repolishBottomButton: ImageButton
    private lateinit var languageA: AutoCompleteTextView
    private lateinit var languageB: AutoCompleteTextView
    private lateinit var shareRawTopButton: ImageButton
    private lateinit var shareRawBottomButton: ImageButton
    private lateinit var sharePolishedTopButton: ImageButton
    private lateinit var sharePolishedBottomButton: ImageButton

    /**
     * #244 (share wave): the four share buttons carry the LAST shared app's
     * icon; the tint is captured per button at inflation (the layout tint:
     * accent_on_red on the red pill, textColorSecondary on the neutral bars)
     * and restored when the generic glyph comes back — a foreign logo must
     * never appear as a one-colour silhouette (R2/N2).
     */
    private val shareTints = mutableMapOf<Int, ColorStateList?>()
    private val shareButtons: List<ImageButton>
        get() = listOf(
            shareRawTopButton,
            shareRawBottomButton,
            sharePolishedTopButton,
            sharePolishedBottomButton,
        )

    /**
     * #244 (share wave): the chooser's callback receiver — a PRIVATE,
     * NOT_EXPORTED broadcast receiver registered once in onCreate and
     * unregistered once in onDestroy (the field-grown pattern of
     * [toastStripHost]). It reads BOTH callback payload forms with the
     * API-35 guard (see [readChosenComponent]) and persists the chosen
     * app's package name.
     */
    internal val lastShareReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val component = readChosenComponent(intent) ?: return
            settings.lastShareTarget = component.packageName
            renderShareIcon()
        }
    }

    /**
     * #244 (share wave): the chooser's sender — ONE PendingIntent for all
     * four share buttons; MUTABLE is mandatory (the system writes the
     * callback payload INTO the intent; an immutable PendingIntent lets the
     * callback silently disappear), and under targetSdk 36 an explicit flag
     * is required anyway. The broadcast intent carries setPackage — the
     * implicit-delivery guard that keeps the NOT_EXPORTED registration
     * compatible.
     */
    /** `internal` for the tests: the PendingIntent's flags under test. */
    internal val shareSender: PendingIntent by lazy {
        PendingIntent.getBroadcast(
            this,
            0,
            Intent(ACTION_SHARE_TARGET_PICKED).setPackage(packageName),
            pendingIntentFlags(),
        )
    }

    /**
     * #189: the two summary rows — a tap collapses or expands the section
     * underneath, the chevron says which state it is in, and the preview line
     * stands in for the text while the field is collapsed. The state lives for
     * ONE visit (never persisted, never restored), exactly like #173's
     * accordion before #178 dropped it.
     */
    private lateinit var rawToggle: LinearLayout
    private lateinit var rawChevron: ImageView

    /**
     * #239: the capped inner scroller around the EDITABLE Raw field
     * (#244 amended the collapsed stand-in: that is now the greyed preview
     * area [rawPreviewScroll], never this scroller). Expanded it caps the
     * editable field at half of the VISIBLE window's remaining space —
     * growth is handled here, never by the page (#240).
     */
    private lateinit var rawScroll: MaxHeightScrollView

    /**
     * #244 (layout wave): the Raw section's open/closed state — one state per
     * visit, never persisted (#189). AMENDED against #239: the collapsed
     * state is no longer the capped field itself but a real PREVIEW area
     * ([rawPreview] inside [rawPreviewScroll]) — the owner wanted a reading
     * surface, not the editable field as a stand-in.
     */
    private var rawExpanded = true

    /**
     * #244: the second stage of the collapsed Raw state — the preview area is
     * folded away entirely (only the field row remains) and the other field
     * gets the freed space. A pure reading position: never persisted, never
     * restored; expanded Raw resets it, so a fresh collapse shows the preview
     * first.
     */
    private var rawPreviewCollapsed = false

    /**
     * #244: the raw PREVIEW (a TextView, never the EditText) and the
     * mandatory "None Yet" placeholders of the collapsed, empty state —
     * shown on every normal page (compose slot, stored dictations) for BOTH
     * fields; a leftover page shows neither (its reason-aware hint is the
     * only empty statement, `pitfalls/workbench.md`).
     */
    private lateinit var rawPreviewScroll: MaxHeightScrollView
    private lateinit var rawPreview: TextView
    private lateinit var noneYetRaw: TextView
    private lateinit var noneYetPolished: TextView

    /**
     * #244: the Collapse-Preview control of the collapsed Raw field row —
     * folds the preview away / brings it back (a toggle).
     */
    private lateinit var collapsePreviewButton: Button

    /**
     * #244: the Polished section's open/closed state, stored explicitly now —
     * the visibility matrix (placeholders, one-line preview, the bars) reads
     * the state, not the field's visibility.
     */
    private var polishedExpanded = true

    /**
     * #189: the two summary rows — a tap collapses or expands the section
     * underneath, the chevron says which state it is in, and the preview line
     * stands in for the text while the field is collapsed. The state lives for
     * ONE visit (never persisted, never restored), exactly like #173's
     * accordion before #178 dropped it.
     */
    private lateinit var polishedToggle: LinearLayout
    private lateinit var polishedChevron: ImageView
    private lateinit var polishedPreview: TextView

    /**
     * #188: the ring — stored dictations AND the journal's leftovers as pages
     * of ONE list, ascending by their last change ([WorkbenchPages.merge]).
     * The last element is "newest"; the compose slot stays outside it.
     */
    private var pages: List<WorkbenchPage> = emptyList()

    /** The journal scan behind the leftover pages and the banner (#185). */
    private var leftovers: List<WorkbenchPage.Leftover> = emptyList()

    /**
     * [FifoNavigation.COMPOSE_INDEX] on the entry page, otherwise the position
     * of the shown page in [pages].
     */
    private var index = FifoNavigation.COMPOSE_INDEX
    private var currentId: String? = null

    /** The session id of the shown page when it is a leftover (#188). */
    private var currentSession: String? = null

    /**
     * #188: the session this screen last asked for a MANUAL re-run, so a
     * finished run can tell "it became text" from "it is still pending".
     */
    private var manualSession: String? = null

    /** The transient compose slot's content, while it is not yet materialised. */
    private var composeRaw = ""
    private var composePolished = ""

    /** True while [render] writes the fields — edits are not user edits. */
    private var rendering = false

    /** The Workbench is the visible surface, so a transcript belongs to it (D3). */
    private var visible = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /**
     * #244 (bugfix wave): the system insets as last dispatched, cached so the
     * cap arithmetic can merge them with the STICKY BAR's CURRENT height at
     * use time ([WorkbenchInsets.contentBottomPx]). Caching the merged value
     * instead was a real defect the review-N1 refactor exposed: the inset
     * dispatch ran while the bar still measured 0 px, so the cap never
     * subtracted the bar at all.
     */
    private var lastSystemBars: Insets = Insets.NONE
    private var lastCutout: Insets = Insets.NONE
    private var lastIme: Insets = Insets.NONE

    /** Seam for the Robolectric tests; production scans the journal off-main. */
    internal var ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO

    /**
     * #171: the polish call, injectable so the screen's state machine is
     * testable without a network. Production uses the shared pipeline (same
     * prompts, same provider).
     */
    internal var polishRunner: suspend (String, String?) -> Result<String> = { text, language ->
        app.transcriptionPipeline.polish(text, language)
    }

    /**
     * #188: the manual re-run of one journal session, injectable for the same
     * reason (the retry path must be testable without a request).
     */
    internal var retryRunner: (String) -> Boolean = { sessionId ->
        app.recoveryCoordinator.startManual(sessionId)
    }

    /**
     * #186: the foreground-only reconnect trigger. `null` ⇒ the app's real
     * monitor (started in [onResume], stopped in [onPause]); the tests inject
     * one so no Android network callback is involved.
     */
    internal var reconnectMonitor: ReconnectMonitor? = null

    private val monitor: ReconnectMonitor get() = reconnectMonitor ?: app.reconnectMonitor

    /**
     * #186: how often this screen asked for a recovery — the observable half
     * of the reconnect wiring (a validated edge must land exactly one ask).
     */
    internal var recoverRequests = 0
        private set

    /**
     * The per-dictation target language: seeded from settings, never written
     * back. #244 (bugfix wave): `internal` so the tests can read the restored
     * per-visit choice after a rotation — the spinner seam itself is the REAL
     * row click (`pitfalls/ime-field.md`: the AutoCompleteTextView is not an
     * AdapterView, tests click the row label).
     */
    internal var polishLanguage: String? = null

    /**
     * #244 (bugfix wave): whether THIS visit already chose a language —
     * a picked row (`chooseLanguage`) and the restored instance state set it,
     * the seed only runs while it is false. Without the guard a
     * `settings.targetLanguage` seed overwrote the choice on every
     * `onResume` (a Settings detour lost the pick), and the deliberate
     * "LLM, keep language" pick (null) was indistinguishable from "no choice
     * yet".
     */
    internal var languageChosen = false
    private var polishing = false
    private var polishJob: Job? = null

    /**
     * The raw text as it was when the dictation was shown, for the
     * "changed field lost focus" trigger (D11b).
     */
    private var shownRaw = ""

    /**
     * #202/#203: the debounced implicit save of a raw edit. [commitEdits] alone
     * only ran on field-leave (or pause/navigation), so an edit followed
     * directly by "Polish" never reached the store.
     */
    private val draftHandler = Handler(Looper.getMainLooper())
    private val draftSave = Runnable { persistRawDraft() }

    private val sessionListener: (VoiceSessionController.Event) -> Unit = { event ->
        when (event) {
            is VoiceSessionController.Event.Completed -> {
                event.result.getOrNull()?.let { onTranscriptArrived(it) }
            }
            is VoiceSessionController.Event.StateChanged -> {
                if (event.state == VoiceSessionController.State.RECORDING) onRecordingStarted()
            }
            else -> Unit
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as PolishedRecognitionApp
        settings = app.settingsStore
        controller = app.voiceSessionController
        store = DictationStore(this, fifoSize = { settings.workbenchFifoSize })
        // #210: the shown page must survive a rotation. The activity is
        // recreated on every rotation (no configChanges in the manifest), and
        // without this the fresh instance falls back to the compose slot —
        // the IME's auto-resumed take then targets NEW and instantiates a
        // brand-new dictation while the edited one stays where it was.
        savedInstanceState?.let { restore(it) }

        setContentView(R.layout.activity_workbench)
        root = findViewById(R.id.workbench_root)
        rawField = findViewById(R.id.workbench_raw)
        polishedField = findViewById(R.id.workbench_polished)
        positionLabel = findViewById(R.id.workbench_position)
        emptyHint = findViewById(R.id.workbench_empty_hint)
        stampLabel = findViewById(R.id.workbench_stamp)
        leftoverActions = findViewById(R.id.workbench_leftover_actions)
        retryButton = findViewById(R.id.workbench_retry_stt)
        restoreButton = findViewById(R.id.workbench_restore_text)
        shareButton = findViewById(R.id.workbench_share_audio)
        dismissButton = findViewById(R.id.workbench_dismiss_leftover)
        prevButton = findViewById(R.id.workbench_prev)
        nextButton = findViewById(R.id.workbench_next)
        newButton = findViewById(R.id.workbench_new)
        settingsButton = findViewById(R.id.workbench_settings)
        actionsRawTop = findViewById(R.id.workbench_actions_raw_top)
        actionsRawBottom = findViewById(R.id.workbench_actions_raw_bottom)
        actionsPolishedTop = findViewById(R.id.workbench_actions_polished_top)
        actionsPolishedBottom = findViewById(R.id.workbench_actions_polished_bottom)
        copyRawButton = findViewById(R.id.workbench_copy_raw)
        copyRawTopButton = findViewById(R.id.workbench_copy_raw_top)
        copyRawBottomButton = findViewById(R.id.workbench_copy_raw_bottom)
        copyPolishedButton = findViewById(R.id.workbench_copy_polished)
        copyPolishedTopButton = findViewById(R.id.workbench_copy_polished_top)
        copyPolishedBottomButton = findViewById(R.id.workbench_copy_polished_bottom)
        promoteBButton = findViewById(R.id.workbench_promote_b)
        clearPolishedBButton = findViewById(R.id.workbench_clear_polished_b)
        promoteTopButton = findViewById(R.id.workbench_promote_top)
        clearPolishedTopButton = findViewById(R.id.workbench_clear_polished_top)
        promoteBottomButton = findViewById(R.id.workbench_promote_bottom)
        clearPolishedBottomButton = findViewById(R.id.workbench_clear_polished_bottom)
        languageA = findViewById(R.id.workbench_language_a)
        languageB = findViewById(R.id.workbench_language_b)
        polishA = findViewById(R.id.workbench_polish_a)
        polishB = findViewById(R.id.workbench_polish_b)
        repolishTopButton = findViewById(R.id.workbench_repolish_top)
        repolishBottomButton = findViewById(R.id.workbench_repolish_bottom)
        shareRawTopButton = findViewById(R.id.workbench_share_raw_top)
        shareRawBottomButton = findViewById(R.id.workbench_share_raw_bottom)
        sharePolishedTopButton = findViewById(R.id.workbench_share_polished_top)
        sharePolishedBottomButton = findViewById(R.id.workbench_share_polished_bottom)
        rawToggle = findViewById(R.id.workbench_raw_toggle)
        rawChevron = findViewById(R.id.workbench_raw_chevron)
        rawScroll = findViewById(R.id.workbench_raw_scroll)
        rawPreviewScroll = findViewById(R.id.workbench_raw_preview_scroll)
        rawPreview = findViewById(R.id.workbench_raw_preview)
        noneYetRaw = findViewById(R.id.workbench_none_yet_raw)
        noneYetPolished = findViewById(R.id.workbench_none_yet_polished)
        collapsePreviewButton = findViewById(R.id.workbench_collapse_preview)
        polishedToggle = findViewById(R.id.workbench_polished_toggle)
        polishedChevron = findViewById(R.id.workbench_polished_chevron)
        polishedPreview = findViewById(R.id.workbench_polished_preview)

        applyEdgeToEdgeInsets()
        // #244 (share wave): capture every share button's LAYOUT tint before
        // the first icon swap — renderShareIcon restores it on the fallback.
        for (button in shareButtons) {
            shareTints[button.id] = button.imageTintList
        }
        shareRawTopButton.setOnClickListener { shareRaw() }
        shareRawBottomButton.setOnClickListener { shareRaw() }
        sharePolishedTopButton.setOnClickListener { sharePolished() }
        sharePolishedBottomButton.setOnClickListener { sharePolished() }
        ContextCompat.registerReceiver(
            this,
            lastShareReceiver,
            IntentFilter(ACTION_SHARE_TARGET_PICKED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // #244 (review B1): a cold start or recreation must show the LAST
        // shared app's icon immediately — the receiver only paints on the
        // NEXT chooser callback. The tints are captured above, so the render
        // sees the layout tints on the fallback path.
        renderShareIcon()
        // #222: the owned toast strip — an overlay on the activity's content
        // root, anchored by ToastStripPolicy at ~60 % of the usable height.
        // Attached here (the overlay must exist before any recovery toast),
        // detached in onDestroy so a recreated instance never inherits a
        // stale host entry and a visible strip dies with the window.
        toastStripHost = WorkbenchToastStripHost(this).also { it.attach() }
        wireActions()
    }

    /**
     * #210: the shown page survives a rotation. Saved in `onSaveInstanceState`
     * (which runs after [onPause]'s materialise/commit, so it always reflects
     * what is really in the store) and restored before the first `onResume`
     * reload — `currentSelection()` then resolves to the same page instead of
     * the compose slot, which is what made a resumed take instantiate a new
     * dictation after the rotation.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_INDEX, index)
        outState.putString(STATE_CURRENT_ID, currentId)
        outState.putString(STATE_CURRENT_SESSION, currentSession)
        outState.putString(STATE_COMPOSE_RAW, composeRaw)
        outState.putString(STATE_COMPOSE_POLISHED, composePolished)
        // #244 (bugfix wave): the per-visit language survives a rotation. The
        // null polishLanguage is only meaningful WITH chosen = true — an
        // unseeded "no choice yet" must never read as the deliberate
        // keep-language pick.
        outState.putBoolean(STATE_LANGUAGE_CHOSEN, languageChosen)
        if (languageChosen) {
            outState.putString(STATE_POLISH_LANGUAGE, polishLanguage)
        }
    }

    private fun restore(state: Bundle) {
        index = state.getInt(STATE_INDEX, FifoNavigation.COMPOSE_INDEX)
        currentId = state.getString(STATE_CURRENT_ID)
        currentSession = state.getString(STATE_CURRENT_SESSION)
        composeRaw = state.getString(STATE_COMPOSE_RAW).orEmpty()
        composePolished = state.getString(STATE_COMPOSE_POLISHED).orEmpty()
        // #244 (bugfix wave): the language choice restores BEFORE the first
        // onResume seed — the seed then sees chosen = true and holds the pick.
        if (state.containsKey(STATE_LANGUAGE_CHOSEN)) {
            languageChosen = state.getBoolean(STATE_LANGUAGE_CHOSEN)
            if (languageChosen) {
                polishLanguage = state.getString(STATE_POLISH_LANGUAGE)
            }
        }
        // The identity decides, not the old position: the ring is re-merged on
        // the first reload, so the selection follows the id (the same rule
        // applyPages already applies). Consumed by the first reload in
        // [onResume] — a default currentSelection() would read the still
        // empty ring and fall back to the compose slot.
        pendingReloadSelection = when {
            index == FifoNavigation.COMPOSE_INDEX -> Selection.Compose
            currentId != null -> Selection.Stored(currentId!!)
            currentSession != null -> Selection.Leftover(currentSession!!)
            else -> Selection.Compose
        }
    }

    /** #210: the selection the first reload after a restoration follows. */
    private var pendingReloadSelection: Selection? = null

    override fun onResume() {
        super.onResume()
        visible = true
        controller.addSecondaryListener(sessionListener)
        // D9: the spinner is seeded from the global settings at display time;
        // the choice lives for this visit only and is never written back.
        seedLanguageSpinner()
        reload(pendingReloadSelection ?: currentSelection())
        pendingReloadSelection = null
        // #210: the IME may have auto-resumed the paused take BEFORE this fresh
        // instance attached its listener — the StateChanged→RECORDING event is
        // gone, and pendingTarget would stay NEW (a new dictation). If a take
        // is already recording at attach, the target decision runs here —
        // after reload(), because it reads the (now filled) ring.
        if (controller.state == VoiceSessionController.State.RECORDING) {
            onRecordingStarted()
        }
        // #185: entering the Workbench is the moment the leftovers are picked
        // up — the feedback Toast comes before any request goes out.
        app.recoveryCoordinator.onFinished = { outcome -> onRecoveryFinished(outcome) }
        recoverLeftovers()
        // #186: while this screen is visible, a validated network is the
        // moment a saved dictation becomes transcribable. Foreground only —
        // onPause stops listening, and no background upload is ever started.
        monitor.start { onReconnected() }
        // D15: entering the Workbench starts the IME immediately. The IME's
        // own auto-start path does the rest — a foreign keyboard simply opens.
        // #189: the entry contract needs an open Raw field to type into, so the
        // visit starts with it expanded even if it was collapsed before the
        // screen was left (the state belongs to one visit, not to the page).
        setSectionExpanded(isRaw = true, expanded = true)
        rawField.requestFocus()
        revealSoftKeyboard()
    }

    /**
     * #173 decision 4: the keyboard must be up on entry. OxygenOS ignored a
     * `showSoftInput` that ran before the window held focus (`mShowRequested`
     * stayed false on the OPO), so the focus callback retries once the window
     * is really focused.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && rawField.hasFocus()) revealSoftKeyboard()
    }

    override fun onPause() {
        visible = false
        // #186: leaving the screen stops the reconnect trigger — the user may
        // keep using the phone while offline; nothing uploads behind them.
        monitor.stop()
        app.recoveryCoordinator.onFinished = null
        // #173 decision 2/3: a slot with any content is materialised before the
        // window goes away, so nothing typed into it is ever lost.
        materialiseCompose()
        commitEdits()
        controller.removeSecondaryListener(sessionListener)
        super.onPause()
    }

    override fun onDestroy() {
        // #244 (share wave): the callback receiver dies with the window —
        // exactly once, symmetric to the onCreate registration.
        runCatching { unregisterReceiver(lastShareReceiver) }
        // #222: the strip overlay dies with the window (detach hides a
        // visible strip immediately and unregisters the host).
        toastStripHost?.detach()
        toastStripHost = null
        draftHandler.removeCallbacks(draftSave)
        polishJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * #222: the current strip text — the test window into the owned toasts
     * (the ShadowToast shadow never sees a strip message).
     */
    internal fun toastStripText(): CharSequence? = toastStripHost?.currentText

    // --- #185/#188: leftover recovery -----------------------------------------

    /**
     * The journal scan behind the leftover pages and the banner — off the main
     * thread, one call per [reload]/[recoverLeftovers], never per navigation.
     *
     * `hasAudio` is decided here because it needs the file system (a fragment
     * upload that is already gone cannot be shared or re-sent) and must never
     * block the UI.
     */
    private suspend fun scanLeftovers(): List<WorkbenchPage.Leftover> = withContext(ioDispatcher) {
        val journal = app.fragmentJournal
        val active = controller.activeSessionId()
        journal.recoverableSessions()
            .filter { it.sessionId != active }
            .mapNotNull { summary ->
                val records = journal.readRecords(summary.sessionId)
                // #219: a completed session whose fragments hold no transcript
                // can never be restored (nothing to store) and is never offered
                // a re-run (the completed path is restore) — a partial delete
                // on the live success path left its marker behind, and the
                // recovery deletes it only on success. The text was delivered
                // long ago, so the zombie is DELETED, not hidden: it cannot
                // haunt the ring or the banner. A completed session WITH text
                // is untouched (restore keeps working), a failed delete keeps
                // the page (the journal's best-effort contract).
                if (summary.completed && RecoveryRestore.textOf(records).isBlank()) {
                    if (journal.deleteSession(summary.sessionId)) {
                        // #219: the activity's OWN tag — this log line comes
                        // from the activity's prune, not from the journal;
                        // triage greps the file the log was written from.
                        Log.i(
                            TAG,
                            "prune: zombie session ${summary.sessionId} — " +
                                "completed with no stored text"
                        )
                        return@mapNotNull null
                    }
                }
                val dir = journal.sessionDir(summary.sessionId)
                val hasAudio = records.any { record ->
                    record.uploadFile?.let { name -> File(dir, name).isFile } == true
                }
                WorkbenchPage.Leftover(summary, hasAudio)
            }
    }

    /**
     * Re-reads the journal and folds the leftovers into the ring — the shown
     * page stays where the user put it ([syncPositions] never rewrites a
     * field), so a scan can never eat a half-typed dictation.
     */
    private fun rescanLeftovers() {
        scope.launch {
            leftovers = scanLeftovers()
            syncPositions()
        }
    }

    /**
     * #185: entering the Workbench (and every finished run) picks the
     * leftovers up and retries what can heal by itself (#225: everything but
     * AUTH/BUDGET, once per process). #226: the AUTO path is fully silent —
     * no pre-request toast, no outcome toast; the only visible effect of
     * healing is the page disappearing. The run itself yields to a live
     * dictation at every fragment boundary.
     */
    private fun recoverLeftovers() {
        recoverRequests++
        val coordinator = app.recoveryCoordinator
        scope.launch {
            val scanned = scanLeftovers()
            leftovers = scanned
            syncPositions()
            if (coordinator.isRunning()) return@launch
            val auto = scanned.map { it.summary }.filter { coordinator.shouldAutoRecover(it) }
            if (auto.isNotEmpty()) coordinator.startAuto(auto)
        }
    }

    /**
     * #186: one validated network edge = one recovery ask. [ReconnectMonitor]
     * already collapsed the repeated callbacks into a single edge; this only
     * hops onto the UI thread (the callback arrives on a binder thread) and
     * runs the same entry path — the leftovers that are still auto-retryable
     * are re-run, the rest stay with their reason.
     */
    private fun onReconnected() {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            recoverLeftovers()
        }
    }

    /**
     * #188: one [RecoveryCoordinator.Outcome], one reload — the Workbench is
     * the only owner of the coordinator's single `onFinished` slot now.
     *
     * #226: only a MANUAL run (the Retry STT button) speaks. An AUTO run
     * (process start, Workbench entry, reconnect) is silent — it rescans so a
     * healed page disappears under no-one's eyes, and a failed one keeps its
     * page with the replay failure now recorded on the session (the when-line
     * names it).
     *
     * A recovered session leaves the ring, so the page that was shown is gone;
     * [refreshPages] then selects the **newest stored page**, which is exactly
     * where the recovered text landed ("it moved to the top"). Any content the
     * user typed into the compose slot meanwhile is materialised first, so the
     * jump never eats a draft.
     */
    private fun onRecoveryFinished(outcome: RecoveryCoordinator.Outcome) {
        if (isFinishing || isDestroyed) return
        if (!outcome.manual) {
            scope.launch {
                leftovers = scanLeftovers()
                syncPositions()
            }
            return
        }
        val retried = manualSession
        manualSession = null
        val failure = outcome.failures.firstOrNull()
        val message = when {
            failure != null -> getString(R.string.recovery_failed, failure.message)
            outcome.recovered > 0 ->
                resources.getQuantityString(R.plurals.recovery_recovered, outcome.recovered, outcome.recovered)
            else -> resources.getQuantityString(
                R.plurals.recovery_still_pending,
                outcome.stillPending,
                outcome.stillPending
            )
        }
        Toasts.show(this, message)
        commitEdits()
        materialiseCompose()
        refreshPages { merged ->
            val stillPending = merged.any {
                it is WorkbenchPage.Leftover && it.summary.sessionId == retried
            }
            if (retried != null && !stillPending) {
                val newest = merged.lastOrNull { it is WorkbenchPage.Stored }
                if (newest != null) Selection.Stored(WorkbenchPages.idOf(newest)) else Selection.Compose
            } else {
                currentSelection()
            }
        }
    }

    /** The resource locale — the stamp's day/month names follow it. */
    private fun locale(): Locale = resources.configuration.locales[0]

    /**
     * Re-reads the journal and the store, then follows [select] — used after an
     * action changed the journal (restore, dismiss, a finished run), where the
     * leftover list itself is stale.
     */
    private fun refreshPages(select: (List<WorkbenchPage>) -> Selection) {
        scope.launch {
            leftovers = scanLeftovers()
            val merged = WorkbenchPages.merge(store.loadAll(), leftovers)
            applyPages(merged, select(merged), rewriteFields = true)
        }
    }

    /** #169: targetSdk 36 lays the window out edge-to-edge; we own the insets. */
    private fun applyEdgeToEdgeInsets() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val base = WorkbenchInsets.baseOf(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val displayCutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val target = WorkbenchInsets.paddings(base, systemBars, displayCutout, ime)
            view.setPadding(target.left, target.top, target.right, target.bottom)
            // #244 (bugfix wave): the cap arithmetic plans against the VISIBLE
            // window — the system inset at the bottom cached here, the sticky
            // bar's height merged at USE time (the dispatch runs before the
            // first layout, when the bar still measures 0 px).
            lastSystemBars = systemBars
            lastCutout = displayCutout
            lastIme = ime
            applyRawHeights()
            insets
        }
    }

    /**
     * #244: the sticky action bar's height in pixels — the scroll view's
     * sibling below it (never its child), so the content caps must plan
     * around it.
     */
    internal fun stickyBarPx(): Int = maxOf(actionsPolishedBottom.height, 0)

    /** #173 decision 4: entering the Workbench must show the soft keyboard. */
    private fun revealSoftKeyboard() {
        rawField.post {
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(rawField, InputMethodManager.SHOW_IMPLICIT)
            // The compat path is the one OxygenOS listens to once the window
            // is focused; both are idempotent while the IME is already up.
            WindowCompat.getInsetsController(window, rawField)?.show(WindowInsetsCompat.Type.ime())
        }
    }

    private fun wireActions() {
        newButton.setOnClickListener { newEntry() }
        settingsButton.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        retryButton.setOnClickListener { retryLeftover() }
        restoreButton.setOnClickListener { restoreLeftover() }
        shareButton.setOnClickListener { shareLeftover() }
        dismissButton.setOnClickListener { confirmDismissLeftover() }
        prevButton.setOnClickListener { navigate(older = true) }
        nextButton.setOnClickListener { navigate(older = false) }
        // #244: every bar exists twice when its field is expanded — both
        // copies run the same handler and read the same enable state (bound
        // together in updateChrome). The field row's copy affordances stay.
        copyRawButton.setOnClickListener { deliver(rawField.text.toString(), notify = true) }
        copyRawTopButton.setOnClickListener { deliver(rawField.text.toString(), notify = true) }
        copyRawBottomButton.setOnClickListener { deliver(rawField.text.toString(), notify = true) }
        copyPolishedButton.setOnClickListener {
            deliver(polishedField.text.toString(), notify = true)
        }
        copyPolishedTopButton.setOnClickListener {
            deliver(polishedField.text.toString(), notify = true)
        }
        copyPolishedBottomButton.setOnClickListener {
            deliver(polishedField.text.toString(), notify = true)
        }
        // #178/#244: the Polish sites share one language and one pipeline —
        // the Raw bars carry the sites, the Polished bars carry the
        // "ask again" controls; all of them run the same polishCurrent().
        polishA.setOnClickListener { polishCurrent() }
        polishB.setOnClickListener { polishCurrent() }
        repolishTopButton.setOnClickListener { polishCurrent() }
        repolishBottomButton.setOnClickListener { polishCurrent() }
        promoteBButton.setOnClickListener { promotePolished() }
        clearPolishedBButton.setOnClickListener { emptyPolished() }
        promoteTopButton.setOnClickListener { promotePolished() }
        clearPolishedTopButton.setOnClickListener { emptyPolished() }
        promoteBottomButton.setOnClickListener { promotePolished() }
        clearPolishedBottomButton.setOnClickListener { emptyPolished() }
        // #189: the label row is a summary — a tap collapses or expands its
        // field; both sections start open on every visit.
        rawToggle.setOnClickListener { toggleSection(isRaw = true) }
        polishedToggle.setOnClickListener { toggleSection(isRaw = false) }
        // #244: the second stage of the collapsed Raw state — the preview
        // area folds away entirely and comes back on the next tap.
        collapsePreviewButton.setOnClickListener { toggleRawPreview() }
        setSectionExpanded(isRaw = true, expanded = true)
        setSectionExpanded(isRaw = false, expanded = true)
        // #244: the sticky bar's height is only known after the first layout
        // — re-apply the caps when it appears (the first applyRawHeights ran
        // against a 0-height bar). No loop: the bar's own height does not
        // depend on the Raw cap.
        actionsPolishedBottom.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            applyRawHeights()
        }
        // D11b: a CHANGED raw field losing focus delivers itself; an unchanged
        // field left delivers nothing (the content is already the visible
        // dictation, not news for the clipboard).
        rawField.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) onRawFieldLeft()
        }
        // #239/#240: growth is handled INSIDE the raw area — the
        // layout-change listener is the deterministic hook (it fires AFTER
        // the growth layout of a new tick, see [scrollRawToCaret]); the page
        // itself never moves (the #240 StableScrollView contract).
        rawField.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            scrollRawToCaret()
        }        // The enable policy follows the text while it is typed — copy/polish
        // light up on the first character instead of on the next focus change.
        rawField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) =
                Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(s: Editable?) {
                if (rendering) return
                updateChrome()
                // #202/#203: persist the draft while typing (implicit save).
                scheduleRawDraftSave()
            }
        })
    }

    private fun deliver(text: String, notify: Boolean) {
        if (!ClipboardDelivery.deliver(this, text, getString(R.string.workbench_title))) return
        if (notify) {
            Toasts.short(this, getString(R.string.workbench_delivered))
        }
    }

    /** D11b: commit first (so the store matches the screen), then deliver the edit. */
    private fun onRawFieldLeft() {
        if (rendering) return
        val text = rawField.text.toString()
        val changed = text != shownRaw
        commitEdits()
        if (changed && text.isNotEmpty()) deliver(text, notify = false)
        syncPositions()
    }

    // ------------------------------------------------------------- accordion

    /**
     * #189: one tap on the label row flips its section. #244 (layout wave):
     * the Raw collapse path runs [commitEdits] FIRST — the collapse disables
     * and unfocuses the field, and that focus loss must carry the existing
     * D11b delivery with the store already matching the screen (the
     * #202/#203 reader rule).
     */
    private fun toggleSection(isRaw: Boolean) {
        if (isRaw) {
            val expanded = !rawExpanded
            if (!expanded) {
                // #244: the collapse runs the reader rule BEFORE the field is
                // disabled — [onRawFieldLeft] is the existing D11b seam (it
                // commits the store and delivers a CHANGED raw text), so the
                // focus loss the disable causes cannot double-deliver and the
                // store matches the screen either way.
                onRawFieldLeft()
            }
            setSectionExpanded(isRaw = true, expanded = expanded)
        } else {
            setSectionExpanded(isRaw = false, expanded = !polishedExpanded)
        }
        // #244: the bar visibility IS part of the state matrix — updateChrome
        // is the one bind point, the toggles re-run it.
        updateChrome()
    }

    /**
     * #244: the second stage of the collapsed Raw state — the preview area
     * folds away entirely (only the field row remains) and the other field
     * gets the freed space; a further tap brings the preview back. A pure
     * reading position, never persisted (#189).
     */
    private fun toggleRawPreview() {
        rawPreviewCollapsed = !rawPreviewCollapsed
        // #244: the preview stage is pure reading state — the section's own
        // apply is enough, the bars do not move with it.
        applyRawSection()
    }

    /**
     * #189: one open/closed state per section, never persisted (it lives for
     * one visit — [setSectionExpanded] is only ever *changed* by a tap).
     *
     * #244 AMENDS the #239 raw contract: the collapsed state is a real
     * preview area again — the greyed, read-only [rawPreview] (never the
     * EditText, never focused), capped at half of the visible window while
     * Polished carries text and at the full remaining height when it does
     * not. The second stage ([rawPreviewCollapsed]) folds the preview away
     * entirely. Polished keeps the #189 shape: one-line, ellipsised preview
     * while collapsed and filled; the mandatory "None Yet" placeholder while
     * collapsed and empty (a leftover page shows neither — its reason-aware
     * hint is the only empty statement there).
     */
    private fun setSectionExpanded(isRaw: Boolean, expanded: Boolean) {
        if (isRaw) {
            rawExpanded = expanded
            if (expanded) rawPreviewCollapsed = false
            applyRawSection()
            return
        }
        polishedExpanded = expanded
        applyPolishedSection()
    }

    /**
     * #244: the Raw section's state — editability, visibility, preview,
     * scroll, cap. The field is editable only expanded and only on a page
     * that can carry text (`pitfalls/workbench.md`: a leftover page has no
     * text and never takes focus); the preview area shows the greyed text,
     * the "None Yet" placeholder, or nothing (fully collapsed), and its
     * scrolling starts at the FIRST rows.
     */
    private fun applyRawSection() {
        val leftover = pages.getOrNull(index) is WorkbenchPage.Leftover
        setRawEditable(!leftover && rawExpanded)
        // Same chevron language as Polished: down while open, toward the
        // leading edge while closed (#209).
        rawChevron.rotation = if (rawExpanded) 0f else -90f
        collapsePreviewButton.isVisible = !rawExpanded && !leftover
        collapsePreviewButton.text = getString(
            if (rawPreviewCollapsed) {
                R.string.workbench_show_preview
            } else {
                R.string.workbench_collapse_preview
            }
        )
        val rawText = rawField.text.toString()
        val showPreview = !rawExpanded && !rawPreviewCollapsed
        rawPreview.text = rawText
        rawPreview.isVisible = showPreview && rawText.isNotBlank()
        noneYetRaw.isVisible = showPreview && rawText.isBlank() && !leftover
        rawPreviewScroll.isVisible = rawPreview.isVisible || noneYetRaw.isVisible
        rawScroll.isVisible = rawExpanded
        if (!rawExpanded) rawPreviewScroll.scrollTo(0, 0)
        applyRawHeights()
    }

    /**
     * #244: the Polished section's state — read-only in ALL four states; the
     * collapsed state shows the one-line preview when filled, the mandatory
     * "None Yet" placeholder when empty (never on a leftover page).
     */
    private fun applyPolishedSection() {
        val leftover = pages.getOrNull(index) is WorkbenchPage.Leftover
        val text = polishedField.text.toString()
        polishedField.isVisible = polishedExpanded
        // #209 follow-up: a real 24dp drawable now — the glyph was still too
        // small at 22sp. The drawable points DOWN; collapsed rotates it toward
        // the leading edge (right), expanded keeps it as-is.
        polishedChevron.rotation = if (polishedExpanded) 0f else -90f
        polishedPreview.text = text
        polishedPreview.isVisible = !polishedExpanded && text.isNotBlank()
        noneYetPolished.isVisible = !polishedExpanded && text.isBlank() && !leftover
    }

    /**
     * #239/#244: the Raw area's growth caps, measured on demand (the #232
     * pattern — no completed layout pass needed, no layout race). Expanded,
     * the editable field takes HALF of the visible window's remaining space;
     * collapsed, the PREVIEW takes half of it while Polished carries text
     * and the full remaining height when it does not (the preview may run
     * down to the sticky bar). Beyond the cap the area scrolls instead of
     * growing, which keeps the action bars on the page and the page height
     * stable while a dictation grows (#240).
     */
    private fun applyRawHeights() {
        val content = rawScroll.parent as? LinearLayout ?: return
        val widthPx = content.takeIf { it.width > 0 }
            ?.let { it.width - it.paddingLeft - it.paddingRight }
            ?: (resources.displayMetrics.widthPixels - root.paddingLeft - root.paddingRight)
        if (widthPx <= 0) return
        // #244 (bugfix 1a): the cap plans against the VISIBLE window height
        // (the display minus the content's bottom clearance — system bars,
        // cutout, IME, the sticky bar) instead of the full
        // displayMetrics.heightPixels; with the keyboard open the old cap
        // exceeded the window and pushed the action zones below the fold.
        // The clearance is merged from the cached system insets and the
        // bar's LIVE height (see the field docs on the cached-value defect).
        val visibleHeight = WorkbenchRawHeights.visibleHeightPx(
            resources.displayMetrics.heightPixels,
            WorkbenchInsets.contentBottomPx(lastSystemBars, lastCutout, lastIme, stickyBarPx()),
        )
        // The raw scrollers are content, and the Polished field is content
        // only while it carries text — a huge polished text must never uncap
        // the Raw area, while the empty field's two lines are bounded and
        // belong to the fixed rows.
        val polishedPresent = polishedField.text.isNotBlank()
        val exclude = buildList {
            add(rawScroll)
            add(rawPreviewScroll)
            if (polishedPresent) add(polishedField)
        }
        val fixedRows = WorkbenchRawHeights.fixedRowsPx(content, widthPx, exclude)
        if (rawExpanded) {
            // #244 (owner decision): the expanded cap carries the keyboard-open
            // FLOOR — a large system keyboard must never squeeze the field into
            // an unusable sliver; see WorkbenchRawHeights.expandedCapPx.
            rawScroll.maxHeightPx = WorkbenchRawHeights.expandedCapPx(visibleHeight, fixedRows)
        } else {
            rawPreviewScroll.maxHeightPx = WorkbenchRawHeights.previewCapPx(
                visibleHeight,
                fixedRows,
                polishedPresent
            )
        }
    }

    /**
     * #239/#240: the growth is handled INSIDE the raw area. The
     * layout-change listener (wired in [wireActions]) is the deterministic
     * hook — it fires AFTER the growth layout of a new tick (a plain `post`
     * reads stale bounds before the traversal) — and keeps the CARET's line
     * in view: during a dictation that is the newest end (the #232
     * pattern), in a manual edit it is wherever the user is typing.
     * `scrollTo` clamps, so a field that never overflowed is a no-op.
     *
     * #244 (bugfix 1a): the hook fired on EVERY re-layout of the field —
     * a keyboard toggle, a cap change, any window resize — and each one
     * yanked the scroller back to the caret line (= the text end). The owner
     * scrolled up to read and the place "ran away". So the snap now fires
     * only when the text length or the selection ACTUALLY changed since the
     * last snap ([caretFollowLength]/[caretFollowEnd]); a foreign re-layout
     * with the same text and caret is a no-op.
     */
    private fun scrollRawToCaret() {
        if (!rawExpanded) return
        val layout = rawField.layout ?: return
        val text = rawField.text
        if (text.isEmpty()) return
        val end = rawField.selectionEnd.coerceIn(0, text.length)
        if (text.length == caretFollowLength && end == caretFollowEnd) return
        caretFollowLength = text.length
        caretFollowEnd = end
        val line = layout.getLineForOffset(end)
        val top = layout.getLineTop(line) + rawField.paddingTop
        val bottom = layout.getLineBottom(line) + rawField.paddingTop
        val scrollY = rawScroll.scrollY
        val height = rawScroll.height
        if (height == 0) return
        when {
            top < scrollY -> rawScroll.scrollTo(0, top)
            bottom > scrollY + height -> rawScroll.scrollTo(0, bottom - height)
        }
    }

    /** The test window into the caret-follow seam (the guard under test). */
    internal fun scrollRawToCaretForTest() = scrollRawToCaret()

    /** #244 (review N1): the test window into the on-demand cap re-apply. */
    internal fun applyRawHeightsForTest() = applyRawHeights()

    /** #244: the raw text length the last caret snap followed. */
    private var caretFollowLength = -1

    /** #244: the selection end the last caret snap followed. */
    private var caretFollowEnd = -1

    // ------------------------------------------------------------------ state

    /**
     * Writes a field without counting as a user edit (`rendering`).
     * #213: an UNCHANGED text is not re-set — the IME's delivery left the
     * cursor at the end of the inserted text, and a redundant `setText`
     * would throw it back to position 0 (the owner: "der Cursor soll am
     * Ende unseres eingefügten Textes stehen bleiben"). A CHANGED text
     * places the cursor at the end of the (re)written text.
     */
    private fun writeRaw(text: String) {
        if (rawField.text.toString() == text) return
        rawField.setText(text)
        rawField.setSelection(rawField.text.length)
    }

    private fun showRaw(text: String) {
        rendering = true
        writeRaw(text)
        rendering = false
        shownRaw = text
    }

    private fun showPolished(text: String) {
        rendering = true
        polishedField.text = text
        rendering = false
    }

    /**
     * #188: which page the ring should show — the compose slot, a stored
     * dictation, or a leftover session. Identity survives a re-merge, which is
     * what keeps the shown page under the user while positions shift.
     */
    private sealed interface Selection {
        object Compose : Selection
        data class Stored(val id: String) : Selection
        data class Leftover(val sessionId: String) : Selection
    }

    private fun currentSelection(): Selection {
        val page = pages.getOrNull(index) ?: return Selection.Compose
        return when (page) {
            is WorkbenchPage.Stored -> Selection.Stored(page.dictation.id)
            is WorkbenchPage.Leftover -> Selection.Leftover(page.summary.sessionId)
        }
    }

    private fun indexOf(selection: Selection): Int = when (selection) {
        Selection.Compose -> -1
        is Selection.Stored ->
            pages.indexOfFirst { it is WorkbenchPage.Stored && it.dictation.id == selection.id }
        is Selection.Leftover ->
            pages.indexOfFirst {
                it is WorkbenchPage.Leftover && it.summary.sessionId == selection.sessionId
            }
    }

    private fun reload(
        selection: Selection = currentSelection(),
        rescan: Boolean = true
    ) {
        applyPages(
            WorkbenchPages.merge(store.loadAll(), leftovers),
            selection,
            rewriteFields = true
        )
        if (rescan) rescanLeftovers()
    }

    /**
     * Re-reads the store and the journal and follows [selection] to its new ring
     * position **without** rewriting the fields — the field the user is typing
     * in keeps its caret (#173 decision 5: a touched dictation moves to the top;
     * #208: the touch never CREATES an entry).
     */
    private fun syncPositions(selection: Selection = currentSelection()) {
        applyPages(
            WorkbenchPages.merge(store.loadAll(), leftovers),
            selection,
            rewriteFields = false
        )
    }

    /**
     * Merges [merged] and follows [selection]; a selection that no longer
     * exists (an evicted dictation, a recovered or dismissed session) falls
     * back to a fresh compose slot, because the page the user was reading is
     * gone with its content.
     */
    private fun applyPages(
        merged: List<WorkbenchPage>,
        selection: Selection,
        rewriteFields: Boolean
    ) {
        pages = merged
        val found = indexOf(selection)
        if (found >= 0) {
            index = found
        } else {
            index = FifoNavigation.COMPOSE_INDEX
            if (selection != Selection.Compose) {
                composeRaw = ""
                composePolished = ""
            }
        }
        render(rewriteFields)
    }

    /**
     * The one writer of the page's content (#188).
     *
     * [rewriteFields] is `false` for a position sync: the page identity and the
     * chrome follow the data, the fields keep whatever the user has in them.
     *
     * A leftover page has **no text**: Raw is read-only *and* non-focusable —
     * a field that cannot take focus can never receive an IME commit, which is
     * the property [DictationTarget.NEW] relies on.
     */
    private fun render(rewriteFields: Boolean = true) {
        val page = pages.getOrNull(index)
        val leftover = page is WorkbenchPage.Leftover
        currentId = (page as? WorkbenchPage.Stored)?.dictation?.id
        currentSession = (page as? WorkbenchPage.Leftover)?.summary?.sessionId

        rendering = true
        // #239: editability follows the page (a leftover is read-only) AND
        // the Raw section state (collapsed is read-only too); applyRawSection
        // in updateChrome re-asserts it after the chrome.
        setRawEditable(!leftover && rawExpanded)
        if (rewriteFields) {
            val raw = when (page) {
                is WorkbenchPage.Stored -> page.dictation.raw
                is WorkbenchPage.Leftover -> ""
                null -> composeRaw
            }
            val polished = when (page) {
                is WorkbenchPage.Stored -> page.dictation.polished.orEmpty()
                is WorkbenchPage.Leftover -> ""
                null -> composePolished
            }
            writeRaw(raw)
            polishedField.text = polished
            shownRaw = raw
        }
        rendering = false
        // A PAGE CHANGE re-arms the IME (D15): the field the user was in may
        // have been a leftover page, and its successor must be able to take a
        // dictation. A mere position sync never grabs focus back — the user may
        // just have left the field on purpose (D11b).
        if (rewriteFields && rawField.isEnabled && visible && !rawField.hasFocus()) {
            rawField.requestFocus()
        }
        renderStamp(page)
        updateChrome()
    }

    /** A disabled EditText can neither take focus nor receive a commit. */
    private fun setRawEditable(editable: Boolean) {
        rawField.isEnabled = editable
        rawField.isFocusable = editable
        rawField.isFocusableInTouchMode = editable
        rawField.isCursorVisible = editable
    }

    /**
     * #188: the when-line under the header. A stored page shows its last
     * change; a leftover continues the same line with its size and the reason
     * it never became text (seconds · fragments · reason, from
     * [RecoveryReason] — this screen invents no rule). The compose slot has no
     * instant, so the line is GONE rather than an empty row.
     */
    private fun renderStamp(page: WorkbenchPage?) {
        val at = page?.let { WorkbenchPages.changedAt(it) }
        val whenText = WorkbenchStamp.label(at, System.currentTimeMillis(), locale())
        val detail = (page as? WorkbenchPage.Leftover)?.let { leftoverDetail(it.summary) }
        val text = when {
            whenText == null -> detail.orEmpty()
            detail == null -> whenText
            else -> "$whenText · $detail"
        }
        stampLabel.text = text
        stampLabel.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun leftoverDetail(summary: FragmentJournal.SessionSummary): String =
        resources.getQuantityString(
            R.plurals.workbench_leftover_detail,
            summary.fragmentCount,
            (summary.durationMs / 1000L).toInt(),
            summary.fragmentCount,
            reasonLabel(summary)
        )

    /** #185: the one reason a leftover shows — never a rule written here. */
    private fun reasonLabel(summary: FragmentJournal.SessionSummary): String {
        // #226: a recorded replay failure is the fresher fact — it says why the
        // RE-RUN could not even ask, where the class only says why the PROVIDER
        // refused (or why the take died). Without it an early failure (no
        // provider config, missing journal audio) would leave the page lying.
        summary.lastReplayFailure?.let {
            return getString(R.string.recovery_failed_reason, it)
        }
        val kind = RecoveryReason.of(summary.completed, summary.failureClass)
        return getString(
            when (kind) {
                RecoveryReason.Kind.COMPLETED -> R.string.recovery_reason_completed
                RecoveryReason.Kind.AUTH -> R.string.recovery_reason_auth
                RecoveryReason.Kind.BUDGET -> R.string.recovery_reason_budget
                RecoveryReason.Kind.PROTOCOL -> R.string.recovery_reason_protocol
                RecoveryReason.Kind.NETWORK -> R.string.recovery_reason_network
                RecoveryReason.Kind.TERMINAL -> R.string.recovery_reason_terminal
                RecoveryReason.Kind.INTERRUPTED -> R.string.recovery_reason_interrupted
                RecoveryReason.Kind.OFFLINE -> R.string.recovery_reason_offline
            }
        )
    }

    /**
     * Label, buttons and hints — never the field text. **Every** enable state
     * is read from [WorkbenchActions.enabled], so a control can never offer an
     * action the shown page cannot carry out (#178).
     */
    private fun updateChrome() {
        val page = pages.getOrNull(index)
        val leftover = page as? WorkbenchPage.Leftover
        val actions = WorkbenchActions.enabled(
            hasRaw = rawField.text.toString().isNotBlank(),
            hasPolished = polishedField.text.toString().isNotBlank(),
            polishing = polishing,
            ringSize = pages.size,
            onCompose = index == FifoNavigation.COMPOSE_INDEX,
            onLeftover = leftover != null
        )
        // The hint speaks for the page: a leftover explains why it is empty and
        // what to do; the compose slot only explains the very first dictation.
        // #219: the hint is REASON-aware — a COMPLETED leftover must not claim
        // "not transcribed yet" under a when-line that says "transcribed — text
        // available"; every failure kind keeps the existing wording. The kind
        // comes from [RecoveryReason.of] so this screen invents no rule.
        emptyHint.visibility = when {
            leftover != null -> View.VISIBLE
            index == FifoNavigation.COMPOSE_INDEX && pages.isEmpty() -> View.VISIBLE
            else -> View.GONE
        }
        emptyHint.text = getString(
            when {
                leftover == null -> R.string.workbench_empty
                RecoveryReason.of(
                    leftover.summary.completed,
                    leftover.summary.failureClass
                ) == RecoveryReason.Kind.COMPLETED ->
                    R.string.workbench_leftover_hint_completed
                else -> R.string.workbench_leftover_hint
            }
        )
        positionLabel.text = FifoNavigation.positionLabel(index, pages.size)
        prevButton.isEnabled = actions.prev
        nextButton.isEnabled = actions.next
        newButton.isEnabled = actions.new
        // #244: the field bars exist TWICE when their field is expanded —
        // both copies bind together, identical handlers, identical states.
        copyRawButton.isEnabled = actions.copyRaw
        copyRawTopButton.isEnabled = actions.copyRaw
        copyRawBottomButton.isEnabled = actions.copyRaw
        copyPolishedButton.isEnabled = actions.copyPolished
        copyPolishedTopButton.isEnabled = actions.copyPolished
        copyPolishedBottomButton.isEnabled = actions.copyPolished
        promoteBButton.isEnabled = actions.promote
        clearPolishedBButton.isEnabled = actions.clearPolished
        promoteTopButton.isEnabled = actions.promote
        clearPolishedTopButton.isEnabled = actions.clearPolished
        promoteBottomButton.isEnabled = actions.promote
        clearPolishedBottomButton.isEnabled = actions.clearPolished
        polishA.isEnabled = actions.polish
        polishB.isEnabled = actions.polish
        repolishTopButton.isEnabled = actions.polish
        repolishBottomButton.isEnabled = actions.polish
        // #244 (bugfix 1b): the language spinner follows its OWN flag —
        // enabled whenever the page can carry text (disabled only on a
        // leftover page), never coupled to raw text again. "Choose the
        // language first, then dictate" works on the empty compose slot; the
        // old actions.polish coupling disabled the spinner there and
        // swallowed taps silently.
        languageA.isEnabled = actions.language
        languageB.isEnabled = actions.language
        // #244 (share wave): the share flags are SEPARATE (R2/B7) — a page
        // shares from exactly the field that carries text.
        shareRawTopButton.isEnabled = actions.shareRaw
        shareRawBottomButton.isEnabled = actions.shareRaw
        sharePolishedTopButton.isEnabled = actions.sharePolished
        sharePolishedBottomButton.isEnabled = actions.sharePolished
        // #213 icon wave: the polish button lost its text with its border, so
        // the in-flight state shows on the icon — dimmed while a polish is
        // running, full alpha once it settles. The enabled/disabled pair
        // above is unchanged.
        val polishAlpha = if (polishing) POLISHING_ALPHA else 1f
        polishA.alpha = polishAlpha
        polishB.alpha = polishAlpha
        repolishTopButton.alpha = polishAlpha
        repolishBottomButton.alpha = polishAlpha
        // #244: the bar visibility IS the one-bar rule — an EXPANDED field
        // carries its bar twice (above and below), a COLLAPSED field exactly
        // once. Raw keeps its top copy (collapsed too, it hosts the
        // Collapse-Preview row); Polished's collapsed bar is the sticky one.
        actionsRawBottom.isVisible = rawExpanded
        actionsPolishedTop.isVisible = polishedExpanded
        // actionsPolishedBottom — the sticky bar — is visible in EVERY state.
        // #189/#239/#244: chevron, preview, placeholders and cap follow the
        // CONTENT, never the open/closed state — a polish result or a freshly
        // loaded page shows up while the user keeps the section collapsed.
        applyRawSection()
        applyPolishedSection()
        bindLeftoverActions(leftover)
    }

    /**
     * #188: the four actions on a leftover page — the enablement rule is
     * #185's [RecoveryActions] unchanged (retry needs a provider, audio and an
     * idle device; restore exists only for a completed session; dismiss is only
     * blocked while a run is under way).
     */
    private fun bindLeftoverActions(page: WorkbenchPage.Leftover?) {
        leftoverActions.visibility = if (page != null) View.VISIBLE else View.GONE
        if (page == null) return
        val actions = RecoveryActions.enabled(
            completed = page.summary.completed,
            hasAudio = page.hasAudio,
            busy = app.recoveryCoordinator.isRunning(),
            providerConfigured = app.settingsStore.sttProvider != null
        )
        retryButton.visibility = if (actions.restore) View.GONE else View.VISIBLE
        retryButton.isEnabled = actions.reRun
        restoreButton.visibility = if (actions.restore) View.VISIBLE else View.GONE
        restoreButton.isEnabled = actions.restore
        shareButton.isEnabled = actions.share
        dismissButton.isEnabled = actions.dismiss
    }

    // ------------------------------------------------------------- navigation

    /** #173 decision 7: the ring wraps; the compose slot is not part of it. */
    private fun navigate(older: Boolean) {
        commitEdits()
        materialiseCompose()
        syncPositions()
        index = if (older) {
            FifoNavigation.older(index, pages.size)
        } else {
            FifoNavigation.newer(index, pages.size)
        }
        render()
    }

    /**
     * #173 decision 6: ＋ is always enabled. On a pristine compose slot it only
     * focuses Raw; anywhere else any content is materialised first and a fresh
     * slot is shown.
     */
    private fun newEntry() {
        commitEdits()
        materialiseCompose()
        if (index != FifoNavigation.COMPOSE_INDEX) {
            index = FifoNavigation.COMPOSE_INDEX
            currentId = null
            currentSession = null
            composeRaw = ""
            composePolished = ""
            render()
        }
        // #189: a new dictation is typed into Raw, so ＋ opens the section.
        setSectionExpanded(isRaw = true, expanded = true)
        rawField.requestFocus()
        revealSoftKeyboard()
    }

    // ------------------------------------------------------- compose slot

    /**
     * #173 decision 2: a compose slot with **any** content becomes a real
     * dictation; a pristine one is discarded. Returns the id when an entry was
     * created. The caller decides whether to re-render.
     */
    private fun materialiseCompose(): String? {
        if (index != FifoNavigation.COMPOSE_INDEX) return currentId
        commitEdits()
        if (composeRaw.isBlank() && composePolished.isBlank()) return null
        // A dictation without raw text is rejected on read, so polished-only
        // content (never produced by a read-only slot, kept for symmetry with
        // the stored shape) becomes Raw.
        val created = store.append(composeRaw.ifBlank { composePolished })
        if (composeRaw.isNotBlank() && composePolished.isNotBlank()) {
            store.updatePolished(created.id, composePolished)
        }
        composeRaw = ""
        composePolished = ""
        pages = WorkbenchPages.merge(store.loadAll(), leftovers)
        index = pages.indexOfFirst { it is WorkbenchPage.Stored && it.dictation.id == created.id }
            .takeIf { it >= 0 } ?: FifoNavigation.COMPOSE_INDEX
        currentId = created.id
        currentSession = null
        return created.id
    }

    // ------------------------------------------------- leftover page actions

    /**
     * Retry STT: the explicit re-run of THIS session ([RecoveryCoordinator.startManual]).
     * A refused start (another run won) is said out loud instead of silently
     * doing nothing.
     */
    private fun retryLeftover() {
        val page = pages.getOrNull(index) as? WorkbenchPage.Leftover ?: return
        val sessionId = page.summary.sessionId
        if (!retryRunner(sessionId)) {
            Toasts.show(this, getString(R.string.recovery_busy))
            return
        }
        manualSession = sessionId
        updateChrome()
    }

    /** Restore text: the stored transcript of a completed session, no request. */
    private fun restoreLeftover() {
        val page = pages.getOrNull(index) as? WorkbenchPage.Leftover ?: return
        val sessionId = page.summary.sessionId
        scope.launch {
            val outcome = withContext(ioDispatcher) {
                RecoveryRestore.restore(
                    sessionId,
                    app.fragmentJournal.readRecords(sessionId),
                    restoreTarget
                )
            }
            val message = when (outcome) {
                is RecoveryRestore.Outcome.Restored -> R.string.recovery_restored
                RecoveryRestore.Outcome.NoText -> R.string.recovery_restore_empty
                RecoveryRestore.Outcome.NotStored -> R.string.recovery_store_failed
            }
            Toasts.show(this@WorkbenchActivity, getString(message))
            refreshPages { merged ->
                val restored = (outcome as? RecoveryRestore.Outcome.Restored)?.dictationId
                if (restored != null && merged.any { WorkbenchPages.idOf(it) == restored }) {
                    Selection.Stored(restored)
                } else {
                    currentSelection()
                }
            }
        }
    }

    /**
     * The store write and the journal delete [RecoveryRestore] orders: the
     * store first, the journal only when it really holds the new dictation.
     */
    private val restoreTarget = object : RecoveryRestore.Target {
        override fun store(text: String): String? {
            val created = store.append(text)
            return created.id.takeIf { id -> store.loadAll().any { it.id == id } }
        }

        override fun drop(sessionId: String) {
            app.fragmentJournal.deleteSession(sessionId)
        }
    }

    // ------------------------------------------------------------------ share

    /**
     * #244 (share wave): share the VISIBLE RAW text through the Android app
     * chooser — WhatsApp, Telegram, the GitHub app, Outlook are receivers
     * like any other app. Every reader commits first (#202/#203), so the
     * store matches the screen before the text leaves it.
     */
    private fun shareRaw() {
        commitEdits()
        shareVisibleText(rawField.text.toString())
    }

    /**
     * #244 (share wave): share the POLISHED text. Polished is read-only —
     * nothing to commit; the visible text is the truth.
     */
    private fun sharePolished() {
        shareVisibleText(polishedField.text.toString())
    }

    /**
     * The ACTION_SEND chooser for [text]: the three-argument createChooser
     * overload covers the WHOLE minSdk range (API 22+), and it puts the
     * share intent under [Intent.EXTRA_INTENT] on EVERY API. WHERE the
     * sender extra lands depends on the FRAMEWORK stand (R3/B6 + R4/B6,
     * evidenced): on API <= 34 the sender sits under the legacy
     * [Intent.EXTRA_CHOSEN_COMPONENT_INTENT_SENDER], on API >= 35 under
     * [Intent.EXTRA_CHOOSER_RESULT_INTENT_SENDER] — one call, no extra
     * fiddling in the code; the tests pin the extras per runtime.
     */
    private fun shareVisibleText(text: String) {
        if (text.isBlank()) return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(
            Intent.createChooser(
                send,
                getString(R.string.workbench_share_title),
                shareSender.intentSender,
            )
        )
    }

    /**
     * The chosen component from the chooser's callback payload — BOTH forms,
     * with the API-35 guard:
     *  1. API >= 35 ONLY: [Intent.EXTRA_CHOOSER_RESULT] as a [ChooserResult]
     *     — when its type is [ChooserResult.CHOOSER_RESULT_SELECTED_COMPONENT],
     *     its selectedComponent decides. The guard keeps the ChooserResult
     *     class reference away from runtimes below API 35, where the class
     *     does not exist (lint/NewApi-clean).
     *  2. The fallback (API 30-34 AND every modern run whose ChooserResult
     *     payload is missing — the SEND_CHOOSER_RESULT change id is
     *     @Overridable, an OEM may switch it off): [Intent.EXTRA_CHOSEN_COMPONENT]
     *     as a plain [ComponentName].
     */
    internal fun readChosenComponent(intent: Intent): ComponentName? {
        if (Build.VERSION.SDK_INT >= 35) {
            val result = @Suppress("DEPRECATION") intent.getParcelableExtra<ChooserResult>(
                Intent.EXTRA_CHOOSER_RESULT
            )
            if (result != null &&
                result.type == ChooserResult.CHOOSER_RESULT_SELECTED_COMPONENT
            ) {
                result.selectedComponent?.let { return it }
            }
        }
        @Suppress("DEPRECATION")
        return intent.getParcelableExtra<Parcelable>(Intent.EXTRA_CHOSEN_COMPONENT) as? ComponentName
    }

    /**
     * #244 (share wave): the app-icon loader behind the share buttons —
     * `null` (a deinstalled app, a failing loader, an icon-less package) or
     * a thrown error falls back to the generic glyph. `internal` so the
     * tests can inject an icon and exercise the REAL render path — the
     * platform `getApplicationIcon` is not resolvable under Robolectric.
     */
    internal var appIconLoader: (String) -> android.graphics.drawable.Drawable? = { pkg ->
        try {
            packageManager.getApplicationIcon(pkg)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * #244 (share wave): renders the share buttons' icon — the LAST shared
     * app's icon in its own colours (imageTintList = null), the generic
     * share glyph with the restored layout tint otherwise.
     */
    internal fun renderShareIcon() {
        val target = settings.lastShareTarget
        for (button in shareButtons) {
            val icon = if (target == null) null else appIconLoader(target)
            if (icon == null) {
                restoreShareFallback(button)
                continue
            }
            button.setImageDrawable(icon)
            // R2/N2: the logo keeps its own colours — the one-colour
            // silhouette of a tinted foreign icon is never acceptable.
            button.imageTintList = null
        }
    }

    /** The test window into the captured layout tints (the R2/N2 rule). */
    internal fun shareTintForTest(id: Int): ColorStateList? = shareTints[id]

    private fun restoreShareFallback(button: ImageButton) {
        button.setImageResource(R.drawable.ic_share)
        button.imageTintList = shareTints[button.id]
    }

    /** FLAG_MUTABLE exists from API 31; below it a PendingIntent is mutable anyway. */
    private fun pendingIntentFlags(): Int =
        if (Build.VERSION.SDK_INT >= 31) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }

    /** Share audio: the reconstructed WAV (or the OGG pieces) through a chooser. */
    private fun shareLeftover() {
        val page = pages.getOrNull(index) as? WorkbenchPage.Leftover ?: return
        val sessionId = page.summary.sessionId
        val authority = "$packageName.recovery"
        scope.launch {
            val files = withContext(ioDispatcher) {
                RecoveryShare.files(
                    sessionId,
                    app.fragmentJournal.sessionDir(sessionId),
                    app.fragmentJournal.readRecords(sessionId),
                    cacheDir
                )
            }
            val uris = files.mapNotNull { file ->
                RecoveryShare.uriOf(file) { target ->
                    FileProvider.getUriForFile(this@WorkbenchActivity, authority, target)
                }
            }
            val intent = RecoveryShare.intent(uris)
            if (intent == null) {
                Toasts.show(
                    this@WorkbenchActivity,
                    getString(R.string.recovery_share_empty)
                )
                return@launch
            }
            startActivity(Intent.createChooser(intent, getString(R.string.recovery_chooser)))
        }
    }

    /** Dismiss: it asks first — a leftover is never dropped without a word. */
    private fun confirmDismissLeftover() {
        val page = pages.getOrNull(index) as? WorkbenchPage.Leftover ?: return
        AlertDialog.Builder(this)
            .setTitle(R.string.recovery_dismiss_title)
            .setMessage(R.string.recovery_dismiss_message)
            .setPositiveButton(R.string.recovery_dismiss_ok) { _, _ ->
                dismissLeftover(page.summary.sessionId)
            }
            .setNegativeButton(R.string.recovery_cancel, null)
            .show()
    }

    private fun dismissLeftover(sessionId: String) {
        scope.launch {
            withContext(ioDispatcher) { app.fragmentJournal.markDismissed(sessionId) }
            refreshPages { currentSelection() }
        }
    }

    // -------------------------------------------------------------------- LLM

    /** D9: seed from the global setting; the selection is per-visit only. */
    private fun seedLanguageSpinner() {
        for (dropdown in listOf(languageA, languageB)) {
            if (dropdown.adapter == null) {
                // #244 (bugfix 1b): the shared LanguageDropdownAdapter (BaseAdapter
                // + Filterable with the full-list-on-exact-match filter) replaces
                // the plain ArrayAdapter — which FILTERED on the field's own text,
                // so with the seed text set the popup only ever showed the already
                // chosen entry ("the spinner does not work at all", owner).
                dropdown.setAdapter(
                    LanguageDropdownAdapter(
                        listSupplier = {
                            LanguageOptions.buildLanguageList(settings.customLanguages)
                        },
                        onSelect = { item ->
                            chooseLanguage(item)
                            dropdown.dismissDropDown()
                        },
                        onDelete = null,
                    )
                )
                dropdown.threshold = Int.MAX_VALUE
                dropdown.setOnClickListener { dropdown.showDropDown() }
            } else {
                // A Settings detour may have added custom languages — the
                // displayed list is re-read from the supplier (#37).
                (dropdown.adapter as? LanguageDropdownAdapter)?.rebuild()
            }
        }
        if (languageChosen) {
            // #244: the picked language (or the deliberately picked
            // keep-language entry) survives the visit — the seed holds.
            val shown = polishLanguage ?: LanguageOptions.NONE_TARGET_LANGUAGE
            languageA.setText(shown, false)
            languageB.setText(shown, false)
            return
        }
        val current = settings.targetLanguage ?: LanguageOptions.NONE_TARGET_LANGUAGE
        polishLanguage = if (current == LanguageOptions.NONE_TARGET_LANGUAGE) null else current
        // `filter = false`: seeding must not open the dropdown or filter it.
        languageA.setText(current, false)
        languageB.setText(current, false)
    }

    /**
     * D9: the per-dictation language, never written back to the settings —
     * the callback of the shared adapter's row-label click (the robust
     * selection path, `pitfalls/ime-field.md:78`; the internal ListView
     * item-click machinery is unreliable on Oplus and not testable, so the
     * former `onLanguageSelected(position)` seam is gone). #178: both Polish
     * sites share it — the pick is mirrored into the other dropdown with
     * `setText(.., filter = false)`, which does not fire an item click, so
     * the two sites cannot recurse into each other.
     */
    private fun chooseLanguage(item: String) {
        languageChosen = true
        polishLanguage = if (item == LanguageOptions.NONE_TARGET_LANGUAGE) null else item
        languageA.setText(item, false)
        languageB.setText(item, false)
    }

    /** D9: the visible raw text through the LLM with the chosen language. */
    private fun polishCurrent() {
        if (polishing) return
        // #202/#203: the visible text is the truth and must reach the store
        // BEFORE the id/raw below are read — otherwise the polished result
        // attaches to the previous raw and the reload puts that text back.
        commitEdits()
        // A compose slot with content becomes a real dictation before it is
        // polished — polishing must never work on an entry that cannot be saved.
        materialiseCompose()
        val id = currentId ?: return
        val raw = rawField.text.toString().ifBlank { storedById(id)?.raw.orEmpty() }
        if (raw.isBlank()) return
        polish(id, raw)
    }

    private fun polish(id: String, raw: String) {
        polishing = true
        updateChrome()
        polishJob = scope.launch {
            val result = runCatching { polishRunner(raw, polishLanguage) }
                .getOrElse { Result.failure(it) }
            polishing = false
            result.onSuccess { polished ->
                // D9: the result overwrites the single polished slot and is
                // delivered to the clipboard; Raw is untouched.
                store.updatePolished(id, polished)
                reload(Selection.Stored(id))
                deliver(polished, notify = true)
            }.onFailure {
                // Keep the previous polished text — a failed call never
                // destroys the dictation.
                Toasts.show(
                    this@WorkbenchActivity,
                    getString(R.string.workbench_polish_failed)
                )
            }
            updateChrome()
        }
    }

    // ----------------------------------------------------- promote / empty

    /**
     * #178: "Make Polished the new RAW" — the store does the move
     * ([DictationStore.replaceRawWithPolished]): the polished slot is
     * **cleared** (#208 — a move, not a copy), so the fields never show the
     * same text twice.
     */
    private fun promotePolished() {
        if (rendering) return
        commitEdits()
        if (index == FifoNavigation.COMPOSE_INDEX) {
            if (composePolished.isBlank() || composePolished == composeRaw) return
            composeRaw = composePolished
            composePolished = ""
            showRaw(composeRaw)
            showPolished("")
            updateChrome()
            return
        }
        val id = currentId ?: return
        val promoted = store.replaceRawWithPolished(id) ?: return
        showRaw(promoted.raw)
        // A position sync never rewrites the fields (#208: the polished text
        // is gone — show it instead of waiting for the next full render).
        showPolished(promoted.polished.orEmpty())
        syncPositions(Selection.Stored(id))
    }

    /** #178: "Empty the Polished field" — `null`, never `""`, through the store. */
    private fun emptyPolished() {
        if (rendering) return
        commitEdits()
        if (index == FifoNavigation.COMPOSE_INDEX) {
            if (composePolished.isEmpty()) return
            composePolished = ""
            showPolished("")
            updateChrome()
            return
        }
        val id = currentId ?: return
        store.clearPolished(id)
        showPolished("")
        syncPositions(Selection.Stored(id))
    }

    /**
     * Writes the raw edit into the store (or into the transient compose slot).
     * A changed **raw** field discards the polished transcript (inherited
     * desktop rule: no confirmation, no silent re-polish) — the store does
     * that in [DictationStore.updateRaw], the field is then re-read from it.
     *
     * A leftover page has no id and no text: there is nothing to commit, which
     * is also why its field never reaches this code with content.
     */
    private fun commitEdits() {
        draftHandler.removeCallbacks(draftSave)
        val raw = rawField.text.toString()
        if (index == FifoNavigation.COMPOSE_INDEX) {
            composeRaw = raw
            composePolished = polishedField.text.toString()
            shownRaw = raw
            return
        }
        val id = currentId ?: return
        val current = storedById(id) ?: return
        if (raw != current.raw) {
            val updated = store.updateRaw(id, raw)
            showPolished(updated?.polished.orEmpty())
        }
        shownRaw = raw
    }

    /** #202/#203: restart the debounce; every keystroke pushes the write out. */
    private fun scheduleRawDraftSave() {
        draftHandler.removeCallbacks(draftSave)
        draftHandler.postDelayed(draftSave, RAW_DRAFT_SAVE_MS)
    }

    /**
     * #202/#203 — the implicit save, made real **while typing**.
     *
     * [commitEdits] only ran when the field was left (or on pause/navigation),
     * so an edit followed directly by "Polish" never reached the store: the
     * polish ran on the visible text but [DictationStore.updatePolished]
     * attached its result to the OLD raw, and the reload after the response put
     * the old text back — the owner read that as "editing does not work".
     *
     * This is the store half of [commitEdits] and nothing else: it does NOT
     * touch [shownRaw] (which marks the text already delivered on field-leave,
     * D11b) and it does not re-merge the ring, so the page under the user
     * cannot jump while typing.
     */
    private fun persistRawDraft() {
        if (rendering) return
        val raw = rawField.text.toString()
        if (index == FifoNavigation.COMPOSE_INDEX) {
            composeRaw = raw
            composePolished = polishedField.text.toString()
            return
        }
        val id = currentId ?: return
        val current = storedById(id) ?: return
        if (raw == current.raw) return
        val updated = store.updateRaw(id, raw) ?: return
        // A raw edit discards the polished slot — show that immediately instead
        // of on the next focus change. The page object is swapped in place so a
        // second keystroke compares against the stored text (no redundant write)
        // without reordering the ring.
        showPolished(updated.polished.orEmpty())
        pages = pages.map { page ->
            if (page is WorkbenchPage.Stored && page.dictation.id == id) {
                WorkbenchPage.Stored(updated)
            } else {
                page
            }
        }
        updateChrome()
    }

    /** The stored dictation [id] from the shown ring, or `null` (it may be gone). */
    private fun storedById(id: String): Dictation? =
        pages.filterIsInstance<WorkbenchPage.Stored>()
            .firstOrNull { it.dictation.id == id }
            ?.dictation

    /**
     * Where the transcript of the running dictation belongs (#173 decision 1).
     * Decided when the recording **starts**, i.e. before the IME inserts a
     * single character — after the insertion the field is changed either way,
     * so "user edited it" and "the IME typed into it" are indistinguishable.
     *
     * #178: Polished is read-only, so only two targets remain.
     */
    internal enum class DictationTarget { NEW, RAW_EDIT }

    private var pendingTarget = DictationTarget.NEW

    /**
     * #173 decision 1 — the visible page decides, never a text comparison:
     *  - compose slot ⇒ NEW (the entry page; the IME's text becomes Raw),
     *  - stored dictation ⇒ RAW_EDIT (at the caret, whether or not the user
     *    typed first). Polished cannot take focus, so there is no third target.
     *
     * #188: a **leftover page is NEW too**. It has no text a transcript could
     * extend, so a delivery must create a dictation — treating it as an edit
     * would throw the text at a page that cannot hold it.
     */
    internal fun onRecordingStarted() {
        // #189: a collapsed Raw field has no input connection — the IME could
        // not insert a single character of the transcript. A take always opens
        // the field it is going to type into.
        setSectionExpanded(isRaw = true, expanded = true)
        val leftover = pages.getOrNull(index) is WorkbenchPage.Leftover
        pendingTarget = if (index == FifoNavigation.COMPOSE_INDEX || leftover) {
            DictationTarget.NEW
        } else {
            DictationTarget.RAW_EDIT
        }
    }

    /**
     * D4/#173: the entry exists as soon as the first transcript arrives; the
     * compose slot becomes that entry. The IME has already inserted the text
     * into the focused field (D10) when this runs, so the field is the truth.
     *
     * #188: on a leftover page the field is read-only (the IME could not insert
     * anything), so the transcript itself is the content of the new dictation.
     *
     * D11a: the send delivers the transcript to the clipboard.
     */
    internal fun onTranscriptArrived(text: String) {
        if (!visible) return
        val target = pendingTarget
        pendingTarget = DictationTarget.NEW
        when (target) {
            DictationTarget.RAW_EDIT -> {
                val id = currentId
                if (id == null) {
                    reload(Selection.Stored(store.append(rawField.text.toString().ifBlank { text }).id))
                } else {
                    // The IME wrote into Raw, so the store discards the
                    // polished slot; the field follows the stored result.
                    val updated = store.updateRaw(id, rawField.text.toString())
                    showRaw(updated?.raw ?: rawField.text.toString())
                    showPolished(updated?.polished.orEmpty())
                    // #173 decision 5: the edit bumps it to the top of the ring
                    // (a touch never creates an entry, #208).
                    syncPositions(Selection.Stored(id))
                }
            }
            DictationTarget.NEW -> {
                val raw = rawField.text.toString().ifBlank { text }
                val created = store.append(raw)
                if (composePolished.isNotBlank()) {
                    store.updatePolished(created.id, composePolished)
                }
                composeRaw = ""
                composePolished = ""
                reload(Selection.Stored(created.id))
            }
        }
        deliver(text, notify = false)
    }

    internal companion object {
        /** #219: the activity's log tag — its own lines, not the journal's. */
        private const val TAG = "WorkbenchActivity"

        /**
         * #202/#203: how long the typing pause must last before the draft write
         * — short enough to feel saved, long enough not to write per keystroke.
         */
        const val RAW_DRAFT_SAVE_MS = 500L

        /**
         * #213 icon wave: the polish icon's alpha while a polish is in flight —
         * the text swap ("Polishing…") is gone with the button's text.
         */
        const val POLISHING_ALPHA = 0.4f

        /**
         * #189: the summary chevrons were text glyphs; the #209 follow-up
         * replaced them with the `ic_chevron_down` drawable (rotated in
         * `setSectionExpanded`), so no glyph constants remain.
         */

        /** #210: the page state that survives a rotation (instance recreation). */
        const val STATE_INDEX = "workbench.index"
        const val STATE_CURRENT_ID = "workbench.currentId"
        const val STATE_CURRENT_SESSION = "workbench.currentSession"
        const val STATE_COMPOSE_RAW = "workbench.composeRaw"
        const val STATE_COMPOSE_POLISHED = "workbench.composePolished"

        /**
         * #244: the per-visit language choice that survives a rotation —
         * chosen (Boolean) + the choice (String?, null = the deliberate
         * keep-language pick, only valid while chosen = true).
         */
        const val STATE_LANGUAGE_CHOSEN = "workbench.languageChosen"
        const val STATE_POLISH_LANGUAGE = "workbench.polishLanguage"

        /**
         * #244 (share wave): the app-private action of the chooser's
         * callback broadcast — the PendingIntent receiver's filter action.
         * Explicitly app-unique (an implicit broadcast would reach foreign
         * receivers) and paired with setPackage(packageName) + the
         * NOT_EXPORTED registration.
         */
        const val ACTION_SHARE_TARGET_PICKED =
            "com.georgernstgraf.polishedrecognition.action.SHARE_TARGET_PICKED"
    }
}
