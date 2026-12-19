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
 * #271/#302: [summary] and [summaryLanguage] are the headline (the share title
 * and the Workbench overview line) and the language it was written in. They
 * are DERIVED from the polish run that produced them (`null` language is a
 * legitimate value: "keep the text's language"). #302 Q6/Q7: a spinner change
 * never hides or deletes the summary; a raw edit and a replacement polish
 * discard it with the polished slot, while promote and the long-press clear
 * ([DictationStore.clearPolishedKeepingSummary]) keep it.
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
     * #271: the one-line headline of [polished], `null` until a ✦ run produced
     * it. Never `""` (the store normalizes a blank value to `null`).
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
