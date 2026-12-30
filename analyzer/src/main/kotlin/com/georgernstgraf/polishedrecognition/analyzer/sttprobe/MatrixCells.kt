package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** One capability-matrix cell (port of a `matrix_cells()` tuple). */
data class MatrixCell(
    val axis: String,
    val kind: String,
    val fields: List<Pair<String, String>>,
    val fixture: String,
    val params: JsonObject
)

/**
 * The 15 matrix cell definitions ported 1:1 from `matrix_cells()` in
 * `scripts/stt-probe/probe_stt.py` (order, fields, fixtures, params).
 */
object MatrixCells {

    val FIXTURE_MEDIA: Map<String, Pair<String, String>> = mapOf(
        "wav" to ("audio.wav" to "audio/wav"),
        "wav48" to ("audio.wav" to "audio/wav"),
        "ogg" to ("audio.ogg" to "audio/ogg"),
        "mp3" to ("audio.mp3" to "audio/mpeg"),
        "bad" to ("bad.wav" to "audio/wav")
    )

    private fun paramsOf(vararg pairs: Pair<String, Any>): JsonObject {
        val obj = JsonObject()
        for ((key, value) in pairs) {
            when (value) {
                is String -> obj.addProperty(key, value)
                is Int -> obj.addProperty(key, value)
                is Boolean -> obj.addProperty(key, value)
                is List<*> -> {
                    val array = JsonArray()
                    for (item in value) array.add(item.toString())
                    obj.add(key, array)
                }
                else -> error("unsupported param value for $key")
            }
        }
        return obj
    }

    fun params(vararg pairs: Pair<String, Any>): JsonObject = paramsOf(*pairs)

    fun all(): List<MatrixCell> {
        val cells = mutableListOf<MatrixCell>()
        cells.add(
            MatrixCell(
                "baseline_verbose", "multipart",
                listOf("response_format" to "verbose_json"), "wav",
                paramsOf("response_format" to "verbose_json")
            )
        )
        cells.add(
            MatrixCell(
                "encoding_json", "json", emptyList(), "wav",
                paramsOf("encoding" to "json", "format" to "wav")
            )
        )
        for (rf in listOf("json", "text", "srt", "vtt")) {
            cells.add(
                MatrixCell(
                    "response_format_$rf", "multipart",
                    listOf("response_format" to rf), "wav",
                    paramsOf("response_format" to rf)
                )
            )
        }
        cells.add(
            MatrixCell(
                "param_language", "multipart",
                listOf("response_format" to "json", "language" to "en"), "wav",
                paramsOf("response_format" to "json", "language" to "en")
            )
        )
        cells.add(
            MatrixCell(
                "param_prompt", "multipart",
                listOf(
                    "response_format" to "json",
                    "prompt" to "Polished Recognition probe transcript."
                ),
                "wav",
                paramsOf(
                    "response_format" to "json",
                    "prompt" to "Polished Recognition probe transcript."
                )
            )
        )
        cells.add(
            MatrixCell(
                "param_keyterms", "multipart",
                listOf(
                    "response_format" to "json",
                    "keyterms" to "Polished",
                    "keyterms" to "Recognition"
                ),
                "wav",
                paramsOf(
                    "response_format" to "json",
                    "keyterms" to listOf("Polished", "Recognition")
                )
            )
        )
        cells.add(
            MatrixCell(
                "param_temperature", "multipart",
                listOf("response_format" to "json", "temperature" to "0"), "wav",
                paramsOf("response_format" to "json", "temperature" to 0)
            )
        )
        cells.add(
            MatrixCell(
                "param_timestamp_granularities", "multipart",
                listOf("response_format" to "json", "timestamp_granularities" to "word"), "wav",
                paramsOf(
                    "response_format" to "json",
                    "timestamp_granularities" to listOf("word")
                )
            )
        )
        cells.add(
            MatrixCell(
                "param_diarize", "multipart",
                listOf("response_format" to "verbose_json", "diarize" to "true"), "wav",
                paramsOf("response_format" to "verbose_json", "diarize" to true)
            )
        )
        cells.add(
            MatrixCell(
                "param_unknown_field", "multipart",
                listOf("response_format" to "json", "probe_unknown_field" to "1"), "wav",
                paramsOf("response_format" to "json", "probe_unknown_field" to "1")
            )
        )
        cells.add(
            MatrixCell(
                "format_ogg", "multipart",
                listOf("response_format" to "verbose_json"), "ogg",
                paramsOf("response_format" to "verbose_json")
            )
        )
        cells.add(
            MatrixCell(
                "error_bad_format", "multipart",
                listOf("response_format" to "verbose_json"), "bad",
                paramsOf("response_format" to "verbose_json")
            )
        )
        return cells
    }

    fun byAxis(): Map<String, MatrixCell> = all().associateBy { it.axis }
}
