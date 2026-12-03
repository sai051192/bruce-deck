package com.brucewifi.deck.core

import com.brucewifi.protocol.LinkKind
import com.brucewifi.protocol.LinkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Preflight probe on a bare JVM: a real handshake passes, a dead link fails + is labelled. */
@OptIn(ExperimentalCoroutinesApi::class)
class PreflightTest {

    @Test
    fun passesWhenHandshakeAnswers() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(backgroundScope, MutableStateFlow(LinkState.Disconnected), LinkKind.USB, tickMs = 0)
        val r = probeLink(LinkKind.USB, t, backgroundScope)
        assertEquals(CheckStatus.PASS, r.status)
        assertTrue(r.summary.contains("handshake OK"), "summary was '${r.summary}'")
    }

    @Test
    fun failsAndLabelsTheStepWhenLinkWontOpen() = runTest(UnconfinedTestDispatcher()) {
        val r = probeLink(LinkKind.USB, DeadLink("no USB serial device"), backgroundScope, openTimeoutMs = 500)
        assertEquals(CheckStatus.FAIL, r.status)
        assertEquals(0, r.failIndex) // "USB device present"
        assertTrue(r.detail.contains("no USB serial device"))
    }

    @Test
    fun bleNotFoundSurfacesTheToggleHint() = runTest(UnconfinedTestDispatcher()) {
        // Opens nothing, never comes Up → silent timeout → BLE "not found" guidance.
        val r = probeLink(LinkKind.BLE, SilentLink(), backgroundScope, openTimeoutMs = 500)
        assertEquals(CheckStatus.FAIL, r.status)
        assertTrue(r.summary.contains("Toggle BLE API"), "summary was '${r.summary}'")
    }

    /** Throws on connect, like a transport whose device/permission check fails. */
    private class DeadLink(val why: String) : Transport {
        override val lines: Flow<String> = emptyFlow()
        override val state: StateFlow<LinkState> = MutableStateFlow(LinkState.Disconnected)
        override suspend fun send(line: String) {}
        override suspend fun connect() { error(why) }
        override fun close() {}
    }

    /** Connects without error but never reaches Up (e.g. BLE scan finds nothing). */
    private class SilentLink : Transport {
        override val lines: Flow<String> = emptyFlow()
        override val state: StateFlow<LinkState> = MutableStateFlow(LinkState.Connecting(LinkKind.BLE))
        override suspend fun send(line: String) {}
        override suspend fun connect() {}
        override fun close() {}
    }
}
