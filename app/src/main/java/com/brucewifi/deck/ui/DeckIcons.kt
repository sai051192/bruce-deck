package com.brucewifi.deck.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Bruce Deck's single-stroke icon set (BUILD_PLAN §10 — replaces the mock's
 * Unicode glyphs). Each is a 24×24 `ImageVector` drawn as an open stroke (no
 * fill), so `Icon(..., tint = …)` recolors it to the active theme/armed color.
 * One consistent stroke weight + round caps gives the family its look.
 */
object DeckIcons {
    private fun icon(name: String, body: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black), // recolored by Icon's tint
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = body,
            )
        }.build()

    // --- navigation ------------------------------------------------------
    /** Home — a hexagon node. */
    val Home = icon("home") {
        moveTo(12f, 3f); lineTo(20f, 7.5f); lineTo(20f, 16.5f); lineTo(12f, 21f)
        lineTo(4f, 16.5f); lineTo(4f, 7.5f); close(); moveTo(12f, 3f); lineTo(12f, 12f)
    }
    /** Targets — a crosshair. */
    val Targets = icon("targets") {
        moveTo(12f, 4f); verticalLineTo(8f); moveTo(12f, 16f); verticalLineTo(20f)
        moveTo(4f, 12f); horizontalLineTo(8f); moveTo(16f, 12f); horizontalLineTo(20f)
        moveTo(12f, 8.5f); arcToRelative(3.5f, 3.5f, 0f, true, true, -0.01f, 0f); close()
    }
    /** Attacks — a lightning bolt. */
    val Attacks = icon("attacks") {
        moveTo(13.5f, 3f); lineTo(6f, 13f); lineTo(11f, 13f); lineTo(10.5f, 21f)
        lineTo(18f, 11f); lineTo(13f, 11f); close()
    }
    /** Results — a stacked list / records. */
    val Results = icon("results") {
        moveTo(5f, 6f); horizontalLineTo(19f); moveTo(5f, 12f); horizontalLineTo(19f)
        moveTo(5f, 18f); horizontalLineTo(19f)
        moveTo(3.5f, 6f); horizontalLineTo(3.51f); moveTo(3.5f, 12f); horizontalLineTo(3.51f)
        moveTo(3.5f, 18f); horizontalLineTo(3.51f)
    }
    /** Settings — a gear (octagon + hub). */
    val Settings = icon("settings") {
        moveTo(12f, 4f); lineTo(14f, 5f); lineTo(16.5f, 4.5f); lineTo(17f, 7f); lineTo(19f, 9f)
        lineTo(18f, 11f); lineTo(19f, 13f); lineTo(17f, 15f); lineTo(16.5f, 17.5f); lineTo(14f, 18f)
        lineTo(12f, 20f); lineTo(10f, 18f); lineTo(7.5f, 17.5f); lineTo(7f, 15f); lineTo(5f, 13f)
        lineTo(6f, 11f); lineTo(5f, 9f); lineTo(7f, 7f); lineTo(7.5f, 4.5f); lineTo(10f, 5f); close()
        moveTo(12f, 9.5f); arcToRelative(2.5f, 2.5f, 0f, true, true, -0.01f, 0f); close()
    }

    // --- home tiles ------------------------------------------------------
    /** Files — an SD / folder. */
    val Files = icon("files") {
        moveTo(4f, 6f); horizontalLineTo(10f); lineTo(12f, 8f); horizontalLineTo(20f)
        verticalLineTo(18f); horizontalLineTo(4f); close()
    }
    /** AP mode — broadcast arcs from a point. */
    val Ap = icon("ap") {
        moveTo(12f, 15f); arcToRelative(1.4f, 1.4f, 0f, true, true, -0.01f, 0f); close()
        moveTo(8.5f, 11.5f); arcToRelative(5f, 5f, 0f, false, true, 7f, 0f)
        moveTo(6f, 9f); arcToRelative(8.5f, 8.5f, 0f, false, true, 12f, 0f)
    }
    /** MAC tools — an identity hash. */
    val Mac = icon("mac") {
        moveTo(9f, 4f); lineTo(7f, 20f); moveTo(17f, 4f); lineTo(15f, 20f)
        moveTo(5f, 9f); horizontalLineTo(19f); moveTo(5f, 15f); horizontalLineTo(19f)
    }
    /** Saved nets — a bookmark. */
    val Saved = icon("saved") {
        moveTo(7f, 4f); horizontalLineTo(17f); verticalLineTo(20f); lineTo(12f, 16f)
        lineTo(7f, 20f); close()
    }

    // --- domain ----------------------------------------------------------
    /** A network — wifi arcs. */
    val Network = icon("network") {
        moveTo(12f, 18f); arcToRelative(1.2f, 1.2f, 0f, true, true, -0.01f, 0f); close()
        moveTo(9f, 14.5f); arcToRelative(4.2f, 4.2f, 0f, false, true, 6f, 0f)
        moveTo(6.5f, 11.5f); arcToRelative(7.8f, 7.8f, 0f, false, true, 11f, 0f)
    }
    /** A host/device — a monitor. */
    val Device = icon("device") {
        moveTo(4f, 5f); horizontalLineTo(20f); verticalLineTo(15f); horizontalLineTo(4f); close()
        moveTo(9f, 19f); horizontalLineTo(15f); moveTo(12f, 15f); verticalLineTo(19f)
    }
    /** Stop — a square. */
    val Stop = icon("stop") {
        moveTo(6f, 6f); horizontalLineTo(18f); verticalLineTo(18f); horizontalLineTo(6f); close()
    }
    /** An offensive/armed feature — a bolt in a ring (default attack-tile icon). */
    val Offensive = icon("offensive") {
        moveTo(12f, 3.5f); arcToRelative(8.5f, 8.5f, 0f, true, true, -0.01f, 0f); close()
        moveTo(13f, 7.5f); lineTo(9.5f, 12.5f); lineTo(12f, 12.5f); lineTo(11f, 16.5f)
        lineTo(14.5f, 11.5f); lineTo(12f, 11.5f); close()
    }
    /** A passive capture/detect feature — concentric waves. */
    val Capture = icon("capture") {
        moveTo(4f, 12f); horizontalLineTo(7f); lineTo(9f, 7f); lineTo(12f, 17f); lineTo(15f, 10f)
        lineTo(16.5f, 12f); horizontalLineTo(20f)
    }

    /** Icon for an attack catalog key (offensive bolt vs. passive capture wave). */
    fun forAttack(key: String): ImageVector =
        if (key in setOf("sniffer", "handshake", "jam_detect")) Capture else Offensive
}
