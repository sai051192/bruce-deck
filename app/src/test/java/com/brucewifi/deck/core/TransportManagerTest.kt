package com.brucewifi.deck.core

import com.brucewifi.protocol.Info
import com.brucewifi.protocol.LinkKind
import com.brucewifi.protocol.LinkState
import com.brucewifi.protocol.Ok
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The link-lost debounce (field-test #2): a single transient transport glitch must
 * NOT flip the manager to [LinkState.Lost] (which halts attacks + fails commands);
 * only a loss that outlasts the grace window with no recovering I/O commits Lost.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TransportManagerTest {

    private fun fake(scope: kotlinx.coroutines.CoroutineScope, link: MutableStateFlow<LinkState>) =
        FakeTransport(scope, link, LinkKind.USB, tickMs = 0)

    @Test
    fun transientBlipDoesNotCommitLost() = runTest(UnconfinedTestDispatcher()) {
        val link = MutableStateFlow<LinkState>(LinkState.Disconnected)
        val mgr = TransportManager(backgroundScope, graceMs = 1500)
        val seen = mutableListOf<LinkState>()
        backgroundScope.launch { mgr.state.collect { seen.add(it) } }
        mgr.connect(fake(backgroundScope, link)); advanceUntilIdle()
        assertTrue(mgr.state.value is LinkState.Up)

        link.value = LinkState.Lost          // a glitch
        advanceTimeBy(1000)                  // still inside the grace window
        assertTrue(mgr.state.value is LinkState.Up)
        link.value = LinkState.Up(LinkKind.USB) // link recovers before the window ends
        advanceTimeBy(2000); advanceUntilIdle()

        assertTrue(mgr.state.value is LinkState.Up)
        assertTrue(seen.none { it is LinkState.Lost }) // never surfaced Lost to subscribers
    }

    @Test
    fun sustainedLossCommitsAfterGrace() = runTest(UnconfinedTestDispatcher()) {
        val link = MutableStateFlow<LinkState>(LinkState.Disconnected)
        val mgr = TransportManager(backgroundScope, graceMs = 1500)
        mgr.connect(fake(backgroundScope, link)); advanceUntilIdle()

        link.value = LinkState.Lost
        advanceTimeBy(1000); assertTrue(mgr.state.value is LinkState.Up) // not yet
        advanceTimeBy(600); advanceUntilIdle()
        assertEquals(LinkState.Lost, mgr.state.value) // window elapsed, real Lost lands
    }

    @Test
    fun incomingReplyDuringGraceKeepsLinkUp() = runTest(UnconfinedTestDispatcher()) {
        val link = MutableStateFlow<LinkState>(LinkState.Disconnected)
        val mgr = TransportManager(backgroundScope, graceMs = 1500)
        mgr.connect(fake(backgroundScope, link)); advanceUntilIdle()

        link.value = LinkState.Lost               // glitch
        advanceTimeBy(500)
        val r = mgr.request(Info)                 // a reply arrives → I/O is flowing
        advanceUntilIdle()
        assertTrue(r is Ok)                        // command not failed by the blip
        advanceTimeBy(2000); advanceUntilIdle()
        assertTrue(mgr.state.value is LinkState.Up) // line cancelled the pending Lost
    }
}
