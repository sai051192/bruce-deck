package com.brucewifi.deck.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.brucewifi.deck.R
import com.brucewifi.deck.core.ThemeName

/**
 * Two in-app themes (BUILD_PLAN §10): neon (cyan/magenta) and phosphor
 * (green/amber), switchable in Settings. `armed` red is theme-independent for
 * offensive/running state. Modeled as a custom palette (more tokens than a
 * Material ColorScheme needs) plus a derived Material3 scheme.
 *
 * Fonts are bundled (§10): JetBrains Mono for body, Orbitron for display headings.
 * [ThemeName] lives in `core` so the state/tests can hold it without Compose.
 */
/** JetBrains Mono — the committed terminal brief, used for all body/mono text. */
val DeckMono = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
)

/** Orbitron (variable) — the display face for screen titles + status words. */
val DeckDisplay = FontFamily(
    Font(R.font.orbitron, FontWeight.Bold),
    Font(R.font.orbitron, FontWeight.ExtraBold),
)
data class BrucePalette(
    val bg: Color,
    val fill: Color,
    val panel: Color,
    val primary: Color,
    val accent: Color,
    val warn: Color,
    val fg: Color,
    val dim: Color,
    val line: Color,
    val glow: Color,
    val armed: Color,
)

val NeonPalette = BrucePalette(
    bg = Color(0xFF0A0A0F),
    fill = Color(0xFF0E0F16),
    panel = Color(0x0900F0FF),
    primary = Color(0xFF00F0FF),
    accent = Color(0xFFFF2A6D),
    warn = Color(0xFFFCEE09),
    fg = Color(0xFFC9D2D9),
    dim = Color(0xFF6D828D),
    line = Color(0x6100F0FF),
    glow = Color(0x4700F0FF),
    armed = Color(0xFFFF003C),
)

val PhosphorPalette = BrucePalette(
    bg = Color(0xFF050A05),
    fill = Color(0xFF071007),
    panel = Color(0x0A39FF14),
    primary = Color(0xFF39FF14),
    accent = Color(0xFFFFB000),
    warn = Color(0xFFFFB000),
    fg = Color(0xFF9DE39D),
    dim = Color(0xFF578557),
    line = Color(0x5239FF14),
    glow = Color(0x4339FF14),
    armed = Color(0xFFFF003C),
)

fun paletteFor(name: ThemeName): BrucePalette =
    if (name == ThemeName.PHOSPHOR) PhosphorPalette else NeonPalette

val LocalBrucePalette = staticCompositionLocalOf { NeonPalette }

/** Convenience accessor: `BruceTheme.palette` inside composables. */
object BruceTheme {
    val palette: BrucePalette
        @Composable get() = LocalBrucePalette.current
}

private fun typographyFor(p: BrucePalette) = Typography().run {
    val base = TextStyle(fontFamily = DeckMono, color = p.fg)
    copy(
        bodyLarge = base.copy(fontSize = 14.sp),
        bodyMedium = base.copy(fontSize = 13.sp),
        bodySmall = base.copy(fontSize = 11.sp, color = p.dim),
        titleLarge = base.copy(fontFamily = DeckDisplay, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.primary),
        labelLarge = base.copy(fontSize = 12.sp, letterSpacing = 2.sp),
        labelSmall = base.copy(fontSize = 10.sp, letterSpacing = 1.sp, color = p.dim),
    )
}

@Composable
fun BruceTheme(
    themeName: ThemeName = ThemeName.NEON,
    content: @Composable () -> Unit,
) {
    val palette = paletteFor(themeName)
    val scheme = darkColorScheme(
        primary = palette.primary,
        onPrimary = Color.Black,
        secondary = palette.accent,
        error = palette.armed,
        background = palette.bg,
        onBackground = palette.fg,
        surface = palette.bg,
        onSurface = palette.fg,
    )
    CompositionLocalProvider(LocalBrucePalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = typographyFor(palette), content = content)
    }
}

/** Marks that a dark surface is wanted even if the system is in light mode. */
@Composable
fun systemIsDark(): Boolean = isSystemInDarkTheme()
