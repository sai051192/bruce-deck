package com.brucewifi.deck.ui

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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brucewifi.deck.DeckViewModel
import com.brucewifi.deck.Route
import com.brucewifi.deck.core.ThemeName
import com.brucewifi.deck.core.DeckState
import com.brucewifi.deck.ui.screens.AttackControlScreen
import com.brucewifi.deck.ui.screens.AttacksScreen
import com.brucewifi.deck.ui.screens.ConnectOverlay
import com.brucewifi.deck.ui.screens.FilesScreen
import com.brucewifi.deck.ui.screens.HomeScreen
import com.brucewifi.deck.ui.screens.MiscScreens
import com.brucewifi.deck.ui.screens.ResultsScreens
import com.brucewifi.deck.ui.screens.SettingsScreen
import com.brucewifi.deck.ui.screens.TargetsScreen
import com.brucewifi.deck.ui.theme.BruceTheme

/** Root composable: themes, hosts the active screen, the tab bar, the link-lost
 *  banner and the connect overlay. One scrollable content column per screen. */
@Composable
fun DeckApp(vm: DeckViewModel) {
    val state by vm.state.collectAsState()
    BruceTheme(themeName = if (state.theme == ThemeName.PHOSPHOR) ThemeName.PHOSPHOR else ThemeName.NEON) {
        val p = BruceTheme.palette
        Box(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        if (state.link is com.brucewifi.protocol.LinkState.Lost) LinkLostBanner(vm)
                        ScreenContent(vm, state)
                    }
                }
                if (vm.route != Route.Connect) TabBar(vm, state)
            }
            if (vm.route == Route.Connect) ConnectOverlay(vm)
            // Root-level overlays (must sit outside the screen's vertical scroll).
            vm.pickerSlot?.let { slot ->
                com.brucewifi.deck.ui.screens.TargetPicker(vm, state, slot, onDismiss = { vm.closePicker() })
            }
            vm.editorPath?.let { path ->
                com.brucewifi.deck.ui.screens.FileEditor(path, vm.editorText,
                    onChange = { vm.editEditorText(it) }, onSave = { vm.saveEditor() }, onCancel = { vm.closeEditor() })
            }
            ToastHost(vm)
        }
    }
}

@Composable
private fun ScreenContent(vm: DeckViewModel, state: DeckState) {
    when (vm.route) {
        Route.Home, Route.Connect -> HomeScreen(vm, state)
        Route.Targets -> TargetsScreen(vm, state)
        Route.Attacks -> AttacksScreen(vm, state)
        Route.AttackControl -> AttackControlScreen(vm, state)
        Route.Results, Route.Credentials, Route.Handshakes, Route.Hosts, Route.Activity -> ResultsScreens(vm, state)
        Route.Files -> FilesScreen(vm, state)
        Route.Settings -> SettingsScreen(vm, state)
        Route.Ap, Route.Mac, Route.Saved, Route.NetworkDossier -> MiscScreens(vm, state)
    }
}

@Composable
private fun LinkLostBanner(vm: DeckViewModel) {
    val p = BruceTheme.palette
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)
        .border(BorderStroke(1.dp, p.armed)).background(p.armed.copy(alpha = 0.1f)).padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("⚠ LINK LOST · Bruce disconnected", color = p.armed, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp)
        Box(Modifier.background(p.armed).clickable { vm.store.reconnect() }.padding(10.dp, 6.dp)) {
            Text("RECONNECT", color = p.bg, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 10.sp)
        }
    }
}

@Composable
private fun TabBar(vm: DeckViewModel, state: DeckState) {
    val p = BruceTheme.palette
    val tabs = listOf(
        Triple("home", DeckIcons.Home, Route.Home),
        Triple("targets", DeckIcons.Targets, Route.Targets),
        Triple("attacks", DeckIcons.Attacks, Route.Attacks),
        Triple("results", DeckIcons.Results, Route.Results),
        Triple("settings", DeckIcons.Settings, Route.Settings),
    )
    Row(Modifier.fillMaxWidth().border(BorderStroke(1.dp, p.line))
        .background(Brush.verticalGradient(listOf(p.bg, p.bg)))) {
        tabs.forEach { (tab, icon, route) ->
            val selected = vm.route.tab == tab
            Column(Modifier.weight(1f).clickable { vm.go(route) }.padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.TopEnd) {
                    androidx.compose.material3.Icon(icon, tab, tint = if (selected) p.primary else p.dim,
                        modifier = Modifier.size(18.dp))
                    if (tab == "attacks" && state.runningCount > 0) {
                        Text("${state.runningCount}", color = p.bg, fontSize = 8.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.background(p.armed).padding(horizontal = 3.dp))
                    }
                }
                Text(tab.uppercase(), color = if (selected) p.primary else p.dim,
                    fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 9.sp, letterSpacing = 1.sp)
            }
        }
    }
}

@Composable
private fun ToastHost(vm: DeckViewModel) {
    val p = BruceTheme.palette
    val msg by vm.toasts.collectAsState(initial = null)
    val show = remember_toast(msg)
    if (show != null) {
        Box(Modifier.fillMaxSize().padding(bottom = 86.dp, start = 16.dp, end = 16.dp),
            contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxWidth().background(p.bg).border(BorderStroke(1.dp, p.primary)).padding(10.dp)) {
                Text(show, color = p.primary, fontFamily = com.brucewifi.deck.ui.theme.DeckMono, fontSize = 11.sp)
            }
        }
    }
}

/** Keeps a toast visible for ~2.2s then clears it. */
@Composable
private fun remember_toast(msg: String?): String? {
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(msg) {
        if (msg != null) { shown = msg; kotlinx.coroutines.delay(2200); shown = null }
    }
    return shown
}
