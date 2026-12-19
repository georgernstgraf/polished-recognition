package com.georgernstgraf.polishedrecognition.dictation

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * One Workbench dictation (#167, epic #166): a raw transcript plus at most one
 * polished transcript. The vocabulary is shared with `diktatwerkstatt`
 * (`CONTEXT.md`) — a dictation is what the FIFO holds, not a session and not a
 * fragment.
 *
 * [polished] is `null` until a polish arrives; a raw edit discards it
 * (inherited desktop rule, enforced by [DictationStore.updateRaw]).
 *
 * #271/#302/#305: [summary] and [summaryLanguage] are the headline (the share
 * title and the Workbench overview line) and the language it was written in.
 * They are produced by an explicit ✦ run (`null` language is a legitimate
 * value: "keep the text's language"). #305: editing the dictation details
 * never changes the summary — a raw edit, a replaced polished slot, promote
 * and the long-press clear ([DictationStore.clearPolishedKeepingSummary]) all
 * keep it; only [DictationStore.applyPolish] replaces or deletes it (a blank
 * or missing summary clears both summary and language).
 *
 * [id] is the file stem: a LOCAL-time prefix plus 8 hex characters, the same
 * shape as a session id (`yyyyMMdd-HHmm-<8hex>`) so a directory listing is
 * recognisable by dictation date/time.
 */
data class Dictation(
    val id: String,
    val raw: String,
    val polished: String? = null,
    /**
     * #271/#305: the headline of the dictation, produced by a ✦ run, `null`
     * until one produced it. It survives the polished slot (raw edits,
     * replacement polish, promote, long-press clear); only a new ✦ replaces or
     * deletes it. Never `""` (the store normalizes a blank value to `null`).
     */
    val summary: String? = null,
    /**
     * #271: the language the summary was written for — the per-visit spinner
     * value of the run that wrote it. `null` is a legit value ("keep the
     * text's language"), so `null == null` matches like any other pair.
     */
    val summaryLanguage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    /**
     * #173: the last real content change (Raw or Polished) — the MRU key the
     * FIFO sorts and evicts by. Browsing never bumps it.
     *
     * Files written before #173 carry no such field; Gson leaves the property
     * at `0`, and [DictationStore] falls back to [createdAtMs] when reading.
     */
    val updatedAtMs: Long = createdAtMs
)

/** Local-time-prefixed, path-safe dictation id (#167, mirrors `newSessionId`). */
internal fun newDictationId(now: Date, random: Random = Random.Default): String {
    val prefix = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(now)
    val suffix = (1..8).map { "0123456789abcdef"[random.nextInt(16)] }.joinToString("")
    return "$prefix-$suffix"
}
