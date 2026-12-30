package com.georgernstgraf.polishedrecognition.pipeline

/**
 * #350: the shape of one STT request the fallback ladder can step down —
 * `response_format` and whether the conditional `prompt` rides along.
 *
 * The default is the full request the app prefers: `verbose_json` (returns
 * `text` and `language` in one call) with the prompt enabled. The ladder
 * policy ([SttLadderPolicy.next]) walks down from here; since #355 the
 * starting shape is resolved once by [SttLadderPolicy.startingShape] (learned
 * → shipped default → richest) and both the runner and the callers use it.
 */
data class SttRequestShape(
    val responseFormat: String = VERBOSE_JSON,
    val prompt: Boolean = true
) {
    companion object {

        /** The default format: returns `text` plus `language`. */
        const val VERBOSE_JSON = "verbose_json"

        /** The fallback format: returns `text` only (no language field). */
        const val JSON = "json"
    }
}
