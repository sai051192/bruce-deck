package com.brucewifi.deck.core

import com.brucewifi.protocol.Info
import com.brucewifi.protocol.LinkKind
import com.brucewifi.protocol.LinkState
import com.brucewifi.protocol.mac
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Progress/verdict of a link preflight check. */
enum class CheckStatus { IDLE, CHECKING, PASS, FAIL }

/**
 * The ordered steps a preflight walks, per kind — index `failIndex` in [LinkCheck]
 * points into these so the detail view can mark ✓/✗/skipped.
 */
fun checkSteps(kind: LinkKind): List<String> = when (kind) {
    LinkKind.USB -> listOf(
        "USB device present", "Permission granted", "Serial port open @115200", "Firmware handshake",
    )
    LinkKind.BLE -> listOf(
        "Bluetooth ready", "Bruce found (NUS)", "Services discovered", "Firmware handshake",
    )
}

/** Verdict of probing one transport kind. */
data class LinkCheck(
    val status: CheckStatus = CheckStatus.IDLE,
    /** Friendly sub-line for the link picker. */
    val summary: String = "",
    /** Raw reason, kept verbatim for the diagnostics log + detail view. */
    val detail: String = "",
    /** Which [checkSteps] index failed, or -1 when none (checking / pass). */
    val failIndex: Int = -1,
) {
    val ok: Boolean get() = status == CheckStatus.PASS
}

/**
 * Thorough link probe. The transport's own `connect()` already checks
 * device/permission/port (USB) or scan/GATT/services (BLE) and throws a labelled
 * error at the first failure; on top of that this verifies a real firmware
 * handshake (`wifi info` → OK), so a wrong or unresponsive device fails the check
 * instead of looking connected. The probe link is closed either way — selecting
 * the mode opens a fresh link. Android-free, so [FakeTransport] unit-tests it.
 */
suspend fun probeLink(
    kind: LinkKind,
    transport: Transport,
    scope: CoroutineScope,
    openTimeoutMs: Long = 6000,
    handshakeMs: Long = 2500,
): LinkCheck {
    val mgr = TransportManager(scope)
    var openErr: String? = null
    val job = scope.launch { try { mgr.connect(transport) } catch (e: Throwable) { openErr = e.message } }
    try {
        val up = withTimeoutOrNull(openTimeoutMs) { mgr.state.first { it is LinkState.Up } } != null
        if (!up) return openFailure(kind, openErr)
        val ok = mgr.ok(Info, handshakeMs)
            ?: return LinkCheck(CheckStatus.FAIL, "No reply to handshake", "opened, but no OK reply to `wifi info`", 3)
        return LinkCheck(CheckStatus.PASS, "handshake OK" + (ok.mac()?.let { " · $it" } ?: ""))
    } finally {
        mgr.close(); job.cancel()
    }
}

/** Map a thrown open-error (or a silent timeout) to a friendly line + failing step. */
private fun openFailure(kind: LinkKind, raw: String?): LinkCheck {
    val r = raw.orEmpty()
    val (summary, idx) = when {
        r.contains("no USB serial", true) -> "No Bruce on USB — plug it in" to 0
        r.contains("permission", true) -> "USB permission denied — allow access" to 1
        r.contains("Bluetooth off", true) || r.contains("adapter", true) -> "Turn on Bluetooth" to 0
        kind == LinkKind.USB -> "Could not open the serial port" to 2
        else -> "Bruce not found — enable Config → Advanced → Toggle BLE API" to 1
    }
    return LinkCheck(CheckStatus.FAIL, summary, raw ?: "no device detected within timeout", idx)
}

/** One logged preflight failure, kept so it can be collected later. */
data class LinkFailure(
    val time: String,
    val kind: LinkKind,
    val step: String,
    val message: String,
)
