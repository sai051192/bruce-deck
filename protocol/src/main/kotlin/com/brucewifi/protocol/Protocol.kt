package com.brucewifi.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Bruce WiFi companion wire protocol — the Kotlin side of the contract the
 * firmware (`src/core/serial_commands/wifi_commands.cpp`) and the simulator
 * (`simulator/bruce_sim.py`) implement.
 *
 * One line per message, '\n'-terminated, identical over USB serial and BLE NUS:
 *   Request    : wifi <verb> [args...]   args quoted when they contain spaces;
 *                                         the firmware's SimpleCLI unquotes them.
 *   Reply      : OK <json>  |  ERR <message>
 *   Async push : EVT <json>
 *
 * Requests are simple verbs + values (quote-safe); replies are structured JSON.
 */

private val JSON = Json

/** Quote a value for SimpleCLI: wrap in "" and escape \ and ". */
private fun q(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

// --- Requests ---------------------------------------------------------------

/** A command from the app to the device; [encode] produces its wire line. */
sealed interface Request {
    fun encode(): String
}

data class Scan(val hidden: Boolean = false) : Request {
    override fun encode() = if (hidden) "wifi scan -hidden" else "wifi scan"
}

data object Info : Request {
    override fun encode() = "wifi info"
}

data object Status : Request {
    override fun encode() = "wifi status"
}

data object Stop : Request {
    override fun encode() = "wifi stop"
}

data object Saved : Request {
    override fun encode() = "wifi saved"
}

data object Disconnect : Request {
    override fun encode() = "wifi disconnect"
}

data class Connect(val ssid: String, val pwd: String) : Request {
    override fun encode() = "wifi connect ${q(ssid)} ${q(pwd)}"
}

/** Start an access point; default SSID/pwd when both are null. */
data class StartAp(val ssid: String? = null, val pwd: String? = null) : Request {
    override fun encode() =
        if (ssid != null) "wifi ap ${q(ssid)} ${q(pwd ?: "")}" else "wifi ap"
}

/** Change the WiFi MAC: Random, Default, or Set(value). */
sealed interface Mac : Request {
    data object Random : Mac {
        override fun encode() = "wifi mac random"
    }

    data object Default : Mac {
        override fun encode() = "wifi mac default"
    }

    data class Set(val value: String) : Mac {
        override fun encode() = "wifi mac set ${q(value)}"
    }
}

/** Start a long-running feature (beacon_spam, deauth_flood, evil_portal, ...),
 *  with optional extra positional args per feature. */
data class Start(
    val feature: String,
    val args: List<String> = emptyList(),
) : Request {
    override fun encode(): String {
        val tail = args.joinToString("") { " " + q(it) }
        return "wifi start $feature$tail"
    }
}

/** Stop one running feature (multi-slot runner; §12). Bare [Stop] stops all. */
data class StopFeature(val feature: String) : Request {
    override fun encode() = "wifi stop ${q(feature)}"
}

/** ARP/host sweep of the joined subnet → `OK {hosts:[...]}` (§12). */
data object ScanHosts : Request {
    override fun encode() = "wifi hosts"
}

/**
 * SD file-manager verbs. These use a dedicated `fs` companion command (OK/JSON
 * replies) rather than Bruce's human-oriented `storage` CLI, so the two don't
 * collide (§12). The firmware `fs` handler lives beside the other companion verbs.
 */
sealed interface Storage : Request {
    data class List(val path: String) : Storage {
        override fun encode() = "fs list ${q(path)}"
    }
    data class Read(val path: String) : Storage {
        override fun encode() = "fs read ${q(path)}"
    }
    data class Write(val path: String, val content: String) : Storage {
        override fun encode() = "fs write ${q(path)} ${q(content)}"
    }
    data class Mkdir(val path: String) : Storage {
        override fun encode() = "fs mkdir ${q(path)}"
    }
    data class Remove(val path: String) : Storage {
        override fun encode() = "fs remove ${q(path)}"
    }
}

// --- Responses --------------------------------------------------------------

sealed interface Response

data class Ok(val data: JsonObject) : Response

data class Err(val message: String) : Response

data class Evt(val data: JsonObject) : Response

object ProtocolCodec {
    /** Parse one response/event line. Unrecognized input becomes [Err]. */
    fun decode(line: String): Response {
        val t = line.trim()
        return when {
            t == "OK" -> Ok(JsonObject(emptyMap()))
            t.startsWith("OK ") -> Ok(parseObj(t.substring(3)))
            t.startsWith("EVT ") -> Evt(parseObj(t.substring(4)))
            t == "ERR" -> Err("")
            t.startsWith("ERR ") -> Err(t.substring(4))
            else -> Err("unparseable: $t")
        }
    }

    private fun parseObj(s: String): JsonObject = JSON.parseToJsonElement(s).jsonObject
}

// --- Typed views over OK payloads ------------------------------------------

data class Network(
    val ssid: String,
    val rssi: Int,
    val ch: Int,
    val bssid: String,
    val enc: Int,
)

/** Networks from a `wifi scan` reply. */
fun Ok.networks(): List<Network> {
    val arr = data["networks"]?.jsonArray ?: return emptyList()
    return arr.map { el ->
        val o = el.jsonObject
        Network(
            ssid = o["ssid"]!!.jsonPrimitive.content,
            rssi = o["rssi"]!!.jsonPrimitive.int,
            ch = o["ch"]!!.jsonPrimitive.int,
            bssid = o["bssid"]!!.jsonPrimitive.content,
            enc = o["enc"]!!.jsonPrimitive.int,
        )
    }
}

/** Saved SSIDs from a `wifi saved` reply. */
fun Ok.saved(): List<String> =
    data["saved"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()

/** `state` from a `wifi status` reply ("idle" / "running"). */
fun Ok.state(): String? = data["state"]?.jsonPrimitive?.content

/** `connected` from a `wifi info` reply. */
fun Ok.connected(): Boolean =
    data["connected"]?.jsonPrimitive?.content?.toBoolean() ?: false

private fun Ok.str(k: String): String? = data[k]?.jsonPrimitive?.content
private fun Ok.intOrNull(k: String): Int? = data[k]?.jsonPrimitive?.intOrNull

/** Station info from a `wifi info` reply. */
data class StationInfo(
    val connected: Boolean,
    val mac: String,
    val ssid: String? = null,
    val ip: String? = null,
    val rssi: Int? = null,
    val ch: Int? = null,
    val bssid: String? = null,
)

fun Ok.info(): StationInfo = StationInfo(
    connected = connected(),
    mac = str("mac").orEmpty(),
    ssid = str("ssid"),
    ip = str("ip"),
    rssi = intOrNull("rssi"),
    ch = intOrNull("ch"),
    bssid = str("bssid"),
)

/** The STA MAC from a `wifi mac ...` or `wifi info` reply. */
fun Ok.mac(): String? = str("mac")

/** File body from a `storage read` reply. */
fun Ok.content(): String = str("content").orEmpty()

/** `(ap,ip)` from a `wifi ap ...` reply. */
fun Ok.apInfo(): Pair<String, String>? {
    val ap = str("ap") ?: return null
    return ap to (str("ip") ?: "")
}

/** Hosts from a `wifi hosts` ARP-sweep reply (§12). */
fun Ok.hosts(): List<Device> {
    val arr = data["hosts"]?.jsonArray ?: return emptyList()
    return arr.map { el ->
        val o = el.jsonObject
        fun s(k: String) = o[k]?.jsonPrimitive?.content.orEmpty()
        Device(
            ip = s("ip"),
            mac = s("mac"),
            vendor = s("vendor"),
            host = s("host"),
            role = s("role"),
            os = s("os"),
            ports = o["ports"]?.jsonArray?.map { it.jsonPrimitive.int } ?: emptyList(),
            ap = s("ap"),
            rssi = o["rssi"]?.jsonPrimitive?.intOrNull ?: 0,
        )
    }
}

/** Directory entries from a `storage list` reply (§12). */
fun Ok.files(): List<SdFile> {
    val arr = data["files"]?.jsonArray ?: return emptyList()
    return arr.map { el ->
        val o = el.jsonObject
        SdFile(
            name = o["name"]!!.jsonPrimitive.content,
            dir = o["dir"]?.jsonPrimitive?.content?.toBoolean() ?: false,
            size = o["size"]?.jsonPrimitive?.content.orEmpty(),
            type = o["type"]?.jsonPrimitive?.content ?: "text",
        )
    }
}

/** Credentials carried on an `EVT`/`OK` payload (evil portal, karma). */
fun Response.creds(): Credential? {
    val obj = (this as? Ok)?.data ?: (this as? Evt)?.data ?: return null
    val c = obj["creds"]?.jsonObject ?: return null
    return Credential(
        ssid = c["ssid"]?.jsonPrimitive?.content.orEmpty(),
        pwd = c["pwd"]?.jsonPrimitive?.content.orEmpty(),
        user = c["user"]?.jsonPrimitive?.content.orEmpty(),
    )
}

/** `(feature, sent)` from an `EVT {feature,sent}` counter line. */
fun Evt.counter(): Pair<String, Long>? {
    val f = data["feature"]?.jsonPrimitive?.content ?: return null
    val sent = data["sent"]?.jsonPrimitive?.longOrNull ?: return null
    return f to sent
}

/** The optional `error` on an `EVT` line (e.g. netcut "target not in ARP range"). */
fun Evt.errorText(): String? = data["error"]?.jsonPrimitive?.content
