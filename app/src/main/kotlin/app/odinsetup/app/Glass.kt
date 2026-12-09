package app.odinsetup.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/**
 * Style « verre » (inspiré des overlays animés de MarcoAB, dessiné entièrement en code) : cadre de verre épais et brillant
 * autour de la jaquette, avec un reflet diagonal qui balaie la vitre ([shine] de 0 à 1 en boucle).
 */
@Composable
internal fun GlassTile(url: String?, title: String, width: Dp, tiltY: Float, near: Float, shine: Float, modifier: Modifier = Modifier, onCoverError: (String) -> Unit = {}) {
    val shape = RoundedCornerShape(width * 0.11f)
    Box(modifier.size(width).shadow((3f + 17f * near).dp, shape, clip = false).clip(shape)
        .background(Brush.linearGradient(listOf(Color(0xFFF7F8FA), Color(0xFFC3C8D0), Color(0xFFEDEFF2))))) {
        val inset = width * 0.06f
        Box(Modifier.padding(inset).fillMaxSize().clip(RoundedCornerShape(width * 0.05f)).background(Color(0xFF14171C))) {
            Text(title, Modifier.align(Alignment.Center).padding(8.dp), color = Color.White, textAlign = TextAlign.Center, fontSize = 13.sp, maxLines = 4)
            url?.let { AsyncImage(it, title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { e -> onCoverError(e.result.throwable.toString()) }) }
        }
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val i = w * 0.06f; val r = w * 0.11f
            // Biseau du cadre : clair en haut à gauche, sombre en bas à droite ; ombre intérieure autour de la vitre.
            drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(2f, 2f), Size(w - 4f, w - 4f), CornerRadius(r), style = Stroke(3f))
            drawRoundRect(Color.Black.copy(alpha = 0.30f), Offset(i - 1f, i - 1f), Size(w - 2 * i + 2f, w - 2 * i + 2f), CornerRadius(w * 0.05f), style = Stroke(3f))
            drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(i + 2f, i + 2f), Size(w - 2 * i - 4f, w - 2 * i - 4f), CornerRadius(w * 0.045f), style = Stroke(1.5f))
        }
        // Verre : reflet fixe en haut à gauche + bande brillante qui balaie la vitre.
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(0f to Color.White.copy(alpha = 0.28f), 0.35f to Color.Transparent, 1f to Color.Transparent, start = Offset.Zero, end = Offset(600f, 600f))))
        val c = -0.35f + 1.7f * shine - tiltY / 80f
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(
            0f to Color.Transparent, (c - 0.14f).coerceIn(0f, 1f) to Color.Transparent, c.coerceIn(0f, 1f) to Color.White.copy(alpha = 0.42f),
            (c + 0.14f).coerceIn(0f, 1f) to Color.Transparent, 1f to Color.Transparent, start = Offset.Zero, end = Offset(width.value * 3f, width.value * 3f))))
    }
}

/** Bulle de verre pour les disques : jaquette ronde, bord bleuté, grands reflets et petits points de lumière. */
@Composable
internal fun GlassBubble(url: String?, title: String, width: Dp, near: Float, shine: Float, modifier: Modifier = Modifier, onCoverError: (String) -> Unit = {}) {
    Box(modifier.size(width).shadow((3f + 17f * near).dp, CircleShape, clip = false).clip(CircleShape).background(Color(0xFF14171C))) {
        Text(title, Modifier.align(Alignment.Center).padding(24.dp), color = Color.White, textAlign = TextAlign.Center, fontSize = 13.sp, maxLines = 4)
        url?.let { AsyncImage(it, title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { e -> onCoverError(e.result.throwable.toString()) }) }
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            // Bord de la bulle : l'image s'assombrit et bleuit vers l'extérieur.
            drawCircle(Brush.radialGradient(0f to Color.Transparent, 0.72f to Color.Transparent, 1f to Color(0xFF8FA8C0).copy(alpha = 0.55f)), w / 2f, Offset(w / 2f, w / 2f))
            drawCircle(Color.White.copy(alpha = 0.55f), w / 2f - 2f, Offset(w / 2f, w / 2f), style = Stroke(3f))
            // Grand reflet en arc en haut, petit reflet en bas.
            drawOval(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.50f), Color.Transparent), startY = w * 0.04f, endY = w * 0.30f), Offset(w * 0.2f, w * 0.04f), Size(w * 0.6f, w * 0.26f))
            drawOval(Color.White.copy(alpha = 0.18f), Offset(w * 0.26f, w * 0.88f), Size(w * 0.48f, w * 0.07f))
            // Points de lumière qui glissent légèrement avec le balayage.
            val dx = (shine - 0.5f) * w * 0.05f
            drawCircle(Color.White.copy(alpha = 0.9f), w * 0.04f, Offset(w * 0.24f + dx, w * 0.24f))
            drawCircle(Color.White.copy(alpha = 0.7f), w * 0.022f, Offset(w * 0.80f + dx, w * 0.30f))
            drawCircle(Color.White.copy(alpha = 0.5f), w * 0.018f, Offset(w * 0.20f + dx, w * 0.74f))
        }
    }
}
