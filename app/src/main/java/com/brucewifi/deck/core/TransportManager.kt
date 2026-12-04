package com.brucewifi.deck.core

import com.brucewifi.protocol.Err
import com.brucewifi.protocol.Evt
import com.brucewifi.protocol.LinkState
import com.brucewifi.protocol.Ok
import com.brucewifi.protocol.ProtocolCodec
import com.brucewifi.protocol.Request
import com.brucewifi.protocol.Response
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Owns the active [Transport], exposes one line-classified stream, and enforces
 * request/response discipline (BUILD_PLAN §5): commands are serialized (one in
 * flight) with a timeout → `ERR timeout`; `EVT` lines are routed to [events] for
 * the running attacks/subscribers. Secrets in OK/ERR payloads are never logged.
 */
class TransportManager(
    private val scope: CoroutineScope,
    /** Grace window before a transport `Lost` is committed (see [scheduleLost]). */
    private val graceMs: Long = 1500,
) {

    private var transport: Transport? = null
    private var lineJob: Job? = null
    private var stateJob: Job? = null
    private var lostJob: Job? = null

    private val _state = MutableStateFlow<LinkState>(LinkState.Disconnected)
    val state: StateFlow<LinkState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<Evt>(extraBufferCapacity = 256)
    val events: SharedFlow<Evt> = _events

    private val mutex = Mutex()
    private var pending: CompletableDeferred<Response>? = null

    /** Swap in a transport and connect it (closing any previous). */
    suspend fun connect(t: Transport) {
        attach(t)
        t.connect()
    }

    private fun attach(t: Transport) {
        detach()
        transport = t
        lineJob = scope.launch { t.lines.collect(::onLine) }
        stateJob = scope.launch {
            // A transport `Lost` is debounced; every other state commits at once.
            t.state.collect { s -> if (s is LinkState.Lost) scheduleLost() else { cancelLost(); commit(s) } }
        }
    }

    /** Debounce a transport `Lost`: one transient glitch shouldn't flip the app
     *  offline (and halt running attacks). Commit `Lost` only if it outlasts
     *  [graceMs] with no recovering I/O — a returning state or an inbound line
     *  ([onLine]) cancels it. A real disconnect still lands after the window. */
    private fun scheduleLost() {
        if (lostJob?.isActive == true) return
        lostJob = scope.launch { delay(graceMs); commit(LinkState.Lost) }
    }

    private fun cancelLost() { lostJob?.cancel(); lostJob = null }

    private fun commit(s: LinkState) {
        _state.value = s
        // A dropped link must fail the in-flight command, not hang it.
        if (s is LinkState.Lost || s is LinkState.Disconnected) { pending?.complete(Err("link lost")); pending = null }
    }

    private fun detach() {
        lineJob?.cancel(); stateJob?.cancel(); cancelLost()
        lineJob = null; stateJob = null
        pending?.complete(Err("link closed")); pending = null
    }

    fun close() {
        transport?.close()
        detach()
        transport = null
        _state.value = LinkState.Disconnected
    }

    /**
     * Send [req] and await its `OK`/`ERR` reply, or `ERR timeout` after
     * [timeoutMs]. Interleaved `EVT`/debug lines don't satisfy a request.
     */
    suspend fun request(req: Request, timeoutMs: Long = 3000): Response {
        val t = transport ?: return Err("no link")
        return mutex.withLock {
            val d = CompletableDeferred<Response>()
            pending = d
            t.send(req.encode())
            (withTimeoutOrNull(timeoutMs) { d.await() } ?: Err("timeout")).also {
                pending = null
            }
        }
    }

    private fun onLine(raw: String) {
        cancelLost() // an inbound line means I/O is flowing — any pending Lost was a glitch
        val line = raw.trim()
        when {
            line == "OK" || line.startsWith("OK ") || line == "ERR" || line.startsWith("ERR ") -> {
                val resp = ProtocolCodec.decode(line)
                pending?.let { it.complete(resp); pending = null }
            }
            line.startsWith("EVT ") -> {
                (ProtocolCodec.decode(line) as? Evt)?.let { _events.tryEmit(it) }
            }
            // Anything else is firmware debug output sharing the stream — ignore.
        }
    }

    /** Typed convenience: run [req], returning the [Ok] payload or null on error. */
    suspend fun ok(req: Request, timeoutMs: Long = 3000): Ok? =
        request(req, timeoutMs) as? Ok
}
