package com.georgernstgraf.polishedrecognition.analyzer.sttprobe

/**
 * #356/#363: the provider table and the shared constants of the Kotlin STT
 * probe engine — a behaviour-identical port of `PROVIDER_BASE`,
 * `PROVIDER_ORDER` and the probe labels of `scripts/stt-probe/probe_stt.py`.
 */
object Providers {

    const val PROG = "stt-probe"

    /** `UA = PROG + "/1.0 (#332)"` of the harness. */
    const val USER_AGENT = "$PROG/1.0 (#332)"

    val BASE: Map<String, String> = linkedMapOf(
        "openrouter" to "https://openrouter.ai/api/v1",
        "groq" to "https://api.groq.com/openai/v1",
        "opencode" to "https://opencode.ai/inference/openai/v1",
        "opencode-go" to "https://opencode.ai/inference/go/openai/v1",
        "google" to "https://generativelanguage.googleapis.com/v1beta/openai",
        "nvidia" to "https://integrate.api.nvidia.com/v1",
        "cortecs" to "https://api.cortecs.ai/v1",
        "deepseek" to "https://api.deepseek.com/v1",
        "zai-coding-plan" to "https://api.z.ai/api/coding/paas/v4",
        "github-copilot" to "https://api.githubcopilot.com"
    )

    val ORDER: List<String> = listOf(
        "openrouter", "opencode", "opencode-go", "groq", "google",
        "nvidia", "cortecs", "deepseek", "zai-coding-plan", "github-copilot"
    )

    /** `host_of(base_url)`: the authority part after `://`, up to the first `/`. */
    fun hostOf(baseUrl: String): String =
        baseUrl.substringAfter("://", baseUrl).substringBefore("/")
}

/**
 * Injectable provider base URLs: production uses [Providers.BASE]; tests point
 * the same table at a local `HttpServer`.
 */
class ProviderEndpoints(val base: Map<String, String> = Providers.BASE) {

    fun baseOf(provider: String): String? = base[provider]

    fun transcriptionUrl(provider: String): String =
        base.getValue(provider) + "/audio/transcriptions"

    fun modelsUrl(provider: String): String =
        base.getValue(provider) + "/models"
}

/** Harness constants (port of the `probe_stt.py` module level constants). */
object ProbeConstants {

    const val TEXT_LIMIT = 300
    const val DEFAULT_TIMEOUT = 120.0
    const val CONTROL_TIMEOUT = 30.0
    const val UPPER_BOUND_SECONDS = 300.0
    const val UPPER_BOUND_BYTES = 25 * 1024 * 1024
    const val UNKNOWN_PRICE_PER_S = 0.01
    const val PROBE_MODEL = "probe-no-such-model-332"
    const val REDACTED = "[REDACTED]"

    /** Published Groq whisper prices (USD per second of audio; $/hour / 3600). */
    val GROQ_PRICE_PER_S: Map<String, Double> = mapOf(
        "whisper-large-v3-turbo" to 0.04 / 3600.0,
        "whisper-large-v3" to 0.111 / 3600.0
    )
}

/** English cell labels (pinned; never German). */
object Labels {
    const val EXISTS = "exists"
    const val NO_ENDPOINT = "no endpoint"
    const val NOT_CHECKED = "not checked"
    const val NOT_MEASURED_BUDGET = "not measured (budget)"
    const val NOT_MEASURED_UPPER = "not measured (upper bound)"
    const val NOT_MEASURED_NO_KEY = "not measured (no key)"
    const val UPPER_BOUND_REACHED = "upper bound reached"
    const val LIMIT_FOUND = "limit found"
    const val OK = "ok"
}
