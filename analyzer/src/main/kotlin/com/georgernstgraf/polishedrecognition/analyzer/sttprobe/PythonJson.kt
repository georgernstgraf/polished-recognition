package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import java.math.BigDecimal
import java.util.Locale

/**
 * #364: Python-compatible JSON rendering (`json.dumps` shapes) for the
 * `stt-probe` work-dir artefacts and CSV cells — `ensure_ascii`, `sort_keys`,
 * `indent`, separators and Python's float formatting. The JSONL rows keep the
 * S1 engine's Gson writer (`Ledger.append`).
 */
object PythonJson {

    /**
     * `json.dumps(value, ensure_ascii=..., sort_keys=..., indent=...)`:
     * indented output uses `", "` / `": "` key separators and `","` item
     * separators, compact output uses `","` / `":"`.
     */
    fun dumps(
        value: JsonElement,
        sortKeys: Boolean = false,
        indent: Int? = null,
        ensureAscii: Boolean = false
    ): String {
        val sb = StringBuilder()
        write(value, sb, sortKeys, indent, ensureAscii, 0)
        return sb.toString()
    }

    /** The CSV JSON cell form: `json.dumps(v, ensure_ascii=False, sort_keys=True, separators=(",", ":"))`. */
    fun cell(value: JsonElement): String =
        dumps(value, sortKeys = true, indent = null, ensureAscii = false)

    /**
     * `str(value)` as the harness CSV writer would render a parsed JSON cell:
     * null/absent → `""`, strings raw, booleans `True`/`False`, numbers via
     * Python's float repr.
     */
    fun csvText(value: JsonElement?): String {
        if (value == null || value.isJsonNull) return ""
        if (value is JsonPrimitive) {
            if (value.isString) return value.asString
            if (value.isBoolean) return if (value.asBoolean) "True" else "False"
            if (value.isNumber) return numberText(value)
        }
        return value.toString()
    }

    private fun write(
        value: JsonElement?,
        sb: StringBuilder,
        sortKeys: Boolean,
        indent: Int?,
        ensureAscii: Boolean,
        level: Int
    ) {
        if (value == null || value is JsonNull) {
            sb.append("null")
            return
        }
        if (value is JsonPrimitive) {
            when {
                value.isBoolean -> sb.append(if (value.asBoolean) "true" else "false")
                value.isNumber -> sb.append(numberText(value))
                else -> sb.append(escapeString(value.asString, ensureAscii))
            }
            return
        }
        if (value is JsonObject) {
            val keys = if (sortKeys) value.keySet().sorted() else value.keySet().toList()
            if (keys.isEmpty()) {
                sb.append("{}")
                return
            }
            sb.append('{')
            for ((index, key) in keys.withIndex()) {
                if (index > 0) sb.append(',')
                if (indent != null) {
                    sb.append('\n')
                    sb.append(" ".repeat(indent * (level + 1)))
                }
                sb.append(escapeString(key, ensureAscii))
                sb.append(if (indent != null) ": " else ":")
                write(value.get(key), sb, sortKeys, indent, ensureAscii, level + 1)
            }
            if (indent != null) {
                sb.append('\n')
                sb.append(" ".repeat(indent * level))
            }
            sb.append('}')
            return
        }
        if (value is JsonArray) {
            if (value.size() == 0) {
                sb.append("[]")
                return
            }
            sb.append('[')
            for ((index, item) in value.withIndex()) {
                if (index > 0) sb.append(',')
                if (indent != null) {
                    sb.append('\n')
                    sb.append(" ".repeat(indent * (level + 1)))
                }
                write(item, sb, sortKeys, indent, ensureAscii, level + 1)
            }
            if (indent != null) {
                sb.append('\n')
                sb.append(" ".repeat(indent * level))
            }
            sb.append(']')
        }
    }

    private fun escapeString(text: String, ensureAscii: Boolean): String {
        val sb = StringBuilder("\"")
        for (ch in text) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    val code = ch.code
                    if (code < 0x20) {
                        sb.append(String.format(Locale.ROOT, "\\u%04x", code))
                    } else if (ensureAscii && code > 0x7e) {
                        sb.append(String.format(Locale.ROOT, "\\u%04x", code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private fun numberText(primitive: JsonPrimitive): String {
        val number = primitive.asNumber
        return when (number) {
            is Double -> pythonFloatRepr(number)
            is Float -> pythonFloatRepr(number.toDouble())
            else -> {
                val text = number.toString()
                if (text.contains('.') || text.contains('e') || text.contains('E')) {
                    pythonFloatRepr(text.toDouble())
                } else {
                    text
                }
            }
        }
    }

    /**
     * Python `repr(float)`: shortest round-trip digits, scientific notation
     * outside `1e-4 <= |x| < 1e16`, exponent sign always present and at least
     * two digits (`1e-05`, `1e+16`).
     */
    fun pythonFloatRepr(value: Double): String {
        if (value == 0.0) {
            return if (1.0 / value < 0) "-0.0" else "0.0"
        }
        val negative = value < 0
        val bd = BigDecimal.valueOf(if (negative) -value else value).stripTrailingZeros()
        val digits = bd.unscaledValue().abs().toString()
        val exponent = digits.length - 1 - bd.scale()
        val sign = if (negative) "-" else ""
        if (exponent >= -4 && exponent < 16) {
            val plain = bd.toPlainString()
            return sign + if (plain.contains('.')) plain else "$plain.0"
        }
        val mantissa = if (digits.length == 1) {
            digits
        } else {
            digits.substring(0, 1) + "." + digits.substring(1)
        }
        val expSign = if (exponent < 0) "-" else "+"
        val expText = String.format(Locale.ROOT, "%02d", if (exponent < 0) -exponent else exponent)
        return sign + mantissa + "e" + expSign + expText
    }
}
