package com.brucewifi.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** OUI → vendor/type resolution, randomized-MAC detection, and blank-only fill. */
class MacResolverTest {
    private fun host(mac: String, vendor: String = "", role: String = "") =
        Device(ip = "192.168.0.5", mac = mac, vendor = vendor, role = role)

    @Test
    fun resolvesKnownOuiToVendorAndType() {
        val d = MacResolver.resolve(host("A4:83:E7:00:00:05")) // Apple
        assertEquals("Apple", d.vendor)
        assertEquals("Apple device", d.role)
    }

    @Test
    fun routerVendorGetsRouterRole() {
        assertEquals("Router / AP", MacResolver.resolve(host("E8:9C:25:00:00:01")).role) // TP-Link
    }

    @Test
    fun randomizedMacIsFlaggedNotVendored() {
        // AA → locally-administered first octet → randomized (phone Wi-Fi privacy) MAC.
        assertTrue(MacResolver.isLocallyAdministered("AA:BB:CC:00:00:06"))
        val d = MacResolver.resolve(host("AA:BB:CC:00:00:06"))
        assertEquals("", d.vendor)
        assertEquals("Randomized MAC (privacy)", d.role)
    }

    @Test
    fun expandedTableResolvesNewConsumerVendors() {
        // A sample across the expanded OUI table (Fix 3): each resolves to its vendor + role.
        fun v(mac: String) = MacResolver.resolve(host(mac)).vendor
        fun r(mac: String) = MacResolver.resolve(host(mac)).role
        assertEquals("Microsoft", v("00:17:FA:01:02:03"))
        assertEquals("Computer · Microsoft", r("00:17:FA:01:02:03"))
        assertEquals("LG", v("00:E0:91:AA:BB:CC"))
        assertEquals("Sony", v("00:0A:D9:11:22:33"))
        assertEquals("Game console · Nintendo", r("00:09:BF:44:55:66"))
        assertEquals("Espressif", v("24:6F:28:77:88:99"))
        assertEquals("Xiaomi", v("0C:1D:AF:00:00:01"))
        assertEquals("Router / AP", r("00:0F:B5:de:ad:01")) // Netgear, lower-case input
    }

    @Test
    fun globalMacIsNotFlagged() {
        assertFalse(MacResolver.isLocallyAdministered("A4:83:E7:00:00:05"))
    }

    @Test
    fun unknownOuiFallsThrough() {
        val d = MacResolver.resolve(host("00:11:22:33:44:55"))
        assertEquals("", d.vendor)
        assertEquals("Host", d.role)
    }

    @Test
    fun alreadyResolvedFieldsAreNotOverwritten() {
        val given = host("E8:9C:25:00:00:01", vendor = "FirmwareVendor", role = "Router")
        assertEquals(given, MacResolver.resolve(given))
    }
}
