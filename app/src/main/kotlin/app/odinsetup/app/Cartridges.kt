package app.odinsetup.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import coil.compose.AsyncImage
import kotlin.math.abs

/**
 * Échelle d'animation forcée à 1 : si l'utilisateur a coupé les animations dans les options développeur
 * d'Android (très courant sur les consoles), les animations de l'appli (insertion, tilt) seraient instantanées.
 */
internal object FixedMotion : MotionDurationScale {
    override val scaleFactor: Float = 1f
}

/**
 * Horloge 0..1 qui boucle toutes les [periodMs] ms, indépendante de l'échelle d'animation du système. À lire dans un calque (« graphicsLayer »)
 * plutôt qu'en composant. [fps] : nombre d'images par seconde utile à une animation lente ; 0 = à chaque image de l'écran. [running] faux : arrêtée.
 */
@Composable
internal fun rememberClock(periodMs: Int, fps: Int = 0, running: Boolean = true): State<Float> = produceState(0f, periodMs, fps, running) {
    while (running) {
        withFrameMillis { value = (it % periodMs) / periodMs.toFloat() }
        if (fps > 0) kotlinx.coroutines.delay(1000L / fps - 8)
    }
}

/** Un support qui ne tourne pas. */
internal val NoSpin: () -> Float = { 0f }

internal enum class CartShape { GB, WIDE, NECK, CARD }

/** Forme réelle d'une cartouche : largeur en dp, rapport hauteur/largeur, forme, zone de l'étiquette (en fractions). */
internal class CartSpec(
    val width: Int, val ratio: Float, val shape: CartShape,
    val lx: Float, val ly: Float, val lw: Float, val lh: Float,
    val ridgesTop: Boolean = false, val ridgesSide: Boolean = false,
    /** Contacts en haut de l'étiquette (carte PC Engine), au lieu d'en bas. */
    val contactsTop: Boolean = false,
)

internal fun cartSpec(system: String): CartSpec = when (system) {
    "gb", "gbc" -> CartSpec(150, 1.10f, CartShape.GB, 0.14f, 0.10f, 0.72f, 0.56f, ridgesSide = true)
    "gba" -> CartSpec(210, 0.56f, CartShape.WIDE, 0.10f, 0.12f, 0.80f, 0.58f, ridgesSide = true)
    "nes" -> CartSpec(190, 0.90f, CartShape.NECK, 0.10f, 0.22f, 0.80f, 0.48f, ridgesTop = true)
    "snes" -> CartSpec(205, 0.68f, CartShape.NECK, 0.10f, 0.20f, 0.80f, 0.46f, ridgesTop = true)
    "n64" -> CartSpec(175, 0.84f, CartShape.NECK, 0.12f, 0.22f, 0.76f, 0.46f, ridgesTop = true)
    "megadrive", "mastersystem", "sega32x" -> CartSpec(205, 0.70f, CartShape.NECK, 0.14f, 0.16f, 0.72f, 0.56f, ridgesSide = true)
    "gamegear" -> CartSpec(185, 0.74f, CartShape.WIDE, 0.12f, 0.14f, 0.76f, 0.56f, ridgesSide = true)
    "nds", "n3ds" -> CartSpec(140, 1.08f, CartShape.CARD, 0.12f, 0.10f, 0.76f, 0.50f)
    "switch" -> CartSpec(120, 1.45f, CartShape.CARD, 0.10f, 0.08f, 0.80f, 0.62f)
    "psp" -> CartSpec(150, 1.05f, CartShape.CARD, 0.12f, 0.12f, 0.76f, 0.58f)
    "psvita" -> CartSpec(110, 1.50f, CartShape.CARD, 0.10f, 0.08f, 0.80f, 0.58f)
    "pcengine" -> CartSpec(120, 1.55f, CartShape.CARD, 0.10f, 0.34f, 0.80f, 0.58f, contactsTop = true)
    "arcade" -> CartSpec(190, 0.90f, CartShape.NECK, 0.10f, 0.22f, 0.80f, 0.48f, ridgesTop = true)
    else -> CartSpec(160, 1.10f, CartShape.GB, 0.14f, 0.10f, 0.72f, 0.56f, ridgesSide = true)
}

private fun cartPath(shape: CartShape, w: Float, h: Float): Path {
    val p = Path()
    val pts: List<Offset> = when (shape) {
        CartShape.GB -> { val c = w * 0.12f; val r = w * 0.06f
            listOf(Offset(c, 0f), Offset(w - c, 0f), Offset(w, c), Offset(w, h - r), Offset(w - r, h), Offset(r, h), Offset(0f, h - r), Offset(0f, c)) }
        CartShape.WIDE -> { val c = h * 0.14f; val r = h * 0.06f
            listOf(Offset(c, 0f), Offset(w - c, 0f), Offset(w, c), Offset(w, h - r), Offset(w - r, h), Offset(r, h), Offset(0f, h - r), Offset(0f, c)) }
        CartShape.NECK -> { val c = w * 0.05f; val ni = w * 0.1f; val nt = h * 0.8f
            listOf(Offset(c, 0f), Offset(w - c, 0f), Offset(w, c), Offset(w, nt), Offset(w - ni, nt), Offset(w - ni, h), Offset(ni, h), Offset(ni, nt), Offset(0f, nt), Offset(0f, c)) }
        CartShape.CARD -> { val c = w * 0.22f; val r = w * 0.06f
            listOf(Offset(r, 0f), Offset(w - c, 0f), Offset(w, c), Offset(w, h - r), Offset(w - r, h), Offset(r, h), Offset(0f, h - r), Offset(0f, r)) }
    }
    p.moveTo(pts[0].x, pts[0].y)
    for (i in 1 until pts.size) p.lineTo(pts[i].x, pts[i].y)
    p.close()
    return p
}

internal class CartOutlineShape(private val shape: CartShape) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(cartPath(shape, size.width, size.height))
}

/** Cartouche à la forme réelle de la console (GB, GBA, NES, SNES, N64, Mega Drive, DS/3DS, Switch, PSP, Vita…) avec la jaquette sur l'étiquette. */
@Composable
internal fun CartridgeView(
    system: String, title: String, url: String?, texture: String?, width: Dp, tiltY: Float, near: Float,
    modifier: Modifier = Modifier, onCoverError: (String) -> Unit = {},
) {
    val spec = cartSpec(system)
    val h = width * spec.ratio
    val shape = CartOutlineShape(spec.shape)
    val base = plastic(system)
    val dark = base.copy(red = base.red * 0.55f, green = base.green * 0.55f, blue = base.blue * 0.55f)
    Box(modifier.width(width).height(h).shadow((3f + 17f * near).dp, shape, clip = false).clip(shape).background(Brush.verticalGradient(listOf(base, dark)))) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val hh = size.height
            val groove = Color.Black.copy(alpha = 0.30f); val hl = Color.White.copy(alpha = 0.16f)
            if (spec.ridgesSide) for (i in 0 until 5) {
                val y = hh * (0.60f + i * 0.065f)
                drawRect(groove, Offset(0f, y), Size(w * 0.08f, 3f)); drawRect(groove, Offset(w * 0.92f, y), Size(w * 0.08f, 3f))
                drawRect(hl, Offset(0f, y + 3f), Size(w * 0.08f, 1.5f)); drawRect(hl, Offset(w * 0.92f, y + 3f), Size(w * 0.08f, 1.5f))
            }
            if (spec.ridgesTop) for (i in 0 until 4) {
                val y = hh * (0.04f + i * 0.045f)
                drawRect(groove, Offset(w * 0.1f, y), Size(w * 0.8f, 3f)); drawRect(hl, Offset(w * 0.1f, y + 3f), Size(w * 0.8f, 1.5f))
            }
            // Zone d'insertion creusée sous l'étiquette + contacts dorés.
            val gold = Color(0xFFC9A227).copy(alpha = 0.9f)
            when (spec.shape) {
                CartShape.NECK -> {
                    drawRect(Color.Black.copy(alpha = 0.35f), Offset(w * 0.1f, hh * 0.80f), Size(w * 0.8f, hh * 0.2f))
                    for (i in 0 until 14) drawRect(gold, Offset(w * (0.14f + i * 0.055f), hh * 0.9f), Size(w * 0.03f, hh * 0.1f))
                }
                CartShape.CARD -> for (i in 0 until 8) drawRect(gold, Offset(w * (0.18f + i * 0.09f), if (spec.contactsTop) 0f else hh * 0.93f), Size(w * 0.05f, hh * 0.07f))
                else -> {
                    drawRoundRect(Color.Black.copy(alpha = 0.32f), Offset(w * 0.22f, hh * 0.80f), Size(w * 0.56f, hh * 0.13f), androidx.compose.ui.geometry.CornerRadius(8f))
                    for (i in 0 until 12) drawRect(gold, Offset(w * (0.2f + i * 0.05f), hh * 0.95f), Size(w * 0.03f, hh * 0.05f))
                }
            }
        }
        // Étiquette avec la jaquette.
        Box(
            Modifier.offset(width * spec.lx, h * spec.ly).width(width * spec.lw).height(h * spec.lh)
                .clip(RoundedCornerShape(4.dp)).background(Color(0xFF1E2228)),
        ) {
            Text(title, Modifier.align(Alignment.Center).padding(6.dp), color = Color.White, textAlign = TextAlign.Center, fontSize = 11.sp, maxLines = 3)
            url?.let { AsyncImage(it, title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { e -> onCoverError(e.result.throwable.toString()) }) }
        }
        texture?.let { AsyncImage(java.io.File(it), null, modifier = Modifier.fillMaxSize().alpha(0.9f), imageLoader = svgLoader(), contentScale = ContentScale.FillBounds) }
        // Reflets qui bougent avec l'inclinaison.
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(0.30f to Color.Transparent, 0.42f to Color.White.copy(alpha = 0.16f), 0.48f to Color.White.copy(alpha = 0.05f), 0.52f to Color.Transparent, start = Offset(-tiltY * 14f, 0f), end = Offset(300f - tiltY * 14f, 400f))))
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.18f + abs(tiltY) / 120f), Color.Transparent, Color.White.copy(alpha = 0.06f)), start = Offset(tiltY * 6f, 0f), end = Offset(300f + tiltY * 6f, 600f))))
    }
}
