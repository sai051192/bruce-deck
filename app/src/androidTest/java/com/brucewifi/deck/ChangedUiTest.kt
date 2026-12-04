package com.brucewifi.deck

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented Compose tests for two of the three screens that changed on master —
 * editable AP (#5) and the MAC vendor/randomized labels (#1). They launch the real
 * [MainActivity] and inject the in-process device via the ▸ DEMO link (a [com.brucewifi.deck.core.FakeTransport]),
 * exactly like [DeckUiTest]. The link-lost debounce banner (#2) needs an injectable
 * `Lost` and lives in [LinkLostUiTest].
 */
@RunWith(AndroidJUnit4::class)
class ChangedUiTest {

    companion object {
        /** Pre-grant BLE runtime permissions before the activity launches — see [DeckUiTest]. */
        @JvmStatic
        @BeforeClass
        fun grantBlePermissions() {
            val inst = InstrumentationRegistry.getInstrumentation()
            val pkg = inst.targetContext.packageName
            val perms = if (android.os.Build.VERSION.SDK_INT >= 31)
                listOf("android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT")
            else listOf("android.permission.ACCESS_FINE_LOCATION")
            for (p in perms) runCatching { inst.uiAutomation.grantRuntimePermission(pkg, p) }
        }
    }

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun connectDemo() = rule.onNodeWithText("▸ DEMO").performClick()

    /** #5 — ApScreen: SSID + password are real inputs, validation blocks START AP, and a
     *  valid start renders the typed SSID + the IP from the device reply (not a UI literal). */
    @Test fun apScreenEditsValidateAndShowReply() {
        connectDemo()
        rule.onNodeWithText("AP MODE").performScrollTo().performClick()

        // (a) Two editable text fields (SSID, password) — static Text has no SetText action.
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(2)

        // (b) Empty SSID → inline error blocks START AP.
        rule.onAllNodes(hasSetTextAction())[0].performTextClearance()
        rule.onNodeWithText("⚠ SSID can't be empty").assertIsDisplayed()

        // A 1–7 char password (WPA2 needs 8+) → inline error.
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement("PWNEDAP")
        rule.onAllNodes(hasSetTextAction())[1].performTextReplacement("short")
        rule.onNodeWithText("⚠ Password must be empty (open) or 8+ chars (WPA2)").assertIsDisplayed()

        // 8+ chars clears the error (empty/open would too).
        rule.onAllNodes(hasSetTextAction())[1].performTextReplacement("password8")
        rule.onAllNodesWithText("⚠ Password must be empty (open) or 8+ chars (WPA2)").assertCountEquals(0)

        // (c) Valid START AP → broadcasting panel shows the typed SSID (input + status = 2 nodes)
        //     and the reply IP 172.0.0.1 (from FakeTransport, not a hardcoded UI literal).
        rule.onNodeWithText("▶ START AP").performScrollTo().performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("172.0.0.1").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("172.0.0.1").assertExists()
        rule.onAllNodesWithText("PWNEDAP").assertCountEquals(2)
    }

    /** #1 — Targets ▸ Devices: a host whose MAC is a known OUI resolves to a vendor/role label,
     *  and a locally-administered (randomized) MAC renders the privacy label. Both come from
     *  MacResolver running on the blank-vendor demo hosts. */
    @Test fun hostScanRendersVendorAndRandomizedMacLabels() {
        connectDemo()
        rule.onNodeWithContentDescription("targets").performClick()
        rule.onNodeWithText("DEVICES").performClick()
        rule.onNodeWithText("⊹ SCAN HOSTS").performScrollTo().performClick()
        rule.waitUntil(10_000) {
            rule.onAllNodesWithText("Randomized MAC (privacy)").fetchSemanticsNodes().isNotEmpty()
        }
        // Known Apple OUI (A4:83:E7) → resolved role label.
        rule.onNodeWithText("Apple device").assertExists()
        // Locally-administered MAC (B2:9A:1C) → privacy label.
        rule.onNodeWithText("Randomized MAC (privacy)").assertExists()
    }
}
