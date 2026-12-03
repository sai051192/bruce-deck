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
 * shortcut: a curated OUI subset of common consumer vendors, not the full IEEE
 * registry (~36k prefixes, too big to embed). Unknown OUIs fall through to "" /
 * "Host". Swap in a bundled OUI asset if full coverage is ever needed.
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
        isLocallyAdministered(mac) -> "Device · randomized MAC"
        else -> VENDOR_ROLE[vendor] ?: if (vendor.isBlank()) "Host" else "Device · $vendor"
    }

    // OUI (first 3 octets, no separators, upper-case) -> vendor. A handful of the most
    // common prefixes per vendor; deliberately partial (see the shortcut note above).
    private val OUI: Map<String, String> = buildMap {
        listOf("A483E7", "F0766F", "3C0754", "AC87A3", "88665A", "D0817A", "F86214").forEach { put(it, "Apple") }
        listOf("B8BBAF", "5CF5DA", "8CF5A3", "E8508B", "FC0012", "1C62B8").forEach { put(it, "Samsung") }
        listOf("3C286D", "F4F5E8", "DAA119", "F88FCA", "A4778B").forEach { put(it, "Google") }
        listOf("6854FD", "FCA667", "44650D", "34D270", "AC63BE").forEach { put(it, "Amazon") }
        listOf("DCA632", "B827EB", "E45F01", "28CDC1").forEach { put(it, "Raspberry Pi") }
        listOf("3C22FB", "001B21", "A0C589", "7CB27D", "8086F2").forEach { put(it, "Intel") }
        listOf("240AC4", "A020A6", "3C6105", "7C9EBD", "D8BFC0", "ECFABC").forEach { put(it, "Espressif") }
        listOf("E89C25", "50C7BF", "A42BB0", "6466B3", "003192", "1C3BF3").forEach { put(it, "TP-Link") }
        listOf("A040A0", "20E52A", "9C3DCF", "3894ED").forEach { put(it, "Netgear") }
        listOf("FCECDA", "245A4C", "B4FBE4", "788A20", "74ACB9").forEach { put(it, "Ubiquiti") }
        listOf("286C07", "640980", "98FAE3", "F0B429", "A091A2").forEach { put(it, "Xiaomi") }
        listOf("00259E", "48435A", "5CAADF", "ACE215", "D4612E").forEach { put(it, "Huawei") }
        listOf("B09575", "F0B4D2", "C8D083").forEach { put(it, "D-Link") }
        listOf("2C56DC", "AC9E17", "50465D", "04D4C4").forEach { put(it, "ASUS") }
        listOf("5C4CA9", "001D7E").forEach { put(it, "MikroTik") }
        listOf("B8278E", "000E58", "54227F", "348575").forEach { put(it, "Sonos") }
        listOf("001788", "ECB5FA").forEach { put(it, "Philips Hue") }
        listOf("B4E62D", "18FE34").forEach { put(it, "Tuya / smart-plug") }
    }

    private val VENDOR_ROLE: Map<String, String> = mapOf(
        "Apple" to "Apple device",
        "Samsung" to "Phone · Samsung",
        "Xiaomi" to "Phone · Xiaomi",
        "Huawei" to "Phone · Huawei",
        "Google" to "IoT · Google",
        "Amazon" to "IoT · Amazon",
        "Sonos" to "IoT · Speaker",
        "Philips Hue" to "IoT · Lighting",
        "Tuya / smart-plug" to "IoT · Smart plug",
        "Espressif" to "IoT · ESP32",
        "Raspberry Pi" to "Server · SBC",
        "Intel" to "Computer",
        "TP-Link" to "Router / AP",
        "Netgear" to "Router / AP",
        "Ubiquiti" to "Router / AP",
        "D-Link" to "Router / AP",
        "ASUS" to "Router / AP",
        "MikroTik" to "Router / AP",
    )
}
