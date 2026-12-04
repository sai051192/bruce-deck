package com.brucewifi.protocol

/**
 * Resolves a host's MAC to a vendor and a best-guess device type, in the app — the
 * firmware's ARP sweep returns bare `ip`/`mac` with a blank vendor (`wifi hosts`,
 * scanOnly path), so without this every real host shows as an anonymous MAC.
 *
 * Pure/Android-free (like [Vault]) so it unit-tests on a bare JDK. Only *blank*
 * fields are filled, so richer data (a demo fixture, or a future firmware that
 * resolves its own vendor) is never clobbered.
 *
 * shortcut: a curated OUI table of common consumer/network vendors (~200 prefixes
 * across ~30 brands), not the full IEEE registry (~36k prefixes, too big to embed).
 * Covers the devices seen on home/office nets; a rarer vendor's OUI still falls
 * through to "" / "Host". Bundle an OUI asset if exhaustive coverage is ever needed.
 */
object MacResolver {

    /** Fill blank [Device.vendor]/[Device.role] from the MAC's OUI; others untouched. */
    fun resolve(d: Device): Device {
        if (d.vendor.isNotBlank() && d.role.isNotBlank()) return d
        val vendor = d.vendor.ifBlank { vendorOf(d.mac) }
        val role = d.role.ifBlank { roleOf(vendor, d.mac) }
        return d.copy(vendor = vendor, role = role)
    }

    /** Vendor for a MAC, or "" if its OUI isn't in the curated table / is randomized. */
    fun vendorOf(mac: String): String {
        if (isLocallyAdministered(mac)) return "" // randomized/private MAC — no real vendor
        return OUI[oui(mac)].orEmpty()
    }

    /** The locally-administered bit (second-least-significant of the first octet) marks a
     *  randomized/private MAC, as phones use for Wi-Fi privacy — its OUI means nothing. */
    fun isLocallyAdministered(mac: String): Boolean {
        val first = mac.take(2).toIntOrNull(16) ?: return false
        return (first and 0b10) != 0
    }

    private fun oui(mac: String): String =
        mac.filter { it != ':' && it != '-' }.take(6).uppercase()

    private fun roleOf(vendor: String, mac: String): String = when {
        isLocallyAdministered(mac) -> "Randomized MAC (privacy)"
        else -> VENDOR_ROLE[vendor] ?: if (vendor.isBlank()) "Host" else "Device · $vendor"
    }

    // OUI (first 3 octets, no separators, upper-case) -> vendor. A curated set of the
    // most common prefixes per vendor; deliberately partial (see the shortcut note above).
    private val OUI: Map<String, String> = buildMap {
        listOf("A483E7", "F0766F", "3C0754", "AC87A3", "88665A", "D0817A", "F86214", "000A95",
            "001EC2", "002500", "28CFE9", "34C059", "3C15C2", "68ABBC", "7CD1C3", "843835",
            "A860B6", "D49A20", "DC2B2A", "F40F24", "8863DF", "F0B479", "9C207B", "AC1F74").forEach { put(it, "Apple") }
        listOf("B8BBAF", "5CF5DA", "8CF5A3", "E8508B", "FC0012", "1C62B8", "0015B9", "0016DB",
            "001A8A", "08373D", "94350A", "C819F7", "E8039A", "5001BB", "34AA8B").forEach { put(it, "Samsung") }
        listOf("3C286D", "F4F5E8", "DAA119", "F88FCA", "A4778B", "1CF29A", "3C5AB4", "94EB2C",
            "A47733", "F8CFC5").forEach { put(it, "Google") }
        listOf("6854FD", "FCA667", "44650D", "34D270", "AC63BE", "F0272D", "68DBF5", "50DCE7",
            "A002DC", "EC0BAE", "40B4CD").forEach { put(it, "Amazon") }
        listOf("DCA632", "B827EB", "E45F01", "28CDC1", "D83ADD", "2CCF67").forEach { put(it, "Raspberry Pi") }
        listOf("3C22FB", "001B21", "A0C589", "7CB27D", "8086F2", "001320", "3CA9F4", "5CE0C5",
            "94659C", "A0A8CD", "E4B318").forEach { put(it, "Intel") }
        listOf("240AC4", "A020A6", "3C6105", "7C9EBD", "D8BFC0", "ECFABC", "246F28", "30AEA4",
            "3C71BF", "84F3EB", "A4CF12", "C44F33", "D8A01D").forEach { put(it, "Espressif") }
        listOf("E89C25", "50C7BF", "A42BB0", "6466B3", "003192", "1C3BF3", "5C628B", "60A4B7",
            "AC84C6", "C006C3", "F4F26D").forEach { put(it, "TP-Link") }
        listOf("A040A0", "20E52A", "9C3DCF", "3894ED", "000FB5", "0026F2", "2CB05D", "44A56E",
            "9CD36D", "C03F0E").forEach { put(it, "Netgear") }
        listOf("FCECDA", "245A4C", "B4FBE4", "788A20", "74ACB9", "002722", "0418D6", "44D9E7",
            "687251", "802AA8", "E063DA", "F09FC2").forEach { put(it, "Ubiquiti") }
        listOf("286C07", "640980", "98FAE3", "F0B429", "A091A2", "0C1DAF", "185936", "28E31F",
            "503EAA", "64B473", "7C1DD9", "F8A45F").forEach { put(it, "Xiaomi") }
        listOf("00259E", "48435A", "5CAADF", "ACE215", "D4612E", "002568", "04BD88", "10474B",
            "283152", "5CB395", "781DBA", "E0247F").forEach { put(it, "Huawei") }
        listOf("B09575", "F0B4D2", "C8D083", "1CBDB9", "CCB255", "340804").forEach { put(it, "D-Link") }
        listOf("2C56DC", "AC9E17", "50465D", "04D4C4", "1C872C", "382C4A", "D017C2").forEach { put(it, "ASUS") }
        listOf("5C4CA9", "001D7E", "4C5E0C", "6C3B6B", "D4CA6D", "E48D8C").forEach { put(it, "MikroTik") }
        listOf("00000C", "000142", "001121", "E0553D", "88154C", "0C8DDB").forEach { put(it, "Cisco") }
        listOf("0017FA", "002447", "281878", "3C8375", "7CED8D", "C83F26").forEach { put(it, "Microsoft") }
        listOf("00E091", "001E75", "0021FB", "10683F", "3CBDD8", "6CD68A", "88C9D0", "A816B2").forEach { put(it, "LG") }
        listOf("000AD9", "001315", "0019C5", "0024BE", "30F9ED", "FCF152", "8400D2").forEach { put(it, "Sony") }
        listOf("0009BF", "001656", "0017AB", "0019FD", "182A7B", "342FBD", "7CBB8A", "E84ECE").forEach { put(it, "Nintendo") }
        listOf("B0A737", "B83E59", "CC6DA0", "DC3A5E", "8808B9", "AC3A7A").forEach { put(it, "Roku") }
        listOf("001150", "08863B", "149182", "944452", "B4750E", "EC1A59").forEach { put(it, "Belkin") }
        listOf("00E04C", "0C4B54", "107B44", "52E5DB").forEach { put(it, "Realtek") }
        listOf("B8278E", "000E58", "54227F", "348575", "5CAAFD", "94CE2C").forEach { put(it, "Sonos") }
        listOf("001788", "ECB5FA", "7CA7B0").forEach { put(it, "Philips Hue") }
        listOf("B4E62D", "18FE34", "2462AB", "68C63A", "D4A651").forEach { put(it, "Tuya / smart-plug") }
    }

    private val VENDOR_ROLE: Map<String, String> = mapOf(
        "Apple" to "Apple device",
        "Samsung" to "Phone · Samsung",
        "Xiaomi" to "Phone · Xiaomi",
        "Huawei" to "Phone · Huawei",
        "LG" to "Phone / TV · LG",
        "Google" to "IoT · Google / Nest",
        "Amazon" to "IoT · Amazon",
        "Roku" to "IoT · Streaming",
        "Sony" to "Entertainment · Sony",
        "Nintendo" to "Game console · Nintendo",
        "Sonos" to "IoT · Speaker",
        "Philips Hue" to "IoT · Lighting",
        "Tuya / smart-plug" to "IoT · Smart plug",
        "Espressif" to "IoT · ESP32",
        "Raspberry Pi" to "Server · SBC",
        "Intel" to "Computer",
        "Microsoft" to "Computer · Microsoft",
        "Realtek" to "Computer / NIC",
        "TP-Link" to "Router / AP",
        "Netgear" to "Router / AP",
        "Ubiquiti" to "Router / AP",
        "D-Link" to "Router / AP",
        "ASUS" to "Router / AP",
        "MikroTik" to "Router / AP",
        "Cisco" to "Router / AP",
        "Belkin" to "Router / AP",
    )
}
