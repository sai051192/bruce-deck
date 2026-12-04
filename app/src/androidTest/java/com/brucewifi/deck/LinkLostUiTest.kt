package com.brucewifi.deck

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.brucewifi.deck.core.FakeTransport
import com.brucewifi.deck.ui.DeckApp
import com.brucewifi.protocol.LinkKind
import com.brucewifi.protocol.LinkState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented test for the link-lost debounce banner (#2), on a real device.
 *
 * Unlike the ▸ DEMO path used by [DeckUiTest]/[ChangedUiTest] — which exposes no handle
 * to the in-process transport — this builds a [DeckViewModel] and connects a
 * [FakeTransport] whose [LinkState] flow the test holds, so it can inject a transient
 * `Lost` + recovery (a glitch) and a sustained `Lost`. The debounce *timing* itself is
 * covered deterministically (virtual time) by `TransportManagerTest`; here we assert the
 * on-device UI wiring: a glitch never surfaces the banner, a committed loss does.
 */
@RunWith(AndroidJUnit4::class)
class LinkLostUiTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val banner = "⚠ LINK LOST · Bruce disconnected"

    @Test fun linkLostBannerIsDebounced() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val linkFlow = MutableStateFlow<LinkState>(LinkState.Disconnected)
        val vm = rule.runOnUiThread<DeckViewModel> {
            DeckViewModel(app).also { v ->
                // Inject a transport we control; connect() drives it Connecting → Up.
                v.store.connect(FakeTransport(v.viewModelScope, state = linkFlow), demo = true)
                v.go(Route.Home)
            }
        }
        rule.setContent { DeckApp(vm) }
        rule.waitForIdle()

        // Connected (Up): no banner.
        rule.onAllNodesWithText(banner).assertCountEquals(0)

        // Brief blip — Lost immediately followed by recovery. The grace window swallows it,
        // so the banner must never appear even after the window would have elapsed.
        rule.runOnUiThread { linkFlow.value = LinkState.Lost }
        rule.waitForIdle() // let the manager observe Lost and schedule the debounced commit
        rule.runOnUiThread { linkFlow.value = LinkState.Up(LinkKind.USB) }
        rule.waitForIdle()
        val past = System.currentTimeMillis() + 2_000 // outlast the 1500ms grace
        rule.waitUntil(4_000) { System.currentTimeMillis() >= past }
        rule.onAllNodesWithText(banner).assertCountEquals(0)

        // Sustained loss: once the grace window elapses, the committed Lost raises the banner.
        rule.runOnUiThread { linkFlow.value = LinkState.Lost }
        rule.waitUntil(5_000) { rule.onAllNodesWithText(banner).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(banner).assertExists()
    }
}
