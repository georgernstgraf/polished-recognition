package com.georgernstgraf.polishedrecognition.dictation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * #375: the mixed ring cap — stored dictations AND unhealed leftovers (Q2),
 * one comparator, visible eviction (tombstone `fifo_evicted` for a leftover,
 * `deleteById` for a stored page), the `excluded` set of the live dictation
 * and a running recovery, and the app's own `storeDictation` helper.
 */
@RunWith(RobolectricTestRunner::class)
class WorkbenchFifoEnforcerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var store: DictationStore
    private lateinit var journal: FragmentJournal
    private var cap = 2
    private var excludedIds: Set<String> = emptySet()
    private lateinit var enforcer: WorkbenchFifoEnforcer

    private var journalClock = 1_000L
    private var dictationClock = 5_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        store = DictationStore(context, fifoSize = { 100 }, now = { dictationClock++ })
        journal = FragmentJournal(tmp.newFolder("journal"), now = { journalClock++ })
        enforcer = WorkbenchFifoEnforcer(
            store = store,
            journal = journal,
            cap = { cap },
            excluded = { excludedIds },
            now = { 42L }
        )
    }

    private fun seedLeftover(id: String, completed: Boolean = false) {
        val audio = tmp.newFile("$id.wav").apply { writeBytes(ByteArray(64)) }
        journal.writePending(
            id,
            FragmentJournal.FragmentRecord(index = 0, durationMs = 7_000L),
            audio
        )
        if (completed) {
            journal.markDone(id, 0, "roh", "fertiger Text")
            journal.markCompleted(id)
        }
    }

    private fun seedDictation(raw: String): String = store.append(raw, prune = false).id

    @Test
    fun `nothing is evicted while the pages fit the cap`() {
        seedDictation("eins")
        seedLeftover("20260101-1200-aaaaaaaa")
        cap = 2

        enforcer.enforce(0)

        assertThat(store.loadAll()).hasSize(1)
        assertThat(journal.recoverableSessions()).hasSize(1)
    }

    @Test
    fun `a completed leftover never counts and survives the cap (#375 Q2)`() {
        val dictation = seedDictation("eins")
        seedLeftover("20260101-1200-aaaaaaaa", completed = true)
        cap = 1

        enforcer.enforce(0)

        assertThat(store.loadAll().map { it.id }).containsExactly(dictation)
        assertThat(journal.recoverableSessions()).hasSize(1)
    }

    @Test
    fun `an evicted leftover keeps its tombstone with the fifo reason (#375 Q3)`() {
        val dictation = seedDictation("neu")
        val leftover = "20250101-1200-aaaaaaaa"
        seedLeftover(leftover)
        cap = 1

        enforcer.enforce(0)

        // the stored dictation is newer and survives
        assertThat(store.loadAll().map { it.id }).containsExactly(dictation)
        // the leftover is gone with the automatic reason and keeps only its marker
        assertThat(journal.recoverableSessions()).isEmpty()
        val marker = journal.readSession(leftover)!!
        assertThat(marker.dismissReason).isEqualTo(FragmentJournal.REASON_FIFO_EVICTED)
        assertThat(marker.dismissedAtMs).isNotNull()
        assertThat(journal.sessionDir(leftover).listFiles()!!.map { it.name })
            .containsExactly(FragmentJournal.SESSION_FILE)
    }

    @Test
    fun `an older stored dictation is evicted by id and the newer leftover survives`() {
        val oldDictation = seedDictation("alt")
        // the leftover starts AFTER the dictation (journalClock starts at 1000,
        // dictationClock at 5000 — pull the leftover past it)
        journalClock = 9_000L
        seedLeftover("20260101-1200-aaaaaaaa")
        cap = 1

        enforcer.enforce(0)

        assertThat(store.loadAll().map { it.id }).doesNotContain(oldDictation)
        assertThat(journal.recoverableSessions()).hasSize(1)
    }

    @Test
    fun `the excluded sessions survive the enforcer (#375)`() {
        journalClock = 1_000L
        seedLeftover("old")
        journalClock = 2_000L
        seedLeftover("new")
        cap = 1
        excludedIds = setOf("old")

        enforcer.enforce(0)

        // only the excluded one counts toward the cap here → nothing evicted
        assertThat(journal.recoverableSessions().map { it.sessionId })
            .containsExactly("old", "new")
    }

    @Test
    fun `the reserve leaves room for the write that is about to happen`() {
        val old = seedDictation("alt")
        journalClock = 9_000L
        seedLeftover("leftover-new")
        cap = 2

        // enforce(1): cap - 1 = 1, two pages → the oldest (the stored one) goes
        enforcer.enforce(1)

        assertThat(store.loadAll()).isEmpty()
        assertThat(store.deleteById(old)).isFalse()
        assertThat(journal.recoverableSessions()).hasSize(1)
    }

    @Test
    fun `the app's storeDictation runs the mixed cap around the append (#375)`() {
        val app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        SettingsStore(context).workbenchFifoSize = 2
        // an OLD leftover in the app's journal
        val oldJournal = FragmentJournal(File(context.filesDir, FragmentJournal.DIR_NAME), now = { 1_000L })
        val audio = tmp.newFile("app-leftover.wav").apply { writeBytes(ByteArray(64)) }
        oldJournal.writePending("20250101-1200-aaaaaaaa", FragmentJournal.FragmentRecord(index = 0), audio)
        // a NEWER stored dictation in the app's store
        DictationStore(context, fifoSize = { 100 }, now = { 5_000L }).append("stored-new", prune = false)

        app.storeDictation("neu")

        // cap 2 with pages [leftover-old, stored-new] → appending evicts the
        // leftover-old (the stored-only pruneToSize must not pre-empt that)
        assertThat(app.fragmentJournal.recoverableSessions()).isEmpty()
        assertThat(app.fragmentJournal.readSession("20250101-1200-aaaaaaaa")!!.dismissReason)
            .isEqualTo(FragmentJournal.REASON_FIFO_EVICTED)
        assertThat(app.dictationStore.loadAll().map { it.raw })
            .containsExactly("stored-new", "neu").inOrder()
    }

    @Test
    fun `deleteById refuses unsafe ids and absent files (#375)`() {
        val id = seedDictation("text")

        assertThat(store.deleteById(id)).isTrue()
        assertThat(store.deleteById(id)).isFalse()
        assertThat(store.deleteById("../../etc/passwd")).isFalse()
        assertThat(store.deleteById("")).isFalse()
    }
}
