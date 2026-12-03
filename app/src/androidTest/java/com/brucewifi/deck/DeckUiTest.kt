package com.brucewifi.deck

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.brucewifi.deck.ui.DeckApp
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented Compose tests — authored here; run on a device/emulator (the JVM
 * suite in src/test covers the logic). They exercise the P3/P7 checks: the app
 * launches, tabs switch, and the runner's compatibility reasons reach the UI.
 */
@RunWith(AndroidJUnit4::class)
class DeckUiTest {

    companion object {
        /** Pre-grant the BLE runtime permissions BEFORE the activity launches.
         *  MainActivity.onCreate() requests them before setContent{}, so on a fresh
         *  install the system permission dialog covers the app and the Compose tree
         *  is never found ("No compose hierarchies"). @BeforeClass runs before the
         *  @Rule launches the activity; a @Before would be too late. */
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

    @Test fun connectOverlayThenHomeRenders() {
        rule.onNodeWithText("BRUCE DECK").assertIsDisplayed()
        rule.onNodeWithText("▸ DEMO").performClick()
        rule.onNodeWithText("DEVICE STATUS").assertIsDisplayed()
    }

    @Test fun tabsSwitchToAttacks() {
        rule.onNodeWithText("▸ DEMO").performClick()
        // Switch via the always-visible bottom-nav tab (contentDescription "attacks"),
        // not the home "ATTACKS" tile (below the fold in a scroll container → the tap
        // coordinate is off-screen and injection fails).
        rule.onNodeWithContentDescription("attacks").performClick()
        rule.onNodeWithText("PARALLEL · RADIO-AWARE").assertIsDisplayed()
    }

    @Test fun exclusiveAttackBlocksOthersWithReason() {
        rule.onNodeWithText("▸ DEMO").performClick()
        rule.onNodeWithContentDescription("attacks").performClick()
        // Arm an EXCL feature, then a second tile must show it needs the radio alone.
        rule.onNodeWithText("Beacon Spam").performClick()
        rule.onNodeWithText("▶ ARM").performClick()
        rule.onNodeWithText("ARM").performClick() // confirm the offensive-attack dialog
        rule.onNodeWithText("‹ BACK").performClick()
        rule.onNodeWithText("Karma").performClick()
        rule.onNodeWithText("✕ BLOCKED").assertIsDisplayed()
    }
}
