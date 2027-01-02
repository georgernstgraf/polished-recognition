package com.georgernstgraf.polishedrecognition.dictation

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date

/**
 * The Workbench's dictation FIFO (#167, epic #166 D2/D4/D14).
 *
 * **One file per dictation** under [DIR_NAME] in `filesDir`, never
 * SharedPreferences: the whole file is rewritten on every `apply()`, which
 * would lose exactly the edits D14 wants to keep. Writes are temp file +
 * rename, so a crash never leaves a half-written dictation.
 *
 * The directory is excluded from cloud backup and device transfer in both
 * rule files (`res/xml/backup_rules.xml` for API 30,
 * `res/xml/data_extraction_rules.xml` for API 31+); `BackupRulesTest` pins
 * [DIR_NAME] to them.
 *
 * Corpus tolerance: an unparseable file is skipped with a warning — one
 * corrupt file must not blind the whole FIFO (same rule as
 * `BundleIo.loadAll`).
 *
 * #339: skipping is no longer silent. [loadAll] keeps its contract (only
 * readable dictations), while [loadDamaged] reports every file that could
 * not be loaded — parse errors, empty files, a missing id, and leftover
 * `.json.tmp` files of an interrupted save — so the Workbench can show them
 * as pages instead of letting the history shrink without a word.
 */
class DictationStore(
    context: Context,
    /**
     * The configured FIFO depth (D2). Read on every append/prune so a Settings
     * change applies without rebuilding the store.
     */
    private val fifoSize: () -> Int = { DEFAULT_FIFO_SIZE },
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: (Date) -> String = { newDictationId(it) },
    /**
     * #341: invoked after a failed write so the surface can make the failure
     * visible; the technical cause stays in the log. Runs under the store's
     * `@Synchronized` lock — keep it lightweight and never call back into
     * the store.
     */
    private val onWriteFailed: (Dictation) -> Unit = {},
) {

    /** #339: why a file could not be loaded as a dictation. */
    enum class DamageReason {
        /** The file holds no parseable JSON (truncated, garbage). */
        UNPARSEABLE,

        /** The file exists but is empty. */
        EMPTY_FILE,

        /** The JSON parsed but carries no dictation id. */
        BLANK_ID,

        /** A leftover `.json.tmp` whose content cannot be recovered. */
        TEMP_UNRECOVERABLE,

        /** A parseable `.json.tmp` of an interrupted save — restorable. */
        TEMP_RESTORABLE,
    }

    /**
     * #339: one reported non-dictation file in [DIR_NAME]. [fileName] is the
     * plain file name the Workbench passes back to [discardDamaged] /
     * [restoreTemp]; [changedAtMs] is the file's last-modified instant (or the
     * id prefix), `null` when neither exists.
     */
    data class DamagedDictation(
        val fileName: String,
        val changedAtMs: Long?,
        val reason: DamageReason,
    ) {
        /** A parseable interrupted save that [restoreTemp] can turn into a dictation. */
        val restorable: Boolean get() = reason == DamageReason.TEMP_RESTORABLE
    }

    private val gson = Gson()
    private val dir = File(context.applicationContext.filesDir, DIR_NAME)

    /**
     * All kept dictations, **least recently edited first** (#173, decision 5).
     * The ring's "newest" is the last element, and [pruneToSize] evicts from
     * the front — display order and eviction order cannot disagree.
     *
     * An entry is only ever created by [append] — a mere glance at the
     * Workbench never evicts a real dictation (D4).
     */
    @Synchronized
    fun loadAll(): List<Dictation> =
        scan().dictations.sortedWith(compareBy({ it.updatedAtMs }, { it.id }))

    /**
     * #339: every file in [DIR_NAME] that could not be loaded as a dictation —
     * the files [loadAll] must skip, surfaced instead of silently dropped.
     * [loadAll] and this query read the store through the same scan, so they
     * can never disagree about which file is which.
     *
     * A **valid** JSON with a blank `raw` is NOT reported: the Workbench writes
     * that state itself when the user empties the raw field, so it is neither
     * damage nor news. Only what the app never writes counts: parse errors,
     * empty files, a blank id, and leftover temp files of an interrupted save.
     */
    @Synchronized
    fun loadDamaged(): List<DamagedDictation> = scan().damaged

    /**
     * #339: deletes ONE reported file by its plain name inside [DIR_NAME].
     * Anything that is not a direct child `.json`/`.json.tmp` file is refused
     * (no path traversal, no other directory).
     */
    @Synchronized
    fun discardDamaged(fileName: String): Boolean {
        val file = dictationFileNamed(fileName) ?: return false
        return file.isFile && file.delete()
    }

    /**
     * #339 (F2): turns an interrupted save back into a dictation — renames
     * `<name>.json.tmp` to `<id>.json` where `id` comes from the parsed JSON,
     * ONLY when the target does not exist yet (no overwrite, ever). The plain
     * file name is validated like [discardDamaged]; the parsed id must be path
     * safe. A refusal leaves the temp file untouched (the page stays).
     */
    @Synchronized
    fun restoreTemp(fileName: String): Boolean {
        if (!fileName.endsWith(TEMP_SUFFIX)) return false
        val temp = dictationFileNamed(fileName) ?: return false
        if (!temp.isFile) return false
        val outcome = readOutcome(temp)
        val parsed = (outcome as? ReadOutcome.Ok)?.dictation ?: return false
        val id = parsed.id
        if (!SAFE_ID.matches(id) || id.contains("..")) return false
        val target = fileFor(id)
        if (target.exists()) return false
        return temp.renameTo(target)
    }

    /**
     * Creates a dictation for [raw] and prunes the FIFO to its configured
     * depth in the same call (D4: the entry exists as soon as the first
     * transcript arrives — or the compose slot is materialised, #173).
     *
     * #375: `prune = false` keeps the stored-only `pruneToSize` out of the
     * write — the app's mixed cap ([com.georgernstgraf.polishedrecognition.dictation.WorkbenchFifoEnforcer],
     * stored dictations AND unhealed leftovers) runs around the append and is
     * the ONE rule then.
     */
    @Synchronized
    fun append(raw: String, prune: Boolean = true): Dictation {
        // Strictly increasing stamps: two dictations created in the same
        // millisecond must still have a stable FIFO order (the file id is
        // random), so the newest is always `max(now, newest + 1)`. The
        // touch stamp additionally respects the newest *edit*, so a new
        // dictation is the ring's last entry even when an old one was just
        // edited "into the future" by the same rule.
        val existing = loadAll()
        val newestCreated = existing.maxOfOrNull { it.createdAtMs } ?: 0L
        val newestEdited = existing.maxOfOrNull { it.updatedAtMs } ?: 0L
        val createdAt = maxOf(now(), newestCreated + 1)
        val dictation = Dictation(
            id = newId(Date(createdAt)),
            raw = raw,
            createdAtMs = createdAt,
            updatedAtMs = maxOf(createdAt, newestEdited + 1)
        )
        ensureDir()
        write(dictation)
        if (prune) pruneToSize()
        return dictation
    }

    /**
     * #341: the IME salvage write — [append] plus a read-back like the
     * recovery coordinator's, so a failed write is reported to the caller
     * instead of being assumed saved. Returns the created dictation only when
     * it really landed in [loadAll]; `null` otherwise. #375: [prune] is
     * forwarded to [append].
     */
    @Synchronized
    fun appendVerified(raw: String, prune: Boolean = true): Dictation? {
        val created = append(raw, prune = prune)
        return created.takeIf { loadAll().any { it.id == created.id } }
    }

    /**
     * #375: deletes ONE dictation by its id — the FIFO cap's eviction path
     * for a stored page (the leftover path goes through the journal's
     * `markDismissed`). Refuses unsafe ids (no path traversal) and returns
     * `false` when the file is absent.
     */
    @Synchronized
    fun deleteById(id: String): Boolean {
        if (!SAFE_ID.matches(id) || id.contains("..")) return false
        val file = fileFor(id)
        return file.isFile && file.delete()
    }

    /**
     * Replaces the raw text and **discards** the polished transcript — a raw
     * edit never leaves stale polished text behind (inherited rule, no
     * confirmation and no silent re-polish).
     *
     * #305: the summary and its language **survive** the edit — editing the
     * dictation details never changes the headline (the issue regression: a
     * raw edit after a promote must keep the share title). Only
     * [applyPolish] replaces or deletes the summary.
     *
     * An unchanged raw text is a strict no-op: no write, no MRU bump (#173).
     */
    @Synchronized
    fun updateRaw(id: String, raw: String): Dictation? = update(id) { current ->
        if (raw == current.raw) current else current.copy(
            raw = raw,
            polished = null
        )
    }

    /**
     * Sets (or overwrites) the single polished slot; blank or `null` clears
     * it. Writing the same value again is a no-op — no MRU bump (#173).
     *
     * #305: the summary and its language **survive** a replaced polished
     * slot; only [applyPolish] (the ✦ write) replaces or deletes them.
     */
    @Synchronized
    fun updatePolished(id: String, polished: String?): Dictation? = update(id) { current ->
        val normalized = polished?.takeIf { it.isNotBlank() }
        if (normalized == current.polished) current else current.copy(
            polished = normalized
        )
    }

    /**
     * #271: **the one write of a ✦ run** — polished text and its summary land
     * together, in ONE `update()`, so the MRU stamp bumps exactly once and the
     * page shows both at the same moment (a summary-only write would reorder
     * the ring a second time).
     *
     * #305: this is the ONLY writer that replaces or deletes the summary —
     * edits ([updateRaw], [updatePolished], promote, long-press clear) keep it.
     *
     * A blank or `null` summary is stored as `null` (never `""`), and then
     * [summaryLanguage] is dropped with it — a language without a summary
     * would claim a headline that does not exist.
     */
    @Synchronized
    fun applyPolish(
        id: String,
        polished: String?,
        summary: String?,
        summaryLanguage: String?
    ): Dictation? = update(id) { current ->
        val normalizedPolished = polished?.takeIf { it.isNotBlank() }
        val normalizedSummary = summary?.takeIf { it.isNotBlank() }
        current.copy(
            polished = normalizedPolished,
            summary = normalizedSummary,
            summaryLanguage = if (normalizedSummary == null) null else summaryLanguage
        )
    }

    /**
     * **Promote**: the polished text becomes the raw text and the polished
     * slot is **cleared** (#208: a move, not a copy — a promotion that left
     * its own text in place showed the same content twice, in the fields and
     * across the ring's pages). A real promotion is a write like any other
     * content change.
     *
     * #271/#305: the summary **survives** the promotion — it describes exactly
     * the text that is now Raw, and a promote is a move, not a new dictation.
     * Only [applyPolish] replaces or deletes the summary.
     *
     * No polished text means nothing to promote: `null`, no write. Promoting
     * when `raw == polished` already holds is a strict no-op — no write
     * (same rule as [updatePolished]).
     */
    @Synchronized
    fun replaceRawWithPolished(id: String): Dictation? {
        val current = read(fileFor(id)) ?: return null
        val polished = current.polished ?: return null
        if (polished == current.raw) return current
        return update(id) { it.copy(raw = polished, polished = null) }
    }

    /**
     * #302 Q7: empties the single polished slot — `null`, never `""` — and
     * bumps the MRU stamp, while the summary (and its language) **survive**.
     * The long-press in the Polished field clears only the polish; the
     * headline stays the page's title. Clearing an already empty slot is the
     * usual no-op (no write, no MRU bump).
     */
    @Synchronized
    fun clearPolishedKeepingSummary(id: String): Dictation? = update(id) { current ->
        if (current.polished == null) current else current.copy(polished = null)
    }

    /** Deletes every kept dictation. */
    @Synchronized
    fun clear() {
        dictationFiles().forEach { it.delete() }
    }

    /**
     * Enforces the current FIFO depth (a shrunk Settings value prunes on save,
     * #172). The **least recently edited** dictations go first (#173); the
     * newest survives even at a cap below one.
     */
    @Synchronized
    fun pruneToSize() {
        val cap = fifoSize().coerceAtLeast(1)
        val kept = loadAll()
        if (kept.size <= cap) return
        kept.dropLast(cap).forEach { fileFor(it.id).delete() }
    }

    /**
     * Applies [transform] and writes only when it actually changes the
     * dictation. A real change bumps [Dictation.updatedAtMs] to
     * `max(now, newest edit + 1)` — strictly increasing, so touches never tie
     * and MRU order stays deterministic (#173). An update never CREATES an
     * entry (#208): promote, edit and polish stay on their dictation; only
     * [append] (the ＋ icon and the compose slot) instantiates one.
     */
    private fun update(id: String, transform: (Dictation) -> Dictation): Dictation? {
        val file = fileFor(id)
        val current = read(file) ?: return null
        val updated = transform(current)
        if (updated == current) return current
        val newestEdited = loadAll().maxOfOrNull { it.updatedAtMs } ?: 0L
        val touched = updated.copy(updatedAtMs = maxOf(now(), newestEdited + 1))
        write(touched)
        return touched
    }

    /**
     * #341: a failed write logs the cause and reports through [onWriteFailed]
     * (exactly once, only in the exception path — the rename fallback counts
     * as saved). The listener runs under the `@Synchronized` lock of the
     * calling method.
     */
    private fun write(dictation: Dictation) {
        ensureDir()
        val target = fileFor(dictation.id)
        val temp = File(dir, "${dictation.id}$TEMP_SUFFIX")
        try {
            temp.writeText(gson.toJson(dictation), Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                // renameTo can fail on some filesystems; fall back to a direct
                // write so the dictation is never silently lost.
                target.writeText(gson.toJson(dictation), Charsets.UTF_8)
                temp.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "write failed for ${dictation.id}", e)
            temp.delete()
            // #341: the error stays in the log; the listener makes it visible
            // at the surface. Guarded so a broken listener cannot abort the
            // caller's write path.
            try {
                onWriteFailed(dictation)
            } catch (t: Throwable) {
                Log.w(TAG, "write-failure listener threw", t)
            }
        }
    }

    private fun read(file: File): Dictation? {
        if (!file.isFile) return null
        return (readOutcome(file) as? ReadOutcome.Ok)?.dictation
    }

    /** #339: the outcome of reading ONE existing file — never throws. */
    private sealed interface ReadOutcome {
        data class Ok(val dictation: Dictation) : ReadOutcome

        /** Valid JSON with a blank `raw`: app-written, neither loaded nor damaged. */
        object BlankRaw : ReadOutcome

        data class Bad(val reason: DamageReason) : ReadOutcome
    }

    private fun readOutcome(file: File): ReadOutcome {
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w(TAG, "cannot read dictation ${file.name}", e)
            return ReadOutcome.Bad(DamageReason.UNPARSEABLE)
        }
        if (text.isBlank()) return ReadOutcome.Bad(DamageReason.EMPTY_FILE)
        return try {
            val parsed = gson.fromJson(text, Dictation::class.java)
            when {
                parsed == null -> ReadOutcome.Bad(DamageReason.UNPARSEABLE)
                parsed.id.isBlank() -> ReadOutcome.Bad(DamageReason.BLANK_ID)
                parsed.raw.isBlank() -> ReadOutcome.BlankRaw
                // #173 legacy: files written before the MRU key existed carry
                // no `updatedAtMs`; Gson leaves it 0, so fall back to creation.
                // The same fallback covers files written by the 2026-11-25
                // build that briefly dropped the field (#208).
                parsed.updatedAtMs > 0 -> ReadOutcome.Ok(parsed)
                else -> ReadOutcome.Ok(parsed.copy(updatedAtMs = parsed.createdAtMs))
            }
        } catch (e: Exception) {
            Log.w(TAG, "skipping unparseable dictation ${file.name}", e)
            ReadOutcome.Bad(DamageReason.UNPARSEABLE)
        }
    }

    /** #339: the one read pass behind both [loadAll] and [loadDamaged]. */
    private data class ScanResult(
        val dictations: List<Dictation>,
        val damaged: List<DamagedDictation>
    )

    private fun scan(): ScanResult {
        val dictations = mutableListOf<Dictation>()
        val damaged = mutableListOf<DamagedDictation>()
        for (file in dictationFiles()) {
            when (val outcome = readOutcome(file)) {
                is ReadOutcome.Ok -> dictations += outcome.dictation
                ReadOutcome.BlankRaw -> Unit
                is ReadOutcome.Bad -> damaged += DamagedDictation(
                    fileName = file.name,
                    changedAtMs = changedAt(file),
                    reason = outcome.reason
                )
            }
        }
        for (file in tempFiles()) {
            val stem = file.name.removeSuffix(TEMP_SUFFIX)
            // A temp file beside a READABLE dictation is a stale rest (the
            // `.json` won the rename): no page, no noise.
            if (read(fileFor(stem)) != null) continue
            val reason = if (readOutcome(file) is ReadOutcome.Ok) {
                DamageReason.TEMP_RESTORABLE
            } else {
                DamageReason.TEMP_UNRECOVERABLE
            }
            damaged += DamagedDictation(
                fileName = file.name,
                changedAtMs = changedAt(file),
                reason = reason
            )
        }
        return ScanResult(dictations, damaged)
    }

    /**
     * #339: the file's last-modified instant, falling back to the local-time
     * prefix `yyyyMMdd-HHmm` of the id when the file system has none.
     */
    private fun changedAt(file: File): Long? {
        val mtime = file.lastModified()
        if (mtime > 0L) return mtime
        val name = file.name
        val stem = when {
            name.endsWith(TEMP_SUFFIX) -> name.removeSuffix(TEMP_SUFFIX)
            name.endsWith(JSON_SUFFIX) -> name.removeSuffix(JSON_SUFFIX)
            else -> name
        }
        if (stem.length < ID_PREFIX_LENGTH) return null
        return try {
            LocalDateTime.parse(stem.take(ID_PREFIX_LENGTH), ID_PREFIX_FORMAT)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        } catch (e: Exception) {
            null
        }
    }

    /** #339: the plain file in [dir] named [fileName] — direct children only. */
    private fun dictationFileNamed(fileName: String): File? {
        if (fileName.isEmpty()) return null
        if (fileName.contains('/') || fileName.contains('\\') || fileName.contains("..")) return null
        val isJson = fileName.endsWith(JSON_SUFFIX) && fileName.length > JSON_SUFFIX.length
        val isTemp = fileName.endsWith(TEMP_SUFFIX) && fileName.length > TEMP_SUFFIX.length
        if (!isJson && !isTemp) return null
        val file = File(dir, fileName)
        if (file.parentFile?.name != dir.name) return null
        return file
    }

    private fun dictationFiles(): List<File> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(JSON_SUFFIX) }?.toList() ?: emptyList()

    private fun tempFiles(): List<File> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(TEMP_SUFFIX) }?.toList() ?: emptyList()

    private fun fileFor(id: String) = File(dir, "$id$JSON_SUFFIX")

    private fun ensureDir() {
        if (!dir.isDirectory && !dir.mkdirs()) {
            Log.w(TAG, "cannot create $dir")
        }
    }

    companion object {
        private const val TAG = "DictationStore"

        /**
         * **Load-bearing outside this class**: both backup rule files exclude
         * exactly this directory, and `BackupRulesTest` pins the three
         * together (the #101 pattern).
         */
        const val DIR_NAME = "dictations"

        /** D2: FIFO depth when nothing was configured yet. */
        const val DEFAULT_FIFO_SIZE = 3

        /** The Settings range for the FIFO depth (#172). */
        const val MIN_FIFO_SIZE = 1
        const val MAX_FIFO_SIZE = 10

        private const val JSON_SUFFIX = ".json"
        private const val TEMP_SUFFIX = ".json.tmp"

        /** #339: the id's local-time prefix `yyyyMMdd-HHmm` (13 chars). */
        private const val ID_PREFIX_LENGTH = 13
        private val ID_PREFIX_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")

        /** #339: ids are path-safe names — no separators, no `..`. */
        private val SAFE_ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")
    }
}
