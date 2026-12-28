package com.georgernstgraf.polishedrecognition.dictation

import android.content.Context
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class DictationStoreTest {

    private lateinit var context: Context
    private var clock = 1_000L
    private var seq = 0

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        clock = 1_000L
        seq = 0
    }

    private fun store(cap: Int = 3, onWriteFailed: (Dictation) -> Unit = {}) = DictationStore(
        context,
        fifoSize = { cap },
        now = { clock },
        newId = { "20261119-1200-${(++seq).toString().padStart(8, '0')}" },
        onWriteFailed = onWriteFailed
    )

    private fun dir() = File(context.filesDir, DictationStore.DIR_NAME)

    @Test
    fun `append writes one file per dictation and loadAll returns oldest first`() {
        val store = store()
        store.append("first")
        clock += 1_000
        store.append("second")

        assertThat(store.loadAll().map { it.raw }).containsExactly("first", "second").inOrder()
        assertThat(dir().listFiles()!!.count { it.name.endsWith(".json") }).isEqualTo(2)
    }

    @Test
    fun `append prunes the fifo to the configured depth, oldest first`() {
        val store = store(cap = 3)
        repeat(5) {
            store.append("dictation-$it")
            clock += 1_000
        }

        assertThat(store.loadAll().map { it.raw })
            .containsExactly("dictation-2", "dictation-3", "dictation-4").inOrder()
        assertThat(dir().listFiles()!!.count { it.name.endsWith(".json") }).isEqualTo(3)
    }

    @Test
    fun `dictations created in the same millisecond keep their append order`() {
        val store = store()
        store.append("first")
        store.append("second")
        store.append("third")

        assertThat(store.loadAll().map { it.raw })
            .containsExactly("first", "second", "third").inOrder()
    }

    @Test
    fun `a temp file never survives a successful write`() {        store().append("text")

        assertThat(dir().listFiles()!!.filter { it.name.endsWith(".tmp") }).isEmpty()
    }

    @Test
    fun `an unparseable file is skipped and the rest survive`() {
        val store = store()
        store.append("kept")
        File(dir(), "20261119-1201-deadbeef.json").writeText("{not json", Charsets.UTF_8)

        assertThat(store.loadAll().map { it.raw }).containsExactly("kept")
        val damaged = store.loadDamaged().single()
        assertThat(damaged.fileName).isEqualTo("20261119-1201-deadbeef.json")
        assertThat(damaged.reason).isEqualTo(DictationStore.DamageReason.UNPARSEABLE)
        assertThat(damaged.restorable).isFalse()
    }

    // --- #339: damaged files are reported, not silently dropped ---

    private fun writeJson(id: String, body: String = """{"id":"$id","raw":"restored text","createdAtMs":5000,"updatedAtMs":5000}""") {
        dir().mkdirs()
        File(dir(), "$id.json").writeText(body, Charsets.UTF_8)
    }

    private fun writeTemp(id: String, body: String = """{"id":"$id","raw":"restored text","createdAtMs":5000,"updatedAtMs":5000}""") {
        dir().mkdirs()
        File(dir(), "$id.json.tmp").writeText(body, Charsets.UTF_8)
    }

    @Test
    fun `an empty file is damaged with the empty reason`() {
        val store = store()
        store.append("kept")
        File(dir(), "20261119-1202-empty001.json").writeText("", Charsets.UTF_8)

        assertThat(store.loadAll().map { it.raw }).containsExactly("kept")
        val damaged = store.loadDamaged().single()
        assertThat(damaged.reason).isEqualTo(DictationStore.DamageReason.EMPTY_FILE)
    }

    @Test
    fun `valid json with a blank id is damaged with the blank id reason`() {
        val store = store()
        writeJson("20261119-1203-blankid1", """{"id":"  ","raw":"text","createdAtMs":1,"updatedAtMs":1}""")

        assertThat(store.loadAll()).isEmpty()
        val damaged = store.loadDamaged().single()
        assertThat(damaged.reason).isEqualTo(DictationStore.DamageReason.BLANK_ID)
    }

    @Test
    fun `valid json with an empty raw is neither loaded nor damaged - the app writes it itself`() {
        val store = store()
        val dictation = store.append("kept")
        store.updateRaw(dictation.id, "")

        assertThat(store.loadAll()).isEmpty()
        assertThat(store.loadDamaged()).isEmpty()
    }

    @Test
    fun `discardDamaged deletes exactly the reported file and refuses path traversal`() {
        val store = store()
        dir().mkdirs()
        File(dir(), "20261119-1204-badbad01.json").writeText("{not json", Charsets.UTF_8)
        val outside = File(context.filesDir, "outside.json").apply { writeText("keep") }

        assertThat(store.discardDamaged("../outside.json")).isFalse()
        assertThat(store.discardDamaged("sub/20261119-1204-badbad01.json")).isFalse()
        assertThat(store.discardDamaged("outside.json")).isFalse()
        assertThat(store.discardDamaged("20261119-1204-badbad01.txt")).isFalse()
        assertThat(outside.isFile).isTrue()

        assertThat(store.discardDamaged("20261119-1204-badbad01.json")).isTrue()
        assertThat(File(dir(), "20261119-1204-badbad01.json").exists()).isFalse()
        assertThat(store.loadDamaged()).isEmpty()
        assertThat(store.discardDamaged("20261119-1204-badbad01.json")).isFalse()
    }

    @Test
    fun `a parseable temp file without a json is restorable and hidden from loadAll`() {
        val store = store()
        val id = "20261119-1205-temp0001"
        writeTemp(id)

        assertThat(store.loadAll()).isEmpty()
        val damaged = store.loadDamaged().single()
        assertThat(damaged.fileName).isEqualTo("$id.json.tmp")
        assertThat(damaged.reason).isEqualTo(DictationStore.DamageReason.TEMP_RESTORABLE)
        assertThat(damaged.restorable).isTrue()
    }

    @Test
    fun `an unparseable temp file is damaged without restore`() {
        val store = store()
        writeTemp("20261119-1206-temp0002", "{not json")

        val damaged = store.loadDamaged().single()
        assertThat(damaged.reason).isEqualTo(DictationStore.DamageReason.TEMP_UNRECOVERABLE)
        assertThat(damaged.restorable).isFalse()
    }

    @Test
    fun `a temp file beside a readable json is a stale rest and gets no page`() {
        val store = store()
        val dictation = store.append("kept")
        writeTemp(dictation.id)

        assertThat(store.loadAll().map { it.raw }).containsExactly("kept")
        assertThat(store.loadDamaged()).isEmpty()
    }

    @Test
    fun `restoreTemp renames the temp to json and after that edit, prune and clear all work`() {
        val store = store(cap = 1)
        store.append("older")
        clock += 1_000
        val id = "20261119-1207-temp0003"
        writeTemp(id)

        assertThat(store.restoreTemp("$id.json.tmp")).isTrue()

        assertThat(File(dir(), "$id.json.tmp").exists()).isFalse()
        assertThat(File(dir(), "$id.json").isFile).isTrue()
        assertThat(store.loadDamaged()).isEmpty()
        assertThat(store.loadAll().map { it.id }).containsExactly("20261119-1200-00000001", id).inOrder()

        // edit works: the restored file is an ordinary stored dictation
        assertThat(store.updateRaw(id, "edited after restore")!!.raw).isEqualTo("edited after restore")

        // prune can evict it again (it is a real FIFO entry)
        store.pruneToSize()
        assertThat(store.loadAll().map { it.id }).containsExactly(id)

        // clear deletes it
        store.clear()
        assertThat(store.loadAll()).isEmpty()
        assertThat(File(dir(), "$id.json").exists()).isFalse()
    }

    @Test
    fun `restoreTemp refuses traversal names and an existing target`() {
        val store = store()
        val id = "20261119-1208-temp0004"
        writeTemp(id)
        writeJson(id) // a stale or damaged target already occupies the id

        assertThat(store.restoreTemp("../$id.json.tmp")).isFalse()
        assertThat(store.restoreTemp("$id.json")).isFalse()
        assertThat(store.restoreTemp(id)).isFalse()
        assertThat(store.restoreTemp("$id.json.tmp")).isFalse()
        assertThat(File(dir(), "$id.json.tmp").isFile).isTrue()
    }

    @Test
    fun `a temp file beside an unreadable json is restorable once the damaged json is dismissed`() {
        val store = store()
        val id = "20261119-1209-temp0005"
        writeJson(id, "{not json")
        writeTemp(id)

        val damaged = store.loadDamaged()
        assertThat(damaged.map { it.fileName }).containsExactly("$id.json", "$id.json.tmp")
        assertThat(damaged.first { it.fileName.endsWith(".tmp") }.restorable).isTrue()

        // the target exists (damaged) — restore refuses, nothing is overwritten
        assertThat(store.restoreTemp("$id.json.tmp")).isFalse()
        assertThat(File(dir(), "$id.json").readText(Charsets.UTF_8)).isEqualTo("{not json")

        // dismissing the damaged file clears the way
        assertThat(store.discardDamaged("$id.json")).isTrue()
        assertThat(store.restoreTemp("$id.json.tmp")).isTrue()
        assertThat(store.loadAll().map { it.raw }).containsExactly("restored text")
        assertThat(store.loadDamaged()).isEmpty()
    }

    @Test
    fun `a damaged file never counts against the fifo and is never pruned`() {
        val store = store(cap = 1)
        store.append("a")
        clock += 1_000
        store.append("b")
        dir().mkdirs()
        File(dir(), "20261119-1210-broken01.json").writeText("{not json", Charsets.UTF_8)

        store.pruneToSize()

        assertThat(store.loadAll().map { it.raw }).containsExactly("b")
        assertThat(store.loadDamaged().map { it.fileName }).containsExactly("20261119-1210-broken01.json")
    }

    @Test
    fun `a second store instance sees the persisted dictations`() {
        store().append("survives")

        val reopened = store()
        assertThat(reopened.loadAll().map { it.raw }).containsExactly("survives")
    }

    @Test
    fun `updateRaw discards the polished transcript`() {
        val store = store()
        val dictation = store.append("raw")
        store.applyPolish(dictation.id, "polished", "headline", "English")

        val updated = store.updateRaw(dictation.id, "raw, edited")

        assertThat(updated!!.raw).isEqualTo("raw, edited")
        assertThat(updated.polished).isNull()
        // #305: the summary survives a raw edit.
        assertThat(updated.summary).isEqualTo("headline")
        assertThat(updated.summaryLanguage).isEqualTo("English")
        val reloaded = store.loadAll().single()
        assertThat(reloaded.polished).isNull()
        assertThat(reloaded.summary).isEqualTo("headline")
        assertThat(reloaded.summaryLanguage).isEqualTo("English")
    }

    @Test
    fun `updatePolished keeps the raw text and overwrites the single slot`() {
        val store = store()
        val dictation = store.append("raw")

        store.updatePolished(dictation.id, "first polish")
        store.updatePolished(dictation.id, "second polish")

        val reloaded = store.loadAll().single()
        assertThat(reloaded.raw).isEqualTo("raw")
        assertThat(reloaded.polished).isEqualTo("second polish")
    }

    @Test
    fun `updating an unknown id is a no-op`() {
        val store = store()
        store.append("x")

        assertThat(store.updateRaw("missing", "y")).isNull()
        assertThat(store.loadAll().map { it.raw }).containsExactly("x")
    }

    @Test
    fun `pruneToSize keeps the newest dictations when the cap shrinks`() {
        val store = store(cap = 5)
        repeat(4) {
            store.append("d-$it")
            clock += 1_000
        }

        val shrunk = store(cap = 2)
        shrunk.pruneToSize()

        assertThat(shrunk.loadAll().map { it.raw }).containsExactly("d-2", "d-3").inOrder()
    }

    @Test
    fun `a cap below one still keeps the newest dictation`() {
        val store = store(cap = 0)
        store.append("a")
        clock += 1_000
        store.append("b")

        assertThat(store.loadAll().map { it.raw }).containsExactly("b")
    }

    @Test
    fun `clear removes every dictation`() {
        val store = store()
        store.append("a")
        store.append("b")

        store.clear()

        assertThat(store.loadAll()).isEmpty()
        assertThat(dir().listFiles()!!.filter { it.name.endsWith(".json") }).isEmpty()
    }

    @Test
    fun `a real edit moves the dictation to the end of the mru order`() {
        val store = store(cap = 10)
        store.append("a")
        clock += 1_000
        store.append("b")
        clock += 1_000
        store.append("c")
        val a = store.loadAll().first { it.raw == "a" }

        store.updateRaw(a.id, "a edited")

        assertThat(store.loadAll().map { it.raw })
            .containsExactly("b", "c", "a edited").inOrder()
    }

    @Test
    fun `a changed polished text also bumps the mru position`() {
        val store = store(cap = 10)
        store.append("a")
        clock += 1_000
        store.append("b")
        val a = store.loadAll().first { it.raw == "a" }

        store.updatePolished(a.id, "polished a")

        assertThat(store.loadAll().map { it.raw }).containsExactly("b", "a").inOrder()
    }

    @Test
    fun `an unchanged write neither bumps the stamp nor the order`() {
        val store = store(cap = 10)
        store.append("a")
        clock += 1_000
        store.append("b")
        val a = store.loadAll().first { it.raw == "a" }
        val before = store.loadAll()

        store.updateRaw(a.id, "a")
        store.updatePolished(a.id, null)

        assertThat(store.loadAll()).isEqualTo(before)
    }

    @Test
    fun `pruning evicts the least recently edited dictation`() {
        val store = store(cap = 2)
        store.append("a")
        clock += 1_000
        store.append("b")
        clock += 1_000
        store.append("c") // evicts a
        val b = store.loadAll().first { it.raw == "b" }

        store.updateRaw(b.id, "b edited") // c is now the least recently edited
        store.append("d")

        assertThat(store.loadAll().map { it.raw })
            .containsExactly("b edited", "d").inOrder()
    }

    @Test
    fun `a legacy file without a touch stamp falls back to its creation time`() {
        val id = "20261119-1200-legacy01"
        dir().mkdirs()
        File(dir(), "$id.json").writeText(
            """{"id":"$id","raw":"legacy","createdAtMs":4242}""",
            Charsets.UTF_8
        )

        val loaded = store().loadAll().single()

        assertThat(loaded.raw).isEqualTo("legacy")
        assertThat(loaded.createdAtMs).isEqualTo(4242L)
        assertThat(loaded.updatedAtMs).isEqualTo(4242L)
    }

    // --- promote (#178: polished becomes raw) and clear-polished ---

    @Test
    fun `promote moves the polished text into raw and clears the polished slot`() {
        val store = store()
        val dictation = store.append("raw")
        store.updatePolished(dictation.id, "polished")

        val promoted = store.replaceRawWithPolished(dictation.id)

        assertThat(promoted!!.raw).isEqualTo("polished")
        assertThat(promoted.polished).isNull()
        val reloaded = store.loadAll().single()
        assertThat(reloaded.raw).isEqualTo("polished")
        assertThat(reloaded.polished).isNull()
    }

    /** #208: a touch never CREATES an entry — only ＋/compose does. */
    @Test
    fun `promote, edit and polish stay on their dictation without instantiating a new one`() {
        val store = store(cap = 10)
        val a = store.append("a")
        clock += 1_000
        store.append("b")
        val idsBefore = store.loadAll().map { it.id }.toSet()

        store.updateRaw(a.id, "a edited")
        store.updatePolished(a.id, "a polished")
        store.replaceRawWithPolished(a.id)

        val after = store.loadAll()
        assertThat(after.map { it.id }).containsExactlyElementsIn(idsBefore)
        assertThat(after).hasSize(2)
    }

    @Test
    fun `promote without a polished text is a no-op and returns null`() {
        val store = store()
        val dictation = store.append("raw")
        val before = store.loadAll()

        assertThat(store.replaceRawWithPolished(dictation.id)).isNull()

        assertThat(store.loadAll()).isEqualTo(before)
    }

    @Test
    fun `promote on an unknown id is a no-op and returns null`() {
        val store = store()
        store.append("raw")

        assertThat(store.replaceRawWithPolished("missing")).isNull()
        assertThat(store.loadAll().map { it.raw }).containsExactly("raw")
    }

    @Test
    fun `promoting when raw already equals polished is a strict no-op`() {
        val store = store(cap = 10)
        store.append("a")
        clock += 1_000
        store.append("b")
        val a = store.loadAll().first { it.raw == "a" }
        store.updatePolished(a.id, "a") // same text as raw
        val before = store.loadAll()

        val promoted = store.replaceRawWithPolished(a.id)

        assertThat(promoted!!.raw).isEqualTo("a")
        assertThat(promoted.polished).isEqualTo("a")
        assertThat(store.loadAll()).isEqualTo(before)
    }

    @Test
    fun `a real promotion bumps the dictation to the end of the mru order`() {
        val store = store(cap = 10)
        store.append("a")
        clock += 1_000
        store.append("b")
        val a = store.loadAll().first { it.raw == "a" }
        store.updatePolished(a.id, "a polished")

        store.replaceRawWithPolished(a.id)

        assertThat(store.loadAll().map { it.raw })
            .containsExactly("b", "a polished").inOrder()
    }

    @Test
    fun `clearPolishedKeepingSummary empties the slot to null and keeps the raw text`() {
        val store = store()
        val dictation = store.append("raw")
        store.updatePolished(dictation.id, "polished")

        val cleared = store.clearPolishedKeepingSummary(dictation.id)

        assertThat(cleared!!.polished).isNull()
        assertThat(cleared.raw).isEqualTo("raw")
        val reloaded = store.loadAll().single()
        assertThat(reloaded.polished).isNull()
        assertThat(reloaded.raw).isEqualTo("raw")
    }

    @Test
    fun `clearing a filled polished slot bumps the mru position`() {
        val store = store(cap = 10)
        store.append("a")
        clock += 1_000
        store.append("b")
        val a = store.loadAll().first { it.raw == "a" }
        store.updatePolished(a.id, "polished a")
        clock += 1_000

        store.clearPolishedKeepingSummary(a.id)

        assertThat(store.loadAll().map { it.raw }).containsExactly("b", "a").inOrder()
    }

    @Test
    fun `clearing an already empty slot is a strict no-op`() {
        val store = store(cap = 10)
        store.append("a")
        clock += 1_000
        store.append("b")
        val a = store.loadAll().first { it.raw == "a" }
        val before = store.loadAll()

        assertThat(store.clearPolishedKeepingSummary(a.id)!!.polished).isNull()

        assertThat(store.loadAll()).isEqualTo(before)
    }

    @Test
    fun `clearPolishedKeepingSummary on an unknown id returns null`() {
        val store = store()

        assertThat(store.clearPolishedKeepingSummary("missing")).isNull()
    }

    @Test
    fun `a dictation id is local-time prefixed and path safe`() {
        val id = newDictationId(Date(1_700_000_000_000L), Random(7))

        val prefix = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(1_700_000_000_000L))
        assertThat(id).matches("$prefix-[0-9a-f]{8}")
        assertThat(id).doesNotContain("/")
    }

    // --- #271: the summary as a polish artifact ---

    @Test
    fun `applyPolish writes the polished slot and the summary in one write`() {
        val store = store(cap = 10)
        store.append("a")
        clock += 1_000
        store.append("b")
        val a = store.loadAll().first { it.raw == "a" }
        val newestBefore = store.loadAll().last().updatedAtMs

        val applied = store.applyPolish(a.id, "polished a", "short headline", "English")

        assertThat(applied!!.polished).isEqualTo("polished a")
        assertThat(applied.summary).isEqualTo("short headline")
        assertThat(applied.summaryLanguage).isEqualTo("English")
        val reloaded = store.loadAll().last()
        assertThat(reloaded.id).isEqualTo(a.id)
        assertThat(reloaded.summary).isEqualTo("short headline")
        // ONE hole: the single update stamped it above the previous newest.
        assertThat(reloaded.updatedAtMs).isGreaterThan(newestBefore)
        assertThat(store.loadAll()).hasSize(2)
    }

    @Test
    fun `applyPolish stores a blank summary as null and drops its language`() {
        val store = store()
        val dictation = store.append("raw")

        val applied = store.applyPolish(dictation.id, "polished", "   ", "English")

        assertThat(applied!!.summary).isNull()
        assertThat(applied.summaryLanguage).isNull()
    }

    @Test
    fun `applyPolish keeps a null language, which is the keep-language value`() {
        val store = store()
        val dictation = store.append("raw")

        val applied = store.applyPolish(dictation.id, "polished", "headline", null)

        assertThat(applied!!.summary).isEqualTo("headline")
        assertThat(applied.summaryLanguage).isNull()
    }

    @Test
    fun `a raw edit keeps the summary and its language`() {
        val store = store()
        val dictation = store.append("raw")
        store.applyPolish(dictation.id, "polished", "headline", "English")

        val updated = store.updateRaw(dictation.id, "raw, edited")

        assertThat(updated!!.polished).isNull()
        assertThat(updated.summary).isEqualTo("headline")
        assertThat(updated.summaryLanguage).isEqualTo("English")
    }

    @Test
    fun `a replaced polished slot keeps the summary and its language`() {
        val store = store()
        val dictation = store.append("raw")
        store.applyPolish(dictation.id, "polished", "headline", "English")

        val updated = store.updatePolished(dictation.id, "another polish")

        assertThat(updated!!.polished).isEqualTo("another polish")
        assertThat(updated.summary).isEqualTo("headline")
        assertThat(updated.summaryLanguage).isEqualTo("English")
    }

    /** #305: promote then a light raw edit must keep the headline of the text. */
    @Test
    fun `a raw edit after promote keeps the summary`() {
        val store = store()
        val dictation = store.append("raw")
        store.applyPolish(dictation.id, "polished text", "headline", "English")
        store.replaceRawWithPolished(dictation.id)

        val updated = store.updateRaw(dictation.id, "polished text, edited")

        assertThat(updated!!.raw).isEqualTo("polished text, edited")
        assertThat(updated.polished).isNull()
        assertThat(updated.summary).isEqualTo("headline")
        assertThat(updated.summaryLanguage).isEqualTo("English")
        val reloaded = store.loadAll().single()
        assertThat(reloaded.summary).isEqualTo("headline")
        assertThat(reloaded.summaryLanguage).isEqualTo("English")
    }

    /**
     * #302 Q7: the long-press clear empties ONLY the polished slot; the
     * summary and its language stay (the headline is still the page's title).
     */
    @Test
    fun `clearPolishedKeepingSummary keeps the summary and its language`() {
        val store = store()
        val dictation = store.append("raw")
        store.applyPolish(dictation.id, "polished", "headline", "English")

        val cleared = store.clearPolishedKeepingSummary(dictation.id)

        assertThat(cleared!!.polished).isNull()
        assertThat(cleared.summary).isEqualTo("headline")
        assertThat(cleared.summaryLanguage).isEqualTo("English")
        val reloaded = store.loadAll().single()
        assertThat(reloaded.polished).isNull()
        assertThat(reloaded.summary).isEqualTo("headline")
        assertThat(reloaded.summaryLanguage).isEqualTo("English")
    }

    /** #208/#271: promote is a MOVE — the headline still describes the text. */
    @Test
    fun `promote keeps the summary - it describes the text that became raw`() {
        val store = store()
        val dictation = store.append("raw")
        store.applyPolish(dictation.id, "polished text", "headline", "English")

        val promoted = store.replaceRawWithPolished(dictation.id)

        assertThat(promoted!!.raw).isEqualTo("polished text")
        assertThat(promoted.polished).isNull()
        assertThat(promoted.summary).isEqualTo("headline")
        assertThat(promoted.summaryLanguage).isEqualTo("English")
        val reloaded = store.loadAll().single()
        assertThat(reloaded.summary).isEqualTo("headline")
        assertThat(reloaded.summaryLanguage).isEqualTo("English")
    }

    /**
     * Review N2 (#271): `applyPolish` needs no separate no-op guard — it runs
     * through `update()`, whose value comparison is the guard. Writing the SAME
     * (polished, summary, language) triple again must neither bump the stamp
     * nor reorder the ring (#173), exactly like `updatePolished`.
     */
    @Test
    fun `an unchanged applyPolish is a strict no-op - no stamp bump, no reorder`() {
        val store = store(cap = 10)
        store.append("a")
        clock += 1_000
        store.append("b")
        val a = store.loadAll().first { it.raw == "a" }
        store.applyPolish(a.id, "polished a", "headline a", "English")
        val before = store.loadAll()

        val applied = store.applyPolish(a.id, "polished a", "headline a", "English")

        assertThat(applied).isEqualTo(before.last())
        assertThat(store.loadAll()).isEqualTo(before)
    }

    // --- #341: a failed write is reported, not swallowed ---

    /** Deterministic failure: a regular file where the dictation directory belongs. */
    private fun sabotageDictationDir() {
        dir().deleteRecursively()
        dir().parentFile!!.mkdirs()
        dir().writeText("not a directory", Charsets.UTF_8)
    }

    @Test
    fun `a failed write reports the failure through the listener and still logs`() {
        sabotageDictationDir()
        val failures = mutableListOf<Dictation>()
        val store = store(onWriteFailed = { failures += it })

        val created = store.append("lost text")

        assertThat(failures).hasSize(1)
        assertThat(failures.single().id).isEqualTo(created.id)
        assertThat(failures.single().raw).isEqualTo("lost text")
        assertThat(store.loadAll()).isEmpty()
    }

    @Test
    fun `a failed write without a listener does not throw`() {
        sabotageDictationDir()
        val store = store()

        val created = store.append("lost text")

        assertThat(created.raw).isEqualTo("lost text")
        assertThat(store.loadAll()).isEmpty()
    }

    @Test
    fun `a throwing write-failure listener does not break the write path`() {
        sabotageDictationDir()
        val store = store(onWriteFailed = { error("listener broke") })

        val created = store.append("lost text")

        assertThat(created.raw).isEqualTo("lost text")
        assertThat(store.loadAll()).isEmpty()
    }

    @Test
    fun `appendVerified returns the dictation when the write landed`() {
        val store = store()

        val created = store.appendVerified("saved text")

        assertThat(created).isNotNull()
        assertThat(created!!.raw).isEqualTo("saved text")
        assertThat(store.loadAll().map { it.id }).contains(created.id)
    }

    @Test
    fun `appendVerified returns null on a failed write and the listener still fires`() {
        sabotageDictationDir()
        val failures = mutableListOf<Dictation>()
        val store = store(onWriteFailed = { failures += it })

        val created = store.appendVerified("lost text")

        assertThat(created).isNull()
        assertThat(failures).hasSize(1)
        assertThat(failures.single().raw).isEqualTo("lost text")
        assertThat(store.loadAll()).isEmpty()
    }

    @Test
    fun `a file written before the summary fields existed parses with nulls`() {
        val id = "20261119-1200-nosummary"
        dir().mkdirs()
        File(dir(), "$id.json").writeText(
            """{"id":"$id","raw":"legacy","polished":"polished","createdAtMs":4242,"updatedAtMs":4242}""",
            Charsets.UTF_8
        )

        val loaded = store().loadAll().single()

        assertThat(loaded.polished).isEqualTo("polished")
        assertThat(loaded.summary).isNull()
        assertThat(loaded.summaryLanguage).isNull()
    }
}
