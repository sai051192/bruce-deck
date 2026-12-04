package com.brucewifi.deck.core

import com.brucewifi.protocol.ActivityEvent
import com.brucewifi.protocol.Catalog
import com.brucewifi.protocol.Credential
import com.brucewifi.protocol.Evt
import com.brucewifi.protocol.Handshake
import com.brucewifi.protocol.LinkKind
import com.brucewifi.protocol.LinkState
import com.brucewifi.protocol.Network
import com.brucewifi.protocol.Ok
import com.brucewifi.protocol.Response
import com.brucewifi.protocol.Scan
import com.brucewifi.protocol.ScanHosts
import com.brucewifi.protocol.SdFile
import com.brucewifi.protocol.Start
import com.brucewifi.protocol.Stop
import com.brucewifi.protocol.StopFeature
import com.brucewifi.protocol.Storage
import com.brucewifi.protocol.apInfo
import com.brucewifi.protocol.content
import com.brucewifi.protocol.counter
import com.brucewifi.protocol.creds
import com.brucewifi.protocol.errorText
import com.brucewifi.protocol.files
import com.brucewifi.protocol.hosts
import com.brucewifi.protocol.info
import com.brucewifi.protocol.mac
import com.brucewifi.protocol.networks
import com.brucewifi.protocol.Err
import com.brucewifi.protocol.Info
import com.brucewifi.protocol.Connect
import com.brucewifi.protocol.Disconnect
import com.brucewifi.protocol.MacResolver
import com.brucewifi.protocol.Saved
import com.brucewifi.protocol.saved
import com.brucewifi.protocol.AttackRun
import com.brucewifi.protocol.RunState
import com.brucewifi.protocol.Vault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * The app's single state holder (BUILD_PLAN §6/§7): it owns the [DeckState]
 * `StateFlow`, drives the [TransportManager], and folds inbound `EVT` lines into
 * the runner counters + Results. Pure Kotlin (no Android) so the whole thing is
 * unit-tested on the JVM against [FakeTransport]; the Android `DeckViewModel` is a
 * thin wrapper. UI actions are fire-and-forget (`launch`), reads are the flow.
 */
class DeckStore(
    private val scope: CoroutineScope,
    val manager: TransportManager = TransportManager(scope),
    private val now: () -> String = { LocalTime.now().format(HMS) },
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val loadVault: () -> Vault = { Vault() },
    private val saveVault: (Vault) -> Unit = {},
) {
    private val _state = MutableStateFlow(DeckState(vault = loadVault()))
    val state: StateFlow<DeckState> = _state.asStateFlow()

    /** Fold a change into the persistent vault and write it through. */
    private fun updateVault(edit: (Vault) -> Vault) {
        val next = edit(_state.value.vault)
        _state.update { it.copy(vault = next) }
        saveVault(next)
    }

    private var transport: Transport? = null
    private val captured = mutableSetOf<String>() // features that already yielded a capture this run
    // Each running capture attack's resolved target network (ssid to bssid). Evil-portal /
    // sniffer / handshake run without joining as a station, so captures must key off this,
    // not _state.station, to land in the right dossier.
    private val captureTargets = mutableMapOf<String, Pair<String, String>>()

    init {
        // Mirror link state; a Lost link halts every running attack (§9).
        scope.launch {
            manager.state.collect { link ->
                val running = _state.value.runner.running
                val halted = if (link is LinkState.Lost) running.size else 0
                _state.update { s ->
                    s.copy(link = link, runner = if (link is LinkState.Lost) s.runner.stopAll() else s.runner)
                }
                if (link is LinkState.Lost) {
                    captureTargets.clear()
                    updateVault { it.closeAllOpen(clock(), running.mapValues { (_, r) -> r.sent }, RunState.Halted) }
                    logActivity("system", "link lost" + if (halted > 0) " — $halted attack(s) halted" else "")
                }
            }
        }
        // Fold EVT counters + captures into state.
        scope.launch { manager.events.collect(::onEvent) }
    }

    // --- connection ------------------------------------------------------

    /** Connect over [t] (real USB/BLE or [FakeTransport] for demo), then prime. */
    fun connect(t: Transport, demo: Boolean = false) = scope.launch {
        transport = t
        _state.update { it.copy(demo = demo) }
        manager.connect(t)
        // Sequential, not concurrent: these each send a command and await its reply.
        // Fired concurrently they race for the manager's mutex in arbitrary order, and
        // because the firmware delays replies right after connect, a reply could land
        // between requests (no pending) and be dropped — which made `wifi saved` time
        // out, so isKnown() was always false and the "use saved password" dialog never
        // showed. Joining each keeps one request in flight at a time.
        refreshInfo().join()
        refreshSaved().join()
        scanNetworks().join()
        logActivity("system", "session started")
    }

    /** Pull the firmware's saved-SSID list so the UI can offer one-tap reconnect.
     *  Retries: the preflight and connect paths each open the USB device, so during
     *  the connect storm a stray preflight reply can desync the manager and this one
     *  fast reply gets dropped. A retry once the line is quiet lands cleanly. */
    fun refreshSaved() = scope.launch {
        repeat(4) {
            if ((manager.request(Saved, timeoutMs = 4000) as? Ok)?.saved()?.let { ss ->
                    _state.update { it.copy(saved = ss) }; true
                } == true) return@launch
            delay(700)
        }
    }

    fun reconnect() = scope.launch {
        transport?.let { manager.connect(it); refreshInfo() }
    }

    fun disconnect() { manager.close(); transport = null }

    // --- networks / station ---------------------------------------------

    fun scanNetworks() = scope.launch {
        _state.update { it.copy(scanningNets = true) }
        // Firmware's blocking WiFi.scanNetworks() runs several seconds before replying
        // (longer over BLE's chunked NUS pipe) — the default 3s request timeout fires
        // first and yields 0 networks, so give the scan real headroom (cf. ScanHosts).
        val nets = (manager.request(Scan(), timeoutMs = 10000) as? Ok)?.networks() ?: emptyList()
        _state.update { it.copy(networks = nets, scanningNets = false) }
        if (nets.isNotEmpty()) updateVault { it.mergeScan(nets, clock()) }
    }

    fun refreshInfo() = scope.launch {
        (manager.request(Info) as? Ok)?.let { ok -> _state.update { it.copy(station = ok.info()) } }
    }

    /** Join [ssid]. An empty [pwd] reconnects a saved network: the firmware supplies its
     *  stored credential (so a password the app never holds is never sent over the wire). */
    fun connectNetwork(ssid: String, pwd: String) = scope.launch {
        _state.update { it.copy(connecting = ssid) }
        // Firmware's `wifi connect` blocks on association for up to ~10s (20×500ms)
        // before replying OK <station> — the default 3s timeout fires first and the
        // join looks failed though the Bruce connected. Give it past that ceiling.
        val r = manager.request(Connect(ssid, pwd), timeoutMs = 12000)
        if (r is Ok) {
            val st = r.info()
            _state.update { it.copy(station = st, connecting = null) }
            if (pwd.isNotBlank()) updateVault { it.setPassword(ssid, st.bssid.orEmpty(), pwd) }
            refreshSaved() // firmware persisted the credential — reflect it in the saved list
            logActivity("system", "connected to $ssid")
        }
        else {
            logActivity("system", "connect failed: $ssid — ${(r as? Err)?.message ?: "no reply"}")
            // A failed join leaves the ESP32 auto-reconnecting on a fixed channel, which
            // starves `wifi scan` (returns 0) until the radio is freed. Reset it so the
            // rest of the app keeps working after a bad password / out-of-range AP.
            manager.request(Disconnect, timeoutMs = 4000)
            _state.update { it.copy(station = null, connecting = null) }
        }
    }

    /** Drop the current WiFi link and free the radio (also the recovery for a wedged
     *  STA that has stopped answering `wifi scan`). */
    fun disconnectNetwork() = scope.launch {
        manager.request(Disconnect, timeoutMs = 4000)
        _state.update { it.copy(station = null) }
        logActivity("system", "wifi disconnected")
        scanNetworks()
    }

    // --- hosts (Targets ▸ Devices) --------------------------------------

    fun scanHosts() = scope.launch {
        if (!_state.value.linkUp) return@launch
        _state.update { it.copy(sweepingHosts = true, hostScanNotice = null) }
        // Firmware ARP-sweeps the whole /24 (≈253 × 20ms requests ≈ 5s, plus reply
        // wait + chunked reply), which overran the old 6s timeout → "timeout", 0 hosts.
        when (val r = manager.request(ScanHosts, timeoutMs = 20000)) {
            is Ok -> {
                // Firmware's ARP sweep returns bare ip/mac (blank vendor) — resolve each
                // MAC's OUI to a vendor + device type here so hosts aren't anonymous.
                val hosts = r.hosts().map { MacResolver.resolve(it) }
                _state.update { it.copy(devices = hosts, devScanned = true, sweepingHosts = false, sweepAt = now()) }
                // Hosts were found on the network the Bruce is currently joined to.
                _state.value.station?.let { st ->
                    val ss = st.ssid
                    if (ss != null && hosts.isNotEmpty())
                        updateVault { it.mergeHosts(ss, st.bssid.orEmpty(), hosts, clock()) }
                }
                logActivity("scan_hosts", "ARP sweep found ${hosts.size} hosts")
            }
            is Err -> {
                // Firmware without `wifi hosts` (§12): explain instead of silently failing.
                val notice = if (unsupported(r.message)) "Host scan needs a firmware update (wifi hosts · §12)" else r.message
                _state.update { it.copy(sweepingHosts = false, hostScanNotice = notice) }
                logActivity("scan_hosts", "host scan unavailable — ${r.message}")
            }
            else -> _state.update { it.copy(sweepingHosts = false) }
        }
    }

    private fun unsupported(msg: String) = msg.contains("unknown", true) || msg.contains("unsupported", true)

    // --- runner ----------------------------------------------------------

    /** Arm [key] if the compatibility matrix + link allow; honors the "next arm
     *  fails" dev toggle, surfacing the failed-command ERROR state (§9). */
    fun arm(key: String, args: List<String> = emptyList()) = scope.launch {
        val s = _state.value
        val ca = s.runner.canAdd(key, s.link)
        if (!ca.ok) return@launch
        val (ssid, bssid) = attackTarget(args)
        if (s.failNext) {
            val msg = "command rejected · device busy (ERR 0x03)"
            _state.update { it.copy(failNext = false, lastArmError = msg) }
            recordFailedAttack(ssid, bssid, key, args, msg)
            logActivity(key, "command failed — device busy")
            return@launch
        }
        when (val r = manager.request(Start(key, args))) {
            is Ok -> {
                captured.remove(key)
                captureTargets[key] = ssid to bssid
                _state.update { it.copy(runner = it.runner.start(key, it.link), lastArmError = null) }
                updateVault { it.addAttack(ssid, bssid, AttackRun(key, args, startedAt = clock(), state = RunState.Running)) }
                logActivity(key, "started")
            }
            is Err -> {
                _state.update { it.copy(lastArmError = r.message) }
                recordFailedAttack(ssid, bssid, key, args, r.message)
                logActivity(key, "command failed — ${r.message}")
            }
            else -> {}
        }
    }

    private fun recordFailedAttack(ssid: String, bssid: String, key: String, args: List<String>, error: String) =
        updateVault { it.addAttack(ssid, bssid, AttackRun(key, args, startedAt = clock(), stoppedAt = clock(), state = RunState.Failed, error = error)) }

    /** The network an armed attack targets: the AP chosen in its args (a known BSSID),
     *  else the network the Bruce is joined to, else untargeted. */
    private fun attackTarget(args: List<String>): Pair<String, String> {
        val nets = _state.value.networks
        args.firstNotNullOfOrNull { a -> nets.firstOrNull { it.bssid.equals(a, true) } }
            ?.let { return it.ssid to it.bssid }
        _state.value.station?.let { st -> st.ssid?.let { return it to st.bssid.orEmpty() } }
        return "" to ""
    }

    fun stop(key: String) = scope.launch {
        // Block arming while the firmware's bounded (~3s) stop-join is in flight, so the
        // next start can't race the still-exiting task ("ERR already running").
        val peak = _state.value.runner.running[key]?.sent ?: 0
        _state.update { it.copy(runner = it.runner.beginStop(key)) }
        updateVault { it.setRunState(key, RunState.Stopping) }
        // Multi-slot firmware takes `wifi stop <feature>`; single-slot firmware (§12
        // not yet landed) only knows bare `wifi stop`, so fall back to it on refusal.
        if (manager.request(StopFeature(key)) is Err) manager.request(Stop)
        captured.remove(key)
        captureTargets.remove(key)
        _state.update { it.copy(runner = it.runner.stop(key)) }
        updateVault { it.closeAttack(key, clock(), peak, RunState.Stopped) }
        logActivity(key, "stopped")
    }

    fun stopAll() = scope.launch {
        val peaks = _state.value.runner.running.mapValues { (_, r) -> r.sent }
        manager.request(Stop)
        captureTargets.clear()
        _state.update { it.copy(runner = it.runner.stopAll()) }
        updateVault { it.closeAllOpen(clock(), peaks, RunState.Stopped) }
    }

    fun clearArmError() = _state.update { it.copy(lastArmError = null) }

    // --- results / activity ---------------------------------------------

    fun clearCredentials() = _state.update { it.copy(credentials = emptyList()) }
    fun deleteHandshake(index: Int) = _state.update {
        it.copy(handshakes = it.handshakes.filterIndexed { i, _ -> i != index })
    }

    /** Crack a handshake against a wordlist → a recovered credential (demo). */
    fun crackHandshake(index: Int, wordlist: String) = scope.launch {
        val hs = _state.value.handshakes.getOrNull(index) ?: return@launch
        val pwd = "Summer2024!"
        addCredential(Credential(hs.ssid, pwd, source = "handshake", time = now()))
        updateVault { it.setPassword(hs.ssid, hs.bssid, pwd) }
        logActivity("handshake", "cracked ${hs.ssid} vs ${wordlist.substringAfterLast('/')}")
    }

    private fun onEvent(evt: Evt) {
        evt.counter()?.let { (feature, sent) ->
            val err = evt.errorText()
            _state.update { it.copy(runner = it.runner.onEvt(feature, sent, err)) }
            if (err != null) logActivity(feature, "failed — $err")
            maybeCapture(feature, sent)
        }
        evt.creds()?.let { c ->
            val cred = c.copy(source = c.source.ifBlank { "evil_portal" }, time = now())
            addCredential(cred)
            // Associate to the cloned network (evil_portal's armed target), else the joined
            // station. AP-mode capture has no station, so the target is what lands it right.
            val tgt = captureTargets["evil_portal"]
            val ss = tgt?.first?.ifBlank { null } ?: _state.value.station?.ssid
            if (ss != null) {
                val bss = tgt?.second?.ifBlank { null } ?: _state.value.station?.bssid.orEmpty()
                updateVault { it.addCredential(ss, bss, cred) }
            }
            logActivity("evil_portal", "captured credential")
        }
    }

    /** Surface a REAL capture (no fabricated data). For `handshake`, EVT `sent` is the
     *  firmware's num_HS, so sent >= 1 means an actual WPA handshake landed on the SD card
     *  (/BrucePCAP) — surface it once per run, pointing the user at the real artifact.
     *  `sniffer` writes a pcap, not a handshake: its progress is the live packet counter
     *  (runner tile) + the pcap on the Files screen, so it fabricates nothing here. */
    private fun maybeCapture(feature: String, sent: Long) {
        if (feature == "handshake" && sent >= 1 && captured.add(feature)) {
            // handshake runs AP-less (promiscuous), so key off the attack's target, not the
            // (usually absent) station — same as the evil_portal credential path above.
            val tgt = captureTargets[feature]
            val st = _state.value.station
            val ap = tgt?.first?.ifBlank { null } ?: st?.ssid ?: "—"
            val bss = tgt?.second?.ifBlank { null } ?: st?.bssid.orEmpty()
            val hs = Handshake(ap, bss, eapol = "captured", size = "on SD ▸ /BrucePCAP", source = "handshake", time = now())
            _state.update { it.copy(handshakes = listOf(hs) + it.handshakes) }
            updateVault { it.addHandshake(ap, bss, hs) }
            logActivity(feature, "WPA handshake captured → SD /BrucePCAP")
        }
    }

    private fun addCredential(c: Credential) = _state.update { it.copy(credentials = listOf(c) + it.credentials) }

    private fun logActivity(feature: String, message: String) = _state.update {
        it.copy(activity = (listOf(ActivityEvent(now(), feature, message)) + it.activity).take(60))
    }

    // --- AP / MAC --------------------------------------------------------

    /** Start a soft AP; [onResult] gets the firmware's reported `(ap, ip)` (null on
     *  error) so the UI can show the real broadcast IP instead of a guessed literal. */
    fun startAp(ssid: String? = null, pwd: String? = null, onResult: (Pair<String, String>?) -> Unit = {}) = scope.launch {
        val info = (manager.request(com.brucewifi.protocol.StartAp(ssid, pwd)) as? Ok)?.apInfo()
        onResult(info)
        logActivity("system", "AP started" + (info?.let { " · ${it.first} @ ${it.second}" } ?: ""))
    }

    fun macRandom() = setMac(com.brucewifi.protocol.Mac.Random)
    fun macDefault() = setMac(com.brucewifi.protocol.Mac.Default)
    private fun setMac(req: com.brucewifi.protocol.Mac) = scope.launch {
        (manager.request(req) as? Ok)?.mac()?.let { m ->
            _state.update { it.copy(station = it.station?.copy(mac = m) ?: it.station) }
            logActivity("system", "MAC set $m")
        }
    }

    // --- preflight failure log ------------------------------------------

    fun logFailure(kind: LinkKind, step: String, message: String) = _state.update {
        it.copy(failures = (listOf(LinkFailure(now(), kind, step, message)) + it.failures).take(50))
    }

    /** Restore persisted failures (called once at startup by the ViewModel). */
    fun setFailures(fs: List<LinkFailure>) = _state.update { it.copy(failures = fs) }

    fun clearFailures() = _state.update { it.copy(failures = emptyList()) }

    /** Plain-text dump for Copy / Save / Share. */
    fun failuresText(): String =
        _state.value.failures.joinToString("\n") { "[${it.time}] ${it.kind} · ${it.step}: ${it.message}" }

    // --- settings -------------------------------------------------------

    fun setTheme(t: ThemeName) = _state.update { it.copy(theme = t) }
    fun setPreferredKind(k: LinkKind) = _state.update { it.copy(preferredKind = k) }
    // failNext drives the arm-failure path; exercised by DeckStoreTest, no shipped UI.
    fun toggleFailNext() = _state.update { it.copy(failNext = !it.failNext) }

    // --- files (fetched on demand, not held in DeckState) ---------------

    suspend fun listFiles(path: String): List<SdFile> =
        (manager.request(Storage.List(path)) as? Ok)?.files() ?: emptyList()

    suspend fun readFile(path: String): String =
        (manager.request(Storage.Read(path)) as? Ok)?.content() ?: ""

    /** Fire-and-forget read for the editor (delivers the body to [onResult]). */
    fun readFileAsync(path: String, onResult: (String) -> Unit) = scope.launch { onResult(readFile(path)) }

    fun writeFile(path: String, content: String) = scope.launch {
        manager.request(Storage.Write(path, content))
        logActivity("system", "saved ${path.substringAfterLast('/')}")
    }

    private companion object {
        val HMS: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    }
}
