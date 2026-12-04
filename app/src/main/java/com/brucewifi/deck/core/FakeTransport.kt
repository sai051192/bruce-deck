package com.brucewifi.deck.core

import com.brucewifi.protocol.LinkKind
import com.brucewifi.protocol.LinkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Board-free [Transport] that speaks the Bruce WiFi protocol in-process — the
 * Kotlin sibling of `simulator/bruce_sim.py`, extended with the §12 verbs the app
 * needs (`wifi hosts`, per-feature `wifi stop <f>`, `storage *`) and a MULTI-SLOT
 * runner so the parallel-attack logic can be exercised with no hardware.
 *
 * It drives all JVM tests and doubles as the app's "demo" link. The canned scan /
 * host data mirrors docs/ui-mock.html so the demo shows familiar screens.
 */
class FakeTransport(
    private val scope: CoroutineScope,
    override val state: MutableStateFlow<LinkState> = MutableStateFlow(LinkState.Disconnected),
    private val kind: LinkKind = LinkKind.USB,
    /** Emit a counter EVT for each running feature every [tickMs]. 0 = no ticks. */
    private val tickMs: Long = 120,
    /** Simulate pre-§12 firmware: refuse `wifi hosts`, `storage *` and per-feature
     *  `wifi stop <f>` with "unknown verb", so graceful degradation can be tested. */
    private val legacy: Boolean = false,
) : Transport {

    // A Channel buffers inbound lines regardless of when the manager subscribes,
    // so a reply emitted synchronously from send() is never lost to a race.
    private val _lines = Channel<String>(Channel.UNLIMITED)
    override val lines: Flow<String> = _lines.receiveAsFlow()

    val linkState: StateFlow<LinkState> = state.asStateFlow()

    // --- simulated device state ------------------------------------------
    private var connected = false
    private var ssid = ""
    private var mac = "24:6F:28:AB:CD:EF"
    private val saved = mutableListOf<String>()
    private val running = linkedMapOf<String, Long>() // feature -> sent
    private val credFired = mutableSetOf<String>()
    private var tick: Job? = null

    override suspend fun connect() {
        state.value = LinkState.Connecting(kind)
        state.value = LinkState.Up(kind)
        startTicker()
    }

    override fun close() {
        tick?.cancel(); tick = null
        running.clear()
        state.value = LinkState.Disconnected
    }

    /** Simulate the cable being yanked / BLE dropping. */
    fun drop() {
        tick?.cancel(); tick = null
        running.clear()
        state.value = LinkState.Lost
    }

    private fun startTicker() {
        if (tickMs <= 0 || tick != null) return
        tick = scope.launch {
            while (isActive) {
                delay(tickMs)
                for (f in running.keys.toList()) {
                    val n = (running[f] ?: 0) + (7..40).random()
                    running[f] = n
                    emit("EVT {\"feature\":\"$f\",\"sent\":$n}")
                    if (f == "evil_portal" && n > 60 && credFired.add(f)) {
                        emit("EVT {\"feature\":\"evil_portal\",\"sent\":$n,\"creds\":{\"ssid\":\"${ssidOr("TESTNET")}_guest\",\"user\":\"guest\",\"pwd\":\"summer!23\"}}")
                    }
                }
            }
        }
    }

    private fun ssidOr(d: String) = ssid.ifBlank { d }
    private fun emit(line: String) { _lines.trySend(line) }

    override suspend fun send(line: String) {
        for (out in handle(line.trim())) emit(out)
    }

    // --- request handling (mirrors bruce_sim.handle) ---------------------
    private fun ok(json: String) = listOf("OK $json")

    private fun handle(line: String): List<String> {
        if (line.isEmpty()) return emptyList()
        val toks = tokenize(line) ?: return listOf("ERR malformed quoting")
        if (toks.isEmpty()) return listOf("ERR empty")
        return when (toks[0]) {
            "wifi" -> wifi(toks.drop(1))
            "fs" -> storage(toks.drop(1))
            else -> listOf("ERR unknown command: ${toks[0]}")
        }
    }

    private fun wifi(t: List<String>): List<String> {
        if (t.isEmpty()) return listOf("ERR missing verb")
        val args = t.drop(1).filterNot { it.startsWith("-") }
        return when (t[0]) {
            "scan" -> ok(SCAN_JSON)
            "hosts" -> if (legacy) listOf("ERR unknown verb: hosts") else ok(HOSTS_JSON)
            "info" -> ok(infoJson())
            "connect" -> {
                val s = args.getOrNull(0)?.trim().orEmpty()
                if (s.isEmpty()) listOf("ERR connect requires ssid")
                else { ssid = s; connected = true; if (s !in saved) saved += s; ok(infoJson(ok = true)) }
            }
            "disconnect" -> { connected = false; ssid = ""; ok("{\"connected\":false}") }
            "ap" -> { connected = false; ok("{\"ap\":\"${args.getOrNull(0) ?: "BruceNet"}\",\"ip\":\"172.0.0.1\"}") }
            "mac" -> mac(args)
            "saved" -> ok("{\"saved\":[${saved.joinToString(",") { "\"$it\"" }}]}")
            "start" -> start(args.getOrNull(0).orEmpty())
            "status" -> status()
            "stop" -> {
                val f = args.getOrNull(0)
                when {
                    f == null -> { running.clear(); ok("{\"state\":\"idle\"}") }
                    legacy -> listOf("ERR unknown verb: stop $f") // single-slot firmware: bare stop only
                    else -> { running.remove(f); credFired.remove(f); ok("{\"state\":\"stopped\",\"feature\":\"$f\"}") }
                }
            }
            else -> listOf("ERR unknown verb: ${t[0]}")
        }
    }

    private fun mac(args: List<String>): List<String> = when (args.getOrNull(0)) {
        "random" -> { mac = "02:24:19:C9:3C:AB"; ok("{\"mac\":\"$mac\"}") }
        "default" -> { mac = "24:6F:28:AB:CD:EF"; ok("{\"mac\":\"$mac\"}") }
        "set" -> args.getOrNull(1)?.let { mac = it; ok("{\"mac\":\"$mac\"}") } ?: listOf("ERR mac set requires a value")
        else -> listOf("ERR mac mode must be random|set|default")
    }

    private fun start(feature: String): List<String> {
        if (feature !in VALID_FEATURES) return listOf("ERR unknown feature: $feature")
        running[feature] = 0
        credFired.remove(feature)
        return ok("{\"status\":\"queued\",\"feature\":\"$feature\"}")
    }

    private fun status(): List<String> =
        if (running.isEmpty()) ok("{\"state\":\"idle\"}")
        else ok("{\"state\":\"running\",\"features\":[${running.keys.joinToString(",") { "\"$it\"" }}]}")

    private fun storage(t: List<String>): List<String> {
        if (legacy) return listOf("ERR unknown command: fs")
        val path = t.getOrNull(1).orEmpty()
        return when (t.getOrNull(0)) {
            "list" -> ok("{\"files\":${SD[path] ?: "[]"}}")
            "read" -> ok("{\"path\":\"$path\",\"content\":\"${esc(FILE_CONTENT[path] ?: "")}\"}")
            "write" -> ok("{\"ok\":true,\"path\":\"$path\"}")
            "mkdir" -> ok("{\"ok\":true}")
            "remove" -> ok("{\"ok\":true}")
            else -> listOf("ERR unknown storage verb")
        }
    }

    private fun infoJson(ok: Boolean = false): String {
        val base = StringBuilder("{\"connected\":$connected,\"mac\":\"$mac\"")
        if (connected) base.append(",\"ssid\":\"$ssid\",\"ip\":\"192.168.50.203\",\"rssi\":-57,\"ch\":6,\"bssid\":\"E8:9C:25:00:00:01\"")
        if (ok) base.append(",\"ok\":true")
        return base.append("}").toString()
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")

    /** Minimal SimpleCLI tokenizer: splits on spaces, honoring "quotes" + \ escapes. */
    private fun tokenize(s: String): List<String>? {
        val out = mutableListOf<String>(); val cur = StringBuilder()
        var i = 0; var inQ = false; var any = false
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && i + 1 < s.length -> { cur.append(s[i + 1]); i += 2; any = true; continue }
                c == '"' -> { inQ = !inQ; any = true }
                c == ' ' && !inQ -> { if (any) { out += cur.toString(); cur.clear(); any = false } }
                else -> { cur.append(c); any = true }
            }
            i++
        }
        if (inQ) return null
        if (any) out += cur.toString()
        return out
    }

    companion object {
        private val VALID_FEATURES = setOf(
            "beacon_spam", "deauth_flood", "deauth_target", "evil_portal", "karma",
            "sniffer", "handshake", "netcut", "jam_detect",
        )
        private const val SCAN_JSON =
            "{\"networks\":[" +
                "{\"ssid\":\"TESTNET\",\"rssi\":-57,\"ch\":2,\"bssid\":\"E8:9C:25:00:00:01\",\"enc\":3}," +
                "{\"ssid\":\"CoffeeShop\",\"rssi\":-67,\"ch\":6,\"bssid\":\"AA:BB:CC:00:00:12\",\"enc\":4}," +
                "{\"ssid\":\"Netgear-Guest\",\"rssi\":-73,\"ch\":6,\"bssid\":\"AA:BB:CC:00:00:11\",\"enc\":4}," +
                "{\"ssid\":\"Linksys-2G\",\"rssi\":-79,\"ch\":9,\"bssid\":\"AA:BB:CC:00:00:13\",\"enc\":3}," +
                "{\"ssid\":\"office-5g\",\"rssi\":-82,\"ch\":11,\"bssid\":\"AA:BB:CC:00:00:14\",\"enc\":3}," +
                "{\"ssid\":\"\",\"rssi\":-88,\"ch\":1,\"bssid\":\"DE:AD:BE:EF:00:01\",\"enc\":0}]}"
        private const val HOSTS_JSON =
            "{\"hosts\":[" +
                "{\"ip\":\"192.168.50.1\",\"mac\":\"E8:9C:25:00:00:01\",\"vendor\":\"TP-Link\",\"host\":\"gateway.lan\",\"role\":\"Router\",\"os\":\"Linux · RouterOS\",\"ports\":[53,80,443],\"ap\":\"TESTNET\",\"rssi\":-40}," +
                "{\"ip\":\"192.168.50.201\",\"mac\":\"3C:22:FB:00:00:02\",\"vendor\":\"Intel\",\"host\":\"WIN-DESK01\",\"role\":\"Workstation\",\"os\":\"Windows 11\",\"ports\":[135,139,445,3389],\"ap\":\"TESTNET\",\"rssi\":-55}," +
                "{\"ip\":\"192.168.50.112\",\"mac\":\"DC:A6:32:00:00:03\",\"vendor\":\"Raspberry Pi\",\"host\":\"pi-hole\",\"role\":\"Server · SBC\",\"os\":\"Debian 12\",\"ports\":[22,53,80],\"ap\":\"TESTNET\",\"rssi\":-58}," +
                "{\"ip\":\"192.168.50.90\",\"mac\":\"68:54:FD:00:00:04\",\"vendor\":\"Amazon\",\"host\":\"echo-dot-3\",\"role\":\"IoT · Speaker\",\"os\":\"FireOS\",\"ports\":[8080,4070],\"ap\":\"TESTNET\",\"rssi\":-63}," +
                // These last two ship with BLANK vendor/role so MacResolver runs for real on the
                // demo link: A4:83:E7 is a known Apple OUI → "Apple"/"Apple device"; B2:9A:1C has
                // the locally-administered bit → "Randomized MAC (privacy)". (The on-device UI test
                // asserts both labels; keep both blank and the count at 6.)
                "{\"ip\":\"192.168.50.44\",\"mac\":\"A4:83:E7:00:00:05\",\"vendor\":\"\",\"host\":\"iPhone-01\",\"role\":\"\",\"os\":\"iOS 18\",\"ports\":[62078],\"ap\":\"TESTNET\",\"rssi\":-61}," +
                "{\"ip\":\"—\",\"mac\":\"AA:BB:CC:00:00:06\",\"vendor\":\"\",\"host\":\"—\",\"role\":\"\",\"os\":\"—\",\"ports\":[],\"ap\":\"CoffeeShop\",\"rssi\":-72}]}"

        private val SD = mapOf(
            "/" to "[{\"name\":\"evil_portals\",\"dir\":true},{\"name\":\"wordlists\",\"dir\":true},{\"name\":\"BrucePCAP\",\"dir\":true},{\"name\":\"BruceEvilCreds\",\"dir\":true},{\"name\":\"BruceJS\",\"dir\":true},{\"name\":\"ssid_list.txt\",\"size\":\"412 B\",\"type\":\"text\"},{\"name\":\"bruce.conf\",\"size\":\"2.1 KB\",\"type\":\"text\"}]",
            "/evil_portals" to "[{\"name\":\"router.html\",\"size\":\"2.8 KB\",\"type\":\"text\"},{\"name\":\"google.html\",\"size\":\"3.4 KB\",\"type\":\"text\"},{\"name\":\"starbucks.html\",\"size\":\"4.1 KB\",\"type\":\"text\"}]",
            "/wordlists" to "[{\"name\":\"rockyou-top10k.txt\",\"size\":\"88 KB\",\"type\":\"text\"},{\"name\":\"common.txt\",\"size\":\"12 KB\",\"type\":\"text\"}]",
            "/BrucePCAP" to "[{\"name\":\"HS_TESTNET.pcap\",\"size\":\"24 KB\",\"type\":\"pcap\"}]",
            "/BruceEvilCreds" to "[{\"name\":\"Bruce_creds.csv\",\"size\":\"320 B\",\"type\":\"text\"}]",
            "/BruceJS" to "[{\"name\":\"blink.js\",\"size\":\"240 B\",\"type\":\"text\"}]",
        )
        private val FILE_CONTENT = mapOf(
            "/ssid_list.txt" to "Free_Airport_WiFi\nxfinitywifi\nATT-WIFI\nStarbucks WiFi\nGoogle Starbucks\nBoingoHotspot",
            "/bruce.conf" to "{\n  \"wifiAp\": {\"ssid\":\"BruceNet\",\"pwd\":\"brucenet\"},\n  \"devMode\": 1\n}",
            "/evil_portals/router.html" to "<!-- AP=\"Router Login\" -->\n<html><body><h2>Firmware update required</h2>\n<form method=POST action=/creds><input name=user><input name=pass type=password><button>Authenticate</button></form></body></html>",
        )
    }
}
