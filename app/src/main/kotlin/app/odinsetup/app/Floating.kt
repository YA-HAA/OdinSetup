package app.odinsetup.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.sin

/** Une forme flottante : un glyphe (ou une lettre dans un rond) et sa couleur. */
private class Glyph(val text: String, val color: Color, val ring: Boolean)

private fun glyphsFor(system: String, accent: Color): List<Glyph> = when (system) {
    // PlayStation : ○ ✕ △ □ aux couleurs de la manette.
    "psx", "ps2", "ps3", "psp", "psvita" -> listOf(
        Glyph("○", Color(0xFFE8556A), false), Glyph("✕", Color(0xFF5B9BFF), false), Glyph("△", Color(0xFF4CD5A0), false), Glyph("□", Color(0xFFE08BD1), false),
    )
    // Nintendo : boutons A B X Y.
    "nes", "snes", "n64", "gb", "gbc", "gba", "nds", "n3ds", "gc", "wii", "wiiu", "switch" -> listOf(
        Glyph("A", Color(0xFFE8556A), true), Glyph("B", Color(0xFFF2C94C), true), Glyph("X", Color(0xFF5B9BFF), true), Glyph("Y", Color(0xFF4CD5A0), true),
    )
    // Sega : boutons A B C.
    "megadrive", "mastersystem", "gamegear", "saturn", "dreamcast" -> listOf(
        Glyph("A", Color(0xFFE8556A), true), Glyph("B", Color(0xFFF2C94C), true), Glyph("C", Color(0xFF5B9BFF), true),
    )
    else -> listOf(Glyph("○", accent, false), Glyph("△", accent, false), Glyph("□", accent, false), Glyph("✕", accent, false))
}

/**
 * Fond d'ambiance de l'étagère : boutons de manette de la console qui dérivent lentement, et/ou son logo (très pâle).
 * [mode] : « none », « buttons », « logo » ou « mix ». La boucle est sans à-coup, indépendante de l'échelle d'animation du système.
 */
@Composable
internal fun FloatingBackground(system: String, mode: String, logo: String?, accent: Color) {
    if (mode == "none") return
    // Lue dans les calques seulement, trente fois par seconde : le fond flotte sans recomposer l'écran.
    val clock = rememberClock(90000, fps = 30)
    val glyphs = glyphsFor(system, accent)
    val showButtons = mode == "buttons" || mode == "mix" || logo == null
    val logoCount = when { logo == null -> 0; mode == "logo" -> 4; mode == "mix" -> 2; else -> 0 }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight
        if (showButtons) for (i in 0 until 14) {
            val g = glyphs[i % glyphs.size]
            val sz = (26 + (i % 4) * 8).dp
            val dir = if (i % 2 == 0) 1f else -1f
            Box(
                Modifier.size(sz).graphicsLayer {
                    val t = clock.value
                    val x = ((i * 0.618f) + t * (1 + i % 3)) % 1f
                    val y = ((i * 0.382f) + t * (1 + (i + 1) % 2)) % 1f
                    val a = (sin(PI * x) * sin(PI * y)).toFloat().coerceIn(0f, 1f)
                    translationX = x * w.toPx() - sz.toPx() / 2f; translationY = y * h.toPx() - sz.toPx() / 2f
                    rotationZ = t * 360f * dir * (1 + i % 2); alpha = 0.34f * a
                }.then(if (g.ring) Modifier.border(BorderStroke(2.dp, g.color), CircleShape) else Modifier),
                contentAlignment = Alignment.Center,
            ) { Text(g.text, color = g.color, fontSize = (sz.value * (if (g.ring) 0.5f else 0.9f)).sp, fontWeight = FontWeight.Bold) }
        }
        if (logo != null) for (i in 0 until logoCount) {
            AsyncImage(
                java.io.File(logo), null,
                modifier = Modifier.size(220.dp).graphicsLayer {
                    val t = clock.value
                    val x = ((i * 0.37f) + t * (1 + i % 2)) % 1f
                    val y = (0.15f + i * 0.28f + sin(2.0 * PI * (t + i * 0.25)).toFloat() * 0.04f) % 1f
                    val a = sin(PI * x).toFloat().coerceIn(0f, 1f)
                    translationX = x * (w.toPx() + 440.dp.toPx()) - 330.dp.toPx(); translationY = y * h.toPx() - 110.dp.toPx(); alpha = 0.10f * a },
                imageLoader = svgLoader(), contentScale = ContentScale.Fit,
            )
        }
    }
}
