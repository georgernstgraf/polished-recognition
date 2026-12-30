package com.georgernstgraf.polishedrecognition.config

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #355: the base-URL normalization moved unchanged from `SettingsStore` into
 * `:core`. Pins the same cases as `SettingsStoreSecretsTest` (canonical) and
 * `SettingsStoreTest` (normalized).
 */
class BaseUrlsTest {

    @Test
    fun `canonical provider urls collapse trailing slashes and case`() {
        assertThat(BaseUrls.canonicalProviderUrl(" https://Api.Example.ORG/v1/ "))
            .isEqualTo("https://api.example.org/v1")
        assertThat(BaseUrls.canonicalProviderUrl("https://api.example/v1"))
            .isEqualTo(BaseUrls.canonicalProviderUrl("https://api.example/v1/"))
        // the path itself is kept verbatim — it can be case-sensitive
        assertThat(BaseUrls.canonicalProviderUrl("https://api.example/OpenAI/v1"))
            .isEqualTo("https://api.example/OpenAI/v1")
        assertThat(BaseUrls.canonicalProviderUrl("not a url")).isEqualTo("not a url")
    }

    @Test
    fun `normalizeBaseUrl canonicalizes and appends exactly one trailing slash`() {
        assertThat(BaseUrls.normalizeBaseUrl("https://OpenRouter.ai/api/v1"))
            .isEqualTo("https://openrouter.ai/api/v1/")
        assertThat(BaseUrls.normalizeBaseUrl(" https://openrouter.ai/api/v1/ "))
            .isEqualTo("https://openrouter.ai/api/v1/")
        assertThat(BaseUrls.normalizeBaseUrl("https://openrouter.ai/api/v1///"))
            .isEqualTo("https://openrouter.ai/api/v1/")
        assertThat(BaseUrls.normalizeBaseUrl("")).isEmpty()
        assertThat(BaseUrls.normalizeBaseUrl("   ")).isEmpty()
        // Other invalid URLs stay invalid (Retrofit rejects them).
        assertThat(BaseUrls.normalizeBaseUrl("not a url")).isEqualTo("not a url/")
    }
}
