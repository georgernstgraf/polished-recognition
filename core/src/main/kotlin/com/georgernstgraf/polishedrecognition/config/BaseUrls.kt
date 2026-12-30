package com.georgernstgraf.polishedrecognition.config

/**
 * #355: the ONE base-URL normalization of the app — moved unchanged out of
 * `SettingsStore` so `:core` can normalize the defaults-file keys and query
 * URLs without depending on Android. `SettingsStore.canonicalProviderUrl` /
 * `normalizeBaseUrl` delegate here; behaviour is unchanged.
 */
object BaseUrls {

    /**
     * #214: the canonical vault key for a provider URL — trimmed, scheme +
     * host lowercased (DNS is case-insensitive), trailing slashes stripped.
     * `https://Api.Example/v1` and `https://api.example/v1/` are the SAME
     * provider and share one token. The path is kept verbatim (it can be
     * case-sensitive on self-hosted endpoints).
     */
    fun canonicalProviderUrl(url: String): String {
        val trimmed = url.trim().trimEnd('/')
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return trimmed
        val rest = trimmed.substring(schemeEnd + 3)
        val pathStart = rest.indexOf('/')
        val authority = (if (pathStart >= 0) rest.substring(0, pathStart) else rest).lowercase()
        val path = if (pathStart >= 0) rest.substring(pathStart) else ""
        return trimmed.substring(0, schemeEnd).lowercase() + "://" + authority + path
    }

    /**
     * #215 (F3 + "small extra"): the endpoint URL the app actually uses —
     * [canonicalProviderUrl] (trimmed, scheme/host lowercased, trailing
     * slashes stripped) plus exactly ONE trailing slash. Retrofit requires
     * `baseUrl` to end in `/`; `https://OpenRouter.ai/api/v1` and
     * `https://openrouter.ai/api/v1/` become the same endpoint. An empty
     * input stays empty; other invalid URLs stay invalid (no validation
     * softening — Retrofit still rejects them).
     */
    fun normalizeBaseUrl(url: String): String {
        val canonical = canonicalProviderUrl(url)
        if (canonical.isEmpty()) return ""
        return "$canonical/"
    }
}
