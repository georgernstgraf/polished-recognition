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
 * #375: the ring cap over stored dictations ONLY (owner override of Q2,
 * device check 2027-01-02): unhealed leftovers never count and are never
 * evicted; a stored dictation goes via `deleteById` and is logged. The
 * enforcer no longer reads the journal at all.
 */
@RunWith(RobolectricTestRunner::class)
class WorkbenchFifoEnforcerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var store: DictationStore
    private lateinit var journal: FragmentJournal
    private var cap = 2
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
            cap = { cap },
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
    fun `nothing is evicted while the dictations fit the cap`() {
        seedDictation("eins")
        seedDictation("zwei")
        cap = 2

        enforcer.enforce(0)

        assertThat(store.loadAll()).hasSize(2)
    }

    @Test
    fun `unhealed leftovers never count and are never evicted (#375 owner override of Q2)`() {
        val dictation = seedDictation("bleibt")
        val leftover = "20250101-1200-aaaaaaaa"
        seedLeftover(leftover)
        cap = 1

        enforcer.enforce(0)

        // one stored dictation with cap 1: nothing to evict, the leftover untouched
        assertThat(store.loadAll().map { it.id }).containsExactly(dictation)
        assertThat(journal.recoverableSessions().map { it.sessionId }).containsExactly(leftover)
        assertThat(journal.readSession(leftover)!!.dismissReason).isNull()
    }

    @Test
    fun `an older stored dictation is evicted by id while a newer leftover survives`() {
        val oldDictation = seedDictation("alt")
        seedDictation("neu")
        // the leftover starts AFTER both dictations — it still does not count
        journalClock = 9_000L
        val leftover = "20260101-1200-aaaaaaaa"
        seedLeftover(leftover)
        cap = 1

        enforcer.enforce(0)

        assertThat(store.loadAll().map { it.id }).doesNotContain(oldDictation)
        assertThat(store.loadAll()).hasSize(1)
        assertThat(journal.recoverableSessions().map { it.sessionId }).containsExactly(leftover)
    }

    @Test
    fun `an evicted stored dictation is removed by id and keeps no tombstone`() {
        val old = seedDictation("alt")
        val new = seedDictation("neu")
        cap = 1

        enforcer.enforce(0)

        assertThat(store.loadAll().map { it.id }).containsExactly(new)
        assertThat(store.deleteById(old)).isFalse()
    }

    @Test
    fun `the reserve leaves room for the write that is about to happen`() {
        seedDictation("alt")
        seedDictation("neu")
        cap = 2

        // enforce(1): cap - 1 = 1, two dictations → the oldest goes
        enforcer.enforce(1)

        assertThat(store.loadAll().map { it.raw }).containsExactly("neu")
    }

    @Test
    fun `a completed leftover never counts and survives the cap (#375)`() {
        val dictation = seedDictation("eins")
        seedLeftover("20260101-1200-aaaaaaaa", completed = true)
        cap = 1

        enforcer.enforce(0)

        assertThat(store.loadAll().map { it.id }).containsExactly(dictation)
        assertThat(journal.recoverableSessions()).hasSize(1)
    }

    @Test
    fun `the app's storeDictation runs the dictations-only cap around the append (#375)`() {
        val app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        SettingsStore(context).workbenchFifoSize = 2
        // an OLD leftover in the app's journal — it must never consume the cap
        val oldJournal = FragmentJournal(File(context.filesDir, FragmentJournal.DIR_NAME), now = { 1_000L })
        val audio = tmp.newFile("app-leftover.wav").apply { writeBytes(ByteArray(64)) }
        oldJournal.writePending("20250101-1200-aaaaaaaa", FragmentJournal.FragmentRecord(index = 0), audio)
        // a stored dictation in the app's store
        DictationStore(context, fifoSize = { 100 }, now = { 5_000L }).append("stored", prune = false)

        app.storeDictation("neu")

        // dictations only: [stored, neu] fits cap 2, the leftover is not touched
        assertThat(app.fragmentJournal.recoverableSessions().map { it.sessionId })
            .containsExactly("20250101-1200-aaaaaaaa")
        assertThat(app.fragmentJournal.readSession("20250101-1200-aaaaaaaa")!!.dismissReason).isNull()
        assertThat(app.dictationStore.loadAll().map { it.raw })
            .containsExactly("stored", "neu").inOrder()

        // a third dictation overflows cap 2: the oldest STORED one goes
        app.storeDictation("dritter")
        assertThat(app.dictationStore.loadAll().map { it.raw })
            .containsExactly("neu", "dritter").inOrder()
        assertThat(app.fragmentJournal.recoverableSessions()).hasSize(1)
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
