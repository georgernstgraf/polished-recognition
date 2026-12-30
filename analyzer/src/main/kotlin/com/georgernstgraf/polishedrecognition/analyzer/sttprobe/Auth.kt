package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.georgernstgraf.polishedrecognition.pipeline.LogRedaction
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Runtime credentials from `~/.local/share/opencode/auth.json` (#363, port of
 * the harness `load_auth`/`credential_for`).
 *
 * `key` (api) wins over `access` (oauth); `refresh` is NEVER used as a
 * credential — it is only registered for redaction. Every secret value of the
 * file is registered in [ProbeRedaction] at load time.
 */
class Auth(private val data: JsonObject) {

    /**
     * Auth entry names in file order (#364: the `endpoints` command walks the
     * providers in auth order, like `cmd_endpoints`).
     */
    fun providers(): List<String> = data.keySet().toList()

    /** Returns `(token, kind)` where kind is `"api"` or `"oauth"`; `(null, null)` when absent. */
    fun credentialFor(provider: String): Pair<String?, String?> {
        val entry = data.get(provider)
        if (entry == null || !entry.isJsonObject) return null to null
        val obj = entry.asJsonObject
        val key = nonEmptyString(obj.get("key"))
        if (key != null) return key to "api"
        val access = nonEmptyString(obj.get("access"))
        if (access != null) return access to "oauth"
        return null to null
    }

    companion object {

        fun defaultPath(): Path =
            Paths.get(System.getProperty("user.home"), ".local", "share", "opencode", "auth.json")

        fun load(path: Path = defaultPath()): Auth {
            if (!Files.isRegularFile(path)) {
                throw IllegalStateException("${Providers.PROG}: missing credentials file $path")
            }
            val text = Files.readString(path)
            val parsed = JsonParser().parse(text)
            if (parsed == null || !parsed.isJsonObject) {
                throw IllegalStateException("${Providers.PROG}: invalid credentials file $path")
            }
            val data = parsed.asJsonObject
            for ((_, entry) in data.entrySet()) {
                if (entry.isJsonObject) {
                    val obj = entry.asJsonObject
                    registerValue(obj.get("key"))
                    registerValue(obj.get("access"))
                    registerValue(obj.get("refresh"))
                }
            }
            return Auth(data)
        }

        private fun registerValue(element: JsonElement?) {
            if (element == null || element.isJsonNull) return
            if (element.isJsonPrimitive) ProbeRedaction.registerSecret(element.asString)
        }

        private fun nonEmptyString(element: JsonElement?): String? {
            if (element == null || element.isJsonNull) return null
            if (!element.isJsonPrimitive) return null
            val p = element.asJsonPrimitive
            if (!p.isString) return null
            val s = p.asString
            return if (s.isEmpty()) null else s
        }
    }
}

/**
 * Harness redaction (#363): exact-secret scrub of every known secret value,
 * the `:core` [LogRedaction] backstop, the harness token-shape patterns,
 * whitespace collapse and truncation to 300 characters.
 */
object ProbeRedaction {

    private val secrets = mutableListOf<String>()

    // Assembled from pieces so this file itself never contains a token-looking
    // literal (mirror of _BACKSTOP_SOURCES in probe_stt.py).
    private val BACKSTOP_SOURCES = listOf(
        "(?:s" + "k-[A-Za-z0-9_-]{8,})",
        "(?:g" + "sk_[A-Za-z0-9]{8,})",
        "(?:A" + "Iza[0-9A-Za-z_-]{20,})",
        "(?:nv" + "api-[A-Za-z0-9_-]{8,})",
        "(?:gh" + "p_[A-Za-z0-9]{10,})",
        "(?:github_" + "pat_[A-Za-z0-9_]{10,})",
        "(?:Bea" + "rer\\s+[A-Za-z0-9._~+/-]{8,})"
    )
    private val BACKSTOP_PATTERNS = BACKSTOP_SOURCES.map { Regex(it) }
    private val WHITESPACE = Regex("\\s+")

    @Synchronized
    fun registerSecret(value: String?) {
        if (value == null) return
        if (value.length >= 8 && value !in secrets) secrets.add(value)
    }

    @Synchronized
    fun redact(text: String?, limit: Int = ProbeConstants.TEXT_LIMIT): String? {
        val source: String = text ?: return null
        var out = source
        for (secret in secrets) out = out.replace(secret, ProbeConstants.REDACTED)
        for (pattern in BACKSTOP_PATTERNS) out = pattern.replace(out, ProbeConstants.REDACTED)
        out = LogRedaction.redact(out)
        out = out.replace(WHITESPACE, " ").trim()
        if (out.length > limit) out = out.substring(0, limit - 1) + "\u2026"
        return out
    }

    /** Test seam: the harness keeps the secret register for the process lifetime. */
    @Synchronized
    fun resetForTests() {
        secrets.clear()
    }
}
