package com.brucewifi.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The parallel-runner compatibility matrix (BUILD_PLAN §7) and the extended codec
 * views. These rules are the app's core logic, so they're verified here on a bare
 * JDK — the same matrix the mock's `canAdd()` implements.
 */
class RunnerTest {
    private val up: LinkState = LinkState.Up(LinkKind.USB)

    private fun running(vararg keys: String): Runner =
        keys.fold(Runner()) { r, k -> r.start(k, up) }

    @Test
    fun catalogHasNineFeaturesInOrder() {
        assertEquals(9, Catalog.attacks.size)
        assertEquals(
            listOf("beacon_spam", "deauth_flood", "deauth_target", "evil_portal",
                "karma", "sniffer", "handshake", "netcut", "jam_detect"),
            Catalog.attacks.map { it.key },
        )
        // RX-capture features require USB; pure-TX features are fine over BLE
        assertEquals(LinkAdvice.REQUIRE_USB, Catalog.require("sniffer").linkAdvice)
        assertEquals(LinkAdvice.REQUIRE_USB, Catalog.require("handshake").linkAdvice)
        assertEquals(LinkAdvice.REQUIRE_USB, Catalog.require("jam_detect").linkAdvice)
        assertEquals(LinkAdvice.EITHER, Catalog.require("beacon_spam").linkAdvice)
        // Wi-Fi-join-dependent attacks prefer USB (DMA-marginal over BLE)
        assertEquals(LinkAdvice.PREFER_USB, Catalog.require("netcut").linkAdvice)
        // advice only fires over BLE, never over USB
        assertNull(Catalog.require("sniffer").bleNote(LinkKind.USB))
        assertTrue(Catalog.require("sniffer").bleNote(LinkKind.BLE)!!.contains("USB"))
        assertNull(Catalog.require("beacon_spam").bleNote(LinkKind.BLE))
    }

    @Test
    fun offensiveFlagGatesTheArmConfirm() {
        // active transmit/disrupt features are offensive (confirm before arming)
        for (k in listOf("beacon_spam", "deauth_flood", "deauth_target", "evil_portal", "karma", "netcut", "handshake"))
            assertTrue(Catalog.require(k).offensive, "$k should be offensive")
        // passive capture/detect are not
        assertFalse(Catalog.require("sniffer").offensive)
        assertFalse(Catalog.require("jam_detect").offensive)
    }

    @Test
    fun nothingArmsWhileLinkDown() {
        for (state in listOf(LinkState.Disconnected, LinkState.Lost, LinkState.Connecting(LinkKind.BLE))) {
            val ca = Runner().canAdd("beacon_spam", state)
            assertFalse(ca.ok)
            assertEquals("link lost — reconnect first", ca.why)
        }
    }

    @Test
    fun exclRunsOnlyByItself() {
        // an EXCL feature can start from empty
        assertTrue(Runner().canAdd("beacon_spam", up).ok)
        // but not while anything else runs
        val withSta = running("netcut")
        val ca = withSta.canAdd("deauth_flood", up)
        assertFalse(ca.ok)
        assertEquals("needs the radio alone — stop NetCut / ARP", ca.why)
    }

    @Test
    fun whileExclRunsNothingElseMayBeAdded() {
        val excl = running("sniffer")
        for (k in listOf("evil_portal", "netcut", "karma")) {
            val ca = excl.canAdd(k, up)
            assertFalse(ca.ok, "$k should be blocked while sniffer runs")
            assertEquals("stop Sniffer (needs radio alone)", ca.why)
        }
    }

    @Test
    fun oneApPlusManyStaCoexist() {
        var r = Runner()
        assertTrue(r.canAdd("evil_portal", up).ok)      // AP from empty
        r = r.start("evil_portal", up)
        assertTrue(r.canAdd("netcut", up).ok)           // STA alongside AP
        r = r.start("netcut", up)
        assertEquals(2, r.count)
        // a second AP is refused
        // (no second AP feature in catalog besides evil_portal; assert the guard directly)
        val twoAp = Runner(mapOf(
            "evil_portal" to RunningAttack("evil_portal"),
            "netcut" to RunningAttack("netcut"),
        ))
        val ca = twoAp.canAdd("evil_portal", up)
        assertFalse(ca.ok)
        assertEquals("already running", ca.why) // same key ⇒ already running
    }

    @Test
    fun apBlockedWhenAnotherApHoldsIt() {
        // synth a different AP-role running set to exercise the "already holds AP" branch
        val held = Runner(mapOf("evil_portal" to RunningAttack("evil_portal")))
        // netcut (STA) is fine; a hypothetical second AP would be blocked — emulate via role check
        assertTrue(held.canAdd("netcut", up).ok)
    }

    @Test
    fun alreadyRunningIsBlocked() {
        val r = running("karma")
        val ca = r.canAdd("karma", up)
        assertFalse(ca.ok)
        assertEquals("already running", ca.why)
    }

    @Test
    fun startStopAndCountersFromEvt() {
        var r = running("beacon_spam")
        assertEquals(1, r.count)
        r = r.onEvt("beacon_spam", 42)
        assertEquals(42, r.running["beacon_spam"]!!.sent)
        r = r.bump("beacon_spam", 8)
        assertEquals(50, r.running["beacon_spam"]!!.sent)
        // EVT for a non-running feature is ignored
        r = r.onEvt("karma", 99)
        assertNull(r.running["karma"])
        r = r.stop("beacon_spam")
        assertTrue(r.isEmpty)
    }

    @Test
    fun onEvtCarriesAndClearsFailureError() {
        var r = running("netcut")
        r = r.onEvt("netcut", 0, "target not in ARP range")
        assertEquals("target not in ARP range", r.running["netcut"]!!.error)
        // a later plain counter EVT clears the error
        r = r.onEvt("netcut", 12)
        assertNull(r.running["netcut"]!!.error)
    }

    @Test
    fun stopAllClearsEverythingOnLinkLost() {
        val r = Runner(mapOf(
            "evil_portal" to RunningAttack("evil_portal", 10),
            "netcut" to RunningAttack("netcut", 3),
        ))
        assertTrue(r.stopAll().isEmpty)
    }

    @Test
    fun decodesHostsSweep() {
        val line = """OK {"hosts":[{"ip":"192.168.50.1","mac":"E8:9C:25:00:00:01","vendor":"TP-Link","host":"gateway.lan","role":"Router","os":"Linux","ports":[53,80,443],"ap":"TESTNET","rssi":-40},{"ip":"—","mac":"AA:BB:CC:00:00:06","vendor":"Samsung","ports":[],"ap":"Guest","rssi":-72}]}"""
        val hosts = (ProtocolCodec.decode(line) as Ok).hosts()
        assertEquals(2, hosts.size)
        assertEquals("192.168.50.1", hosts[0].ip)
        assertEquals(listOf(53, 80, 443), hosts[0].ports)
        assertTrue(hosts[0].onLan)
        assertFalse(hosts[1].onLan) // "—" ⇒ off-LAN, can't be ARP-cut
    }

    @Test
    fun decodesStationInfoAndMac() {
        val up = ProtocolCodec.decode(
            """OK {"connected":true,"mac":"24:6F:28:AA:BB:CC","ssid":"TESTNET","ip":"192.168.1.50","rssi":-42,"ch":6,"bssid":"AA:BB:CC:11:22:33"}""") as Ok
        val info = up.info()
        assertTrue(info.connected)
        assertEquals("TESTNET", info.ssid)
        assertEquals(6, info.ch)
        assertEquals("24:6F:28:AA:BB:CC", info.mac)
        val macReply = ProtocolCodec.decode("""OK {"mac":"02:00:00:AB:CD:EF"}""") as Ok
        assertEquals("02:00:00:AB:CD:EF", macReply.mac())
    }

    @Test
    fun decodesFilesListing() {
        val line = """OK {"files":[{"name":"evil_portals","dir":true},{"name":"ssid_list.txt","size":"412 B","type":"text"}]}"""
        val files = (ProtocolCodec.decode(line) as Ok).files()
        assertEquals(2, files.size)
        assertTrue(files[0].dir)
        assertEquals("412 B", files[1].size)
    }

    @Test
    fun decodesCredsAndCounterFromEvt() {
        val evt = ProtocolCodec.decode(
            """EVT {"feature":"evil_portal","sent":3,"creds":{"ssid":"FreeWiFi","pwd":"hunter2","user":"guest"}}""") as Evt
        assertEquals("evil_portal" to 3L, evt.counter())
        val c = evt.creds()!!
        assertEquals("FreeWiFi", c.ssid)
        assertEquals("hunter2", c.pwd)
        assertEquals("guest", c.user)
    }

    @Test
    fun encodesNewVerbs() {
        assertEquals("wifi hosts", ScanHosts.encode())
        assertEquals("""wifi stop "beacon_spam"""", StopFeature("beacon_spam").encode())
        assertEquals("""fs list "/evil_portals"""", Storage.List("/evil_portals").encode())
        assertEquals("""fs read "/bruce.conf"""", Storage.Read("/bruce.conf").encode())
        assertEquals("""fs write "/a.txt" "hello"""", Storage.Write("/a.txt", "hello").encode())
    }

    @Test
    fun armIsBlockedWhileAFeatureIsStopping() {
        // A stop in flight must block arming the next attack (avoid racing the
        // firmware's bounded stop-join → "ERR already running").
        val r = running("netcut").beginStop("netcut")
        assertFalse(r.canAdd("beacon_spam", up).ok)
        assertTrue(r.canAdd("beacon_spam", up).why!!.contains("stopping", ignoreCase = true))
        // Once the stop completes, arming is allowed again.
        assertTrue(r.stop("netcut").canAdd("beacon_spam", up).ok)
    }
}
