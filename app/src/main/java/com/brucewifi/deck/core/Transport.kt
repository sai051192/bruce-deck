package com.brucewifi.deck.core

import com.brucewifi.protocol.LinkState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * A newline-framed bidirectional link to the Bruce, swappable at runtime exactly
 * as the firmware swaps its `serialDevice` pointer (BUILD_PLAN §5). Two real
 * implementations (USB-OTG serial, BLE NUS) plus an in-process [FakeTransport]
 * that speaks the same protocol for JVM tests.
 */
interface Transport {
    /** Inbound lines, already split on '\n' (no trailing newline). */
    val lines: Flow<String>

    /** The link lifecycle for this transport. */
    val state: StateFlow<LinkState>

    /** Send one command; the implementation appends '\n'. */
    suspend fun send(line: String)

    /** Open the link (suspends until Up or throws). */
    suspend fun connect()

    /** Tear the link down; idempotent. */
    fun close()
}
