package com.brucewifi.deck.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brucewifi.deck.DeckViewModel
import com.brucewifi.deck.core.DeckState
import com.brucewifi.protocol.Device
import com.brucewifi.deck.ui.Lbl
import com.brucewifi.deck.ui.Panel
import com.brucewifi.deck.ui.RssiBars
import com.brucewifi.deck.ui.ScreenHeader
import com.brucewifi.deck.ui.TextAction
import com.brucewifi.deck.ui.VSpace
import com.brucewifi.deck.ui.theme.BruceTheme

private val RISKY = setOf(21, 22, 23, 135, 139, 445, 3389)
private val PORTN = mapOf(21 to "ftp", 22 to "ssh", 23 to "telnet", 53 to "dns", 80 to "http",
    135 to "msrpc", 139 to "netbios", 443 to "https", 445 to "smb", 3389 to "rdp",
    4070 to "spotify", 8080 to "http-alt", 62078 to "ios-sync")

@Composable
fun TargetsScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    var seg by remember { mutableStateOf("net") }
    ScreenHeader("Targets", "Shared Inventory") {
        Row {
            Seg("NETWORKS", seg == "net") { seg = "net" }
            Seg("DEVICES", seg == "dev") { seg = "dev" }
        }
    }
    if (seg == "net") NetworksTab(vm, state) else DevicesTab(vm, state)
}

@Composable
private fun Seg(text: String, on: Boolean, onClick: () -> Unit) {
    val p = BruceTheme.palette
    Text(text, color = if (on) p.bg else p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp,
        letterSpacing = 1.sp,
        modifier = Modifier.border(BorderStroke(1.dp, p.line)).background(if (on) p.primary else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick).padding(10.dp, 7.dp))
}

@Composable
private fun NetworksTab(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    var pwdFor by remember { mutableStateOf<com.brucewifi.protocol.Network?>(null) }
    var choiceFor by remember { mutableStateOf<com.brucewifi.protocol.Network?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(if (state.scanningNets) "SCANNING…" else "${state.networks.size} NETWORKS",
            color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
        TextAction("⟳ RESCAN", { vm.store.scanNetworks() })
    }
    VSpace(8)
    if (state.scanningNets) repeat(4) { SkeletonRow() }
    else state.networks.forEach { n ->
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)
            .border(BorderStroke(1.dp, androidx.compose.ui.graphics.Color.Transparent)).padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(n.ssid.ifBlank { "<hidden>" }, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 13.sp)
                Text("${n.bssid} · CH${n.ch} · ${if (n.enc != 0) "WPA2" else "OPEN"}",
                    color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
            }
            RssiBars(n.rssi)
            // CONNECT reflects the live join: CONNECTING while in flight, CONNECTED once
            // associated. Tapping an open net joins directly; a known secured net offers its
            // saved password or a new one; an unknown secured net prompts for a passphrase.
            when {
                state.isConnectedTo(n.ssid) ->
                    Text("CONNECTED", color = p.primary, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp)
                state.isConnecting(n.ssid) ->
                    Text("CONNECTING…", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp)
                else -> TextAction("CONNECT", {
                    when {
                        n.enc == 0 -> vm.connectNetwork(n.ssid, "")
                        state.isKnown(n.ssid) -> choiceFor = n
                        else -> pwdFor = n
                    }
                }, color = p.accent)
            }
        }
    }
    pwdFor?.let { net ->
        PasswordDialog(net.ssid.ifBlank { "<hidden>" },
            onConnect = { pwd -> vm.connectNetwork(net.ssid, pwd); pwdFor = null },
            onDismiss = { pwdFor = null })
    }
    choiceFor?.let { net ->
        SavedNetworkDialog(net.ssid.ifBlank { "<hidden>" },
            // Send the vault's password if we have one; else empty → firmware fills from its
            // own saved credential (reconnect-by-SSID).
            onUseSaved = { vm.connectNetwork(net.ssid, state.vaultPasswordFor(net.ssid) ?: ""); choiceFor = null },
            onTypeNew = { pwdFor = net; choiceFor = null },
            onDismiss = { choiceFor = null })
    }
}

/** For a network with a stored credential: reconnect with it, or enter a different one. */
@Composable
private fun SavedNetworkDialog(ssid: String, onUseSaved: () -> Unit, onTypeNew: () -> Unit, onDismiss: () -> Unit) {
    val p = BruceTheme.palette
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.fill,
        titleContentColor = p.primary,
        title = { Text("Connect to $ssid", fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 14.sp) },
        text = { Text("A saved password exists for this network.", color = p.fg,
            fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 12.sp) },
        confirmButton = { androidx.compose.material3.TextButton(onUseSaved) { Text("USE SAVED", color = p.primary) } },
        dismissButton = { androidx.compose.material3.TextButton(onTypeNew) { Text("ENTER NEW", color = p.accent) } },
    )
}

@Composable
private fun PasswordDialog(ssid: String, onConnect: (String) -> Unit, onDismiss: () -> Unit) {
    val p = BruceTheme.palette
    var pwd by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.fill,
        titleContentColor = p.primary,
        title = { Text("Connect to $ssid", fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 14.sp) },
        text = {
            Box(Modifier.fillMaxWidth().border(BorderStroke(1.dp, p.line)).background(p.bg).padding(10.dp)) {
                BasicTextField(pwd, { pwd = it }, singleLine = true,
                    textStyle = TextStyle(color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 13.sp),
                    cursorBrush = SolidColor(p.primary), modifier = Modifier.fillMaxWidth(),
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    decorationBox = { inner -> if (pwd.isEmpty()) Text("passphrase", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 13.sp); inner() })
            }
        },
        confirmButton = { androidx.compose.material3.TextButton({ onConnect(pwd) }) { Text("CONNECT", color = p.primary) } },
        dismissButton = { androidx.compose.material3.TextButton(onDismiss) { Text("CANCEL", color = p.dim) } },
    )
}

@Composable
private fun DevicesTab(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    var query by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(if (state.sweepingHosts) "ARP SWEEP…" else "${state.devices.size} DEVICES",
            color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
        TextAction("⊹ SCAN HOSTS", { vm.store.scanHosts() })
    }
    VSpace(8)
    if (state.devScanned) {
        Box(Modifier.fillMaxWidth().border(BorderStroke(1.dp, p.line)).background(p.bg).padding(10.dp)) {
            BasicTextField(query, { query = it }, textStyle = TextStyle(color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 13.sp),
                cursorBrush = SolidColor(p.primary), modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner -> if (query.isEmpty()) Text("search ip · host · vendor · mac · type", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 12.sp); inner() })
        }
        VSpace(10)
    }
    if (state.hostScanNotice != null && !state.devScanned) Panel {
        Text("⚠ ${state.hostScanNotice}", color = p.armed, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp)
    }
    if (state.sweepingHosts) repeat(5) { SkeletonRow() }
    else if (!state.devScanned) Panel {
        Text("No devices yet. Run SCAN HOSTS (needs the Bruce joined to a network) to map IP → MAC → device info.",
            color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp)
    } else {
        val q = query.lowercase().trim()
        val list = state.devices.filter { q.isEmpty() || listOf(it.ip, it.host, it.vendor, it.mac, it.role, it.os).joinToString(" ").lowercase().contains(q) }
        if (list.isEmpty()) Text("no match", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono)
        list.forEach { HostCard(vm, it) }
    }
}

@Composable
private fun HostCard(vm: DeckViewModel, h: Device) {
    val p = BruceTheme.palette
    var open by remember { mutableStateOf(false) }
    val shape = CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp)
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape).border(BorderStroke(1.dp, p.line), shape)
        .background(Brush.verticalGradient(listOf(p.fill, p.bg))).padding(12.dp)) {
        Row(Modifier.fillMaxWidth().clickable { open = !open },
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(h.ip, color = p.primary, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 16.sp)
                Text(h.host, color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
            }
            Text(h.role, color = p.primary, fontSize = 9.sp, modifier = Modifier.border(BorderStroke(1.dp, p.primary)).padding(6.dp, 2.dp))
            Text(if (open) "▴" else "▾", color = p.accent, modifier = Modifier.padding(start = 8.dp))
        }
        if (open) {
            VSpace(9)
            InfoRow("MAC", h.mac); InfoRow("Vendor", h.vendor); InfoRow("AP", h.ap)
            InfoRow("OS", h.os); InfoRow("RSSI", "${h.rssi} dBm")
            VSpace(6); Lbl("Ports")
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (h.ports.isEmpty()) Text("none / filtered", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
                h.ports.take(6).forEach { port ->
                    val risk = port in RISKY
                    Text("$port ${PORTN[port] ?: ""}", color = if (risk) p.armed else p.fg, fontSize = 10.sp,
                        modifier = Modifier.border(BorderStroke(1.dp, if (risk) p.armed else p.line)).padding(4.dp, 1.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HostAction("⊗ DEAUTH", p.armed, Modifier.weight(1f)) { vm.quickAttack("deauth_target", h.mac) }
                HostAction("⊘ ARP CUT", p.armed, Modifier.weight(1f)) { vm.quickAttack("netcut", h.mac) }
                HostAction("⊹ SCAN", p.primary, Modifier.weight(1f)) { vm.toast("Port scan queued") }
            }
        }
    }
}

@Composable
fun HostAction(text: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.border(BorderStroke(1.dp, color)).clickable(onClick = onClick).padding(vertical = 7.dp),
        contentAlignment = Alignment.Center) {
        Text(text, color = color, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
    }
}

@Composable
private fun InfoRow(k: String, v: String) {
    val p = BruceTheme.palette
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(k.uppercase(), color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp, modifier = Modifier.padding(end = 12.dp))
        Text(v.ifBlank { "—" }, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp)
    }
}

@Composable
fun SkeletonRow() {
    val p = BruceTheme.palette
    Column(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth(0.6f).padding(0.dp).background(p.line).padding(6.dp)) {}
        Box(Modifier.fillMaxWidth(0.4f).background(p.fill).padding(4.dp)) {}
    }
}
