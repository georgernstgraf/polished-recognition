package com.georgernstgraf.polishedrecognition.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.TestPolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.network.NetworkGate
import com.georgernstgraf.polishedrecognition.network.ReconnectMonitor
import com.georgernstgraf.polishedrecognition.pipeline.FileTranscriptionCoordinator
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.TranscriptionPipeline
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.recovery.RecoveryCoordinator
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlertDialog
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * #169 (epic #166 D5/D6/D15), #173 and #178: the screen, the compose slot, the
 * MRU ring and the icon header with its three action zones.
 *
 * #188 adds the merged ring: the journal's leftovers are pages of the same
 * ring, carry their reason and their four actions, and are retired from a
 * screen of their own.
 */
@RunWith(RobolectricTestRunner::class)
class WorkbenchActivityTest {

    private val context get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
    private val journal get() = context.fragmentJournal

    private val leftoverSession = "20260101-1200-aaaaaaaa"

    /** #213 icon wave: the polish icon dims while a polish is in flight. */
    private val polishInFlightAlpha = 0.4f

    @Before
    fun setUp() {
        Toasts.cancelAll()
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        // #339 (F1): the damaged notice fires ONCE per process — reset the
        // process-scoped flag between tests (Robolectric shares the class).
        WorkbenchActivity.damagedNoticeShown = false
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        // #226: these tests assert the when-line's CLASS reason on seeded
        // leftovers — a provider-less environment blocks every replay, and the
        // blocked failure would (honestly, but irrelevantly here) overwrite
        // the seeded reason. The display tests run with the recording off;
        // the recording itself is covered by BackgroundRecoveryTriggerTest
        // and the coordinator tests.
        context.recoveryCoordinator.recordReplayFailures = false
    }

    @After
    fun tearDown() {
        // #341: a test that blocked the dictation directory must leave it
        // writable for the next test (Robolectric shares the files dir).
        File(context.filesDir, DictationStore.DIR_NAME).setWritable(true)
    }

    private fun seed(vararg texts: String): DictationStore {
        val store = DictationStore(context, fifoSize = { 10 })
        texts.forEach { store.append(it) }
        return store
    }

    /**
     * #188: a journal leftover. A dead token (AUTH) is one of the reasons the
     * auto path never retries, so these tests stay network-free.
     */
    private fun seedLeftover(
        sessionId: String = leftoverSession,
        failureClass: String? = "AUTH",
        completed: Boolean = false
    ) {
        val audio = File(context.cacheDir, "seed-$sessionId.wav")
            .apply { writeBytes(ByteArray(64)) }
        journal.writePending(
            sessionId,
            FragmentJournal.FragmentRecord(index = 0, durationMs = 7_000L, preRollMs = 1_000L),
            audio
        )
        if (failureClass != null) {
            journal.markFailed(sessionId, 0, "HTTP 401", failureClass = failureClass, httpCode = 401)
        }
        if (completed) {
            journal.markDone(sessionId, 0, "roh", "fertiger Text")
            journal.markCompleted(sessionId)
        }
    }

    /**
     * #219: the device's zombie — the marker says completed, but the fragment
     * records hold no transcript (a partial delete on the live success path).
     * Restore answers "no stored text to restore" and no re-run is ever
     * offered: only the scan's prune can retire the session.
     */
    private fun seedZombie(sessionId: String) {
        val audio = File(context.cacheDir, "seed-$sessionId.wav")
            .apply { writeBytes(ByteArray(64)) }
        journal.writePending(
            sessionId,
            FragmentJournal.FragmentRecord(index = 0, durationMs = 7_000L, preRollMs = 1_000L),
            audio
        )
        journal.markCompleted(sessionId)
    }

    private fun configureSttProvider() {
        SettingsStore(context).sttProvider = SttProviderConfig(
            displayName = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            apiToken = "t",
            model = "whisper-large-v3"
        )
    }

    private fun launch(): WorkbenchActivity {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        return controller.setup().get().also { idle() }
    }

    private fun EditText.text() = text.toString()

    private fun idle() = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

    private fun WorkbenchActivity.raw() = findViewById<EditText>(R.id.workbench_raw)

    /** #267: the page is the one scroller of the open Raw field. */
    private fun WorkbenchActivity.page() =
        findViewById<android.widget.ScrollView>(R.id.workbench_scroll)

    private fun longText(lines: Int): String =
        List(lines) { "Zeile $it des diktierten Textes" }.joinToString("\n")
    private fun WorkbenchActivity.polished() = findViewById<TextView>(R.id.workbench_polished)
    private fun WorkbenchActivity.position() =
        findViewById<TextView>(R.id.workbench_position).text.toString()

    private fun WorkbenchActivity.stamp() =
        findViewById<TextView>(R.id.workbench_stamp).text.toString()

    /** #375: the status block of an unfinished leftover. */
    private fun WorkbenchActivity.statusTitle() =
        findViewById<TextView>(R.id.workbench_leftover_status_title).text.toString()

    private fun WorkbenchActivity.statusBody() =
        findViewById<TextView>(R.id.workbench_leftover_status_body).text.toString()

    private fun WorkbenchActivity.click(id: Int) = findViewById<View>(id).performClick()

    private fun WorkbenchActivity.enabled(id: Int) = findViewById<View>(id).isEnabled

    private fun WorkbenchActivity.visible(id: Int) =
        findViewById<View>(id).visibility == View.VISIBLE

    /**
     * #250: the Raw bar is ONE layout included twice — its child ids exist
     * TWICE, so every lookup is SCOPED to the copy under test. An unscoped
     * `findViewById(R.id.raw_bar_*)` from the activity would always return
     * copy 1 and the assertion would silently compare copy 1 with itself.
     */
    private fun <T : View> WorkbenchActivity.inBar(barId: Int, childId: Int): T =
        findViewById<View>(barId).findViewById(childId)

    private fun WorkbenchActivity.clickInBar(barId: Int, childId: Int) =
        inBar<View>(barId, childId).performClick()

    private fun WorkbenchActivity.enabledInBar(barId: Int, childId: Int) =
        inBar<View>(barId, childId).isEnabled

    private fun WorkbenchActivity.languageInBar(barId: Int): AutoCompleteTextView =
        inBar(barId, R.id.raw_bar_language)

    /**
     * #244 (bugfix 1b): the language is picked by clicking the ROW LABEL for
     * real (`adapter.getView(position, null, parent)` → label
     * `performClick()`) — the old `onLanguageSelected(position)` seam is gone
     * (`pitfalls/ime-field.md`: the AutoCompleteTextView is not an
     * AdapterView, its item-click listener is not testable). #250: the
     * dropdown is resolved through the Raw bar copy under test.
     */
    private fun WorkbenchActivity.clickLanguageRowIn(barId: Int, position: Int) {
        val dropdown = languageInBar(barId)
        val adapter = dropdown.adapter as LanguageDropdownAdapter
        val row = adapter.getView(position, null, dropdown.parent as ViewGroup)
        row.findViewById<TextView>(R.id.language_name).performClick()
        idle()
    }

    /** The position of [language] in the Workbench's language list. */
    private fun languagePosition(language: String): Int =
        com.georgernstgraf.polishedrecognition.config.LanguageOptions
            .buildLanguageList(SettingsStore(context).customLanguages)
            .indexOf(language)

    private fun WorkbenchActivity.previewText(id: Int) =
        findViewById<TextView>(id).text.toString()

    /**
     * ◀ and ▶ enter the ring at the newest dictation. On the compose slot one
     * stored entry is enough, inside the ring two are needed (#173/#178). Tests
     * that want a stored page seed a filler entry next to it, which also keeps
     * the wrapping and the "2 / 2" labels under test.
     */
    private fun WorkbenchActivity.showNewest() {
        click(R.id.workbench_next)
    }

    private fun clipboardText(): String =
        context.getSystemService(android.content.ClipboardManager::class.java)
            .primaryClip?.getItemAt(0)?.text.toString()

    @Test
    fun `an empty workbench opens on the compose slot`() {
        val activity = launch()

        assertThat(activity.position()).isEqualTo("new")
        assertThat(activity.enabled(R.id.workbench_prev)).isFalse()
        assertThat(activity.enabled(R.id.workbench_next)).isFalse()
        assertThat(activity.enabled(R.id.workbench_new)).isTrue()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_polish)).isFalse()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_copy)).isFalse()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_promote)).isFalse()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.bar_share_pick)).isFalse()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.bar_share_direct)).isFalse()
        assertThat(activity.findViewById<TextView>(R.id.workbench_empty_hint).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(activity.raw().text()).isEmpty()
        assertThat(activity.polished().text.toString()).isEmpty()
    }

    @Test
    fun `the entry page is the compose slot and the ring wraps around`() {
        seed("oldest", "middle", "newest")
        val activity = launch()

        assertThat(activity.position()).isEqualTo("new")
        assertThat(activity.raw().text()).isEmpty()
        assertThat(activity.enabled(R.id.workbench_prev)).isTrue()
        assertThat(activity.enabled(R.id.workbench_next)).isTrue()

        // ▶ enters the ring at the newest dictation
        activity.showNewest()
        assertThat(activity.position()).isEqualTo("3 / 3")
        assertThat(activity.raw().text()).isEqualTo("newest")

        // ▶ again wraps to the oldest
        activity.click(R.id.workbench_next)
        assertThat(activity.position()).isEqualTo("1 / 3")
        assertThat(activity.raw().text()).isEqualTo("oldest")

        // ◀ wraps back to the newest
        activity.click(R.id.workbench_prev)
        assertThat(activity.position()).isEqualTo("3 / 3")
        assertThat(activity.raw().text()).isEqualTo("newest")
    }

    @Test
    fun `a single stored dictation is reachable from the compose slot`() {
        seed("only one")
        val activity = launch()

        assertThat(activity.position()).isEqualTo("new")
        assertThat(activity.enabled(R.id.workbench_prev)).isTrue()
        assertThat(activity.enabled(R.id.workbench_next)).isTrue()

        activity.showNewest()

        // #173 decision 7 / #178: leaving the compose slot is a real move, so
        // one stored card is a destination.
        assertThat(activity.position()).isEqualTo("1 / 1")
        assertThat(activity.raw().text()).isEqualTo("only one")

        // Inside the ring a lone card is a self-loop: both arrows stay dead.
        assertThat(activity.enabled(R.id.workbench_prev)).isFalse()
        assertThat(activity.enabled(R.id.workbench_next)).isFalse()
    }

    @Test
    fun `a first transcript creates the dictation - opening the screen does not`() {
        val activity = launch()
        val store = DictationStore(context, fifoSize = { 3 })
        assertThat(store.loadAll()).isEmpty()

        activity.onRecordingStarted()
        activity.raw().setText("dictated text")
        activity.onTranscriptArrived("dictated text")

        assertThat(store.loadAll().map { it.raw }).containsExactly("dictated text")
        assertThat(activity.position()).isEqualTo("1 / 1")
    }

    @Test
    fun `after a transcript arrives the cursor stays at the end of the raw text`() {
        // #213: the IME leaves the cursor at the end of the inserted text; the
        // Workbench's own re-render must not throw it back to position 0.
        seed("filler", "first")
        val activity = launch()
        activity.showNewest()
        val raw = activity.raw()
        raw.setText("first")

        activity.onRecordingStarted()
        raw.setText("first second")
        raw.setSelection("first second".length) // where the IME left it
        activity.onTranscriptArrived("second")

        assertThat(raw.selectionStart).isEqualTo("first second".length)
        assertThat(raw.selectionEnd).isEqualTo("first second".length)
    }

    @Test
    fun `a rewritten raw field places the cursor at the end of the new text`() {
        val activity = launch()
        val raw = activity.raw()

        activity.onRecordingStarted()
        raw.setText("")
        activity.onTranscriptArrived("dictated text")

        assertThat(raw.text.toString()).isEqualTo("dictated text")
        assertThat(raw.selectionStart).isEqualTo("dictated text".length)
        assertThat(raw.selectionEnd).isEqualTo("dictated text".length)
    }

    @Test
    fun `dictating into a stored dictation edits it instead of adding an entry`() {
        seed("filler", "first")
        val activity = launch()
        activity.showNewest()
        activity.raw().setText("first")

        activity.onRecordingStarted()
        activity.raw().setText("first second")
        activity.onTranscriptArrived("second")

        assertThat(DictationStore(context).loadAll().map { it.raw })
            .containsExactly("filler", "first second")
        assertThat(activity.position()).isEqualTo("2 / 2")
    }

    @Test
    fun `a stored page targets raw even when the user typed first`() {
        val store = seed("filler", "first")
        val activity = launch()
        activity.showNewest()
        val raw = activity.raw()
        raw.setText("first, edited")

        // no waiting for a change comparison — the visible page decides
        activity.onRecordingStarted()
        raw.setText("first, edited and dictated")
        activity.onTranscriptArrived("and dictated")

        assertThat(store.loadAll().map { it.raw })
            .containsExactly("filler", "first, edited and dictated")
        assertThat(store.loadAll().size).isEqualTo(2)
    }

    @Test
    fun `polished is read-only and can never take the dictation target (D10)`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "polished text")
        val activity = launch()
        activity.showNewest()

        val polished = activity.polished()
        assertThat(polished.text.toString()).isEqualTo("polished text")
        assertThat(polished.isFocusable).isFalse()
        assertThat(polished.requestFocus()).isFalse()

        // With Polished out of reach the only target left on a stored page is RAW.
        activity.onRecordingStarted()
        activity.raw().setText("raw text, dictated")
        activity.onTranscriptArrived("dictated")

        val saved = DictationStore(context).loadAll().first { it.raw == "raw text, dictated" }
        assertThat(saved.polished).isNull()
    }

    @Test
    fun `dictating into an old raw edits it and bumps it to the top`() {
        val store = seed("a", "b", "c")
        val activity = launch()
        // ◀ from the compose slot lands on the newest, then walks down to "a"
        repeat(3) { activity.click(R.id.workbench_prev) }
        assertThat(activity.raw().text()).isEqualTo("a")

        activity.onRecordingStarted()
        activity.raw().setText("a extended")
        activity.onTranscriptArrived(" extended")

        assertThat(store.loadAll().map { it.raw })
            .containsExactly("b", "c", "a extended").inOrder()
        assertThat(activity.position()).isEqualTo("3 / 3")
        assertThat(activity.raw().text()).isEqualTo("a extended")
    }

    @Test
    fun `a new transcript beyond the cap evicts the oldest`() {
        seed("a", "b", "c")
        val activity = launch()

        activity.onRecordingStarted()
        activity.onTranscriptArrived("d")

        assertThat(DictationStore(context).loadAll().map { it.raw })
            .containsExactly("b", "c", "d").inOrder()
    }

    @Test
    fun `a compose slot with content is materialised on pause`() {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java).setup()
        controller.get().raw().setText("typed draft")

        controller.pause()

        assertThat(DictationStore(context).loadAll().map { it.raw })
            .containsExactly("typed draft")
    }

    @Test
    fun `plus on a pristine slot creates nothing and only focuses raw`() {
        val activity = launch()

        activity.click(R.id.workbench_new)

        assertThat(DictationStore(context).loadAll()).isEmpty()
        assertThat(activity.position()).isEqualTo("new")
        assertThat(activity.raw().hasFocus()).isTrue()
    }

    @Test
    fun `plus on a touched slot materialises it and opens a fresh one`() {
        val activity = launch()
        activity.raw().setText("draft")

        activity.click(R.id.workbench_new)

        assertThat(DictationStore(context).loadAll().map { it.raw }).containsExactly("draft")
        assertThat(activity.position()).isEqualTo("new")
        assertThat(activity.raw().text()).isEmpty()
        assertThat(activity.polished().text.toString()).isEmpty()
    }

    /**
     * #302 Q1: promote moved into the ONE top bar; it makes polished the new
     * raw and clears the polished slot (the summary survives).
     */
    @Test
    fun `promote makes polished the new raw and clears the polished slot`() {
        val store = seed("filler", "raw text")
        val id = store.loadAll().last().id
        store.applyPolish(id, "polished text", "the headline", null)
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_promote)

        val saved = DictationStore(context).loadAll().last()
        assertThat(saved.id).isEqualTo(id)
        assertThat(saved.raw).isEqualTo("polished text")
        assertThat(saved.polished).isNull()
        assertThat(saved.summary).isEqualTo("the headline")
        assertThat(activity.raw().text()).isEqualTo("polished text")
        assertThat(activity.polished().text.toString()).isEmpty()
        assertThat(activity.position()).isEqualTo("2 / 2")
        // A promoted page has nothing left to promote, but still copies/shares raw.
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_promote)).isFalse()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_copy)).isTrue()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.bar_share_pick)).isTrue()
    }

    @Test
    fun `promote is disabled without polished text`() {
        seed("filler", "raw only")
        val activity = launch()
        activity.showNewest()

        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_promote)).isFalse()
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_promote)

        assertThat(DictationStore(context).loadAll().last().raw).isEqualTo("raw only")
    }

    @Test
    fun `long-press clearing the polished slot leaves raw and its actions untouched`() {
        val store = seed("filler", "raw text")
        val id = store.loadAll().last().id
        store.applyPolish(id, "polished text", "the headline", null)
        val activity = launch()
        activity.showNewest()
        val preview = activity.findViewById<View>(R.id.workbench_polished_preview)
        assertThat(preview.performLongClick()).isTrue()
        idle()

        assertThat(DictationStore(context).loadAll().last().polished).isNull()
        assertThat(DictationStore(context).loadAll().last().summary).isEqualTo("the headline")
        assertThat(activity.polished().text.toString()).isEmpty()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_promote)).isFalse()
        assertThat(activity.polished().isLongClickable).isFalse()
        // Raw and its actions are untouched by clearing Polished.
        assertThat(activity.raw().text()).isEqualTo("raw text")
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_copy)).isTrue()
        assertThat(activity.stamp()).contains("the headline")
    }

    @Test
    fun `the raw section collapses to a read-only capped area and expands again`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        // #270 finding 13: the entry rests COLLAPSED.
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()
        assertThat(activity.raw().isEnabled).isFalse()

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)

        // An owner action expands: the field is editable and holds the caret.
        assertThat(activity.visible(R.id.workbench_raw)).isTrue()
        assertThat(activity.raw().isEnabled).isTrue()

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)

        // #244 amends #239: the collapsed state is a real greyed PREVIEW —
        // visible, scrollable, NOT editable and out of reach for focus/IME.
        // The EditText itself is GONE.
        assertThat(activity.visible(R.id.workbench_raw_preview_scroll)).isTrue()
        assertThat(activity.visible(R.id.workbench_raw_preview)).isTrue()
        assertThat(activity.previewText(R.id.workbench_raw_preview)).isEqualTo("raw text")
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()
        // The EditText's own flag stays VISIBLE inside the GONE scroller —
        // the honest check is isShown (the whole chain visible).
        assertThat(activity.raw().isShown).isFalse()
        assertThat(activity.raw().isEnabled).isFalse()
        assertThat(activity.raw().isFocusable).isFalse()
        // Collapsing is a reading state, never a data change.
        assertThat(activity.raw().text()).isEqualTo("raw text")

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)

        assertThat(activity.visible(R.id.workbench_raw)).isTrue()
        assertThat(activity.visible(R.id.workbench_raw_preview_scroll)).isFalse()
        assertThat(activity.raw().isEnabled).isTrue()
        assertThat(activity.raw().isFocusable).isTrue()
    }

    /**
     * #288 (owner decision Q1): the Polished field's ONE switch is a tap on its
     * own text — the bar's access button is gone. Raw is untouched by it.
     */
    @Test
    fun `a tap on the open polished text collapses it while raw stays as it was`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "polished text")
        val activity = launch()
        activity.showNewest()

        // Open through the preview (the #258 door, unchanged).
        activity.findViewById<View>(R.id.workbench_polished_preview).performClick()

        // The two sections are independent: opening Polished leaves Raw as it
        // rests (#270 finding 13: collapsed and untouched).
        assertThat(activity.visible(R.id.workbench_polished)).isTrue()
        assertThat(activity.visible(R.id.workbench_polished_preview)).isFalse()
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()

        // ... and the open text closes it again — the tap-toggle of #288.
        activity.findViewById<View>(R.id.workbench_polished).performClick()

        assertThat(activity.visible(R.id.workbench_polished)).isFalse()
        assertThat(activity.visible(R.id.workbench_polished_preview)).isTrue()
        assertThat(activity.previewText(R.id.workbench_polished_preview)).isEqualTo("polished text")
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()
    }

    /**
     * #270 (finding 11): a collapsed Polished shows its text on the SAME
     * capped reading surface as Raw — the preview TextView inside its own
     * scroller, NO per-view line cap (the cap is
     * `WorkbenchPreviewPolicy.PREVIEW_MAX_LINES`, pinned by formula there),
     * no ellipsis any more. The content is asserted on the text itself.
     */
    @Test
    fun `a long polished text shows the shared preview surface while collapsed`() {
        val store = seed("filler", "raw text")
        val longPolished = longText(12)
        store.updatePolished(store.loadAll().last().id, longPolished)
        val activity = launch()
        activity.showNewest()

        // #270 finding 13: Polished already rests collapsed — the preview
        // surface IS the entry state.
        val preview = activity.findViewById<TextView>(R.id.workbench_polished_preview)
        assertThat(activity.visible(R.id.workbench_polished_preview)).isTrue()
        assertThat(activity.previewText(R.id.workbench_polished_preview)).isEqualTo(longPolished)
        assertThat(activity.visible(R.id.workbench_polished_preview_scroll)).isTrue()
        // No per-view line cap: the text scrolls inside instead of ellipsising.
        assertThat(preview.maxLines).isEqualTo(Integer.MAX_VALUE)
    }

    @Test
    fun `a collapsed empty section shows the mandatory None-Yet placeholder`() {
        seed("filler", "raw only")
        val activity = launch()

        // #244 (R3/B9): on normal pages the collapsed, EMPTY field shows the
        // field placeholder — for BOTH fields, the #189 "no dead row"
        // rule is amended. The compose slot is a normal page, and the entry
        // rests collapsed (#270 finding 13).
        assertThat(activity.visible(R.id.workbench_raw_preview_scroll)).isTrue()
        assertThat(activity.visible(R.id.workbench_raw_preview)).isFalse()
        assertThat(activity.previewText(R.id.workbench_none_yet_raw)).isEqualTo("Enter Text here.")
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()

        activity.showNewest()

        assertThat(activity.visible(R.id.workbench_polished)).isFalse()
        assertThat(activity.visible(R.id.workbench_polished_preview)).isFalse()
        assertThat(activity.previewText(R.id.workbench_none_yet_polished)).isEqualTo("No polished text available")
    }

    @Test
    fun `a recording start opens a collapsed raw field - the IME needs a target`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        // #270 finding 13: the entry rests collapsed — a take opens it.
        assertThat(activity.raw().isEnabled).isFalse()

        activity.onRecordingStarted()

        // #239/#189: a take always opens the field it is going to type into —
        // expanded, so the field is editable again and can hold the caret.
        assertThat(activity.visible(R.id.workbench_raw)).isTrue()
        assertThat(activity.raw().isEnabled).isTrue()
        assertThat(activity.raw().isFocusable).isTrue()
    }

    @Test
    fun `the enable policy follows WorkbenchActions while raw is typed`() {
        val activity = launch()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_polish)).isFalse()

        // The empty slot has nothing to send — the disabled button is a no-op.
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        assertThat(DictationStore(context).loadAll()).isEmpty()

        activity.raw().setText("typing")

        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_polish)).isTrue()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_copy)).isTrue()
        // Typed but not stored yet: nothing to promote or navigate.
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_promote)).isFalse()
        assertThat(activity.enabled(R.id.workbench_prev)).isFalse()
    }

    @Test
    fun `a raw edit discards the polished text and persists on leaving`() {
        val store = seed("filler", "raw text")
        val id = store.loadAll().last().id
        store.applyPolish(id, "polished text", "the headline", null)
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java).setup()
        val activity = controller.get()
        activity.showNewest()

        activity.raw().setText("raw edited")
        controller.pause()

        val saved = DictationStore(context).loadAll().first { it.id == id }
        assertThat(saved.raw).isEqualTo("raw edited")
        assertThat(saved.polished).isNull()
        // #305: the summary survives the edit and stays on the line.
        assertThat(saved.summary).isEqualTo("the headline")
        assertThat(activity.polished().text.toString()).isEmpty()
        assertThat(activity.stamp()).startsWith("the headline (")
    }

    @Test
    fun `a delivery never polishes on its own - a raw edit empties the polished slot`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "old polish")
        val activity = launch()
        activity.showNewest()
        activity.polishRunner = { _, _ ->
            Result.success(TranscriptionPipeline.PolishResult("must not run"))
        }
        val raw = activity.raw()

        raw.setText("raw text, typed")
        raw.onFocusChangeListener.onFocusChange(raw, false)
        idle()

        assertThat(store.loadAll().last().polished).isNull()
    }

    @Test
    fun `polish sends the raw text with the per-dictation language and stores the result`() {
        val store = seed("filler", "raw text")
        SettingsStore(context).targetLanguage = null
        val activity = launch()
        activity.showNewest()
        var seenText: String? = null
        var seenLanguage: String? = "unset"
        activity.polishRunner = { text, language ->
            seenText = text
            seenLanguage = language
            Result.success(TranscriptionPipeline.PolishResult("polished text", "the headline"))
        }
        // The language row is picked for real (the shared adapter's label
        // click); index 1 is "English" in LanguageOptions.buildLanguageList.
        activity.clickLanguageRowIn(R.id.raw_bar_top, languagePosition("English"))

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(seenText).isEqualTo("raw text")
        assertThat(seenLanguage).isEqualTo("English")
        // the choice is per dictation and never written back
        assertThat(SettingsStore(context).targetLanguage).isNull()
        val saved = store.loadAll().last()
        assertThat(saved.raw).isEqualTo("raw text")
        assertThat(saved.polished).isEqualTo("polished text")
        assertThat(saved.summary).isEqualTo("the headline")
        assertThat(clipboardText()).isEqualTo("polished text")
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_promote)).isTrue()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_copy)).isTrue()
    }

    /**
     * #202/#203 (owner): "wenn ich im Textfeld editiere und dann sofort auf
     * Polish gehe, wird nicht der aktuellste Text verwendet." The polish call
     * always read the field — the defect was that the store still held the old
     * raw, so the result was attached to the previous text and the reload put
     * it back. The edit must be committed before Polish reads anything.
     */
    @Test
    fun `a raw edit is stored before polish so the result attaches to it`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        var seenText: String? = null
        activity.polishRunner = { text, _ ->
            seenText = text
            Result.success(TranscriptionPipeline.PolishResult("polished text", "the headline"))
        }

        activity.raw().setText("raw text, edited")
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(seenText).isEqualTo("raw text, edited")
        val saved = store.loadAll().last()
        assertThat(saved.raw).isEqualTo("raw text, edited")
        assertThat(saved.polished).isEqualTo("polished text")
        // The reload after the response must show the edit, not the old text.
        assertThat(activity.raw().text()).isEqualTo("raw text, edited")
    }

    /**
     * #202/#203: the implicit save no longer waits for a field-leave — a short
     * typing pause writes the draft, so the edit "feels saved" without leaving
     * the screen. Nothing about the delivery trigger changes: [shownRaw] is
     * untouched, so a changed field still delivers on focus loss (D11b).
     */
    @Test
    fun `a typing pause writes the raw draft without leaving the field`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        val raw = activity.raw()

        raw.setText("typed while looking at it")
        // Not yet: the debounce is still running.
        assertThat(store.loadAll().last().raw).isEqualTo("raw text")

        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(java.time.Duration.ofMillis(600))

        assertThat(store.loadAll().last().raw).isEqualTo("typed while looking at it")
        // …and the field was not rewritten underneath the caret.
        assertThat(raw.text()).isEqualTo("typed while looking at it")
        // The focus-leave delivery trigger still sees a change (D11b).
        raw.onFocusChangeListener.onFocusChange(raw, false)
        idle()
        assertThat(clipboardText()).isEqualTo("typed while looking at it")
    }

    /**
     * #303/#308: the opened language dropdown is as wide as its WIDEST
     * option row plus the popup-background padding, not the selected entry —
     * and the closed field keeps its wrap_content/56-dp floor. The row metric
     * comes from the injected seam (Robolectric measures every string as
     * 18 px, `pitfalls/testing.md`); in production the seam measures the real
     * row layout plus the safety margin ([LanguageDropdownLayout]).
     */
    @Test
    fun `the opened language dropdown is as wide as its widest option`() {
        SettingsStore(context).targetLanguage = "English"
        SettingsStore(context).customLanguages = listOf("Deutsch", "Français")
        val activity = launch()
        val dropdown = activity.languageInBar(R.id.raw_bar_top)
        val metrics = activity.resources.displayMetrics
        val measured = mutableListOf<String>()
        activity.measureLanguageOptionWidth = { text ->
            measured += text
            text.length * 10
        }
        fun expectedWidth(): Int {
            val adapter = dropdown.adapter as LanguageDropdownAdapter
            val rect = android.graphics.Rect()
            dropdown.dropDownBackground?.getPadding(rect)
            val maxWidth = metrics.widthPixels - (16f * metrics.density).toInt()
            return LanguageDropdownWidthPolicy.maxOptionWidthPx(
                textWidthsPx = adapter.items().map { it.length * 10 },
                horizontalPaddingPx = rect.left + rect.right,
                minWidthPx = dropdown.minWidth,
                maxScreenWidthPx = maxWidth,
            )
        }

        dropdown.performClick()
        idle()

        val expected = expectedWidth()
        assertThat(dropdown.dropDownWidth).isEqualTo(expected)
        // The longest list entry is "LLM, keep language" — the width is NOT
        // the short selected "English".
        assertThat(expected).isGreaterThan("English".length * 10)
        assertThat(measured).containsAtLeastElementsIn(
            (dropdown.adapter as LanguageDropdownAdapter).items()
        )
        // The closed field keeps its wrap_content width and 56-dp floor.
        assertThat((dropdown.layoutParams as ViewGroup.LayoutParams).width)
            .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT)
        assertThat(dropdown.minWidth).isAtLeast((56 * metrics.density).toInt())

        // A custom language added and rebuilt is measured on the next click
        // (the shown list, never a stale copy).
        SettingsStore(context).customLanguages = listOf("Deutsch", "Français", "Eine sehr lange Sprache")
        (dropdown.adapter as LanguageDropdownAdapter).rebuild()
        dropdown.performClick()
        idle()
        assertThat(dropdown.dropDownWidth).isEqualTo(expectedWidth())
        assertThat(dropdown.dropDownWidth).isGreaterThan(expected)
    }

    @Test
    fun `the language spinner is seeded from the global setting`() {
        SettingsStore(context).targetLanguage = "English"
        val activity = launch()

        val dropdown = activity.languageInBar(R.id.raw_bar_top)
        assertThat(dropdown.text.toString()).isEqualTo("English")
    }

    @Test
    fun `the language choice reaches the spinner and the polish run`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        var seenLanguage: String? = "unset"
        activity.polishRunner = { _, language ->
            seenLanguage = language
            Result.success(TranscriptionPipeline.PolishResult("polished"))
        }

        // The row-label click of the shared adapter is the picker.
        activity.clickLanguageRowIn(R.id.raw_bar_top, languagePosition("English"))

        assertThat(
            activity.languageInBar(R.id.raw_bar_top).text.toString()
        ).isEqualTo("English")

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(seenLanguage).isEqualTo("English")
    }

    /**
     * #244 (bugfix 1b): the pick is PER-VISIT — `settings.targetLanguage`
     * must stay untouched, and the pick lands on both spinners.
     */
    @Test
    fun `a language pick never writes back to the global setting`() {
        seed("filler", "raw text")
        SettingsStore(context).customLanguages = listOf("German")
        val activity = launch()
        activity.showNewest()

        activity.clickLanguageRowIn(R.id.raw_bar_top, languagePosition("German"))

        assertThat(SettingsStore(context).targetLanguage).isNull()
        assertThat(activity.polishLanguage).isEqualTo("German")
        assertThat(activity.languageInBar(R.id.raw_bar_top).text.toString())
            .isEqualTo("German")
    }

    /**
     * #244 (bugfix 1b): the spinner is enabled BEFORE any text exists —
     * "choose the language first, then dictate" works on the empty compose
     * slot. The old rule coupled the spinner to the raw text and swallowed
     * the taps silently.
     */
    @Test
    fun `the language spinner is enabled on the empty compose slot`() {
        val activity = launch()

        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_language)).isTrue()
        // ...while the polish button stays coupled to the raw text.
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_polish)).isFalse()
    }

    /** #244 (bugfix 1b): a leftover page cannot carry text — no language choice. */
    @Test
    fun `the language spinner is disabled on a leftover page`() {
        seedLeftover()
        val activity = launch()
        activity.showNewest()

        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_language)).isFalse()
    }

    /**
     * #244 (bugfix 1b, R1/B3): a picked language survives a rotation — the
     * seed (which would write the global setting back) must never run on the
     * recreated instance.
     */
    @Test
    fun `a picked language survives a rotation`() {
        SettingsStore(context).customLanguages = listOf("German")
        SettingsStore(context).targetLanguage = "English"
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        val activity = controller.setup().get().also { idle() }

        activity.clickLanguageRowIn(R.id.raw_bar_top, languagePosition("German"))
        assertThat(activity.polishLanguage).isEqualTo("German")

        val saved = Bundle()
        controller.pause().stop()
        controller.saveInstanceState(saved)
        controller.destroy()
        val reborn = Robolectric.buildActivity(WorkbenchActivity::class.java)
        reborn.get().ioDispatcher = Dispatchers.Unconfined
        val recreated = reborn.create(saved).start().resume().visible().get().also { idle() }

        assertThat(recreated.languageInBar(R.id.raw_bar_top).text.toString())
            .isEqualTo("German")
        assertThat(recreated.polishLanguage).isEqualTo("German")
        // The pick is per-visit — the global setting was never written.
        assertThat(SettingsStore(context).targetLanguage).isEqualTo("English")
    }

    /**
     * #244 (bugfix 1b, R1/B3): the DELIBERATE keep-language pick (null)
     * survives a rotation too — a fresh seed from `settings.targetLanguage`
     * would silently replace it.
     */
    @Test
    fun `the deliberately picked keep-language entry survives a rotation`() {
        SettingsStore(context).targetLanguage = "English"
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        val activity = controller.setup().get().also { idle() }

        // row 0 is the "LLM, keep language" entry — languageChosen = true,
        // polishLanguage = null.
        activity.clickLanguageRowIn(R.id.raw_bar_top, 0)
        assertThat(activity.polishLanguage).isNull()

        val saved = Bundle()
        controller.pause().stop()
        controller.saveInstanceState(saved)
        controller.destroy()
        val reborn = Robolectric.buildActivity(WorkbenchActivity::class.java)
        reborn.get().ioDispatcher = Dispatchers.Unconfined
        val recreated = reborn.create(saved).start().resume().visible().get().also { idle() }

        assertThat(recreated.languageInBar(R.id.raw_bar_top).text.toString())
            .isEqualTo("LLM, keep language")
        assertThat(recreated.polishLanguage).isNull()
        // The global setting was NOT re-seeded onto the spinners.
        assertThat(recreated.languageChosen).isTrue()
    }

    /**
     * #244 (bugfix 1a), ported to the page by #267: the caret snap fires only
     * on REAL text/caret changes — a foreign re-layout (keyboard toggle, a
     * rotation, any window resize) must never yank the page back to the caret
     * line, the defect that made the expanded text unreachable ("ich scrolle
     * hoch und die Stelle läuft mir weg").
     */
    @Test
    @org.robolectric.annotation.Config(qualifiers = "w412dp-h892dp")
    fun `the caret snap ignores a foreign re-layout and follows only real changes`() {
        seed("filler", longText(40))
        val activity = launch()
        activity.showNewest()
        // #270 finding 13: the entry rests collapsed — the caret policy tests
        // the OPEN field, so an owner action opens it first.
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        val raw = activity.raw()
        val page = activity.page()
        idle() // the initial layout pass — the first snap followed the caret

        // The user scrolls up to read: the caret-follow state is unchanged.
        page.scrollTo(0, 0)
        activity.scrollRawToCaretForTest() // a foreign re-layout fires the hook
        assertThat(page.scrollY).isEqualTo(0)

        // A REAL caret change snaps again (the caret jumps to the end, the
        // newest line — during a dictation that is the wanted behaviour).
        raw.setSelection(0)
        activity.scrollRawToCaretForTest() // the caret change is followed
        raw.setSelection(raw.text().length)
        activity.scrollRawToCaretForTest()
        assertThat(page.scrollY).isGreaterThan(0)
    }

    @Test
    fun `a failed polish keeps the previous polished text`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "old polish")
        val activity = launch()
        activity.showNewest()
        activity.polishRunner = { _, _ -> Result.failure(java.io.IOException("offline")) }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(store.loadAll().last().polished).isEqualTo("old polish")
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_polish)).isTrue()
    }

    @Test
    fun `polish cannot start a second run in flight`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        val gate = CompletableDeferred<Result<TranscriptionPipeline.PolishResult>>()
        activity.polishRunner = { _, _ -> gate.await() }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_polish)).isFalse()
        // #213 icon wave: the in-flight state reads on the icon — dimmed while
        // the polish runs, full alpha once it settles (the text swap is gone
        // with the button's text).
        assertThat(activity.inBar<ImageButton>(R.id.raw_bar_top, R.id.raw_bar_polish).alpha)
            .isEqualTo(polishInFlightAlpha)
        // #302 Q10: the star rotates while a polish runs.
        assertThat(activity.isPolishRotationRunning()).isTrue()

        gate.complete(Result.success(TranscriptionPipeline.PolishResult("done")))
        idle()

        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_polish)).isTrue()
        assertThat(activity.inBar<ImageButton>(R.id.raw_bar_top, R.id.raw_bar_polish).alpha)
            .isEqualTo(1f)
        assertThat(activity.isPolishRotationRunning()).isFalse()
        assertThat(activity.inBar<ImageButton>(R.id.raw_bar_top, R.id.raw_bar_polish).rotation)
            .isEqualTo(0f)
    }

    /** #302 Q10: an idempotent updateChrome while polishing never restarts the star. */
    @Test
    fun `updateChrome while polishing keeps the rotation running`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        val gate = CompletableDeferred<Result<TranscriptionPipeline.PolishResult>>()
        activity.polishRunner = { _, _ -> gate.await() }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()
        assertThat(activity.isPolishRotationRunning()).isTrue()

        // A raw-field text change runs updateChrome again — must not restart.
        activity.raw().setText("raw text, while polishing")
        idle()
        assertThat(activity.isPolishRotationRunning()).isTrue()

        gate.complete(Result.failure(java.io.IOException("offline")))
        idle()
        assertThat(activity.isPolishRotationRunning()).isFalse()
        assertThat(activity.inBar<ImageButton>(R.id.raw_bar_top, R.id.raw_bar_polish).rotation)
            .isEqualTo(0f)
    }

    // ---- #271/#305: the summary is a polish artifact ---------------------

    /**
     * #305: one ✦ run = ONE combined polish+summary request, written in ONE
     * store call and shown on the when-line.
     */
    @Test
    fun `one polish run asks for the summary of the polished text and stores both`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        val seen = mutableListOf<String>()
        activity.polishRunner = { text, _ ->
            seen += text
            Result.success(TranscriptionPipeline.PolishResult("polished text", "the headline"))
        }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        // The one runner receives the raw text and returns both parts.
        assertThat(seen).containsExactly("raw text")
        val saved = store.loadAll().last()
        assertThat(saved.polished).isEqualTo("polished text")
        assertThat(saved.summary).isEqualTo("the headline")
        // The spinner was seeded from the (empty) global target — null is the
        // keep-language value and is a legit summary language.
        assertThat(saved.summaryLanguage).isNull()
        // The when-line leads with the headline: "KF (HH:mm · 2 words)".
        assertThat(activity.stamp()).startsWith("the headline (")
        assertThat(activity.stamp()).endsWith("· 2 words)")
    }

    /** #305: every ✦ asks for a fresh summary — no stored-summary reuse. */
    @Test
    fun `a second polish in the same language asks again and stores the fresh summary`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        var runs = 0
        activity.polishRunner = { _, _ ->
            runs++
            Result.success(TranscriptionPipeline.PolishResult("polished text", "headline $runs"))
        }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(runs).isEqualTo(2)
        assertThat(store.loadAll().last().summary).isEqualTo("headline 2")
    }

    /** A spinner change makes the stored headline stale — the next ✦ renews it. */
    @Test
    fun `changing the language asks for a fresh summary`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        val seen = mutableListOf<String>()
        activity.polishRunner = { _, language ->
            seen += language ?: "keep"
            Result.success(
                TranscriptionPipeline.PolishResult("polished text", "headline ${seen.size}")
            )
        }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()
        activity.clickLanguageRowIn(R.id.raw_bar_top, languagePosition("English"))
        // #302 Q6: a spinner change keeps the summary on the line …
        assertThat(activity.stamp()).contains("headline 1")
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(seen).containsExactly("keep", "English").inOrder()
        val saved = store.loadAll().last()
        assertThat(saved.summary).isEqualTo("headline 2")
        assertThat(saved.summaryLanguage).isEqualTo("English")
        assertThat(activity.stamp()).startsWith("headline 2 (")
    }

    /** #305 F1: a failed run writes nothing — old polished text AND old summary stay. */
    @Test
    fun `a failed polish asks for no summary`() {
        val store = seed("filler", "raw text")
        store.applyPolish(store.loadAll().last().id, "old polish", "old headline", "English")
        val activity = launch()
        activity.showNewest()
        var runs = 0
        activity.polishRunner = { _, _ ->
            runs++
            Result.failure(java.io.IOException("offline"))
        }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(runs).isEqualTo(1)
        // The store is untouched (plan N1/F1): the old headline stays valid
        // over the old polished text.
        val saved = store.loadAll().last()
        assertThat(saved.summary).isEqualTo("old headline")
        assertThat(saved.summaryLanguage).isEqualTo("English")
        assertThat(saved.polished).isEqualTo("old polish")
    }

    /** #305 F1: a missing summary keeps the polish, stores no headline, says nothing. */
    @Test
    fun `a failed summary keeps the polish and shows no toast`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        activity.polishRunner = { _, _ ->
            Result.success(TranscriptionPipeline.PolishResult("polished text", null))
        }
        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        val saved = store.loadAll().last()
        assertThat(saved.polished).isEqualTo("polished text")
        assertThat(saved.summary).isNull()
        assertThat(saved.summaryLanguage).isNull()
        // The summary is the optional part — no error message for it. The
        // polish result still auto-copies (the legitimate "Copied to
        // clipboard" confirmation, a system toast since #333).
        assertThat(org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
            .isEqualTo("Copied to clipboard")
        assertThat(activity.stamp()).doesNotContain("(")
    }

    /** A blank headline from the model is stored as "no summary", never `""`. */
    @Test
    fun `a blank summary from the model is stored as none`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        activity.polishRunner = { _, _ ->
            Result.success(TranscriptionPipeline.PolishResult("polished text", "   "))
        }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        val saved = store.loadAll().last()
        assertThat(saved.polished).isEqualTo("polished text")
        assertThat(saved.summary).isNull()
    }

    /** #305 F2: a run without a summary deletes a previously stored headline. */
    @Test
    fun `a polish result without a summary clears the previous headline`() {
        val store = seed("filler", "raw text")
        store.applyPolish(store.loadAll().last().id, "old polish", "old headline", "English")
        val activity = launch()
        activity.showNewest()
        activity.polishRunner = { _, _ ->
            Result.success(TranscriptionPipeline.PolishResult("polished text", null))
        }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        val saved = store.loadAll().last()
        assertThat(saved.polished).isEqualTo("polished text")
        assertThat(saved.summary).isNull()
        assertThat(saved.summaryLanguage).isNull()
        assertThat(activity.stamp()).doesNotContain("old headline")
    }

    /** #305: a raw edit keeps the headline in the store and on the line. */
    @Test
    fun `a raw edit keeps the summary in the store and on the line`() {
        val store = seed("filler", "raw text")
        store.applyPolish(store.loadAll().last().id, "polished text", "the headline", null)
        val activity = launch()
        activity.showNewest()
        assertThat(activity.stamp()).startsWith("the headline (")
        val raw = activity.raw()

        raw.setText("raw text, edited")
        // The field-leave path commits immediately (the debounce needs 500 ms).
        raw.onFocusChangeListener.onFocusChange(raw, false)
        idle()

        assertThat(store.loadAll().last().summary).isEqualTo("the headline")
        assertThat(activity.stamp()).startsWith("the headline (")
    }

    /**
     * #305: an edit followed IMMEDIATELY by the ✦ — inside the 500 ms draft
     * debounce, without leaving the field — runs on the edited raw and writes a
     * fresh headline; the previous headline never survives as the result.
     */
    @Test
    fun `a raw edit right before polish does not reuse the stale headline`() {
        val store = seed("filler", "raw text")
        store.applyPolish(store.loadAll().last().id, "old polish", "old headline", null)
        val activity = launch()
        activity.showNewest()
        var runs = 0
        activity.polishRunner = { text, _ ->
            runs++
            Result.success(
                TranscriptionPipeline.PolishResult("polished text", "fresh headline for $text")
            )
        }

        activity.raw().setText("raw text, edited")
        // No focus-leave and no typing pause — straight to the ✦.
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(runs).isEqualTo(1)
        val saved = store.loadAll().last()
        assertThat(saved.raw).isEqualTo("raw text, edited")
        assertThat(saved.polished).isEqualTo("polished text")
        assertThat(saved.summary).isEqualTo("fresh headline for raw text, edited")
    }

    /**
     * #256: the caption row's copy button is gone — the Raw bars carry the
     * affordance (`raw_bar_copy`), the visible raw text is what they deliver.
     */
    @Test
    fun `the copy button delivers the visible field`() {
        seed("filler", "copy me")
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_copy)

        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
        assertThat(clipboard.primaryClip?.getItemAt(0)?.text.toString()).isEqualTo("copy me")
    }

    @Test
    fun `a changed field losing focus delivers itself, an unchanged one does not`() {
        seed("filler", "original")
        val activity = launch()
        activity.showNewest()
        val raw = activity.raw()
        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)

        // unchanged → nothing delivered
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("sentinel", "sentinel"))
        raw.onFocusChangeListener.onFocusChange(raw, false)
        assertThat(clipboard.primaryClip?.getItemAt(0)?.text.toString()).isEqualTo("sentinel")

        // changed → delivered
        raw.setText("edited text")
        raw.onFocusChangeListener.onFocusChange(raw, false)
        assertThat(clipboard.primaryClip?.getItemAt(0)?.text.toString()).isEqualTo("edited text")
    }

    @Test
    fun `the settings button opens the existing settings screen`() {
        val activity = launch()

        activity.click(R.id.workbench_settings)

        val next = org.robolectric.Shadows.shadowOf(activity).nextStartedActivity
        assertThat(next.component?.className).isEqualTo(SettingsActivity::class.java.name)
    }

    @Test
    fun `the fifo depth comes from the settings store`() {
        SettingsStore(context).workbenchFifoSize = 2
        val store = DictationStore(context, fifoSize = { SettingsStore(context).workbenchFifoSize })
        repeat(3) { store.append("d-$it") }

        assertThat(store.loadAll().map { it.raw }).containsExactly("d-1", "d-2")
    }

    @Test
    fun `a rotated screen starts on a fresh compose slot and keeps the typed entry`() {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java).setup()
        controller.get().raw().setText("typed before rotation")

        controller.pause().stop().destroy()
        val recreated = Robolectric.buildActivity(WorkbenchActivity::class.java).setup().get()

        assertThat(DictationStore(context).loadAll().map { it.raw })
            .containsExactly("typed before rotation")
        assertThat(recreated.position()).isEqualTo("new")
        assertThat(recreated.raw().text()).isEmpty()
    }

    /**
     * #210: a REAL rotation saves the instance state, and the recreated screen
     * must come back on the page the user was on — a cold start (process death,
     * no state) keeps the compose-slot fallback of the test above.
     */
    @Test
    fun `a rotation restores the shown stored page`() {
        seed("older", "the edited dictation")
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        val activity = controller.setup().get().also { idle() }
        activity.showNewest()
        assertThat(activity.position()).isEqualTo("2 / 2")
        assertThat(activity.raw().text()).isEqualTo("the edited dictation")

        val saved = Bundle()
        controller.pause().stop()
        controller.saveInstanceState(saved)
        controller.destroy()
        val reborn = Robolectric.buildActivity(WorkbenchActivity::class.java)
        reborn.get().ioDispatcher = Dispatchers.Unconfined
        val recreated = reborn.create(saved).start().resume().visible().get().also { idle() }

        assertThat(recreated.position()).isEqualTo("2 / 2")
        assertThat(recreated.raw().text()).isEqualTo("the edited dictation")
    }

    /**
     * #210: the IME can auto-resume the paused take BEFORE the recreated
     * screen attaches its listener — the StateChanged→RECORDING event is gone.
     * The attach self-heal must still target the RESTORED stored page, never a
     * new dictation.
     */
    @Test
    fun `a take already recording at attach targets the restored page`() {
        seed("filler", "first")
        val controller = context.voiceSessionController
        // The Robolectric capture may throw; the state is what matters (#67).
        try {
            try {
                controller.start { }
            } catch (_: Throwable) {
            }
            assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)

            val builder = Robolectric.buildActivity(WorkbenchActivity::class.java)
            builder.get().ioDispatcher = Dispatchers.Unconfined
            val activity = builder.setup().get().also { idle() }
            activity.showNewest()

            val saved = Bundle()
            builder.pause().stop()
            builder.saveInstanceState(saved)
            builder.destroy()
            val reborn = Robolectric.buildActivity(WorkbenchActivity::class.java)
            reborn.get().ioDispatcher = Dispatchers.Unconfined
            val recreated = reborn.create(saved).start().resume().visible().get().also { idle() }

            recreated.raw().setText("first dictated")
            recreated.onTranscriptArrived("dictated")

            assertThat(DictationStore(context).loadAll().map { it.raw })
                .containsExactly("filler", "first dictated")
        } finally {
            controller.cancel()
        }
    }

    // ------------------------------------------------ #188: the merged ring

    /**
     * #185's "an empty journal shows the hint and no rows", carried over: an
     * empty journal adds nothing to the ring and keeps the entry page.
     */
    @Test
    fun `an empty journal adds no page to the ring`() {
        val activity = launch()

        assertThat(activity.position()).isEqualTo("new")
        assertThat(activity.enabled(R.id.workbench_prev)).isFalse()
        assertThat(activity.enabled(R.id.workbench_next)).isFalse()
        assertThat(activity.visible(R.id.workbench_leftover_actions)).isFalse()
        assertThat(activity.stamp()).isEmpty()
    }

    @Test
    fun `a leftover page shows the status block instead of the buttons (#375)`() {
        seedLeftover()
        val activity = launch()

        activity.showNewest()

        assertThat(activity.position()).isEqualTo("1 / 1")
        // the when-line: the start plus seconds and fragments ONLY (#375 Q1)
        assertThat(activity.stamp()).contains("7 s")
        assertThat(activity.stamp()).contains("1 fragment")
        assertThat(activity.stamp()).doesNotContain("STT token rejected")
        // the status block carries the reason once, as `problem: `
        assertThat(activity.visible(R.id.workbench_leftover_status)).isTrue()
        assertThat(activity.statusTitle()).isEqualTo("Not yet healed")
        assertThat(activity.statusBody()).contains("not tried yet")
        assertThat(activity.statusBody()).contains("problem: STT token rejected")
        assertThat(activity.statusBody())
            .contains("Upon healing, the dictation will get put onto the ring.")
        // an unfinished leftover offers no actions at all
        assertThat(activity.visible(R.id.workbench_leftover_actions)).isFalse()
        assertThat(activity.visible(R.id.workbench_restore_text)).isFalse()
        assertThat(activity.raw().text()).isEmpty()
        assertThat(activity.raw().isEnabled).isFalse()
        assertThat(activity.raw().isFocusable).isFalse()
        assertThat(activity.raw().requestFocus()).isFalse()
        assertThat(activity.findViewById<TextView>(R.id.workbench_empty_hint).text.toString())
            .isEqualTo("Not transcribed yet — it heals by itself; a new dictation is always possible")
    }

    @Test
    fun `the status block shows the last-try stamp once the healer tried (#375)`() {
        seedLeftover()
        journal.markReplayAttempt(leftoverSession)
        val activity = launch()

        activity.showNewest()

        assertThat(activity.statusBody()).doesNotContain("not tried yet")
        assertThat(Regex("last try: \\d{2}:\\d{2},").containsMatchIn(activity.statusBody())).isTrue()
    }

    /**
     * #375 fix round 1 (owner request 2027-01-02): a tap on the leftover
     * status block forces a heal try-round through the app's ONE wake entry —
     * the block is clickable exactly where it is bound for an unfinished
     * leftover; a completed leftover shows no block and has no listener.
     */
    @Test
    fun `tapping the leftover status block wakes the healer once with leftover-tap (#375)`() {
        val testApp = context as TestPolishedRecognitionApp
        seedLeftover()
        val activity = launch()
        activity.showNewest()
        testApp.clearWakeTriggers()

        activity.click(R.id.workbench_leftover_status)

        assertThat(testApp.wakeTriggers).containsExactly("leftover-tap")
    }

    @Test
    fun `a completed leftover shows no status block and carries no tap target (#375)`() {
        seedLeftover(completed = true)
        val activity = launch()

        activity.showNewest()

        assertThat(activity.visible(R.id.workbench_leftover_status)).isFalse()
        assertThat(activity.findViewById<View>(R.id.workbench_leftover_status).hasOnClickListeners())
            .isFalse()
    }

    @Test
    fun `navigating from a leftover to a stored page restores the editable field`() {
        // the leftover is seeded FIRST, so it is the older page (and its session
        // id orders before any dictation id on a same-millisecond tie)
        seedLeftover()
        val store = seed("stored text")
        val activity = launch()
        activity.showNewest()
        // #270 finding 13: the entry rests collapsed — an owner action opens
        // the field whose editability the navigation then has to RESTORE.
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        activity.click(R.id.workbench_prev)
        assertThat(activity.raw().isEnabled).isFalse()

        activity.click(R.id.workbench_prev)

        assertThat(activity.position()).isEqualTo("2 / 2")
        assertThat(activity.raw().isEnabled).isTrue()
        assertThat(activity.raw().isFocusable).isTrue()
        assertThat(activity.raw().text()).isEqualTo("stored text")
        assertThat(store.loadAll().map { it.raw }).containsExactly("stored text")
    }

    @Test
    fun `a delivery while a leftover page is shown creates a new dictation`() {
        seedLeftover()
        val activity = launch()
        activity.showNewest()
        val raw = activity.raw()

        activity.onRecordingStarted()
        activity.onTranscriptArrived("diktiert")

        // the leftover page cannot take an edit — the transcript becomes a page
        assertThat(DictationStore(context).loadAll().map { it.raw }).containsExactly("diktiert")
        assertThat(raw.text()).isEqualTo("diktiert")
        assertThat(activity.position()).isEqualTo("2 / 2")
        assertThat(journal.recoverableSessions().map { it.sessionId })
            .containsExactly(leftoverSession)
    }

    @Test
    fun `the position label counts stored and leftover pages`() {
        seed("eins", "zwei")
        seedLeftover()
        val activity = launch()

        // walk the whole ring: three pages, exactly one of them a leftover
        // (the leftover MARKER is its action row — the field's enabled state
        // says "collapsed or read-only", never "leftover", since #270 finding 13)
        val labels = mutableListOf<String>()
        var leftoverPages = 0
        activity.showNewest()
        repeat(3) {
            labels += activity.position()
            if (activity.visible(R.id.workbench_leftover_status)) leftoverPages++
            activity.click(R.id.workbench_prev)
        }

        assertThat(labels).containsExactly("3 / 3", "2 / 3", "1 / 3").inOrder()
        assertThat(leftoverPages).isEqualTo(1)
    }

    /**
     * #185/#375: a completed session offers the stored text — and nothing else.
     * Q5: no status block, no Dismiss, and the reason left the when-line.
     */
    @Test
    fun `a completed leftover offers restore only - no status block, no dismiss (#375)`() {
        seedLeftover(failureClass = null, completed = true)
        val activity = launch()
        activity.showNewest()

        assertThat(activity.visible(R.id.workbench_restore_text)).isTrue()
        assertThat(activity.enabled(R.id.workbench_restore_text)).isTrue()
        assertThat(activity.visible(R.id.workbench_leftover_actions)).isTrue()
        assertThat(activity.visible(R.id.workbench_leftover_status)).isFalse()
        assertThat(activity.visible(R.id.workbench_dismiss_damaged)).isFalse()
        assertThat(activity.stamp()).doesNotContain("transcribed — text available")
        // the reworded hint carries the statement instead of the when-line
        assertThat(activity.findViewById<TextView>(R.id.workbench_empty_hint).text.toString())
            .isEqualTo("Transcribed — restore the text to the Workbench.")

        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()
        activity.click(R.id.workbench_restore_text)
        idle()

        assertThat(DictationStore(context).loadAll().map { it.raw }).containsExactly("fertiger Text")
        assertThat(activity.raw().text()).isEqualTo("fertiger Text")
        assertThat(journal.recoverableSessions()).isEmpty()
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo("Text restored to the Workbench")
    }

    /**
     * #219: the device's zombie — a completed session with no stored text. It
     * can never be restored or re-run, so the scan DELETES it (owner decision,
     * not hidden): the dir is gone and it never becomes a page.
     */
    @Test
    fun `a completed leftover with no stored text is pruned from the scan`() {
        val zombie = "20260101-1400-dddddddd"
        seedZombie(zombie)
        val activity = launch()

        // pruned, not hidden: the journal dir is gone, the ring stays empty
        assertThat(journal.sessionDir(zombie).exists()).isFalse()
        assertThat(journal.recoverableSessions()).isEmpty()
        assertThat(activity.position()).isEqualTo("new")
        assertThat(activity.visible(R.id.workbench_leftover_actions)).isFalse()
        assertThat(activity.stamp()).isEmpty()
    }

    /**
     * #219: the prune is narrow — a completed session WITH text (Restore's
     * contract) and an interrupted session (a re-run is possible) survive
     * the very scan that removes the zombie.
     */
    @Test
    fun `the scan prunes only completed zombies - completed-with-text and interrupted stay`() {
        val interrupted = "20260101-1500-eeeeeeee"
        val completed = "20260101-1600-ffffffff"
        val zombie = "20260101-1700-99999999"
        seedLeftover(sessionId = interrupted, failureClass = null)
        seedLeftover(sessionId = completed, failureClass = null, completed = true)
        seedZombie(zombie)
        val activity = launch()
        idle()

        assertThat(journal.sessionDir(interrupted).exists()).isTrue()
        assertThat(journal.sessionDir(completed).exists()).isTrue()
        assertThat(journal.sessionDir(zombie).exists()).isFalse()
        assertThat(journal.recoverableSessions().map { it.sessionId })
            .containsExactly(interrupted, completed)

        activity.showNewest()
        assertThat(activity.position()).isEqualTo("2 / 2")
    }

    // --- #339: damaged files are pages, not silent disappearances ---

    private fun dictationDir() =
        File(context.filesDir, DictationStore.DIR_NAME).apply { mkdirs() }

    private fun seedDamagedJson(
        fileName: String = "20260101-1201-deadbeef.json",
        body: String = "{not json",
        mtime: Long = System.currentTimeMillis() - 60_000
    ): File = File(dictationDir(), fileName).also {
        it.writeText(body, Charsets.UTF_8)
        it.setLastModified(mtime)
    }

    @Test
    fun `a damaged file is a read-only page with its reason, hint and dismiss only`() {
        seed("kept text")
        seedDamagedJson()
        val activity = launch()

        activity.showNewest()
        assertThat(activity.position()).isEqualTo("2 / 2")
        activity.click(R.id.workbench_prev)

        assertThat(activity.position()).isEqualTo("1 / 2")
        assertThat(activity.raw().text()).isEmpty()
        assertThat(activity.raw().isEnabled).isFalse()
        assertThat(activity.raw().isFocusable).isFalse()
        assertThat(activity.raw().requestFocus()).isFalse()
        assertThat(activity.stamp()).contains("damaged")
        assertThat(activity.stamp()).contains("could not be read")
        assertThat(activity.findViewById<TextView>(R.id.workbench_empty_hint).text.toString())
            .isEqualTo("Could not be loaded — the file is damaged or incomplete. Dismiss to delete it.")
        assertThat(activity.visible(R.id.workbench_leftover_actions)).isTrue()
        // #375: a damaged page carries no status block
        assertThat(activity.visible(R.id.workbench_leftover_status)).isFalse()
        assertThat(activity.visible(R.id.workbench_restore_text)).isFalse()
        assertThat(activity.visible(R.id.workbench_restore_temp)).isFalse()
        assertThat(activity.visible(R.id.workbench_dismiss_damaged)).isTrue()
        assertThat(activity.enabled(R.id.workbench_dismiss_damaged)).isTrue()
        // no text action, no language choice — the page carries no text
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_language)).isFalse()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_polish)).isFalse()
    }

    @Test
    fun `dismissing a damaged file asks first, then deletes the file and drops the page`() {
        seed("kept text")
        val damaged = seedDamagedJson()
        val activity = launch()
        activity.showNewest()
        activity.click(R.id.workbench_prev)

        activity.click(R.id.workbench_dismiss_damaged)
        idle()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()!!
        assertThat(dialog.isShowing).isTrue()
        assertThat(damaged.isFile).isTrue()
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        idle()

        assertThat(damaged.exists()).isFalse()
        assertThat(DictationStore(context).loadDamaged()).isEmpty()
        assertThat(activity.position()).isEqualTo("new")
        assertThat(activity.visible(R.id.workbench_leftover_actions)).isFalse()
    }

    @Test
    fun `a parseable temp file is a restorable page and Restore turns it into a dictation`() {
        seed("kept text")
        val id = "20260101-1205-restore1"
        val temp = File(dictationDir(), "$id.json.tmp").also {
            it.writeText(
                """{"id":"$id","raw":"restored text","createdAtMs":5000,"updatedAtMs":5000}""",
                Charsets.UTF_8
            )
            it.setLastModified(System.currentTimeMillis() - 60_000)
        }
        val activity = launch()
        activity.showNewest()
        activity.click(R.id.workbench_prev)

        assertThat(activity.position()).isEqualTo("1 / 2")
        assertThat(activity.visible(R.id.workbench_restore_temp)).isTrue()
        assertThat(activity.enabled(R.id.workbench_restore_temp)).isTrue()
        assertThat(activity.visible(R.id.workbench_dismiss_damaged)).isTrue()
        assertThat(activity.findViewById<TextView>(R.id.workbench_empty_hint).text.toString())
            .isEqualTo("An interrupted save can be restored. Restore to keep it.")
        assertThat(activity.stamp()).contains("interrupted save")

        activity.click(R.id.workbench_restore_temp)
        idle()

        assertThat(temp.exists()).isFalse()
        val restored = File(dictationDir(), "$id.json")
        assertThat(restored.isFile).isTrue()
        assertThat(DictationStore(context).loadDamaged()).isEmpty()
        assertThat(activity.position()).isNotEqualTo("new")
        assertThat(activity.raw().text()).isEqualTo("restored text")
        assertThat(activity.visible(R.id.workbench_leftover_actions)).isFalse()
        // the restored page is an editable stored dictation again
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        assertThat(activity.raw().isEnabled).isTrue()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_language)).isTrue()
    }

    @Test
    fun `entering the workbench with damaged files shows the notice once per process`() {
        seed("kept text")
        seedDamagedJson("20260101-1201-deadbeef.json")
        seedDamagedJson("20260101-1202-deadbeef.json")
        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()

        launch()

        assertThat(Toasts.pendingTexts())
            .containsExactly("2 dictations could not be loaded")

        // a second entry in the same process stays silent
        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()
        launch()

        assertThat(Toasts.pendingTexts()).isEmpty()
    }

    @Test
    fun `a single damaged file names the count in the singular`() {
        seedDamagedJson()
        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()

        launch()

        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo("1 dictation could not be loaded")
    }

    @Test
    fun `a file with an empty raw and a clean ring show no damaged notice and no page`() {
        val store = seed("kept text")
        store.updateRaw(store.loadAll().single().id, "")
        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()

        val activity = launch()
        idle()

        assertThat(Toasts.pendingTexts()).isEmpty()
        assertThat(activity.position()).isEqualTo("new")
        assertThat(activity.visible(R.id.workbench_leftover_actions)).isFalse()
    }

    @Test
    fun `a rotation restores the shown damaged page`() {
        seed("kept text")
        seedDamagedJson()
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        val activity = controller.setup().get().also { idle() }
        activity.showNewest()
        activity.click(R.id.workbench_prev)
        assertThat(activity.position()).isEqualTo("1 / 2")

        val saved = Bundle()
        controller.pause().stop()
        controller.saveInstanceState(saved)
        controller.destroy()
        val reborn = Robolectric.buildActivity(WorkbenchActivity::class.java)
        reborn.get().ioDispatcher = Dispatchers.Unconfined
        val recreated = reborn.create(saved).start().resume().visible().get().also { idle() }

        assertThat(recreated.position()).isEqualTo("1 / 2")
        assertThat(recreated.raw().isEnabled).isFalse()
        assertThat(recreated.visible(R.id.workbench_dismiss_damaged)).isTrue()
    }

    @Test
    fun `a delivery while a damaged page is shown creates a new dictation`() {
        seedDamagedJson()
        val activity = launch()
        activity.showNewest()

        activity.onRecordingStarted()
        activity.onTranscriptArrived("diktiert")

        assertThat(DictationStore(context).loadAll().map { it.raw }).containsExactly("diktiert")
        assertThat(activity.position()).isEqualTo("2 / 2")
        assertThat(DictationStore(context).loadDamaged()).hasSize(1)
    }

    /**
     * #226/#375: a healer run is fully silent — no toast on failure (or
     * success); the page stays with the last-try instant and the problem label
     * in its status block. The only visible effect of healing is the page
     * disappearing.
     */
    @Test
    fun `a failed run is silent - no toast, no page jump`() {
        seedLeftover()
        val activity = launch()
        activity.showNewest()

        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()
        context.recoveryCoordinator.onFinished!!.invoke(
            RecoveryCoordinator.Outcome(
                recovered = 0,
                failures = listOf(RecoveryCoordinator.Failure(leftoverSession, "HTTP 500")),
                skipped = 0
            )
        )
        idle()

        assertThat(Toasts.pendingTexts()).isEmpty()
        // the page the user was reading stays exactly where it is
        assertThat(activity.position()).isEqualTo("1 / 1")
    }

    /**
     * #226/#375: a recorded replay failure is the freshest fact — the status
     * block's problem label shows it INSTEAD of the class reason (the class
     * only says why the PROVIDER refused; the replay failure says why the
     * re-run could not even ask).
     */
    @Test
    fun `a recorded replay failure is the status block's problem label`() {
        seedLeftover(failureClass = "AUTH")
        journal.markReplayFailure(leftoverSession, "fragment 0: journal audio is missing")

        val activity = launch()
        activity.showNewest()

        assertThat(activity.statusBody())
            .contains("problem: recovery failed: fragment 0: journal audio is missing")
        assertThat(activity.statusBody()).doesNotContain("STT token rejected")
        assertThat(activity.stamp()).doesNotContain("recovery failed")
    }

    // ------------------------------------------- #375: the wake-up triggers

    private val testApp get() = context as TestPolishedRecognitionApp

    @Test
    fun `entering the workbench wakes the healer through the app entry point (#375)`() {
        testApp.clearWakeTriggers()

        launch()

        assertThat(testApp.wakeTriggers).contains("workbench-rescan")
    }

    @Test
    fun `a clean delivery on the workbench wakes the healer - a rescue does not (#375)`() {
        val activity = launch()
        testApp.clearWakeTriggers()

        activity.onCompletedEvent(
            VoiceSessionController.Event.Completed(result = Result.success("Hallo"))
        )
        assertThat(testApp.wakeTriggers).contains("workbench-delivered")

        testApp.clearWakeTriggers()
        activity.onCompletedEvent(
            VoiceSessionController.Event.Completed(
                result = Result.success("Hallo"),
                partial = VoiceSessionController.Event.PartialInfo(
                    failedIndex = 1,
                    chunkCount = 2
                )
            )
        )
        assertThat(testApp.wakeTriggers).isEmpty()
    }

    // --------------------------------------------- #262: the live word count

    /**
     * #262: the when-line's second part counts Raw — the page shows the same
     * number the owner's sketch had ("14:31 180 words"), and the time tier
     * keeps its place in front of it.
     */
    @Test
    fun `a stored page counts its raw words on the when-line`() {
        seed("filler", "Wie mache ich auf apple ipconfig slash flush dns?")
        val activity = launch()

        activity.showNewest()

        assertThat(activity.stamp()).endsWith("· 9 words")
    }

    /**
     * #262: the count is LIVE — the Raw field's text watcher runs updateChrome,
     * which rebinds the line, so deleting a word lowers the number at once.
     * On the compose slot there is no instant, so the line carries the count
     * alone.
     */
    @Test
    fun `the compose slot shows only the word count and follows typing`() {
        val activity = launch()

        activity.raw().setText("one two three")
        idle()
        assertThat(activity.stamp()).isEqualTo("3 words")

        activity.raw().setText("one two")
        idle()
        assertThat(activity.stamp()).isEqualTo("2 words")
    }

    /** #262: the plural's "one" reads as a word, not as a statistic. */
    @Test
    fun `a single word reads one word`() {
        val activity = launch()

        activity.raw().setText("Hallo")
        idle()

        assertThat(activity.stamp()).isEqualTo("one word")
    }

    /**
     * #262: the source is Raw — a page that carries both texts counts its Raw,
     * never the polished one. (The issue's fallback "Raw empty → Polished"
     * cannot be fixtured through the ring: `DictationStore.read` drops entries
     * whose raw is blank, so every stored page has Raw text. The fallback
     * stays as the guard the issue asked for.)
     */
    @Test
    fun `the count follows raw and not polished`() {
        val store = seed("filler", "one two")
        val id = store.loadAll().last().id
        store.updatePolished(id, "alpha beta gamma delta")
        val activity = launch()

        activity.showNewest()

        assertThat(activity.stamp()).endsWith("· 2 words")
    }

    // ---------------------------------------- #255: the bar rules and matrix

    /**
     * #302: ONE bar remains (`raw_bar_top`) and the divider; both are visible
     * in every expanded/collapsed state. The bottom bar is gone.
     */
    @Test
    fun `the one bar and the divider stay visible in every state`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()

        fun assertBarAndDivider(state: String) {
            for (bar in listOf(
                R.id.raw_bar_top,
                R.id.workbench_field_divider,
            )) {
                assertWithMessage("$state: bar/divider $bar must stay visible (#302)")
                    .that(activity.visible(bar)).isTrue()
            }
        }

        assertBarAndDivider("raw collapsed, polished collapsed")

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        assertThat(activity.visible(R.id.workbench_raw)).isTrue()
        assertBarAndDivider("raw expanded, polished collapsed")

        activity.findViewById<View>(R.id.workbench_polished_preview).performClick()
        assertThat(activity.visible(R.id.workbench_polished)).isTrue()
        assertBarAndDivider("raw expanded, polished expanded")

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()
        assertBarAndDivider("raw collapsed, polished expanded")
    }

    /**
     * #302: the Polished field ends the page and the root carries only the
     * scroll; the bottom bar and the spacer are gone. The ONE top bar is the
     * sticky target and is lifted above the field it covers.
     */
    @Test
    fun `the polished field ends the page and the root carries only the scroll`() {
        val activity = launch()

        val content = activity.findViewById<View>(R.id.workbench_content)
        val scroll = activity.findViewById<android.view.ViewGroup>(R.id.workbench_scroll)
        val root = activity.findViewById<View>(R.id.workbench_root) as android.view.ViewGroup
        val polished = activity.findViewById<View>(R.id.workbench_polished)
        val contentGroup = content as android.view.ViewGroup

        assertThat(polished.parent).isEqualTo(content)
        assertThat(content.parent).isEqualTo(scroll)
        assertThat(contentGroup.getChildAt(contentGroup.childCount - 1)).isEqualTo(polished)
        assertThat(root.childCount).isEqualTo(1)
        assertThat(root.getChildAt(0)).isEqualTo(scroll)
        assertThat(activity.resources.getIdentifier("polished_bar_bottom", "id", activity.packageName)).isEqualTo(0)
        assertThat(activity.resources.getIdentifier("workbench_bottom_spacer", "id", activity.packageName)).isEqualTo(0)
        assertThat(activity.findViewById<View>(R.id.raw_bar_top).elevation).isGreaterThan(0f)
    }

    /**
     * #302 Q8: the ONE copy button copies the polished text when present.
     */
    @Test
    fun `the copy button prefers the polished text`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "copy me twice")
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_copy)

        assertThat(clipboardText()).isEqualTo("copy me twice")
    }

    // ------------------------------------------- #253: the access button

    /**
     * #253/#291: a tap on the ONE Raw access button (in `raw_bar_top`)
     * switches its field, and without the keyboard: the collapse disables the
     * Raw field, so nothing can take focus and raise the IME. #288: the
     * Polished field has no access button (a tap on its text toggles it).
     */
    @Test
    fun `the raw access button toggles the raw field`() {
        // The section STARTS COLLAPSED (the entry rests, #270 finding 13).
        // The open marker is the FIELD's own area (#255: the bars never
        // switch, so bar visibility can no longer mark the state).
        val activity = launch()
        assertThat(activity.visible(R.id.workbench_raw))
            .isFalse() // the field rests collapsed before the tap

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        settle()

        assertWithMessage("a tap on the access button in raw_bar_top must expand the field")
            .that(activity.visible(R.id.workbench_raw)).isTrue()
    }

    /** #253: the same button collapses again — it is one toggle, not an opener. */
    @Test
    fun `the access button expands the field again`() {
        val activity = launch()

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        settle()
        assertThat(activity.visible(R.id.workbench_raw)).isTrue()
        // #255: the bars and the divider themselves never move.
        assertThat(activity.visible(R.id.workbench_field_divider)).isTrue()
        assertThat(activity.raw().isEnabled).isTrue()

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        settle()
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()
        assertThat(activity.visible(R.id.workbench_field_divider)).isTrue()
        assertThat(activity.raw().isEnabled).isFalse() // no focus, no keyboard
    }

    /**
     * #253/#291: the chevron rule in BOTH field states on the ONE Raw bar
     * (the pure rule itself is pinned in `FieldToggleTest`): collapsed `>`,
     * expanded `v` above the field. #288/#291: the Polished field has no
     * chevron left and the seam bar is gone.
     */
    @Test
    fun `the raw chevron points at the content in every state`() {
        val activity = launch()

        // #270 finding 13: the entry rests COLLAPSED in both sections.
        assertAccessChevrons(activity, rawExpanded = false)

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        settle()
        assertAccessChevrons(activity, rawExpanded = true)

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        settle()
        assertAccessChevrons(activity, rawExpanded = false)
    }

    /**
     * #270 finding 13: the ENTRY RESTS — onResume without a prior owner
     * action expands NOTHING and asks for NO keyboard: the requestKeyboard
     * seam counts zero across resume and window focus, both fields stay
     * collapsed (their bars remain — #255), and no focus is stolen.
     */
    @Test
    fun `onResume without a prior action rests - collapsed and no keyboard request`() {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        val activity = controller.create().get()
        val requests = mutableListOf<View>()
        activity.requestKeyboard = { requests += it }
        controller.start().resume().visible()
        idle()

        assertThat(requests).isEmpty()
        assertThat(activity.raw().hasFocus()).isFalse()
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()
        assertThat(activity.visible(R.id.workbench_polished)).isFalse()
        // #255/#291: every field's bar and the divider are on the page in every state.
        assertThat(activity.visible(R.id.raw_bar_top)).isTrue()
        assertThat(activity.visible(R.id.workbench_field_divider)).isTrue()
        assertThat(activity.resources.getIdentifier("polished_bar_bottom", "id", activity.packageName)).isEqualTo(0)
    }

    /**
     * #284: Back leaves no keyboard behind. The owner's state is the ＋ path:
     * Raw is open, the field holds focus and the IME is up — and because the
     * window uses `adjustNothing`, nothing in the layout reacts when the window
     * goes away. Pinned through Robolectric's `InputMethodManager` shadow: the
     * keyboard is reported visible before Back, gone after it, and the activity
     * is finishing. Without the override the first half still holds and the
     * second fails — Back falls straight through to `finish()`.
     */
    // #309/F3: the classic back path is the live one in this app (#284) and has
    // no non-deprecated API — the one justified test suppression.
    @Suppress("DEPRECATION")
    @Test
    fun `back drops the keyboard before the workbench leaves`() {
        val activity = launch()
        val imm = context.getSystemService(InputMethodManager::class.java)
        val ime = org.robolectric.Shadows.shadowOf(imm)

        // The owner's situation: ＋ opens Raw, focuses it and asks for the IME
        // through the production seam (the shadow IME reports it as visible).
        activity.click(R.id.workbench_new)
        idle()
        assertThat(activity.raw().hasFocus()).isTrue()
        assertThat(ime.isSoftInputVisible).isTrue()

        activity.onBackPressed()

        assertThat(activity.isFinishing).isTrue()
        assertThat(ime.isSoftInputVisible).isFalse()
        // #284: the second half — hiding the window alone cannot stop the
        // destination's bind from starting a fresh take. Back arms the
        // one-shot gate BEFORE it leaves; the IME consumes it on the next bind.
        assertThat(context.workbenchExitMs).isGreaterThan(0L)
    }

    /**
     * #253/#303: the tint comes from the bar's LAYOUT, not from code — the
     * access button wears exactly the ColorStateList of an action button of
     * its own bar (`?android:attr/textColorPrimary` since #295), on the
     * chevron (the only child left since #303).
     */
    @Test
    fun `the access buttons adopt the tint of their own bar`() {
        val activity = launch()

        val barId = R.id.raw_bar_top
        val expected = activity.inBar<ImageView>(barId, R.id.raw_bar_polish).imageTintList
        assertWithMessage("bar $barId: the action button carries no tint — the pin is vacuous")
            .that(expected).isNotNull()
        assertThat(activity.inBar<ImageView>(barId, R.id.field_toggle_chevron).imageTintList)
            .isSameInstanceAs(expected)
    }

    /**
     * #253/#303: the Raw bar's access button carries the Raw accessible name
     * and only the doubled chevron (the speech-bubble icon is gone; the
     * chevron scales to fill its 32-dp box).
     */
    @Test
    fun `the access buttons carry the name of their bar and the doubled chevron`() {
        val activity = launch()

        val barId = R.id.raw_bar_top
        val button = activity.inBar<View>(barId, R.id.raw_bar_toggle)
        assertWithMessage("bar $barId: the access button must be announced")
            .that(button.contentDescription?.toString())
            .isEqualTo("Collapse or expand the raw text")
        val chevron = activity.inBar<ImageView>(barId, R.id.field_toggle_chevron)
        assertWithMessage("the chevron scales up to its 32-dp box (#303)")
            .that(chevron.scaleType).isEqualTo(ImageView.ScaleType.FIT_CENTER)
        assertWithMessage("the chevron is doubled to 32dp (#303)")
            .that((chevron.layoutParams as ViewGroup.LayoutParams).width)
            .isEqualTo((32 * activity.resources.displayMetrics.density).toInt())
        assertWithMessage("only the chevron remains in the toggle (#303)")
            .that((activity.inBar<View>(barId, R.id.raw_bar_toggle) as ViewGroup).childCount)
            .isEqualTo(1)
    }

    /**
     * #253: [accessChevron] expectations as the RULE states them, written out
     * here so a silent change in `FieldToggle.rotation` cannot satisfy both
     * sides (the pure rule is pinned in `FieldToggleTest`).
     */
    private fun assertAccessChevrons(
        activity: WorkbenchActivity,
        rawExpanded: Boolean,
    ) {
        val barId = R.id.raw_bar_top
        val expected = if (rawExpanded) 0f else -90f
        val chevron = activity.inBar<ImageView>(barId, R.id.field_toggle_chevron)
        assertWithMessage(
            "bar $barId: chevron rotation with rawExpanded=$rawExpanded"
        ).that(chevron.rotation).isEqualTo(expected)
    }

    /** #253: lets the 200-ms chevron turn finish before the rotation is read. */
    private fun settle() =
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(java.time.Duration.ofMillis(FieldToggle.ROTATION_MS + 100))

    /**
     * #244 (R3/B9): the placeholder matrix, dynamic TOGETHER — both fields
     * collapsed and empty show BOTH placeholders; a filled Raw shows the
     * raw preview instead of its placeholder while Polished keeps its own.
     */
    @Test
    fun `the None-Yet placeholders follow the state matrix`() {
        seed("filler", "raw only")
        val activity = launch()
        activity.showNewest()

        // Both collapsed — the entry state (#270 finding 13). Raw carries
        // text: the raw PREVIEW, no raw placeholder.
        assertThat(activity.visible(R.id.workbench_raw_preview)).isTrue()
        assertThat(activity.visible(R.id.workbench_none_yet_raw)).isFalse()

        // Polished is already collapsed and empty: its placeholder stands
        // beside the raw preview.
        assertThat(activity.visible(R.id.workbench_none_yet_polished)).isTrue()
        assertThat(activity.visible(R.id.workbench_polished_preview)).isFalse()

        // Expand Polished: the placeholder leaves with it.
        activity.findViewById<View>(R.id.workbench_none_yet_polished).performClick()
        assertThat(activity.visible(R.id.workbench_none_yet_polished)).isFalse()
    }

    /** #244: the compose slot is a NORMAL page — both placeholders there. */
    @Test
    fun `the compose slot shows both placeholders when both fields collapse`() {
        val activity = launch()

        // #270 finding 13: the entry rests collapsed — the placeholders ARE
        // the entry state of the empty slot.
        assertThat(activity.previewText(R.id.workbench_none_yet_raw)).isEqualTo("Enter Text here.")
        assertThat(activity.previewText(R.id.workbench_none_yet_polished)).isEqualTo("No polished text available")
        assertThat(activity.visible(R.id.workbench_none_yet_raw)).isTrue()
        assertThat(activity.visible(R.id.workbench_none_yet_polished)).isTrue()
    }

    /**
     * #244 (R3/B9): a leftover page is the ONE exception without a
     * placeholder — the reason-aware hint stays the only empty statement
     * (`pitfalls/workbench.md`).
     */
    @Test
    fun `a leftover page shows no placeholder`() {
        seedLeftover()
        val activity = launch()
        activity.showNewest()

        // Collapsed (the entry state, #270 finding 13): a leftover page shows
        // no placeholder — the reason-aware hint is the one empty statement.
        assertThat(activity.visible(R.id.workbench_none_yet_raw)).isFalse()
        assertThat(activity.visible(R.id.workbench_none_yet_polished)).isFalse()
        assertThat(activity.findViewById<TextView>(R.id.workbench_empty_hint).text.toString())
            .isEqualTo("Not transcribed yet — it heals by itself; a new dictation is always possible")
    }

    /**
     * #244: the collapse commits the edit BEFORE the field is disabled — and
     * the D11b delivery still happens (the plan: a changed raw text IS
     * delivered by the focus loss the collapse causes).
     */
    @Test
    fun `a collapse delivers a changed raw text to the clipboard`() {
        val store = seed("filler", "original")
        val activity = launch()
        activity.showNewest()
        // #270 finding 13: the entry rests collapsed — the edit needs the
        // field open first; the COLLAPSE is the delivery trigger under test.
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        activity.raw().setText("edited text")

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        idle()

        assertThat(store.loadAll().first { it.raw == "edited text" }).isNotNull()
        assertThat(clipboardText()).isEqualTo("edited text")
    }

    // ------------------------------------------- #186: offline dictations

    /**
     * #186: a dictation recorded without a network is a page with a reason, not
     * a failure screen — the wave-2 stamp line carries it, so no new UI.
     */
    @Test
    fun `a leftover recorded offline shows that it is saved`() {
        seedLeftover(failureClass = "OFFLINE")
        val activity = launch()

        activity.showNewest()

        assertThat(activity.position()).isEqualTo("1 / 1")
        assertThat(activity.stamp()).contains("7 s")
        // #375: the reason lives in the status block, not on the when-line
        assertThat(activity.statusBody())
            .contains("Offline — saved, will transcribe when online")
        assertThat(activity.stamp()).doesNotContain("Offline — saved")
        assertThat(activity.visible(R.id.workbench_leftover_status)).isTrue()
        assertThat(activity.visible(R.id.workbench_leftover_actions)).isFalse()
    }

    /**
     * #186: the foreground-only reconnect. The monitor is injected because the
     * real one needs live Android network callbacks; the fake keeps the ONE
     * rule under test (`NetworkGate.reconnectFires`) and only pretends to be
     * the platform, so what this pins is the WIRING: one validated edge → one
     * recovery ask, and a paused screen stops listening.
     */
    @Test
    fun `a reconnect asks for a recovery once and leaving the screen stops the monitor`() {
        val monitor = FakeReconnectMonitor()
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        controller.get().reconnectMonitor = monitor
        val activity = controller.setup().get().also { idle() }
        val onEntry = activity.recoverRequests

        // the entry path already recovered; now the network comes back
        monitor.validated()
        idle()
        assertThat(activity.recoverRequests).isEqualTo(onEntry + 1)

        // ConnectivityManager repeats onCapabilitiesChanged for the same
        // network — a repeat is not another reconnect
        monitor.validated()
        idle()
        assertThat(activity.recoverRequests).isEqualTo(onEntry + 1)

        controller.pause()
        assertThat(monitor.running).isFalse()

        // nothing fires while the screen is away, even for a real new edge
        monitor.lost()
        monitor.validated()
        idle()
        assertThat(activity.recoverRequests).isEqualTo(onEntry + 1)
    }

    // --- #341: a failed dictation save becomes visible ---

    private fun blockDictationWrites() {
        dictationDir().setWritable(false)
    }

    private fun unblockDictationWrites() {
        File(context.filesDir, DictationStore.DIR_NAME).setWritable(true)
    }

    private fun idleFor(millis: Long) =
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(java.time.Duration.ofMillis(millis))

    @Test
    fun `a failed dictation save shows the save-failed toast once per visit`() {
        val store = seed("raw text")
        val activity = launch()
        activity.showNewest()
        blockDictationWrites()
        try {
            org.robolectric.shadows.ShadowToast.reset()
            Toasts.cancelAll()
            activity.raw().setText("raw text, edited")
            idleFor(600)
            idle()

            assertThat(Toasts.pendingTexts().lastOrNull().toString())
                .isEqualTo("Could not save the dictation")
            // the write failed: the stored text is still the old one
            assertThat(store.loadAll().last().raw).isEqualTo("raw text")

            // a second failed save in the same visit stays silent
            org.robolectric.shadows.ShadowToast.reset()
            Toasts.cancelAll()
            activity.raw().setText("raw text, edited again")
            idleFor(600)
            idle()
            assertThat(Toasts.pendingTexts()).isEmpty()
        } finally {
            unblockDictationWrites()
        }
    }

    @Test
    fun `a new workbench visit shows the save-failed toast again`() {
        seed("raw text")
        val first = launch()
        first.showNewest()
        blockDictationWrites()
        try {
            org.robolectric.shadows.ShadowToast.reset()
            Toasts.cancelAll()
            first.raw().setText("edited once")
            idleFor(600)
            idle()
            assertThat(Toasts.pendingTexts().lastOrNull().toString())
                .isEqualTo("Could not save the dictation")

            org.robolectric.shadows.ShadowToast.reset()
            Toasts.cancelAll()
            val second = launch()
            second.showNewest()
            second.raw().setText("edited twice")
            idleFor(600)
            idle()
            assertThat(Toasts.pendingTexts().lastOrNull().toString())
                .isEqualTo("Could not save the dictation")
        } finally {
            unblockDictationWrites()
        }
    }

    @Test
    fun `a failed polish save ends on the save-failed toast, not the clipboard ack`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        activity.polishRunner = { _, _ ->
            Result.success(TranscriptionPipeline.PolishResult("polished text", "the headline"))
        }
        blockDictationWrites()
        try {
            org.robolectric.shadows.ShadowToast.reset()
            Toasts.cancelAll()
            activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
            idle()

            assertThat(Toasts.pendingTexts().lastOrNull().toString())
                .isEqualTo("Could not save the dictation")
            // the result still reached the clipboard, but the page reloaded
            // from disk without the polish
            assertThat(clipboardText()).isEqualTo("polished text")
            assertThat(store.loadAll().last().polished).isNull()
            assertThat(activity.polished().text.toString()).isEmpty()
        } finally {
            unblockDictationWrites()
        }
    }

    @Test
    fun `a failed save on copy ends on the save-failed toast, not the clipboard ack`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        blockDictationWrites()
        try {
            org.robolectric.shadows.ShadowToast.reset()
            Toasts.cancelAll()
            activity.raw().setText("raw text, edited")
            activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_copy)
            idle()

            assertThat(Toasts.pendingTexts().lastOrNull().toString())
                .isEqualTo("Could not save the dictation")
        } finally {
            unblockDictationWrites()
        }
    }

    @Test
    fun `a failed manual restore keeps its own store-failed toast`() {
        seedLeftover(failureClass = null, completed = true)
        val activity = launch()
        activity.showNewest()
        blockDictationWrites()
        try {
            org.robolectric.shadows.ShadowToast.reset()
            Toasts.cancelAll()
            activity.click(R.id.workbench_restore_text)
            idle()

            assertThat(DictationStore(context).loadAll()).isEmpty()
            assertThat(Toasts.pendingTexts().lastOrNull().toString())
                .isEqualTo("Could not store the transcript")
        } finally {
            unblockDictationWrites()
        }
    }

    // ---------------------------------------- #370: audio-file transcription

    private fun WorkbenchActivity.newButton() = findViewById<ImageButton>(R.id.workbench_new)

    @Test
    fun `long-pressing new starts an audio document picker for result`() {
        configureSttProvider()
        val activity = launch()
        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()

        val handled = activity.newButton().performLongClick()

        assertThat(handled).isTrue()
        val started = shadowOf(activity).nextStartedActivityForResult!!
        assertThat(started.intent.action).isEqualTo(Intent.ACTION_OPEN_DOCUMENT)
        assertThat(started.intent.categories).contains(Intent.CATEGORY_OPENABLE)
        assertThat(started.intent.type).isEqualTo("audio/*")
        assertThat(Toasts.pendingTexts()).isEmpty()
    }

    @Test
    fun `a cancelled audio picker does nothing`() {
        configureSttProvider()
        val activity = launch()
        activity.newButton().performLongClick()
        val started = shadowOf(activity).nextStartedActivityForResult!!
        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()

        shadowOf(activity).receiveResult(started.intent, Activity.RESULT_CANCELED, null)
        idle()

        assertThat(context.fileTranscriptionCoordinator.isRunning()).isFalse()
        assertThat(DictationStore(context).loadAll()).isEmpty()
        assertThat(Toasts.pendingTexts()).isEmpty()
    }

    @Test
    fun `long-press is refused while a dictation is active`() {
        configureSttProvider()
        val activity = launch()
        val controller = context.voiceSessionController
        try {
            try {
                controller.start { }
            } catch (_: Throwable) {
            }
            assertThat(controller.state).isEqualTo(VoiceSessionController.State.RECORDING)
            org.robolectric.shadows.ShadowToast.reset()
            Toasts.cancelAll()

            val handled = activity.newButton().performLongClick()

            assertThat(handled).isTrue()
            assertThat(shadowOf(activity).nextStartedActivityForResult).isNull()
            assertThat(Toasts.pendingTexts().lastOrNull().toString())
                .isEqualTo("Wait until the current dictation is done")
        } finally {
            controller.cancel()
        }
    }

    @Test
    fun `long-press is refused without an STT provider`() {
        val activity = launch()
        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()

        activity.newButton().performLongClick()

        assertThat(shadowOf(activity).nextStartedActivityForResult).isNull()
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo("Configure an STT provider first")
    }

    @Test
    fun `the busy guard is re-checked when the picker returns`() {
        configureSttProvider()
        val activity = launch()
        activity.newButton().performLongClick()
        val started = shadowOf(activity).nextStartedActivityForResult!!
        val controller = context.voiceSessionController
        try {
            try {
                controller.start { }
            } catch (_: Throwable) {
            }
            org.robolectric.shadows.ShadowToast.reset()
            Toasts.cancelAll()

            shadowOf(activity).receiveResult(
                started.intent,
                Activity.RESULT_OK,
                Intent().setData(Uri.parse("content://test/audio"))
            )
            idle()

            assertThat(Toasts.pendingTexts().lastOrNull().toString())
                .isEqualTo("Wait until the current dictation is done")
            assertThat(context.fileTranscriptionCoordinator.isRunning()).isFalse()
            assertThat(DictationStore(context).loadAll()).isEmpty()
        } finally {
            controller.cancel()
        }
    }

    @Test
    fun `a completed audio job reloads onto the new page and keeps polished empty`() {
        configureSttProvider()
        val activity = launch()
        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()

        val claimed = context.fileTranscriptionCoordinator.onResult!!
            .invoke(FileTranscriptionCoordinator.Outcome.Success("file transcript"))
        idle()

        assertThat(claimed).isTrue()
        val stored = DictationStore(context).loadAll()
        assertThat(stored.map { it.raw }).containsExactly("file transcript")
        assertThat(stored.single().polished).isNull()
        assertThat(activity.position()).isEqualTo("1 / 1")
        assertThat(activity.raw().text()).isEqualTo("file transcript")
        assertThat(activity.polished().text.toString()).isEmpty()
        assertThat(clipboardText()).isEqualTo("file transcript")
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo("Audio file transcribed")
    }

    @Test
    fun `a typed compose draft is materialised before the file transcript lands`() {
        configureSttProvider()
        val activity = launch()
        activity.raw().setText("typed draft")
        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()

        context.fileTranscriptionCoordinator.onResult!!
            .invoke(FileTranscriptionCoordinator.Outcome.Success("file transcript"))
        idle()

        assertThat(DictationStore(context).loadAll().map { it.raw })
            .containsExactly("typed draft", "file transcript")
        assertThat(activity.position()).isEqualTo("2 / 2")
        assertThat(activity.raw().text()).isEqualTo("file transcript")
    }

    @Test
    fun `a blank file result shows no speech and stores nothing`() {
        configureSttProvider()
        val activity = launch()
        org.robolectric.shadows.ShadowToast.reset()
        Toasts.cancelAll()

        val claimed = context.fileTranscriptionCoordinator.onResult!!
            .invoke(FileTranscriptionCoordinator.Outcome.NoSpeech)
        idle()

        assertThat(claimed).isTrue()
        assertThat(DictationStore(context).loadAll()).isEmpty()
        assertThat(activity.position()).isEqualTo("new")
        assertThat(Toasts.pendingTexts().lastOrNull().toString())
            .isEqualTo("No speech recognised — nothing stored")
    }

    @Test
    fun `the new button tooltip names the long-press action and tap still opens a new entry`() {
        configureSttProvider()
        val activity = launch()

        assertThat(activity.newButton().tooltipText.toString())
            .isEqualTo(context.getString(R.string.workbench_new_tooltip))
        assertThat(activity.newButton().contentDescription.toString())
            .isEqualTo(context.getString(R.string.workbench_new))

        activity.click(R.id.workbench_new)
        idle()

        assertThat(activity.raw().hasFocus()).isTrue()
    }

    @Test
    fun `tap on new works while a file job runs, a second long-press is refused`() {
        configureSttProvider()
        val activity = launch()
        val latch = CountDownLatch(1)
        val uri = Uri.parse("content://test/audio-running")
        val blocking = object : InputStream() {
            override fun read(): Int {
                latch.await(5, TimeUnit.SECONDS)
                return -1
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                latch.await(5, TimeUnit.SECONDS)
                return -1
            }
        }
        shadowOf(context.contentResolver).registerInputStream(
            uri,
            blocking as InputStream
        )
        val coordinator = context.fileTranscriptionCoordinator
        try {
            activity.newButton().performLongClick()
            val started = shadowOf(activity).nextStartedActivityForResult!!
            shadowOf(activity).receiveResult(
                started.intent,
                Activity.RESULT_OK,
                Intent().setData(uri)
            )
            idle()
            assertThat(coordinator.isRunning()).isTrue()
            assertThat(activity.newButton().alpha).isEqualTo(0.4f)
            org.robolectric.shadows.ShadowToast.reset()
            Toasts.cancelAll()

            // ＋ stays enabled for the normal tap while a file job runs.
            assertThat(activity.newButton().isEnabled).isTrue()
            activity.click(R.id.workbench_new)
            idle()
            assertThat(activity.raw().hasFocus()).isTrue()

            // A second long-press is refused by the busy guard.
            activity.newButton().performLongClick()
            assertThat(shadowOf(activity).nextStartedActivityForResult).isNull()
            assertThat(Toasts.pendingTexts().lastOrNull().toString())
                .isEqualTo("Wait until the current dictation is done")
        } finally {
            latch.countDown()
            val deadline = System.currentTimeMillis() + 5_000
            while (coordinator.isRunning() && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
                idle()
            }
            idle()
            idle()
        }
        assertThat(coordinator.isRunning()).isFalse()
        assertThat(activity.newButton().alpha).isEqualTo(1f)
    }

    /**
     * The test double for [ReconnectMonitor]: it applies the production edge
     * rule ([NetworkGate.reconnectFires]) instead of a private one, so the
     * "exactly once" property is the real rule and not a re-invention.
     */
    private class FakeReconnectMonitor : ReconnectMonitor {
        private var onValidated: (() -> Unit)? = null
        private var previouslyValidated = false
        var running = false
            private set

        override fun start(onValidated: () -> Unit) {
            running = true
            previouslyValidated = false
            this.onValidated = onValidated
        }

        override fun stop() {
            running = false
            onValidated = null
        }

        /** One `onCapabilitiesChanged` reporting a validated network. */
        fun validated() {
            if (!running) return
            val fires = NetworkGate.reconnectFires(
                validated = true,
                previouslyValidated = previouslyValidated
            )
            previouslyValidated = true
            if (fires) onValidated?.invoke()
        }

        /** The default network went away (`onLost`). */
        fun lost() {
            previouslyValidated = false
        }
    }
}
