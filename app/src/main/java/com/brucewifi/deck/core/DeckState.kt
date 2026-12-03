package com.brucewifi.deck.core

import com.brucewifi.protocol.ActivityEvent
import com.brucewifi.protocol.Credential
import com.brucewifi.protocol.Device
import com.brucewifi.protocol.Handshake
import com.brucewifi.protocol.LinkKind
import com.brucewifi.protocol.LinkState
import com.brucewifi.protocol.Network
import com.brucewifi.protocol.Runner
import com.brucewifi.protocol.SdState
import com.brucewifi.protocol.StationInfo
import com.brucewifi.protocol.Vault

/** In-app theme selection (BUILD_PLAN §10). Pure enum so core/tests can hold it. */
enum class ThemeName { NEON, PHOSPHOR }

/** The single immutable app state the whole UI renders from. */
data class DeckState(
    val link: LinkState = LinkState.Disconnected,
    val preferredKind: LinkKind = LinkKind.USB,
    val theme: ThemeName = ThemeName.NEON,
    val demo: Boolean = false,

    val networks: List<Network> = emptyList(),
    val scanningNets: Boolean = false,
    val station: StationInfo? = null,
    /** SSIDs the firmware has stored credentials for (`wifi saved`) — these can be
     *  reconnected without re-typing the password. */
    val saved: List<String> = emptyList(),
    /** SSID of the network a `connect` is in flight for, else null (CONNECTING state). */
    val connecting: String? = null,

    val devices: List<Device> = emptyList(),
    val devScanned: Boolean = false,
    val sweepingHosts: Boolean = false,
    val sweepAt: String? = null,

    val runner: Runner = Runner(),
    /** The persistent, network-keyed knowledge base (survives restarts). */
    val vault: Vault = Vault(),
    val credentials: List<Credential> = emptyList(),
    val handshakes: List<Handshake> = emptyList(),
    val activity: List<ActivityEvent> = emptyList(),

    val sd: SdState = SdState(72),

    /** Dev/error-state toggles mirrored from the mock's Settings previews. */
    val failNext: Boolean = false,
    /** Last failed-command message for the attack-control ERROR state. */
    val lastArmError: String? = null,
    /** Set when a verb the firmware doesn't implement yet (§12) is refused, so the
     *  UI can explain it instead of showing a silent empty/failed result. */
    val hostScanNotice: String? = null,

    /** Preflight failures (newest first, capped), collectable from the connect screen. */
    val failures: List<LinkFailure> = emptyList(),
) {
    val linkUp: Boolean get() = link.isUp
    val runningCount: Int get() = runner.count

    /** A password the vault holds for [ssid] (e.g. cracked from a handshake), else null. */
    fun vaultPasswordFor(ssid: String): String? =
        vault.networks.firstOrNull { it.ssid == ssid && !it.password.isNullOrBlank() }?.password

    /** A network is "known" when its password need not be re-typed: the firmware has a
     *  saved credential, or the vault holds a recovered one. */
    fun isKnown(ssid: String): Boolean =
        ssid.isNotBlank() && (ssid in saved || vaultPasswordFor(ssid) != null)

    /** True while [ssid] is the network currently joining. */
    fun isConnecting(ssid: String): Boolean = connecting == ssid

    /** True when the station is currently associated to [ssid]. */
    fun isConnectedTo(ssid: String): Boolean =
        ssid.isNotBlank() && station?.connected == true && station.ssid == ssid
}
