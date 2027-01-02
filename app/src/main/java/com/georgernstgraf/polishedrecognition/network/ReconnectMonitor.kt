package com.georgernstgraf.polishedrecognition.network

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest

/**
 * #186: the foreground-only reconnect trigger.
 *
 * **No background uploads, no service, no WorkManager** (owner decision): a
 * session recorded offline is transcribed when the network comes back *while
 * the user is looking at the Workbench*, on the next entry into it, or on a
 * manual Retry STT. That is why this is an interface with a `start`/`stop`
 * pair instead of a long-lived observer — the Activity owns its lifetime, so
 * leaving the screen really does stop listening.
 */
interface ReconnectMonitor {

    /**
     * Starts listening; [onValidated] fires **once per reconnect** (the edge
     * from "no validated network" to "validated"), never on a repeated
     * callback for the same network. Idempotent: a second `start` before
     * [stop] replaces the callbacks instead of registering a second pair.
     */
    fun start(onValidated: () -> Unit)

    /** Unregisters the callbacks. Safe to call when not started. */
    fun stop()
}

/**
 * The production [ReconnectMonitor] over TWO network registrations: the
 * default network callback AND an INTERNET underlay request
 * (`registerNetworkCallback(NetworkRequest … NET_CAPABILITY_INTERNET)`), and
 * it evaluates the GLOBAL online predicate `status.isValidated()` — the same
 * #343 read the request gate uses — on every callback.
 *
 * ## Why the second registration and the global read (#375 fix round 1)
 *
 * The owner runs an always-on VPN (`de.blinkt.openvpn`). `registerDefaultNetworkCallback`
 * reports ONLY the VPN network then, and the old monitor evaluated the edge
 * from that callback's per-network capabilities: in airplane mode the stale
 * VPN network can still claim VALIDATED and keep claiming it across the real
 * wifi drop/return, so the genuine reconnect edge was swallowed and offline
 * leftovers did not heal. The INTERNET underlay request delivers the
 * wifi/cell callbacks even while the default network is the VPN, and every
 * callback path re-reads the global predicate `status.isValidated()` — the
 * #343 read that already requires a validated non-VPN underlay under a VPN.
 * `previouslyValidated` is seeded from that same global read at [start], so
 * airplane mode with a stale VPN arms FALSE and the later underlay validation
 * fires exactly once.
 *
 * The one-shot rule lives in [NetworkGate.reconnectFires] and the state it
 * needs sits here: `previouslyValidated` is updated on EVERY callback
 * (validated or not); `onLost` recomputes the global read instead of blindly
 * clearing (`previouslyValidated = false`) — wifi may still be validated when
 * one network (e.g. the VPN) drops. A freshly associated Wi-Fi is available
 * before it is validated, which is precisely the captive-portal window an
 * offline session must not spend a request on; hence the global VALIDATED
 * read and never `onAvailable` alone.
 *
 * Callbacks arrive on a binder thread, not the main thread: the callback is
 * handed the raw event and the *consumer* (the Activity) hops to its own
 * scope. Registering a callback per fragment is explicitly forbidden
 * (PITFALLS): one monitor per visible screen, no exceptions.
 */
class AndroidReconnectMonitor(
    private val connectivity: ConnectivityManager,
    /** The same gate the runner reads — one definition of "online". */
    private val status: NetworkStatus
) : ReconnectMonitor {

    private var callbacks: List<ConnectivityManager.NetworkCallback> = emptyList()

    /** The validated state as of the PREVIOUS callback — the edge detector. */
    @Volatile
    private var previouslyValidated = false

    override fun start(onValidated: () -> Unit) {
        stop()
        // A start mid-connection must not treat the CURRENT state as news:
        // the Workbench's own entry path already recovers on entry, so this
        // only arms the next real transition. The GLOBAL read (#343) also
        // arms FALSE in airplane mode with a stale VPN network — precisely
        // the owner's swallowed edge.
        previouslyValidated = status.isValidated()
        // EVERY callback path re-evaluates the GLOBAL predicate: the underlay
        // (wifi/cell) validation callbacks arrive on the second registration
        // even while the default network is the VPN.
        val evaluate = {
            val validated = status.isValidated()
            val fires = NetworkGate.reconnectFires(validated, previouslyValidated)
            previouslyValidated = validated
            if (fires) onValidated()
        }
        fun newCallback() = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                evaluate()
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                evaluate()
            }

            override fun onLost(network: Network) {
                // Do not clear blindly: wifi may still be validated when one
                // network (the VPN) drops. Recompute the global read — if it
                // is now offline, previouslyValidated becomes false and the
                // edge is re-armed; if still online, the next real callback
                // stays a non-edge.
                evaluate()
            }
        }
        val defaultCallback = newCallback()
        val underlayCallback = newCallback()
        try {
            connectivity.registerDefaultNetworkCallback(defaultCallback)
        } catch (_: Throwable) {
            // A SecurityException or a dead ConnectivityManager must never
            // take the screen down: without a monitor the session still heals
            // on the next Workbench entry.
            callbacks = emptyList()
            return
        }
        val registered = mutableListOf(defaultCallback)
        try {
            connectivity.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build(),
                underlayCallback
            )
            registered += underlayCallback
        } catch (_: Throwable) {
            // The default callback alone still works as before; swallow.
        }
        callbacks = registered
    }

    override fun stop() {
        val registered = callbacks
        if (registered.isEmpty()) return
        callbacks = emptyList()
        for (callback in registered) {
            try {
                connectivity.unregisterNetworkCallback(callback)
            } catch (_: Throwable) {
                // already unregistered / manager gone — nothing to do
            }
        }
    }
}
