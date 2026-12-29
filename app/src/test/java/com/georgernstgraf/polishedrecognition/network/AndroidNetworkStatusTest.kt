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
import org.robolectric.shadows.ShadowNetworkInfo

/**
 * #343: the Android adapter must classify a stale validated VPN network (the
 * measured always-on-OpenVPN-in-airplane-mode case) as offline, while a
 * validated VPN network with a validated non-VPN INTERNET underlay stays
 * online. Robolectric shadows supply the platform reads — no host network
 * state is involved.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidNetworkStatusTest {

    private lateinit var connectivity: ConnectivityManager
    private lateinit var status: AndroidNetworkStatus

    @Before
    fun setUp() {
        connectivity =
            RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager::class.java)
        val shadow = shadowOf(connectivity)
        shadow.clearAllNetworks()
        shadow.setDefaultNetworkActive(false)
        status = AndroidNetworkStatus(connectivity)
    }

    @Test
    fun `no active network is offline`() {
        assertThat(status.isValidated()).isFalse()
    }

    @Test
    fun `active network without capabilities is offline`() {
        val info = networkInfo(1)
        shadowOf(connectivity).setActiveNetworkInfo(info)
        shadowOf(connectivity).setDefaultNetworkActive(true)

        assertThat(status.isValidated()).isFalse()
    }

    @Test
    fun `a validated non-VPN active network is online`() {
        val network = activateNetwork(netId = 1)
        shadowOf(connectivity).setNetworkCapabilities(
            network,
            capabilities(vpn = false, validated = true)
        )

        assertThat(status.isValidated()).isTrue()
    }

    @Test
    fun `an unvalidated non-VPN active network is offline`() {
        val network = activateNetwork(netId = 1)
        shadowOf(connectivity).setNetworkCapabilities(
            network,
            capabilities(vpn = false, validated = false)
        )

        assertThat(status.isValidated()).isFalse()
    }

    @Test
    fun `a stale validated VPN network without underlay is offline (#343)`() {
        val vpn = activateNetwork(netId = 1)
        shadowOf(connectivity).setNetworkCapabilities(
            vpn,
            capabilities(vpn = true, validated = true)
        )

        assertThat(status.isValidated()).isFalse()
    }

    @Test
    fun `a second validated VPN network is not accepted as the underlay (#343)`() {
        val vpn = activateNetwork(netId = 1)
        shadowOf(connectivity).setNetworkCapabilities(
            vpn,
            capabilities(vpn = true, validated = true)
        )
        val otherVpn = ShadowNetwork.newInstance(2)
        shadowOf(connectivity).addNetwork(otherVpn, networkInfo(2))
        shadowOf(connectivity).setNetworkCapabilities(
            otherVpn,
            capabilities(vpn = true, validated = true)
        )

        assertThat(status.isValidated()).isFalse()
    }

    @Test
    fun `a validated VPN network with a validated non-VPN INTERNET underlay is online (#343)`() {
        val vpn = activateNetwork(netId = 1)
        shadowOf(connectivity).setNetworkCapabilities(
            vpn,
            capabilities(vpn = true, validated = true)
        )
        val underlay = ShadowNetwork.newInstance(2)
        shadowOf(connectivity).addNetwork(underlay, networkInfo(2))
        shadowOf(connectivity).setNetworkCapabilities(
            underlay,
            capabilities(vpn = false, validated = true)
        )

        assertThat(status.isValidated()).isTrue()
    }

    @Test
    fun `a non-VPN underlay without VALIDATED or INTERNET does not rescue a VPN network (#343)`() {
        val vpn = activateNetwork(netId = 1)
        shadowOf(connectivity).setNetworkCapabilities(
            vpn,
            capabilities(vpn = true, validated = true)
        )
        val unvalidated = ShadowNetwork.newInstance(2)
        shadowOf(connectivity).addNetwork(unvalidated, networkInfo(2))
        shadowOf(connectivity).setNetworkCapabilities(
            unvalidated,
            capabilities(vpn = false, validated = false)
        )
        val noInternet = ShadowNetwork.newInstance(3)
        shadowOf(connectivity).addNetwork(noInternet, networkInfo(3))
        shadowOf(connectivity).setNetworkCapabilities(
            noInternet,
            capabilities(vpn = false, validated = true, internet = false)
        )

        assertThat(status.isValidated()).isFalse()
    }

    @Test
    fun `the per-event predicate agrees with the active-network read (#343)`() {
        val vpn = activateNetwork(netId = 1)
        val vpnCapabilities = capabilities(vpn = true, validated = true)
        shadowOf(connectivity).setNetworkCapabilities(vpn, vpnCapabilities)

        assertThat(status.isValidated(vpn, vpnCapabilities)).isFalse()

        val underlay = ShadowNetwork.newInstance(2)
        shadowOf(connectivity).addNetwork(underlay, networkInfo(2))
        shadowOf(connectivity).setNetworkCapabilities(
            underlay,
            capabilities(vpn = false, validated = true)
        )

        assertThat(status.isValidated(vpn, vpnCapabilities)).isTrue()
        assertThat(status.isValidated()).isTrue()
    }

    private fun activateNetwork(netId: Int): Network {
        val info = networkInfo(netId)
        shadowOf(connectivity).addNetwork(ShadowNetwork.newInstance(netId), info)
        shadowOf(connectivity).setActiveNetworkInfo(info)
        shadowOf(connectivity).setDefaultNetworkActive(true)
        return connectivity.activeNetwork!!
    }

    // Robolectric's ShadowConnectivityManager.setActiveNetworkInfo/addNetwork
    // only accept android.net.NetworkInfo, which Android SDK 37 deprecates
    // (class, DetailedState and State) — there is no non-deprecated way to
    // wire an active network through the shadow (#343). The production code
    // never reads NetworkInfo. Suppression scoped to this helper only.
    @Suppress("DEPRECATION")
    private fun networkInfo(netId: Int): android.net.NetworkInfo =
        ShadowNetworkInfo.newInstance(
            android.net.NetworkInfo.DetailedState.CONNECTED,
            netId,
            0,
            true,
            android.net.NetworkInfo.State.CONNECTED
        )

    private fun capabilities(
        vpn: Boolean,
        validated: Boolean,
        internet: Boolean = true
    ): NetworkCapabilities {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        val shadow = shadowOf(capabilities)
        shadow.addTransportType(if (vpn) NetworkCapabilities.TRANSPORT_VPN else NetworkCapabilities.TRANSPORT_WIFI)
        if (internet) shadow.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (validated) shadow.addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return capabilities
    }
}
