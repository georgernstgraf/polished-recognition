package com.georgernstgraf.polishedrecognition.config

import android.content.Context
import android.content.SharedPreferences
import com.georgernstgraf.polishedrecognition.pipeline.PromptStore
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive

/**
 * #223: the complete plaintext config transfer for Settings → Advanced.
 *
 * **Export** serializes every CONFIG preference of the app into ONE JSON
 * object `{ "version": 1, "files": { <prefs file name>: { <key>: {t, v} } } }`
 * — the three config preference files ([SettingsStore.SETTINGS_PREFS_NAME],
 * [SettingsStore.SECRETS_PREFS_NAME], [PromptStore.PREFS_NAME]) dumped as
 * type-tagged key/value pairs, so adding a setting never needs an exporter
 * change: it round-trips automatically. The version field (v1) exists for
 * future migrations.
 *
 * The **API tokens are included in plaintext** (the `stt_token` / `llm_token`
 * secrets and the per-URL vault) — a deliberate trade-off, consistent with
 * the BYO-key privacy model; the export dialog warns about it and the
 * suggested file name ([SUGGESTED_FILE_NAME]) carries the second warning.
 *
 * **Import is REPLACE-ALL** after an explicit confirmation dialog in
 * `AdvancedActivity`: the importer validates and decodes the WHOLE file
 * first (a malformed file must leave the running config untouched), then
 * wipes each config file and applies exactly what the file carries — no
 * merge, no per-section prompt.
 *
 * What is deliberately NOT part of the transfer (device-learned data, not
 * config):
 *  - the `known_apps` file (learned dictation targets; app-specific),
 *  - `opencode_session_id` in the settings file (a PER-INSTALL routing id,
 *    #153 — an import must not copy one device's identity onto another),
 *  - `stt_profiles` / `stt_profiles_version` (latency MEASUREMENTS of the
 *    old device, #116/#124 — they re-bootstrap there in minutes),
 *  - `last_share_target` / `last_share_component` (#263 — the last app the
 *    user shared to is DEVICE-bound like `known_apps`: the package may not
 *    even be installed on the importing device, and a copied value would
 *    render a missing icon or aim a later direct send at nothing).
 * A REPLACE-ALL import wipes `stt_profiles` on the importing device too
 * (it lives in the settings file): harmless — the profiles re-learn.
 */
object ConfigTransfer {

    /** The format version of the generated files; bumped only for migrations. */
    const val VERSION = 1

    /**
     * The suggested SAF file name — the second plaintext warning after the
     * export dialog's own.
     */
    const val SUGGESTED_FILE_NAME = "PLAINTEXT-KEYS-DELETE-AFTER-USE-polished-config.json"

    /** The MIME type handed to the SAF create-document dialog. */
    const val MIME_TYPE = "application/json"

    /** Thrown for a file this build cannot apply — nothing has been written then. */
    class TransferException(message: String) : Exception(message)

    /** The config preference files, in export order. */
    private val PREFS_FILES = listOf(
        SettingsStore.SETTINGS_PREFS_NAME,
        SettingsStore.SECRETS_PREFS_NAME,
        PromptStore.PREFS_NAME
    )

    /**
     * Per-file keys that are device-learned data, never exported and never
     * re-applied (see the class KDoc). The key names are pinned by
     * [com.georgernstgraf.polishedrecognition.config.ConfigTransferTest].
     */
    private val EXCLUDED_KEYS = mapOf(
        SettingsStore.SETTINGS_PREFS_NAME to setOf(
            "opencode_session_id", "stt_profiles", "stt_profiles_version",
            // #263: the last-chosen share app is device-bound (like known_apps).
            "last_share_target", "last_share_component"
        )
    )

    // Value type tags — SharedPreferences carries five types + string sets;
    // the tag is what makes an Int an Int again (JSON alone cannot tell it
    // from a Long).
    private const val TAG_STRING = "string"
    private const val TAG_INT = "int"
    private const val TAG_LONG = "long"
    private const val TAG_BOOL = "bool"
    private const val TAG_FLOAT = "float"
    private const val TAG_SET = "stringset"

    private val prettyGson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    /**
     * The complete config as a JSON tree — pure reads, nothing is persisted.
     * The caller owns the document write (SAF stream, #223).
     */
    fun exportJson(context: Context): JsonObject {
        val files = JsonObject()
        for (name in PREFS_FILES) {
            val excluded = EXCLUDED_KEYS[name] ?: emptySet()
            val file = JsonObject()
            context.getSharedPreferences(name, Context.MODE_PRIVATE).all.forEach { (key, value) ->
                if (key in excluded) return@forEach
                encodeValue(value)?.let { file.add(key, it) }
            }
            files.add(name, file)
        }
        return JsonObject().apply {
            addProperty("version", VERSION)
            add("files", files)
        }
    }

    /** The exported file's human-readable form (pretty-printed JSON). */
    fun pretty(json: JsonObject): String = prettyGson.toJson(json)

    /** The number of serialized key/value pairs — the toast's "N settings". */
    fun settingsCount(json: JsonObject): Int =
        (json.get("files") as? JsonObject)?.entrySet()
            ?.sumOf { (_, file) -> (file as? JsonObject)?.size() ?: 0 }
            ?: 0

    /**
     * Structural validation WITHOUT applying anything — runs before the
     * import confirmation so a malformed file never shows an
     * "everything will be replaced" dialog. [importJson] validates again.
     */
    fun validate(json: JsonObject) {
        val version = json.get("version")?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive
            ?.takeIf { it.isNumber }?.asInt
            ?: throw TransferException("missing \"version\"")
        if (version != VERSION) {
            throw TransferException("unsupported version $version — this build reads version $VERSION")
        }
        val files = json.get("files") as? JsonObject
            ?: throw TransferException("missing \"files\" section")
        files.keySet().firstOrNull { it !in PREFS_FILES }?.let {
            throw TransferException("unknown config file \"$it\"")
        }
    }

    /**
     * Applies [json] as a REPLACE-ALL: every config file is wiped and refilled
     * from the file. Returns the number of applied settings. Throws
     * [TransferException] — and writes NOTHING — when the file is malformed.
     *
     * UseKtx/ApplySharedPref are suppressed DELIBERATELY (#223): the KTX
     * `edit { }` applies asynchronously, but a device migration must survive
     * a crash right after the import — the replace-all is committed
     * synchronously.
     */
    @Suppress("UseKtx", "ApplySharedPref")
    fun importJson(context: Context, json: JsonObject): Int {
        validate(json)
        val files = json.get("files") as? JsonObject ?: JsonObject()
        // Decode EVERYTHING before touching a file: a malformed value throws
        // here, and nothing has been cleared yet.
        val decoded = PREFS_FILES.map { name ->
            val file = files.get(name) as? JsonObject
            name to file?.entrySet()?.map { (key, value) ->
                val typed = value as? JsonObject
                    ?: throw TransferException("malformed value for \"$key\"")
                val tag = (typed.get("t") as? JsonPrimitive)?.asString
                    ?: throw TransferException("missing type tag for \"$key\"")
                val v = typed.get("v")
                    ?: throw TransferException("missing value for \"$key\"")
                Triple(key, tag, v)
            }.orEmpty()
        }
        var count = 0
        for ((name, entries) in decoded) {
            val edit = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
            entries.forEach { (key, tag, value) -> applyPref(edit, key, tag, value) }
            // commit (not the KTX apply): a device migration must survive a
            // crash right after — see the function KDoc.
            edit.commit()
            count += entries.size
        }
        return count
    }

    private fun encodeValue(value: Any?): JsonObject? = when (value) {
        is String -> typed(TAG_STRING, JsonPrimitive(value))
        is Int -> typed(TAG_INT, JsonPrimitive(value))
        is Long -> typed(TAG_LONG, JsonPrimitive(value))
        is Boolean -> typed(TAG_BOOL, JsonPrimitive(value))
        is Float -> typed(TAG_FLOAT, JsonPrimitive(value))
        is Set<*> -> JsonObject().apply {
            addProperty("t", TAG_SET)
            add("v", JsonArray().apply { value.forEach { add(JsonPrimitive(it as String)) } })
        }
        // An unknown pref type is skipped, not fatal — the file stays readable.
        else -> null
    }

    private fun typed(tag: String, v: JsonElement): JsonObject = JsonObject().apply {
        addProperty("t", tag)
        add("v", v)
    }

    private fun applyPref(edit: SharedPreferences.Editor, key: String, tag: String, value: JsonElement) {
        when (tag) {
            TAG_STRING -> edit.putString(key, value.asString)
            TAG_INT -> edit.putInt(key, value.asInt)
            TAG_LONG -> edit.putLong(key, value.asLong)
            TAG_BOOL -> edit.putBoolean(key, value.asBoolean)
            TAG_FLOAT -> edit.putFloat(key, value.asFloat)
            TAG_SET -> edit.putStringSet(
                key,
                value.asJsonArray.map { it.asString }.toSet()
            )
            else -> throw TransferException("unknown value type \"$tag\"")
        }
    }
}
