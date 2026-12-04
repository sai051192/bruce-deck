package com.brucewifi.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Mirrors simulator/test_bruce_sim.py: the Kotlin codec must encode requests the
 * simulator/firmware accept (quote-safe positional args) and decode the exact
 * `OK/ERR/EVT` lines they emit. Canned response strings are the simulator's
 * real compact-JSON output.
 */
class ProtocolTest {

    @Test
    fun encodesSimpleVerbs() {
        assertEquals("wifi scan", Scan().encode())
        assertEquals("wifi scan -hidden", Scan(hidden = true).encode())
        assertEquals("wifi info", Info.encode())
        assertEquals("wifi status", Status.encode())
        assertEquals("wifi stop", Stop.encode())
        assertEquals("wifi saved", Saved.encode())
        assertEquals("wifi disconnect", Disconnect.encode())
    }

    @Test
    fun encodesConnectWithQuotingAndEscaping() {
        assertEquals("""wifi connect "CoffeeShop" "my pass"""", Connect("CoffeeShop", "my pass").encode())
        // a literal quote and backslash in the value are escaped
        assertEquals("""wifi connect "a\"b" "c\\d"""", Connect("a\"b", "c\\d").encode())
    }

    @Test
    fun encodesAp() {
        assertEquals("wifi ap", StartAp().encode())
        assertEquals("""wifi ap "MyAP" "appass12"""", StartAp("MyAP", "appass12").encode())
    }

    @Test
    fun encodesMac() {
        assertEquals("wifi mac random", Mac.Random.encode())
        assertEquals("wifi mac default", Mac.Default.encode())
        assertEquals("""wifi mac set "DE:AD:BE:EF:00:11"""", Mac.Set("DE:AD:BE:EF:00:11").encode())
    }

    @Test
    fun encodesStart() {
        assertEquals("wifi start beacon_spam", Start("beacon_spam").encode())
        assertEquals("""wifi start deauth_target "AA:BB:CC:11:22:33"""",
            Start("deauth_target", listOf("AA:BB:CC:11:22:33")).encode())
    }

    @Test
    fun decodesScanReply() {
        val line = """OK {"networks":[{"ssid":"HomeNet","rssi":-42,"ch":6,"bssid":"AA:BB:CC:11:22:33","enc":3},{"ssid":"","rssi":-80,"ch":1,"bssid":"DE:AD:BE:EF:00:01","enc":0}]}"""
        val nets = (ProtocolCodec.decode(line) as Ok).networks()
        assertEquals(2, nets.size)
        assertEquals("HomeNet", nets[0].ssid)
        assertEquals(-42, nets[0].rssi)
        assertEquals(6, nets[0].ch)
        assertEquals(0, nets[1].enc)
    }

    @Test
    fun decodesInfoConnectedFlag() {
        val no = ProtocolCodec.decode("""OK {"connected":false,"mac":"24:6F:28:AA:BB:CC"}""") as Ok
        assertEquals(false, no.connected())
        val yes = ProtocolCodec.decode("""OK {"connected":true,"mac":"x","ssid":"HomeNet","ip":"192.168.1.50"}""") as Ok
        assertTrue(yes.connected())
    }

    @Test
    fun decodesSaved() {
        val ok = ProtocolCodec.decode("""OK {"saved":["HomeNet","CoffeeShop"]}""") as Ok
        assertEquals(listOf("HomeNet", "CoffeeShop"), ok.saved())
    }

    @Test
    fun decodesStatusState() {
        assertEquals("idle", (ProtocolCodec.decode("""OK {"state":"idle"}""") as Ok).state())
        assertEquals(
            "running",
            (ProtocolCodec.decode("""OK {"state":"running","feature":"beacon_spam","sent":5}""") as Ok).state(),
        )
    }

    @Test
    fun decodesErr() {
        val e = ProtocolCodec.decode("ERR busy: beacon_spam already running") as Err
        assertEquals("busy: beacon_spam already running", e.message)
    }

    @Test
    fun decodesEvt() {
        val evt = ProtocolCodec.decode("""EVT {"feature":"evil_portal","sent":3,"creds":{"ssid":"FreeWiFi","pwd":"hunter2"}}""") as Evt
        assertEquals("evil_portal", evt.data["feature"]!!.let { (it as kotlinx.serialization.json.JsonPrimitive).content })
    }

    @Test
    fun decodesBareOkAndUnparseable() {
        assertTrue(ProtocolCodec.decode("OK") is Ok)
        assertTrue(ProtocolCodec.decode("garbage line") is Err)
    }

    @Test
    fun evtErrorFieldParsesAlongsideCounter() {
        val evt = ProtocolCodec.decode("""EVT {"feature":"netcut","sent":0,"error":"target not in ARP range"}""") as Evt
        assertEquals("netcut" to 0L, evt.counter())
        assertEquals("target not in ARP range", evt.errorText())
    }

    @Test
    fun evtWithoutErrorHasNullErrorText() {
        val evt = ProtocolCodec.decode("""EVT {"feature":"sniffer","sent":42}""") as Evt
        assertEquals(null, evt.errorText())
    }
}
