package com.georgernstgraf.polishedrecognition.api.dto

import com.google.gson.Gson
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #349: `SttResponse` is honest — it declares only `text` and `language`.
 * Gson ignores unknown members, so a provider that still sends
 * `language_probability` keeps parsing.
 */
class SttResponseJsonTest {

    private val gson = Gson()

    @Test
    fun `verbose_json body with language_probability still parses text and language`() {
        val json = """
            {"task":"transcribe","language":"german","duration":1.5,
             "text":"Hallo Welt","language_probability":0.99}
        """.trimIndent()
        val body = gson.fromJson(json, SttResponse::class.java)
        assertThat(body.text).isEqualTo("Hallo Welt")
        assertThat(body.language).isEqualTo("german")
    }

    @Test
    fun `json body without language parses with a null language`() {
        val json = """{"text":"Hallo Welt"}"""
        val body = gson.fromJson(json, SttResponse::class.java)
        assertThat(body.text).isEqualTo("Hallo Welt")
        assertThat(body.language).isNull()
    }
}
