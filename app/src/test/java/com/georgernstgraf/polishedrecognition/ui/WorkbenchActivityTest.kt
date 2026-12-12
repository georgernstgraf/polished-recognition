package com.georgernstgraf.polishedrecognition.ui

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
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.network.NetworkGate
import com.georgernstgraf.polishedrecognition.network.ReconnectMonitor
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.recovery.RecoveryCoordinator
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File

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
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        // #226: these tests assert the when-line's CLASS reason on seeded
        // leftovers — a provider-less environment blocks every replay, and the
        // blocked failure would (honestly, but irrelevantly here) overwrite
        // the seeded reason. The display tests run with the recording off;
        // the recording itself is covered by BackgroundRecoveryTriggerTest
        // and the coordinator tests.
        context.recoveryCoordinator.recordReplayFailures = false
        context.backgroundRecoveryStarted = true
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
        assertThat(activity.enabledInBar(R.id.raw_bar_bottom, R.id.raw_bar_polish)).isFalse()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_copy)).isFalse()
        assertThat(activity.enabledInBar(R.id.polished_bar_top, R.id.polished_bar_copy)).isFalse()
        assertThat(activity.enabledInBar(R.id.polished_bar_top, R.id.polished_bar_promote)).isFalse()
        assertThat(activity.enabledInBar(R.id.polished_bar_top, R.id.polished_bar_trash)).isFalse()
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
     * #256: the promote button lives in the Polished bars only (the caption
     * row that mirrored it is gone). The bottom copy is the sticky bar, so
     * this test drives it there.
     */
    @Test
    fun `promote makes polished the new raw and clears the polished slot`() {
        val store = seed("filler", "raw text")
        val id = store.loadAll().last().id
        store.updatePolished(id, "polished text")
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.polished_bar_bottom, R.id.polished_bar_promote)

        val saved = DictationStore(context).loadAll().last()
        assertThat(saved.id).isEqualTo(id)
        assertThat(saved.raw).isEqualTo("polished text")
        assertThat(saved.polished).isNull()
        assertThat(activity.raw().text()).isEqualTo("polished text")
        assertThat(activity.polished().text.toString()).isEmpty()
        assertThat(activity.position()).isEqualTo("2 / 2")
        // A promoted page has nothing left to promote or copy.
        assertThat(activity.enabledInBar(R.id.polished_bar_bottom, R.id.polished_bar_promote)).isFalse()
        assertThat(activity.enabledInBar(R.id.polished_bar_bottom, R.id.polished_bar_copy)).isFalse()
    }

    @Test
    fun `promote is disabled without polished text`() {
        seed("filler", "raw only")
        val activity = launch()
        activity.showNewest()

        assertThat(activity.enabledInBar(R.id.polished_bar_bottom, R.id.polished_bar_promote)).isFalse()
        // Nothing to promote: the store has no polished slot to move.
        activity.clickInBar(R.id.polished_bar_bottom, R.id.polished_bar_promote)

        assertThat(DictationStore(context).loadAll().last().raw).isEqualTo("raw only")
    }

    @Test
    fun `empty polished clears the slot and disables every polished action`() {
        val store = seed("filler", "raw text")
        val id = store.loadAll().last().id
        store.updatePolished(id, "polished text")
        val activity = launch()
        activity.showNewest()
        assertThat(activity.enabledInBar(R.id.polished_bar_bottom, R.id.polished_bar_trash)).isTrue()

        activity.clickInBar(R.id.polished_bar_bottom, R.id.polished_bar_trash)

        assertThat(DictationStore(context).loadAll().last().polished).isNull()
        assertThat(activity.polished().text.toString()).isEmpty()
        assertThat(activity.enabledInBar(R.id.polished_bar_bottom, R.id.polished_bar_promote)).isFalse()
        assertThat(activity.enabledInBar(R.id.polished_bar_bottom, R.id.polished_bar_copy)).isFalse()
        assertThat(activity.enabledInBar(R.id.polished_bar_bottom, R.id.polished_bar_trash)).isFalse()
        // Raw and its actions are untouched by emptying Polished.
        assertThat(activity.raw().text()).isEqualTo("raw text")
        assertThat(activity.enabledInBar(R.id.raw_bar_bottom, R.id.raw_bar_copy)).isTrue()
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

    @Test
    fun `the polished access button collapses the polished field while raw stays open`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "polished text")
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.polished_bar_top, R.id.polished_bar_toggle)

        // The two sections are independent: opening Polished leaves Raw as it
        // rests (#270 finding 13: collapsed and untouched).
        assertThat(activity.visible(R.id.workbench_polished)).isTrue()
        assertThat(activity.visible(R.id.workbench_polished_preview)).isFalse()
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()

        activity.clickInBar(R.id.polished_bar_top, R.id.polished_bar_toggle)

        assertThat(activity.visible(R.id.workbench_polished)).isFalse()
        assertThat(activity.visible(R.id.workbench_polished_preview)).isTrue()
        assertThat(activity.previewText(R.id.workbench_polished_preview)).isEqualTo("polished text")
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
        // "None Yet" placeholder — for BOTH fields, the #189 "no dead row"
        // rule is amended. The compose slot is a normal page, and the entry
        // rests collapsed (#270 finding 13).
        assertThat(activity.visible(R.id.workbench_raw_preview_scroll)).isTrue()
        assertThat(activity.visible(R.id.workbench_raw_preview)).isFalse()
        assertThat(activity.previewText(R.id.workbench_none_yet_raw)).isEqualTo("None Yet")
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()

        activity.showNewest()

        assertThat(activity.visible(R.id.workbench_polished)).isFalse()
        assertThat(activity.visible(R.id.workbench_polished_preview)).isFalse()
        assertThat(activity.previewText(R.id.workbench_none_yet_polished)).isEqualTo("None Yet")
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
        assertThat(activity.enabledInBar(R.id.raw_bar_bottom, R.id.raw_bar_polish)).isTrue()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_copy)).isTrue()
        // Typed but not stored yet: nothing to promote or navigate.
        assertThat(activity.enabledInBar(R.id.polished_bar_top, R.id.polished_bar_promote)).isFalse()
        assertThat(activity.enabled(R.id.workbench_prev)).isFalse()
    }

    @Test
    fun `a raw edit discards the polished text and persists on leaving`() {
        val store = seed("filler", "raw text")
        val id = store.loadAll().last().id
        store.updatePolished(id, "polished text")
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java).setup()
        val activity = controller.get()
        activity.showNewest()

        activity.raw().setText("raw edited")
        controller.pause()

        val saved = DictationStore(context).loadAll().first { it.id == id }
        assertThat(saved.raw).isEqualTo("raw edited")
        assertThat(saved.polished).isNull()
        assertThat(activity.polished().text.toString()).isEmpty()
    }

    @Test
    fun `a delivery never polishes on its own - a raw edit empties the polished slot`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "old polish")
        val activity = launch()
        activity.showNewest()
        activity.polishRunner = { _, _ -> Result.success("must not run") }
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
            Result.success("polished text")
        }
        // #271: the ✦ run carries a second request — injected so the run stays
        // network-free and synchronous like the polish seam.
        activity.summaryRunner = { Result.success("the headline") }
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
        assertThat(clipboardText()).isEqualTo("polished text")
        assertThat(activity.enabledInBar(R.id.polished_bar_top, R.id.polished_bar_promote)).isTrue()
        assertThat(activity.enabledInBar(R.id.polished_bar_top, R.id.polished_bar_copy)).isTrue()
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
            Result.success("polished text")
        }
        // #271: the second request of the run — injected, see above.
        activity.summaryRunner = { Result.success("the headline") }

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

    @Test
    fun `the language spinner is seeded from the global setting on both sites`() {
        SettingsStore(context).targetLanguage = "English"
        val activity = launch()

        for (barId in listOf(R.id.raw_bar_top, R.id.raw_bar_bottom)) {
            val dropdown = activity.languageInBar(barId)
            assertThat(dropdown.text.toString()).isEqualTo("English")
        }
    }

    @Test
    fun `both polish sites share one language choice`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        var seenLanguage: String? = "unset"
        activity.polishRunner = { _, language ->
            seenLanguage = language
            Result.success("polished")
        }

        // The row-label click of the shared adapter is the picker: a pick in
        // site B must land in site A as well (and vice versa).
        activity.clickLanguageRowIn(R.id.raw_bar_bottom, languagePosition("English"))

        assertThat(
            activity.languageInBar(R.id.raw_bar_top).text.toString()
        ).isEqualTo("English")
        assertThat(
            activity.languageInBar(R.id.raw_bar_bottom).text.toString()
        ).isEqualTo("English")

        activity.clickInBar(R.id.raw_bar_bottom, R.id.raw_bar_polish)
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
        assertThat(activity.languageInBar(R.id.raw_bar_bottom).text.toString())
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
        assertThat(activity.enabledInBar(R.id.raw_bar_bottom, R.id.raw_bar_language)).isTrue()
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
        assertThat(activity.enabledInBar(R.id.raw_bar_bottom, R.id.raw_bar_language)).isFalse()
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
        assertThat(recreated.languageInBar(R.id.raw_bar_bottom).text.toString())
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
    fun `the second polish site cannot start a second polish in flight`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        val gate = CompletableDeferred<Result<String>>()
        activity.polishRunner = { _, _ -> gate.await() }
        activity.summaryRunner = { Result.success("the headline") }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_polish)).isFalse()
        assertThat(activity.enabledInBar(R.id.raw_bar_bottom, R.id.raw_bar_polish)).isFalse()
        // #213 icon wave: the in-flight state reads on the icon — dimmed while
        // the polish runs, full alpha once it settles (the text swap is gone
        // with the button's text).
        assertThat(activity.inBar<ImageButton>(R.id.raw_bar_bottom, R.id.raw_bar_polish).alpha)
            .isEqualTo(polishInFlightAlpha)

        gate.complete(Result.success("done"))
        idle()

        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_polish)).isTrue()
        assertThat(activity.inBar<ImageButton>(R.id.raw_bar_top, R.id.raw_bar_polish).alpha)
            .isEqualTo(1f)
    }

    // ---- #271: the summary is a polish artifact --------------------------

    /**
     * One ✦ run = polish, then the summary OF THE POLISH RESULT (sequential:
     * the headline describes the text that would be shared), written in ONE
     * store call and shown on the when-line.
     */
    @Test
    fun `one polish run asks for the summary of the polished text and stores both`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        val seen = mutableListOf<String>()
        activity.polishRunner = { _, _ -> Result.success("polished text") }
        activity.summaryRunner = { text ->
            seen += text
            Result.success("the headline")
        }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        // The summary input is the polish RESULT, not the raw text.
        assertThat(seen).containsExactly("polished text")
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

    /** "1× pro Sprache": an unchanged text in the same language reuses the slot. */
    @Test
    fun `a second polish in the same language reuses the stored summary`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        var summaryCalls = 0
        activity.polishRunner = { _, _ -> Result.success("polished text") }
        activity.summaryRunner = {
            summaryCalls++
            Result.success("the headline")
        }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(summaryCalls).isEqualTo(1)
        assertThat(store.loadAll().last().summary).isEqualTo("the headline")
    }

    /** A spinner change makes the stored headline stale — the next ✦ renews it. */
    @Test
    fun `changing the language asks for a fresh summary`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        val seen = mutableListOf<String>()
        activity.polishRunner = { _, _ -> Result.success("polished text") }
        activity.summaryRunner = { text ->
            seen += activity.polishLanguage ?: "keep"
            Result.success("headline ${seen.size}")
        }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()
        activity.clickLanguageRowIn(R.id.raw_bar_top, languagePosition("English"))
        // The stale headline leaves the line with the language change …
        assertThat(activity.stamp()).doesNotContain("headline 1")
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(seen).containsExactly("keep", "English").inOrder()
        val saved = store.loadAll().last()
        assertThat(saved.summary).isEqualTo("headline 2")
        assertThat(saved.summaryLanguage).isEqualTo("English")
        assertThat(activity.stamp()).startsWith("headline 2 (")
    }

    /** A failed polish spends NO summary request and writes nothing. */
    @Test
    fun `a failed polish asks for no summary`() {
        val store = seed("filler", "raw text")
        store.applyPolish(store.loadAll().last().id, "old polish", "old headline", null)
        val activity = launch()
        activity.showNewest()
        var summaryCalls = 0
        activity.polishRunner = { _, _ -> Result.failure(java.io.IOException("offline")) }
        activity.summaryRunner = {
            summaryCalls++
            Result.success("must not run")
        }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(summaryCalls).isEqualTo(0)
        // The store is untouched (plan N1): the old headline stays valid over
        // the old polished text.
        assertThat(store.loadAll().last().summary).isEqualTo("old headline")
        assertThat(store.loadAll().last().polished).isEqualTo("old polish")
    }

    /** A failed summary keeps the polish, stores no headline and says nothing. */
    @Test
    fun `a failed summary keeps the polish and shows no toast`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        activity.polishRunner = { _, _ -> Result.success("polished text") }
        activity.summaryRunner = { Result.failure(java.io.IOException("offline")) }
        org.robolectric.shadows.ShadowToast.reset()

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        val saved = store.loadAll().last()
        assertThat(saved.polished).isEqualTo("polished text")
        assertThat(saved.summary).isNull()
        assertThat(saved.summaryLanguage).isNull()
        // The summary is the optional part — no error message for it.
        assertThat(org.robolectric.shadows.ShadowToast.getTextOfLatestToast()).isNull()
        assertThat(activity.stamp()).doesNotContain("(")
    }

    /** A blank headline from the model is stored as "no summary", never `""`. */
    @Test
    fun `a blank summary from the model is stored as none`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        activity.polishRunner = { _, _ -> Result.success("polished text") }
        activity.summaryRunner = { Result.success("   ") }

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        val saved = store.loadAll().last()
        assertThat(saved.polished).isEqualTo("polished text")
        assertThat(saved.summary).isNull()
    }

    /** A raw edit discards the headline with the polished slot (no stale title). */
    @Test
    fun `a raw edit removes the summary from the store and the line`() {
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

        assertThat(store.loadAll().last().summary).isNull()
        assertThat(activity.stamp()).doesNotContain("the headline")
    }

    /**
     * Review B1 (#271): an edit followed IMMEDIATELY by the ✦ — inside the
     * 500 ms draft debounce, without leaving the field — must not reuse the
     * headline of the text it just replaced. `commitEdits` writes the raw text
     * (and drops the summary in the store), so the readers of the page cache
     * have to see that same dictation, or the run skips the summary request and
     * writes the stale headline over the new text.
     */
    @Test
    fun `a raw edit right before polish does not reuse the stale headline`() {
        val store = seed("filler", "raw text")
        store.applyPolish(store.loadAll().last().id, "old polish", "old headline", null)
        val activity = launch()
        activity.showNewest()
        var summaryCalls = 0
        activity.polishRunner = { _, _ -> Result.success("polished text") }
        activity.summaryRunner = {
            summaryCalls++
            Result.success("fresh headline")
        }

        activity.raw().setText("raw text, edited")
        // No focus-leave and no typing pause — straight to the ✦.
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_polish)
        idle()

        assertThat(summaryCalls).isEqualTo(1)
        val saved = store.loadAll().last()
        assertThat(saved.raw).isEqualTo("raw text, edited")
        assertThat(saved.polished).isEqualTo("polished text")
        assertThat(saved.summary).isEqualTo("fresh headline")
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
    fun `a leftover page shows its reason and a raw field that cannot take focus`() {
        seedLeftover()
        val activity = launch()

        activity.showNewest()

        assertThat(activity.position()).isEqualTo("1 / 1")
        // the when-line: the start plus seconds, fragments and the reason
        assertThat(activity.stamp()).contains("7 s")
        assertThat(activity.stamp()).contains("1 fragment")
        assertThat(activity.stamp()).contains("STT token rejected")
        assertThat(activity.raw().text()).isEmpty()
        assertThat(activity.raw().isEnabled).isFalse()
        assertThat(activity.raw().isFocusable).isFalse()
        assertThat(activity.raw().requestFocus()).isFalse()
        assertThat(activity.findViewById<TextView>(R.id.workbench_empty_hint).text.toString())
            .isEqualTo("Not transcribed yet — Retry STT or start a new dictation")
        assertThat(activity.visible(R.id.workbench_leftover_actions)).isTrue()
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
            if (activity.visible(R.id.workbench_leftover_actions)) leftoverPages++
            activity.click(R.id.workbench_prev)
        }

        assertThat(labels).containsExactly("3 / 3", "2 / 3", "1 / 3").inOrder()
        assertThat(leftoverPages).isEqualTo(1)
    }

    /**
     * #185's "an unfinished session offers a re-run — disabled without a
     * provider", carried over: the retry lives on the page now.
     */
    @Test
    fun `an unfinished leftover offers retry - disabled without a provider`() {
        seedLeftover()
        val activity = launch()
        activity.showNewest()

        assertThat(activity.visible(R.id.workbench_retry_stt)).isTrue()
        assertThat(activity.enabled(R.id.workbench_retry_stt)).isFalse()
        assertThat(activity.visible(R.id.workbench_restore_text)).isFalse()
        assertThat(activity.enabled(R.id.workbench_dismiss_leftover)).isTrue()
        assertThat(activity.enabled(R.id.workbench_share_audio)).isTrue()
    }

    @Test
    fun `a retry tap asks the coordinator for exactly that session`() {
        configureSttProvider()
        seedLeftover()
        val activity = launch()
        activity.showNewest()
        var asked: String? = null
        activity.retryRunner = { sessionId ->
            asked = sessionId
            true
        }

        assertThat(activity.enabled(R.id.workbench_retry_stt)).isTrue()
        activity.click(R.id.workbench_retry_stt)

        assertThat(asked).isEqualTo(leftoverSession)
    }

    @Test
    fun `a refused retry says so instead of doing nothing`() {
        configureSttProvider()
        seedLeftover()
        val activity = launch()
        activity.showNewest()
        activity.retryRunner = { false }

        activity.click(R.id.workbench_retry_stt)

        assertThat(activity.toastStripText()).isEqualTo("A recovery is already running")
    }

    /**
     * #185's "a completed session offers the stored text instead of a re-run",
     * carried over.
     */
    @Test
    fun `a completed leftover offers restore instead of retry`() {
        seedLeftover(failureClass = null, completed = true)
        val activity = launch()
        activity.showNewest()

        assertThat(activity.visible(R.id.workbench_restore_text)).isTrue()
        assertThat(activity.enabled(R.id.workbench_restore_text)).isTrue()
        assertThat(activity.visible(R.id.workbench_retry_stt)).isFalse()
        assertThat(activity.stamp()).contains("transcribed — text available")
        // #219: the hint must not contradict the when-line — a COMPLETED
        // leftover announces restore/share/dismiss, never "Not transcribed yet".
        assertThat(activity.findViewById<TextView>(R.id.workbench_empty_hint).text.toString())
            .isEqualTo("Transcribed — restore the text, share the audio, or dismiss.")

        activity.click(R.id.workbench_restore_text)
        idle()

        assertThat(DictationStore(context).loadAll().map { it.raw }).containsExactly("fertiger Text")
        assertThat(activity.raw().text()).isEqualTo("fertiger Text")
        assertThat(journal.recoverableSessions()).isEmpty()
        assertThat(activity.toastStripText()).isEqualTo("Text restored to the Workbench")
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

    /**
     * #185's "dismissing asks first, then records the reason and removes the
     * row", carried over — the page disappears instead of a row.
     */
    @Test
    fun `dismissing a leftover asks first, then records the reason and drops the page`() {
        seedLeftover(failureClass = "TERMINAL")
        val activity = launch()
        activity.showNewest()

        activity.click(R.id.workbench_dismiss_leftover)
        idle()

        val dialog = ShadowAlertDialog.getLatestAlertDialog()!!
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        idle()

        assertThat(journal.recoverableSessions()).isEmpty()
        val marker = journal.readSession(leftoverSession)!!
        assertThat(marker.dismissReason).isEqualTo(FragmentJournal.REASON_USER_DISCARDED)
        assertThat(marker.dismissedAtMs).isNotNull()
        // only the tombstone is left — the audio is gone
        assertThat(journal.sessionDir(leftoverSession).listFiles()!!.map { it.name })
            .containsExactly(FragmentJournal.SESSION_FILE)
        assertThat(activity.position()).isEqualTo("new")
        assertThat(activity.visible(R.id.workbench_leftover_actions)).isFalse()
    }

    @Test
    fun `a failed MANUAL run lands as a toast naming the failure`() {
        seedLeftover()
        val activity = launch()
        activity.showNewest()

        context.recoveryCoordinator.onFinished!!.invoke(
            RecoveryCoordinator.Outcome(
                recovered = 0,
                failures = listOf(RecoveryCoordinator.Failure(leftoverSession, "HTTP 500")),
                skipped = 0,
                manual = true
            )
        )
        idle()

        assertThat(activity.toastStripText()).isEqualTo("Re-run failed: HTTP 500")
    }

    /**
     * #226: the AUTO path is fully silent — no toast on failure (or success);
     * the page stays with the replay failure recorded on the session, the
     * when-line names it. The only visible effect of healing is the page
     * disappearing.
     */
    @Test
    fun `a failed AUTO run is silent - no toast, no page jump`() {
        seedLeftover()
        val activity = launch()
        activity.showNewest()

        context.recoveryCoordinator.onFinished!!.invoke(
            RecoveryCoordinator.Outcome(
                recovered = 0,
                failures = listOf(RecoveryCoordinator.Failure(leftoverSession, "HTTP 500")),
                skipped = 0,
                manual = false
            )
        )
        idle()

        assertThat(activity.toastStripText()).isNull()
        // the page the user was reading stays exactly where it is
        assertThat(activity.position()).isEqualTo("1 / 1")
    }

    /**
     * #226: a recorded replay failure is the freshest fact — the when-line
     * shows it INSTEAD of the class reason (the class only says why the
     * PROVIDER refused; the replay failure says why the re-run could not even
     * ask).
     */
    @Test
    fun `a recorded replay failure replaces the class reason on the when-line`() {
        seedLeftover(failureClass = "AUTH")
        journal.markReplayFailure(leftoverSession, "fragment 0: journal audio is missing")

        val activity = launch()
        activity.showNewest()

        assertThat(activity.stamp())
            .contains("recovery failed: fragment 0: journal audio is missing")
        assertThat(activity.stamp()).doesNotContain("STT token rejected")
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
     * #255: the SANDWICH rule, dynamic. EVERY field carries BOTH of its bars
     * in EVERY state — four bars on the page, always. Expanding or
     * collapsing switches no bar: only the chevrons and the content change.
     * (This replaces #244's one-bar rule.)
     */
    @Test
    fun `every field carries both of its bars in every state`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()

        fun assertFourBars(state: String) {
            for (bar in listOf(
                R.id.raw_bar_top,
                R.id.raw_bar_bottom,
                R.id.polished_bar_top,
                R.id.polished_bar_bottom,
            )) {
                assertWithMessage("$state: bar $bar must stay visible (#255)")
                    .that(activity.visible(bar)).isTrue()
            }
        }

        // Both collapsed — the entry state rests (#270 finding 13).
        assertFourBars("raw collapsed, polished collapsed")

        // Raw expanded — its content switches, its bars do not.
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        assertThat(activity.visible(R.id.workbench_raw)).isTrue()
        assertFourBars("raw expanded, polished collapsed")

        // Polished expanded too — still four bars.
        activity.clickInBar(R.id.polished_bar_top, R.id.polished_bar_toggle)
        assertThat(activity.visible(R.id.workbench_polished)).isTrue()
        assertFourBars("raw expanded, polished expanded")

        // Raw collapsed again, polished still expanded — still four bars.
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()
        assertFourBars("raw collapsed, polished expanded")
    }

    /**
     * #266: the bottom Polished bar is the LAST child of its section — the
     * root carries only the scroll. The bar therefore travels with its field
     * and is pinned only while the page is inside that section (the pure
     * arithmetic lives in [StickyBarsTest], the live pinning in
     * [WorkbenchStickyBarsTest]).
     */
    @Test
    fun `the bottom polished bar ends its section and the root carries only the scroll`() {
        val activity = launch()

        val sticky = activity.findViewById<View>(R.id.polished_bar_bottom)
        val section = activity.findViewById<View>(R.id.workbench_polished_section)
        val scroll = activity.findViewById<android.view.ViewGroup>(R.id.workbench_scroll)
        val root = activity.findViewById<View>(R.id.workbench_root) as android.view.ViewGroup

        assertThat(sticky.parent).isEqualTo(section)
        assertThat(section.parent).isEqualTo(scroll.getChildAt(0))
        val parent = sticky.parent as android.view.ViewGroup
        assertThat(parent.getChildAt(parent.childCount - 1)).isEqualTo(sticky)
        assertThat(root.childCount).isEqualTo(1)
        assertThat(root.getChildAt(0)).isEqualTo(scroll)
        assertThat(activity.visible(R.id.polished_bar_bottom)).isTrue()
        // #266: a pinned bar paints and hits ABOVE the field it covers.
        assertThat(sticky.elevation).isGreaterThan(0f)
    }

    /**
     * #244: both copies of a bar bind IDENTICAL enable states.
     */
    @Test
    fun `the bar copies share their enable states`() {
        val store = seed("filler", "raw text")
        val id = store.loadAll().last().id
        store.updatePolished(id, "polished text")
        val activity = launch()
        activity.showNewest()

        // #250: the Raw bar is ONE layout included twice — its child ids
        // exist TWICE, so the Raw pairs are compared SCOPED per copy (an
        // unscoped lookup would compare copy 1 with itself).
        for (child in listOf(
            R.id.raw_bar_copy,
            R.id.raw_bar_polish,
            R.id.raw_bar_language,
            R.id.bar_share_pick,
            R.id.bar_share_direct,
        )) {
            assertThat(activity.enabledInBar(R.id.raw_bar_top, child))
                .isEqualTo(activity.enabledInBar(R.id.raw_bar_bottom, child))
        }
        // #251: the Polished bar is ONE layout included twice as well — the
        // Polished pairs are compared SCOPED per copy for the same reason.
        // #259: the bar has no polish button.
        for (child in listOf(
            R.id.polished_bar_trash,
            R.id.polished_bar_promote,
            R.id.polished_bar_copy,
            R.id.bar_share_pick,
            R.id.bar_share_direct,
        )) {
            assertThat(activity.enabledInBar(R.id.polished_bar_top, child))
                .isEqualTo(activity.enabledInBar(R.id.polished_bar_bottom, child))
        }
    }

    /**
     * #250: the two Raw bars are DISTINCT view objects, each owning its own
     * children. Without this pin every "both copies" assertion above is mute:
     * an unscoped findViewById from the activity root always returns copy 1.
     */
    @Test
    fun `the two raw bar copies are distinct views and own their children`() {
        val activity = launch()

        val top = activity.findViewById<View>(R.id.raw_bar_top)
        val bottom = activity.findViewById<View>(R.id.raw_bar_bottom)
        assertThat(top).isNotSameInstanceAs(bottom)
        for (child in listOf(
            R.id.raw_bar_language,
            R.id.raw_bar_polish,
            R.id.raw_bar_copy,
            // #264: the share pair — two buttons, one pair per bar copy, four
            // pairs on the page. Both ids must be distinct per copy.
            R.id.bar_share_pick,
            R.id.bar_share_direct,
        )) {
            assertThat(top.findViewById<View>(child))
                .isNotSameInstanceAs(bottom.findViewById<View>(child))
        }
    }

    /**
     * #250: BOTH Raw bar copies copy the visible raw text — the ONE copyRaw()
     * path behind the two bindings, proven per copy (before this ticket no
     * test touched the bottom copy's copy button at all).
     */
    @Test
    fun `both raw bar copies copy the visible raw text`() {
        seed("filler", "copy me twice")
        val activity = launch()
        activity.showNewest()
        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_copy)
        assertThat(clipboardText()).isEqualTo("copy me twice")

        clipboard.clearPrimaryClip()
        activity.clickInBar(R.id.raw_bar_bottom, R.id.raw_bar_copy)
        assertThat(clipboardText()).isEqualTo("copy me twice")
    }

    /**
     * #251: the two Polished bars are DISTINCT view objects, each owning its
     * own children — the same pin #250 needed for the Raw bar (an unscoped
     * findViewById from the activity root always returns copy 1).
     */
    @Test
    fun `the two polished bar copies are distinct views and own their children`() {
        val activity = launch()

        val top = activity.findViewById<View>(R.id.polished_bar_top)
        val bottom = activity.findViewById<View>(R.id.polished_bar_bottom)
        assertThat(top).isNotSameInstanceAs(bottom)
        for (child in listOf(
            R.id.polished_bar_trash,
            R.id.polished_bar_promote,
            R.id.polished_bar_copy,
            R.id.bar_share_pick,
            R.id.bar_share_direct,
        )) {
            assertThat(top.findViewById<View>(child))
                .isNotSameInstanceAs(bottom.findViewById<View>(child))
        }
    }

    /**
     * #251: BOTH Polished bar copies copy the polished text — the ONE
     * deliver() path behind the two bindings, proven per copy (before this
     * ticket no test clicked the top copy's copy button at all).
     */
    @Test
    fun `both polished bar copies copy the polished text`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "copy me twice")
        val activity = launch()
        activity.showNewest()
        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)

        activity.clickInBar(R.id.polished_bar_top, R.id.polished_bar_copy)
        assertThat(clipboardText()).isEqualTo("copy me twice")

        clipboard.clearPrimaryClip()
        activity.clickInBar(R.id.polished_bar_bottom, R.id.polished_bar_copy)
        assertThat(clipboardText()).isEqualTo("copy me twice")
    }

    /**
     * #251: the trash acts in BOTH copies — each copy runs the one store
     * operation (before this ticket no test clicked the top copy's trash).
     */
    @Test
    fun `both polished bar copies empty the polished slot`() {
        for (barId in listOf(R.id.polished_bar_top, R.id.polished_bar_bottom)) {
            File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
            val store = seed("filler", "raw text")
            store.updatePolished(store.loadAll().last().id, "polished text")
            val activity = launch()
            activity.showNewest()

            activity.clickInBar(barId, R.id.polished_bar_trash)

            assertThat(store.loadAll().last().polished).isNull()
            assertThat(activity.polished().text.toString()).isEmpty()
        }
    }

    /**
     * #251: promote acts in BOTH copies — the polished text becomes the new
     * raw and the slot clears, per copy.
     */
    @Test
    fun `both polished bar copies promote the polished text`() {
        for (barId in listOf(R.id.polished_bar_top, R.id.polished_bar_bottom)) {
            File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
            val store = seed("filler", "raw text")
            store.updatePolished(store.loadAll().last().id, "polished text")
            val activity = launch()
            activity.showNewest()

            activity.clickInBar(barId, R.id.polished_bar_promote)

            val saved = store.loadAll().last()
            assertThat(saved.raw).isEqualTo("polished text")
            assertThat(saved.polished).isNull()
            assertThat(activity.raw().text()).isEqualTo("polished text")
        }
    }

    // ------------------------------------------- #253: the access button

    /**
     * #253: the four access buttons (`raw_bar_toggle` × 2, `polished_bar_toggle`
     * × 2) are DISTINCT views, each owning its own chevron and icon — the
     * #250/#251 pin, repeated for the toggle: an unscoped lookup from the
     * activity root always returns copy 1, and every "all four" assertion
     * below would then compare copy 1 with itself.
     */
    @Test
    fun `the four access buttons are distinct views with their own chevron`() {
        val activity = launch()
        val buttons = ACCESS_BUTTONS.map { (barId, toggleId) ->
            activity.inBar<View>(barId, toggleId)
        }
        for (i in buttons.indices) {
            for (j in i + 1 until buttons.size) {
                assertThat(buttons[i]).isNotSameInstanceAs(buttons[j])
            }
        }
        val chevrons = ACCESS_BUTTONS.map { (barId, _) ->
            activity.inBar<ImageView>(barId, R.id.field_toggle_chevron)
        }
        for (i in chevrons.indices) {
            for (j in i + 1 until chevrons.size) {
                assertThat(chevrons[i]).isNotSameInstanceAs(chevrons[j])
            }
        }
    }

    /**
     * #253: a tap on the access button switches its OWN field — every one of
     * the four copies, and without the keyboard: the collapse disables the
     * Raw field, so nothing can take focus and raise the IME.
     */
    @Test
    fun `each of the four access buttons toggles its own field`() {
        // Both sections START COLLAPSED (the entry rests, #270 finding 13), so
        // every copy is in the state it is actually reachable in.
        // The open marker is the FIELD's own area (#255: the bars never
        // switch, so bar visibility can no longer mark the state).
        val cases = listOf(
            Triple(R.id.raw_bar_top, R.id.raw_bar_toggle, R.id.workbench_raw),
            Triple(R.id.raw_bar_bottom, R.id.raw_bar_toggle, R.id.workbench_raw),
            Triple(R.id.polished_bar_top, R.id.polished_bar_toggle, R.id.workbench_polished),
            Triple(R.id.polished_bar_bottom, R.id.polished_bar_toggle, R.id.workbench_polished),
        )
        for ((barId, toggleId, openMarker) in cases) {
            val activity = launch()
            assertThat(activity.visible(openMarker))
                .isFalse() // the field rests collapsed before the tap

            activity.clickInBar(barId, toggleId)
            settle()

            assertWithMessage("a tap on the access button in bar $barId must expand its field")
                .that(activity.visible(openMarker)).isTrue()
        }
    }

    /** #253: the same button collapses again — it is one toggle, not an opener. */
    @Test
    fun `the access button expands the field again`() {
        val activity = launch()

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        settle()
        assertThat(activity.visible(R.id.workbench_raw)).isTrue()
        // #255: the bars themselves never move.
        assertThat(activity.visible(R.id.raw_bar_bottom)).isTrue()
        assertThat(activity.raw().isEnabled).isTrue()

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        settle()
        assertThat(activity.visible(R.id.workbench_raw)).isFalse()
        assertThat(activity.visible(R.id.raw_bar_bottom)).isTrue()
        assertThat(activity.raw().isEnabled).isFalse() // no focus, no keyboard
    }

    /**
     * #253: the chevron rule in ALL four field states and on ALL four copies
     * (the pure rule itself is pinned in `FieldToggleTest`): collapsed `>`
     * everywhere, expanded `v` above the field and `^` below it.
     */
    @Test
    fun `all four chevrons point at the content in every state`() {
        val activity = launch()

        // #270 finding 13: the entry rests COLLAPSED in both sections.
        assertAccessChevrons(activity, rawExpanded = false, polishedExpanded = false)

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        settle()
        assertAccessChevrons(activity, rawExpanded = true, polishedExpanded = false)

        activity.clickInBar(R.id.polished_bar_top, R.id.polished_bar_toggle)
        settle()
        assertAccessChevrons(activity, rawExpanded = true, polishedExpanded = true)

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_toggle)
        settle()
        assertAccessChevrons(activity, rawExpanded = false, polishedExpanded = true)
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
        // #255: every field carries both of its bars in every state.
        assertThat(activity.visible(R.id.raw_bar_bottom)).isTrue()
        assertThat(activity.visible(R.id.polished_bar_top)).isTrue()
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
     * #253: the tint comes from the bar's LAYOUT, not from code — the access
     * button wears exactly the ColorStateList of an action button of its own
     * bar (`pill_content` on all four bars since #270), on the chevron and on
     * the field icon.
     */
    @Test
    fun `the access buttons adopt the tint of their own bar`() {
        val activity = launch()

        for ((barId, toggleId, actionId) in listOf(
            Triple(R.id.raw_bar_top, R.id.raw_bar_toggle, R.id.raw_bar_polish),
            Triple(R.id.raw_bar_bottom, R.id.raw_bar_toggle, R.id.raw_bar_polish),
            // #259: the Polished bar has no polish button — its action
            // buttons all carry the same `textColorSecondary` tint.
            Triple(R.id.polished_bar_top, R.id.polished_bar_toggle, R.id.polished_bar_trash),
            Triple(R.id.polished_bar_bottom, R.id.polished_bar_toggle, R.id.polished_bar_trash),
        )) {
            val expected = activity.inBar<ImageView>(barId, actionId).imageTintList
            assertWithMessage("bar $barId: the action button carries no tint — the pin is vacuous")
                .that(expected).isNotNull()
            assertThat(activity.inBar<ImageView>(barId, R.id.field_toggle_icon).imageTintList)
                .isSameInstanceAs(expected)
            assertThat(activity.inBar<ImageView>(barId, R.id.field_toggle_chevron).imageTintList)
                .isSameInstanceAs(expected)
        }
    }

    /**
     * #253: the two bar types carry their OWN field icon (#252) and their own
     * accessible name; the four copies share the description of their field.
     */
    @Test
    fun `the access buttons carry the field icon and name of their bar`() {
        val activity = launch()

        for ((barId, toggleId, iconId, description) in listOf(
            AccessButton(
                R.id.raw_bar_top, R.id.raw_bar_toggle, R.drawable.ic_field_raw, "Collapse or expand the raw text"
            ),
            AccessButton(
                R.id.raw_bar_bottom, R.id.raw_bar_toggle, R.drawable.ic_field_raw, "Collapse or expand the raw text"
            ),
            AccessButton(
                R.id.polished_bar_top, R.id.polished_bar_toggle, R.drawable.ic_field_polished,
                "Collapse or expand the polished text"
            ),
            AccessButton(
                R.id.polished_bar_bottom, R.id.polished_bar_toggle, R.drawable.ic_field_polished,
                "Collapse or expand the polished text"
            ),
        )) {
            val button = activity.inBar<View>(barId, toggleId)
            assertWithMessage("bar $barId: the access button must be announced")
                .that(button.contentDescription?.toString()).isEqualTo(description)
            assertWithMessage("bar $barId: the field icon must be the bar's own (#252)")
                .that(iconResOf(activity.inBar(barId, R.id.field_toggle_icon)))
                .isEqualTo(iconId)
        }
    }

    /** The resource a drawable was created from (Robolectric records it, #253). */
    private fun iconResOf(icon: ImageView): Int =
        org.robolectric.Shadows.shadowOf(icon.drawable).createdFromResId

    /**
     * #253: [accessChevron] expectations as the RULE states them, written out
     * here so a silent change in `FieldToggle.rotation` cannot satisfy both
     * sides (the pure rule is pinned in `FieldToggleTest`).
     */
    private fun assertAccessChevrons(
        activity: WorkbenchActivity,
        rawExpanded: Boolean,
        polishedExpanded: Boolean,
    ) {
        for ((barId, belowField, expanded) in listOf(
            Triple(R.id.raw_bar_top, false, rawExpanded),
            Triple(R.id.raw_bar_bottom, true, rawExpanded),
            Triple(R.id.polished_bar_top, false, polishedExpanded),
            Triple(R.id.polished_bar_bottom, true, polishedExpanded),
        )) {
            val expected = when {
                !expanded -> -90f
                belowField -> 180f
                else -> 0f
            }
            val chevron = activity.inBar<ImageView>(barId, R.id.field_toggle_chevron)
            assertWithMessage(
                "bar $barId: chevron rotation with rawExpanded=$rawExpanded " +
                    "polishedExpanded=$polishedExpanded"
            ).that(chevron.rotation).isEqualTo(expected)
        }
    }

    /** #253: the four access buttons, as (bar root, toggle root) pairs. */
    private val ACCESS_BUTTONS = listOf(
        R.id.raw_bar_top to R.id.raw_bar_toggle,
        R.id.raw_bar_bottom to R.id.raw_bar_toggle,
        R.id.polished_bar_top to R.id.polished_bar_toggle,
        R.id.polished_bar_bottom to R.id.polished_bar_toggle,
    )

    private data class AccessButton(
        val barId: Int,
        val toggleId: Int,
        val iconId: Int,
        val description: String,
    )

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
        activity.clickInBar(R.id.polished_bar_top, R.id.polished_bar_toggle)
        assertThat(activity.visible(R.id.workbench_none_yet_polished)).isFalse()
    }

    /** #244: the compose slot is a NORMAL page — both placeholders there. */
    @Test
    fun `the compose slot shows both placeholders when both fields collapse`() {
        val activity = launch()

        // #270 finding 13: the entry rests collapsed — the placeholders ARE
        // the entry state of the empty slot.
        assertThat(activity.previewText(R.id.workbench_none_yet_raw)).isEqualTo("None Yet")
        assertThat(activity.previewText(R.id.workbench_none_yet_polished)).isEqualTo("None Yet")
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
            .isEqualTo("Not transcribed yet — Retry STT or start a new dictation")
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
        assertThat(activity.stamp()).contains("Offline — saved, will transcribe when online")
        assertThat(activity.visible(R.id.workbench_leftover_actions)).isTrue()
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
