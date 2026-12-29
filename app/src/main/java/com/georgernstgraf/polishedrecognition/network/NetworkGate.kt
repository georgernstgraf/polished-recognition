package com.georgernstgraf.polishedrecognition.network

/**
 * #186: the ONE rule that decides whether a request may go out, and when a
 * reconnect counts as news.
 *
 * Deliberately pure and free of Android types: the app's
 * [AndroidNetworkStatus] supplies "is the network validated right now", the
 * runner and the pipeline ask [shouldAttempt] before any request, and
 * [AndroidReconnectMonitor] asks [reconnectFires] before it calls back. The
 * gate never retries, never buffers and never schedules — it can only say
 * "no", which is what keeps an offline session at zero requests.
 *
 * #337: the gate is **endpoint-aware**: a request may go out when the network
 * is validated OR the target is a loopback host OR the target is a LAN host
 * ([LocalNetworkGate.isLocalTarget], owner decision Q1). Hostnames that merely
 * resolve to a private address stay gated (the classification is literal);
 * public and unknown targets keep the VALIDATED bar.
 */
object NetworkGate {

    /**
     * #343: turns the platform's capability read into the "is the device
     * online?" answer — the ONE definition of online.
     *
     * An always-on VPN (`TRANSPORT_VPN`, e.g. the owner's OpenVPN `tun1`) can
     * survive airplane mode as the active default network and still report
     * `NET_CAPABILITY_VALIDATED`; reading that flag alone left the gate open
     * and sent public requests into a DNS black hole (`UnknownHostException`,
     * 3 `TRANSIENT` attempts, rescued). So a validated VPN network counts as
     * online only while a validated, non-VPN INTERNET underlay is visible
     * (`nonVpnValidatedInternet`). Everything else stays [false] — fail-closed
     * like #186: the dictation is saved instead of sent into the void.
     *
     * `CONNECTED` is deliberately NOT a fallback: a captive portal is
     * connected and must still count as offline (the #186 pitfall).
     *
     * Pure, because the Android read lives in [AndroidNetworkStatus] and the
     * reconnect monitor evaluates the SAME predicate (#343: one definition of
     * online — a raw VALIDATED read in the callback would fire a false
     * reconnect on Workbench entry in airplane mode and swallow the real
     * edge).
     */
    fun activeValidated(
        activeValidated: Boolean,
        activeIsVpn: Boolean,
        nonVpnValidatedInternet: Boolean
    ): Boolean = when {
        !activeValidated -> false
        !activeIsVpn -> true
        else -> nonVpnValidatedInternet
    }

    /**
     * May a request be attempted? `online` is the platform's
     * `NET_CAPABILITY_VALIDATED` read (see [AndroidNetworkStatus]) — the same
     * signal the OS uses before it routes traffic, so "validated" is the
     * honest bar for a public target: a Wi-Fi network without internet access
     * is not online. Since #343 [AndroidNetworkStatus] feeds `online` through
     * [activeValidated], so a stale validated VPN network without an underlay
     * arrives here as `false`.
     *
     * #337: a loopback or LAN target passes even while `online` is `false` —
     * it never needs the internet. An unreachable LAN target therefore costs
     * the full transient retry ladder per fragment instead of an immediate
     * `OFFLINE`: up to [com.georgernstgraf.polishedrecognition.pipeline.SttRequestRunner.MAX_ATTEMPTS]
     * (3) attempts with the 1 s / 2 s backoff, and the connect timeout (30 s
     * in the app) on each — about 93 s for one silent host. `TRANSIENT` is not
     * latched, so every fragment pays it.
     */
    fun shouldAttempt(online: Boolean, host: String? = null): Boolean =
        online || LocalNetworkGate.isLoopback(host) || LocalNetworkGate.isLocalTarget(host)

    /**
     * Is a connectivity callback a RECONNECT — the one-shot edge from "no
     * validated network" to "validated network"?
     *
     * The platform repeats `onCapabilitiesChanged` for the same network
     * (bandwidth updates, captive-portal re-checks), so reacting to the
     * validated flag instead of the edge would fire a recovery run on every
     * repeat. `previouslyValidated` is the state BEFORE this callback: two
     * validated callbacks in a row fire exactly once, and a callback after
     * `onLost` fires again — which is right, the device really did come back.
     */
    fun reconnectFires(validated: Boolean, previouslyValidated: Boolean): Boolean =
        validated && !previouslyValidated
}
