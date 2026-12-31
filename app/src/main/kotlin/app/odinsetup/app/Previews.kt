package app.odinsetup.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.odinsetup.autosetup.AspectChoice
import app.odinsetup.autosetup.ConfirmButton
import app.odinsetup.autosetup.MenuTheme
import app.odinsetup.autosetup.ShaderChoice
import app.odinsetup.autosetup.UpscaleLevel
import kotlin.math.PI
import kotlin.math.sin

private val Frame = Color(0xFF1B1B1F)
private val Accent = Color(0xFF6EA8FF)

@Composable
private fun PreviewCard(title: String, caption: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF101014))
            .border(1.dp, Color(0xFF2A2A31), RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = Accent)
        content()
        Text(caption, style = MaterialTheme.typography.bodySmall, color = Color(0xFFB0B0BA))
    }
}

// 1 — Ratio d'écran ------------------------------------------------------------------------------
@Composable
fun AspectPreview(aspect: AspectChoice) {
    val stretch = aspect == AspectChoice.STRETCH_16_9
    val frac by animateFloatAsState(if (stretch) 1f else 0.75f, tween(500), label = "aspect")
    PreviewCard(
        "Ratio d'écran", if (stretch) "16:9 plein écran : l'image est étirée (le rond devient ovale)." else "4:3 fidèle : bandes noires sur les côtés, image non déformée.",
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
            drawRect(Color.Black)
            val w = size.width * frac
            val left = (size.width - w) / 2f
            drawRect(Brush.verticalGradient(listOf(Color(0xFF3A7BD5), Color(0xFF00D2FF))), Offset(left, 0f), Size(w, size.height))
            // contenu dessiné en 4:3 puis étiré à la largeur courante : le rond devient un ovale
            val d = size.height * 0.5f
            val ovalW = d * (w / (size.height * 4f / 3f))
            drawOval(Color(0xFFFFD54F), Offset(left + (w - ovalW) / 2f, (size.height - d) / 2f), Size(ovalW, d))
            drawRect(Color(0xFF2E7D32), Offset(left, size.height * 0.85f), Size(w, size.height * 0.15f))
        }
    }
}

// 2 — Disposition des boutons --------------------------------------------------------------------
@Composable
fun ButtonsPreview(confirm: ConfirmButton) {
    val east = confirm == ConfirmButton.EAST
    PreviewCard(
        "Disposition des boutons",
        if (east) "Valider = bouton de droite (style Nintendo) · Retour = bouton du bas." else "Valider = bouton du bas (style Xbox) · Retour = bouton de droite.",
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(2.4f)) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.height * 0.2f
            val off = size.height * 0.32f
            val ok = Color(0xFF43A047)
            val back = Color(0xFFE53935)
            val idle = Color(0xFF3A3A44)
            fun btn(center: Offset, color: Color) {
                drawCircle(color, r, center)
                drawCircle(Color.White.copy(alpha = 0.25f), r, center, style = Stroke(2f))
            }
            // Y haut, X gauche, B droite, A bas (lettres Xbox)
            btn(c + Offset(0f, -off), idle)
            btn(c + Offset(-off, 0f), idle)
            btn(c + Offset(off, 0f), if (east) ok else back)
            btn(c + Offset(0f, off), if (east) back else ok)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Text("Y haut · X gauche · B droite · A bas      ", fontSize = 11.sp, color = Color(0xFFB0B0BA))
            Text("■ Valider", color = Color(0xFF43A047), fontSize = 11.sp)
            Text("   ■ Retour", color = Color(0xFFE53935), fontSize = 11.sp)
        }
    }
}

// 3 — Shaders avant / après ----------------------------------------------------------------------
private val sprite = listOf(
    "................",
    "....KKKKKKKK....",
    "...KRRRRRRRRK...",
    "..KRRRRRRRRRRK..",
    "..KRRWWRRWWRRK..",
    "..KRWWKRRWWKRK..",
    "..KRRRRRRRRRRK..",
    "..KRRRKKKKRRRK..",
    "...KRRRRRRRRK...",
    "....KKKKKKKK....",
    "...KBBBBBBBBK...",
    "..KBBBBBBBBBBK..",
    "..KBBKBBBBKBBK..",
    "..KBBKBBBBKBBK..",
    "...KK......KK...",
    "................",
)

private fun spriteColor(ch: Char): Color = when (ch) {
    'K' -> Color(0xFF1A1A2E); 'R' -> Color(0xFFE94560); 'W' -> Color(0xFFF1F1F1); 'B' -> Color(0xFF3F72AF)
    else -> Color(0xFF0F3460)
}

private fun buildSpriteBitmap(): ImageBitmap {
    val bmp = ImageBitmap(16, 16)
    val canvas = androidx.compose.ui.graphics.Canvas(bmp)
    val paint = Paint()
    sprite.forEachIndexed { y, row -> row.forEachIndexed { x, ch -> paint.color = spriteColor(ch); canvas.drawRect(x.toFloat(), y.toFloat(), x + 1f, y + 1f, paint) } }
    return bmp
}

@Composable
fun ShaderPreview(shader: ShaderChoice) {
    var split by remember { mutableFloatStateOf(0.5f) }
    val bmp = remember { buildSpriteBitmap() }
    PreviewCard(
        "Shader RetroArch : avant / après",
        "Aperçu illustratif (sprite 16×16), pas une capture RetroArch. Glisse le curseur (ou D-pad) : gauche = pixels bruts, droite = ${shader.label}.",
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(2f).clip(RoundedCornerShape(8.dp))) {
            val side = size.height
            val left = (size.width - side) / 2f
            fun drawSprite(smooth: Boolean) = drawImage(
                bmp, IntOffset.Zero, IntSize(16, 16), IntOffset(left.toInt(), 0), IntSize(side.toInt(), side.toInt()),
                filterQuality = if (smooth) FilterQuality.High else FilterQuality.None,
            )
            drawRect(Color(0xFF0F3460))
            val cut = size.width * split
            clipRect(0f, 0f, cut, size.height) { drawSprite(false) }
            clipRect(cut, 0f, size.width, size.height) {
                drawSprite(smooth = shader == ShaderChoice.XBRZ)
                val cell = side / 16f
                when (shader) {
                    ShaderChoice.LCD_GRID -> {
                        var x = left; while (x <= left + side) { drawLine(Color.Black.copy(alpha = 0.45f), Offset(x, 0f), Offset(x, size.height), 2f); x += cell }
                        var y = 0f; while (y <= size.height) { drawLine(Color.Black.copy(alpha = 0.45f), Offset(left, y), Offset(left + side, y), 2f); y += cell }
                    }
                    ShaderChoice.CRT_GEOM -> {
                        var y = 0f; while (y < size.height) { drawRect(Color.Black.copy(alpha = 0.35f), Offset(0f, y), Size(size.width, 2f)); y += 5f }
                        drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)), Offset(size.width / 2f, size.height / 2f), size.width * 0.55f))
                    }
                    else -> Unit
                }
            }
            drawLine(Color.White, Offset(cut, 0f), Offset(cut, size.height), 3f)
        }
        Slider(split, { split = it })
    }
}

// 4 — Qualité d'upscale --------------------------------------------------------------------------
private fun DrawScope.rasterShapes(cells: Int, origin: Offset, side: Float) {
    val cell = side / cells
    val step = if (cell < 1f) 1f else cell
    for (j in 0 until cells) for (i in 0 until cells) {
        val x = (i + 0.5f) / cells; val y = (j + 0.5f) / cells
        val inCircle = (x - 0.4f) * (x - 0.4f) + (y - 0.5f) * (y - 0.5f) < 0.07f
        val onLine = kotlin.math.abs(y - (0.15f + 0.8f * x)) < 0.025f
        val color = when { inCircle -> Color(0xFFFFD54F); onLine -> Color.White; else -> Color(0xFF1E2A44) }
        drawRect(color, Offset(origin.x + i * cell, origin.y + j * cell), Size(step + 0.5f, step + 0.5f))
    }
}

@Composable
fun UpscalePreview(level: UpscaleLevel) {
    val active = when (level) { UpscaleLevel.LOW -> 2; UpscaleLevel.HIGH -> 3; UpscaleLevel.MAX -> 4 }
    PreviewCard(
        "Qualité d'upscale",
        "Profil actif : ${active}x" + if (active == 3) " (≈1080p)." else ". Plus le multiplicateur est haut, plus les contours sont nets (et plus la console chauffe).",
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1 to 20, 2 to 40, 3 to 72).forEach { (mult, cells) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp))
                            .border(if (mult == active) 2.dp else 0.dp, if (mult == active) Accent else Color.Transparent, RoundedCornerShape(6.dp)),
                    ) { rasterShapes(cells, Offset.Zero, size.width) }
                    Text(if (mult == 1) "1x natif" else if (mult == 3) "3x 1080p" else "2x", fontSize = 11.sp, color = if (mult == active) Accent else Color(0xFFB0B0BA))
                }
            }
        }
    }
}

// 5 — Thème RetroArch ----------------------------------------------------------------------------
@Composable
fun ThemePreview(theme: MenuTheme) {
    PreviewCard(
        "Thème RetroArch",
        if (theme == MenuTheme.OZONE) "Ozone : barre latérale à gauche, liste d'entrées à droite (style Switch)." else "XMB : icônes en ligne sur fond ondulé, liste verticale sous l'icône choisie (style PSP/PS3).",
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
            if (theme == MenuTheme.OZONE) {
                drawRect(Color(0xFF1C1F26))
                drawRect(Color(0xFF14161B), Offset.Zero, Size(size.width * 0.22f, size.height))
                for (i in 0 until 6) {
                    val y = size.height * (0.12f + i * 0.14f)
                    drawRoundRect(if (i == 1) Accent else Color(0xFF3B404C), Offset(size.width * 0.05f, y), Size(size.width * 0.12f, size.height * 0.09f), CornerRadius(6f))
                }
                for (i in 0 until 5) {
                    val y = size.height * (0.12f + i * 0.17f)
                    drawRoundRect(if (i == 1) Color(0xFF2B3550) else Color(0xFF23262F), Offset(size.width * 0.27f, y), Size(size.width * 0.67f, size.height * 0.13f), CornerRadius(8f))
                }
            } else {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF0B3D91), Color(0xFF1565C0), Color(0xFF0B2A5B))))
                for (k in 0 until 3) {
                    val path = Path()
                    for (x in 0..size.width.toInt() step 6) {
                        val y = size.height * (0.35f + 0.12f * k) + 14f * sin((x / size.width) * 2 * PI.toFloat() * (1 + k * 0.5f) + k)
                        if (x == 0) path.moveTo(0f, y) else path.lineTo(x.toFloat(), y)
                    }
                    drawPath(path, Color.White.copy(alpha = 0.18f), style = Stroke(3f))
                }
                for (i in 0 until 6) {
                    val cx = size.width * (0.1f + i * 0.16f)
                    drawCircle(if (i == 2) Color.White else Color.White.copy(alpha = 0.45f), if (i == 2) 20f else 14f, Offset(cx, size.height * 0.3f))
                }
                for (j in 1..3) {
                    drawRect(Color.White.copy(alpha = 0.35f), Offset(size.width * 0.4f, size.height * (0.4f + j * 0.15f)), Size(size.width * 0.25f, 6f))
                }
            }
        }
    }
}
