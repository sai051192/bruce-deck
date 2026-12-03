package com.brucewifi.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * The app's persistent "brain": everything it learns, organized by the network it
 * belongs to and remembered across sessions. Pure/Android-free (like [Runner]) so the
 * merge + association logic unit-tests on a bare JDK; the app owns the file IO.
 *
 * One [NetworkDossier] per Wi-Fi network (keyed by BSSID, falling back to SSID),
 * accumulating its scan details, recovered password/credentials, the hosts seen on its
 * LAN, captured handshakes, and the lifecycle-tracked history of attacks run against it.
 */

/** Lifecycle of one attack run (persisted). */
@Serializable
enum class RunState { Running, Stopping, Stopped, Failed, Halted }

/** One armed attack and how it ended — the per-network attack/campaign history. */
@Serializable
data class AttackRun(
    val key: String,
    val args: List<String> = emptyList(),
    val startedAt: Long,
    val stoppedAt: Long? = null,
    val peakSent: Long = 0,
    val state: RunState = RunState.Running,
    val error: String? = null,
) {
    val open: Boolean get() = state == RunState.Running || state == RunState.Stopping
}

/** One network and everything known about it (newest-first lists). */
@Serializable
data class NetworkDossier(
    val ssid: String,
    val bssid: String = "",
    val rssi: Int = 0,
    val ch: Int = 0,
    val enc: Int = 0,
    val firstSeen: Long = 0,
    val lastSeen: Long = 0,
    val password: String? = null,
    val credentials: List<Credential> = emptyList(),
    val hosts: List<Device> = emptyList(),
    val handshakes: List<Handshake> = emptyList(),
    val attacks: List<AttackRun> = emptyList(),
)

@Serializable
data class Vault(val networks: List<NetworkDossier> = emptyList()) {

    // --- lookup / upsert -------------------------------------------------

    /** Match an existing dossier by BSSID (preferred), else by SSID; -1 if new.
     *  The SSID fallback has no `it.bssid.isBlank()` guard on purpose: capture data
     *  (handshakes, cracked passwords) carries no BSSID when the Bruce isn't joined as
     *  a station, and must still merge into the scan-created, BSSID-keyed dossier rather
     *  than spawn a blank-BSSID duplicate. A later scan upgrades a blank BSSID in place. */
    private fun indexOf(ssid: String, bssid: String): Int {
        if (bssid.isNotBlank()) {
            val byBssid = networks.indexOfFirst { it.bssid == bssid }
            if (byBssid >= 0) return byBssid
        }
        return if (ssid.isNotBlank()) networks.indexOfFirst { it.ssid == ssid } else -1
    }

    private fun upsert(ssid: String, bssid: String, edit: (NetworkDossier) -> NetworkDossier): Vault {
        val i = indexOf(ssid, bssid)
        val base = if (i >= 0) networks[i] else NetworkDossier(ssid = ssid, bssid = bssid)
        val next = edit(base)
        return copy(networks = if (i >= 0) networks.toMutableList().also { it[i] = next }
                                else listOf(next) + networks)
    }

    // --- scans / hosts ---------------------------------------------------

    /** Fold a `wifi scan` result in: creates/refreshes each network's dossier and
     *  time-stamps it (firstSeen set once, lastSeen every sighting). */
    fun mergeScan(nets: List<Network>, nowMillis: Long): Vault =
        nets.fold(this) { v, n ->
            v.upsert(n.ssid, n.bssid) {
                it.copy(
                    ssid = n.ssid, bssid = n.bssid, rssi = n.rssi, ch = n.ch, enc = n.enc,
                    firstSeen = if (it.firstSeen == 0L) nowMillis else it.firstSeen,
                    lastSeen = nowMillis,
                )
            }
        }

    /** Attach hosts discovered on [ssid]/[bssid]'s LAN, deduped by MAC (newest wins). */
    fun mergeHosts(ssid: String, bssid: String, hosts: List<Device>, nowMillis: Long): Vault =
        upsert(ssid, bssid) { d ->
            // associateBy keeps the last entry per key → list new hosts last so they win.
            val byMac = (d.hosts + hosts).associateBy { it.mac }
            d.copy(hosts = byMac.values.toList(), lastSeen = nowMillis)
        }

    // --- credentials / handshakes / password -----------------------------

    fun setPassword(ssid: String, bssid: String, pwd: String): Vault =
        upsert(ssid, bssid) { it.copy(password = pwd) }

    fun addCredential(ssid: String, bssid: String, c: Credential): Vault =
        upsert(ssid, bssid) { it.copy(credentials = listOf(c) + it.credentials) }

    fun addHandshake(ssid: String, bssid: String, h: Handshake): Vault =
        upsert(ssid, bssid) { it.copy(handshakes = listOf(h) + it.handshakes) }

    // --- attack lifecycle ------------------------------------------------

    /** Record an armed (or failed) attack under its target network. */
    fun addAttack(ssid: String, bssid: String, run: AttackRun): Vault {
        val s = ssid.ifBlank { if (bssid.isBlank()) UNTARGETED else "" }
        return upsert(s, bssid) { it.copy(attacks = listOf(run) + it.attacks) }
    }

    /** Transition the single open run for [featureKey] (e.g. Running→Stopping). */
    fun setRunState(featureKey: String, state: RunState): Vault =
        mapOpenRun(featureKey) { it.copy(state = state) }

    /** Close the open run for [featureKey] with its final counter + outcome. */
    fun closeAttack(featureKey: String, at: Long, peakSent: Long, state: RunState): Vault =
        mapOpenRun(featureKey) { it.copy(stoppedAt = at, peakSent = peakSent, state = state) }

    /** Halt every still-open run (link lost); [peaks] gives per-feature final counters. */
    fun closeAllOpen(at: Long, peaks: Map<String, Long>, state: RunState): Vault =
        copy(networks = networks.map { d ->
            if (d.attacks.none { it.open }) d else d.copy(attacks = d.attacks.map { r ->
                if (r.open) r.copy(stoppedAt = at, peakSent = peaks[r.key] ?: r.peakSent, state = state) else r
            })
        })

    private fun mapOpenRun(featureKey: String, edit: (AttackRun) -> AttackRun): Vault {
        var done = false
        return copy(networks = networks.map { d ->
            if (done) return@map d
            val idx = d.attacks.indexOfFirst { it.key == featureKey && it.open }
            if (idx < 0) d else { done = true
                d.copy(attacks = d.attacks.toMutableList().also { it[idx] = edit(it[idx]) })
            }
        })
    }

    // --- persistence -----------------------------------------------------

    fun toJson(): String = JSON.encodeToString(this)

    companion object {
        const val UNTARGETED = "(untargeted)"
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        /** Decode a stored vault; a corrupt/blank blob yields an empty vault. */
        fun fromJson(s: String): Vault =
            runCatching { JSON.decodeFromString<Vault>(s) }.getOrDefault(Vault())
    }
}
