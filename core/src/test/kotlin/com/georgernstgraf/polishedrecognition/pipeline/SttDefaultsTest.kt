package com.georgernstgraf.polishedrecognition.pipeline

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.IOException
import java.io.InputStream

/**
 * #355: the read-only shipped defaults lookup — tolerant parse, normalized
 * keys/queries, never throws. Only the first test reads the real shipped
 * resource; the rest pin the parser with synthetic JSON, so a regenerated
 * defaults file breaks at most one test.
 */
class SttDefaultsTest {

    private fun fromJson(json: String): SttDefaults =
        SttDefaults.fromJson(json.byteInputStream())

    @Test
    fun `the shipped defaults resource loads the known spot checks`() {
        val shipped = SttDefaults.shipped

        assertThat(shipped.defaultFor("https://opencode.ai/inference/openai/v1/", "gpt-transcribe"))
            .isEqualTo(SttDefaultShape(responseFormat = SttRequestShape.JSON, promptRefused = false))
        assertThat(shipped.defaultFor("https://api.groq.com/openai/v1/", "whisper-large-v3"))
            .isEqualTo(
                SttDefaultShape(responseFormat = SttRequestShape.VERBOSE_JSON, promptRefused = false)
            )
        assertThat(
            shipped.defaultFor("https://openrouter.ai/api/v1/", "nvidia/parakeet-tdt-0.6b-v3")
        ).isEqualTo(
            SttDefaultShape(responseFormat = SttRequestShape.VERBOSE_JSON, promptRefused = true)
        )

        // unknown endpoint and unknown model → null
        assertThat(shipped.defaultFor("https://unknown.example/v1/", "any-model")).isNull()
        assertThat(shipped.defaultFor("https://opencode.ai/inference/openai/v1/", "no-such-model"))
            .isNull()

        // URL variants hit the same entry: missing trailing slash, upper-case host
        assertThat(shipped.defaultFor("https://OpenCode.ai/inference/openai/v1", "gpt-transcribe"))
            .isEqualTo(SttDefaultShape(responseFormat = SttRequestShape.JSON, promptRefused = false))
    }

    @Test
    fun `keys are normalized on load and URL variants hit the same entry`() {
        val defaults = fromJson(
            """{
              "formatVersion": 1,
              "entries": {
                "https://Api.Example/v1": {
                  "model-a": {"fingerprintDate":"2026-12-29","responseFormat":"json","prompt":true,"extra":1},
                  "model-b": {"responseFormat":"verbose_json","prompt":false},
                  "model-c": {"responseFormat":"json"}
                }
              }
            }"""
        )

        assertThat(defaults.defaultFor("https://api.example/v1/", "model-a"))
            .isEqualTo(SttDefaultShape(responseFormat = SttRequestShape.JSON, promptRefused = false))
        assertThat(defaults.defaultFor("https://API.EXAMPLE/v1///", "model-a"))
            .isEqualTo(SttDefaultShape(responseFormat = SttRequestShape.JSON, promptRefused = false))
        assertThat(defaults.defaultFor("https://api.example/v1", "model-b"))
            .isEqualTo(
                SttDefaultShape(responseFormat = SttRequestShape.VERBOSE_JSON, promptRefused = true)
            )
        // an omitted dimension stays unknown
        assertThat(defaults.defaultFor("https://api.example/v1/", "model-c"))
            .isEqualTo(SttDefaultShape(responseFormat = SttRequestShape.JSON, promptRefused = null))
        assertThat(defaults.defaultFor("https://api.example/v1/", "absent")).isNull()
        assertThat(defaults.defaultFor("", "model-a")).isNull()
    }

    @Test
    fun `two raw keys that normalize to the same URL merge their model maps`() {
        val defaults = fromJson(
            """{
              "formatVersion": 1,
              "entries": {
                "https://Api.Example/v1": {
                  "model-a": {"responseFormat":"json","prompt":true}
                },
                "https://api.example/v1/": {
                  "model-b": {"responseFormat":"verbose_json","prompt":false}
                }
              }
            }"""
        )

        assertThat(defaults.defaultFor("https://api.example/v1/", "model-a"))
            .isEqualTo(SttDefaultShape(responseFormat = SttRequestShape.JSON, promptRefused = false))
        assertThat(defaults.defaultFor("https://api.example/v1/", "model-b"))
            .isEqualTo(
                SttDefaultShape(responseFormat = SttRequestShape.VERBOSE_JSON, promptRefused = true)
            )
    }

    @Test
    fun `a null stream gives no defaults`() {
        assertThat(SttDefaults.fromJson(null).defaultFor("https://api.example/v1/", "model-a"))
            .isNull()
    }

    @Test
    fun `malformed JSON, a wrong root or a wrong format version gives no defaults and never throws`() {
        val broken = listOf(
            "not json{",
            "[]",
            "\"a string\"",
            "42",
            "null",
            "{}",
            """{"entries":{}}""",
            """{"formatVersion":1}""",
            """{"formatVersion":2,"entries":{"https://api.example/v1/":{"model-a":{"responseFormat":"json"}}}}""",
            """{"formatVersion":1,"entries":[]}""",
            """{"formatVersion":"1","entries":{"https://api.example/v1/":{"model-a":{"responseFormat":"json"}}}}"""
        )
        broken.forEach { json ->
            val defaults = fromJson(json)
            assertThat(defaults.defaultFor("https://api.example/v1/", "model-a"))
                .isNull()
        }
    }

    @Test
    fun `malformed entries are skipped and an invalid dimension reads as unknown`() {
        val defaults = fromJson(
            """{
              "formatVersion": 1,
              "entries": {
                "https://api.example/v1/": {
                  "bad-node": 42,
                  "bad-format": {"responseFormat":"srt"},
                  "bad-format-with-prompt": {"responseFormat":"srt","prompt":false},
                  "bad-prompt": {"responseFormat":"json","prompt":"no"},
                  "no-dims": {"fingerprintDate":"2026-12-29"}
                },
                "not-an-object": 7
              }
            }"""
        )

        assertThat(defaults.defaultFor("https://api.example/v1/", "bad-node")).isNull()
        // an entry without a valid dimension counts as no entry
        assertThat(defaults.defaultFor("https://api.example/v1/", "bad-format")).isNull()
        assertThat(defaults.defaultFor("https://api.example/v1/", "bad-format-with-prompt"))
            .isEqualTo(SttDefaultShape(responseFormat = null, promptRefused = true))
        assertThat(defaults.defaultFor("https://api.example/v1/", "bad-prompt"))
            .isEqualTo(SttDefaultShape(responseFormat = SttRequestShape.JSON, promptRefused = null))
        assertThat(defaults.defaultFor("https://api.example/v1/", "no-dims")).isNull()
    }

    @Test
    fun `a stream that fails while reading gives no defaults and never throws`() {
        val failing = object : InputStream() {
            override fun read(): Int = throw IOException("boom")
        }
        val defaults = SttDefaults.fromJson(failing)
        assertThat(defaults.defaultFor("https://api.example/v1/", "model-a")).isNull()
    }
}
