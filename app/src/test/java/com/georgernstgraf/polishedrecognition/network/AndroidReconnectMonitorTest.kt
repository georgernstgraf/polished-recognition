package com.georgernstgraf.polishedrecognition.network

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * #343: the reconnect monitor must evaluate the SAME online predicate as the
 * runner gate, not the raw VALIDATED flag from the callback capabilities. A
 * stale VPN network in airplane mode reports VALIDATED; reacting to it would
 * fire a false reconnect on Workbench entry and swallow the real edge when
 * airplane mode is switched off.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidReconnectMonitorTest {

    private lateinit var connectivity: ConnectivityManager
    private lateinit var fakeStatus: FakeNetworkStatus
    private lateinit var monitor: AndroidReconnectMonitor
    private val vpnNetwork: Network = ShadowNetwork.newInstance(101)
    private val validatedVpnCapabilities = vpnCapabilities()

    @Before
    fun setUp() {
        connectivity =
            RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager::class.java)
        shadowOf(connectivity).setNetworkCallbacksEnabled(true)
        fakeStatus = FakeNetworkStatus()
        monitor = AndroidReconnectMonitor(connectivity, fakeStatus)
    }

    @Test
    fun `a stale validated VPN callback does not fire a reconnect (#343)`() {
        var fired = 0
        monitor.start { fired++ }

        val callback = shadowOf(connectivity).networkCallbacks.single()
        callback.onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)

        assertThat(fired).isEqualTo(0)
        assertThat(fakeStatus.lastEventNetwork).isEqualTo(vpnNetwork)
        assertThat(fakeStatus.lastEventCapabilities).isEqualTo(validatedVpnCapabilities)
    }

    @Test
    fun `a validated callback fires once and repeats do not fire again (#343)`() {
        fakeStatus.online = false
        var fired = 0
        monitor.start { fired++ }
        val callback = shadowOf(connectivity).networkCallbacks.single()

        // stale VPN: VALIDATED in the raw caps, but the gate says offline
        callback.onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)
        assertThat(fired).isEqualTo(0)

        // airplane mode off: the gate now says online — the one real edge
        fakeStatus.online = true
        callback.onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)
        assertThat(fired).isEqualTo(1)

        // repeated onCapabilitiesChanged for the same network is not news
        callback.onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)
        assertThat(fired).isEqualTo(1)
    }

    @Test
    fun `losing the network re-arms the edge (#343)`() {
        fakeStatus.online = true
        var fired = 0
        monitor.start { fired++ }
        val callback = shadowOf(connectivity).networkCallbacks.single()

        // start() seeded previouslyValidated = true; no edge yet
        callback.onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)
        assertThat(fired).isEqualTo(0)

        callback.onLost(vpnNetwork)
        callback.onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)
        assertThat(fired).isEqualTo(1)
    }

    @Test
    fun `start seeds from the gate so an already-online start does not fire (#343)`() {
        fakeStatus.online = true
        var fired = 0
        monitor.start { fired++ }
        val callback = shadowOf(connectivity).networkCallbacks.single()

        callback.onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)
        assertThat(fired).isEqualTo(0)
    }

    private fun vpnCapabilities(): NetworkCapabilities {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        val shadow = shadowOf(capabilities)
        shadow.addTransportType(NetworkCapabilities.TRANSPORT_VPN)
        shadow.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadow.addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return capabilities
    }

    private class FakeNetworkStatus(var online: Boolean = false) : NetworkStatus {
        var lastEventNetwork: Network? = null
        var lastEventCapabilities: NetworkCapabilities? = null

        override fun isValidated(): Boolean = online

        override fun isValidated(
            network: Network,
            capabilities: NetworkCapabilities
        ): Boolean {
            lastEventNetwork = network
            lastEventCapabilities = capabilities
            return online
        }
    }
}
