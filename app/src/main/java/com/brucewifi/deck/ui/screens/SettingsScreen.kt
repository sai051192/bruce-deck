package com.brucewifi.deck.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brucewifi.deck.DeckViewModel
import com.brucewifi.deck.core.DeckState
import com.brucewifi.deck.core.ThemeName
import com.brucewifi.protocol.LinkKind
import com.brucewifi.deck.ui.Lbl
import com.brucewifi.deck.ui.Panel
import com.brucewifi.deck.ui.ScreenHeader
import com.brucewifi.deck.ui.SectionLabel
import com.brucewifi.deck.ui.VSpace
import com.brucewifi.deck.ui.Val
import com.brucewifi.deck.ui.WarnBanner
import com.brucewifi.deck.ui.theme.BruceTheme

@Composable
fun SettingsScreen(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    ScreenHeader("Settings", "Deck Config")

    Panel { SettingRow("Theme", "neon ·/· phosphor") {
        Row {
            SegButton("NEON", state.theme == ThemeName.NEON) { vm.setTheme(ThemeName.NEON) }
            SegButton("PHOSPHOR", state.theme == ThemeName.PHOSPHOR) { vm.setTheme(ThemeName.PHOSPHOR) }
        }
    } }

    Panel { Column {
        SettingRow("Transport", "prefer for connection") {
            Row {
                SegButton("USB", state.preferredKind == LinkKind.USB) { vm.setPreferred(LinkKind.USB) }
                SegButton("BLE", state.preferredKind == LinkKind.BLE) { vm.setPreferred(LinkKind.BLE) }
            }
        }
        VSpace(6)
        Text("Capture features (sniffer, handshake) are reliable only over USB — BLE shares the radio.",
            color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
    } }

    Panel { Column {
        Val("Enable BLE API on device")
        Text("On the Bruce: Config → Advanced → Toggle BLE API. Off by default.",
            color = p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
    } }

    WarnBanner("Authorized security testing only")
    SectionLabel("Bruce Deck · v1.0.0")
}

@Composable
private fun SettingRow(title: String, sub: String, control: @Composable () -> Unit) {
    val p = BruceTheme.palette
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Val(title); Lbl(sub) }
        control()
    }
}

@Composable
private fun SegButton(text: String, on: Boolean, onClick: () -> Unit) {
    val p = BruceTheme.palette
    Text(text, color = if (on) p.bg else p.dim, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp, letterSpacing = 1.sp,
        modifier = Modifier.border(BorderStroke(1.dp, p.line)).background(if (on) p.primary else Color.Transparent)
            .clickable(onClick = onClick).padding(10.dp, 7.dp))
}
