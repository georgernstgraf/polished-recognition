package com.georgernstgraf.polishedrecognition.pipeline

import com.georgernstgraf.polishedrecognition.config.BaseUrls
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.InputStream

/**
 * #355: the shipped default request shape for ONE `(baseUrl, model)` pair,
 * read from the `:core` resource `stt-defaults.json` (#352). A `null`
 * dimension means "unknown in the defaults file" — the starting-shape
 * resolution falls through to the richest shape for it.
 */
data class SttDefaultShape(
    val responseFormat: String? = null,
    val promptRefused: Boolean? = null
)

/**
 * #355: the read-only lookup of the shipped STT defaults — no network, no
 * Android types, no per-request IO. Missing, malformed or wrong-version data
 * yields an empty lookup and never throws (AFK decision 4).
 *
 * Entries are keyed by the normalized base URL ([BaseUrls.normalizeBaseUrl])
 * and the model id; queries normalize the same way, so `…/v1`, `…/v1/` and a
 * differently cased host hit the same entry. The map is immutable once built.
 */
class SttDefaults(private val entries: Map<String, Map<String, SttDefaultShape>>) {

    /**
     * The shipped default for this endpoint+model pair, or `null` when the
     * pair is unknown (or when neither dimension is known).
     */
    fun defaultFor(baseUrl: String, model: String): SttDefaultShape? {
        val shape = entries[BaseUrls.normalizeBaseUrl(baseUrl)]?.get(model) ?: return null
        if (shape.responseFormat == null && shape.promptRefused == null) return null
        return shape
    }

    companion object {

        /** The `:core` Java resource written by the #352 harness (`defaults`). */
        private const val RESOURCE =
            "com/georgernstgraf/polishedrecognition/stt-defaults.json"

        /** Only this format version is read (AFK decision 4). */
        private const val FORMAT_VERSION = 1

        /** Lazily loaded once per process; the app, the analyzer and tests share it. */
        val shipped: SttDefaults by lazy {
            fromJson(SttDefaults::class.java.classLoader.getResourceAsStream(RESOURCE))
        }

        /**
         * Tolerant parse of the defaults resource. A `null` stream, malformed
         * JSON, a wrong root, a missing/other [FORMAT_VERSION], a missing
         * `entries` object or a malformed node yields no defaults for that part
         * — every `Throwable` is caught, this function never throws.
         */
        fun fromJson(stream: InputStream?): SttDefaults {
            if (stream == null) return SttDefaults(emptyMap())
            return try {
                val root = stream.use { JsonParser().parse(it.reader(Charsets.UTF_8)) }
                parseRoot(root)
            } catch (_: Throwable) {
                SttDefaults(emptyMap())
            }
        }

        private fun parseRoot(root: JsonElement?): SttDefaults {
            if (root == null || !root.isJsonObject) return SttDefaults(emptyMap())
            val obj = root.asJsonObject
            val version = obj.get("formatVersion")
            if (version == null || !version.isJsonPrimitive ||
                !version.asJsonPrimitive.isNumber || version.asDouble != FORMAT_VERSION.toDouble()
            ) {
                return SttDefaults(emptyMap())
            }
            val entries = obj.get("entries")
            if (entries == null || !entries.isJsonObject) return SttDefaults(emptyMap())
            return SttDefaults(parseEntries(entries.asJsonObject))
        }

        private fun parseEntries(obj: JsonObject): Map<String, Map<String, SttDefaultShape>> {
            val result = linkedMapOf<String, Map<String, SttDefaultShape>>()
            for ((rawUrl, rawModels) in obj.entrySet()) {
                if (!rawModels.isJsonObject) continue
                val url = BaseUrls.normalizeBaseUrl(rawUrl)
                if (url.isEmpty()) continue
                val models = linkedMapOf<String, SttDefaultShape>()
                for ((model, rawShape) in rawModels.asJsonObject.entrySet()) {
                    if (!rawShape.isJsonObject) continue
                    val shapeObj = rawShape.asJsonObject
                    val format = shapeObj.get("responseFormat")
                        ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                        ?.asString
                        ?.takeIf {
                            it == SttRequestShape.VERBOSE_JSON || it == SttRequestShape.JSON
                        }
                    val prompt = shapeObj.get("prompt")
                        ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
                        ?.asBoolean
                    // An entry without either dimension counts as no entry (AFK decision 6).
                    if (format == null && prompt == null) continue
                    models[model] = SttDefaultShape(
                        responseFormat = format,
                        promptRefused = prompt?.let { !it }
                    )
                }
                // Two raw keys that normalize to the same URL merge their
                // model maps instead of overwriting each other.
                if (models.isNotEmpty()) {
                    result[url] = (result[url] ?: emptyMap()) + models
                }
            }
            return result
        }
    }
}
