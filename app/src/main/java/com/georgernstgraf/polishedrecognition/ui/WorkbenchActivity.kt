package com.georgernstgraf.polishedrecognition.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.LanguageOptions
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.delivery.ClipboardDelivery
import com.georgernstgraf.polishedrecognition.pipeline.LineWrapPolicy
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
 * #239/#240 give the Raw section its own contract, AMENDED by #244 and
 * uncapped by #267: the collapsed state is a real greyed PREVIEW area
 * ([rawPreview] inside its own capped scroller — never the editable field),
 * and since #270 BOTH fields' collapsed previews share ONE rule
 * ([WorkbenchPreviewPolicy]): capped at seven wrapped layout lines, scrollable
 * inside, the persistent thumb as the "there is more" affordance, the scroll
 * position held for the page visit and forgotten on a page change. The
 * EXPANDED state is the editable field DIRECTLY in the section, as tall as
 * its text (#267, epic #249 rule 8). The PAGE scrolls there, and the caret
 * hook — which still fires only on real text/caret changes — moves it through
 * [WorkbenchCaretPolicy] so the caret line stays between the sticking bars.
 * A bring-into-view REQUEST is still refused by [StableScrollView]: the
 * caret policy is the one deliberate scroller, not a request.
 * Polished keeps the #189 shape. #255 gave every field its action bar twice
 * ("Sandwich"); #288 replaced that with three bars (the two fields sharing a
 * seam bar); #291 removed the seam bar again — TWO bars plus a bold divider
 * between the fields. #266/#291 makes each field's ONE bar STICK: Raw's top
 * bar pins to the window's top, Polished's bottom bar to the bottom edge,
 * while the page scrolls through that field's RANGE ([StickyBars], applied
 * from the ScrollView's measured geometry on every scroll and every layout).
 * The range is DERIVED from the bars and the divider (no container); the root
 * carries only the scroll, and on a short page the weighted spacer keeps the
 * bottom bar at the bottom edge.
 */
class WorkbenchActivity : Activity() {

    private lateinit var app: PolishedRecognitionApp
    private lateinit var settings: SettingsStore
    private lateinit var store: DictationStore
    private lateinit var controller: VoiceSessionController

    private lateinit var root: View

    /**
     * #266: the page's scroll and the scrolled content. The scroll is the
     * root's ONLY child (the bottom bar moved into its section), and its
     * MEASURED height — never a display-metrics estimate — is the window the
     * sticky arithmetic plans against. (The TOP preview's cap stopped
     * planning against the window with #270's seven-line rule; the #279
     * bottom-preview cap plans against it again — but on its TOP edge only,
     * so the formula is a fixed point.)
     */
    private lateinit var scrollRoot: StableScrollView

    /**
     * #279: the scrolled content — the page's one inset carrier
     * (`padding=16dp`). [applyPreviewHeights] reads its `paddingBottom`:
     * a page that fits ends its bottom pill at `window − paddingBottom`.
     */
    private lateinit var content: LinearLayout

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
     * #244/#250/#255: the field bars. EVERY field's bar is on the page in
     * EVERY state — since #291 that is TWO bars: the Raw field carries
     * `raw_bar_top`, the Polished field `polished_bar_bottom`, with the bold
     * divider `workbench_field_divider` between them. #266/#291: each bar
     * sticks to its window's edge inside its field's DERIVED range
     * ([applyStickyBars]). No code switches a bar's visibility (#255).
     *
     * #250/#291: the Raw bar is ONE layout (`workbench_bar_raw.xml`), included
     * once; every access to a Raw bar child goes through [rawTop] ([RawBar]).
     *
     * #251/#288: the Polished bar (`workbench_bar_polished.xml`) is included
     * once — every access to its children goes through [polishedBottom]
     * ([PolishedBar]). It carries ✕/⇧ again since #291 (the seam bar that
     * duplicated them is gone).
     */
    private lateinit var rawTop: RawBar
    private lateinit var polishedBottom: PolishedBar

    /** #291: the bold divider between the two fields — a sticky-range boundary. */
    private lateinit var fieldDivider: View

    /**
     * #264/#291: the two share PAIRS (one per bar) — `sharePairs` is only the
     * render funnel: the glyph always opens the picker, the app logo beside it
     * sends straight to the remembered app. The per-instance tint bookkeeping
     * of #244/#250 (`shareTints`, an IdentityHashMap) is GONE: nothing tints a
     * foreign logo any more, and the glyph's tint never changes — the pair
     * adopts it from its own bar ([SharePair]).
     */
    private val sharePairs: List<SharePair>
        get() = listOf(
            rawTop.share,
            polishedBottom.share,
        )

    /**
     * #244 (share wave): the chooser's callback receiver — a PRIVATE,
     * NOT_EXPORTED broadcast receiver registered once in onCreate and
     * unregistered once in onDestroy (the field-grown pattern of
     * [toastStripHost]). It reads BOTH callback payload forms with the
     * API-35 guard (see [readChosenComponent]) and persists the chosen
     * app's package name (for the icon) AND its full flattened component
     * (#263, for the direct send of #264) — then repaints the pair.
     */
    internal val lastShareReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val component = readChosenComponent(intent) ?: return
            settings.lastShareTarget = component.packageName
            settings.lastShareComponent = component.flattenToString()
            renderShareTarget()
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
     * #239/#267: the capped inner scroller of the collapsed PREVIEW only.
     * The open Raw field has no scroller of its own any more (#267): it grows
     * with its text and the PAGE scrolls, keeping the caret between the bars.
     */
    private lateinit var rawPreviewScroll: MaxHeightScrollView

    /**
     * #270 (finding 11): the Polished collapsed preview carries the SAME
     * capped scroller as Raw — one mechanism ([WorkbenchPreviewPolicy]).
     * #279: its cap is the free space down to the bottom pill while BOTH
     * fields are collapsed (Raw keeps its seven lines).
     */
    private lateinit var polishedPreviewScroll: MaxHeightScrollView

    /**
     * #244 (layout wave): the Raw section's open/closed state — one state per
     * visit, never persisted (#189). AMENDED against #239: the collapsed
     * state is no longer the field itself but a real PREVIEW area
     * ([rawPreview] inside [rawPreviewScroll]) — the owner wanted a reading
     * surface, not the editable field as a stand-in.
     * #270 finding 13: a fresh visit STARTS COLLAPSED — the entry rests.
     */
    private var rawExpanded = false

    /**
     * #244: the raw PREVIEW (a TextView, never the EditText) and the
     * mandatory "None Yet" placeholders of the collapsed, empty state —
     * shown on every normal page (compose slot, stored dictations) for BOTH
     * fields; a leftover page shows neither (its reason-aware hint is the
     * only empty statement, `pitfalls/workbench.md`).
     */
    private lateinit var rawPreview: TextView
    private lateinit var noneYetRaw: TextView
    private lateinit var noneYetPolished: TextView

    /**
     * #189/#256: the Polished field's open/closed state, stored explicitly —
     * the visibility matrix (placeholders, one-line preview) reads the state,
     * not the field's visibility. The field's access button sits in its bars
     * (#253); the caption row that used to carry it is gone (#256).
     * #270 finding 13: a fresh visit STARTS COLLAPSED — the entry rests.
     */
    private var polishedExpanded = false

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
     * #271: the second request of a ✦ run — the headline. Its own seam (like
     * [polishRunner]) so the screen's sequencing is testable without a network.
     */
    internal var summaryRunner: suspend (String) -> Result<String> = { text ->
        app.transcriptionPipeline.summarize(text)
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
        // #282: the IME's workbench button may have launched us WITH a take to
        // continue. Saved state means a recreation (rotation): the original
        // intent is re-delivered there, and the extras were already consumed
        // or are about to be — never run the hand-over twice.
        if (savedInstanceState == null) readHandoverIntent(intent)
        // #210: the shown page must survive a rotation. The activity is
        // recreated on every rotation (no configChanges in the manifest), and
        // without this the fresh instance falls back to the compose slot —
        // the IME's auto-resumed take then targets NEW and instantiates a
        // brand-new dictation while the edited one stays where it was.
        savedInstanceState?.let { restore(it) }

        setContentView(R.layout.activity_workbench)
        root = findViewById(R.id.workbench_root)
        scrollRoot = findViewById(R.id.workbench_scroll)
        content = findViewById(R.id.workbench_content)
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
        rawTop = RawBar(findViewById(R.id.raw_bar_top))
        polishedBottom = PolishedBar(findViewById(R.id.polished_bar_bottom))
        fieldDivider = findViewById(R.id.workbench_field_divider)
        rawPreviewScroll = findViewById(R.id.workbench_raw_preview_scroll)
        polishedPreviewScroll = findViewById(R.id.workbench_polished_preview_scroll)
        rawPreview = findViewById(R.id.workbench_raw_preview)
        noneYetRaw = findViewById(R.id.workbench_none_yet_raw)
        noneYetPolished = findViewById(R.id.workbench_none_yet_polished)
        polishedPreview = findViewById(R.id.workbench_polished_preview)

        applyEdgeToEdgeInsets()
        rawTop.bind(
            onToggle = { toggleSection(isRaw = true) },
            onPolish = ::polishCurrent,
            onCopy = ::copyRaw,
            onShare = ::shareRaw,
            onShareDirect = ::shareRawDirect,
            onWrapWidth = ::chooseWrapWidth,
            onTrash = ::deleteDictation,
            onTrashHint = ::showDeleteDictationHint,
        )
        // #288/#291: the Polished bar exists ONCE and carries the four actions;
        // its access button is gone (owner decision Q1: a tap on the Polished
        // text toggles the field). #259: no polish handler — polishing again
        // is the Raw bar's ✦ (the one pipeline).
        polishedBottom.bind(
            onTrash = ::emptyPolished,
            onPromote = ::promotePolished,
            onCopy = { deliver(polishedField.text.toString(), notify = true) },
            onShare = ::sharePolished,
            onShareDirect = ::sharePolishedDirect,
        )
        ContextCompat.registerReceiver(
            this,
            lastShareReceiver,
            IntentFilter(ACTION_SHARE_TARGET_PICKED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // #244/#264: a cold start or recreation must show the LAST shared
        // app's logo immediately — the receiver only paints on the NEXT
        // chooser callback.
        renderShareTarget()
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
        // #242: the wrap spinner reads the same global setting the Settings
        // page writes — re-seeded here, so a Settings detour shows up on the
        // next visible frame (task 4).
        seedWrapSpinner()
        reload(pendingReloadSelection ?: currentSelection())
        pendingReloadSelection = null
        // #282: the take hand-over from the IME runs ONCE per intent, after
        // reload() (it reads the ring through the compose slot). State-gated:
        // an IDLE/ PROCESSING controller leaves the screen resting.
        continueTakeIfPending()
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
        // #270 finding 13: the entry RESTS — no forced expansion, no focus, no
        // keyboard. Both sections keep whatever state they had (fresh visits
        // start collapsed) and the keyboard comes only from an owner action:
        // ＋, a preview tap or a started take. The IME's own auto-start path
        // (D15, in the RecognitionService) is untouched.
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
     * #284: Back must not carry the keyboard into the destination. The raw
     * field holds focus on the owner paths that asked for the keyboard (＋,
     * the preview tap, a carried-in take) and `windowSoftInputMode=
     * "adjustNothing"` overlays the IME, so nothing in the layout reacts when
     * the window goes away — the unhandled Back left the keyboard standing
     * over the launcher or the app underneath.
     *
     * The classic route is the LIVE one in this app (no
     * `android:enableOnBackInvokedCallback` in the manifest, minSdk 29), so no
     * predictive-back callback is registered here — the same reasoning as
     * [SettingsActivity.onBackPressed]. Nothing of the #282 hand-over is
     * touched: the take keeps its state (a carried-in take is paused on the
     * IME side and stays paused — Back neither stops nor cancels it) and the
     * fields keep their content, because [onPause] materialises the compose
     * slot exactly as before.
     *
     * `super.onBackPressed()` stays: the default also collapses an action bar,
     * pops a fragment back stack and chooses `finish()` vs
     * `finishAfterTransition()` (non-root task) — re-implementing that here
     * would change behaviour for no gain. The call is deprecated at API 33 and
     * silenced at this one seam, the same trade as `SHOW_IMPLICIT` below
     * (#187: the release compile stays warning-free).
     */
    @Deprecated("Overrides the classic back path, the live one in this app (#284)")
    @Suppress("DEPRECATION", "GestureBackNavigation")
    override fun onBackPressed() {
        // #284: FIRST arm the one-shot auto-start gate — the destination app
        // regains focus and its IME bind must not start a fresh take. Only the
        // mark is written here: the window and the state condition live in
        // `AutoStartPolicy`, never in the activity (Back without a take and
        // Back with a paused take then differ exactly as the policy says).
        app.workbenchExitMs = SystemClock.uptimeMillis()
        dropKeyboard()
        super.onBackPressed()
    }

    /**
     * #284: focus first (a focused field may re-request the IME), then both
     * hide seams — the mirror of [requestKeyboard]: the `InputMethodManager`
     * call is the one the ROM honours, the compat insets controller is the one
     * the window obeys. Idempotent: a Back without a keyboard is a no-op.
     */
    private fun dropKeyboard() {
        val focused = currentFocus
        focused?.clearFocus()
        val anchor = focused ?: window.decorView
        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(anchor.windowToken, 0)
        WindowCompat.getInsetsController(window, anchor)
            ?.hide(WindowInsetsCompat.Type.ime())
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
            // #266: the sticky translations follow the MEASURED window, so the
            // re-plan that matters runs from the layout hooks below (the
            // padding change has not been laid out yet here). The preview caps
            // are window-independent since #270 (seven layout lines), so only
            // the bars re-plan here — the immediate answer for a dispatch that
            // does not resize anything (a navigation-bar change without a
            // layout pass).
            applyStickyBars()
            insets
        }
    }

    /**
     * #270 finding 13: the keyboard rides only OWNER actions — ＋ (#173
     * decision 6) and the preview tap (#258, through [requestKeyboard]
     * directly). The entry itself no longer asks for it.
     */
    private fun revealSoftKeyboard() = requestKeyboard(rawField)

    /**
     * #258: the one keyboard request — a seam so the Robolectric tests can
     * OBSERVE the request (the shadow IME reports nothing). Production shows
     * the system IME for the given field.
     */
    // #246: API 37 deprecated `SHOW_IMPLICIT` without a replacement overload,
    // while lint's `WrongConstant` still REQUIRES that exact constant here —
    // the two tools disagree, so the deprecation is silenced at this one seam
    // and the release compile stays warning-free (#187 rule).
    @Suppress("DEPRECATION")
    internal var requestKeyboard: (View) -> Unit = { view ->
        view.post {
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
            // The compat path is the one OxygenOS listens to once the window
            // is focused; both are idempotent while the IME is already up.
            WindowCompat.getInsetsController(window, view)?.show(WindowInsetsCompat.Type.ime())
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
        // #244/#250/#256: the Raw bar exists twice — both copies are bound
        // together in onCreate (bind → polishCurrent, copyRaw, shareRaw). The
        // caption row's own copy affordance died with the row (#256): the bar
        // is the field's head and carries every action.
        // #178/#244/#251: the Polish sites share one language and one
        // pipeline — the Raw bars carry the sites (bound in onCreate), the
        // Polished bars carry the "ask again" controls and their four other
        // actions (bound in onCreate through [PolishedBar.bind]); every
        // polish site runs polishCurrent(). #256: trash, promote and copy
        // live in the Polished bars only — the caption row that mirrored
        // them is gone.
        // #270 finding 13: the sections START COLLAPSED — no forced expansion
        // here; the initial `false` values are the whole contract and the
        // owner's actions (taps, ＋, a take) are the only thing that opens.
        // #266: the sticky bars follow SCROLL and LAYOUT — the scroll listener
        // is the live one; the layout listeners cover what scrolling never
        // reports (a keyboard that shrinks the window, a field that grows or
        // collapses, the very first measurement). No loop: a translation is a
        // drawing property, it never asks for a new layout.
        scrollRoot.setOnScrollChangeListener { _, _, _, _, _ -> applyStickyBars() }
        scrollRoot.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            applyPreviewHeights()
            applyStickyBars()
        }
        // #279: the bottom preview's cap hangs on the PAGE position of the
        // preview, so a pure child growth (a field collapsing, a preview
        // appearing) must re-run it — the scroll root's own bounds do not
        // change then. The cap is idempotent (`if (… != cap)`), so the extra
        // pass writes nothing.
        // #288 (Q8 = M1): ONE listener on the scrolled content replaces the two
        // section listeners — every child growth (the open field, a preview,
        // a collapse) lands here, and the sticky ranges are re-derived with it.
        content.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            applyPreviewHeights()
            applyStickyBars()
        }
        for (bar in listOf(rawTop.view, polishedBottom.view)) {
            liftOverField(bar)
        }
        // #258: the collapsed preview (its scroll surface, its greyed text
        // and its "None Yet") is a door into the field it stands for — the
        // text itself is not clickable, so the surface carries the tap.
        for (view in listOf(rawPreviewScroll, rawPreview, noneYetRaw)) {
            view.setOnClickListener { openFromPreview(isRaw = true) }
        }
        for (view in listOf(polishedPreviewScroll, polishedPreview, noneYetPolished)) {
            view.setOnClickListener { openFromPreview(isRaw = false) }
        }
        // #288 (owner decision Q1): the OPEN Polished field toggles on a tap
        // on its own text — that is what replaced the bar's access button.
        // Only the OPEN state gets the listener: while the field is collapsed
        // it is GONE and the preview above carries the tap, so the two
        // surfaces are never clickable at the same time.
        polishedField.setOnClickListener { togglePolishedFromField() }
        // The OPEN Raw field deliberately gets NO listener: a tap into it is
        // the caret (and the keyboard), never a collapse. Raw closes through
        // the chevron of its bars only (owner decision Q1).
        // D11b: a CHANGED raw field losing focus delivers itself; an unchanged
        // field left delivers nothing (the content is already the visible
        // dictation, not news for the clipboard).
        rawField.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) onRawFieldLeft()
        }
        // #267 (was #239/#240): the open field grows with its text, so the
        // layout-change listener is the deterministic hook that keeps the
        // caret line between the bars — on the PAGE, which is the one
        // scroller now ([scrollRawToCaret]). A foreign re-layout still does
        // nothing (the #244 gate).
        rawField.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            scrollRawToCaret()
        }
        // The enable policy follows the text while it is typed — copy/polish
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

    /**
     * #296: the ONE clipboard path — the global line wrap (`settings.wrapWidth`)
     * is applied here exactly once to what leaves the app: Copy Raw, Copy
     * Polished, auto-copy on Raw focus loss, the polish result and the IME
     * arrival. The fields and the [DictationStore] stay unwrapped.
     */
    private fun deliver(text: String, notify: Boolean) {
        val payload = LineWrapPolicy.wrap(text, settings.wrapWidth)
        if (!ClipboardDelivery.deliver(this, payload, getString(R.string.workbench_title))) return
        if (notify) {
            Toasts.short(this, getString(R.string.workbench_delivered))
        }
    }

    /**
     * #296: the one share payload — the global line wrap applied exactly once
     * to Raw and Polished, for the chooser and the direct send alike.
     */
    private fun sharePayload(text: String): String =
        LineWrapPolicy.wrap(text, settings.wrapWidth)

    /**
     * #250/#256: the ONE copy path of the Raw bar (both copies bind to it) —
     * the visible raw text onto the clipboard. The caption row's own copy
     * button was the last caller beside the bars and died with the row.
     */
    private fun copyRaw() {
        deliver(rawField.text.toString(), notify = true)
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
     * #288 (owner decision Q1) — the Polished field's ONE switch is a tap on
     * its own text: the open, read-only `TextView` collapses, and the
     * collapsed preview (or "None Yet") opens it again. This replaces the
     * bar's access button, which the owner's flattened sketch took away.
     *
     * Nothing else changes: no focus, no keyboard (`workbench_polished` is a
     * `TextView`, `focusable=false`), no `commitEdits` detour — the state
     * lives in [polishedExpanded] alone and [applyPolishedSection] is still
     * the one bind point.
     */
    private fun togglePolishedFromField() {
        toggleSection(isRaw = false)
    }

    /**
     * #258: a tap on the COLLAPSED preview is a door into the field it stands
     * for (the preview area, the Raw preview, or either "None Yet"
     * placeholder). Raw opens in EDIT mode — focused, keyboard requested;
     * Polished is a `TextView` and takes no focus. A leftover page carries no
     * text: its section opens, but never focus and never a keyboard
     * (`pitfalls/workbench.md`). An already open section changes nothing.
     */
    private fun openFromPreview(isRaw: Boolean) {
        val alreadyOpen = if (isRaw) rawExpanded else polishedExpanded
        if (alreadyOpen) return
        setSectionExpanded(isRaw = isRaw, expanded = true)
        // #244: the bars/placeholders follow the state — one bind point.
        updateChrome()
        if (!isRaw) return
        if (pages.getOrNull(index) is WorkbenchPage.Leftover) return
        rawField.requestFocus()
        requestKeyboard(rawField)
    }

    /**
     * #189: one open/closed state per section, never persisted (it lives for
     * one visit — [setSectionExpanded] is only ever *changed* by an owner
     * action: a tap, ＋ or a started take; the entry rests since #270
     * finding 13).
     *
     * #244 AMENDS the #239 raw contract: the collapsed state is a real
     * preview area again — the greyed, read-only [rawPreview] (never the
     * EditText, never focused), capped at seven wrapped layout lines and
     * scrollable inside since #270 ([WorkbenchPreviewPolicy]) while Polished
     * carries the same rule. Polished keeps the #189 shape: a greyed
     * collapsed preview when filled (its own capped scroller since #270) and
     * the mandatory "None Yet" placeholder while collapsed and empty (a
     * leftover page shows neither — its reason-aware hint is the only empty
     * statement there).
     */
    private fun setSectionExpanded(isRaw: Boolean, expanded: Boolean) {
        if (isRaw) {
            rawExpanded = expanded
            applyRawSection()
            return
        }
        polishedExpanded = expanded
        applyPolishedSection()
    }

    /**
     * #244: the Raw section's state — editability, visibility, preview,
     * cap. The field is editable only expanded and only on a page
     * that can carry text (`pitfalls/workbench.md`: a leftover page has no
     * text and never takes focus); the preview area shows the greyed text
     * or the "None Yet" placeholder while collapsed. The collapsed preview
     * starts at the FIRST rows on a fresh page visit (#270) and keeps its
     * scroll position across every collapse/expand of the same visit.
     */
    private fun applyRawSection() {
        val leftover = pages.getOrNull(index) is WorkbenchPage.Leftover
        setRawEditable(!leftover && rawExpanded)
        // #253/#256/#291: the ONE access button of this field is the ONE
        // chevron language — it sits above the field (owner decision Q1: Raw
        // keeps its explicit toggle-close).
        rawTop.setExpanded(rawExpanded)
        val rawText = rawField.text.toString()
        val showPreview = !rawExpanded
        rawPreview.text = rawText
        rawPreview.isVisible = showPreview && rawText.isNotBlank()
        noneYetRaw.isVisible = showPreview && rawText.isBlank() && !leftover
        rawPreviewScroll.isVisible = rawPreview.isVisible || noneYetRaw.isVisible
        // #267: the open field itself is the visible half of the pair — the
        // collapsed state hides it behind the preview (its scroller is gone).
        rawField.isVisible = rawExpanded
        // #270 (finding 11): collapsing and reopening the field keeps the
        // preview's scroll position — it is forgotten only on a page change
        // ([render]'s page-visit key). The old scrollTo(0, 0) here made every
        // collapse jump the reader back to the head.
        applyPreviewHeights()
        // #288 (Q8 = M1): the ranges are derived from the bars, so the apply
        // that moves a field re-runs the sticky arithmetic itself — the
        // section listener that used to catch this is gone.
        applyStickyBars()
    }

    /**
     * #244: the Polished section's state — read-only in ALL four states; the
     * collapsed state shows the greyed preview reading surface when filled
     * (capped and scrollable inside since #270) and the mandatory "None Yet"
     * placeholder when empty (never on a leftover page).
     */
    private fun applyPolishedSection() {
        val leftover = pages.getOrNull(index) is WorkbenchPage.Leftover
        val text = polishedField.text.toString()
        polishedField.isVisible = polishedExpanded
        // #288 (owner decision Q1): the Polished field has NO access button
        // any more — the bottom bar has none and #291 removed the seam bar.
        // The open text itself is the switch ([togglePolishedFromField]), so
        // there is no chevron to point at the content here.
        polishedPreview.text = text
        polishedPreview.isVisible = !polishedExpanded && text.isNotBlank()
        noneYetPolished.isVisible = !polishedExpanded && text.isBlank() && !leftover
        // #270 (finding 11): the collapsed preview sits in its own capped
        // scroller now — the same surface Raw shows (the host of the two
        // mutually exclusive TextViews).
        polishedPreviewScroll.isVisible = polishedPreview.isVisible || noneYetPolished.isVisible
        applyPreviewHeights()
        // #288 (Q8 = M1): see [applyRawSection] — the derived ranges are
        // re-applied here because no container listener exists any more.
        applyStickyBars()
    }

    /**
     * The collapsed previews' height caps ([WorkbenchPreviewPolicy]).
     *
     * #270 (owner's preview contract, finding 11, 2026-12-10): the TOP (Raw)
     * preview is capped at seven wrapped layout lines
     * ([WorkbenchPreviewPolicy.capPx]) — applied to its own capped scroller
     * (`MaxHeightScrollView`, the #232 pattern). A text within the cap takes
     * its natural height; beyond it the preview scrolls INSIDE, and the
     * persistent scrollbar thumb is the "there is more" affordance (a shorter
     * text has no scroll range, so no thumb draws). The #244 half/full-
     * remaining window arithmetic is buried with that contract
     * (`WorkbenchRawHeights` deleted): Raw's cap plans against nothing — not
     * the window, not a keyboard, not the other field.
     *
     * #279: the BOTTOM (Polished) preview, while BOTH fields are collapsed, is
     * capped at the free space between its own top edge and the bottom edge of
     * the bottom pill ([WorkbenchPreviewPolicy.bottomPreviewCapPx], floor two
     * lines): on a tall window it grows past seven lines (the dead strip above
     * the pill is gone), on a short one it shrinks and the page still fits (the
     * preview is not cut off behind the pinned pill). Every other field state —
     * and always the open fields (#267: as tall as their text, the page
     * scrolls) — keeps the seven-line cap, byte-identical to before.
     *
     * The coordinates are PAGE coordinates ([pageTopOf]): the preview's `top`
     * is SECTION-relative, and the cap must be the real distance to the pill.
     * The top edge is the only geometry input, so an extra layout pass
     * reproduces the same cap.
     */
    private fun applyPreviewHeights() {
        setPreviewCap(
            rawPreviewScroll,
            WorkbenchPreviewPolicy.capPx(
                rawPreview.lineHeight,
                rawPreview.paddingTop + rawPreview.paddingBottom,
            ),
        )
        val lineHeightPx = polishedPreview.lineHeight
        val verticalPaddingPx = polishedPreview.paddingTop + polishedPreview.paddingBottom
        val bottomBarPx = polishedBottom.view.height
        // The gate is the owner's condition ("both fields collapsed"); the
        // guards keep the pre-layout state on the seven-line cap — never on 0
        // (0 reads as UNCAPPED in `MaxHeightScrollView`, and an unmeasured bar
        // would make the arithmetic a lie).
        val cap = if (
            !rawExpanded && !polishedExpanded && scrollRoot.height > 0 && bottomBarPx > 0
        ) {
            WorkbenchPreviewPolicy.bottomPreviewCapPx(
                windowHeightPx = scrollRoot.height,
                // PAGE coordinate (section top + preview top), NEVER the
                // section-relative `top` of the preview — with the short one
                // the cap would be too large by everything above the preview
                // and the pill would fly out of the window.
                previewTopPx = pageTopOf(polishedPreviewScroll),
                bottomBarHeightPx = bottomBarPx,
                contentPaddingBottomPx = content.paddingBottom,
                lineHeightPx = lineHeightPx,
                verticalPaddingPx = verticalPaddingPx,
            )
        } else {
            WorkbenchPreviewPolicy.capPx(lineHeightPx, verticalPaddingPx)
        }
        setPreviewCap(polishedPreviewScroll, cap)
    }

    /**
     * #279: a cap is only NEWS when it changes — the listeners above run on
     * every layout pass, and an unconditional write would re-measure the page
     * forever. A CHANGE needs the re-measure it implies: the scroller reads
     * [MaxHeightScrollView.maxHeightPx] in `onMeasure` only, so the fresh cap
     * reaches the page on the next pass (this is the one deliberate extra
     * traversal; the idempotent guard stops it there).
     */
    private fun setPreviewCap(scroller: MaxHeightScrollView, capPx: Int) {
        if (scroller.maxHeightPx == capPx) return
        scroller.maxHeightPx = capPx
        scroller.requestLayout()
    }

    /**
     * #266: re-applies the bars' sticky translations from the REAL layout —
     * the ScrollView's `scrollY` and measured height, each movement zone's
     * laid-out top and height, each bar's laid-out height. Never estimated,
     * never measured here: the numbers come from the last layout pass.
     *
     * The scrolled content (`workbench_content`) is the ScrollView's only child
     * at y = 0, so [pageTopOf] turns any bar or the divider into its scroll
     * position.
     *
     * #288 (Q8 = M1), #291: there are no section containers — the two ranges
     * are DERIVED from the bars and the divider. Raw's range opens at the top
     * bar and ends at the divider's TOP edge (it holds ONE bar, sticking on
     * top); Polished's opens at the divider's BOTTOM edge and ends at the
     * bottom bar (ONE bar, sticking on the bottom). The divider lies BETWEEN
     * the ranges: Polished's bar rises at most to the divider's bottom edge and
     * never lies on it.
     */
    private fun applyStickyBars() {
        val windowHeight = scrollRoot.height
        if (windowHeight <= 0) return
        val scrollY = scrollRoot.scrollY
        val dividerTop = pageTopOf(fieldDivider)
        val dividerBottom = dividerTop + fieldDivider.height
        val rawRangeTop = pageTopOf(rawTop.view)
        val rawRangeHeight = dividerTop - rawRangeTop
        pinBars(rawRangeTop, rawRangeHeight, rawTop.view, null, scrollY, windowHeight)
        val polishedRangeTop = dividerBottom
        val polishedRangeHeight =
            pageTopOf(polishedBottom.view) + polishedBottom.view.height - polishedRangeTop
        pinBars(polishedRangeTop, polishedRangeHeight, null, polishedBottom.view, scrollY, windowHeight)
    }

    /** The sticky rule of one field's range ([StickyBars]) — see [applyStickyBars]. */
    private fun pinBars(
        rangeTop: Int,
        rangeHeight: Int,
        topBar: View?,
        bottomBar: View?,
        scrollY: Int,
        windowHeight: Int,
    ) {
        // #288/#291: a range holds ONE bar — Raw its top bar, Polished its
        // bottom bar. A missing bar is the honest absence (#291 removed the
        // seam bar), not a hidden one, and the bar COUNT is the room-to-travel
        // guard's input.
        val heldBars = (if (topBar != null) 1 else 0) + (if (bottomBar != null) 1 else 0)
        if (topBar != null) {
            topBar.translationY = StickyBars.topTranslation(
                scrollY = scrollY,
                sectionTop = rangeTop,
                sectionHeight = rangeHeight,
                barHeight = topBar.height,
                heldBars = heldBars,
            ).toFloat()
        }
        if (bottomBar != null) {
            bottomBar.translationY = StickyBars.bottomTranslation(
                scrollY = scrollY,
                windowHeight = windowHeight,
                sectionTop = rangeTop,
                sectionHeight = rangeHeight,
                barHeight = bottomBar.height,
                heldBars = heldBars,
            ).toFloat()
        }
    }

    /**
     * #266: a pinned bar must PAINT and HIT above the field it sticks over.
     * A section draws its children in document order and the TOP bar is the
     * FIRST child, so the field would cover it. The lift is one pixel of
     * elevation — enough for the Z ordering of drawing and touch dispatch —
     * with the outline dropped, so the flat look keeps no shadow.
     */
    private fun liftOverField(bar: View) {
        bar.elevation = 1f
        bar.outlineProvider = null
    }

    /**
     * #267 (epic #249 rules 8-9): the caret line stays BETWEEN the sticking
     * bars by moving the PAGE — the open Raw field is as tall as its text and
     * has no scroller of its own any more.
     *
     * The layout-change listener (wired in [wireActions]) is still the
     * deterministic hook: it fires AFTER the growth layout of a new tick (a
     * plain `post` reads stale bounds before the traversal), and the caret's
     * line is translated into PAGE coordinates ([pageTopOf]) because that is
     * what `scrollTo` moves. [WorkbenchCaretPolicy] answers with `null` when
     * the caret already lies in the free band (the page then stays exactly
     * where it is) and with the nearest `scrollY` otherwise. `scrollTo`
     * clamps to the real scroll range.
     *
     * #244 (bugfix 1a) keeps its gating: the hook fired on EVERY re-layout of
     * the field — a keyboard toggle, a rotation, any window resize — and each
     * one yanked the scroll position back to the caret line (= the text end);
     * the owner scrolled up to read and the place "ran away". So the snap
     * fires only when the text length or the selection ACTUALLY changed since
     * the last snap ([caretFollowLength]/[caretFollowEnd]); a foreign
     * re-layout with the same text and caret is a no-op.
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
        val windowHeight = scrollRoot.height
        if (windowHeight <= 0) return
        val line = layout.getLineForOffset(end)
        val fieldTop = pageTopOf(rawField)
        val caretTop = fieldTop + layout.getLineTop(line) + rawField.paddingTop
        val caretBottom = fieldTop + layout.getLineBottom(line) + rawField.paddingTop
        val scrollY = scrollRoot.scrollY
        // The top bar's occupancy is read from the CURRENT pinning: while the
        // caret is inside the Raw range the bar is at the window's top edge,
        // so the band does not change under the single scrollTo.
        // #291: there is NO Raw bottom bar any more, and `polished_bar_bottom`
        // cannot cover the Raw caret — it rises at most to the divider's bottom
        // edge (StickyBars clips at `sectionHeight - barHeight`) and that lies
        // below the Raw range. So the bottom band stays open to the window edge
        // (NOT because `bottomTranslation` would be 0 in the Raw mode).
        val topOccupied = WorkbenchCaretPolicy.topEdgeOccupiedPx(
            barViewportTop = pageTopOf(rawTop.view) - scrollY +
                rawTop.view.translationY.toInt(),
            barHeight = rawTop.view.height,
        )
        val bottomOccupied = 0
        val target = WorkbenchCaretPolicy.targetScrollY(
            caretTop = caretTop,
            caretBottom = caretBottom,
            scrollY = scrollY,
            windowHeight = windowHeight,
            topOccupied = topOccupied,
            bottomOccupied = bottomOccupied,
        ) ?: return
        // The scroll listener re-pins the bars on this very call (it fires
        // from View.onScrollChanged, synchronously).
        scrollRoot.scrollTo(0, target)
    }

    /**
     * #267: the y of [view] in PAGE coordinates — the space `scrollTo` moves.
     * The sections are direct children of the scrolled content
     * (`workbench_content`), which is the ScrollView's only child at y = 0,
     * so the sum of the `top`s up to (and excluding) the ScrollView is that
     * coordinate.
     */
    private fun pageTopOf(view: View): Int {
        var top = 0
        var current: View? = view
        while (current != null && current !== scrollRoot) {
            top += current.top
            current = current.parent as? View
        }
        return top
    }

    /** The test window into the caret-follow seam (the guard under test). */
    internal fun scrollRawToCaretForTest() = scrollRawToCaret()

    /** The test window into the same-page position sync (the #270 visit key). */
    internal fun syncPositionsForTest() = syncPositions()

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
        // #270 (finding 11): the visit this render belongs to, read BEFORE the
        // page identity is re-bound below.
        val previousVisit = pageVisitKey()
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
        // #262: the stamp binds in updateChrome — the same bind point the
        // Raw field's text watcher runs, so the word count follows typing.
        updateChrome()
        // #270 (finding 11): a page CHANGE forgets both previews' scroll
        // positions — the reader starts at the head of a page they have never
        // seen. A re-render of the SAME page (a polish result, a position
        // sync, a recovery rescan) keeps them; so does every collapse/expand
        // and keyboard churn (applyRawSection no longer resets, #244's
        // scrollTo is retired).
        if (pageVisitKey() != previousVisit) resetPreviewScroll()
        // #270 (finding 14): an idempotent repaint of the share logo — the
        // bars live once per activity, but every page change (a position
        // sync, a recovery rescan) reasserts the current stand for free, so
        // no ordering gap can leave a stale dummy on the buttons.
        renderShareTarget()
    }

    /**
     * #270 (finding 11): the identity of the page visit — the stored
     * dictation's id, else the leftover session's, else the compose slot.
     * Two renders with the same key are the SAME visit (the scroll positions
     * of the collapsed previews survive); a different key is a page change
     * and the one moment the positions are forgotten.
     */
    private fun pageVisitKey(): Any =
        currentId ?: currentSession ?: FifoNavigation.COMPOSE_INDEX

    /** #270 (finding 11): both previews start a new page visit at the head. */
    private fun resetPreviewScroll() {
        rawPreviewScroll.scrollTo(0, 0)
        polishedPreviewScroll.scrollTo(0, 0)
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
     * instant, so only the word count can appear there.
     *
     * #262: the line also carries the live word count ("14:31 · 18 words"),
     * counted from Raw and, when Raw is empty, from Polished — the same source
     * the page would deliver. (The fallback is a guard: `DictationStore.read`
     * drops entries with a blank raw, so a stored page always has Raw text.)
     * [updateChrome] calls this on every text change, so the number follows
     * typing. The parts are joined with " · " and an empty line is GONE rather
     * than an empty row.
     */
    private fun renderStamp(page: WorkbenchPage?) {
        val at = page?.let { WorkbenchPages.changedAt(it) }
        val whenText = WorkbenchStamp.label(at, System.currentTimeMillis(), locale())
        val detail = (page as? WorkbenchPage.Leftover)?.let { leftoverDetail(it.summary) }
        val wordsText = wordCountLabel()
        // #271: the summary leads the line — "KF (21:48 · 570 words)". Without
        // one the line is exactly what #188/#262 built (byte for byte).
        val text = WorkbenchStamp.overview(
            summaryOf(page),
            listOfNotNull(whenText, wordsText, detail)
        )
        stampLabel.text = text
        stampLabel.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    /**
     * #271: the summary to SHOW (and to send) — only a stored page can carry
     * one, and only while it belongs to the language the spinner holds now.
     *
     * The owner's rule is "one summary per language", so a spinner change makes
     * the stored headline stale: it disappears from the line (and from the
     * share title) until the next ✦ produces a fresh one. `null` (the
     * keep-language pick) matches `null` like any other value — risk R6 in the
     * plan's wording: a page's polished text keeps its own language, the
     * spinner decides which headline counts.
     */
    private fun summaryOf(page: WorkbenchPage?): String? {
        val dictation = (page as? WorkbenchPage.Stored)?.dictation ?: return null
        val summary = dictation.summary?.takeIf { it.isNotBlank() } ?: return null
        return summary.takeIf { dictation.summaryLanguage == polishLanguage }
    }

    /** The summary of the page the buttons act on — the same rule as [summaryOf]. */
    private fun summaryOfShownPage(): String? = summaryOf(pages.getOrNull(index))

    /** #262: "one word" / "18 words" — nothing at all for an empty page. */
    private fun wordCountLabel(): String? {
        val count = WorkbenchStamp.words(
            rawField.text.toString().ifBlank { polishedField.text.toString() }
        )
        if (count <= 0) return null
        return resources.getQuantityString(R.plurals.workbench_words, count, count)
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
                RecoveryReason.Kind.LOCAL_NETWORK -> R.string.recovery_reason_local_network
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
        // #244/#251/#256: every action of a field lives in its bars; the
        // caption rows that mirrored three of them are gone. #291: one Raw bar
        // and one Polished bar remain.
        // #213 icon wave: the polish button lost its text with its border, so
        // the in-flight state shows on the icon — dimmed while a polish is
        // running, full alpha once it settles. The enabled/disabled pair is
        // unchanged.
        val polishAlpha = if (polishing) POLISHING_ALPHA else 1f
        // #250/#291: the ONE Raw bar receives the page's enable state and the
        // in-flight polish alpha in one call — the per-control rules (the
        // language spinner's own flag, the separate share flags, the #213
        // alpha) live in [RawBar.apply].
        rawTop.apply(actions, polishAlpha)
        // #251/#259: the ONE Polished bar applies its per-control rules
        // (trash, promote, copy, the field's own share flag) in
        // [PolishedBar.apply].
        polishedBottom.apply(actions)
        // #255: NO bar visibility is switched any more — every field's bar and
        // the divider are on the page in EVERY state (two bars since #291), so
        // expanding and collapsing moves nothing but the chevrons and the
        // content. The old #244 one-bar rule is gone; the layout's includes no
        // longer start `gone`.
        // #189/#239/#244: chevron, preview, placeholders and cap follow the
        // CONTENT, never the open/closed state — a polish result or a freshly
        // loaded page shows up while the user keeps the section collapsed.
        applyRawSection()
        applyPolishedSection()
        bindLeftoverActions(leftover)
        // #262: the when-line's word count follows the text — updateChrome is
        // the one bind point every text change already runs.
        renderStamp(page)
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

    // ------------------------------------------- #282: the IME take hand-over

    /** #282: did THIS window still owe the take hand-over of its intent? */
    private var handoverPending = false

    /**
     * #282: reads the hand-over extras of [intent] and clears them, so a
     * re-delivered intent (rotation, `getIntent()` again) cannot run the
     * hand-over a second time. Only `EXTRA_CONTINUE_TAKE` opens the path;
     * without it the entry rests exactly as before (#270 finding 13).
     */
    private fun readHandoverIntent(intent: Intent?) {
        if (intent == null) return
        if (!intent.getBooleanExtra(EXTRA_CONTINUE_TAKE, false)) return
        handoverPending = true
        intent.removeExtra(EXTRA_CONTINUE_TAKE)
    }

    /**
     * #282 (singleTop): a running Workbench stack receives the intent here.
     * The extras follow the same path as [onCreate] → [onResume]; the window
     * is already visible, so the hand-over can run at once.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readHandoverIntent(intent)
        if (!visible) return // onResume still ahead — it consumes the flags
        continueTakeIfPending()
    }

    /**
     * #282 (owner decision Q1/Q9): the IME's workbench button moved a take
     * here. Two defence lines keep a stale extra harmless (B1): the extra is
     * consumed FIRST, then the CURRENT controller state decides.
     *
     *  - PAUSED / RECORDING: retarget the pause to OUR package (a no-op when
     *    it already is), show the compose slot (＋ path: any content is
     *    materialised first, so an existing draft becomes its own entry) and
     *    focus Raw with the keyboard. The following bind resumes the take
     *    through `AutoStartPolicy`; there is no self-resume (#287 — the
     *    hand-over always comes from another field, and the Workbench's own
     *    Raw field never sends the intent at all).
     *  - IDLE / PROCESSING: nothing. The entry rests (no focus, no keyboard,
     *    no take) — this is also the shield against a take that ended between
     *    the tap and this resume.
     *
     * Deliberately no `markTouched()` (Z11): the hand-over MOVES the take, it
     * does not end it.
     */
    private fun continueTakeIfPending() {
        if (!handoverPending) return
        handoverPending = false
        when (controller.state) {
            VoiceSessionController.State.PAUSED,
            VoiceSessionController.State.RECORDING -> {
                controller.retargetPause(packageName)
                newEntry()
            }
            VoiceSessionController.State.IDLE,
            VoiceSessionController.State.PROCESSING -> Unit
        }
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
     *
     * #271: the page's summary rides along as the subject — the GitHub app
     * reads it as the issue title while the text becomes the body.
     */
    private fun shareRaw() {
        commitEdits()
        shareVisibleText(sharePayload(rawField.text.toString()), summaryOfShownPage())
    }

    /**
     * #244 (share wave): share the POLISHED text. Polished is read-only —
     * nothing to commit; the visible text is the truth. #271: same subject.
     * #296: the payload is wrapped globally like the Raw one.
     */
    private fun sharePolished() {
        shareVisibleText(sharePayload(polishedField.text.toString()), summaryOfShownPage())
    }

    /**
     * #264: the DIRECT send of the Raw pair — the same payload as [shareRaw]
     * (the edit still commits first, #202/#203), but to the remembered app
     * instead of the chooser. #271: the same subject as the chooser path.
     */
    private fun shareRawDirect() {
        commitEdits()
        shareDirectly(sharePayload(rawField.text.toString()), summaryOfShownPage())
    }

    /** #264: the DIRECT send of the Polished pair — read-only, no commit. */
    private fun sharePolishedDirect() {
        shareDirectly(sharePayload(polishedField.text.toString()), summaryOfShownPage())
    }

    /**
     * #264: one tap, one app — [text] goes to the target #263 remembered.
     *
     * The ladder: the stored FULL component first ([ShareTarget.directIntent],
     * no chooser in between), a legacy value that only knows the package as
     * [ShareTarget.fallbackIntent], and — when nothing is remembered at all —
     * the picker, so the tap is never a dead end. If Android no longer
     * resolves the app (`ActivityNotFoundException`: uninstalled, disabled,
     * updated away), the target is FORGOTTEN, the #270 dummy returns to all
     * bars and the picker opens instead (owner rule: "ist die App weg,
     * fällt der Tipp auf den Picker zurück").
     *
     * #271: [subject] is the page's summary — both branches (direct and the
     * picker fallback) carry it, so they stay the same payload.
     */
    private fun shareDirectly(text: String, subject: String?) {
        if (text.isBlank()) return
        val intent = directShareIntent(text, subject)
        if (intent == null) {
            shareVisibleText(text, subject)
            return
        }
        try {
            shareStarter(intent)
        } catch (_: ActivityNotFoundException) {
            forgetShareTarget()
            shareVisibleText(text, subject)
        }
    }

    /**
     * The intent behind the direct button — `null` when no target is
     * remembered. `internal` because it is the rule without an Activity: the
     * ladder (component → package → nothing) is asserted on its own.
     */
    internal fun directShareIntent(text: String, subject: String?): Intent? {
        ShareTarget.parse(settings.lastShareComponent)?.let {
            return ShareTarget.directIntent(it, text, subject)
        }
        val pkg = settings.lastShareTarget?.takeIf { it.isNotBlank() } ?: return null
        return ShareTarget.fallbackIntent(pkg, text, subject)
    }

    /**
     * #264: the platform start behind the direct button. A seam for the one
     * branch Robolectric cannot reach — an uninstalled app only fails in the
     * REAL resolver, so the `ActivityNotFoundException` path is exercised by
     * throwing from here (the [appIconLoader] pattern of #244).
     */
    internal var shareStarter: (Intent) -> Unit = { startActivity(it) }

    /** #264: the remembered app is gone — drop it and repaint the four pairs. */
    private fun forgetShareTarget() {
        settings.lastShareComponent = null
        settings.lastShareTarget = null
        renderShareTarget()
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
     *
     * #271: the payload comes from [ShareTarget.send], the SAME builder the
     * direct send uses, so the chooser and the remembered app receive a
     * byte-identical `ACTION_SEND` (text plus, when there is one, the
     * summary as `EXTRA_SUBJECT`).
     */
    private fun shareVisibleText(text: String, subject: String?) {
        if (text.isBlank()) return
        val send = ShareTarget.send(text, subject)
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
     * #244/#264/#270: paints the remembered app's logo on every bar's direct
     * button — or the #270 DUMMY while there is none (the slot never hides).
     * The painting rule — untinted logo, `null` means the placeholder — lives
     * in [SharePair.showTarget]; this funnel only resolves the icon once (a
     * failing loader or an icon-less package yields `null`, i.e. the dummy).
     *
     * #270 (finding 14): the resolution follows the SAME ladder as
     * [directShareIntent] — the explicit package key first, then the package
     * derived from the remembered component. The direct send already works
     * with only the component set, so the logo must too: a component-only
     * memory paints the real logo instead of leaving the dummy standing.
     */
    internal fun renderShareTarget() {
        val pkg = settings.lastShareTarget?.takeIf { it.isNotBlank() }
            ?: ShareTarget.parse(settings.lastShareComponent)?.packageName?.takeIf { it.isNotBlank() }
        val icon = pkg?.let(appIconLoader)
        for (pair in sharePairs) pair.showTarget(icon)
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
        val dropdown = rawTop.language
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
        if (languageChosen) {
            // #244: the picked language (or the deliberately picked
            // keep-language entry) survives the visit — the seed holds.
            val shown = polishLanguage ?: LanguageOptions.NONE_TARGET_LANGUAGE
            dropdown.setText(shown, false)
            return
        }
        val current = settings.targetLanguage ?: LanguageOptions.NONE_TARGET_LANGUAGE
        polishLanguage = if (current == LanguageOptions.NONE_TARGET_LANGUAGE) null else current
        // `filter = false`: seeding must not open the dropdown or filter it.
        dropdown.setText(current, false)
    }

    /**
     * D9: the per-dictation language, never written back to the settings —
     * the callback of the shared adapter's row-label click (the robust
     * selection path, `pitfalls/ime-field.md:78`; the internal ListView
     * item-click machinery is unreliable on Oplus and not testable, so the
     * former `onLanguageSelected(position)` seam is gone).
     */
    private fun chooseLanguage(item: String) {
        languageChosen = true
        polishLanguage = if (item == LanguageOptions.NONE_TARGET_LANGUAGE) null else item
        rawTop.language.setText(item, false)
        // #271: the summary is bound to this pick — a language change makes the
        // stored headline stale, so the when-line repaints at once instead of
        // on the next text change.
        updateChrome()
    }

    /**
     * #242 (epic #249, rule 3): the pill's wrap spinner shows the SAME global
     * setting the Settings page's "Line wrap" field writes — no second truth.
     * On every [onResume], so a Settings detour (or any other writer) lands on
     * the next visible frame (task 4).
     */
    private fun seedWrapSpinner() {
        rawTop.showWrapWidth(settings.wrapWidth)
    }

    /**
     * #242 task 3: a pick in the pill writes `SettingsStore.wrapWidth`
     * immediately — the same store the Settings page uses.
     *
     * The one state the pill must NOT write through: an OPEN Settings draft
     * holding a pending global wrap width ([SettingsDraft.wrapWidth]). That
     * draft is applied at Settings' back-exit, so a store write here would be
     * silently undone afterwards while the spinner had already shown the new
     * value — the display would have lied. Writing INTO the draft instead
     * would break the Settings page's promise that nothing is persisted while
     * the user edits. So the pill yields: it keeps showing the stored truth
     * and says why — the "im Zweifel nur schreiben, wenn dort kein Entwurf
     * hält" branch of task 3, ruled in the #242 comment and
     * `docs/ai/decisions/workbench.md`.
     */
    private fun chooseWrapWidth(width: Int) {
        if (SettingsDraft.wrapWidth != null) {
            Toasts.short(this, getString(R.string.workbench_wrap_draft_pending))
            seedWrapSpinner()
            return
        }
        settings.wrapWidth = width
        seedWrapSpinner()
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
            result.onSuccess { polished ->
                // #271: the summary is a polish ARTIFACT and is produced in the
                // SAME ✦ run — one headline per (text, language). A stored one
                // that still matches this language is reused (no second
                // round-trip); "1× pro Sprache" is exactly this slot.
                //
                // SEQUENTIAL on purpose: the text to summarize is the polish
                // RESULT (the text that would be shared), so it cannot be asked
                // for in parallel. `polishing` stays true across both requests —
                // the dimmed ✦ covers the longer in-flight time honestly.
                val summary = storedSummaryFor(id)
                    ?: runCatching { summaryRunner(polished) }
                        .getOrElse { Result.failure(it) }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                polishing = false
                // D9/#271: polished text and headline are written in ONE call
                // (one stamp bump, both visible at the same moment); the result
                // is delivered to the clipboard, Raw is untouched. The clipboard
                // keeps the polished text — the headline is a title, not a body.
                store.applyPolish(id, polished, summary, polishLanguage)
                reload(Selection.Stored(id))
                deliver(polished, notify = true)
            }.onFailure {
                // Keep the previous polished text — a failed call never
                // destroys the dictation (and a stored summary over it stays
                // valid; nothing is written at all, #271 N1).
                polishing = false
                Toasts.show(
                    this@WorkbenchActivity,
                    getString(R.string.workbench_polish_failed)
                )
            }
            updateChrome()
        }
    }

    /**
     * #271: the summary already stored for this dictation **in the language the
     * spinner holds now** — `null` when there is none, so the ✦ run asks for a
     * new one. Written back unchanged by the run's [DictationStore.applyPolish],
     * which keeps the existing stamp behaviour.
     */
    private fun storedSummaryFor(id: String): String? {
        val dictation = storedById(id) ?: return null
        val summary = dictation.summary?.takeIf { it.isNotBlank() } ?: return null
        return summary.takeIf { dictation.summaryLanguage == polishLanguage }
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

    /**
     * #295: the Raw bar's trash — touch and hold deletes the WHOLE dictation
     * (Raw + Polished + the stored entry), with no dialog and no undo (Q3;
     * the tap only shows [showDeleteDictationHint]).
     *
     * The page's enable rule ([WorkbenchActions.Actions.deleteDictation] =
     * `hasRaw && !polishing`) keeps this away from the empty compose slot,
     * a leftover page and a running polish (Q4/Q6). In the compose slot only
     * the in-memory strings are cleared (Q5) — the slot stays the shown page;
     * a stored dictation is deleted and the reload falls back to a fresh
     * compose slot through [applyPages] (Q2). A running take/controller is
     * untouched; the compose slot catches its transcript via the `id == null`
     * branch as before.
     */
    private fun deleteDictation() {
        if (rendering) return
        commitEdits()
        draftHandler.removeCallbacks(draftSave)
        if (index == FifoNavigation.COMPOSE_INDEX) {
            if (composeRaw.isEmpty() && composePolished.isEmpty()) return
            composeRaw = ""
            composePolished = ""
            showRaw("")
            showPolished("")
            updateChrome()
            return
        }
        val id = currentId ?: return
        store.delete(id)
        reload(Selection.Stored(id))
    }

    /**
     * #295 Q3: a TAP on the Raw bar's trash deletes nothing — it shows the
     * hint that the delete needs a touch-and-hold. The long-press is the only
     * activation ([RawBar.bind]).
     */
    private fun showDeleteDictationHint() {
        if (rendering) return
        Toasts.show(this, getString(R.string.workbench_delete_dictation_hint))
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
            // Review B1 (#271): the store just dropped the derived summary with
            // the polished slot, and the #271 readers (`summaryOf` /
            // `summaryOfShownPage`, `storedSummaryFor`) read THIS cache — and
            // this commit runs directly before a ✦ or a share. Without the
            // swap an edit inside the 500 ms draft debounce would reuse the
            // headline of the text it just replaced: the ✦ run would skip its
            // summary request and write the old headline over the new text, and
            // the share would send it as the title.
            //
            // The in-place swap (never a re-merge) follows `persistRawDraft`:
            // the page under the user must not jump while typing (#173), and
            // the when-line follows the edit at once.
            if (updated != null) {
                pages = pages.map { page ->
                    if (page is WorkbenchPage.Stored && page.dictation.id == id) {
                        WorkbenchPage.Stored(updated)
                    } else {
                        page
                    }
                }
            }
            updateChrome()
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
         * #282: the IME's workbench button launches this screen with a take to
         * continue. `EXTRA_CONTINUE_TAKE` opens the hand-over path (absent or
         * false = the entry rests); the following bind resumes the take
         * (`AutoStartPolicy`), and the Workbench's own Raw field never sends
         * the intent at all (#287). One-shot: consumed by the activity.
         */
        const val EXTRA_CONTINUE_TAKE = "workbench.continueTake"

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
