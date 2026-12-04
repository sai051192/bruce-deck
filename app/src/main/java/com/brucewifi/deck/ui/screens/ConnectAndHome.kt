package com.brucewifi.deck.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brucewifi.deck.DeckViewModel
import com.brucewifi.deck.Route
import com.brucewifi.deck.core.CheckStatus
import com.brucewifi.deck.core.DeckState
import com.brucewifi.deck.core.LinkCheck
import com.brucewifi.deck.core.checkSteps
import com.brucewifi.protocol.LinkKind
import com.brucewifi.protocol.LinkState
import com.brucewifi.deck.ui.Chip
import com.brucewifi.deck.ui.DeckButton
import com.brucewifi.deck.ui.KvRow
import com.brucewifi.deck.ui.Lbl
import com.brucewifi.deck.ui.Panel
import com.brucewifi.deck.ui.RssiBars
import com.brucewifi.deck.ui.ScreenHeader
import com.brucewifi.deck.ui.StatusBig
import com.brucewifi.deck.ui.TextAction
import com.brucewifi.deck.ui.VSpace
import com.brucewifi.deck.ui.Val
import com.brucewifi.deck.ui.theme.BruceTheme

private val Mono = com.brucewifi.deck.ui.theme.DeckMono

/** Which connect sub-screen is showing. */
private sealed interface ConnView {
    data object Picker : ConnView
    data class Detail(val kind: LinkKind) : ConnView
    data class Setup(val kind: LinkKind) : ConnView
    data object Log : ConnView
}

/** Entry overlay: preflight-checked pick of USB / BLE / Demo (BUILD_PLAN §8 Connect). */
@Composable
fun ConnectOverlay(vm: DeckViewModel) {
    val p = BruceTheme.palette
    var view by remember { mutableStateOf<ConnView>(ConnView.Picker) }
    // Run both link checks once when the screen appears.
    LaunchedEffect(Unit) { vm.runPreflight() }
    Column(Modifier.fillMaxSize().background(p.bg.copy(alpha = 0.98f))
        .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 28.dp)) {
        when (val v = view) {
            is ConnView.Picker -> PickerView(vm,
                onDetail = { view = ConnView.Detail(it) }, onSetup = { view = ConnView.Setup(it) },
                onLog = { view = ConnView.Log })
            is ConnView.Detail -> DetailView(vm, v.kind,
                onSetup = { view = ConnView.Setup(v.kind) }, onLog = { view = ConnView.Log },
                onBack = { view = ConnView.Picker })
            is ConnView.Setup -> SetupView(v.kind, onBack = { view = ConnView.Picker })
            is ConnView.Log -> LogView(vm, onBack = { view = ConnView.Picker })
        }
    }
}

private fun dotColor(p: com.brucewifi.deck.ui.theme.BrucePalette, s: CheckStatus): Color = when (s) {
    CheckStatus.PASS -> p.primary
    CheckStatus.CHECKING -> p.warn
    CheckStatus.FAIL -> p.armed
    CheckStatus.IDLE -> p.dim
}

@Composable
private fun PickerView(vm: DeckViewModel, onDetail: (LinkKind) -> Unit, onSetup: (LinkKind) -> Unit, onLog: () -> Unit) {
    val p = BruceTheme.palette
    val state by vm.state.collectAsState()
    Text("BRUCE DECK", color = p.primary, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = 3.sp)
    Text("COMPANION // SELECT LINK", color = p.dim, fontFamily = Mono, fontSize = 11.sp, modifier = Modifier.padding(bottom = 20.dp))
    Panel {
        Column {
            LinkRow(vm, LinkKind.USB, "▸ USB-OTG", "tethered · all features reliable", onDetail)
            LinkRow(vm, LinkKind.BLE, "▸ BLE (Bruce)", "wireless · capture is lossy", onDetail)
            Row(Modifier.fillMaxWidth().clickable { vm.connect(LinkKind.USB, demo = true) }.padding(vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(p.primary))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("▸ DEMO", color = p.fg, fontFamily = Mono, fontSize = 13.sp)
                    Text("no device · explore with simulated data", color = p.dim, fontFamily = Mono, fontSize = 10.sp)
                }
                Text("›", color = p.primary, fontFamily = Mono, fontSize = 13.sp)
            }
        }
    }
    VSpace(14)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextAction("↻ RE-RUN CHECKS", { vm.runPreflight() })
        Text("·", color = p.dim, fontFamily = Mono, fontSize = 11.sp)
        TextAction("⚙ SETUP", { onSetup(LinkKind.USB) })
        if (state.failures.isNotEmpty()) {
            Text("·", color = p.dim, fontFamily = Mono, fontSize = 11.sp)
            TextAction("▸ LOG (${state.failures.size})", onLog)
        }
    }
    VSpace(16)
    Text("Authorized security testing only. A failed link can't be selected — fix it, re-run, or use DEMO.",
        color = p.dim, fontFamily = Mono, fontSize = 10.sp)
}

/** One real-link row: dot + status; tappable only when its check passed, else opens detail. */
@Composable
private fun LinkRow(vm: DeckViewModel, kind: LinkKind, title: String, okSub: String, onDetail: (LinkKind) -> Unit) {
    val p = BruceTheme.palette
    val c = vm.checks[kind] ?: LinkCheck()
    val clickable = c.status == CheckStatus.PASS || c.status == CheckStatus.FAIL
    val sub = when (c.status) {
        CheckStatus.PASS -> "$okSub · ${c.summary}"
        CheckStatus.FAIL -> "${c.summary} — tap for details ▸"
        CheckStatus.CHECKING -> "checking · running preflight…"
        CheckStatus.IDLE -> okSub
    }
    val onClick = { if (c.ok) vm.connect(kind, demo = false) else onDetail(kind) }
    Row(Modifier.fillMaxWidth().then(if (clickable) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(dotColor(p, c.status)))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, color = if (c.status == CheckStatus.FAIL) p.dim else p.fg, fontFamily = Mono, fontSize = 13.sp)
            Text(sub, color = when (c.status) {
                CheckStatus.FAIL -> p.armed; CheckStatus.CHECKING -> p.warn; else -> p.dim
            }, fontFamily = Mono, fontSize = 10.sp)
        }
        if (c.ok) Text("›", color = p.primary, fontFamily = Mono, fontSize = 13.sp)
    }
}

/** Ordered checklist for one kind, stopping at the first failure. */
@Composable
private fun DetailView(vm: DeckViewModel, kind: LinkKind, onSetup: () -> Unit, onLog: () -> Unit, onBack: () -> Unit) {
    val p = BruceTheme.palette
    val c = vm.checks[kind] ?: LinkCheck()
    ScreenHeader("${kind} Preflight", "Ordered link checks") { TextAction("‹ BACK", onBack) }
    Panel {
        Column {
            checkSteps(kind).forEachIndexed { i, label ->
                val mark = when {
                    c.status == CheckStatus.PASS -> "✓" to p.primary
                    c.failIndex < 0 && c.status == CheckStatus.CHECKING -> "·" to p.dim
                    i < c.failIndex -> "✓" to p.primary
                    i == c.failIndex -> "✗" to p.armed
                    else -> "·" to p.dim
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                    Text(mark.first, color = mark.second, fontFamily = Mono, fontSize = 13.sp, modifier = Modifier.padding(end = 10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(label, color = if (i == c.failIndex) p.fg else p.dim, fontFamily = Mono, fontSize = 11.sp)
                        if (i == c.failIndex && c.detail.isNotBlank())
                            Text(c.detail, color = p.armed, fontFamily = Mono, fontSize = 9.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
    VSpace(14)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TextAction("↻ RE-RUN", { vm.runPreflight() })
        TextAction("⚙ SETUP", onSetup)
        TextAction("▸ LOG", onLog)
    }
}

@Composable
private fun LogView(vm: DeckViewModel, onBack: () -> Unit) {
    val p = BruceTheme.palette
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val state by vm.state.collectAsState()
    ScreenHeader("Diagnostics", "Failure log · persists across runs") { TextAction("‹ BACK", onBack) }
    if (state.failures.isEmpty()) {
        Panel { Text("No failures logged.", color = p.dim, fontFamily = Mono, fontSize = 11.sp, modifier = Modifier.padding(vertical = 10.dp)) }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            state.failures.forEach { f ->
                Column(Modifier.fillMaxWidth().border(BorderStroke(1.dp, p.line)).padding(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${f.kind} · ${f.step}", color = p.warn, fontFamily = Mono, fontSize = 9.sp)
                        Text(f.time, color = p.dim, fontFamily = Mono, fontSize = 9.sp)
                    }
                    Text(f.message, color = p.fg, fontFamily = Mono, fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
    }
    VSpace(14)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TextAction("⧉ COPY ALL", {
            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Bruce Deck diagnostics", vm.failuresText()))
            vm.toast("Copied ${state.failures.size} entries")
        })
        TextAction("✕ CLEAR", { vm.clearFailures() })
    }
}

@Composable
private fun SetupView(kind: LinkKind, onBack: () -> Unit) {
    val p = BruceTheme.palette
    val (title, sub, steps, foot) = setupContent(kind)
    ScreenHeader(title, sub) { TextAction("‹ BACK", onBack) }
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            steps.forEachIndexed { i, s ->
                Row {
                    Text("%02d".format(i + 1), color = p.accent, fontFamily = Mono, fontSize = 10.sp, modifier = Modifier.padding(end = 11.dp))
                    Text(s, color = p.fg, fontFamily = Mono, fontSize = 11.sp)
                }
            }
        }
    }
    VSpace(12)
    Text(foot, color = p.dim, fontFamily = Mono, fontSize = 10.sp)
}

private data class Setup(val title: String, val sub: String, val steps: List<String>, val foot: String)

private fun setupContent(kind: LinkKind): Setup = when (kind) {
    LinkKind.USB -> Setup("Setup · USB-OTG", "Tethered · all features reliable", listOf(
        "Connect the Bruce (T-Embed CC1101) to the phone with a USB-C OTG cable.",
        "Power the Bruce on and leave it at the main menu.",
        "When Android asks, tap OK to allow this app to access the USB device.",
        "Tip: enable \"Use by default for this device\" so you aren't asked again.",
        "Press RE-RUN CHECKS. The USB dot should turn green.",
    ), "Still red? Try another cable or port, confirm the Bruce is on, and check the Diagnostics log for the exact step.")
    LinkKind.BLE -> Setup("Setup · BLE", "Wireless · capture is lossy", listOf(
        "On the Bruce, open Config → Advanced → Toggle BLE API and turn it ON (off by default).",
        "Turn on the phone's Bluetooth.",
        "When prompted, grant Nearby devices / Bluetooth permission to this app.",
        "Keep the Bruce within a few metres and awake while it connects.",
        "Press RE-RUN CHECKS. The BLE dot should turn green.",
    ), "Note: use USB for sniffer/handshake captures — WiFi and BLE share the radio, so BLE capture is lossy.")
}

@Composable
fun HomeScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    val kind = (state.link as? LinkState.Up)?.kind ?: state.preferredKind
    ScreenHeader("Bruce // Link", "T-EMBED CC1101") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("USB", kind == LinkKind.USB && state.linkUp)
            Chip("BLE", kind == LinkKind.BLE && state.linkUp)
        }
    }
    Panel(glow = true) {
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Lbl("Device Status")
                val armed = state.runningCount > 0
                StatusBig(
                    when { !state.linkUp -> "LINK LOST"; armed -> "${state.runningCount} ARMED"; else -> "IDLE" },
                    armed = armed, error = !state.linkUp,
                )
            }
            VSpace(8)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Column { Lbl("Station"); Val(state.station?.ssid ?: "—") }
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.linkUp && !state.demo) Text(
                        "⇥ DISCONNECT",
                        color = p.armed,
                        fontFamily = com.brucewifi.deck.ui.theme.DeckMono,
                        fontSize = 11.sp,
                        modifier = Modifier.clickable { vm.disconnectNetwork() },
                    )
                    RssiBars(state.station?.rssi ?: -100)
                }
            }
            KvRow("IPv4", state.station?.ip ?: "—")
            KvRow("MAC", state.station?.mac ?: "—")
        }
    }
    RunningTray(vm, state, homeStyle = true)
    VSpace(4)
    TileGrid(
        listOf(
            Tile("INVENTORY", "TARGETS", com.brucewifi.deck.ui.DeckIcons.Targets, p.primary) { vm.go(Route.Targets) },
            Tile("OFFENSIVE", "ATTACKS", com.brucewifi.deck.ui.DeckIcons.Attacks, p.armed) { vm.go(Route.Attacks) },
            Tile("SD CARD", "FILES", com.brucewifi.deck.ui.DeckIcons.Files, p.primary) { vm.go(Route.Files) },
            Tile("BROADCAST", "AP MODE", com.brucewifi.deck.ui.DeckIcons.Ap, p.primary) { vm.go(Route.Ap) },
            Tile("IDENTITY", "MAC TOOLS", com.brucewifi.deck.ui.DeckIcons.Mac, p.primary) { vm.go(Route.Mac) },
            Tile("STORED", "SAVED NETS", com.brucewifi.deck.ui.DeckIcons.Saved, p.primary) { vm.go(Route.Saved) },
        )
    )
}

class Tile(val k: String, val t: String, val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val iconColor: androidx.compose.ui.graphics.Color, val onClick: () -> Unit)

@Composable
fun TileGrid(tiles: List<Tile>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { t -> Box(Modifier.weight(1f)) { TileCard(t) } }
                if (row.size == 1) Box(Modifier.weight(1f)) {}
            }
        }
    }
}

@Composable
private fun TileCard(t: Tile) {
    val p = BruceTheme.palette
    val shape = CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp)
    Column(Modifier.fillMaxWidth().clip(shapeOrNull(shape)).border(BorderStroke(1.dp, p.line), shape)
        .background(Brush.verticalGradient(listOf(p.fill, p.bg))).clickable(onClick = t.onClick)
        .padding(14.dp, 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        androidx.compose.material3.Icon(t.icon, t.t, tint = t.iconColor,
            modifier = Modifier.size(20.dp))
        Column {
            Text(t.k, color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 9.sp, letterSpacing = 1.sp)
            Text(t.t, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 13.sp, letterSpacing = 1.sp)
        }
    }
}

private fun shapeOrNull(s: androidx.compose.ui.graphics.Shape) = s

@Composable
fun MiscScreens(vm: DeckViewModel, state: DeckState) {
    when (vm.route) {
        Route.Ap -> ApScreen(vm, state)
        Route.Mac -> MacScreen(vm, state)
        Route.Saved -> SavedScreen(vm, state)
        Route.NetworkDossier -> NetworkDossierScreen(vm, state)
        else -> {}
    }
}

@Composable
private fun ApScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    var ssid by remember { mutableStateOf("BruceNet") }
    var pwd by remember { mutableStateOf("brucenet") }
    var started by remember { mutableStateOf(false) }
    var apInfo by remember { mutableStateOf<Pair<String, String>?>(null) }
    // SSID required; password is open (empty) or WPA2 (≥8). Never send a malformed `wifi ap`.
    val error = when {
        ssid.isBlank() -> "SSID can't be empty"
        pwd.isNotEmpty() && pwd.length < 8 -> "Password must be empty (open) or 8+ chars (WPA2)"
        else -> null
    }
    ScreenHeader("AP Mode", "Soft Access Point") { TextAction("‹ HOME", { vm.go(Route.Home) }) }
    Panel { Column {
        Lbl("AP SSID"); ApField(ssid, { ssid = it; started = false }, "network name")
        VSpace(10)
        Lbl("Password"); ApField(pwd, { pwd = it; started = false }, "8+ chars, or empty for open", password = true)
        if (error != null) { VSpace(8); Text("⚠ $error", color = p.armed, fontFamily = Mono, fontSize = 10.sp) }
    } }
    DeckButton(if (started) "AP RUNNING" else "▶ START AP", {
        if (error == null) { started = true; vm.store.startAp(ssid, pwd) { apInfo = it } }
    })
    if (started) Panel { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Lbl("Broadcasting"); StatusBig(apInfo?.first ?: ssid); Val(apInfo?.second ?: "…", mono = true)
    } }
}

/** One AP config input, styled like the app's other BasicTextFields. */
@Composable
private fun ApField(value: String, onChange: (String) -> Unit, hint: String, password: Boolean = false) {
    val p = BruceTheme.palette
    Box(Modifier.fillMaxWidth().border(BorderStroke(1.dp, p.line)).background(p.bg).padding(10.dp)) {
        BasicTextField(value, onChange, singleLine = true,
            textStyle = TextStyle(color = p.fg, fontFamily = Mono, fontSize = 13.sp),
            cursorBrush = SolidColor(p.primary), modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            decorationBox = { inner -> if (value.isEmpty()) Text(hint, color = p.dim, fontFamily = Mono, fontSize = 13.sp); inner() })
    }
}

@Composable
private fun MacScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    ScreenHeader("MAC Tools", "STA Identity") { TextAction("‹ HOME", { vm.go(Route.Home) }) }
    Panel { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Lbl("Current MAC"); Text(state.station?.mac ?: "—", color = p.primary, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 20.sp)
    } }
    DeckButton("⟲ RANDOMIZE", { vm.store.macRandom(); vm.toast("MAC randomized") })
    DeckButton("⌂ RESTORE DEFAULT", { vm.store.macDefault(); vm.toast("MAC restored") }, color = p.accent)
}

private val DOSSIER_TIME = java.time.format.DateTimeFormatter.ofPattern("MMM d · HH:mm")
private fun fmtWhen(ms: Long): String = if (ms <= 0L) "—" else
    java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).format(DOSSIER_TIME)

private fun dossierKey(ssid: String, bssid: String) = bssid.ifBlank { ssid }

/** The brain's network list: every network ever seen, newest-first, tap for the dossier. */
@Composable
private fun SavedScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    val nets = state.vault.networks.sortedByDescending { it.lastSeen }
    ScreenHeader("Networks", "Stored Dossiers") { TextAction("‹ HOME", { vm.go(Route.Home) }) }
    if (nets.isEmpty()) {
        Panel { Column { Lbl("No networks stored yet"); Val("Scan while connected to start building the vault") } }
        return
    }
    Panel {
        Column {
            nets.forEach { n ->
                Row(Modifier.fillMaxWidth()
                    .clickable { vm.openNetwork(dossierKey(n.ssid, n.bssid)) }
                    .padding(vertical = 11.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Val(n.ssid.ifBlank { "(hidden)" })
                        Lbl("${n.hosts.size} hosts · ${n.attacks.size} attacks · ${fmtWhen(n.lastSeen)}")
                    }
                    Text(if (n.password != null) "🔑" else "🔒", color = p.dim, fontSize = 12.sp)
                }
            }
        }
    }
}

/** One network's full dossier: identity, stamps, password, hosts, captures, attack history. */
@Composable
private fun NetworkDossierScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    val key = vm.selectedNet
    val n = state.vault.networks.firstOrNull { dossierKey(it.ssid, it.bssid) == key }
    ScreenHeader("Dossier", n?.ssid?.ifBlank { "(hidden)" } ?: "—") { TextAction("‹ NETWORKS", { vm.go(Route.Saved) }) }
    if (n == null) { Panel { Val("Network not found") }; return }

    Panel { Column {
        Lbl("BSSID"); Val(n.bssid.ifBlank { "—" }, mono = true)
        VSpace(8); Lbl("Channel / Enc"); Val("ch ${n.ch} · enc ${n.enc}")
        VSpace(8); Lbl("First seen"); Val(fmtWhen(n.firstSeen))
        VSpace(8); Lbl("Last seen"); Val(fmtWhen(n.lastSeen))
        if (n.password != null) { VSpace(8); Lbl("Password"); Val(n.password!!, mono = true, color = p.primary) }
    } }

    if (n.hosts.isNotEmpty()) Panel { Column {
        Lbl("Hosts (${n.hosts.size})")
        n.hosts.forEach { h -> VSpace(6); Val("${h.ip}  ${h.mac}", mono = true); if (h.vendor.isNotBlank()) Lbl(h.vendor) }
    } }

    if (n.handshakes.isNotEmpty()) Panel { Column {
        Lbl("Handshakes (${n.handshakes.size})")
        n.handshakes.forEach { h -> VSpace(6); Val("${h.eapol} · ${h.size}", mono = true); Lbl("${h.source} · ${h.time}") }
    } }

    if (n.credentials.isNotEmpty()) Panel { Column {
        Lbl("Credentials (${n.credentials.size})")
        n.credentials.forEach { c -> VSpace(6); Val("${c.user.ifBlank { c.ssid }} : ${c.pwd}", mono = true); Lbl(c.source) }
    } }

    if (n.attacks.isNotEmpty()) Panel { Column {
        Lbl("Attack history (${n.attacks.size})")
        n.attacks.forEach { a ->
            VSpace(6)
            val tint = when (a.state.name) { "Running" -> p.armed; "Failed", "Halted" -> p.accent; else -> p.fg }
            Val("${a.key} · ${a.state}", color = tint)
            Lbl("${a.peakSent} ${com.brucewifi.protocol.Catalog[a.key]?.unit ?: "evts"} · ${fmtWhen(a.startedAt)}" + (a.error?.let { " · $it" } ?: ""))
        }
    } }
}
