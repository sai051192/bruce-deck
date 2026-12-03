package com.brucewifi.protocol

import kotlinx.serialization.Serializable

/**
 * Transport-shaped domain model, kept in `:protocol` (Android-free, serializable)
 * so the runner/compatibility logic that uses it is unit-testable on a bare JDK.
 * App-only view state (expanded card, current tab) lives in the ViewModels.
 *
 * The catalog, radio roles and compatibility rules below mirror the executable
 * spec in `docs/ui-mock.html` (FEATURES / RADIO / SPEC / canAdd) 1:1.
 */

/** A host discovered by an ARP/host sweep (Targets ▸ Devices). */
@Serializable
data class Device(
    val ip: String,
    val mac: String,
    val vendor: String = "",
    val host: String = "",
    val role: String = "",
    val os: String = "",
    val ports: List<Int> = emptyList(),
    val ap: String = "",
    val rssi: Int = 0,
) {
    /** A host with no resolved IP ("—") is BLE-side / off-LAN and can't be ARP-cut. */
    val onLan: Boolean get() = ip.isNotBlank() && ip != "—"
}

/** Radio role bounding parallel concurrency — there is one radio. */
enum class RadioRole { AP, STA, EXCL }

/**
 * Which transport an attack is best run over (surfaced as advice, not a hard block):
 * - [EITHER]: pure-TX, no STA — BLE is fine (beacon/deauth-flood/karma).
 * - [PREFER_USB]: needs a Wi-Fi STA/association — works over BLE in a good session but
 *   is DMA-marginal (NimBLE fragments the radio DMA → scan/join may be refused).
 * - [REQUIRE_USB]: RX capture/detect — BLE shares the radio and drops packets.
 */
enum class LinkAdvice { EITHER, PREFER_USB, REQUIRE_USB }

/** One entry in the WiFi attack catalog. */
data class Attack(
    val key: String,
    val title: String,
    val icon: String,
    val role: RadioRole,
    val unit: String,
    val linkAdvice: LinkAdvice,
    val description: String,
) {
    /** Short per-link note when the live link isn't ideal for this attack; null = fine. */
    fun bleNote(kind: LinkKind): String? = when {
        kind == LinkKind.USB -> null
        linkAdvice == LinkAdvice.REQUIRE_USB -> "USB strongly recommended — BLE shares the radio and drops captured packets."
        linkAdvice == LinkAdvice.PREFER_USB -> "Best over USB — BLE shares radio DMA, so the Wi-Fi scan/join this needs may fail."
        else -> null
    }
    /** True for features that actively transmit/disrupt (deauth, evil portal, ARP
     *  cut, beacon/karma): arming these knocks real devices offline, so the UI
     *  confirms first. Passive capture/detect (sniffer, jam_detect) do not. */
    val offensive: Boolean get() = key !in setOf("sniffer", "jam_detect")
}

/** The nine V1 WiFi features (Channel Analyzer removed), in catalog order. */
object Catalog {
    val attacks: List<Attack> = listOf(
        Attack("beacon_spam", "Beacon Spam", "◫", RadioRole.EXCL, "beacons", LinkAdvice.EITHER,
            "Floods the air with fake access-point names, so nearby devices' Wi-Fi lists fill with decoy networks."),
        Attack("deauth_flood", "Deauth Flood", "✕", RadioRole.EXCL, "frames", LinkAdvice.EITHER,
            "Blasts deauthentication frames at every access point in range, hopping channels to knock clients off indiscriminately."),
        Attack("deauth_target", "Deauth Target", "⊗", RadioRole.EXCL, "frames", LinkAdvice.PREFER_USB,
            "Spoofs deauth frames to kick specific clients off one chosen access point, without touching other networks."),
        Attack("evil_portal", "Evil Portal", "⌸", RadioRole.AP, "visitors", LinkAdvice.PREFER_USB,
            "Clones a chosen network as a rogue access point serving a fake login page, and logs whatever credentials people type."),
        Attack("karma", "Karma", "❂", RadioRole.EXCL, "probes", LinkAdvice.EITHER,
            "Answers the probe requests devices broadcast, impersonating every network they're searching for to lure them to connect."),
        Attack("sniffer", "Sniffer", "≋", RadioRole.EXCL, "packets", LinkAdvice.REQUIRE_USB,
            "Passively records raw 802.11 traffic (including EAPOL frames) on a channel to a .pcap file on the SD card. USB recommended."),
        Attack("handshake", "Handshake", "⇄", RadioRole.EXCL, "bursts", LinkAdvice.REQUIRE_USB,
            "Nudges a client to reconnect, then captures the WPA/WPA2 four-way handshake for offline password cracking. USB recommended."),
        Attack("netcut", "NetCut / ARP", "⊘", RadioRole.STA, "cut", LinkAdvice.PREFER_USB,
            "ARP-poisons the hosts you pick so they lose their route to the gateway — a clean kick, or troll them on and off."),
        Attack("jam_detect", "Jam Detect", "⚠", RadioRole.EXCL, "alerts", LinkAdvice.REQUIRE_USB,
            "Watches the deauth/disassoc frame rate on a channel and alerts when it spikes — detecting an active jamming or deauth attack nearby."),
    )

    private val byKey = attacks.associateBy { it.key }
    operator fun get(key: String): Attack? = byKey[key]
    fun require(key: String): Attack = byKey[key] ?: error("unknown attack: $key")
}

/** A harvested login (Results ▸ Credentials). `pwd`/`user` never go to the log. */
@Serializable
data class Credential(
    val ssid: String,
    val pwd: String,
    val user: String = "",
    val source: String = "",
    val time: String = "",
)

/** A captured WPA handshake (Results ▸ Handshakes). */
@Serializable
data class Handshake(
    val ssid: String,
    val bssid: String,
    val eapol: String = "4/4",
    val size: String = "",
    val source: String = "",
    val time: String = "",
)

/** One SD-card entry (Files). */
@Serializable
data class SdFile(
    val name: String,
    val dir: Boolean = false,
    val size: String = "",
    val type: String = "text",
)

/** A timeline entry (Results ▸ Activity), source-tagged by feature. */
@Serializable
data class ActivityEvent(val time: String, val feature: String, val message: String)

/** The active link and which physical transport carries it. */
enum class LinkKind { USB, BLE }

sealed interface LinkState {
    data object Disconnected : LinkState
    data class Connecting(val kind: LinkKind) : LinkState
    data class Up(val kind: LinkKind) : LinkState
    /** The link was up and dropped — halts attacks, shows the red banner. */
    data object Lost : LinkState

    val isUp: Boolean get() = this is Up
}

/** The transport carrying the link, if any. */
val LinkState.activeKind: LinkKind? get() = when (this) {
    is LinkState.Connecting -> kind
    is LinkState.Up -> kind
    else -> null
}

/** SD-card fullness; [full] blocks uploads and shows the inline warning. */
data class SdState(val usedPct: Int) {
    val full: Boolean get() = usedPct >= 100
    val freePct: Int get() = (100 - usedPct).coerceAtLeast(0)
}
