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
 * #343/#375 fix round 1: the reconnect monitor evaluates the GLOBAL online
 * predicate (`status.isValidated()`, the #343 read the request gate uses) on
 * every callback of BOTH registrations (default network + INTERNET underlay).
 * Under the owner's always-on VPN the default callback reports only the VPN
 * network whose capabilities can stay VALIDATED across a real wifi drop and
 * return; the underlay callback delivers the wifi validation, so the true
 * reconnect edge still fires — exactly once.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidReconnectMonitorTest {

    private lateinit var connectivity: ConnectivityManager
    private lateinit var fakeStatus: FakeNetworkStatus
    private lateinit var monitor: AndroidReconnectMonitor
    private val vpnNetwork: Network = ShadowNetwork.newInstance(101)
    private val wifiNetwork: Network = ShadowNetwork.newInstance(102)
    private val validatedVpnCapabilities = capabilities(vpn = true, validated = true)
    private val validatedWifiCapabilities = capabilities(vpn = false, validated = true)

    @Before
    fun setUp() {
        connectivity =
            RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager::class.java)
        shadowOf(connectivity).setNetworkCallbacksEnabled(true)
        fakeStatus = FakeNetworkStatus()
        monitor = AndroidReconnectMonitor(connectivity, fakeStatus)
    }

    /** Both registrations stored: default callback first, underlay callback second. */
    private fun callbacks(): List<ConnectivityManager.NetworkCallback> =
        shadowOf(connectivity).networkCallbacks.toList()

    private fun defaultCallback(): ConnectivityManager.NetworkCallback = callbacks().first()

    private fun underlayCallback(): ConnectivityManager.NetworkCallback = callbacks().last()

    @Test
    fun `start registers both callbacks and stop unregisters both (#375)`() {
        monitor.start { }

        assertThat(callbacks()).hasSize(2)

        monitor.stop()

        assertThat(callbacks()).isEmpty()
    }

    @Test
    fun `a stale validated VPN callback does not fire while the global read is offline (#343)`() {
        fakeStatus.online = false
        var fired = 0
        monitor.start { fired++ }

        defaultCallback().onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)

        assertThat(fired).isEqualTo(0)
        // the monitor asks the GLOBAL predicate, never the per-event view
        assertThat(fakeStatus.globalReads).isGreaterThan(0)
        assertThat(fakeStatus.lastEventNetwork).isNull()
        assertThat(fakeStatus.lastEventCapabilities).isNull()
    }

    @Test
    fun `a validated underlay callback fires once and repeats do not fire again (#343)`() {
        fakeStatus.online = false
        var fired = 0
        monitor.start { fired++ }

        // stale VPN: VALIDATED in the raw caps, but the global gate says offline
        defaultCallback().onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)
        assertThat(fired).isEqualTo(0)

        // airplane mode off: the global gate is online — the one real edge
        fakeStatus.online = true
        underlayCallback().onCapabilitiesChanged(wifiNetwork, validatedWifiCapabilities)
        assertThat(fired).isEqualTo(1)

        // repeated callbacks on either registration are not news
        underlayCallback().onCapabilitiesChanged(wifiNetwork, validatedWifiCapabilities)
        defaultCallback().onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)
        assertThat(fired).isEqualTo(1)
    }

    @Test
    fun `airplane-mode start with a stale VPN arms false and the underlay edge fires once (#375)`() {
        // airplane mode: the global read is offline although the VPN caps say VALIDATED
        fakeStatus.online = false
        var fired = 0
        monitor.start { fired++ }

        // the stale VPN default network reports VALIDATED — no edge, no arming to true
        defaultCallback().onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)
        defaultCallback().onAvailable(vpnNetwork)
        assertThat(fired).isEqualTo(0)

        // airplane mode off: the underlay validates and flips the GLOBAL read
        fakeStatus.online = true
        underlayCallback().onCapabilitiesChanged(wifiNetwork, validatedWifiCapabilities)
        assertThat(fired).isEqualTo(1)

        // a late repeat on the VPN registration does not double-fire
        defaultCallback().onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)
        assertThat(fired).isEqualTo(1)
    }

    @Test
    fun `a VPN default network whose caps never change fires when an underlay validates (#375)`() {
        fakeStatus.online = false
        var fired = 0
        monitor.start { fired++ }

        // the VPN is the default network; its callback arrives ONCE and never changes again
        defaultCallback().onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)
        defaultCallback().onAvailable(vpnNetwork)
        assertThat(fired).isEqualTo(0)

        // the wifi underlay comes up later and the global read flips to online
        fakeStatus.online = true
        underlayCallback().onAvailable(wifiNetwork)
        assertThat(fired).isEqualTo(1)
    }

    @Test
    fun `losing a network recomputes the global read and re-arms only when offline (#343)`() {
        fakeStatus.online = true
        var fired = 0
        monitor.start { fired++ }
        // start() seeded previouslyValidated = true from the global read

        // one network (the VPN) drops while wifi stays validated: still online, no fire
        defaultCallback().onLost(vpnNetwork)
        assertThat(fired).isEqualTo(0)
        fakeStatus.online = true
        underlayCallback().onCapabilitiesChanged(wifiNetwork, validatedWifiCapabilities)
        assertThat(fired).isEqualTo(0)

        // now the device really goes offline, then comes back: one edge
        fakeStatus.online = false
        underlayCallback().onLost(wifiNetwork)
        assertThat(fired).isEqualTo(0)
        fakeStatus.online = true
        underlayCallback().onCapabilitiesChanged(wifiNetwork, validatedWifiCapabilities)
        assertThat(fired).isEqualTo(1)
    }

    @Test
    fun `start seeds from the global gate so an already-online start does not fire (#343)`() {
        fakeStatus.online = true
        var fired = 0
        monitor.start { fired++ }

        defaultCallback().onCapabilitiesChanged(vpnNetwork, validatedVpnCapabilities)
        underlayCallback().onCapabilitiesChanged(wifiNetwork, validatedWifiCapabilities)
        assertThat(fired).isEqualTo(0)
    }

    private fun capabilities(vpn: Boolean, validated: Boolean): NetworkCapabilities {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        val shadow = shadowOf(capabilities)
        if (vpn) shadow.addTransportType(NetworkCapabilities.TRANSPORT_VPN)
        shadow.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (validated) shadow.addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return capabilities
    }

    private class FakeNetworkStatus(var online: Boolean = false) : NetworkStatus {
        var globalReads = 0
        var lastEventNetwork: Network? = null
        var lastEventCapabilities: NetworkCapabilities? = null

        override fun isValidated(): Boolean {
            globalReads++
            return online
        }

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
