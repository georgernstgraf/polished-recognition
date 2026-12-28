package com.georgernstgraf.polishedrecognition.network

import java.net.URI

/**
 * #246: the API-37 runtime permission name as a STRING literal.
 *
 * `Manifest.permission.ACCESS_LOCAL_NETWORK` only exists from API 37 while the
 * app's `minSdk` is 29 — referencing the field would either need an API gate
 * around a constant (meaningless, the VALUE is stable) or an `@Suppress`
 * (forbidden by the #193 rule; the #245 wave hit the same trap with
 * `FOREGROUND_SERVICE_TYPE_MICROPHONE`). A permission's identity is its
 * string, so the literal is the honest form.
 */
object LocalNetworkPermission {
    const val ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
}

/**
 * #246: when does a failed dictation warrant the local-network permission
 * dialog? Pure, so the SDK gate (the permission exists only from API 37) and
 * the two failure shapes (plain failure and raw-mode rescue) are pinned in a
 * test instead of only on a device.
 */
object LocalNetworkRequestPolicy {

    /**
     * @param sdkInt `Build.VERSION.SDK_INT` of the runtime
     * @param failure the recorded failure class of the dictation, if any
     * @param granted whether `ACCESS_LOCAL_NETWORK` is already granted
     */
    fun shouldRequest(sdkInt: Int, failure: String?, granted: Boolean): Boolean =
        sdkInt >= 37 && failure == LOCAL_NETWORK_FAILURE && !granted

    /** The recorded enum name (`SttFailure.LOCAL_NETWORK.name`) — kept literal to stay pure. */
    const val LOCAL_NETWORK_FAILURE = "LOCAL_NETWORK"
}

/**
 * #246: the ONE rule that decides whether a target counts as "local network"
 * for Android 17's `ACCESS_LOCAL_NETWORK` gate — and therefore whether a
 * missing grant may block a request.
 *
 * Deliberately pure and free of Android types (the [NetworkGate] pattern): the
 * app supplies the platform's grant state, the runner and the pipeline ask
 * [blocked] before any request, the Providers screen asks [isLocalTarget] to
 * decide whether a permission dialog is due. The gate never retries and can
 * only say "no", which keeps a blocked LAN session at zero requests.
 *
 * Classification (owner decision #243/F4, conservative): every private-range
 * target counts as LAN — RFC 1918 (`10/8`, `172.16/12`, `192.168/16`),
 * link-local (`169.254/16`), IPv6 unique-local (`fc00::/7`) and link-local
 * (`fe80::/10`) and mDNS hostnames ending in `.local`. That deliberately
 * includes VPN ranges such as `10.8.0.x`. Loopback (`127/8`, `::1`,
 * `localhost`) is NOT a local-network target: Android 17 exempts it (the
 * implicit loopback configuration), and the Ollama / LM Studio presets depend
 * on it working without any permission.
 *
 * Fail-open by construction: an unknown hostname, a public address or an
 * unparseable URL is never "local", so a classification gap can only cost a
 * missing permission dialog — never a broken public preset.
 */
object LocalNetworkGate {

    /** The host of an OpenAI-compatible base URL, lowercased, or `null`. */
    fun hostOf(baseUrl: String): String? = try {
        URI(baseUrl.trim()).host?.lowercase()
    } catch (_: Exception) {
        null
    }

    /** Does [host] fall into the private ranges Android 17 gates? */
    fun isLocalTarget(host: String?): Boolean {
        if (host == null) return false
        // URI.getHost keeps the brackets of a literal IPv6 address; a zone id
        // (`fe80::1%wlan0`) is not part of the address for this decision.
        val h = host.trim().lowercase().removeSurrounding("[", "]").substringBefore('%')
        if (h.isEmpty()) return false
        // Loopback is exempt (implicit loopback configuration since API 37).
        if (h == "localhost") return false
        ipv4Octets(h)?.let { octets ->
            return when {
                octets[0] == 127 -> false // 127/8 — loopback
                octets[0] == 10 -> true // 10/8
                octets[0] == 172 && octets[1] in 16..31 -> true // 172.16/12
                octets[0] == 192 && octets[1] == 168 -> true // 192.168/16
                octets[0] == 169 && octets[1] == 254 -> true // 169.254/16
                else -> false
            }
        }
        ipv6IsLocal(h)?.let { return it }
        // mDNS names: `.local` never resolves outside the link.
        return h.endsWith(".local")
    }

    /**
     * #337: does [host] address the device itself? Loopback (`localhost`,
     * `127/8`, `::1`) never leaves the device, so a request to it is possible
     * without any validated internet. Uses the same normalisation as
     * [isLocalTarget] (trim, lowercase, brackets, zone id) and the same IPv4
     * parser; loopback is deliberately NOT delegated to [isLocalTarget], which
     * excludes it (`ipv6IsLocal` returns `false` for `::1`).
     */
    fun isLoopback(host: String?): Boolean {
        if (host == null) return false
        val h = host.trim().lowercase().removeSurrounding("[", "]").substringBefore('%')
        if (h.isEmpty()) return false
        if (h == "localhost") return true
        ipv4Octets(h)?.let { octets -> return octets[0] == 127 } // 127/8
        return h == "::1"
    }

    /**
     * Fail-open: a LAN target without the grant is blocked; everything else
     * (public, loopback, unknown) always passes.
     */
    fun blocked(host: String?, granted: Boolean): Boolean = isLocalTarget(host) && !granted

    private fun ipv4Octets(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (index in parts.indices) {
            val part = parts[index]
            if (part.isEmpty() || part.length > 3 || part.any { !it.isDigit() }) return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            octets[index] = value
        }
        return octets
    }

    /** `null` when [host] is not an IPv6 literal. */
    private fun ipv6IsLocal(host: String): Boolean? {
        if (!host.contains(':')) return null
        if (host == "::1") return false // loopback
        val firstHextet = host.substringBefore(':')
        // A leading "::" abbreviation: only ::1 is loopback; no other
        // abbreviated form starts in fc00::/7 or fe80::/10.
        if (firstHextet.isEmpty()) return false
        val value = firstHextet.toIntOrNull(16) ?: return false
        return when {
            value and 0xfe00 == 0xfc00 -> true // fc00::/7 — unique local
            value and 0xffc0 == 0xfe80 -> true // fe80::/10 — link local
            else -> false
        }
    }
}
