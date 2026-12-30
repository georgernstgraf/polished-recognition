package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

/** One raw HTTP outcome (port of the `http_request` result dict). */
data class HttpResult(
    val status: Int?,
    val body: ByteArray,
    val headers: Map<String, String>,
    val elapsedMs: Int,
    val error: String?
)

/**
 * The raw probe client (#356 O2: lab-only, in `:analyzer`, on OkHttp; the
 * production request path stays untouched). Port of `http_request`,
 * `request_with_retry` and `endpoint_call` of the harness.
 */
class ProbeHttp(
    private val client: OkHttpClient = OkHttpClient(),
    private val sleep: (Long) -> Unit = { ms -> Thread.sleep(ms) }
) {

    fun httpRequest(
        method: String,
        url: String,
        token: String? = null,
        data: ByteArray? = null,
        contentType: String? = null,
        timeout: Double = ProbeConstants.DEFAULT_TIMEOUT,
        extraHeaders: Map<String, String> = emptyMap()
    ): HttpResult {
        val builder = Request.Builder().url(url)
        builder.header("User-Agent", Providers.USER_AGENT)
        builder.header("Accept", "application/json")
        if (!token.isNullOrEmpty()) builder.header("Authorization", "Bearer $token")
        if (contentType != null) builder.header("Content-Type", contentType)
        for ((name, value) in extraHeaders) builder.header(name, value)
        val mediaType = contentType?.toMediaTypeOrNull()
        val requestBody = when {
            data != null -> data.toRequestBody(mediaType)
            method.equals("POST", ignoreCase = true) || method.equals("PUT", ignoreCase = true) ->
                ByteArray(0).toRequestBody(mediaType)
            else -> null
        }
        builder.method(method, requestBody)
        val timeoutMs = (timeout * 1000.0).toLong().coerceAtLeast(1L)
        val caller = client.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
        val started = System.nanoTime()
        try {
            caller.newCall(builder.build()).execute().use { response ->
                val bytes = response.body?.bytes() ?: ByteArray(0)
                val headers = linkedMapOf<String, String>()
                for (name in response.headers.names()) {
                    headers[name.lowercase(Locale.ROOT)] = response.headers[name] ?: ""
                }
                return HttpResult(
                    status = response.code,
                    body = bytes,
                    headers = headers,
                    elapsedMs = ((System.nanoTime() - started) / 1_000_000L).toInt(),
                    error = null
                )
            }
        } catch (e: Exception) {
            return HttpResult(
                status = null,
                body = ByteArray(0),
                headers = emptyMap(),
                elapsedMs = ((System.nanoTime() - started) / 1_000_000L).toInt(),
                error = "${e.javaClass.simpleName}: ${e.message}"
            )
        }
    }

    /** Serial request with Retry-After handling on 429 (cap: 60 s per wait). */
    fun requestWithRetry(
        method: String,
        url: String,
        token: String? = null,
        data: ByteArray? = null,
        contentType: String? = null,
        timeout: Double = ProbeConstants.DEFAULT_TIMEOUT,
        maxRetries: Int = 2
    ): HttpResult {
        var attempt = 0
        while (true) {
            val result = httpRequest(method, url, token, data, contentType, timeout)
            if (result.status != 429 || attempt >= maxRetries) return result
            var delayMs = 5_000L
            val retryAfter = result.headers["retry-after"]
            if (retryAfter != null) {
                val parsed = retryAfter.toDoubleOrNull()
                if (parsed != null) {
                    delayMs = (minOf(60.0, maxOf(1.0, parsed)) * 1000.0).toLong()
                }
            }
            attempt++
            sleep(delayMs)
        }
    }

    /**
     * Single-shot for OAuth entries, retry-aware for API keys: an OAuth access
     * value must never be re-sent by the retry loop.
     */
    fun endpointCall(
        oauth: Boolean,
        method: String,
        url: String,
        token: String?,
        data: ByteArray? = null,
        contentType: String? = null,
        timeout: Double = ProbeConstants.DEFAULT_TIMEOUT
    ): HttpResult {
        if (oauth) return httpRequest(method, url, token, data, contentType, timeout)
        return requestWithRetry(method, url, token, data, contentType, timeout)
    }
}

/** Port of `error_class`. */
fun errorClass(status: Int?, error: String?): String {
    if (error != null) {
        val low = error.lowercase(Locale.ROOT)
        if (low.contains("timed out") || low.contains("timeout")) return "timeout"
        return "network"
    }
    if (status == null) return "network"
    if (status in 200..299) return "none"
    if (status == 401 || status == 403) return "auth"
    if (status == 429) return "rate_limit"
    if (status == 413) return "too_large"
    if (status in 400..499) return "bad_request"
    if (status >= 500) return "server"
    return "other"
}

/** Port of `extract_error_text`: short human-readable text from an error body (redacted). */
fun extractErrorText(body: ByteArray): String {
    if (body.isEmpty()) return ""
    val text = String(body, Charsets.UTF_8)
    try {
        val parsed = JsonParser().parse(text)
        if (parsed != null && parsed.isJsonObject) {
            val err = parsed.asJsonObject.get("error")
            if (err != null && err.isJsonObject) {
                val obj = err.asJsonObject
                val msg = pythonOr(obj.get("message"), obj.get("type"))
                val code = pythonScalar(obj.get("code"))
                if (msg.isNotEmpty() && code != null) return ProbeRedaction.redact("$msg (code=$code)")!!
                if (msg.isNotEmpty()) return ProbeRedaction.redact(msg)!!
            } else if (err != null && err.isJsonPrimitive && err.asJsonPrimitive.isString) {
                return ProbeRedaction.redact(err.asString)!!
            }
        }
    } catch (_: Exception) {
        // fall through to the raw text
    }
    return ProbeRedaction.redact(text)!!
}

private fun pythonScalar(element: JsonElement?): String? {
    if (element == null || element.isJsonNull) return null
    if (!element.isJsonPrimitive) return element.toString()
    val p = element.asJsonPrimitive
    if (p.isBoolean && !p.asBoolean) return null
    if (p.isNumber && p.asDouble == 0.0) return null
    val s = p.asString
    return if (s.isEmpty()) null else s
}

private fun pythonOr(vararg candidates: JsonElement?): String {
    for (candidate in candidates) {
        val s = pythonScalar(candidate)
        if (s != null) return s
    }
    return ""
}

/**
 * Port of `derive_endpoint_label`: label for one provider cell.
 * `controlStatus`: HTTP status of `GET {base}/models` (the positive control).
 * `probeStatus`: HTTP status of the structurally invalid POST, or null when
 * the probe was not sent.
 */
fun deriveEndpointLabel(controlStatus: Int?, probeStatus: Int?, oauth: Boolean = false): String {
    if (oauth && controlStatus != 200) {
        return if (controlStatus == null) Labels.NOT_CHECKED else "not checked (http $controlStatus)"
    }
    if (controlStatus != 200) {
        return if (controlStatus != null) "unclear (auth/base)" else "unclear (network)"
    }
    if (probeStatus == null) return "unclear (network)"
    if (probeStatus == 400 || probeStatus == 401 || probeStatus == 422) return Labels.EXISTS
    if (probeStatus == 404 || probeStatus == 405 || probeStatus == 501) return Labels.NO_ENDPOINT
    return "unclear ($probeStatus)"
}

private val RESPONSE_FIELD_NAMES = listOf(
    "text", "language", "language_probability", "duration", "segments",
    "usage", "provider", "model"
)

/**
 * Port of `response_fields_of`: the eight named presence flags plus
 * `_keys` = the sorted top-level keys, at most 20. Null without a JSON object.
 */
fun responseFieldsOf(body: ByteArray): JsonObject? {
    val parsed = try {
        JsonParser().parse(String(body, Charsets.UTF_8))
    } catch (_: Exception) {
        return null
    }
    if (parsed == null || !parsed.isJsonObject) return null
    val obj = parsed.asJsonObject
    val fields = JsonObject()
    for (name in RESPONSE_FIELD_NAMES) {
        val element = obj.get(name)
        fields.addProperty(name, element != null && !element.isJsonNull)
    }
    val keys = JsonArray()
    for (key in obj.keySet().sorted().take(20)) keys.add(key)
    fields.add("_keys", keys)
    return fields
}

/** Port of `text_sample_of`: the collapsed `text` field, cut at `limit`. */
fun textSampleOf(body: ByteArray, limit: Int = 120): String? {
    val parsed = try {
        JsonParser().parse(String(body, Charsets.UTF_8))
    } catch (_: Exception) {
        return null
    }
    if (parsed == null || !parsed.isJsonObject) return null
    val text = parsed.asJsonObject.get("text")
    if (text != null && text.isJsonPrimitive && text.asJsonPrimitive.isString) {
        val collapsed = text.asString.replace(Regex("\\s+"), " ").trim()
        return if (collapsed.length <= limit) collapsed else collapsed.substring(0, limit)
    }
    return null
}

/** Port of `usage_cost_from_body`: `usage.cost`/`total_cost`/`totalCost`, else null. */
fun usageCostFromBody(body: ByteArray): Double? {
    val parsed = try {
        JsonParser().parse(String(body, Charsets.UTF_8))
    } catch (_: Exception) {
        return null
    }
    if (parsed == null || !parsed.isJsonObject) return null
    val usage = parsed.asJsonObject.get("usage")
    if (usage != null && usage.isJsonObject) {
        val obj = usage.asJsonObject
        for (name in listOf("cost", "total_cost", "totalCost")) {
            val element = obj.get(name)
            if (element == null || element.isJsonNull || !element.isJsonPrimitive) continue
            val p = element.asJsonPrimitive
            val value = if (p.isNumber) p.asDouble else p.asString.toDoubleOrNull()
            if (value != null) return value
        }
    }
    return null
}

/** The `file` part of a multipart body. */
data class FilePart(
    val fieldName: String,
    val filename: String,
    val contentType: String,
    val data: ByteArray
)

data class Multipart(val body: ByteArray, val contentType: String)

/** Port of `build_multipart`: fields in order, file part last. */
fun buildMultipart(
    fields: List<Pair<String, String>>,
    filePart: FilePart? = null
): Multipart {
    val boundary = "----sttprobe" + UUID.randomUUID().toString().replace("-", "")
    val out = ByteArrayOutputStream()
    for ((name, value) in fields) {
        out.write(
            ("--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"$name\"\r\n\r\n" +
                value + "\r\n").toByteArray(Charsets.UTF_8)
        )
    }
    if (filePart != null) {
        out.write(
            ("--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"${filePart.fieldName}\"; " +
                "filename=\"${filePart.filename}\"\r\n" +
                "Content-Type: ${filePart.contentType}\r\n\r\n").toByteArray(Charsets.UTF_8)
        )
        out.write(filePart.data)
        out.write("\r\n".toByteArray(Charsets.UTF_8))
    }
    out.write("--$boundary--\r\n".toByteArray(Charsets.UTF_8))
    return Multipart(out.toByteArray(), "multipart/form-data; boundary=$boundary")
}
