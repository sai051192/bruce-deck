package com.brucewifi.deck.core

import com.brucewifi.protocol.Device
import com.brucewifi.protocol.Network

/**
 * Per-attack target slots + parameters (the `SPEC.targets` table in the mock).
 * Pure data so the attack-control form and the reusable target picker render from
 * it, and so selection → `wifi start` arg marshalling stays testable.
 */
enum class TargetKind { NETWORKS, DEVICES, TEMPLATES }
enum class SelectMode { SINGLE, MULTI }

data class TargetSlot(
    val id: String,
    val label: String,
    val kind: TargetKind,
    val mode: SelectMode,
    val allowAll: Boolean = false,
    /** Devices only: restrict to hosts on the AP chosen in slot [filterByAp]. */
    val filterByAp: String? = null,
    /** Devices only: only LAN hosts (ip != "—"), e.g. ARP-cut targets. */
    val lanOnly: Boolean = false,
    /** A single-select slot that may be left empty (sniffer "channel only"). */
    val optional: Boolean = false,
)

/** One slot's current selection. `all` = ALL/BROADCAST. */
data class Selection(
    val all: Boolean = false,
    val networks: List<Network> = emptyList(),
    val devices: List<Device> = emptyList(),
) {
    val isEmpty: Boolean get() = !all && networks.isEmpty() && devices.isEmpty()
}

object AttackSpec {
    /** Beacon-spam templates the Bruce firmware ships (the on-device menu's Funny/
     *  Ricky/Random). The [Network.bssid] field carries the `wifi start beacon_spam`
     *  arg the firmware API expects; empty = the firmware's own random generator. */
    val beaconTemplates: List<Network> = listOf(
        Network("Funny SSIDs", 0, 0, "funny", 0),
        Network("Ricky Roll", 0, 0, "ricky", 0),
        Network("Random", 0, 0, "", 0),
    )

    fun beaconTemplateDesc(arg: String): String = when (arg) {
        "funny" -> "~50 joke access-point names"
        "ricky" -> "8 Rickroll lyric lines"
        else -> "firmware-generated random names"
    }

    /** Target slots per attack key; empty = no target picker (channel/global). */
    val slots: Map<String, List<TargetSlot>> = mapOf(
        "beacon_spam" to listOf(
            TargetSlot("template", "SSID template", TargetKind.TEMPLATES, SelectMode.SINGLE),
        ),
        "deauth_flood" to emptyList(),
        "deauth_target" to listOf(
            TargetSlot("ap", "Target AP", TargetKind.NETWORKS, SelectMode.SINGLE),
            TargetSlot("clients", "Clients", TargetKind.DEVICES, SelectMode.MULTI, allowAll = true, filterByAp = "ap"),
        ),
        "evil_portal" to listOf(
            TargetSlot("ap", "AP to clone", TargetKind.NETWORKS, SelectMode.SINGLE),
        ),
        "karma" to listOf(
            TargetSlot("pool", "SSID pool", TargetKind.NETWORKS, SelectMode.MULTI, allowAll = true),
        ),
        "sniffer" to listOf(
            TargetSlot("ap", "Target AP (or channel only)", TargetKind.NETWORKS, SelectMode.SINGLE, optional = true),
        ),
        "handshake" to listOf(
            TargetSlot("ap", "Target AP", TargetKind.NETWORKS, SelectMode.SINGLE),
        ),
        "netcut" to listOf(
            TargetSlot("hosts", "Hosts to cut", TargetKind.DEVICES, SelectMode.MULTI, allowAll = true, lanOnly = true),
        ),
        "jam_detect" to emptyList(),
    )

    fun slotsFor(key: String): List<TargetSlot> = slots[key] ?: emptyList()

    /** The source list a slot draws from, honoring filterByAp / lanOnly. */
    fun source(
        slot: TargetSlot,
        networks: List<Network>,
        devices: List<Device>,
        current: Map<String, Selection>,
    ): List<Any> = when (slot.kind) {
        TargetKind.TEMPLATES -> beaconTemplates
        TargetKind.NETWORKS -> networks
        TargetKind.DEVICES -> devices
            .let { if (slot.lanOnly) it.filter(Device::onLan) else it }
            .let { list ->
                val apSsid = slot.filterByAp?.let { current[it]?.networks?.firstOrNull()?.ssid }
                if (apSsid != null) list.filter { it.ap == apSsid } else list
            }
    }

    /** Default selection when an attack is opened (the mock's openAtk defaults). */
    fun defaults(key: String, networks: List<Network>, devices: List<Device>): Map<String, Selection> =
        slotsFor(key).associate { slot ->
            slot.id to when {
                slot.kind == TargetKind.TEMPLATES -> Selection(networks = listOf(beaconTemplates.first()))
                slot.mode == SelectMode.SINGLE && !slot.optional -> {
                    val pick = if (slot.kind == TargetKind.NETWORKS)
                        (networks.firstOrNull { it.enc != 0 } ?: networks.firstOrNull())?.let { Selection(networks = listOf(it)) }
                    else devices.firstOrNull()?.let { Selection(devices = listOf(it)) }
                    pick ?: Selection()
                }
                slot.allowAll -> Selection(all = true)
                else -> Selection()
            }
        }

    /** Marshal a selection into `wifi start <feature>` positional args (§12). */
    fun startArgs(key: String, sel: Map<String, Selection>): List<String> =
        slotsFor(key).flatMap { slot ->
            val s = sel[slot.id] ?: return@flatMap emptyList()
            when {
                s.all -> listOf("ALL")
                // templates carry the firmware arg in bssid; "" (Random) sends no arg
                slot.kind == TargetKind.TEMPLATES -> s.networks.map { it.bssid }.filter { it.isNotEmpty() }
                slot.kind == TargetKind.NETWORKS -> s.networks.map { it.bssid }
                else -> s.devices.map { it.mac }
            }
        }
}
