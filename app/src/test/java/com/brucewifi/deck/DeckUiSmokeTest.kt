package com.brucewifi.deck

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.brucewifi.deck.ui.DeckApp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the real Compose UI on the JVM via Robolectric — the no-emulator way to
 * prove the app actually composes and navigates (not just compiles). Catches the
 * runtime crashes that static compilation can't (e.g. nested scrollables).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class DeckUiSmokeTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test fun launchesAtConnectThenDemoHomeRenders() {
        rule.onNodeWithText("BRUCE DECK").assertIsDisplayed()
        rule.onNodeWithText("▸ DEMO").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("DEVICE STATUS").assertIsDisplayed()
    }

    @Test fun everyTabComposesWithoutCrashing() {
        rule.onNodeWithText("▸ DEMO").performClick()
        rule.waitForIdle()
        for (tab in listOf("TARGETS", "ATTACKS", "RESULTS", "SETTINGS", "HOME")) {
            rule.onAllNodesWithText(tab).onFirst().performClick()
            rule.waitForIdle()
        }
        // back on Home after the loop
        rule.onNodeWithText("DEVICE STATUS").assertIsDisplayed()
    }

    @Test fun openingAnAttackControlAndItsTargetPickerComposes() {
        rule.onNodeWithText("▸ DEMO").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("ATTACKS").onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Evil Portal").performClick() // opens attack control
        rule.waitForIdle()
        rule.onNodeWithText("WHAT IT DOES").assertExists() // composed (may be below the fold)
        // open the AP target picker by tapping the field chevron (the overlay that
        // must sit outside the screen scroll — the nested-scroll regression guard).
        rule.onAllNodesWithText("▸").onFirst().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("CONFIRM").onFirst().assertExists()
    }

    @Test fun armingAnOffensiveAttackRequiresConfirmation() {
        rule.onNodeWithText("▸ DEMO").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("ATTACKS").onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Beacon Spam").performClick() // offensive feature
        rule.waitForIdle()
        rule.onNodeWithText("▶ ARM").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Arm Beacon Spam?").assertExists() // confirm dialog, not armed yet
        rule.onNodeWithText("ARM").performClick()             // confirm
        rule.waitForIdle()
        rule.onNodeWithText("■ STOP").assertExists()          // now running
    }
}
