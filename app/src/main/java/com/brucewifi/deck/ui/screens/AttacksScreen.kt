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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brucewifi.deck.DeckViewModel
import com.brucewifi.deck.Route
import com.brucewifi.deck.core.AttackSpec
import com.brucewifi.deck.core.DeckState
import com.brucewifi.deck.core.Selection
import com.brucewifi.deck.core.TargetKind
import com.brucewifi.deck.core.TargetSlot
import com.brucewifi.deck.core.SelectMode
import com.brucewifi.protocol.Catalog
import com.brucewifi.protocol.Device
import com.brucewifi.protocol.LinkAdvice
import com.brucewifi.protocol.LinkKind
import com.brucewifi.protocol.Network
import com.brucewifi.protocol.activeKind
import com.brucewifi.deck.ui.DeckButton
import com.brucewifi.deck.ui.Lbl
import com.brucewifi.deck.ui.Panel
import com.brucewifi.deck.ui.RssiBars
import com.brucewifi.deck.ui.ScreenHeader
import com.brucewifi.deck.ui.StatusBig
import com.brucewifi.deck.ui.TextAction
import com.brucewifi.deck.ui.VSpace
import com.brucewifi.deck.ui.Val
import com.brucewifi.deck.ui.WarnBanner
import com.brucewifi.deck.ui.theme.BruceTheme

/** Seconds to lock out RETRY after a device-busy refusal. */
private const val BUSY_COOLDOWN_S = 5
/** A firmware refusal meaning the radio/DMA is saturated (vs a transient/unknown error). */
private fun isDeviceBusy(msg: String) =
    msg.contains("busy", true) || msg.contains("memory", true) || msg.contains("low mem", true)

/** The running-attacks tray (Home + top of Attacks). Per-feature stop. */
@Composable
fun RunningTray(vm: DeckViewModel, state: DeckState, homeStyle: Boolean = false) {
    val p = BruceTheme.palette
    val keys = state.runner.running.keys.toList()
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)
        .border(BorderStroke(1.dp, if (homeStyle) p.line else p.armed))
        .background(if (homeStyle) Color.Transparent else p.armed.copy(alpha = 0.05f)).padding(10.dp)) {
        Lbl(if (homeStyle) "Running" else "Running tray")
        if (keys.isEmpty()) {
            Text("NO ATTACKS RUNNING", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp,
                modifier = Modifier.padding(top = 4.dp))
        } else keys.forEach { k ->
            val a = Catalog.require(k)
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${a.icon} ${a.title}", color = p.armed, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp,
                    modifier = Modifier.weight(1f))
                Text("${state.runner.running[k]!!.sent} ${a.unit}", color = p.fg,
                    fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
                Box(Modifier.padding(start = 8.dp).background(p.armed).clickable { vm.store.stop(k) }
                    .padding(8.dp, 3.dp)) { Text("■", color = p.bg, fontSize = 10.sp) }
            }
        }
    }
}

@Composable
fun AttacksScreen(vm: DeckViewModel, state: DeckState) {
    ScreenHeader("Attacks", "Parallel · Radio-Aware")
    RunningTray(vm, state)
    WarnBanner("Offensive // Authorized networks only")
    val p = BruceTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Catalog.attacks.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { atk ->
                    Box(Modifier.weight(1f)) { AttackTile(vm, state, atk.key) }
                }
                if (row.size == 1) Box(Modifier.weight(1f)) {}
            }
        }
    }
}

@Composable
private fun AttackTile(vm: DeckViewModel, state: DeckState, key: String) {
    val p = BruceTheme.palette
    val a = Catalog.require(key)
    val running = key in state.runner
    val ca = state.runner.canAdd(key, state.link)
    val blocked = !running && !ca.ok
    val shape = CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp)
    val bg = if (running) p.armed else p.line
    val fill = if (running) androidx.compose.ui.graphics.SolidColor(p.armed.copy(alpha = 0.18f))
        else Brush.verticalGradient(listOf(p.fill, p.bg))
    Column(Modifier.fillMaxWidth().clip(shape).border(BorderStroke(1.dp, bg), shape)
        .background(fill)
        .alpha(if (blocked) 0.45f else 1f)
        .clickable { vm.openAttack(key) }.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            androidx.compose.material3.Icon(com.brucewifi.deck.ui.DeckIcons.forAttack(key), a.title,
                tint = if (running) p.bg else p.armed, modifier = Modifier.size(18.dp))
            if (a.linkAdvice != LinkAdvice.EITHER) Text("USB", color = p.accent, fontSize = 8.sp,
                modifier = Modifier.border(BorderStroke(1.dp, p.accent)).padding(4.dp, 1.dp))
        }
        Text(a.title, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 12.sp)
        Text(
            when { running -> "● RUNNING"; ca.ok -> "READY"; else -> "✕ ${ca.why}" },
            color = if (running) p.armed else p.dim,
            fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 8.sp, letterSpacing = 0.5.sp,
        )
    }
}

@Composable
fun AttackControlScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    val key = vm.curFeature ?: return
    val a = Catalog.require(key)
    val running = key in state.runner
    val ca = state.runner.canAdd(key, state.link)
    var confirmArm by remember { mutableStateOf(false) }

    ScreenHeader(a.title, key) { TextAction("‹ BACK", { vm.go(Route.Attacks) }) }
    // Advise USB vs BLE relative to the live link; fall back to the ownership reminder.
    WarnBanner(a.bleNote(state.link.activeKind ?: LinkKind.USB) ?: "Use only on networks you own")
    Panel { Column { Lbl("What it does"); VSpace(4)
        Text(a.description, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 12.sp) } }

    // target slots
    Panel {
        Column {
            val slots = AttackSpec.slotsFor(key)
            if (slots.isEmpty()) Text("No targets — affects every AP/channel in range.",
                color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp)
            slots.forEach { slot ->
                Lbl(slot.label + if (slot.mode == SelectMode.MULTI) " · multi" else "")
                val sel = vm.selection[slot.id] ?: Selection()
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)
                    .border(BorderStroke(1.dp, p.line)).background(p.bg)
                    .clickable { vm.openPicker(slot) }.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(selectionSummary(slot, sel), color = if (sel.isEmpty) p.dim else p.primary,
                        fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text("▸", color = p.accent)
                }
            }
        }
    }

    // runner state + counter
    Panel { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Lbl("Runner State")
        when {
            state.lastArmError != null && !running -> StatusBig("ERROR", error = true)
            running -> StatusBig("ARMED", armed = true)
            else -> StatusBig("IDLE")
        }
        if (running) Text("${state.runner.running[key]!!.sent} ${a.unit}", color = p.armed,
            fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 22.sp)
        // Firmware-reported failure (e.g. netcut target not in ARP range): the count
        // stays 0, so show WHY instead of a silent "0 cut".
        if (running) state.runner.running[key]?.error?.let { err ->
            Text("⚠ $err", color = p.warn, fontFamily = com.brucewifi.deck.ui.theme.DeckMono,
                fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }
    } }

    if (running) LiveView(vm, state, key)

    // A device-busy / low-memory refusal means the Bruce is at its radio/DMA limit —
    // don't let the user hammer RETRY; cool down and advise USB instead (§4).
    val busy = state.lastArmError?.let(::isDeviceBusy) == true
    var cooldown by remember(state.lastArmError) { mutableStateOf(if (busy) BUSY_COOLDOWN_S else 0) }
    LaunchedEffect(state.lastArmError) { while (cooldown > 0) { delay(1000); cooldown-- } }

    if (!running && state.lastArmError != null) {
        Text("⚠ ${state.lastArmError}", color = p.armed, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        if (busy) Text("Device at its radio limit — stop other attacks, or switch to USB.",
            color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
    } else if (!running && !ca.ok)
        Text("⚠ ${ca.why}", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp))

    val cooling = busy && cooldown > 0
    val btnText = when {
        running -> "■ STOP"
        cooling -> "WAIT ${cooldown}s"
        state.lastArmError != null -> "↻ RETRY"
        ca.ok -> "▶ ARM"
        else -> "✕ BLOCKED"
    }
    val btnColor = if (running) p.accent else if (ca.ok || (state.lastArmError != null && !cooling)) p.armed else p.dim
    DeckButton(btnText, {
        when {
            running -> vm.toggleArm() // stop
            cooling -> {} // disabled; shouldn't fire
            state.lastArmError != null -> { vm.store.clearArmError(); vm.toggleArm() } // retry
            !ca.ok -> vm.toggleArm() // surfaces the blocked reason as a toast
            a.offensive -> confirmArm = true // destructive RF: confirm first
            else -> vm.toggleArm() // passive capture/detect: arm directly
        }
    }, color = btnColor, enabled = running || ca.ok || (state.lastArmError != null && !cooling))

    if (confirmArm) ArmConfirmDialog(a.title, scopeLine(key, vm.selection),
        onConfirm = { confirmArm = false; vm.toggleArm() }, onDismiss = { confirmArm = false })
}

/** A one-line human summary of what arming will hit, for the confirm dialog. */
private fun scopeLine(key: String, sel: Map<String, Selection>): String {
    val slots = AttackSpec.slotsFor(key)
    if (slots.isEmpty()) return "every access point / channel in range"
    return slots.joinToString("; ") { slot ->
        val s = sel[slot.id]
        when {
            s == null || s.isEmpty -> "${slot.label}: none"
            s.all -> "${slot.label}: ALL"
            slot.kind != TargetKind.DEVICES -> "${slot.label}: ${s.networks.joinToString(", ") { it.ssid.ifBlank { "<hidden>" } }}"
            else -> "${slot.label}: ${s.devices.joinToString(", ") { it.ip.ifBlank { it.mac } }}"
        }
    }
}

@Composable
private fun ArmConfirmDialog(title: String, scope: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val p = BruceTheme.palette
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.fill,
        titleContentColor = p.armed,
        textContentColor = p.fg,
        title = { Text("Arm $title?", fontFamily = com.brucewifi.deck.ui.theme.DeckDisplay) },
        text = { Text("This transmits and will disrupt real devices.\n\nTarget → $scope\n\nAuthorized networks only — confirm you own or may test these.",
            fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 12.sp) },
        confirmButton = { androidx.compose.material3.TextButton(onConfirm) { Text("ARM", color = p.armed) } },
        dismissButton = { androidx.compose.material3.TextButton(onDismiss) { Text("CANCEL", color = p.dim) } },
    )
}

@Composable
private fun LiveView(vm: DeckViewModel, state: DeckState, key: String) {
    val p = BruceTheme.palette
    Panel {
        Column {
            Lbl("Live")
            val rows = liveRows(vm, state, key)
            if (rows.isEmpty()) Text("…", color = p.dim)
            rows.forEach { (left, tag) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(left, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    Text(tag, color = p.armed, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
                }
            }
        }
    }
}

/** A compact generic live view: the selected targets this attack is hitting. */
private fun liveRows(vm: DeckViewModel, state: DeckState, key: String): List<Pair<String, String>> {
    val sel = vm.selection
    val out = mutableListOf<Pair<String, String>>()
    AttackSpec.slotsFor(key).forEach { slot ->
        val s = sel[slot.id] ?: return@forEach
        when {
            s.all -> out += "↳ broadcast → all" to "ALL"
            slot.kind == TargetKind.TEMPLATES -> s.networks.forEach { out += "◫ ${it.ssid}" to "SPAM" }
            slot.kind == TargetKind.NETWORKS -> s.networks.take(4).forEach { out += "◫ ${it.ssid.ifBlank { "<hidden>" }}" to "CH${it.ch}" }
            else -> s.devices.take(4).forEach { out += "⊘ ${it.ip} · ${it.vendor}" to "HIT" }
        }
    }
    if (out.isEmpty()) out += "running" to "${state.runner.running[key]?.sent ?: 0}"
    return out
}

private fun selectionSummary(slot: TargetSlot, sel: Selection): String = when {
    sel.all -> "ALL / BROADCAST"
    slot.kind == TargetKind.TEMPLATES && sel.networks.isNotEmpty() -> sel.networks[0].ssid
    slot.kind == TargetKind.NETWORKS && sel.networks.isNotEmpty() ->
        if (slot.mode == SelectMode.SINGLE) "${sel.networks[0].ssid} · CH${sel.networks[0].ch}"
        else "${sel.networks.size} SSID${if (sel.networks.size > 1) "s" else ""}"
    slot.kind == TargetKind.DEVICES && sel.devices.isNotEmpty() ->
        if (sel.devices.size == 1) sel.devices[0].ip.ifBlank { sel.devices[0].mac } else "${sel.devices.size} devices"
    slot.optional -> "channel only"
    slot.mode == SelectMode.SINGLE -> "tap to select"
    slot.allowAll -> "ALL"
    else -> "none"
}

/** Full-screen reusable multi/single target picker (BUILD_PLAN §8 Target picker). */
@Composable
fun TargetPicker(vm: DeckViewModel, state: DeckState, slot: TargetSlot, onDismiss: () -> Unit) {
    val p = BruceTheme.palette
    val source = AttackSpec.source(slot, state.networks, state.devices, vm.selection)
    var temp by remember { mutableStateOf(vm.selection[slot.id] ?: Selection(all = slot.allowAll)) }

    Column(Modifier.fillMaxSize().background(p.bg.copy(alpha = 0.98f))) {
        Row(Modifier.fillMaxWidth().border(BorderStroke(1.dp, p.line)).padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(slot.label.uppercase(), color = p.primary, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 13.sp,
                fontWeight = FontWeight.Bold)
            TextAction("✕ CLOSE", onDismiss)
        }
        LazyColumn(Modifier.weight(1f).padding(16.dp)) {
            if (slot.allowAll) item {
                PickRow("ALL / BROADCAST", "every target in range", temp.all, single = false) {
                    temp = Selection(all = true)
                }
            }
            items(source) { o ->
                val isDev = slot.kind == TargetKind.DEVICES
                val isTpl = slot.kind == TargetKind.TEMPLATES
                val selected = !temp.all && (
                    (!isDev && temp.networks.any { it.bssid == (o as Network).bssid }) ||
                    (isDev && temp.devices.any { it.mac == (o as Device).mac }))
                val a = if (isDev) (o as Device).let { "${it.ip} · ${it.vendor} · ${it.role}" }
                    else (o as Network).ssid.ifBlank { "<hidden>" }
                val b = when {
                    isDev -> (o as Device).mac
                    isTpl -> AttackSpec.beaconTemplateDesc((o as Network).bssid)
                    else -> (o as Network).let { "${it.bssid} · CH${it.ch} · ${if (it.enc != 0) "WPA2" else "OPEN"}" }
                }
                PickRow(a, b, selected, single = slot.mode == SelectMode.SINGLE) {
                    temp = toggle(temp, slot, o)
                    if (slot.mode == SelectMode.SINGLE) { vm.setSelection(slot.id, temp); onDismiss() }
                }
            }
        }
        Box(Modifier.fillMaxWidth().border(BorderStroke(1.dp, p.line)).padding(16.dp)) {
            DeckButton("CONFIRM", { vm.setSelection(slot.id, temp); onDismiss() })
        }
    }
}

private fun toggle(cur: Selection, slot: TargetSlot, o: Any): Selection {
    if (slot.mode == SelectMode.SINGLE) return if (slot.kind == TargetKind.DEVICES)
        Selection(devices = listOf(o as Device)) else Selection(networks = listOf(o as Network))
    return if (slot.kind == TargetKind.NETWORKS) {
        val n = o as Network
        val has = cur.networks.any { it.bssid == n.bssid }
        cur.copy(all = false, networks = if (has) cur.networks.filterNot { it.bssid == n.bssid } else cur.networks + n)
    } else {
        val d = o as Device
        val has = cur.devices.any { it.mac == d.mac }
        cur.copy(all = false, devices = if (has) cur.devices.filterNot { it.mac == d.mac } else cur.devices + d)
    }
}

@Composable
private fun PickRow(a: String, b: String, selected: Boolean, single: Boolean, onClick: () -> Unit) {
    val p = BruceTheme.palette
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)
        .border(BorderStroke(1.dp, if (selected) p.accent else p.line))
        .background(Brush.verticalGradient(listOf(p.fill, p.bg)))
        .clickable(onClick = onClick).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(end = 10.dp).border(BorderStroke(1.dp, if (selected) p.accent else p.dim)).padding(2.dp)) {
            Text(if (selected) (if (single) "●" else "✓") else " ", color = p.accent, fontSize = 11.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(a, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 12.sp)
            Text(b, color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
        }
    }
}
