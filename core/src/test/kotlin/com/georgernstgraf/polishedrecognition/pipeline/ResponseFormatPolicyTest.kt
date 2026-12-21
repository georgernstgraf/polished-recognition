package com.georgernstgraf.polishedrecognition.pipeline

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #215 (follow-up): the pure response_format policy — a 400 whose provider
 * sentence (or raw body) names response_format/verbose_json is the ONLY
 * trigger for the one-time json fallback.
 */
class ResponseFormatPolicyTest {

    /** The observed OpenRouter refusal for meta/muse-voice-transcribe-1.0. */
    private val openRouterMessage =
        """The selected model does not support response_format "verbose_json". Use "json" instead."""

    @Test
    fun `the observed OpenRouter 400 body is an unsupported verbose_json`() {
        val error = ProviderError(message = openRouterMessage)
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(400, error, null)).isTrue()
    }

    @Test
    fun `the same message is recognised through the raw body when parsing fails`() {
        val raw = """{"error":{"message":"$openRouterMessage"}}"""
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(400, null, raw)).isTrue()
        // non-JSON raw text works too
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(400, null, openRouterMessage)).isTrue()
    }

    @Test
    fun `a ProviderError without a message falls back to the raw body`() {
        val error = ProviderError(type = "invalid_request_error")
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(400, error, openRouterMessage)).isTrue()
    }

    @Test
    fun `matching is case-insensitive`() {
        assertThat(
            ResponseFormatPolicy.isUnsupportedVerboseJson(
                400,
                ProviderError(message = "RESPONSE_FORMAT is not supported"),
                null
            )
        ).isTrue()
        assertThat(
            ResponseFormatPolicy.isUnsupportedVerboseJson(
                400,
                ProviderError(message = "Unknown value for VERBOSE_JSON"),
                null
            )
        ).isTrue()
    }

    @Test
    fun `only HTTP 400 triggers the policy`() {
        val error = ProviderError(message = openRouterMessage)
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(500, error, openRouterMessage)).isFalse()
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(200, error, openRouterMessage)).isFalse()
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(401, error, openRouterMessage)).isFalse()
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(403, error, openRouterMessage)).isFalse()
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(null, error, openRouterMessage)).isFalse()
    }

    @Test
    fun `a prompt rejection is not a format rejection`() {
        val error = ProviderError(message = "unknown param 'prompt'", type = "invalid_request_error")
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(400, error, null)).isFalse()
    }

    @Test
    fun `empty, null and unrelated bodies are not a format rejection`() {
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(400, null, null)).isFalse()
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(400, null, "")).isFalse()
        assertThat(ResponseFormatPolicy.isUnsupportedVerboseJson(400, null, "error")).isFalse()
        assertThat(
            ResponseFormatPolicy.isUnsupportedVerboseJson(
                400,
                ProviderError(message = "model not found"),
                "error"
            )
        ).isFalse()
    }

    @Test
    fun `cacheKey separates model and baseUrl and ignores trailing slashes`() {
        val a = ResponseFormatPolicy.cacheKey("https://openrouter.ai/api/v1/", "m1")
        assertThat(ResponseFormatPolicy.cacheKey("https://openrouter.ai/api/v1", "m1")).isEqualTo(a)
        assertThat(ResponseFormatPolicy.cacheKey("https://openrouter.ai/api/v1/", "m2")).isNotEqualTo(a)
        assertThat(ResponseFormatPolicy.cacheKey("https://other.example/v1/", "m1")).isNotEqualTo(a)
    }
}
