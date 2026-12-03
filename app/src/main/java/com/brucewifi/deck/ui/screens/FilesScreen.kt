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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brucewifi.deck.DeckViewModel
import com.brucewifi.deck.Route
import com.brucewifi.deck.core.DeckState
import com.brucewifi.protocol.SdFile
import com.brucewifi.deck.ui.DeckButton
import com.brucewifi.deck.ui.Lbl
import com.brucewifi.deck.ui.Panel
import com.brucewifi.deck.ui.ScreenHeader
import com.brucewifi.deck.ui.TextAction
import com.brucewifi.deck.ui.VSpace
import com.brucewifi.deck.ui.theme.BruceTheme

@Composable
fun FilesScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    var path by remember { mutableStateOf("/") }
    var listing by remember { mutableStateOf<List<SdFile>>(emptyList()) }

    androidx.compose.runtime.LaunchedEffect(path, vm.editorPath) { listing = vm.store.listFiles(path) }

    ScreenHeader("SD Files", "Browse · Edit · Upload") { TextAction("‹ HOME", { vm.go(Route.Home) }) }

    // breadcrumb
    Text("sd: $path", color = p.primary, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp,
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp))

    // SD capacity meter
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Lbl("SD CARD · ${state.sd.usedPct}% used")
        Text(if (state.sd.full) "FULL" else "${state.sd.freePct}% free",
            color = if (state.sd.full) p.armed else p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
    }
    Box(Modifier.fillMaxWidth().height(8.dp).border(BorderStroke(1.dp, p.line)).background(p.bg)) {
        Box(Modifier.fillMaxWidth(state.sd.usedPct / 100f).fillMaxSize()
            .background(if (state.sd.full || state.sd.usedPct > 88) p.armed else p.primary))
    }
    VSpace(10)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("${listing.size} ITEMS", color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
        TextAction("⇧ UPLOAD", { if (state.sd.full) vm.toast("SD full — free space to upload") else vm.toast("Uploaded") })
    }
    if (state.sd.full) com.brucewifi.deck.ui.WarnBanner("SD card full · delete files to free space")

    Panel {
        Column {
            if (path != "/") FileRow("↩", "..", "dir", p.primary) { path = path.substringBeforeLast('/').ifEmpty { "/" } }
            listing.forEach { f ->
                if (f.dir) FileRow("▸", "${f.name}/", "dir", p.primary) { path = (if (path == "/") "" else path) + "/" + f.name }
                else FileRow(if (f.type == "pcap") "≋" else "✎", f.name, f.size, p.primary) {
                    if (f.type == "pcap") vm.toast("pcap — export or crack from Results")
                    else vm.openEditor((if (path == "/") "" else path) + "/" + f.name)
                }
            }
        }
    }
}

@Composable
private fun FileRow(icon: String, name: String, size: String, iconColor: Color, onClick: () -> Unit) {
    val p = BruceTheme.palette
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(icon, color = iconColor, fontSize = 15.sp, modifier = Modifier.padding(end = 10.dp))
        Text(name, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(size, color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
    }
}

@Composable
fun FileEditor(path: String, text: String, onChange: (String) -> Unit, onSave: () -> Unit, onCancel: () -> Unit) {
    val p = BruceTheme.palette
    Column(Modifier.fillMaxSize().background(p.bg.copy(alpha = 0.99f))) {
        Row(Modifier.fillMaxWidth().border(BorderStroke(1.dp, p.line)).padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column { Lbl("Editing"); Text(path, color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 13.sp) }
            TextAction("✕", onCancel)
        }
        BasicTextField(text, onChange, modifier = Modifier.weight(1f).fillMaxWidth().background(p.bg).padding(14.dp),
            textStyle = TextStyle(color = p.fg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 12.sp), cursorBrush = SolidColor(p.primary))
        Row(Modifier.fillMaxWidth().border(BorderStroke(1.dp, p.line)).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { DeckButton("SAVE", onSave) }
            Box(Modifier.weight(1f)) { DeckButton("CANCEL", onCancel, color = p.dim) }
        }
    }
}
