package com.georgernstgraf.polishedrecognition.network

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/**
 * #186: "does the device have a network the OS is willing to route over?"
 *
 * The app had no `ConnectivityManager` usage before this (measured: grep over
 * `app`, `core`, `analyzer`), so this is the single place that asks. It is an
 * interface because the answer must be replaceable in a test — the real one
 * needs a live `ConnectivityManager`, and no test may depend on the host's
 * network state.
 *
 * The check is `activeNetwork → getNetworkCapabilities →
 * NET_CAPABILITY_VALIDATED`: VALIDATED (not merely CONNECTED) is the bar,
 * because a captive portal or a Wi-Fi without upstream still connects and
 * would turn an offline dictation into a wasted round-trip. Since #343 the
 * active network's VALIDATED flag alone is not enough while that network is a
 * VPN — see [AndroidNetworkStatus].
 */
interface NetworkStatus {
    fun isValidated(): Boolean

    /**
     * #343: the same "online" predicate evaluated for a specific
     * network/capabilities pair — the shape a
     * `ConnectivityManager.NetworkCallback` delivers — so the reconnect
     * monitor and the runner gate cannot disagree. Defaults to
     * [isValidated] for status implementations without a per-event view.
     */
    fun isValidated(network: Network, capabilities: NetworkCapabilities): Boolean =
        isValidated()
}

/**
 * The production [NetworkStatus] — a thin, side-effect-free read.
 *
 * Every null step means `false`: no active network, or a race where the
 * network went away between the two calls. Being wrong in that direction is
 * harmless (the fragment is saved and retried later); being wrong in the
 * other direction would send a request into a void.
 *
 * #343: an always-on VPN can survive airplane mode as the active default
 * network and still report `NET_CAPABILITY_VALIDATED` (measured on the Pixel
 * 10a with `de.blinkt.openvpn`, `tun1`). An active VPN network therefore
 * counts as online only when a validated, non-VPN INTERNET network is also
 * visible in `allNetworks` (`NetworkGate.activeValidated`). No other network
 * ⇒ offline: the dictation is saved instead of sent into the void (#186).
 * `NetworkInfo.isConnected()` / `State.CONNECTED` is never read — a captive
 * portal is connected and must count as offline.
 */
class AndroidNetworkStatus(
    private val connectivity: ConnectivityManager
) : NetworkStatus {

    override fun isValidated(): Boolean {
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return isValidated(network, capabilities)
    }

    override fun isValidated(network: Network, capabilities: NetworkCapabilities): Boolean {
        val activeValidated =
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val activeIsVpn = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val nonVpnValidatedInternet =
            activeIsVpn && hasValidatedNonVpnInternet(except = network)
        return NetworkGate.activeValidated(
            activeValidated = activeValidated,
            activeIsVpn = activeIsVpn,
            nonVpnValidatedInternet = nonVpnValidatedInternet
        )
    }

    /**
     * #343: the VPN's remaining internet proof — a non-VPN network (not
     * [except], the VPN itself) that is INTERNET-capable and VALIDATED. In
     * airplane mode the OS tears the underlay down, so this is `false` and the
     * stale VPN network classifies as offline.
     */
    private fun hasValidatedNonVpnInternet(except: Network): Boolean {
        // No public non-deprecated replacement for enumerating candidate
        // networks; getAllNetworks() is deprecated since API 31 but works on
        // minSdk 29 and is the read the plan of record asks for (#343).
        @Suppress("DEPRECATION")
        val networks = connectivity.allNetworks
        return networks.any { candidate ->
            if (candidate == except) return@any false
            val capabilities = connectivity.getNetworkCapabilities(candidate)
                ?: return@any false
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
    }
}
