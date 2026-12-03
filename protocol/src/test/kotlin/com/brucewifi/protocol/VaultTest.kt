package com.brucewifi.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The persistent network-keyed vault: merge/dedup/association + lifecycle + JSON. */
class VaultTest {
    private fun net(ssid: String, bssid: String, rssi: Int = -40, ch: Int = 6) =
        Network(ssid, rssi, ch, bssid, enc = 3)

    @Test
    fun scanMergeDedupsByBssidAndStampsTime() {
        val v0 = Vault().mergeScan(listOf(net("TESTNET", "AA:BB")), nowMillis = 1000)
        assertEquals(1, v0.networks.size)
        assertEquals(1000, v0.networks[0].firstSeen)
        assertEquals(1000, v0.networks[0].lastSeen)

        // Same BSSID re-seen later: no dup, firstSeen held, lastSeen refreshed.
        val v1 = v0.mergeScan(listOf(net("TESTNET", "AA:BB", rssi = -70)), nowMillis = 5000)
        assertEquals(1, v1.networks.size)
        assertEquals(1000, v1.networks[0].firstSeen)
        assertEquals(5000, v1.networks[0].lastSeen)
        assertEquals(-70, v1.networks[0].rssi)
    }

    @Test
    fun hostsAttachToTheRightDossierAndDedupByMac() {
        val v = Vault()
            .mergeScan(listOf(net("TESTNET", "AA:BB"), net("OTHER", "CC:DD")), 1000)
            .mergeHosts("TESTNET", "AA:BB", listOf(Device("10.0.0.2", "de:ad")), 2000)
            .mergeHosts("TESTNET", "AA:BB", listOf(Device("10.0.0.9", "de:ad", vendor = "Pi")), 3000)
        val d = v.networks.first { it.bssid == "AA:BB" }
        assertEquals(1, d.hosts.size)              // same MAC → deduped
        assertEquals("10.0.0.9", d.hosts[0].ip)    // newest wins
        assertTrue(v.networks.first { it.bssid == "CC:DD" }.hosts.isEmpty())
    }

    @Test
    fun attackRunOpensThenClosesWithPeak() {
        val v = Vault()
            .addAttack("TESTNET", "AA:BB", AttackRun("netcut", startedAt = 100, state = RunState.Running))
            .setRunState("netcut", RunState.Stopping)
        assertEquals(RunState.Stopping, v.networks[0].attacks[0].state)

        val closed = v.closeAttack("netcut", at = 500, peakSent = 42, state = RunState.Stopped)
        val run = closed.networks[0].attacks[0]
        assertEquals(RunState.Stopped, run.state)
        assertEquals(500, run.stoppedAt)
        assertEquals(42, run.peakSent)
    }

    @Test
    fun closeAllOpenHaltsEveryRunningAttack() {
        val v = Vault()
            .addAttack("A", "11", AttackRun("beacon_spam", startedAt = 1, state = RunState.Running))
            .addAttack("B", "22", AttackRun("netcut", startedAt = 1, state = RunState.Running))
            .closeAllOpen(at = 9, peaks = mapOf("netcut" to 7L), state = RunState.Halted)
        assertTrue(v.networks.all { it.attacks.all { r -> r.state == RunState.Halted } })
        assertEquals(7, v.networks.first { it.ssid == "B" }.attacks[0].peakSent)
    }

    @Test
    fun untargetedAttackGetsItsOwnBucket() {
        val v = Vault().addAttack("", "", AttackRun("deauth_flood", startedAt = 1))
        assertEquals(Vault.UNTARGETED, v.networks[0].ssid)
    }

    @Test
    fun passwordAndCredentialsStickToTheNetwork() {
        val v = Vault()
            .mergeScan(listOf(net("TESTNET", "AA:BB")), 1)
            .setPassword("TESTNET", "AA:BB", "hunter2")
            .addCredential("TESTNET", "AA:BB", Credential("TESTNET", "pw", user = "guest"))
        val d = v.networks[0]
        assertEquals("hunter2", d.password)
        assertEquals(1, d.credentials.size)
    }

    @Test
    fun blankBssidCaptureMergesIntoTheScannedDossier() {
        // A handshake/cracked password captured while NOT joined (no BSSID) must land on
        // the existing scan-created dossier, not spawn a blank-BSSID duplicate.
        val v = Vault()
            .mergeScan(listOf(net("TESTNET", "AA:BB")), 1)
            .addHandshake("TESTNET", "", Handshake("TESTNET", "—"))
            .setPassword("TESTNET", "", "cracked!")
        assertEquals(1, v.networks.size)
        assertEquals("AA:BB", v.networks[0].bssid)   // kept the real BSSID
        assertEquals("cracked!", v.networks[0].password)
        assertEquals(1, v.networks[0].handshakes.size)
    }

    @Test
    fun aLaterScanUpgradesABlankBssidEntry() {
        // Capture-first (no BSSID) then a scan that supplies the BSSID → one dossier.
        val v = Vault()
            .setPassword("TESTNET", "", "pw")
            .mergeScan(listOf(net("TESTNET", "AA:BB")), 5)
        assertEquals(1, v.networks.size)
        assertEquals("AA:BB", v.networks[0].bssid)
        assertEquals("pw", v.networks[0].password)
    }

    @Test
    fun jsonRoundTrips() {
        val v = Vault()
            .mergeScan(listOf(net("TESTNET", "AA:BB")), 1000)
            .setPassword("TESTNET", "AA:BB", "pw")
            .addAttack("TESTNET", "AA:BB", AttackRun("netcut", startedAt = 1, state = RunState.Stopped, peakSent = 3))
        assertEquals(v, Vault.fromJson(v.toJson()))
        // A corrupt blob decodes to an empty vault, never throws.
        assertTrue(Vault.fromJson("{not json").networks.isEmpty())
        assertNull(Vault.fromJson("").networks.firstOrNull())
    }
}
