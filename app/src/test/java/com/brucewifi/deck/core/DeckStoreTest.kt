package com.brucewifi.deck.core

import com.brucewifi.protocol.LinkKind
import com.brucewifi.protocol.LinkState
import com.brucewifi.protocol.RunState
import com.brucewifi.protocol.Vault
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * End-to-end logic tests on a bare JVM: a [DeckStore] wired to a [FakeTransport]
 * is driven through connect → scan → arm → capture → link-loss, with virtual time
 * advancing the EVT ticker. No Android, no emulator (BUILD_PLAN §11).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DeckStoreTest {

    private fun fakeTransport(scope: kotlinx.coroutines.CoroutineScope) =
        FakeTransport(scope, MutableStateFlow(LinkState.Disconnected), LinkKind.USB, tickMs = 100)

    @Test
    fun connectPrimesNetworksAndStation() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "00:00:00" })
        val t = fakeTransport(backgroundScope)
        store.connect(t, demo = true)
        advanceUntilIdle()
        val s = store.state.value
        assertTrue(s.linkUp)
        assertEquals(6, s.networks.size)
        assertEquals("24:6F:28:AB:CD:EF", s.station?.mac)
        assertTrue(s.demo)
    }

    @Test
    fun connectNetworkJoinSetsStation() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        store.connect(fakeTransport(backgroundScope), demo = true)
        advanceUntilIdle()
        store.connectNetwork("TESTNET", "pw")
        advanceUntilIdle()
        assertEquals("TESTNET", store.state.value.station?.ssid)
    }

    @Test
    fun failedConnectClearsStationAndFreesRadio() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        store.connect(fakeTransport(backgroundScope), demo = true)
        advanceUntilIdle()
        assertTrue(store.state.value.station != null) // primed by refreshInfo
        store.connectNetwork("", "x") // empty ssid → firmware ERR → fail path
        advanceUntilIdle()
        // A failed join must clear the station and log the reason (the on-failure
        // Disconnect that frees the wedged radio runs in the same branch).
        assertEquals(null, store.state.value.station)
        assertTrue(store.state.value.activity.any { it.message.contains("connect failed") })
    }

    @Test
    fun connectPopulatesSavedAndNetworkBecomesKnown() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        store.connect(fakeTransport(backgroundScope), demo = true); advanceUntilIdle()
        assertFalse(store.state.value.isKnown("TESTNET")) // nothing saved yet
        store.connectNetwork("TESTNET", "pw"); advanceUntilIdle()
        // Firmware persisted the credential → it comes back in `wifi saved`, so the UI can
        // offer a one-tap reconnect with an empty password.
        assertTrue("TESTNET" in store.state.value.saved)
        assertTrue(store.state.value.isKnown("TESTNET"))
        assertEquals(null, store.state.value.connecting) // cleared after the join settles
    }

    @Test
    fun scanHostsResolvesBlankVendorMacs() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        store.connect(fakeTransport(backgroundScope), demo = true); advanceUntilIdle()
        store.scanHosts(); advanceUntilIdle()
        // The last demo host has an "—" IP but a resolvable Samsung role; every host ends
        // with a non-blank role so none render as an anonymous MAC.
        assertTrue(store.state.value.devices.all { it.role.isNotBlank() })
    }

    @Test
    fun disconnectNetworkClearsStation() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        store.connect(fakeTransport(backgroundScope), demo = true)
        advanceUntilIdle()
        store.connectNetwork("TESTNET", "pw"); advanceUntilIdle()
        assertEquals("TESTNET", store.state.value.station?.ssid)
        store.disconnectNetwork(); advanceUntilIdle()
        assertEquals(null, store.state.value.station)
    }

    @Test
    fun scanHostsPopulatesDevices() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "01:02:03" })
        store.connect(fakeTransport(backgroundScope), demo = true)
        advanceUntilIdle()
        store.scanHosts()
        advanceUntilIdle()
        val s = store.state.value
        assertTrue(s.devScanned)
        assertEquals(6, s.devices.size)
        assertEquals("01:02:03", s.sweepAt)
        assertEquals("192.168.50.1", s.devices.first().ip)
    }

    @Test
    fun armStartsFeatureAndCountersTick() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        store.connect(fakeTransport(backgroundScope), demo = true)
        advanceUntilIdle()
        store.arm("beacon_spam")
        advanceUntilIdle()
        assertTrue("beacon_spam" in store.state.value.runner)
        advanceTimeBy(350) // a few ticks
        advanceUntilIdle()
        assertTrue(store.state.value.runner.running["beacon_spam"]!!.sent > 0)
    }

    @Test
    fun handshakeSurfacesFromRealCountNotFabricated() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        store.connect(fakeTransport(backgroundScope), demo = true)
        advanceUntilIdle()
        store.arm("handshake")
        advanceUntilIdle()
        advanceTimeBy(250) // a couple of EVT ticks → num_HS (sent) >= 1
        advanceUntilIdle()
        val hs = store.state.value.handshakes
        assertTrue(hs.isNotEmpty())
        // real capture: no invented size/eapol — points at the SD artifact
        assertEquals("captured", hs.first().eapol)
        assertTrue(hs.first().size.contains("BrucePCAP"))
    }

    @Test
    fun snifferDoesNotFabricateAHandshake() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        store.connect(fakeTransport(backgroundScope), demo = true)
        advanceUntilIdle()
        store.arm("sniffer")
        advanceUntilIdle()
        advanceTimeBy(2000) // many ticks — the old code fabricated a handshake at sent>60
        advanceUntilIdle()
        assertTrue(store.state.value.handshakes.isEmpty())
    }

    @Test
    fun compatibilityMatrixIsEnforcedByTheStore() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        store.connect(fakeTransport(backgroundScope), demo = true)
        advanceUntilIdle()
        store.arm("evil_portal") // AP
        advanceUntilIdle()
        store.arm("netcut")      // STA — allowed alongside AP
        advanceUntilIdle()
        assertEquals(2, store.state.value.runner.count)
        store.arm("deauth_flood") // EXCL — must be refused
        advanceUntilIdle()
        assertFalse("deauth_flood" in store.state.value.runner)
        assertEquals(2, store.state.value.runner.count)
    }

    @Test
    fun evilPortalCapturesCredential() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        store.connect(fakeTransport(backgroundScope), demo = true)
        advanceUntilIdle()
        store.arm("evil_portal")
        advanceUntilIdle()
        advanceTimeBy(2000) // enough ticks to cross the creds threshold
        advanceUntilIdle()
        assertTrue(store.state.value.credentials.isNotEmpty())
        assertTrue(store.state.value.credentials.first().pwd.isNotEmpty())
    }

    @Test
    fun evilPortalCredentialLandsInTheClonedNetworksDossier() = runTest(UnconfinedTestDispatcher()) {
        // evil_portal runs as an AP (no station joined) cloning a chosen network, so the
        // captured credential must associate to that CLONED network's dossier — keyed off
        // the attack's target, not the (absent) station. Regression for the known gap.
        val store = DeckStore(backgroundScope, now = { "t" }, clock = { 1L })
        store.connect(fakeTransport(backgroundScope), demo = true); advanceUntilIdle()
        assertEquals(null, store.state.value.station?.ssid) // AP mode: not joined
        store.arm("evil_portal", listOf("E8:9C:25:00:00:01")) // clone TESTNET
        advanceUntilIdle(); advanceTimeBy(2000); advanceUntilIdle()
        val oil = store.state.value.vault.networks.first { it.bssid == "E8:9C:25:00:00:01" }
        assertTrue(oil.credentials.isNotEmpty())
        assertTrue(store.state.value.vault.networks.none { it.ssid.endsWith("_guest") })
    }

    @Test
    fun failNextSurfacesErrorWithoutStarting() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        store.connect(fakeTransport(backgroundScope), demo = true)
        advanceUntilIdle()
        store.toggleFailNext()
        store.arm("karma")
        advanceUntilIdle()
        assertFalse("karma" in store.state.value.runner)
        assertTrue(store.state.value.lastArmError!!.contains("busy"))
        assertFalse(store.state.value.failNext) // consumed
    }

    @Test
    fun droppedLinkHaltsRunningAttacks() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        val t = fakeTransport(backgroundScope)
        store.connect(t, demo = true)
        advanceUntilIdle()
        store.arm("beacon_spam")
        advanceUntilIdle()
        assertEquals(1, store.state.value.runner.count)
        t.drop()
        // Lost is now debounced (TransportManager grace window) — a real drop still halts
        // every attack, but only after the window elapses with no recovering I/O.
        advanceTimeBy(1600); advanceUntilIdle()
        assertEquals(0, store.state.value.runner.count)
        assertEquals(LinkState.Lost, store.state.value.link)
        assertTrue(store.state.value.activity.any { it.message.contains("link lost") })
    }

    @Test
    fun legacyFirmwareDegradesGracefully() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        val legacy = FakeTransport(backgroundScope, MutableStateFlow(LinkState.Disconnected), LinkKind.USB,
            tickMs = 100, legacy = true)
        store.connect(legacy, demo = true)
        advanceUntilIdle()
        // host scan: no silent empty — a clear "needs firmware" notice
        store.scanHosts()
        advanceUntilIdle()
        assertFalse(store.state.value.devScanned)
        assertTrue(store.state.value.hostScanNotice!!.contains("firmware"))
        // per-feature stop falls back to bare stop and still clears the runner
        store.arm("beacon_spam")
        advanceUntilIdle()
        assertTrue("beacon_spam" in store.state.value.runner)
        store.stop("beacon_spam")
        advanceUntilIdle()
        assertFalse("beacon_spam" in store.state.value.runner)
    }

    @Test
    fun scanAndAttackPopulateAndPersistTheVault() = runTest(UnconfinedTestDispatcher()) {
        var saved: Vault? = null
        val store = DeckStore(backgroundScope, now = { "t" }, clock = { 1000L }, saveVault = { saved = it })
        store.connect(fakeTransport(backgroundScope), demo = true)
        advanceUntilIdle()
        // connect scans → every network folded into the vault, time-stamped, persisted
        assertEquals(6, store.state.value.vault.networks.size)
        assertEquals(6, saved?.networks?.size)
        assertTrue(store.state.value.vault.networks.all { it.firstSeen == 1000L })

        // arm then stop → a tracked, closed attack run lands in the vault
        store.arm("beacon_spam"); advanceUntilIdle()
        store.stop("beacon_spam"); advanceUntilIdle()
        val runs = store.state.value.vault.networks.flatMap { it.attacks }
        assertTrue(runs.any { it.key == "beacon_spam" && it.state == RunState.Stopped })
    }

    @Test
    fun failedArmRecordsAFailedRun() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" }, clock = { 1L })
        store.connect(fakeTransport(backgroundScope), demo = true); advanceUntilIdle()
        store.toggleFailNext()
        store.arm("karma"); advanceUntilIdle()
        val runs = store.state.value.vault.networks.flatMap { it.attacks }
        assertTrue(runs.any { it.key == "karma" && it.state == RunState.Failed })
    }

    @Test
    fun loadVaultSeedsStateAtStartup() = runTest(UnconfinedTestDispatcher()) {
        val seeded = Vault().mergeScan(listOf(com.brucewifi.protocol.Network("OLD", -50, 1, "ZZ", 3)), 1)
        val store = DeckStore(backgroundScope, now = { "t" }, loadVault = { seeded })
        assertEquals(1, store.state.value.vault.networks.size)
        assertEquals("OLD", store.state.value.vault.networks[0].ssid)
    }

    @Test
    fun filesListAndRead() = runTest(UnconfinedTestDispatcher()) {
        val store = DeckStore(backgroundScope, now = { "t" })
        store.connect(fakeTransport(backgroundScope), demo = true)
        advanceUntilIdle()
        val root = store.listFiles("/")
        assertTrue(root.any { it.name == "evil_portals" && it.dir })
        val conf = store.readFile("/bruce.conf")
        assertTrue(conf.contains("BruceNet"))
    }
}
