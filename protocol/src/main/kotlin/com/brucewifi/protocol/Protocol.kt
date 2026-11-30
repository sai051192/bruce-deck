package com.brucewifi.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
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
