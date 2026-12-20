package com.georgernstgraf.polishedrecognition.pipeline

import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import com.google.gson.JsonObject
import org.junit.Test

/**
 * #142: the forensic session manifest — merge semantics for the fragment
 * records (the preparer writes cut metadata, the transcriber writes upload
 * + STT outcomes, the rebuild path re-commits), the pipeline-outcome
 * consumption (LLM block + raw-text stash, transient) and the JSON shape
 * (the `session.json` the PC analyzer reads).
 */
class SessionBundleTest {

    @Test
    fun `fragment records merge across writers instead of replacing`() {
        val bundle = SessionBundle("testsess")
        // the preparer: boundaries + START-seam decision
        bundle.fragment(0).let { f ->
            f.startMs = 0L
            f.endMs = 10_000L
            f.stitched = false
            f.seamForced = true
        }
        // the transcriber: upload + STT outcome (SAME record object)
        bundle.fragment(0).let { f ->
            f.uploadFile = "upload_000000.ogg"
            f.sttRaw = "hello hello"
            f.sttTrimmed = "hello"
            f.echoTokens = 1
            f.prompt = null
        }

        val f = bundle.fragments[0]!!
        assertThat(f.startMs).isEqualTo(0L)
        assertThat(f.endMs).isEqualTo(10_000L)
        assertThat(f.stitched).isFalse()
        assertThat(f.seamForced).isTrue()
        assertThat(f.uploadFile).isEqualTo("upload_000000.ogg")
        assertThat(f.sttRaw).isEqualTo("hello hello")
        assertThat(f.sttTrimmed).isEqualTo("hello")
        assertThat(f.echoTokens).isEqualTo(1)
    }

    @Test
    fun `recordOutcome fills the llm block and stashes the raw text transiently`() {
        val bundle = SessionBundle("testsess")
        bundle.recordOutcome(
            PipelineOutcome(
                rawText = "raw transcript",
                rawMode = false,
                systemPrompt = "system",
                userPrompt = "user",
                llmResponse = "polished"
            )
        )

        assertThat(bundle.llm).isEqualTo(
            SessionBundle.LlmPass(
                rawMode = false,
                systemPrompt = "system",
                userPrompt = "user",
                response = "polished",
                error = null
            )
        )
        assertThat(bundle.pipelineOutcome?.rawText).isEqualTo("raw transcript")
    }

    @Test
    fun `llm error reaches the llm block`() {
        val bundle = SessionBundle("testsess")
        bundle.recordOutcome(
            PipelineOutcome(
                rawText = "raw",
                rawMode = false,
                llmError = "LLM post-processing failed: HTTP 500"
            )
        )
        assertThat(bundle.llm?.error).isEqualTo("LLM post-processing failed: HTTP 500")
        assertThat(bundle.llm?.response).isNull()
    }

    @Test
    fun `the transient outcome never leaks into the JSON`() {
        val bundle = SessionBundle("testsess")
        bundle.recordOutcome(
            PipelineOutcome(rawText = "raw transcript", rawMode = true)
        )
        bundle.fragment(0).let { f ->
            f.startMs = 0L
            f.endMs = 10_000L
            f.sttRaw = "raw transcript"
        }

        val json = bundle.toJson()
        val parsed = Gson().fromJson(json, JsonObject::class.java)
        // the raw text appears ONLY in the fragment record — not as a
        // top-level "pipelineOutcome" blob
        assertThat(parsed.has("pipelineOutcome")).isFalse()
        val fragments = parsed["fragments"].asJsonArray
        assertThat(fragments.size()).isEqualTo(1)
        assertThat(fragments[0].asJsonObject["sttRaw"].asString).isEqualTo("raw transcript")
    }

    @Test
    fun `pretty JSON carries the full forensic shape`() {
        val bundle = SessionBundle("20261014-2115-abcd1234").apply {
            startedAt = 1_000L
            endedAt = 2_000L
            provider = SessionBundle.ProviderInfo(
                sttBaseUrl = "http://gregor/v1/",
                sttModel = "large-v3",
                llmBaseUrl = null,
                llmModel = null,
                rawMode = true,
                compressAudio = false
            )
            result = SessionBundle.ResultRecord(
                rawFullText = "raw",
                finalText = "raw",
                deliveredAt = 2_000L,
                deliveryKind = "inserted"
            )
            fragment(0).let { f ->
                f.uploadFile = "upload_000000.wav"
                f.preRollMs = null
                f.sttRaw = "raw"
                f.sttTrimmed = "raw"
                f.echoTokens = 0
            }
        }

        val parsed = Gson().fromJson(bundle.write(), JsonObject::class.java)
        assertThat(parsed["sessionId"].asString).isEqualTo("20261014-2115-abcd1234")
        assertThat(parsed["startedAt"].asDouble).isEqualTo(1_000.0)
        val result = parsed["result"].asJsonObject
        assertThat(result["deliveryKind"].asString).isEqualTo("inserted")
        val provider = parsed["provider"].asJsonObject
        assertThat(provider["sttModel"].asString).isEqualTo("large-v3")
        val fragments = parsed["fragments"].asJsonArray
        assertThat(fragments[0].asJsonObject["uploadFile"].asString)
            .isEqualTo("upload_000000.wav")
        // nulls are omitted (Gson default) — the analyzer sees a lean shape
        assertThat(fragments[0].asJsonObject.has("preRollMs")).isFalse()
    }

    @Test
    fun `the rate limit block round-trips and stays absent when empty`() {
        val bundle = SessionBundle("20261122-1200-budget01").apply {
            fragment(0).let { f ->
                f.sttError = "HTTP 429 — ExceededBudget: User=grafg over budget."
                f.rateLimit = mapOf(
                    "httpCode" to 429,
                    "type" to "budget_exceeded",
                    "message" to "ExceededBudget: User=grafg over budget.",
                    "headers" to mapOf("x-ratelimit-remaining-requests" to "0")
                )
            }
            // a fragment that failed without a provider answer keeps no block
            fragment(1).let { f -> f.sttError = "read timeout" }
        }

        val parsed = Gson().fromJson(bundle.write(), JsonObject::class.java)
        val fragments = parsed["fragments"].asJsonArray

        // #75: additive field — type, message, the limit headers and the code
        val rateLimit = fragments[0].asJsonObject["rateLimit"].asJsonObject
        assertThat(rateLimit["httpCode"].asDouble).isEqualTo(429.0)
        assertThat(rateLimit["type"].asString).isEqualTo("budget_exceeded")
        assertThat(rateLimit["message"].asString)
            .isEqualTo("ExceededBudget: User=grafg over budget.")
        assertThat(rateLimit["headers"].asJsonObject["x-ratelimit-remaining-requests"].asString)
            .isEqualTo("0")
        // absent (not null) when there was nothing to record — Gson omits nulls
        assertThat(fragments[1].asJsonObject.has("rateLimit")).isFalse()
    }
}
