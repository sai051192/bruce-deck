package com.brucewifi.deck

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.content.Context
import com.brucewifi.deck.core.AttackSpec
import com.brucewifi.deck.core.CheckStatus
import com.brucewifi.deck.core.DeckStore
import com.brucewifi.deck.core.FakeTransport
import com.brucewifi.deck.core.LinkCheck
import com.brucewifi.deck.core.LinkFailure
import com.brucewifi.deck.core.Selection
import com.brucewifi.deck.core.ThemeName
import com.brucewifi.deck.core.Transport
import com.brucewifi.deck.core.checkSteps
import com.brucewifi.deck.core.probeLink
import com.brucewifi.deck.transport.BleNusTransport
import com.brucewifi.deck.transport.UsbSerialTransport
import com.brucewifi.protocol.LinkKind
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** The app's one screen (bottom tabs + secondary routes under a tab). */
enum class Route(val tab: String?) {
    Connect(null),
    Home("home"), Files("home"), Ap("home"), Mac("home"), Saved("home"),
    NetworkDossier("home"),
    Targets("targets"),
    Attacks("attacks"), AttackControl("attacks"),
    Results("results"), Credentials("results"), Handshakes("results"), Hosts("results"), Activity("results"),
    Settings("settings");
}

/**
 * Thin Android wrapper over [DeckStore]: exposes the state flow unchanged and
 * holds UI-only navigation/selection state (not unit-tested — the store is). One
 * command in flight, EVT-driven counters, link-lost handling all live in the store.
 */
class DeckViewModel(app: Application) : AndroidViewModel(app) {

    private val vaultRepo = com.brucewifi.deck.core.VaultRepository(app)
    val store = DeckStore(
        viewModelScope,
        loadVault = { vaultRepo.load() },
        saveVault = { vaultRepo.save(it) },
    )
    val state get() = store.state

    init { store.setFailures(loadFailures()) }

    var route by mutableStateOf(Route.Connect); private set

    /** The dossier (bssid or ssid key) open on the NetworkDossier screen. */
    var selectedNet by mutableStateOf<String?>(null); private set
    fun openNetwork(key: String) { selectedNet = key; route = Route.NetworkDossier }

    /** Per-kind preflight verdicts shown on the connect screen. */
    var checks by mutableStateOf(mapOf(LinkKind.USB to LinkCheck(), LinkKind.BLE to LinkCheck())); private set
    var curFeature by mutableStateOf<String?>(null); private set
    /** Working target selection for the open attack-control screen. */
    var selection by mutableStateOf<Map<String, Selection>>(emptyMap()); private set

    // Overlays live at the app root (not inside a screen's scroll), so they're
    // driven from here: the open target-picker slot, and the SD file editor.
    var pickerSlot by mutableStateOf<com.brucewifi.deck.core.TargetSlot?>(null); private set
    var editorPath by mutableStateOf<String?>(null); private set
    var editorText by mutableStateOf(""); private set

    fun openPicker(slot: com.brucewifi.deck.core.TargetSlot) { pickerSlot = slot }
    fun closePicker() { pickerSlot = null }

    fun openEditor(path: String) { editorPath = path; store.readFileAsync(path) { editorText = it } }
    fun editEditorText(t: String) { editorText = t }
    fun closeEditor() { editorPath = null }
    fun saveEditor() {
        editorPath?.let { store.writeFile(it, editorText); toast("Saved ${it.substringAfterLast('/')}") }
        editorPath = null
    }

    private val _toasts = Channel<String>(Channel.BUFFERED)
    val toasts = _toasts.receiveAsFlow()
    fun toast(msg: String) { _toasts.trySend(msg) }

    // --- navigation ------------------------------------------------------

    fun go(r: Route) { route = r }

    /** Run both link checks in parallel; log + persist any failure. Auto-run on the connect screen. */
    fun runPreflight() {
        listOf(LinkKind.USB, LinkKind.BLE).forEach { kind ->
            checks = checks + (kind to LinkCheck(CheckStatus.CHECKING, "checking…"))
            viewModelScope.launch {
                val t: Transport = if (kind == LinkKind.USB) UsbSerialTransport(getApplication())
                    else BleNusTransport(getApplication())
                val r = probeLink(kind, t, viewModelScope)
                checks = checks + (kind to r)
                if (r.status == CheckStatus.FAIL) {
                    val step = checkSteps(kind).getOrNull(r.failIndex) ?: "preflight"
                    store.logFailure(kind, step, r.detail)
                    saveFailures()
                }
            }
        }
    }

    fun connect(kind: LinkKind, demo: Boolean) {
        // Don't let the user proceed on a real link that hasn't passed its check.
        if (!demo && checks[kind]?.ok != true) { toast("${kind} link check hasn't passed"); return }
        val t: Transport = when {
            demo -> FakeTransport(viewModelScope, kind = kind)
            kind == LinkKind.USB -> UsbSerialTransport(getApplication())
            else -> BleNusTransport(getApplication())
        }
        store.connect(t, demo = demo)
        route = Route.Home
    }

    fun clearFailures() { store.clearFailures(); saveFailures() }
    fun failuresText(): String = store.failuresText()

    // --- failure-log persistence (survives restarts; '\u0001'-delimited lines) ---

    private fun prefs() = getApplication<Application>()
        .getSharedPreferences("preflight", Context.MODE_PRIVATE)

    private fun loadFailures(): List<LinkFailure> =
        prefs().getString("failures", "").orEmpty().lineSequence().filter { it.isNotBlank() }
            .mapNotNull { line ->
                val p = line.split('\u0001')
                if (p.size == 4) runCatching { LinkFailure(p[0], LinkKind.valueOf(p[1]), p[2], p[3]) }.getOrNull() else null
            }.toList()

    private fun saveFailures() {
        val text = state.value.failures.joinToString("\n") { "${it.time}\u0001${it.kind}\u0001${it.step}\u0001${it.message}" }
        prefs().edit().putString("failures", text).apply()
    }

    // --- attack control --------------------------------------------------

    fun openAttack(key: String) {
        curFeature = key
        val s = store.state.value
        store.clearArmError() // don't carry the previously opened attack's arm error onto this one
        // Fresh defaults for this feature. (A running attack's live view reads the
        // runner, not this form, so there's no per-attack selection to restore —
        // the old code leaked the previously opened attack's selection here.)
        selection = AttackSpec.defaults(key, s.networks, s.devices)
        route = Route.AttackControl
    }

    /** Deep-link from a device card: open an attack pre-targeted at [mac]. */
    fun quickAttack(key: String, mac: String) {
        val s = store.state.value
        val dev = s.devices.firstOrNull { it.mac == mac }
        curFeature = key
        store.clearArmError()
        selection = AttackSpec.defaults(key, s.networks, s.devices).toMutableMap().apply {
            if (dev != null && key == "deauth_target") {
                val ap = s.networks.firstOrNull { it.ssid == dev.ap } ?: s.networks.firstOrNull()
                if (ap != null) put("ap", Selection(networks = listOf(ap)))
                put("clients", Selection(devices = listOf(dev)))
            }
            if (dev != null && key == "netcut") put("hosts", Selection(devices = listOf(dev)))
        }
        route = Route.AttackControl
    }

    fun setSelection(slotId: String, sel: Selection) {
        selection = selection.toMutableMap().apply {
            put(slotId, sel)
            // Changing the AP clears any slot filtered by it (stale clients).
            AttackSpec.slotsFor(curFeature ?: return).forEach { s ->
                if (s.filterByAp == slotId) put(s.id, Selection(all = s.allowAll))
            }
        }
    }

    /** Arm or stop the open attack. */
    fun toggleArm() {
        val key = curFeature ?: return
        val s = store.state.value
        if (key in s.runner) { store.stop(key); return }
        val ca = s.runner.canAdd(key, s.link)
        if (!ca.ok) { toast(ca.why ?: "blocked"); return }
        store.arm(key, AttackSpec.startArgs(key, selection))
    }

    // --- settings / theme ------------------------------------------------

    fun setTheme(t: ThemeName) = store.setTheme(t)
    fun setPreferred(k: LinkKind) = store.setPreferredKind(k)

    // --- one-shot helpers surfaced to screens ---------------------------

    fun connectNetwork(ssid: String, pwd: String) { store.connectNetwork(ssid, pwd); toast("Connecting to $ssid") }
    fun disconnectNetwork() { store.disconnectNetwork(); toast("Disconnecting Wi-Fi") }
}
