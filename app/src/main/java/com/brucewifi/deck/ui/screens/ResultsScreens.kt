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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brucewifi.deck.DeckViewModel
import com.brucewifi.deck.Route
import com.brucewifi.deck.core.DeckState
import com.brucewifi.deck.ui.DeckButton
import com.brucewifi.deck.ui.Lbl
import com.brucewifi.deck.ui.Panel
import com.brucewifi.deck.ui.ScreenHeader
import com.brucewifi.deck.ui.TextAction
import com.brucewifi.deck.ui.VSpace
import com.brucewifi.deck.ui.theme.BruceTheme

@Composable
fun ResultsScreens(vm: DeckViewModel, state: DeckState) {
    when (vm.route) {
        Route.Results -> ResultsHub(vm, state)
        Route.Credentials -> CredentialsScreen(vm, state)
        Route.Handshakes -> HandshakesScreen(vm, state)
        Route.Hosts -> HostsScreen(vm, state)
        Route.Activity -> ActivityScreen(vm, state)
        else -> {}
    }
}

@Composable
private fun ResultsHub(vm: DeckViewModel, state: DeckState) {
    ScreenHeader("Results",
        if (state.runningCount > 0) "● ${state.runningCount} attacks running" else "Captured evidence")
    ResultCard(com.brucewifi.deck.ui.DeckIcons.Offensive, "Credentials", "evil portal · karma", state.credentials.size) { vm.go(Route.Credentials) }
    ResultCard(com.brucewifi.deck.ui.DeckIcons.Capture, "Handshakes", "sniffer · handshake", state.handshakes.size) { vm.go(Route.Handshakes) }
    ResultCard(com.brucewifi.deck.ui.DeckIcons.Device, "Hosts", "last ARP sweep", if (state.devScanned) state.devices.size else 0) { vm.go(Route.Hosts) }
    ResultCard(com.brucewifi.deck.ui.DeckIcons.Results, "Activity log", "all attacks · timeline", state.activity.size) { vm.go(Route.Activity) }
}

@Composable
private fun ResultCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, count: Int, onClick: () -> Unit) {
    val p = BruceTheme.palette
    val shape = CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp)
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape).border(BorderStroke(1.dp, p.line), shape)
        .background(Brush.verticalGradient(listOf(p.fill, p.bg))).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(icon, title, tint = p.accent,
            modifier = Modifier.padding(end = 12.dp).size(22.dp))
        Column(Modifier.weight(1f)) { Lbl(title); Text(sub, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 13.sp) }
        Text("$count", color = p.primary, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 22.sp)
    }
}

@Composable
private fun CredentialsScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    ScreenHeader("Credentials", "Harvested") { TextAction("‹ RESULTS", { vm.go(Route.Results) }) }
    if (state.credentials.isEmpty()) Panel { Text("No credentials captured yet. Run Evil Portal.", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp) }
    state.credentials.forEach { c ->
        Panel { Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(c.ssid, color = p.primary, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 14.sp)
                Text(c.source, color = p.dim, fontSize = 8.sp, modifier = Modifier.border(BorderStroke(1.dp, p.dim)).padding(5.dp, 2.dp))
            }
            VSpace(6)
            Row { Text("user ", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp); Text(c.user.ifBlank { "—" }, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp) }
            Row { Text("pass ", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp); Text(c.pwd, color = p.armed, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp) }
            Text(c.time, color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
        } }
    }
    DeckButton("⇧ EXPORT CSV → /BruceEvilCreds", { vm.go(Route.Files); vm.toast("Export → /BruceEvilCreds") })
    DeckButton("CLEAR", { vm.store.clearCredentials(); vm.toast("Credentials cleared") }, color = p.dim)
}

@Composable
private fun HandshakesScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    ScreenHeader("Handshakes", "EAPOL Captures") { TextAction("‹ RESULTS", { vm.go(Route.Results) }) }
    if (state.handshakes.isEmpty()) Panel { Text("No handshakes yet. Run Handshake or Sniffer (USB).", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp) }
    state.handshakes.forEachIndexed { i, h ->
        Panel { Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(h.ssid, color = p.primary, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 14.sp)
                Text(h.source, color = p.dim, fontSize = 8.sp, modifier = Modifier.border(BorderStroke(1.dp, p.dim)).padding(5.dp, 2.dp))
            }
            VSpace(6)
            Text("${h.bssid} · EAPOL ${h.eapol} · ${h.size} · ${h.time}", color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp)
            Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HostAction("▸ CRACK", p.primary, Modifier.weight(1f)) { vm.store.crackHandshake(i, "/wordlists/rockyou-top10k.txt"); vm.go(Route.Credentials) }
                HostAction("⇧ EXPORT", p.primary, Modifier.weight(1f)) { vm.go(Route.Files) }
                HostAction("✕ DELETE", p.armed, Modifier.weight(1f)) { vm.store.deleteHandshake(i); vm.toast("Deleted") }
            }
        } }
    }
}

@Composable
private fun HostsScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    ScreenHeader("Hosts", "ARP Sweep Snapshot") { TextAction("‹ RESULTS", { vm.go(Route.Results) }) }
    if (state.sweepAt == null) Panel { Text("No sweep yet. Run Scan Hosts from Targets ▸ Devices.", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp) }
    else {
        Panel { Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Lbl("Subnet"); Text("192.168.50.0/24", color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 13.sp) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Lbl("Hosts"); Text("${state.devices.size}", color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 13.sp) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Lbl("Swept"); Text(state.sweepAt, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 13.sp) }
        } }
        DeckButton("OPEN TARGETS ▸ DEVICES", { vm.go(Route.Targets) })
    }
}

@Composable
private fun ActivityScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    ScreenHeader("Activity", "Session Timeline") { TextAction("‹ RESULTS", { vm.go(Route.Results) }) }
    Panel { Column {
        if (state.activity.isEmpty()) Text("No activity yet.", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp)
        state.activity.forEach { a ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.weight(1f)) {
                    Text(a.time, color = p.primary, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp, modifier = Modifier.padding(end = 6.dp))
                    Text(a.message, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp)
                }
                Text(a.feature.replace("_", " "), color = p.dim, fontSize = 8.sp,
                    modifier = Modifier.border(BorderStroke(1.dp, p.dim)).padding(5.dp, 2.dp))
            }
        }
    } }
}
