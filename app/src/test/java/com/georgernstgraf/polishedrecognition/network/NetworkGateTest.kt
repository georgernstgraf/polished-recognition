package com.georgernstgraf.polishedrecognition.network

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #186: the two pure decisions the whole offline behaviour rests on. The gate
 * is deliberately trivial — a wrong answer here either spends a request on a
 * dead network or suppresses the one reconnect that would have healed a
 * dictation, so both directions are pinned.
 */
class NetworkGateTest {

    @Test
    fun `a public target needs a validated network`() {
        assertThat(NetworkGate.shouldAttempt(online = true)).isTrue()
        assertThat(NetworkGate.shouldAttempt(online = false)).isFalse()
        assertThat(NetworkGate.shouldAttempt(online = true, host = "openrouter.ai")).isTrue()
        assertThat(NetworkGate.shouldAttempt(online = false, host = "openrouter.ai")).isFalse()
        assertThat(NetworkGate.shouldAttempt(online = false, host = "8.8.8.8")).isFalse()
        assertThat(NetworkGate.shouldAttempt(online = false, host = null)).isFalse()
    }

    @Test
    fun `a loopback target passes while the device is offline (#337)`() {
        assertThat(NetworkGate.shouldAttempt(online = false, host = "127.0.0.1")).isTrue()
        assertThat(NetworkGate.shouldAttempt(online = false, host = "::1")).isTrue()
        assertThat(NetworkGate.shouldAttempt(online = false, host = "localhost")).isTrue()
        assertThat(NetworkGate.shouldAttempt(online = true, host = "127.0.0.1")).isTrue()
    }

    @Test
    fun `a LAN target passes while the device is offline (#337)`() {
        assertThat(NetworkGate.shouldAttempt(online = false, host = "10.8.0.4")).isTrue()
        assertThat(NetworkGate.shouldAttempt(online = false, host = "192.168.1.10")).isTrue()
        assertThat(NetworkGate.shouldAttempt(online = false, host = "printer.local")).isTrue()
    }

    @Test
    fun `a non-VPN validated network is online (#343)`() {
        assertThat(
            NetworkGate.activeValidated(
                activeValidated = true,
                activeIsVpn = false,
                nonVpnValidatedInternet = false
            )
        ).isTrue()
        assertThat(
            NetworkGate.activeValidated(
                activeValidated = true,
                activeIsVpn = false,
                nonVpnValidatedInternet = true
            )
        ).isTrue()
    }

    @Test
    fun `a non-VPN unvalidated network is offline (#343)`() {
        assertThat(
            NetworkGate.activeValidated(
                activeValidated = false,
                activeIsVpn = false,
                nonVpnValidatedInternet = false
            )
        ).isFalse()
        // an underlay never overrides an unvalidated active network
        assertThat(
            NetworkGate.activeValidated(
                activeValidated = false,
                activeIsVpn = false,
                nonVpnValidatedInternet = true
            )
        ).isFalse()
    }

    @Test
    fun `a validated VPN network is online only with a validated non-VPN underlay (#343)`() {
        assertThat(
            NetworkGate.activeValidated(
                activeValidated = true,
                activeIsVpn = true,
                nonVpnValidatedInternet = true
            )
        ).isTrue()
        // the measured always-on-VPN airplane-mode case: stale VALIDATED, no underlay
        assertThat(
            NetworkGate.activeValidated(
                activeValidated = true,
                activeIsVpn = true,
                nonVpnValidatedInternet = false
            )
        ).isFalse()
    }

    @Test
    fun `a VPN network without VALIDATED is offline even with an underlay (#343)`() {
        assertThat(
            NetworkGate.activeValidated(
                activeValidated = false,
                activeIsVpn = true,
                nonVpnValidatedInternet = true
            )
        ).isFalse()
        assertThat(
            NetworkGate.activeValidated(
                activeValidated = false,
                activeIsVpn = true,
                nonVpnValidatedInternet = false
            )
        ).isFalse()
    }

    @Test
    fun `a stale VPN gate still lets loopback and LAN through and blocks public targets (#343)`() {
        val online = NetworkGate.activeValidated(
            activeValidated = true,
            activeIsVpn = true,
            nonVpnValidatedInternet = false
        )
        assertThat(online).isFalse()
        assertThat(NetworkGate.shouldAttempt(online, host = "openrouter.ai")).isFalse()
        assertThat(NetworkGate.shouldAttempt(online, host = "127.0.0.1")).isTrue()
        assertThat(NetworkGate.shouldAttempt(online, host = "192.168.1.10")).isTrue()
    }

    @Test
    fun `only the edge from offline to validated fires`() {
        assertThat(NetworkGate.reconnectFires(validated = true, previouslyValidated = false))
            .isTrue()
    }

    @Test
    fun `a repeated callback while already online is not a reconnect`() {
        // ConnectivityManager repeats onCapabilitiesChanged for the same
        // network (bandwidth updates, portal re-checks) — each repeat must not
        // start another recovery run.
        assertThat(NetworkGate.reconnectFires(validated = true, previouslyValidated = true))
            .isFalse()
    }

    @Test
    fun `no callback about an unvalidated network ever fires`() {
        assertThat(NetworkGate.reconnectFires(validated = false, previouslyValidated = false))
            .isFalse()
        // losing validation (portal dropped) is not a reason to start a request
        assertThat(NetworkGate.reconnectFires(validated = false, previouslyValidated = true))
            .isFalse()
    }
}
