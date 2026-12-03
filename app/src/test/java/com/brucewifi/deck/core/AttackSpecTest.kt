package com.brucewifi.deck.core

import com.brucewifi.protocol.Device
import com.brucewifi.protocol.Network
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AttackSpecTest {
    private val nets = listOf(
        Network("OpenNet", -50, 1, "AA:AA:AA:00:00:01", 0),
        Network("SecureNet", -60, 6, "AA:AA:AA:00:00:02", 3),
    )
    private val devices = listOf(
        Device("192.168.1.5", "DE:AD:00:00:00:01", ap = "SecureNet"),
        Device("—", "DE:AD:00:00:00:02", ap = "Guest"),       // off-LAN
        Device("192.168.1.9", "DE:AD:00:00:00:03", ap = "Guest"),
    )

    @Test fun singleSlotDefaultsToFirstEncryptedNetwork() {
        val def = AttackSpec.defaults("evil_portal", nets, devices)
        assertEquals("SecureNet", def["ap"]!!.networks.single().ssid)
    }

    @Test fun allowAllSlotDefaultsToAll() {
        val def = AttackSpec.defaults("netcut", nets, devices)
        assertTrue(def["hosts"]!!.all)
    }

    @Test fun lanOnlySourceExcludesOffLanHosts() {
        val slot = AttackSpec.slotsFor("netcut").single()
        val src = AttackSpec.source(slot, nets, devices, emptyMap())
        assertEquals(2, src.size) // the "—" host is dropped
    }

    @Test fun filterByApRestrictsClients() {
        val sel = mapOf("ap" to Selection(networks = listOf(nets[1]))) // SecureNet
        val clients = AttackSpec.slotsFor("deauth_target").first { it.id == "clients" }
        val src = AttackSpec.source(clients, nets, devices, sel)
        assertEquals(listOf("192.168.1.5"), src.map { (it as Device).ip })
    }

    @Test fun startArgsMarshalBssidsMacsAndAll() {
        assertEquals(listOf("AA:AA:AA:00:00:02"),
            AttackSpec.startArgs("evil_portal", mapOf("ap" to Selection(networks = listOf(nets[1])))))
        assertEquals(listOf("ALL"),
            AttackSpec.startArgs("netcut", mapOf("hosts" to Selection(all = true))))
        assertEquals(listOf("AA:AA:AA:00:00:02", "DE:AD:00:00:00:01"),
            AttackSpec.startArgs("deauth_target", mapOf(
                "ap" to Selection(networks = listOf(nets[1])),
                "clients" to Selection(devices = listOf(devices[0])),
            )))
    }
}
