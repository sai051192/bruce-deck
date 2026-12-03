package com.brucewifi.deck.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brucewifi.deck.ui.theme.BrucePalette
import com.brucewifi.deck.ui.theme.BruceTheme

/**
 * The cyberpunk component vocabulary — each maps to a CSS class in
 * docs/ui-mock.html (.panel, .tile, .lbl, .warn, .btn, .chip, .bars …). Styling
 * reads the active [BrucePalette] so both themes + the armed red are respected.
 */

private val Mono = com.brucewifi.deck.ui.theme.DeckMono

@Composable fun pal(): BrucePalette = BruceTheme.palette

/** `.panel` — angled-corner bordered container with the fill→bg gradient. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    glow: Boolean = false,
    content: @Composable () -> Unit,
) {
    val p = pal()
    val shape = CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp)
    Box(
        modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .clip(shape)
            .border(BorderStroke(1.dp, p.line), shape)
            .background(Brush.verticalGradient(listOf(p.fill, p.bg)))
            .padding(14.dp),
    ) { content() }
}

/** `.lbl` — tiny uppercase dim label. */
@Composable
fun Lbl(text: String, modifier: Modifier = Modifier, color: Color = pal().dim) =
    Text(text.uppercase(), modifier, color = color, fontFamily = Mono, fontSize = 10.sp, letterSpacing = 2.sp)

/** `.val` — primary-weight value text. */
@Composable
fun Val(text: String, modifier: Modifier = Modifier, color: Color = pal().fg, mono: Boolean = false) =
    Text(text, modifier, color = color, fontFamily = Mono, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** `.sectitle` — section divider label. */
@Composable
fun SectionLabel(text: String) {
    Text("// $text".uppercase(), color = pal().dim, fontFamily = Mono, fontSize = 10.sp,
        letterSpacing = 2.sp, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
}

/** Screen title header (`.hd h1` + sub). */
@Composable
fun ScreenHeader(title: String, sub: String, trailing: @Composable (() -> Unit)? = null) {
    val p = pal()
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title.uppercase(), color = p.primary, fontFamily = com.brucewifi.deck.ui.theme.DeckDisplay,
                fontWeight = FontWeight.Bold, fontSize = 16.sp, letterSpacing = 2.sp)
            Text(sub.uppercase(), color = p.dim, fontFamily = Mono, fontSize = 10.sp, letterSpacing = 1.sp)
        }
        trailing?.invoke()
    }
}

/** `.back` — accent text action (back / inline buttons). */
@Composable
fun TextAction(text: String, onClick: () -> Unit, color: Color = pal().accent) {
    Text(text, color = color, fontFamily = Mono, fontSize = 12.sp, letterSpacing = 1.sp,
        modifier = Modifier.clickable(onClick = onClick).padding(4.dp))
}

/** `.warn` — offensive / authorized-only banner. */
@Composable
fun WarnBanner(text: String) {
    val p = pal()
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp)
        .border(BorderStroke(1.dp, p.armed), RoundedCornerShape(1.dp))
        .background(p.armed.copy(alpha = 0.06f)).padding(8.dp, 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("⚠  ${text.uppercase()}", color = p.armed, fontFamily = Mono, fontSize = 10.sp, letterSpacing = 1.sp)
    }
}

/** `.chip` / `.chip.on`. */
@Composable
fun Chip(text: String, on: Boolean) {
    val p = pal()
    Text(text.uppercase(), color = if (on) p.primary else p.dim, fontFamily = Mono, fontSize = 10.sp,
        letterSpacing = 1.sp,
        modifier = Modifier.border(BorderStroke(1.dp, if (on) p.primary else p.line)).padding(8.dp, 3.dp))
}

/** `.btn` family — full-width action button. */
@Composable
fun DeckButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = pal().primary,
    enabled: Boolean = true,
) {
    val shape = CutCornerShape(topStart = 8.dp, bottomEnd = 8.dp)
    Box(
        modifier.fillMaxWidth().padding(top = 12.dp).clip(shape)
            .border(BorderStroke(1.dp, if (enabled) color else pal().dim), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text.uppercase(), color = if (enabled) color else pal().dim, fontFamily = Mono,
            fontSize = 13.sp, letterSpacing = 3.sp)
    }
}

/** `.bars` — 4-bar RSSI indicator. */
@Composable
fun RssiBars(rssi: Int) {
    val p = pal()
    val active = when { rssi > -60 -> 4; rssi > -70 -> 3; rssi > -80 -> 2; else -> 1 }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 0 until 4) {
            Box(Modifier.width(3.dp).height((4 + i * 3).dp)
                .background(if (i < active) p.primary else p.dim))
        }
    }
}

/** `.status-big` — the big IDLE / N ARMED / LINK LOST status word. */
@Composable
fun StatusBig(text: String, armed: Boolean = false, error: Boolean = false) {
    val p = pal()
    val c = when { error -> p.armed; armed -> p.armed; else -> p.primary }
    Text(text.uppercase(), color = c, fontFamily = com.brucewifi.deck.ui.theme.DeckDisplay,
        fontWeight = FontWeight.Bold, fontSize = 18.sp, letterSpacing = 3.sp)
}

/** A label/value row (`.row`). */
@Composable
fun KvRow(label: String, value: String, valueColor: Color = pal().fg) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Lbl(label)
        Val(value, color = valueColor, mono = true)
    }
}

/** Icon-only control with a required content description (a11y floor, §10). */
@Composable
fun IconGlyph(glyph: String, desc: String, color: Color = pal().primary, size: Int = 16) {
    Text(glyph, color = color, fontSize = size.sp,
        modifier = Modifier.semantics { contentDescription = desc })
}

@Composable fun VSpace(h: Int) = Spacer(Modifier.height(h.dp))
@Composable fun HSpace(w: Int) = Spacer(Modifier.width(w.dp))
