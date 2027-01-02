package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputMethodManager
import android.widget.AutoCompleteTextView
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.Insets as CoreInsets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.LanguageOptions
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.network.LocalNetworkPermission
import com.georgernstgraf.polishedrecognition.network.LocalNetworkRequestPolicy
import com.georgernstgraf.polishedrecognition.pipeline.SttFailure
import com.georgernstgraf.polishedrecognition.pipeline.SttRequestRunner
import com.georgernstgraf.polishedrecognition.pipeline.TranscriptionPipeline
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.ui.ImeToastHost
import com.georgernstgraf.polishedrecognition.ui.LanguageDropdownAdapter
import com.georgernstgraf.polishedrecognition.ui.LanguageDropdownLayout
import com.georgernstgraf.polishedrecognition.ui.PermissionTrampolineActivity
import com.georgernstgraf.polishedrecognition.ui.SettingsHintActivity
import com.georgernstgraf.polishedrecognition.ui.Toasts
import com.georgernstgraf.polishedrecognition.ui.WorkbenchActivity
import com.georgernstgraf.polishedrecognition.ui.themeColorStateList

/**
 * Open for the Robolectric tests: they subclass the service to record what it
 * does to the keyboard and the editor (#174 `ImeCompletedHandoverTest`).
 * Android itself instantiates the concrete class from the manifest.
 */
open class PolishedVoiceInputIME : InputMethodService() {

    private lateinit var controller: VoiceSessionController
    private lateinit var settings: SettingsStore

    private var rootView: View? = null
    /**
     * #314: the context the input view is inflated with — a FRESH
     * `ContextThemeWrapper` per [onCreateInputView]. The probe showed that on
     * OxygenOS the service's own theme keeps its framework colour attributes
     * from the mode it was resolved in (stale after a day/night switch, while
     * AOSP/Samsung update them); a fresh wrapper re-resolves them against the
     * current configuration, so the keyboard, its popup and the pulse paints
     * follow a live mode switch. Falls back to the service before the view
     * exists.
     */
    private var uiContext: Context? = null
    private var lastInsets: ImeWindowInsets.Paddings? = null
    /** #216: the XML base the inset listener was built with (per-show diagnostic). */
    private var insetBase: ImeWindowInsets.Paddings? = null
    /** #216: the last insets dispatched to the root (per-show diagnostic). */
    private var lastWindowInsets: WindowInsetsCompat? = null

    private var rowTop: View? = null
    private var rowButtons: View? = null
    /** #374: the IME's bubble host (docked first child of `ime_root`). */
    private var toastHost: ImeToastHost? = null
    private var sendButton: ImageButton? = null
    private var pauseResumeButton: ImageButton? = null
    /** #304: the custom ring + inner-disc drawable shown in RECORDING/PAUSED. */
    private var pauseIndicator: PauseIndicatorDrawable? = null
    private var switchButton: ImageButton? = null
    private var deleteWordButton: ImageButton? = null
    private var flushButton: ImageButton? = null
    /** #308: AutoCompleteTextView over the shared [LanguageDropdownAdapter]. */
    private var languageSpinner: AutoCompleteTextView? = null
    private var llmCheckbox: CheckBox? = null
    private var workbenchButton: ImageButton? = null
    private var recTimer: TextView? = null
    private var stageText: TextView? = null
    /** #353: the last text set by [VoiceSessionController.Event.StageChanged]. */
    private var statusText: String? = null
    /** #353: the active ladder step text, shown instead of [statusText] while a step runs. */
    private var activeStepText: String? = null
    /**
     * #229/#232: the dictation transcript — the take's text grows in the bar,
     now at the TOP of the bar inside [transcriptScroll]. The CONTENT is
     written straight from the display ticks (bypassing the #118 render
     throttle, like [recTick]); only the GONE/VISIBLE visibility is bar state
     and belongs to [applyUiState].
     */
    private var transcriptView: TextView? = null

    /**
     * #232: the transcript's scroller — the preview grows to half the
     * remaining screen space and then scrolls, auto-scrolled to the newest
     * end on every tick.
     */
    private var transcriptScroll: MaxHeightScrollView? = null
    /**
     * The blink's breath alpha — OWNER DESIGN DECISION (2026-12-01, #232):
     * the blink is produced EXCLUSIVELY by alpha changes, the colour stays
     * static (see [PulseAlphaPolicy]). Test seam (like [breathStarts]).
     */
    internal var breathAlpha = BREATH_CEIL
    private var breathAnimator: ValueAnimator? = null
    /** Suppresses the LLM checkbox listener during programmatic state writes. */
    private var silenceLangListener = false
    /**
     * Set by [onConfigurationChanged], consumed by [onStartInputView]. Fast
     * path for rotation detection when the mark arrives before the rebind;
     * the app-scoped [RotationGate] timestamp + field identity
     * ([PolishedRecognitionApp.imeConfigChangeMs]/`imeLastField`) cover
     * service recreation — and [ImeStartDecision] covers the Oplus order
     * where the rebind lands ~150 ms before the mark.
     */
    private var configChangeInProgress = false
    /**
     * True when [onCreate] consumed a process-death snapshot via
     * [VoiceSessionController.restore]. Trace evidence only since #192: the
     * restored take is NOT frozen any more (owner: "always continue, no
     * exceptions") — the first bind decides it like any other pause; the field
     * exists so a device log can tell a restore from a fresh start. Consumed
     * by the first [onStartInputView].
     */
    private var restoredSnapshot = false
    /**
     * Package of the app currently owning the input field (#100), captured in
     * [onStartInputView]. Used to resolve the per-app line-wrap width and to
     * learn the dictation target on successful insertion.
     */
    private var editorPackage: String? = null
    /**
     * #118: the field the last bind named. [currentFieldId] prefers
     * `currentInputEditorInfo` but falls back here — a Robolectric service
     * never goes through `doStartInput`, and on a real device the EditorInfo
     * can be gone while the connection still points at the field. Feeds the
     * insertion breadcrumb and the held-delivery origin fallback (#207).
     */
    private var boundField: RotationGate.FieldId? = null
    /**
     * #168 (epic #166 D7): the caller is our own app, so the LLM is forced off
     * for the whole binding and the bar toggle renders disabled. Recomputed on
     * every [refreshQuickSettings] (each bind), never persisted.
     */
    private var llmForcedOff = false
    /**
     * #290: whether the bound field can take dictated text ([FieldTypePolicy]).
     * Recomputed in [onStartInput] from `EditorInfo.inputType`; a digit-only
     * field flips it to false and triggers [switchAwayFromDigitField]. While
     * false, a Send HOLDS its result (`fieldReadable()`) and no auto-start
     * runs (`AutoStartPolicy`).
     */
    private var fieldAcceptsDictation = true
    /**
     * #290: one switch per digit field per instance — a rebind storm calls
     * [onStartInput] twice for the same field; the second call must not post a
     * second switch. A manual return to Polished on the digit field creates a
     * NEW IME instance (a switch destroys this one), so the bounce still
     * switches away again.
     */
    private var digitFieldSwitchRequested = false
    /**
     * Guards the delayed resume check posted by a [ImeStartDecision.Outcome]
     * provisional freeze: each bind bumps [startGen], so a superseded
     * runnable (rapid rebinds, teardown) no-ops instead of resuming against
     * a newer decision. Invalidated in [onDestroy].
     */
    private var startGen = 0
    private var pendingProvisional: Runnable? = null
    /**
     * #165: true once the input view has actually been DRAWN (the window is
     * on screen), false after [onWindowHidden]. The auto-start waits for this
     * — see [AutoStartTiming].
     */
    private var windowDrawn = false
    /** #165: the auto-start parked until [windowDrawn] (or the timeout). */
    private var pendingAutoStart: AutoStartPolicy.EntryAction? = null
    /** #165: a mic verification is already scheduled for this take. */
    private var micGuardPending = false
    /**
     * #207: a polished result that could not be delivered at Send (the field
     * was unreadable — the device case: two sends HELD their result
     * `outcome=UNREADABLE` and the resume tap cleared them with nothing
     * delivered anywhere). The text is HELD here, not dropped:
     * [attemptHeldDelivery] delivers it into the origin field at the next
     * readable moment (the resume tap, the next bind) or [salvageHeldDelivery]
     * salvages it to the clipboard with a toast naming where the text is —
     * [HeldDeliveryPolicy] decides.
     */
    private var heldDelivery: String? = null
    /** #207: the field the held result was dictated into ([HeldDeliveryPolicy]). */
    private var heldOrigin: RotationGate.FieldId? = null
    /**
     * #118 Phase C: the signature of the last painted bar. [applyUiState] is
     * the single writer of that state, so an equal signature means an
     * identical paint and the rebind storm skips it. [invalidateUiRender]
     * clears it for fresh views — a new view always paints once.
     */
    private var uiSignature: RebindChurn.UiSignature? = null
    /**
     * #118 Phase C: the last [setFlashing] value. An unchanged one leaves the
     * breathing animator completely untouched — recreating it resets the
     * visible phase, the storm's most obvious churn.
     */
    private var flashing = false
    /** #118 Phase C: the text of the currently posted microphone notification. */
    private var lastNotificationText: String? = null
    /**
     * #118 Phase C: this instance already asserted the microphone foreground
     * service. Per-instance on purpose: a NEW instance starts `false`, which
     * covers "the previous instance may have died" exactly once.
     */
    private var foregroundAsserted = false
    /**
     * #118 Phase C measurement: work that really happened since the previous
     * `onStartInputView` trace line, reported there as `churn=…` and reset
     * right after — so every line describes the interval that just ended.
     * Module-visible so the tests can read them. A foreground assert carries
     * its own notification and therefore counts as `fgs`, never as `notify`
     * as well.
     */
    internal var renders = 0
    internal var foregroundAssertions = 0
    internal var notificationPosts = 0
    internal var breathStarts = 0
    /**
     * #192: the entry action the last bind decided (logged in the same trace
     * line). Module-visible so the tests can pin the decision itself — the
     * execution of `RESUME` starts a real capture, which Robolectric's
     * CPU-speed `AudioRecord` shadow makes unusable for anything but a
     * momentary check.
     */
    internal var lastEntryAction: AutoStartPolicy.EntryAction? = null
    private val windowDrawTimeout = Runnable {
        val pending = pendingAutoStart ?: return@Runnable
        when (AutoStartTiming.onTimeout(windowDrawn, isInputViewShown())) {
            AutoStartTiming.Step.RUN -> {
                pendingAutoStart = null
                ImeLifecycleTrace.log(this, "autostart", "run=$pending after-timeout")
                runAutoStart(pending)
            }
            AutoStartTiming.Step.WAIT -> ImeLifecycleTrace.log(
                this, "autostart",
                "still-waiting action=$pending window-shown state=${controller.state}"
            )
            AutoStartTiming.Step.DROP -> {
                pendingAutoStart = null
                ImeLifecycleTrace.log(
                    this, "autostart",
                    "dropped action=$pending reason=window-not-drawn state=${controller.state}"
                )
            }
        }
    }
    private val micGuard = Runnable { checkMicAccess() }
    private val recTickHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val recTick = object : Runnable {
        override fun run() {
            if (controller.state != VoiceSessionController.State.RECORDING) return
            recTimer?.text = RecTimeFormatter.recording(controller.recordedDurationMs())
            recTickHandler.postDelayed(this, REC_TICK_MS)
        }
    }

    override fun onCreate() {
        // #314 wave 0: the theme must stand before the keyboard window and its
        // views are created. InputMethodService.setTheme() only records the
        // theme for onCreate() — it throws IllegalStateException once the
        // window exists — and onCreate() applies it to the context theme, so
        // the app theme goes first (derived from Theme.DeviceDefault.DayNight
        // like the activities).
        setTheme(R.style.Theme_PolishedRecognition_Plain)
        super.onCreate()
        val app = application as PolishedRecognitionApp
        controller = app.voiceSessionController
        controller.attach { handleEvent(it) }
        settings = app.settingsStore
        createNotificationChannel()
        restoredSnapshot = controller.restore()
        ImeLifecycleTrace.log(
            this, "onCreate",
            "state=${controller.state} restored=$restoredSnapshot"
        )
        ImeThemeTrace.log(this, "onCreate")
    }

    /**
     * #210: never go fullscreen. The InputMethodService default returns true in
     * landscape, which replaces the voice bar with the platform's extracted-
     * text editor — a white, system-styled edit field with a Done button that
     * covers the app (the "white raw field in landscape" on OxygenOS). This IME
     * is a voice BAR over the target field, in every orientation; the target
     * field itself stays the dictation surface (D10).
     */
    override fun onEvaluateFullscreenMode(): Boolean = false

    // #194: an IME input view has no parent at inflate time — the system
    // attaches it to the input-method window afterwards.
    @SuppressLint("InflateParams")
    override fun onCreateInputView(): View {
        // #314: fresh theme wrapper per view (see [uiContext]).
        val themed = ContextThemeWrapper(this, R.style.Theme_PolishedRecognition_Plain)
        uiContext = themed
        // #374: a newly created input view replaces the old bubble host
        // first — the old host is detached before its tree is orphaned.
        toastHost?.detach()
        toastHost = null
        val view = LayoutInflater.from(themed).inflate(R.layout.ime_voice_input, null)
        rootView = view.findViewById(R.id.ime_root)
        // #374: the bubble column is the first child of ime_root, built with
        // the fresh theme wrapper (#314) and moved to the top of the host
        // stack as long as the input view is visible.
        val host = ImeToastHost(themed, rootView as android.view.ViewGroup) {
            applyTranscriptMaxHeight()
        }
        toastHost = host
        host.attach()
        applyImeWindowInsets(rootView!!)
        // #165: the first DRAW of the input view is the only reliable "window
        // is on screen" signal — onWindowShown runs before mWindow.show() and
        // isInputViewShown() is mDecorViewVisible, set even earlier. The
        // auto-start waits for this flag; the listener is cheap (one boolean)
        // and posts, so it never mutates the hierarchy during a draw pass.
        rootView!!.viewTreeObserver.addOnDrawListener {
            if (!windowDrawn) recTickHandler.post { onInputViewDrawn() }
        }
        rowTop = view.findViewById(R.id.ime_row_top)
        rowButtons = view.findViewById(R.id.ime_row_buttons)
        sendButton = view.findViewById(R.id.ime_send_button)
        pauseResumeButton = view.findViewById(R.id.ime_pause_resume_button)
        pauseIndicator = PauseIndicatorDrawable(resources.displayMetrics.density)
        switchButton = view.findViewById(R.id.ime_switch_button)
        deleteWordButton = view.findViewById(R.id.ime_delete_word_button)
        flushButton = view.findViewById(R.id.ime_flush_button)
        languageSpinner = view.findViewById(R.id.ime_language_spinner)
        llmCheckbox = view.findViewById(R.id.ime_llm)
        workbenchButton = view.findViewById(R.id.ime_workbench_button)
        recTimer = view.findViewById(R.id.ime_rec_timer)
        stageText = view.findViewById(R.id.ime_stage_text)
        transcriptView = view.findViewById(R.id.dictation_transcript)
        transcriptScroll = view.findViewById(R.id.dictation_transcript_scroll)
        // #232: the newest tail stays in view. The layout-change listener is
        // the deterministic hook — it fires AFTER the growth layout of a new
        // tick (a plain `post` can read stale bounds before the traversal),
        // and it also fires on the GONE→VISIBLE layout of a restored take,
        // so both cases scroll to the newest end. `scrollTo` clamps, so a
        // short take that never overflowed is a no-op; clearing the text
        // scrolls back to the top.
        transcriptView?.addOnLayoutChangeListener { _, _, _, _, newBottom, _, _, _, _ ->
            transcriptScroll?.scrollTo(
                0, newBottom - (transcriptScroll?.height ?: 0)
            )
        }

        sendButton?.setOnClickListener {
            when (controller.state) {
                VoiceSessionController.State.IDLE -> {
                    // #192: with nothing buffered there is nothing to send; a
                    // tap here is the stale-callback path only — it starts a
                    // fresh take, exactly like the new-take button.
                    startIfPermitted()
                }
                VoiceSessionController.State.RECORDING,
                VoiceSessionController.State.PAUSED -> {
                    // #118: remember the field the dictation was sent from so
                    // the insertion breadcrumb can detect a delivery into a
                    // different field after a rotation.
                    (application as PolishedRecognitionApp).imeSessionField = currentFieldId()
                    controller.stopAndTranscribe(currentCallerPackage())
                }
                else -> Unit
            }
        }
        pauseResumeButton?.setOnClickListener {
            when (controller.state) {
                // #192: the owner's own pause — the take continues on a
                // return into this app, however long ago (a new take appends).
                // #233: the button is the deliberate keep-signal — set BEFORE
                // the pause so the snapshot carries it.
                VoiceSessionController.State.RECORDING -> {
                    controller.markTouched()
                    pauseTake("pause-button")
                }
                VoiceSessionController.State.PAUSED -> {
                    controller.markTouched()
                    controller.resume()
                }
                // #192/#277: the new-take button on the no-take bar starts a
                // fresh take — nothing is buffered, so there is nothing to
                // resume. Fresh idle renders it live, and a live control must
                // have an effect (owner's rule).
                VoiceSessionController.State.IDLE -> {
                    // #207: the resume tap is a readable moment — an
                    // undeliverable UNREADABLE result is due NOW, before the
                    // fresh take takes the field over.
                    attemptHeldDelivery("resume-tap")
                    startIfPermitted()
                }
                else -> Unit
            }
        }
        // #155: the X hands the field back to the last-used typing keyboard.
        // It pauses a running take first (the audio stays, the #134 salvage
        // resumes it on return) and never discards — that is the trash
        // button's job. Deliberately NOT gated by the "switch back after
        // send" setting: it is the only manual way out of the voice keyboard.
        // #192: the pause remembers its target app — a return into the same
        // app continues (no time limit), another app salvages and starts fresh.
        switchButton?.setOnClickListener {
            if (controller.state == VoiceSessionController.State.RECORDING) {
                // #233: the switch button is a deliberate bar contact — the
                // take it pauses is securing-worthy regardless of duration.
                controller.markTouched()
                pauseTake("keyboard-switch")
            }
            val selfId = currentDefaultImeId() ?: return@setOnClickListener
            val target = resolveKeyKeyboardTarget(selfId)
            if (target == null) {
                openKeyboardSettings()
                return@setOnClickListener
            }
            switchInputMethod(target)
            if (currentDefaultImeId() == selfId) {
                openKeyboardSettings()
            }
        }
        // Delete-word button (#90): tap deletes the last word from the
        // editor, long-press clears the whole field. Deliberately no
        // press-hold hint — the long-press gesture is taken by clear-all.
        deleteWordButton?.setOnClickListener { deleteLastWord() }
        deleteWordButton?.setOnLongClickListener {
            clearEditorField()
            true
        }
        flushButton?.setOnClickListener {
            // Flush (#86): discard the audio but stay in the mode — a fresh
            // take in RECORDING, an empty pause in PAUSED. Leaving the
            // keyboard is the X's job (#155), discarding the trash's.
            when (controller.state) {
                VoiceSessionController.State.RECORDING,
                VoiceSessionController.State.PAUSED -> {
                    controller.flush()
                    // #228: a deliberate user action beats the #118 render
                    // throttle. flush() keeps the state (RECORDING keeps
                    // capturing, PAUSED stays paused), so the emitted
                    // StateChanged carries an unchanged UiSignature and was
                    // suppressed — the timer kept showing the discarded
                    // duration, frozen in PAUSED where no tick runs. The
                    // invalidated signature repaints: both states read 0:00
                    // immediately. Flush starts nothing and changes nothing.
                    invalidateUiRender()
                    applyUiState()
                    // #232 owner finding: the flush restarts the take — the
                    // transcript must not keep the discarded text on screen.
                    // (The next DisplayChanged tick of the FRESH session
                    // refills it; a stale old-session tick cannot arrive —
                    // the worker is stopped+joined inside flush().)
                    transcriptView?.text = ""
                }
                else -> Unit
            }
        }
        // Press-hold hints (#88): show the fixed hint in the stage-text
        // area above the buttons while the finger is down. The listener
        // returns false so the normal click still fires on release. The
        // top-row Workbench button is in the list like the bottom row
        // since #286 — its long-press no longer opens Help (#107 contract
        // dissolved for this button; Help lives in Settings → About).
        listOf(
            workbenchButton to R.id.ime_workbench_button,
            switchButton to R.id.ime_switch_button,
            flushButton to R.id.ime_flush_button,
            pauseResumeButton to R.id.ime_pause_resume_button,
            sendButton to R.id.ime_send_button
        ).forEach { (button, id) ->
            ImeHintPolicy.hintFor(id)?.let { hint -> attachPressHint(button, hint) }
        }
        // #282 (owner decision Q1/Q9): the tap OPENS the Workbench — it never
        // switches the keyboard and never opens Settings (that lives in the
        // Workbench header now). A running take is PAUSED and MOVED: the
        // pause target is retargeted to our own app in the Workbench
        // (`continueTake`), so the same take continues there as one entry —
        // no salvage, no leftover path, no second take. Without a take the
        // tap opens the Workbench at rest (no focus, no keyboard).
        workbenchButton?.setOnClickListener {
            // #287: the Workbench's own Raw field is already where this button
            // wants to go — the tap does nothing at all (no pause, no segment
            // cut, no newEntry, no resume). Every other field keeps #282.
            if (isOwnWorkbenchField()) {
                ImeLifecycleTrace.log(
                    this, "workbench-tap", "own-field state=${controller.state}"
                )
                return@setOnClickListener
            }
            if (controller.state == VoiceSessionController.State.RECORDING) {
                pauseTake("workbench-handover")
            }
            // Z11 (#282): deliberately NO markTouched() — the hand-over does
            // not END the take, it MOVES it; after #281 the floor is flat and
            // ignores `touched` anyway, and an already touched take keeps its
            // flag in the snapshot.
            val takeActive = controller.state == VoiceSessionController.State.PAUSED ||
                controller.state == VoiceSessionController.State.RECORDING
            val intent = Intent(this, WorkbenchActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (takeActive) {
                intent.putExtra(WorkbenchActivity.EXTRA_CONTINUE_TAKE, true)
            }
            startActivity(intent)
        }
        // #154: the checkbox says "LLM" — checked means the LLM polishes the
        // dictation, unchecked means raw transcription. The stored domain flag
        // is the inverse (rawMode = skip the LLM), so no preference migration
        // is needed.
        llmCheckbox?.setOnCheckedChangeListener { _, isChecked ->
            if (silenceLangListener) return@setOnCheckedChangeListener
            // #168: inside our own app the toggle is rendered disabled; a
            // stale callback must never write the global setting.
            if (llmForcedOff) return@setOnCheckedChangeListener
            settings.rawMode = !isChecked
            updateLanguageEnabled()
        }
        setupLanguageSpinner()
        // #118 Phase C: the views below are new, so whatever the previous
        // instance painted says nothing about them — this view paints once.
        invalidateUiRender()
        applyUiState()
        return view
    }

    /**
     * #157: from Android 15 (API 35) the IME window is laid out edge-to-edge,
     * so the bottom control row would be drawn underneath the navigation bar;
     * up to API 34 the platform inset the content itself. The paddings are
     * rebuilt from the XML base value on every dispatch — appending to the
     * current padding would grow the view with each inset event.
     *
     * #216: the source set is the extended [ImeWindowInsets.apply] (visible
     * navigation bar ∪ navigation bar reported while hidden ∪ display
     * cutout, `max` per side) — no resource floor, no OEM guards, no SDK gate.
     */
    private fun applyImeWindowInsets(root: View) {
        val base = ImeWindowInsets.baseOf(root)
        insetBase = base
        lastInsets = null
        lastWindowInsets = null
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            lastWindowInsets = insets
            val target = ImeWindowInsets.apply(view, base, insets)
            if (target != lastInsets) {
                lastInsets = target
                val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
                val ignoring = insets.getInsetsIgnoringVisibility(
                    WindowInsetsCompat.Type.navigationBars()
                )
                val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
                ImeLifecycleTrace.log(
                    this, "insets",
                    "sdk=${Build.VERSION.SDK_INT} nav=${tri(bars)}" +
                        " ignoreNav=${tri(ignoring)} cutout=${tri(cutout)}" +
                        " base=${base.left}/${base.right}/${base.bottom}" +
                        " applied=${target.left}/${target.right}/${target.bottom}"
                )
            }
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun tri(insets: CoreInsets) = "${insets.left}/${insets.right}/${insets.bottom}"

    /**
     * #216: per-show diagnostic of EVERY candidate inset source, written on the
     * first draw of each show (see [onInputViewDrawn]) — the draw is the first
     * moment the view is attached and the inset dispatch has delivered the
     * final paddings (`rootWindowInsets` is still null in `onStartInputView`,
     * which runs before `mWindow.show()`).
     *
     * Purely diagnostic: no candidate here feeds [ImeWindowInsets.apply].
     * `mandatorySystemGestures` can exceed the gesture nav inset (84 vs 63 px),
     * `tappableElement` would grow over it, and `currentWindowMetrics.windowInsets`
     * is display-wide (landscape cutout left / nav right against dispatched
     * zeros would double-pad the sides). The `navigation_bar_height` resources
     * are logged for evidence only — a resource floor would leave dead space
     * when an OEM places the window above the bar.
     *
     * `currentWindowMetrics` is a synchronous WMS binder call on the
     * cold-start main thread (#165: 1.1 s to the first draw), so it is read
     * ONLY when the listener never fired or contributed no bottom inset —
     * never on every cold show.
     */
    private fun logInsetSources() {
        val root = rootView ?: return
        val base = insetBase ?: return
        val applied = lastInsets ?: base
        val dispatched = lastWindowInsets
        val nav = dispatched?.getInsets(WindowInsetsCompat.Type.navigationBars()) ?: CoreInsets.NONE
        val ignoring = dispatched?.getInsetsIgnoringVisibility(
            WindowInsetsCompat.Type.navigationBars()
        ) ?: CoreInsets.NONE
        val tappable = dispatched?.getInsets(
            WindowInsetsCompat.Type.tappableElement()
        ) ?: CoreInsets.NONE
        val mandatory = dispatched?.getInsets(
            WindowInsetsCompat.Type.mandatorySystemGestures()
        ) ?: CoreInsets.NONE
        val system = dispatched?.getInsets(
            WindowInsetsCompat.Type.systemGestures()
        ) ?: CoreInsets.NONE
        val cutout = dispatched?.getInsets(
            WindowInsetsCompat.Type.displayCutout()
        ) ?: CoreInsets.NONE
        val rootInsets = ViewCompat.getRootWindowInsets(root)
        val rootSource = if (rootInsets == null) "null" else
            "nav=${tri(rootInsets.getInsets(WindowInsetsCompat.Type.navigationBars()))}" +
                ",ignoreNav=${tri(
                    rootInsets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())
                )}"
        val needsMetrics = lastInsets == null || applied.bottom <= base.bottom
        val metrics = if (needsMetrics) readWindowMetricsNav() else "skipped"
        ImeLifecycleTrace.log(
            this, "insetSources",
            "sdk=${Build.VERSION.SDK_INT} nav=${tri(nav)} ignoreNav=${tri(ignoring)}" +
                " tappable=${tri(tappable)} mandatoryGestures=${tri(mandatory)}" +
                " systemGestures=${tri(system)} cutout=${tri(cutout)}" +
                " rootInsets=$rootSource" +
                " navHeightRes=${dimensionPx("navigation_bar_height")}/" +
                "${dimensionPx("navigation_bar_height_landscape")}" +
                " metrics=$metrics" +
                " base=${base.left}/${base.right}/${base.bottom}" +
                " applied=${applied.left}/${applied.right}/${applied.bottom}"
        )
    }

    /** #216: diagnostic-only resource lookup (never a padding input). */
    @Suppress("DiscouragedApi")
    private fun dimensionPx(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id != 0) resources.getDimensionPixelSize(id) else -1
    }

    /** #216: on-demand `currentWindowMetrics.windowInsets` for the diagnostic (N5). */
    private fun readWindowMetricsNav(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "unavailable"
        return try {
            val wm = getSystemService(android.view.WindowManager::class.java)
                ?: return "no-window"
            val insets = wm.currentWindowMetrics.windowInsets
            val nav = insets.getInsets(android.view.WindowInsets.Type.navigationBars())
            val cutout = insets.getInsets(android.view.WindowInsets.Type.displayCutout())
            "nav=${nav.left}/${nav.right}/${nav.bottom}" +
                ",cutout=${cutout.left}/${cutout.right}/${cutout.bottom}"
        } catch (_: Throwable) {
            "error"
        }
    }

    /**
     * #165: fires *before* the window is actually shown (AOSP calls it ahead
     * of `mWindow.show()`), so it only records the attempt — the first draw
     * of the input view releases the deferred auto-start.
     */
    override fun onWindowShown() {
        super.onWindowShown()
        windowDrawn = false
        ImeLifecycleTrace.log(
            this, "onWindowShown",
            "state=${controller.state} pending=${pendingAutoStart != null}"
        )
    }

    /**
     * #165: without a visible window no capture may start — the microphone
     * foreground service would be denied its while-in-use type. A pending
     * auto-start is dropped (and logged) instead of firing into the void.
     */
    override fun onWindowHidden() {
        super.onWindowHidden()
        windowDrawn = false
        val pending = pendingAutoStart
        val app = application as PolishedRecognitionApp
        val gateFresh = RotationGate.isFresh(app.imeConfigChangeMs, SystemClock.uptimeMillis())
        // #192: the window going away is a genuine dismissal — "close the IME
        // with nav, then tap to edit text" is a fresh entry (the take was
        // paused, so the next bind either continues it in its own app or
        // starts a fresh one). The same dismissal stops a live capture (owner
        // decision: hiding the keyboard while RECORDING pauses the take,
        // exactly like a nav-bar close).
        val dismisses = !configChangeInProgress && !gateFresh
        if (pending != null) {
            pendingAutoStart = null
            recTickHandler.removeCallbacks(windowDrawTimeout)
            ImeLifecycleTrace.log(
                this, "onWindowHidden",
                "state=${controller.state} dropped=$pending dismiss=$dismisses"
            )
        } else {
            ImeLifecycleTrace.log(
                this, "onWindowHidden",
                "state=${controller.state} dismiss=$dismisses"
            )
        }
        if (dismisses) {
            // #280: a genuine dismissal is the moment AMS may strip the
            // microphone types from the running FGS (#165, seen at #277's
            // `requestHideSelf`) — this instance then no longer holds what the
            // flag claims, and the next take would only re-post its text while
            // the mic records without a real FGS (#165 "silent recording").
            // Dropped here, in the window between the hide and the PAUSED/IDLE
            // event that releases the FGS anyway; the rotation storm never gets
            // here (`dismisses` is false) and the FREEZE branch keeps its own
            // `fgs:0` contract (#118 Phase C).
            foregroundAsserted = false
            onKeyboardDismissed()
        }
    }

    /**
     * #192: the keyboard was dismissed (nav-bar down arrow, Back, the window
     * hiding, `onFinishInputView` without a rotation signal). One entry point
     * for the effect that matters: a live take is paused — not killed, so a
     * return into the same app continues it and another app salvages it
     * ([AutoStartPolicy]).
     */
    private fun onKeyboardDismissed() {
        if (controller.state == VoiceSessionController.State.RECORDING) {
            pauseTake("keyboard-dismissed")
        }
    }

    /**
     * #192: pauses a live take and records its target package plus the CAUSE in
     * the existing lifecycle stream — one line per pause, so a device log can
     * tell a user pause from a keyboard that went away. The cause is a plain
     * label for the log: no code path branches on it (every pause continues in
     * its own app), so it is not a type.
     */
    private fun pauseTake(cause: String) {
        val pkg = currentCallerPackage()
        controller.pause(pkg)
        ImeLifecycleTrace.log(
            this, "pause",
            "cause=$cause pkg=$pkg state=${controller.state}"
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        configChangeInProgress = true
        // App-scoped rotation signal (#83 follow-up): the instance flag above
        // dies with this instance when the ROM destroys the IME service on
        // rotation (Oplus) — the timestamp survives and lets the next
        // instance's onStartInputView recognize the rotation.
        (application as PolishedRecognitionApp).imeConfigChangeMs = SystemClock.uptimeMillis()
        ImeLifecycleTrace.log(this, "onConfigurationChanged")
        ImeThemeTrace.log(uiContext ?: this, "onConfigurationChanged")
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        attribute?.let {
            boundField = RotationGate.FieldId(it.packageName, it.fieldId)
            fieldAcceptsDictation = FieldTypePolicy.acceptsDictation(it.inputType)
            if (fieldAcceptsDictation) {
                digitFieldSwitchRequested = false
            } else if (!digitFieldSwitchRequested) {
                // #290 (B1): the pause MUST happen BEFORE onStartInputView
                // runs the next synchronous step — the platform calls it right
                // after this callback, and ImeStartDecision would CANCEL a
                // live RECORDING take bound to a different field. Only the
                // switch itself is posted (switchInputMethod starts a rebind
                // while the platform is still inside onStartInput).
                digitFieldSwitchRequested = true
                val paused = pauseLiveTakeForDigitField()
                recTickHandler.post { switchAwayFromDigitField(paused) }
            }
        } ?: run {
            fieldAcceptsDictation = true
            digitFieldSwitchRequested = false
        }
    }

    override fun onStartInputView(info: android.view.inputmethod.EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // #374: the input view is visible again — the IME host becomes the
        // renderer (idempotent push; a newer input view detached the old host).
        toastHost?.attach()
        // Rotation (#83 v3): same field, views rebuilt — freeze the session
        // in its state instead of tearing it down. `restarting` alone is
        // unreliable (Oplus rebinds with restarting=false on client-app
        // rotation), and even the app-scoped gate can be stale here: the
        // rebind lands ~150 ms BEFORE onConfigurationChanged writes the
        // mark (proven by ime-lifecycle.log). So cancellation keys off field
        // identity alone — a same-view rebind can never be a genuine field
        // change — while [ImeStartDecision] defers only the PAUSED
        // auto-resume until the mark has had time to arrive.
        val app = application as PolishedRecognitionApp
        editorPackage = info.packageName
        boundField = RotationGate.FieldId(info.packageName, info.fieldId)
        val now = SystemClock.uptimeMillis()
        val currentField = RotationGate.FieldId(info.packageName, info.fieldId)
        val previousField = app.imeLastField
        val sameField = RotationGate.isSameField(previousField, currentField)
        // #192: does the paused take belong to the app bound now? The
        // controller's recorded package survives process death, so it is
        // preferred; a pause without one (a pre-#192 snapshot, an unreadable
        // caller) falls back to the last served field.
        val sameTarget = controller.pausedPackage()?.let { it == currentField.packageName }
            ?: (previousField?.packageName == currentField.packageName)
        val gateFresh = RotationGate.isFresh(app.imeConfigChangeMs, now)
        val outcome = ImeStartDecision.decide(
            controller.state, sameField, restarting && configChangeInProgress,
            gateFresh
        )
        // #192: the entry decision is a pure function of the state and the
        // TARGET app. Computed here (before the outcome switch) so the trace,
        // the tests and the provisional (rotation-deferred) resume all read
        // the SAME value.
        //
        // #284: the Workbench-exit mark is consumed HERE, once — the first bind
        // after a Back out of the Workbench is the only one that may see it. A
        // FREEZE/CANCEL bind burns it too, which is harmless: no take would
        // have started there anyway. Read the value BEFORE clearing it, so the
        // trace carries what was decided (a post-clear read would always say
        // false).
        val workbenchExitArmed = app.workbenchExitMs
        val workbenchExit = AutoStartPolicy.workbenchExitFresh(workbenchExitArmed, now)
        app.workbenchExitMs = 0L
        val action = AutoStartPolicy.entryAction(
            state = controller.state,
            sameTarget = sameTarget,
            hasMicPermission = hasMicPermission(),
            suppressFreshStart = workbenchExit,
            fieldAcceptsDictation = fieldAcceptsDictation
        )
        lastEntryAction = action
        configChangeInProgress = false
        app.imeLastField = currentField
        ImeLifecycleTrace.log(
            this, "onStartInputView",
            "restarting=$restarting state=${controller.state} outcome=$outcome " +
                "action=$action workbenchExit=$workbenchExit " +
                "dictation=${if (fieldAcceptsDictation) "allowed" else "blocked"} " +
                "pausedPkg=${controller.pausedPackage()} " +
                "sameTarget=$sameTarget restored=$restoredSnapshot " +
                "sameField=$sameField gateFresh=$gateFresh " +
                RebindChurn.churnLine(
                    renders, foregroundAssertions, notificationPosts, breathStarts
                )
        )
        resetChurnCounters()
        restoredSnapshot = false
        // #207: a bind is the next readable moment after an UNREADABLE send —
        // the held result is delivered into its origin field here, or
        // salvaged when the user has since bound a different one (#192). The
        // attempt only fires for an IDLE controller; a live take keeps it.
        attemptHeldDelivery("bind")
        if (outcome == ImeStartDecision.Outcome.CANCEL) {
            controller.cancel()
        }
        refreshQuickSettings(info.packageName)
        applyUiState()
        when (outcome) {
            ImeStartDecision.Outcome.FREEZE -> {
                // Re-assert foreground for a live session: the previous
                // instance may have died or released FGS on teardown, and
                // the session has no visible UI of its own yet — without FGS
                // Oplus may kill the process mid-rotation. #118 Phase C: the
                // assert is now per-instance (`foregroundAsserted`), so the
                // repeated cycles of ONE storm no longer re-enter
                // startForeground; a recreated instance still does.
                if (controller.state != VoiceSessionController.State.IDLE) {
                    startMicForeground()
                }
                return
            }
            ImeStartDecision.Outcome.PROVISIONAL_FREEZE -> {
                scheduleProvisionalResume(action)
                return
            }
            ImeStartDecision.Outcome.CANCEL,
            ImeStartDecision.Outcome.PROCEED -> Unit
        }
        // #277 (F5): the only lasting empty bar is the one without the mic
        // permission — nothing auto-starts there, and the bar cannot say why.
        // The mic-guard abort already speaks (ime_mic_blocked,
        // checkMicAccess); this is the same sentence for the refused bind. It
        // sits AFTER the outcome switch so a rotation storm (FREEZE) never
        // repeats it, and it names the permission as the reason: a NONE for a
        // live session (RECORDING/PROCESSING) stays silent. #284: the
        // Workbench-exit suppression produces the same NONE with the
        // permission GRANTED, so this branch stays quiet there too — the empty
        // bar tells the owner everything, no sentence needed.
        if (action == AutoStartPolicy.EntryAction.NONE &&
            controller.state == VoiceSessionController.State.IDLE &&
            !hasMicPermission()
        ) {
            Toasts.show(this, getString(R.string.ime_mic_blocked))
        }
        if (action != AutoStartPolicy.EntryAction.NONE) requestAutoStart(action)
        // #375: using the IME is a healer wake-up — once per bind, after the
        // rotation/entry decision (a FREEZE / PROVISIONAL_FREEZE bind returned
        // above and wakes nothing). A no-op while a run is active or the pacing
        // blocks; the app's test seam suppresses it in the Robolectric suite.
        app.wakeRecovery("ime-bind")
    }

    /**
     * #165: routes an automatic start through the window-draw gate. A window
     * that is already on screen (field-to-field switches, a warm return)
     * starts immediately as before; a cold start parks the action until the
     * input view has been drawn, because the microphone foreground service
     * would otherwise be denied its while-in-use type and record silence.
     */
    private fun requestAutoStart(action: AutoStartPolicy.EntryAction) {
        if (AutoStartTiming.step(windowDrawn, timedOut = false) == AutoStartTiming.Step.RUN) {
            runAutoStart(action)
            return
        }
        pendingAutoStart = action
        recTickHandler.removeCallbacks(windowDrawTimeout)
        recTickHandler.postDelayed(windowDrawTimeout, AutoStartTiming.WINDOW_DRAW_TIMEOUT_MS)
        ImeLifecycleTrace.log(
            this, "autostart",
            "deferred action=$action state=${controller.state} drawn=$windowDrawn"
        )
    }

    /**
     * #165: the input view drew its first frame — the window is on screen, so
     * a parked auto-start may run now (posted from the draw callback, never
     * inside it).
     */
    internal fun onInputViewDrawn() {
        if (windowDrawn) return
        windowDrawn = true
        // #216: per-show source diagnostic on the first draw of each show —
        // the first moment the view is attached and the inset dispatch has
        // delivered the final paddings (never in onStartInputView: the window
        // is not shown yet there).
        logInsetSources()
        val pending = pendingAutoStart
        if (pending == null) {
            ImeLifecycleTrace.log(this, "firstDraw", "state=${controller.state}")
            return
        }
        pendingAutoStart = null
        recTickHandler.removeCallbacks(windowDrawTimeout)
        ImeLifecycleTrace.log(
            this, "firstDraw",
            "run=$pending state=${controller.state} timedOut=false"
        )
        runAutoStart(pending)
    }

    /** #165: a user action supersedes a parked auto-start. */
    private fun cancelPendingAutoStart() {
        if (pendingAutoStart == null) return
        pendingAutoStart = null
        recTickHandler.removeCallbacks(windowDrawTimeout)
        ImeLifecycleTrace.log(this, "autostart", "cancelled")
    }

    private fun runAutoStart(action: AutoStartPolicy.EntryAction) {
        when (action) {
            AutoStartPolicy.EntryAction.RESUME -> {
                startMicForeground()
                controller.resume()
                scheduleMicGuard()
            }
            AutoStartPolicy.EntryAction.FRESH_START -> {
                // #134/#192: a PAUSED leftover entered in a DIFFERENT app is not
                // auto-resumed. #217: it is SECURED, not stalled — what the take
                // holds decides how ([ImeLeftoverPolicy]): the raw text when it
                // is the only value, the audio via the journal + the #185
                // recovery while untranscribed fragments are in the chain. #281:
                // below the flat seven-second floor nothing is secured at all —
                // the take is discarded silently. The fresh recording starts in
                // every case, so the keyboard never comes up stuck in the pause
                // look (`kept=…`, >1 min on device).
                if (controller.state == VoiceSessionController.State.PAUSED) {
                    val pausedMs = controller.recordedDurationMs()
                    // #219: read BEFORE the cancel — it dies with the take.
                    // One rule for both toasts: the display name of the app
                    // the take was dictated INTO (pausedPackage()).
                    val keepInWorkbench = settings.crossAppKeep
                    val targetApp = settings.appDisplayName(
                        controller.pausedPackage(),
                        fallback = getString(R.string.ime_leftover_unknown_app)
                    )
                    when (
                        ImeLeftoverPolicy.decide(
                            hasTranscripts = controller.salvageableText() != null,
                            untranscribedAudio = controller.untranscribedAudioPending(),
                            hasBufferedAudio = pausedMs > 0L,
                            keepInWorkbench = keepInWorkbench,
                            pausedDurationMs = pausedMs
                        )
                    ) {
                        // #281: the FLAT seven-second rule — every take below
                        // the floor dies SILENTLY: no toast (both keep
                        // settings), no journal write, no Workbench append,
                        // `touched` irrelevant. `cancel(silent = true)` also
                        // keeps the #113 salvage (clipboard + toast) off, so
                        // the branch is silent by construction; the cancel
                        // deletes the journal with the take, and the fresh
                        // recording starts like in every other branch.
                        ImeLeftoverPolicy.Action.CANCEL_BELOW_FLOOR -> {
                            controller.cancel(silent = true)
                            ImeLifecycleTrace.log(
                                this, "pause",
                                "cause=foreign-app cancelled-below-floor " +
                                    "pausedMs=$pausedMs"
                            )
                            startIfPermitted()
                            return
                        }
                        ImeLeftoverPolicy.Action.SAVE_TEXT_AND_CANCEL -> {
                            // The raw text is the only value: into the Workbench
                            // it goes, then the #113 cancel (clipboard + toast
                            // for the same text) deletes the fully-transcribed
                            // journal — nothing untranscribed is left to lose.
                            val salvage = controller.salvageableText()!!
                            // #341: read back the append — a failed write must
                            // not announce the text as saved.
                            val created =
                                (application as PolishedRecognitionApp)
                                    .storeDictationVerified(salvage)
                            controller.cancel()
                            // #219: only with the keep ON — AFTER the cancel, so
                            // this toast follows the #113 salvage toast (#374:
                            // both stay as pending bubbles in the one queue).
                            // #341: a failed write shows the save-failure toast
                            // INSTEAD of the saved confirmation (never both).
                            if (keepInWorkbench) {
                                Toasts.show(
                                    this,
                                    if (created != null) {
                                        getString(R.string.ime_leftover_saved, targetApp)
                                    } else {
                                        getString(R.string.dictation_save_failed)
                                    }
                                )
                            }
                        }
                        ImeLeftoverPolicy.Action.RELEASE_TO_RECOVERY -> {
                            val released = controller.releaseToRecovery()
                            if (released == null) {
                                // #152: the journal could NOT secure the audio —
                                // releasing would be the silent loss the app
                                // must never commit. The old kept-guard applies:
                                // the take stays paused, trash = explicit discard.
                                ImeLifecycleTrace.log(
                                    this, "pause",
                                    "cause=foreign-app kept=audio-without-transcripts " +
                                        "pausedMs=$pausedMs"
                                )
                                return
                            }
                            ImeLifecycleTrace.log(
                                this, "pause",
                                "cause=foreign-app released-to-recovery " +
                                    "pausedMs=$pausedMs session=$released"
                            )
                            startIfPermitted()
                            // The #207 surface, readable while the new take records.
                            // #219: the app label replaces the duration.
                            Toasts.show(
                                this,
                                getString(R.string.ime_leftover_saved, targetApp)
                            )
                            kickRecovery(released)
                            return
                        }
                        ImeLeftoverPolicy.Action.CANCEL_ONLY -> controller.cancel()
                    }
                    if (!keepInWorkbench) {
                        // #219: the keep is OFF — every PAUSED branch discarded
                        // the take. The fresh recording starts first, then ONE
                        // toast names the app the dictation was made into and
                        // where to re-enable the keep.
                        startIfPermitted()
                        Toasts.show(
                            this,
                            getString(R.string.ime_leftover_discarded, targetApp)
                        )
                        return
                    }
                }
                startIfPermitted()
            }
            AutoStartPolicy.EntryAction.NONE -> Unit
        }
    }

    /**
     * #217/#375: the out-of-band wake-up for a released take. Since #375 this
     * is one healer wake-up like every other trigger — the released take is
     * one of the oldest-first candidates and the run yields to a live
     * dictation at every fragment boundary (#185), so the recovery of the
     * released journal starts at the cross-app moment and completes as soon
     * as the fresh take's own uploads are done. The `onFinished` slot is
     * deliberately NOT touched — it belongs to the visible screen (the
     * Workbench); a failed wake stays a recoverable leftover page. `open` for
     * the tests: the app singleton's coordinator would attempt REAL requests
     * from a unit-test JVM.
     */
    protected open fun kickRecovery(sessionId: String) {
        (application as PolishedRecognitionApp).wakeRecovery("ime-kick")
    }

    /**
     * Finalizes a [ImeStartDecision.Outcome.PROVISIONAL_FREEZE]: the bind saw
     * PAUSED on the same field with no rotation signal yet, but the mark may
     * simply be late (Oplus delivers the rebind ~150 ms before
     * `onConfigurationChanged`). After [PROVISIONAL_RESUME_DELAY_MS] a still
     * stale gate means a genuine return (hide/show, switch back); a fresh
     * gate confirms rotation (stay frozen). No-ops unless still PAUSED, so
     * user taps in the window (send/cancel/resume) always win; sequential
     * main-thread execution makes double-resume impossible.
     *
     * #192: the held action comes from [AutoStartPolicy] — the reason still
     * decides, so this delayed path can never become the "a pause resumes by
     * itself" leak it used to be.
     */
    private fun scheduleProvisionalResume(action: AutoStartPolicy.EntryAction) {
        pendingProvisional?.let { recTickHandler.removeCallbacks(it) }
        startGen++
        val gen = startGen
        val app = application as PolishedRecognitionApp
        val check = Runnable {
            if (gen != startGen) return@Runnable
            pendingProvisional = null
            val fresh = RotationGate.isFresh(app.imeConfigChangeMs, SystemClock.uptimeMillis())
            ImeLifecycleTrace.log(
                this, "resumeDecision",
                "state=${controller.state} gateFresh=$fresh action=$action"
            )
            if (fresh) return@Runnable
            if (controller.state != VoiceSessionController.State.PAUSED) return@Runnable
            if (!hasMicPermission()) return@Runnable
            if (action == AutoStartPolicy.EntryAction.NONE) return@Runnable
            runAutoStart(action)
        }
        pendingProvisional = check
        recTickHandler.postDelayed(check, PROVISIONAL_RESUME_DELAY_MS)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        // #374: the input view is going away — detach the IME host; the
        // pending messages stay in the shared queue and the next host that
        // attaches renders them again.
        toastHost?.detach()
        // Rotation (#83): the AudioRecord thread is view-independent and keeps
        // capturing — pausing here would punch a hole into the recording.
        // The app-scoped gate covers service recreation (#83 follow-up).
        val app = application as PolishedRecognitionApp
        val gateFresh = RotationGate.isFresh(app.imeConfigChangeMs, SystemClock.uptimeMillis())
        ImeLifecycleTrace.log(
            this, "onFinishInputView",
            "state=${controller.state} finishing=$finishingInput " +
                "inst=$configChangeInProgress gate=$gateFresh"
        )
        if (configChangeInProgress) return
        if (gateFresh) return
        // #192: a genuine dismissal — it pauses a live take with its reason
        // (see onKeyboardDismissed).
        onKeyboardDismissed()
    }

    /**
     * #308: the language field is the shared `AutoCompleteTextView` +
     * `LanguageDropdownAdapter` (the Workbench pattern) instead of a platform
     * `Spinner`: collapsed it is as wide as the selected entry (`wrap_content`,
     * 56-dp floor, ellipsis), opened the list is as wide as its widest option
     * and the filter rule is the #244 one. Same interaction contract as the
     * Workbench: non-focusable, clickable, `threshold = Int.MAX_VALUE`,
     * a tap opens the dropdown. The row layout `ime_spinner_dropdown_item.xml`
     * is theme-coloured (`?android:attr/textColorPrimary`, no own background —
     * the popup supplies it; #314) — the keyboard carries the app theme
     * (`R.style.Theme_PolishedRecognition_Plain` in `onCreate`), so the old
     * #44 fixed-row workaround is retired.
     */
    private fun setupLanguageSpinner() {
        val field = languageSpinner ?: return
        installLanguageAdapter(field)
        // pitfalls/ime-field.md: keep the field non-focusable (the XML says
        // so too; set in code as well because Robolectric's inflation drops
        // the attribute and a first tap must open the dropdown, not focus).
        field.isFocusable = false
        field.isFocusableInTouchMode = false
        field.threshold = Int.MAX_VALUE
        field.setOnClickListener { showLanguageDropDown(field) }
    }

    private fun installLanguageAdapter(field: AutoCompleteTextView) {
        field.setAdapter(
            LanguageDropdownAdapter(
                listSupplier = ::buildLanguageList,
                onSelect = { item ->
                    // #154: the selection writes the global target language;
                    // NONE_TARGET_LANGUAGE means "keep the source language".
                    settings.targetLanguage =
                        if (item == LanguageOptions.NONE_TARGET_LANGUAGE) null else item
                    field.setText(item, false)
                    field.dismissDropDown()
                },
                onDelete = null,
                itemLayoutRes = R.layout.ime_spinner_dropdown_item,
            )
        )
    }

    /**
     * #308: measurable per-option row width, overridable in tests. The
     * default measures the REAL IME dropdown row with its own paint and
     * padding plus the safety margin (shared with the Workbench,
     * [LanguageDropdownLayout]). A seam like `requestKeyboard`: Robolectric
     * reports the same text width for every string (`pitfalls/testing.md`).
     */
    internal var measureLanguageOptionWidth: (String) -> Int = { text ->
        LanguageDropdownLayout.measureItemWidthPx(
            this,
            text,
            itemLayoutRes = R.layout.ime_spinner_dropdown_item,
        )
    }

    /** #308: opens the language list sized to its widest current option. */
    private fun showLanguageDropDown(field: AutoCompleteTextView) {
        val options = (field.adapter as? LanguageDropdownAdapter)?.items().orEmpty()
        field.setDropDownWidth(
            LanguageDropdownLayout.dropDownWidthPx(field, options, measureLanguageOptionWidth)
        )
        field.showDropDown()
    }

    private fun refreshQuickSettings(callerPackage: String? = currentCallerPackage()) {
        languageSpinner?.let { field ->
            val adapter = field.adapter as? LanguageDropdownAdapter
            if (adapter == null) {
                installLanguageAdapter(field)
            } else {
                // A Settings detour may have added custom languages — the
                // displayed list is re-read from the supplier (#37).
                adapter.rebuild()
            }
            val current = settings.targetLanguage ?: LanguageOptions.NONE_TARGET_LANGUAGE
            // filter = false: seeding must not open the dropdown or filter it.
            field.setText(current, false)
        }
        // #168 (epic #166 D7): dictating into our own Workbench always runs
        // raw. #211: the disabled toggle shows the EFFECTIVE state of this
        // context — unchecked inside our own app, where no polish is ever
        // delivered — never the global preference, which a checked-but-
        // disabled box would claim for a take that stays raw.
        llmForcedOff = LlmTargetPolicy.forcesRaw(callerPackage, packageName)
        silenceLangListener = true
        llmCheckbox?.isChecked = !llmForcedOff && !settings.rawMode
        llmCheckbox?.isEnabled = !llmForcedOff
        llmCheckbox?.alpha = if (llmForcedOff) 0.4f else 1.0f
        silenceLangListener = false
        updateLanguageEnabled()
    }

    private fun buildLanguageList(): List<String> =
        LanguageOptions.buildLanguageList(settings.customLanguages)

    private fun updateLanguageEnabled() {
        // #154: the spinner is only usable when the LLM runs — without it there
        // is no translation/polish step the language could target.
        // #168: forced raw inside our own app disables it too.
        val disabled = llmForcedOff || llmCheckbox?.isChecked != true
        languageSpinner?.isEnabled = !disabled
        languageSpinner?.alpha = if (disabled) 0.4f else 1.0f
    }

    /**
     * Starts a take if the microphone is granted. `internal open` so the
     * entry/auto-start tests (#277) can count the request instead of
     * executing it — a live capture under Robolectric fills the shadow buffer
     * at CPU speed (`ImeCompletedHandoverTest`; `ImeAutoStartGateTest` covers
     * the real start).
     */
    internal open fun startIfPermitted() {
        // #165: an explicit start supersedes a parked auto-start.
        cancelPendingAutoStart()
        if (hasMicPermission()) {
            // Learn the dictation target when the dictation starts, not only on
            // insertion (#102 amendment): the currently active app must be the
            // top/pre-selected entry of the per-app dropdown while dictating,
            // e.g. when the Workbench opens mid-session (#282).
            currentCallerPackage()?.let { settings.recordKnownApp(it) }
            startMicForeground()
            controller.start { handleEvent(it) }
            scheduleMicGuard()
            // #375: recording start is a healer wake-up (same process, direct
            // call) — a no-op while a run is active or the pacing blocks.
            (application as PolishedRecognitionApp).wakeRecovery("ime-record")
        } else {
            startActivity(PermissionTrampolineActivity.microphone(this))
        }
    }

    /**
     * #165 layer 2: verify shortly after a capture began that the platform is
     * really delivering audio (see [MicAccessPolicy]). A blocked microphone —
     * a denied while-in-use grant on a ROM with different timing, the privacy
     * toggle, a revoked app-op — aborts the take instead of uploading a
     * noise-only session that transcribes to "".
     */
    private fun scheduleMicGuard() {
        if (micGuardPending) return
        micGuardPending = true
        recTickHandler.removeCallbacks(micGuard)
        recTickHandler.postDelayed(micGuard, MicAccessPolicy.CHECK_DELAY_MS)
    }

    private fun checkMicAccess() {
        micGuardPending = false
        if (controller.state != VoiceSessionController.State.RECORDING) return
        // minSdk 29: `checkOpNoThrow` is the public replacement for the
        // deprecated `unsafeCheckOpNoThrow` (deprecated in API 29).
        val mode = runCatching {
            getSystemService(AppOpsManager::class.java)
                .checkOpNoThrow(
                    AppOpsManager.OPSTR_RECORD_AUDIO, Process.myUid(), packageName
                )
        }.getOrNull() ?: return
        val silenced = runCatching { controller.isCaptureSilenced() }.getOrDefault(false)
        val capturing = runCatching { controller.isCaptureRunning() }.getOrDefault(true)
        val blocked = MicAccessPolicy.isBlocked(mode, silenced, capturing)
        ImeLifecycleTrace.log(
            this, "micGuard",
            "mode=$mode silenced=$silenced capturing=$capturing blocked=$blocked " +
                "drawn=$windowDrawn"
        )
        if (!blocked) return
        controller.cancel()
        Toasts.show(this, getString(R.string.ime_mic_blocked))
    }

    /** Module-visible since #118 Phase C: the tests drive the coalescing through it. */
    internal fun handleEvent(event: VoiceSessionController.Event) {
        when (event) {
            is VoiceSessionController.Event.StateChanged -> {
                // #353: a cancelled request can drop the explicit
                // LadderStepEnded, so the idle transition clears the active
                // step text too (AFK decision 10).
                if (event.state == VoiceSessionController.State.IDLE) activeStepText = null
                applyUiState()
                // #353: even when the UiSignature suppressed the repaint
                // above, the stage line must follow the cleared step text.
                renderStage()
                when (event.state) {
                    VoiceSessionController.State.RECORDING -> {
                        startMicForeground()
                        // #287: the Workbench no longer resumes a take from
                        // inside our own Raw field, so no hand-over starts a
                        // capture without an IME bind any more. The guard
                        // stays as the safety net for every RECORDING
                        // transition that did not come through
                        // startIfPermitted()/runAutoStart(RESUME) — today that
                        // is the ▶ button's resume(). Idempotent via
                        // `micGuardPending`; the existing calls stay, so no
                        // double work.
                        scheduleMicGuard()
                    }
                    VoiceSessionController.State.PROCESSING ->
                        updateNotification(getString(R.string.processing_notification))
                    VoiceSessionController.State.PAUSED ->
                        // #230 (stiller Park): a parked take holds NO foreground
                        // service — the status bar goes silent, always, even
                        // while the keyboard is visible. This deliberately
                        // deviates from #83 (the FGS used to guard the parked
                        // take against the Oplus reaper): without the FGS the
                        // process may be reaped mid-pause — the synchronous
                        // snapshot in pause(), the fragment journal and
                        // restore() are the whole contract now.
                        stopMicForeground()
                    VoiceSessionController.State.IDLE -> stopMicForeground()
                }
            }
            is VoiceSessionController.Event.DisplayChanged -> handleDisplayChanged(event)
            is VoiceSessionController.Event.StageChanged -> {
                statusText = when (val stage = event.stage) {
                    is TranscriptionPipeline.TranscriptionStage.CompressingAudio ->
                        getString(R.string.ime_stage_compressing)
                    is TranscriptionPipeline.TranscriptionStage.RequestingStt ->
                        getString(R.string.ime_stage_stt)
                    // #116: the audio length of the fragment going out now.
                    is TranscriptionPipeline.TranscriptionStage.RequestingSttFragment ->
                        getString(R.string.ime_stage_stt_seconds, stage.audioSeconds)
                    is TranscriptionPipeline.TranscriptionStage.RequestingLlm ->
                        resources.getQuantityString(
                            R.plurals.ime_stage_llm_words,
                            stage.wordCount,
                            stage.wordCount
                        )
                }
                // #353: the next stage change ends an active ladder step too.
                activeStepText = null
                renderStage()
            }
            is VoiceSessionController.Event.LadderStep -> {
                // #353: ignore a late step of a cancelled request while the
                // controller is idle — it must not re-show the step line in
                // the idle bar (N2).
                if (controller.state != VoiceSessionController.State.IDLE) {
                    // #353: the format rung (format differs) or the prompt rung.
                    val step = event.step
                    activeStepText =
                        if (step.to.responseFormat != step.from.responseFormat) {
                            getString(R.string.ime_stage_switching_format)
                        } else {
                            getString(R.string.ime_stage_retrying_no_prompt)
                        }
                    renderStage()
                }
            }
            is VoiceSessionController.Event.LadderStepEnded -> {
                activeStepText = null
                renderStage()
            }
            is VoiceSessionController.Event.CancelledWithTranscripts -> {
                // #113 salvage: the cancel destroyed a session whose fragments
                // were already transcribed — copy the joined text to the
                // clipboard so the dictation is recoverable. Never inject
                // into the (possibly changed) editor field.
                runCatching {
                    val clipboard = getSystemService(ClipboardManager::class.java)
                    clipboard.setPrimaryClip(
                        ClipData.newPlainText(
                            getString(R.string.cancelled_dictation_clip),
                            event.text
                        )
                    )
                }
                Toasts.show(
                    this,
                    resources.getQuantityString(
                        R.plurals.cancelled_dictation_saved,
                        event.text.length,
                        event.text.length
                    )
                )
            }
            is VoiceSessionController.Event.Completed -> {
                val result = event.result
                val text = result.getOrNull()
                if (text != null) {
                    handleCompletedSuccess(text, event)
                } else {
                    showToast(failureText(result.exceptionOrNull()))
                    // #246: a dictation blocked by the local-network gate
                    // opens the SYSTEM dialog instead of leaving the user with
                    // a Toast only (the service may not ask itself).
                    requestLocalNetworkPermission(
                        (result.exceptionOrNull() as? SttRequestRunner.SttRequestException)?.failure
                    )
                }
                applyUiState()
            }
        }
    }

    /**
     * #183/#333: the failure Toast text — a SHORT, visible error-class label
     * (CONVENTIONS: the user must see WHAT broke, not only that something
     * failed), never the technical detail. #333 (owner Q6): Android 12+ caps
     * text toasts at two lines, so the technical `error.message` goes to the
     * log only; the label stays within the short budget (ToastTextPolicyTest).
     */
    internal fun failureText(error: Throwable?): String {
        val detail = error?.message
        val ex = error as? SttRequestRunner.SttRequestException
        val failure = ex?.failure
        if (error != null) {
            Log.w(TAG, "transcription failed (class=$failure): ${detail ?: "(no message)"}", error)
        }
        val base = SttFailureText.resFor(failure)?.let { getString(it) }
            ?: getString(R.string.ime_error)
        // #353: a TERMINAL failure at the ladder's bottom rung adds the hint
        // on a second line (AFK decision 5); every other failure stays one line.
        val hint = SttFailureText.bottomRungHint(failure, ex?.atBottomRung == true)
            ?: return base
        return base + "\n" + getString(hint)
    }

    /**
     * #277: a successful send inserts the text once and then CLOSES the voice
     * keyboard (`requestHideSelf(0)`) — it gets out of the way instead of
     * staying on screen. Only hiding, never switching: the default IME is
     * untouched (#155), so the next field tap opens Polished again and starts
     * recording right away — or continues a begun (paused) take of the same
     * app ([AutoStartPolicy], owner decision F6 in #277). Leaving the voice
     * keyboard for good stays the X's job (#155, contract in #175).
     *
     * This supersedes #174 (Send used to leave the keyboard untouched) and
     * removes the #177 post-send park with it: there is no parked bar any
     * more, because there is no keyboard on screen to show one.
     *
     * The controller has already stopped the recording when this runs and
     * emits `Completed` before `IDLE`, so this only ever fires on a finished,
     * successfully inserted session.
     *
     * #186: a RESCUED delivery ([VoiceSessionController.Event.Completed.partial])
     * is not a clean success — it inserts the recovered text only when there is
     * any and always shows [rescueText], so an empty rescue can never look like
     * a silent success.
     *
     * #231 (Vertrag C): ONE delivery path — Send inserts through
     * [insertResultText] and nothing else ever writes the field. A field the
     * binding cannot reach (#207) is not silently dropped: the result is HELD
     * ([holdUnreadableDelivery]) and delivered or salvaged at the next
     * readable moment. The composing preview's classification (#205/#207
     * stream outcomes) is removed — this one commit is the field's whole
     * contract with a take.
     *
     * #277: the hide has two exceptions, both about a message the user must
     * read. A HELD result (#207, the field was unreadable) and a RESCUE
     * (#186, partial or empty) keep the keyboard up. Since #333 the message
     * is an Android system toast and would survive a hide — the #277
     * condition stays deliberately unchanged (no behaviour change in #333;
     * a later simplification is a separate follow-up).
     */
    internal fun handleCompletedSuccess(
        text: String,
        event: VoiceSessionController.Event.Completed
    ) {
        logInsertion(text, event)
        val partial = event.partial
        // #186: an empty rescue inserts (and holds) nothing — its Toast below
        // explains where the audio waits.
        val insertable = partial == null || text.isNotBlank()
        // #277: did the text really reach the field? Only that case closes the
        // keyboard — a held delivery (unreadable field) has not delivered
        // anything yet.
        var inserted = false
        if (insertable && !fieldReadable()) {
            // #207: no connection — `commitWithSpacing` would silently no-op,
            // exactly the device drop (two sends HELD their result
            // `outcome=UNREADABLE` and the resume tap cleared them with
            // nothing delivered anywhere). HOLD the result instead: delivered
            // into the origin field at the next readable moment, or salvaged
            // to the clipboard. Never silently discarded.
            holdUnreadableDelivery(text)
        } else if (insertable) {
            insertResultText(text)
            inserted = true
        }
        // #375: a CLEAN live delivery (`partial == null`) wakes the healer —
        // regardless of `inserted`: a held delivery (`inserted == false`) still
        // counts because STT and polish succeeded and only the field was
        // unreachable. A rescue (partial != null) wakes nothing.
        if (partial == null) {
            (application as PolishedRecognitionApp).wakeRecovery("ime-delivered")
        }
        val messages = mutableListOf<String>()
        // #186: a raw-mode rescue is not a clean success — a fragment is
        // missing. Insert what was recovered (an EMPTY rescue inserts nothing
        // at all), always say why plus where the rest is. ONE Toast.
        if (partial != null) messages += rescueText(partial)
        // #246: a LAN-blocked dictation often arrives as a RESCUE (raw mode
        // keeps the empty partial), so the failure class travels on the
        // partial — the system dialog must start from this path too. The
        // plain failure path above covers the non-rescue shape.
        requestLocalNetworkPermission(partial?.failure)
        if (messages.isNotEmpty()) {
            Toasts.show(this, messages.joinToString("\n"))
        }
        // Re-learn on successful insertion (#100): the session already
        // recorded the target at start (#102 amendment); this captures
        // the actual insertion target and is absorbed by the throttle.
        currentCallerPackage()?.let { settings.recordKnownApp(it) }
        // #277: a clean send has nothing left to do on screen — close the
        // keyboard. `cancelPendingAutoStart` stays: an armed #165 auto-start
        // must not fire into the hidden window. The exceptions (held result,
        // rescue message) keep the keyboard up — unchanged by #333 even though
        // system toasts now survive a hide (Tracked as a possible follow-up).
        cancelPendingAutoStart()
        if (inserted && messages.isEmpty()) {
            ImeLifecycleTrace.log(
                this, "postSend",
                "hide chars=${text.length} partial=${partial != null}"
            )
            requestHideSelf(0)
        } else {
            ImeLifecycleTrace.log(
                this, "postSend",
                "keep inserted=$inserted messages=${messages.size}"
            )
        }
    }

    /**
     * #205/#231: the editor seam. Overridable so the tests can drive a
     * recording port instead of an `InputConnection` shadow — the transcript
     * tests pin through it that nothing writes the composing region any more
     * (Send is the only commit).
     */
    internal open fun editorPort(): EditorPort? = EditorPort.of(currentInputConnection)

    /**
     * #207: can the CURRENT binding receive a delivery? Overridable so the
     * held-delivery tests decide readability without an `InputConnection`
     * shadow (a Robolectric service never goes through `doStartInput`).
     *
     * #290 (B1): a digit-only field is NOT readable for delivery — its
     * `NumberKeyListener` filters letters out of `commitText`, so inserting
     * would be a silent loss. Both callers therefore inherit their existing
     * contracts unchanged: Send HOLDS the result (`holdUnreadableDelivery`,
     * no `requestHideSelf`) and `attemptHeldDelivery` gets `readable = false`
     * ⇒ [HeldDeliveryPolicy] `KEEP`.
     */
    internal open fun fieldReadable(): Boolean = editorConnected() && fieldAcceptsDictation

    /**
     * #207/#290: is an [InputConnection] bound? Separate seam so the
     * #290 delivery tests can pin the digit-field rule through the DEFAULT
     * [fieldReadable] (not an override that bypasses it); the existing
     * held-delivery suites keep overriding `fieldReadable` directly.
     */
    internal open fun editorConnected(): Boolean = currentInputConnection != null

    /**
     * #207: an UNREADABLE send's result is HELD, not dropped (the device
     * defect: two sends HELD their result `outcome=UNREADABLE`, the resume
     * taps cleared them and no text ever arrived anywhere). The origin field
     * is the one the Send press recorded (#118); without one,
     * [HeldDeliveryPolicy] later reads "foreign field" → clipboard, never a
     * blind insertion (#192). A second hold supersedes the first — the older
     * result is salvaged NOW so the two can never arrive out of order. One
     * Toast says the text is waiting; the trace line makes the hold
     * diagnosable.
     */
    private fun holdUnreadableDelivery(text: String) {
        if (heldDelivery != null) salvageHeldDelivery("superseded")
        heldDelivery = text
        heldOrigin = (application as PolishedRecognitionApp).imeSessionField ?: boundField
        ImeLifecycleTrace.log(this, "heldDelivery", "held chars=${text.length}")
        showToast(getString(R.string.ime_delivery_pending))
    }

    /**
     * #207: delivers or salvages the held result at a readable moment. Only
     * an IDLE controller may receive it — a live or paused take owns the
     * field now, and a field the user has since repurposed is not auto-
     * written (#192): the hold waits for an IDLE bind of the ORIGIN field,
     * everything else goes to the clipboard with a toast naming where the
     * text is. Never silently discarded.
     */
    private fun attemptHeldDelivery(trigger: String) {
        val text = heldDelivery ?: return
        if (controller.state != VoiceSessionController.State.IDLE) {
            ImeLifecycleTrace.log(
                this, "heldDelivery", "keep trigger=$trigger state=${controller.state}"
            )
            return
        }
        val current = boundField
        val readable = fieldReadable() && current != null
        when (HeldDeliveryPolicy.decide(heldOrigin, current, readable)) {
            HeldDeliveryPolicy.Action.KEEP ->
                ImeLifecycleTrace.log(
                    this, "heldDelivery", "keep trigger=$trigger state=${controller.state}"
                )
            HeldDeliveryPolicy.Action.DELIVER -> {
                heldDelivery = null
                heldOrigin = null
                insertResultText(text)
                ImeLifecycleTrace.log(
                    this, "heldDelivery", "delivered trigger=$trigger chars=${text.length}"
                )
            }
            HeldDeliveryPolicy.Action.SALVAGE -> salvageHeldDelivery(trigger)
        }
    }

    /**
     * #207: the clipboard fallback — the result never reached a field (or
     * reached the wrong one), so the user is TOLD where the text is now.
     */
    private fun salvageHeldDelivery(reason: String) {
        val text = heldDelivery ?: return
        heldDelivery = null
        heldOrigin = null
        copyToClipboard(text)
        showToast(getString(R.string.ime_delivery_salvaged))
        ImeLifecycleTrace.log(
            this, "heldDelivery", "salvaged reason=$reason chars=${text.length}"
        )
    }

    /**
     * #229/#231: one display tick per finished fragment — the Mitschrift's
     * input. The tick only paints the bar; it never touches the field.
     */
    private fun handleDisplayChanged(event: VoiceSessionController.Event.DisplayChanged) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            recTickHandler.post { handleDisplayChanged(event) }
            return
        }
        // The content write runs on EVERY tick, bypassing the #118 render
        // throttle (like recTick); the <pending> markers stay visible.
        updateTranscript(event.text)
    }

    /**
     * #229: the transcript's content write — bypasses the render throttle on
     * purpose (the user watches the text grow). Only a live take of THIS
     * keyboard fills it: no transcript outside RECORDING/PAUSED (a draining
     * PROCESSING tail must not repopulate the hidden view) and never for a
     * shared session — both ride the session-start gate `transcriptEnabled`
     * (#231: the standalone gate; the composing preview it once shared the
     * session-start seam with is removed).
     */
    private fun updateTranscript(text: String) {
        val view = transcriptView ?: return
        val state = controller.state
        if (state != VoiceSessionController.State.RECORDING &&
            state != VoiceSessionController.State.PAUSED
        ) return
        if (!controller.transcriptEnabled) return
        view.text = text
    }

    /**
     * #232: the growth cap — the preview may take up to HALF of the screen
     * space that remains after the fixed bar rows; beyond that it scrolls.
     * The fixed rows are MEASURED on demand (their heights are intrinsic —
     * the config row and the 72dp action row), so the cap is correct on the
     * very first visibility flip: no completed layout pass of the bar is
     * needed (first show, restore and rotation all re-arm through
     * [applyUiState]). A rotation recreates the input view, so the fresh
     * scroller recomputes with its own display metrics.
     */
    private fun applyTranscriptMaxHeight() {
        val root = rootView ?: return
        val widthSpec = View.MeasureSpec.makeMeasureSpec(
            (resources.displayMetrics.widthPixels -
                root.paddingLeft - root.paddingRight).coerceAtLeast(1),
            View.MeasureSpec.EXACTLY
        )
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        val top = rowTop
        var fixedHeight = 0
        if (top != null) {
            // #308: portrait has two fixed rows (top + buttons); landscape
            // has ONE row (`ime_row_top` carries all nine controls,
            // `ime_row_buttons` is absent). A missing buttons row is the
            // single-row structure, not an abort — measuring it twice must
            // never double the cap.
            val buttons = rowButtons?.takeIf { it !== top }
            top.measure(widthSpec, heightSpec)
            fixedHeight += top.measuredHeight
            if (buttons != null) {
                buttons.measure(widthSpec, heightSpec)
                fixedHeight += buttons.measuredHeight
            }
        }
        val fixedRowsPx = root.paddingTop + root.paddingBottom + fixedHeight
        val displayHeight = resources.displayMetrics.heightPixels
        // #374: the bubble column is measured on demand and counted as a
        // fixed row, so the transcript cap stays correct while bubbles are
        // shown. N5: the column itself is capped at half of the remaining
        // space (it scrolls beyond that instead of pushing the button row out).
        var bubbleHeightPx = 0
        toastHost?.scroll?.takeIf { it.isVisible }?.let { bubbles ->
            bubbles.maxHeightPx = ImeTranscriptHeightPolicy
                .maxHeight(displayHeight, fixedRowsPx)
                .coerceAtLeast(1)
            bubbles.measure(widthSpec, heightSpec)
            bubbleHeightPx = bubbles.measuredHeight
        }
        if (top == null) return
        val scroll = transcriptScroll ?: return
        scroll.maxHeightPx = ImeTranscriptHeightPolicy.maxHeight(
            displayHeight, fixedRowsPx + bubbleHeightPx
        )
    }

    private fun copyToClipboard(text: String) {
        if (text.isBlank()) return
        runCatching {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(
                ClipData.newPlainText(getString(R.string.live_preview_clip), text)
            )
        }
    }

    private fun showToast(text: String) {
        if (text.isBlank()) return
        Toasts.show(this, text)
    }

    /**
     * #186/#333: the ONE Toast a rescued delivery shows — the KEY line first
     * (where the audio waits, short: `ime_rescue_saved`), then the short
     * error-class label (when there is one). Never a second, generic failure
     * Toast: the text WAS saved, just not completely transcribed. The
     * technical `partial.message` is persisted/logged elsewhere and does not
     * go into the toast (Android 12+ truncates beyond two lines — owner Q6).
     */
    internal fun rescueText(partial: VoiceSessionController.Event.PartialInfo): String {
        val parts = mutableListOf<String>()
        parts += getString(R.string.ime_rescue_saved)
        SttFailureText.resFor(partial.failure)?.let { parts += getString(it) }
        partial.message?.takeIf { it.isNotBlank() }?.let {
            Log.w(TAG, "rescued delivery (class=${partial.failure}): $it")
        }
        return parts.joinToString("\n")
    }

    /**
     * The single insertion point of a finished dictation (#116 option C: one
     * commit of the finished — already polished — text, never an incremental
     * one). Overridable so the #174 regression test can assert the insertion
     * without an `InputConnection`.
     */
    internal open fun insertResultText(text: String) = commitWithSpacing(text)

    /**
     * Deletes the last word before the cursor from the editor (#90):
     * trailing whitespace plus the preceding whitespace-delimited token
     * ([DeleteWordPolicy]). Independent of the recording session, so the
     * button stays enabled in every state.
     */
    private fun deleteLastWord() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(DELETE_WORD_LOOKBACK, 0) ?: return
        val n = DeleteWordPolicy.charsToDelete(before)
        if (n > 0) ic.deleteSurroundingText(n, 0)
    }

    /**
     * Clears the entire editor field (#90, long-press on the delete-word
     * button). Select-all + empty commit inside a batch edit; falls back
     * to a wide surrounding-text delete when the editor exposes no
     * extracted text (e.g. password fields).
     */
    private fun clearEditorField() {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        try {
            val len = ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.length
            if (len != null && len > 0) {
                ic.setSelection(0, len)
                ic.commitText("", 1)
            } else if (len == null) {
                ic.deleteSurroundingText(CLEAR_FIELD_FALLBACK, CLEAR_FIELD_FALLBACK)
            }
        } finally {
            ic.endBatchEdit()
        }
    }

    /**
     * Package of the app being dictated into (#100): the freshly focused
     * field's package when available, else the package cached at bind time.
     */
    private fun currentCallerPackage(): String? =
        currentInputEditorInfo?.packageName ?: editorPackage

    /**
     * Commits [text] padded with surrounding spaces as needed (#66): a leading
     * space when the cursor sits at field start or after non-whitespace, a
     * trailing space when nothing whitespace follows. A null side from
     * getTextBefore/AfterCursor (unsupported by some apps) counts as
     * "no whitespace present" so the space is still added.
     */
    private fun commitWithSpacing(text: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(1, 0)
        val after = ic.getTextAfterCursor(1, 0)
        ic.commitText(InsertionSpacingPolicy.apply(text, before, after), 1)
    }

    /**
     * #118 Phase A insertion breadcrumb: records the single editor-insertion
     * site so a "partial text appeared" repro is conclusive. Captures the
     * delivery reason (live / `pendingResult` re-delivery / raw-mode rescue),
     * the field at send vs at insertion (a changed field after rotation is
     * the prime suspect), the controller state, and whether an
     * `InputConnection` was available. Correlate by timestamp with
     * `ime-lifecycle.log`. Best-effort: logging must never break insertion.
     */
    private fun logInsertion(
        text: String,
        event: VoiceSessionController.Event.Completed
    ) {
        try {
            val app = application as PolishedRecognitionApp
            val origin = app.imeSessionField
            val current = currentFieldId()
            val reason = InsertionTrace.reason(
                redelivered = event.redelivered,
                partial = event.partial != null
            ).name
            app.jsonLogger.log(
                "insertion",
                com.google.gson.Gson().toJson(
                    mapOf(
                        "surface" to "ime",
                        "reason" to reason,
                        "length" to text.length,
                        "failedIndex" to event.partial?.failedIndex,
                        "chunkCount" to event.partial?.chunkCount,
                        "state" to controller.state.name,
                        "originPkg" to origin?.packageName,
                        "originField" to origin?.fieldId,
                        "currentPkg" to current?.packageName,
                        "currentField" to current?.fieldId,
                        "sameField" to (origin != null && current != null &&
                            RotationGate.isSameField(origin, current)),
                        "hasConnection" to (currentInputConnection != null)
                    )
                )
            )
        } catch (_: Throwable) {
        }
    }

    /** The focused field identity, or null when the editor info is absent (#118). */
    private fun currentFieldId(): RotationGate.FieldId? =
        currentInputEditorInfo?.let { RotationGate.FieldId(it.packageName, it.fieldId) }
            ?: boundField

    /**
     * #287: the bound editor IS the Workbench's Raw field (`workbench_raw`), so
     * the hand-over would move the take to where it already is.
     * `EditorInfo.fieldId` is the platform default `View.getId()` of the edited
     * view (EditorInfo javadoc), so the Raw field reports `R.id.workbench_raw`;
     * an id-less field (`fieldId == 0`) is never treated as our own field — an
     * unattributable tap keeps today's behaviour.
     */
    private fun isOwnWorkbenchField(): Boolean {
        val field = currentFieldId() ?: return false
        return field.packageName == packageName && field.fieldId == R.id.workbench_raw
    }

    /**
     * #118 Phase C: a recreated input view must paint once, whatever the last
     * instance rendered — the equality check below is per view.
     */
    private fun invalidateUiRender() {
        uiSignature = null
    }

    /** #118 Phase C: open a fresh measurement interval (see [RebindChurn.churnLine]). */
    private fun resetChurnCounters() {
        renders = 0
        foregroundAssertions = 0
        notificationPosts = 0
        breathStarts = 0
    }

    /**
     * #353: paints the stage line from the last stage text and the active
     * ladder step — the step replaces the status while it runs, and the
     * visibility rule also lifts the PROCESSING-only line while a step is
     * active (AFK decision 1).
     */
    private fun renderStage() {
        stageText?.text = activeStepText ?: statusText
        stageText?.visibility =
            if (controller.state == VoiceSessionController.State.PROCESSING || activeStepText != null) {
                View.VISIBLE
            } else {
                View.GONE
            }
    }

    private fun applyUiState() {
        val ms = sendButton ?: return
        val pr = pauseResumeButton ?: return
        val sw = switchButton ?: return
        val dw = deleteWordButton ?: return
        val fb = flushButton ?: return
        val wb = workbenchButton ?: return
        val s = controller.state
        // #118 Phase C: everything below is a pure function of these two
        // inputs, so an identical signature would repaint identical pixels —
        // which is exactly what the rebind storm used to do every cycle.
        val signature = RebindChurn.UiSignature(s, llmForcedOff)
        if (!RebindChurn.render(uiSignature, signature)) return
        uiSignature = signature
        renders++
        setFlashing(
            s == VoiceSessionController.State.RECORDING ||
                s == VoiceSessionController.State.PROCESSING
        )
        // Delete-word edits the editor, not the session — always enabled (#90).
        dw.isEnabled = true
        when (s) {
            VoiceSessionController.State.IDLE -> {
                ms.setImageResource(R.drawable.ic_send)
                ms.contentDescription = getString(R.string.ime_send_desc)
                // #192: with nothing buffered there is exactly ONE bar, and it
                // is the empty look. Owner's call: "fresh idle should advance
                // to a parked at 00:00". So the plane is always disabled here
                // (nothing to send), the new-take button always starts a take,
                // and the timer always reads 0:00 — no state in which a
                // control is live without an effect, and no second no-take
                // look.
                ms.isEnabled = false
                // #334: IDLE draws the same indicator as PAUSED (calm 30 %
                // disc in the opaque ring); the old resume glyph is gone.
                pr.setImageDrawable(pauseIndicator)
                pr.contentDescription = getString(R.string.ime_new_take_desc)
                pr.isEnabled = true
                sw.isEnabled = true
                fb.isEnabled = false
                wb.isEnabled = true
                setQuickSettingsEnabled(true)
                setQuickSettingsVisible(true)
            }
            VoiceSessionController.State.RECORDING -> {
                ms.setImageResource(R.drawable.ic_send)
                ms.contentDescription = getString(R.string.ime_send_desc)
                ms.isEnabled = true
                // #304: RECORDING shows the custom ring + pulsing red inner
                // disc instead of the static pause bars.
                pr.setImageDrawable(pauseIndicator)
                pr.contentDescription = getString(R.string.ime_pause_desc)
                pr.isEnabled = true
                sw.isEnabled = true
                fb.isEnabled = true
                wb.isEnabled = true
                setQuickSettingsEnabled(true)
                setQuickSettingsVisible(true)
            }
            VoiceSessionController.State.PAUSED -> {
                ms.setImageResource(R.drawable.ic_send)
                ms.contentDescription = getString(R.string.ime_send_desc)
                ms.isEnabled = true
                // #304: PAUSED shows the same ring with a calm foreground disc.
                pr.setImageDrawable(pauseIndicator)
                pr.contentDescription = getString(R.string.ime_resume_desc)
                pr.isEnabled = true
                sw.isEnabled = true
                fb.isEnabled = true
                wb.isEnabled = true
                setQuickSettingsEnabled(true)
                setQuickSettingsVisible(true)
            }
            VoiceSessionController.State.PROCESSING -> {
                ms.setImageResource(R.drawable.ic_send)
                ms.contentDescription = getString(R.string.ime_send_desc)
                ms.isEnabled = false
                // #304 owner follow-up: PROCESSING keeps the ring indicator
                // and pulses the foreground disc at half opacity.
                pr.setImageDrawable(pauseIndicator)
                pr.contentDescription = getString(R.string.ime_pause_desc)
                pr.isEnabled = false
                sw.isEnabled = false
                fb.isEnabled = false
                wb.isEnabled = false
                setQuickSettingsEnabled(false)
                setQuickSettingsVisible(false)
            }
        }
        // #304: keep the pause indicator configured for every state change
        // (including a restored PAUSED take, where setFlashing(false) early-
        // returns without painting).
        applyAlpha()
        // #201/#204 (owner): a bar with nothing buffered looks like a plain
        // PAUSE at 0:00 — the timer is the only text. The stage line belongs
        // to PROCESSING and, since #353, to a running ladder step (its handlers
        // call [renderStage]); no sentence explains the new-take button, whose
        // content description already says "New take".
        renderStage()
        // #229: the transcript's VISIBILITY is bar state (a pure function of
        // the session state + the session gate, so the #118 signature scheme
        // covers it). Hidden also CLEARS the content, so a fresh take never
        // shows the previous take's text. (The gate is the session-start
        // flag `transcriptEnabled`.)
        val transcriptVisible = (s == VoiceSessionController.State.RECORDING ||
            s == VoiceSessionController.State.PAUSED) &&
            controller.transcriptEnabled
        if (!transcriptVisible) transcriptView?.text = ""
        val transcriptViewVisibility =
            if (transcriptVisible) View.VISIBLE else View.GONE
        // #232: the visibility is bar state for BOTH the scroller and its
        // text child; becoming visible re-arms the growth cap and scrolls to
        // the newest end (a restored paused take shows the freshest tail).
        transcriptScroll?.visibility = transcriptViewVisibility
        transcriptView?.visibility = transcriptViewVisibility
        if (transcriptVisible) applyTranscriptMaxHeight()
        updateRecTimer(s)
        updateLanguageEnabled()
    }

    /**
     * Time counter (#71, #90): ticking plain "m:ss" during RECORDING (active
     * mic time only, pauses excluded via
     * [VoiceSessionController.recordedDurationMs]) — no REC prefix, the
     * pulse signals the state — frozen "m:ss" while PAUSED, hidden otherwise.
     */
    private fun updateRecTimer(s: VoiceSessionController.State) {
        when (s) {
            VoiceSessionController.State.RECORDING -> {
                recTimer?.text = RecTimeFormatter.recording(controller.recordedDurationMs())
                recTimer?.visibility = View.VISIBLE
                recTickHandler.removeCallbacks(recTick)
                recTickHandler.postDelayed(recTick, REC_TICK_MS)
            }
            VoiceSessionController.State.PAUSED -> {
                recTickHandler.removeCallbacks(recTick)
                recTimer?.text = RecTimeFormatter.paused(controller.recordedDurationMs())
                recTimer?.visibility = View.VISIBLE
            }
            // #192: the no-take bar reads 0:00 (owner's wording: "a parked at
            // 00:00") — one look for "nothing buffered" instead of a hidden
            // timer.
            VoiceSessionController.State.IDLE -> {
                recTickHandler.removeCallbacks(recTick)
                recTimer?.text = RecTimeFormatter.paused(0L)
                recTimer?.visibility = View.VISIBLE
            }
            else -> {
                recTickHandler.removeCallbacks(recTick)
                recTimer?.visibility = View.GONE
            }
        }
    }

    // #194: this touch listener always returns false and only cancels the
    // hint Toast — the click itself is an OnClickListener on the button, so
    // performClick accessibility is untouched.
    @SuppressLint("ClickableViewAccessibility")
    private fun attachPressHint(button: ImageButton?, hintRes: Int) {
        button?.setOnLongClickListener {
            showHintToast(getString(hintRes))
            // Consumed: a long-press shows help and must not also tap.
            true
        }
        // Dismiss the hint the moment the finger lifts so it is visible
        // only while pressed (#88). This listener returns false and never
        // alters the IME layout, so single taps work exactly as before —
        // the previous stage-line approach shifted the bar mid-tap and
        // broke them.
        button?.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP ||
                event.action == MotionEvent.ACTION_CANCEL
            ) {
                Toasts.dismissHint()
            }
            false
        }
    }

    /**
     * Single reused hint Toast (#88): creating a new Toast per long-press
     * churns show/cancel through the notification manager and stops
     * appearing after a few consecutive presses — one instance with
     * setText() does not. Since #207 the reuse mechanics live in
     * [Toasts.hint]; this IME keeps only the offset (the bar's geometry).
     */
    private fun showHintToast(text: String) {
        Toasts.hint(this, text, hintYOffsetPx())
    }

    private fun hintYOffsetPx(): Int =
        (120 * resources.displayMetrics.density).toInt()

    private fun setFlashing(active: Boolean) {
        // #118 Phase C: an unchanged breath state must not touch the animator
        // at all — `startBreathing()` cancel+recreates it, resetting the
        // visible phase on every rebind cycle.
        if (!RebindChurn.startBreath(flashing, active)) return
        flashing = active
        if (active) {
            breathAlpha = BREATH_CEIL
            startBreathing()
            // #304/#232: paint the first frame immediately — the indicator's
            // state colour must not wait for the animator's first update.
            applyAlpha()
        } else {
            breathAnimator?.cancel()
            breathAnimator = null
            applyAlpha()
        }
    }

    private fun startBreathing() {
        breathAnimator?.cancel()
        // Volume-independent sine blink (#87): one full BREATH_FLOOR↔
        // BREATH_CEIL round trip per cycle. A linear phase animator driving
        // sin() eases in/out at the extrema naturally — no keyframes, no
        // dwell, no mic coupling. OWNER DESIGN DECISION (#232, 2026-12-01;
        // scope reduced to the pause indicator's inner disc by #304): the
        // blink lives in the ALPHA ONLY — the colour stays static while the
        // inner disc fades in and out.
        breathAnimator = ValueAnimator.ofFloat(0f, (2f * kotlin.math.PI).toFloat()).apply {
            duration = BREATH_CYCLE_MS
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = LinearInterpolator()
            addUpdateListener {
                breathAlpha = PulseAlphaPolicy.blinkAlpha(
                    it.animatedValue as Float, BREATH_FLOOR, BREATH_CEIL
                )
                applyAlpha()
            }
            start()
        }
        breathStarts++
    }

    /**
     * The pulse paint (#304, reduced from #232): the WHOLE bar stays neutral
     * and calm in every state — config row, action icons, timer, stage and
     * transcript wear the foreground/text colours, full opacity, never red.
     *
     * ONLY the inner disc of the pause indicator ([PauseIndicatorDrawable])
     * carries the state colour — `recording_pulse_red` in RECORDING, the
     * theme's `colorForeground` at 30 % in IDLE/PAUSED (#334: the #333 line
     * role, [PulseAlphaPolicy.CALM]), the foreground colour pulsing at half
     * opacity in PROCESSING — and the #232 alpha breath (0.3↔1.0 sine #87,
     * alpha ONLY, no colour wave). The ring stays static in the full
     * foreground colour (opaque since #308). The calm states pin the inner
     * alpha to [PulseAlphaPolicy.CALM] so a pause mid-trough cannot freeze
     * the disc dim (#77). The button's XML tint stays for the PROCESSING
     * glyph / fallback; the custom drawable ignores it (B1).
     */
    internal fun applyAlpha() {
        val state = controller.state
        // #314: the foreground is the system text role of the active IME
        // theme (fresh wrapper after a config change); only the recording red
        // stays an own colour (the one R.color read in this class).
        val themeContext = uiContext ?: this
        val foreground = themeContext.themeColorStateList(
            android.R.attr.textColorPrimary
        ).defaultColor
        // #334: the calm disc takes `colorForeground` (the #333 line role);
        // resolved explicitly instead of assuming it equals textColorPrimary.
        val calmBase = themeContext.themeColorStateList(
            android.R.attr.colorForeground
        ).defaultColor
        val pulse = themeContext.resources.getColor(
            R.color.recording_pulse_red, themeContext.theme
        )
        // The calm rows: full opacity in every state, neutral colours only —
        // no red on the config row, the action icons or the transcript. The
        // text/icon colours come from the XML theme roles; nothing here
        // repeats them (the LLM checkbox is native, owner decision 4).
        rowTop?.alpha = PulseAlphaPolicy.FULL
        rowButtons?.alpha = PulseAlphaPolicy.FULL
        // #304/#308/#334: ONLY the inner disc of the pulse indicator carries
        // the state colour: red in RECORDING, `colorForeground` at 30 % in
        // IDLE/PAUSED, the foreground pulsing at half opacity in PROCESSING,
        // with the #232 alpha breath. The ring is static, fully opaque
        // foreground. The pause button's own theme tint serves the fallback
        // glyph and is not rewritten here (B1 — the drawable ignores it).
        pauseIndicator?.let { indicator ->
            indicator.setRingColour(foreground)
            indicator.setInnerColour(
                PulseColorPolicy.target(state, calmBase, foreground, pulse)
            )
            indicator.setInnerAlpha(PulseAlphaPolicy.target(state, breathAlpha))
        }
    }

    private fun setQuickSettingsVisible(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        languageSpinner?.visibility = visibility
        llmCheckbox?.visibility = visibility
    }

    private fun setQuickSettingsEnabled(enabled: Boolean) {
        val sp = languageSpinner ?: return
        val llm = llmCheckbox ?: return
        silenceLangListener = true
        // #168: inside our own app the LLM is forced off, so neither the
        // toggle nor its target-language spinner may be re-enabled here.
        val llmEnabled = enabled && !llmForcedOff
        sp.isEnabled = llmEnabled
        sp.alpha = if (llmEnabled) 1.0f else 0.4f
        llm.isEnabled = llmEnabled
        llm.alpha = if (llmEnabled) 1.0f else 0.4f
        silenceLangListener = false
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * #246: the IME is the fallback request path for Android 17's
     * `ACCESS_LOCAL_NETWORK` — after a dictation failed at the LAN gate, the
     * user sees the system dialog right away. The primary site is the
     * Providers screen; below API 37 the permission does not exist and nothing
     * happens. The DECISION is the pure [LocalNetworkRequestPolicy].
     */
    private fun requestLocalNetworkPermission(failure: SttFailure?) {
        if (!LocalNetworkRequestPolicy.shouldRequest(
                Build.VERSION.SDK_INT, failure?.name, hasLocalNetworkPermission()
            )
        ) {
            return
        }
        startActivity(
            PermissionTrampolineActivity.intent(
                this, LocalNetworkPermission.ACCESS_LOCAL_NETWORK
            )
        )
    }

    /** #246: only ever `true` from API 37 on — older runtimes have no such permission. */
    private fun hasLocalNetworkPermission(): Boolean =
        Build.VERSION.SDK_INT >= 37 &&
            ContextCompat.checkSelfPermission(this, LocalNetworkPermission.ACCESS_LOCAL_NETWORK) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * #290: the bind landed on a digit-only field (the live take was already
     * parked synchronously by [pauseLiveTakeForDigitField] before
     * [ImeStartDecision] ran). Hands the field back to the last-used typing
     * keyboard. With no target the keyboard STAYS and stays silent — no
     * `openKeyboardSettings()`, which would pop the system dialog on every
     * digit field; the X may do that, an automatic path must not. The posted
     * call (see [onStartInput]) keeps the rebind out of the platform's
     * `onStartInput` callback; a successful switch destroys this instance
     * (`pitfalls/ime-field.md`), the #207 teardown then salvages a held result
     * — identical with the X.
     */
    /**
     * #290 (B1): parks a live take (and drops an armed #165 auto-start) in
     * the same synchronous step as the digit-field bind — before
     * [ImeStartDecision] sees the new field in `onStartInputView` and would
     * CANCEL the running RECORDING. Returns whether a take was paused (for
     * the trace); deliberately no `markTouched()`.
     */
    private fun pauseLiveTakeForDigitField(): Boolean {
        cancelPendingAutoStart()
        if (controller.state != VoiceSessionController.State.RECORDING) return false
        pauseTake("number-field")
        return true
    }

    private fun switchAwayFromDigitField(paused: Boolean) {
        if (fieldAcceptsDictation) return
        val selfId = currentDefaultImeId()
        if (selfId == null) {
            ImeLifecycleTrace.log(this, "numberField", "switch=none paused=$paused")
            return
        }
        val target = resolveKeyKeyboardTarget(selfId)
        if (target == null) {
            ImeLifecycleTrace.log(this, "numberField", "switch=none paused=$paused")
            return
        }
        switchInputMethod(target)
        ImeLifecycleTrace.log(this, "numberField", "switch=$target paused=$paused")
    }

    internal open fun openKeyboardSettings() {
        startActivity(
            Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    internal open fun resolveKeyKeyboardTarget(selfId: String): String? {
        val enabled = getSystemService(InputMethodManager::class.java)
            .enabledInputMethodList
            .map { imi ->
                SwitchTargetPolicy.EnabledIme(
                    id = imi.id,
                    hasKeys = imi.subtypeCount == 0 ||
                        (0 until imi.subtypeCount).any { !imi.getSubtypeAt(it).isAuxiliary }
                )
            }
        val history = SwitchTargetPolicy.parseHistory(
            Settings.Secure.getString(
                contentResolver,
                INPUT_METHODS_SUBTYPE_HISTORY_SETTING
            )
        )
        return SwitchTargetPolicy.targetKeyboard(history, enabled, selfId)
    }

    /**
     * Fresh read of the current default IME id via a direct provider query. A plain
     * Settings.Secure.getString would use the in-process cache, which can stay stale
     * right after switchInputMethod() (change notification is async), so a successful
     * switch could be misread as a no-op.
     */
    internal open fun currentDefaultImeId(): String? =
        contentResolver.query(
            Uri.withAppendedPath(Settings.Secure.CONTENT_URI, DEFAULT_INPUT_METHOD_SETTING),
            arrayOf(Settings.NameValueTable.VALUE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.ime_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = getString(R.string.ime_channel_desc) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(
        text: String,
        icon: Int = R.drawable.ic_notification_mic
    ) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setContentTitle(getString(R.string.app_name))
        .setContentText(text)
        .setSmallIcon(icon)
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 0,
                Intent(this, SettingsHintActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE
            )
        )
        .build()

    private fun startMicForeground() {
        val listening = getString(R.string.listening_notification)
        if (!RebindChurn.assertForeground(foregroundAsserted)) {
            // #118 Phase C: this instance already holds the microphone FGS, so
            // re-entering startForeground would be pure churn. Only the
            // visible text is repaired — after a failed session the
            // notification still reads "processing" while recording again.
            postNotification(listening)
            return
        }
        try {
            // minSdk 29: below 30 the microphone type buys nothing — the
            // platform does not gate the service on it, so the typeless form
            // (type 0) is used. From 30 up the type is required; Android 14+
            // throws MissingForegroundServiceTypeException without it.
            val type = if (Build.VERSION.SDK_INT >= 30) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(listening),
                type
            )
            foregroundAsserted = true
            lastNotificationText = listening
            foregroundAssertions++
        } catch (_: Exception) {
            foregroundAsserted = false
        }
    }

    private fun updateNotification(text: String, icon: Int = R.drawable.ic_notification_mic) {
        postNotification(text, icon)
    }

    /** Posts [text] unless the identical text is already on screen (#118 Phase C). */
    private fun postNotification(
        text: String,
        icon: Int = R.drawable.ic_notification_mic
    ) {
        if (!RebindChurn.notify(lastNotificationText, text)) return
        try {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(text, icon))
            lastNotificationText = text
            notificationPosts++
        } catch (_: Exception) {
        }
    }

    private fun stopMicForeground() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // #280: defensive. `stopForeground` only removes the notification while
        // the service OWNS it as its foreground notification, so a message that
        // in principle outlives the release — a plain `notify()` (#118 Phase C)
        // after the FGS lost its while-in-use type at hide time (#165/#277) —
        // would stay in the bar and keep claiming a running take. That
        // mechanism is NOT reproduced on our devices (Android 12/ColorOS keeps
        // FGS ownership across a same-id notify(), so the release does remove
        // it; see docs/ai/pitfalls/device-lab.md); the explicit, idempotent
        // cancel after the release costs nothing and covers the owner-reported
        // state regardless.
        try {
            getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        } catch (_: Exception) {
        }
        // #118 Phase C: the next assert is a genuinely new one — the FGS and
        // its notification are gone, so neither the flag nor the text survive.
        foregroundAsserted = false
        lastNotificationText = null
    }

    override fun onDestroy() {
        // #374: detach the IME host only — the pending bubbles live in the
        // shared in-memory queue and survive the window loss (the old
        // `Toasts.cancelAll()` is gone on purpose).
        toastHost?.detach()
        toastHost = null
        breathAnimator?.cancel()
        breathAnimator = null
        recTickHandler.removeCallbacks(recTick)
        recTickHandler.removeCallbacks(micGuard)
        micGuardPending = false
        pendingProvisional?.let { recTickHandler.removeCallbacks(it) }
        pendingProvisional = null
        startGen++
        // #165: a parked auto-start dies with the instance.
        pendingAutoStart = null
        recTickHandler.removeCallbacks(windowDrawTimeout)
        ImeLifecycleTrace.log(this, "onDestroy", "state=${controller.state}")
        // #207: a held result whose field never became readable again is
        // salvaged here — the clipboard is its last resort, never a silent
        // drop.
        salvageHeldDelivery("destroy")
        // Rotation-safe teardown (#83, hardened after the Oplus process-death
        // finding): a live session is never cancelled here — RECORDING is
        // parked as PAUSED (pause() also snapshots PCM + duration to disk)
        // and PAUSED is snapshotted, both detached so the next instance
        // re-attaches (a detached PROCESSING result is delivered via
        // pendingResult). Foreground is released ONLY when idle: dropping FGS
        // mid-session lets Oplus kill the process during rotation, wiping the
        // in-memory session. Only an already-idle controller is cancelled.
        // Explicit user cancel is unaffected (it runs before destroy).
        when (controller.state) {
            VoiceSessionController.State.RECORDING -> {
                controller.pause()
                controller.detach()
            }
            VoiceSessionController.State.PAUSED -> {
                // #230 (stiller Park): the parked take holds no FGS any more —
                // make sure the status bar is silent even when the pause
                // happened while this instance was already detached from the
                // event stream.
                stopMicForeground()
                controller.snapshot()
                controller.detach()
            }
            VoiceSessionController.State.PROCESSING -> controller.detach()
            VoiceSessionController.State.IDLE -> {
                controller.cancel()
                stopMicForeground()
            }
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "PolishedVoiceInputIME"
        private const val CHANNEL_ID = "voice_recognition_ime"
        private const val NOTIFICATION_ID = 1002
        private const val BREATH_FLOOR = 0.3f
        private const val BREATH_CEIL = 1f
        private const val BREATH_CYCLE_MS = 1333L
        private const val REC_TICK_MS = 1000L
        /** Chars of pre-cursor text fetched for one delete-word tap (#90). */
        private const val DELETE_WORD_LOOKBACK = 512
        /**
         * Fallback clear radius when the editor exposes no extracted text
         * (#90): the long-press intent is "clear the whole field".
         */
        private const val CLEAR_FIELD_FALLBACK = 9999
        /**
         * Grace window for a provisional freeze (#83 v3): the Oplus rotation
         * mark trails the rebind by ~150 ms, so a PAUSED same-field bind
         * waits this long before resuming — long enough for a late mark,
         * short enough to keep hide/show and switch-return resume snappy.
         */
        private const val PROVISIONAL_RESUME_DELAY_MS = 500L

        /** Settings.Secure key holding the id of the current default IME (hidden constant). */
        private const val DEFAULT_INPUT_METHOD_SETTING = "default_input_method"

        /** Settings.Secure key holding the ordered IME/subtype usage history (hidden constant). */
        private const val INPUT_METHODS_SUBTYPE_HISTORY_SETTING = "input_methods_subtype_history"
    }
}
