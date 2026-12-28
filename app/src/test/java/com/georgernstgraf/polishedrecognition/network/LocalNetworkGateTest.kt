package com.georgernstgraf.polishedrecognition.network

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * #246: the local-network classification is the contract the request gates and
 * the Providers permission dialog act on — every range and both loopback
 * exemptions are pinned here. The rule is fail-open on purpose: a public or
 * unknown target must NEVER be blocked.
 */
class LocalNetworkGateTest {

    @Test
    fun `rfc1918 addresses are local`() {
        assertThat(LocalNetworkGate.isLocalTarget("10.0.0.1")).isTrue()
        assertThat(LocalNetworkGate.isLocalTarget("10.255.255.254")).isTrue()
        assertThat(LocalNetworkGate.isLocalTarget("172.16.0.1")).isTrue()
        assertThat(LocalNetworkGate.isLocalTarget("172.31.255.254")).isTrue()
        assertThat(LocalNetworkGate.isLocalTarget("192.168.1.10")).isTrue()
        // the owner's VPN range (#243 F4) counts as LAN too
        assertThat(LocalNetworkGate.isLocalTarget("10.8.0.16")).isTrue()
        // the emulator's host alias is inside 10/8
        assertThat(LocalNetworkGate.isLocalTarget("10.0.2.2")).isTrue()
    }

    @Test
    fun `addresses outside the private ranges are not local`() {
        assertThat(LocalNetworkGate.isLocalTarget("172.15.0.1")).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("172.32.0.1")).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("192.169.0.1")).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("8.8.8.8")).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("203.0.113.7")).isFalse()
    }

    @Test
    fun `link-local and mDNS targets are local`() {
        assertThat(LocalNetworkGate.isLocalTarget("169.254.1.1")).isTrue()
        assertThat(LocalNetworkGate.isLocalTarget("printer.local")).isTrue()
        assertThat(LocalNetworkGate.isLocalTarget("whisper.local.")).isFalse() // trailing dot: unknown, fail-open
    }

    @Test
    fun `loopback is NOT a local network target`() {
        // Android 17 exempts loopback (implicit loopback configuration); the
        // Ollama / LM Studio presets must keep working without any grant.
        assertThat(LocalNetworkGate.isLocalTarget("127.0.0.1")).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("127.8.9.10")).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("localhost")).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("::1")).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("[::1]")).isFalse()
    }

    @Test
    fun `ipv6 unique-local and link-local are local`() {
        assertThat(LocalNetworkGate.isLocalTarget("fc00::1")).isTrue()
        assertThat(LocalNetworkGate.isLocalTarget("fd12:3456::1")).isTrue()
        assertThat(LocalNetworkGate.isLocalTarget("[fd00::1]")).isTrue()
        assertThat(LocalNetworkGate.isLocalTarget("fe80::1")).isTrue()
        assertThat(LocalNetworkGate.isLocalTarget("febf::1")).isTrue()
        assertThat(LocalNetworkGate.isLocalTarget("2001:db8::1")).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("fec0::1")).isFalse() // deprecated site-local, not in the rule
    }

    @Test
    fun `loopback hosts are recognised as loopback (#337)`() {
        assertThat(LocalNetworkGate.isLoopback("localhost")).isTrue()
        assertThat(LocalNetworkGate.isLoopback("LOCALHOST")).isTrue()
        assertThat(LocalNetworkGate.isLoopback("127.0.0.1")).isTrue()
        assertThat(LocalNetworkGate.isLoopback("127.8.9.10")).isTrue()
        assertThat(LocalNetworkGate.isLoopback("::1")).isTrue()
        assertThat(LocalNetworkGate.isLoopback("[::1]")).isTrue()
        assertThat(LocalNetworkGate.isLoopback("::1%lo")).isTrue()
    }

    @Test
    fun `everything else is not loopback (#337)`() {
        assertThat(LocalNetworkGate.isLoopback("10.8.0.4")).isFalse()
        assertThat(LocalNetworkGate.isLoopback("192.168.1.10")).isFalse()
        assertThat(LocalNetworkGate.isLoopback("fc00::1")).isFalse()
        assertThat(LocalNetworkGate.isLoopback("printer.local")).isFalse()
        assertThat(LocalNetworkGate.isLoopback("8.8.8.8")).isFalse()
        assertThat(LocalNetworkGate.isLoopback(null)).isFalse()
        assertThat(LocalNetworkGate.isLoopback("")).isFalse()
        assertThat(LocalNetworkGate.isLoopback("kaputt")).isFalse()
    }

    @Test
    fun `hostOf and isLoopback agree end to end (#337)`() {
        assertThat(LocalNetworkGate.hostOf("http://127.0.0.1:8178/v1/")).isEqualTo("127.0.0.1")
        assertThat(LocalNetworkGate.isLoopback(LocalNetworkGate.hostOf("http://127.0.0.1:8178/v1/")))
            .isTrue()
        assertThat(LocalNetworkGate.hostOf("http://[::1]:8178/v1/")).isEqualTo("[::1]")
        assertThat(LocalNetworkGate.isLoopback(LocalNetworkGate.hostOf("http://[::1]:8178/v1/")))
            .isTrue()
    }

    @Test
    fun `unknown or unparseable targets fail open`() {
        assertThat(LocalNetworkGate.isLocalTarget(null)).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("")).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("api.example.com")).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("999.1.1.1")).isFalse()
        assertThat(LocalNetworkGate.isLocalTarget("10.0.0")).isFalse()
    }

    @Test
    fun `hostOf reads the host of a base url and never throws`() {
        assertThat(LocalNetworkGate.hostOf("http://10.0.2.2:8099/v1/")).isEqualTo("10.0.2.2")
        assertThat(LocalNetworkGate.hostOf("https://Whisper.KIK.Spengergasse.at/v1/"))
            .isEqualTo("whisper.kik.spengergasse.at")
        assertThat(LocalNetworkGate.hostOf("http://[fd00::1]:11434/v1/")).isEqualTo("[fd00::1]")
        assertThat(LocalNetworkGate.hostOf("not a url")).isNull()
        assertThat(LocalNetworkGate.hostOf("")).isNull()
    }

    @Test
    fun `blocked is local AND not granted`() {
        assertThat(LocalNetworkGate.blocked("10.0.2.2", granted = false)).isTrue()
        assertThat(LocalNetworkGate.blocked("10.0.2.2", granted = true)).isFalse()
        assertThat(LocalNetworkGate.blocked("127.0.0.1", granted = false)).isFalse()
        assertThat(LocalNetworkGate.blocked("api.example.com", granted = false)).isFalse()
        assertThat(LocalNetworkGate.blocked(null, granted = false)).isFalse()
    }

    @Test
    fun `the permission is requested only from API 37 for a blocked LAN failure`() {
        // #246: the permission does not exist below 37 — never ask there
        assertThat(LocalNetworkRequestPolicy.shouldRequest(36, "LOCAL_NETWORK", granted = false))
            .isFalse()
        assertThat(LocalNetworkRequestPolicy.shouldRequest(37, "LOCAL_NETWORK", granted = false))
            .isTrue()
        // an already granted permission needs no dialog
        assertThat(LocalNetworkRequestPolicy.shouldRequest(37, "LOCAL_NETWORK", granted = true))
            .isFalse()
        // every other failure class keeps its own path (offline, auth, …)
        assertThat(LocalNetworkRequestPolicy.shouldRequest(37, "OFFLINE", granted = false))
            .isFalse()
        assertThat(LocalNetworkRequestPolicy.shouldRequest(37, null, granted = false))
            .isFalse()
    }
}
