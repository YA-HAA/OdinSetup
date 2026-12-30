package app.odinsetup.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Vues détourées d'une console, posées par l'utilisateur dans OdinSetup/Assets/Consoles sous le nom « console_vue » (gb_face.webp,
 * gb_dos.webp, gb_tranche.webp, gc_fermee.webp, gc_entrouverte.webp, gc_mi_ouverte.webp, gc_ouverte.webp…). Avec elles, l'insertion montre la console sous ses vrais angles.
 * Renvoie console → (vue → fichier).
 */
internal fun scanConsoleViews(): Map<String, Map<String, String>> = runCatching {
    val out = HashMap<String, HashMap<String, String>>()
    java.io.File("/storage/emulated/0/OdinSetup/Assets/Consoles").listFiles()?.forEach { f ->
        val ext = f.extension.lowercase()
        val stem = f.nameWithoutExtension.lowercase()
        if (f.isFile && ext in setOf("webp", "png") && stem.contains('_')) out.getOrPut(stem.substringBefore('_')) { HashMap() }[stem.substringAfter('_')] = f.absolutePath
    }
    out
}.getOrDefault(emptyMap())

/**
 * Console portable vue bien droite (face, dos, tranche). Toutes les mesures sont des fractions de l'image.
 * [cartW] : largeur de la cartouche sur la largeur du dos ; [cartTop] : où s'arrête le haut de la cartouche une fois enfoncée ;
 * [lip] : hauteur du bord sous lequel la cartouche disparaît. Écran : [sl], [st], [sr], [sb] sur la vue de face ; voyant en ([ledX], [ledY]).
 */
internal class HandheldSpec(
    val cartW: Float, val cartTop: Float, val lip: Float, val sl: Float, val st: Float, val sr: Float, val sb: Float,
    val ledX: Float, val ledY: Float, val lit: Color,
)

/**
 * Console à couvercle (vues « fermee » et « ouverte » superposables, « entrouverte » et « mi_ouverte » en option) : centre du plateau,
 * demi-largeur du disque, aplatissement de l'ovale ; puis le bouton d'ouverture sur la vue fermée (centre et demi-axes, 0 : pas de bouton).
 */
internal class LidSpec(
    val cx: Float, val cy: Float, val rx: Float, val squash: Float,
    val bx: Float = 0f, val by: Float = 0f, val brx: Float = 0f, val bry: Float = 0f,
)

internal fun handheldSpec(system: String): HandheldSpec? = when (system) {
    "gb" -> HandheldSpec(0.64f, 0.005f, 0.232f, 0.228f, 0.137f, 0.775f, 0.425f, 0.143f, 0.236f, Color(0xFF9BBC0F))
    else -> null
}

internal fun lidSpec(system: String): LidSpec? = when (system) {
    "gc" -> LidSpec(0.491f, 0.376f, 0.196f, 0.61f, 0.340f, 0.173f, 0.045f, 0.025f)
    else -> null
}

/** Ce que les vues fournies permettent pour cette console : "portable", "couvercle" ou rien. */
internal fun viewMode(system: String, views: Map<String, String>?): String? = when {
    views == null -> null
    handheldSpec(system) != null && listOf("face", "dos", "tranche").all { it in views } -> "portable"
    lidSpec(system) != null && listOf("fermee", "ouverte").all { it in views } -> "couvercle"
    else -> null
}

private fun imageRatio(path: String): Float = runCatching {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, o)
    if (o.outWidth > 0 && o.outHeight > 0) o.outWidth.toFloat() / o.outHeight else 0.6f
}.getOrDefault(0.6f)

/**
 * Console portable, comme en vrai : elle tourne sur elle-même en montrant sa tranche (les faces se resserrent et la tranche s'élargit, comme
 * une vraie boîte vue sans perspective), on voit son dos, la cartouche descend bien droit dans son logement et passe sous le bord, la
 * console revient de face, le voyant s'allume, le titre descend sur l'écran, la jaquette apparaît et on plonge dedans.
 */
@Composable
internal fun HandheldInsert(
    views: Map<String, String>, spec: HandheldSpec, open: Float, drop: Float, click: Float, close: Float, boot: Float, fade: Float,
    title: String, cover: String?, modifier: Modifier, support: @Composable (Dp, Modifier) -> Unit,
) {
    val face = views.getValue("face"); val back = views.getValue("dos"); val side = views.getValue("tranche")
    val rf = remember(face) { imageRatio(face) }
    val rb = remember(back) { imageRatio(back) }
    val rs = remember(side) { imageRatio(side) }
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val bw = constraints.maxWidth.toFloat()
        val bh = constraints.maxHeight.toFloat()
        val hc = minOf(bh * 0.88f, bw * 0.9f / rf)
        val wf = hc * rf; val wb = hc * rb; val ws = hc * rs
        val top = (bh - hc) / 2f
        val turn = 180f * (open - close)                 // 0° : de face ; 180° : de dos
        val rad = Math.toRadians(turn.toDouble())
        val c = abs(cos(rad)).toFloat()
        val s = sin(rad).toFloat().coerceAtLeast(0f)
        val front = turn < 90f
        val total = (if (front) wf else wb) * c + ws * s
        val x0 = (bw - total) / 2f
        val scx = (bw - wf) / 2f + (spec.sl + spec.sr) / 2f * wf
        val scy = top + (spec.st + spec.sb) / 2f * hc
        fun dp(px: Float) = with(density) { px.toDp() }
        // Une face de la « boîte » : posée par son bord gauche et resserrée en largeur ; assombrie quand elle se détourne de la lumière.
        val plane: @Composable (Float, Float, Float, @Composable () -> Unit) -> Unit = { x, w, k, content ->
            Box(Modifier.offset { IntOffset(x.roundToInt(), top.roundToInt()) }.size(dp(w), dp(hc)).graphicsLayer { transformOrigin = TransformOrigin(0f, 0.5f); scaleX = k }) { content() }
        }
        val img: @Composable (String, Float) -> Unit = { path, dark ->
            AsyncImage(java.io.File(path), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds,
                colorFilter = if (dark > 0.02f) ColorFilter.tint(Color.Black.copy(alpha = dark), BlendMode.SrcAtop) else null)
        }
        Box(Modifier.fillMaxSize().graphicsLayer { val z = 1f + 2.8f * fade * fade; scaleX = z; scaleY = z; transformOrigin = TransformOrigin(scx / bw, scy / bh) }) {
            Canvas(Modifier.fillMaxSize()) { drawOval(Color.Black.copy(alpha = 0.5f), Offset(bw / 2f - total * 0.56f, top + hc * 0.975f), Size(total * 1.12f, hc * 0.05f)) }
            if (front) {
                plane(x0, wf, c) {
                    img(face, 0.4f * (1f - c))
                    if (boot > 0f) {
                        val w = (spec.sr - spec.sl) * wf
                        val h = (spec.sb - spec.st) * hc
                        Box(Modifier.offset { IntOffset((spec.ledX * wf - hc * 0.008f).roundToInt(), (spec.ledY * hc - hc * 0.008f).roundToInt()) }.size(dp(hc * 0.016f)).clip(CircleShape).background(Color(0xFFFF3B30)))
                        Box(
                            Modifier.offset { IntOffset((spec.sl * wf).roundToInt(), (spec.st * hc).roundToInt()) }.size(dp(w), dp(h))
                                .graphicsLayer { alpha = (boot * 5f).coerceAtMost(1f) }.background(spec.lit),
                            contentAlignment = Alignment.Center,
                        ) {
                            // Le titre descend du haut de l'écran et s'arrête au milieu, comme au démarrage d'origine, puis la jaquette prend sa place.
                            val fallIn = ((boot - 0.08f) / 0.42f).coerceIn(0f, 1f)
                            Text(
                                title, Modifier.padding(horizontal = 3.dp).graphicsLayer { translationY = -(1f - fallIn) * h * 0.75f },
                                color = Color(0xFF14210A), fontSize = with(density) { (w * 0.105f).toSp() }, lineHeight = with(density) { (w * 0.12f).toSp() },
                                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                            if (cover != null) AsyncImage(cover, null, Modifier.fillMaxSize().graphicsLayer { alpha = ((boot - 0.62f) / 0.25f).coerceIn(0f, 1f) }.background(Color.Black), contentScale = ContentScale.Fit)
                        }
                    }
                }
                plane(x0 + wf * c, ws, s) { img(side, 0.12f + 0.3f * (1f - s)) }
            } else {
                plane(x0, ws, s) { img(side, 0.12f + 0.3f * (1f - s)) }
                plane(x0 + ws * s, wb, c) {
                    img(back, 0.4f * (1f - c))
                    // La cartouche est posée dans le creux du dos ; ce qui passe sous le bord est caché, comme si c'était entré dans la console.
                    val cw = spec.cartW * wb
                    val push = (click * 2.2f).coerceAtMost(1f)
                    val bounce = if (click > 0.45f) sin((click - 0.45f) / 0.55f * Math.PI).toFloat() * -hc * 0.004f else 0f
                    val travel = -(1f - drop) * hc * 0.8f - (1f - push) * cw * 0.12f + bounce
                    Box(Modifier.fillMaxSize().clip(GenericShape { _, _ -> addRect(Rect(-wb, -bh * 3f, wb * 2f, spec.lip * hc)) })) {
                        support(dp(cw), Modifier.offset { IntOffset(((wb - cw) / 2f).roundToInt(), (spec.cartTop * hc).roundToInt()) }.graphicsLayer { translationY = travel })
                    }
                }
            }
        }
    }
}

/**
 * Console à couvercle, avec de vraies vues prises sous le même angle : le bouton s'enfonce, le couvercle se lève en passant par les vues
 * intermédiaires (entrouverte, mi-ouverte) quand elles existent, le disque descend couché comme le plateau et se pose sur l'axe, puis le
 * couvercle redescend par le même chemin.
 */
@Composable
internal fun LidInsert(
    views: Map<String, String>, spec: LidSpec, open: Float, drop: Float, click: Float, close: Float, fade: Float,
    modifier: Modifier, support: @Composable (Dp, Modifier) -> Unit,
) {
    val shut = views.getValue("fermee"); val opened = views.getValue("ouverte")
    val ratio = remember(shut) { imageRatio(shut) }
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val bw = constraints.maxWidth.toFloat()
        val bh = constraints.maxHeight.toFloat()
        val wc = minOf(bw * 0.96f, bh * 0.82f * ratio)
        val hc = wc / ratio
        val left = (bw - wc) / 2f
        val top = (bh - hc) / 2f + bh * 0.05f
        // Le bouton s'enfonce d'abord (premier cinquième de l'ouverture), puis le couvercle se lève.
        val press = if (close > 0f) 0f else sin((open / 0.22f).coerceIn(0f, 1f) * Math.PI).toFloat()
        val k = ((open - 0.18f) / 0.82f).coerceIn(0f, 1f) * (1f - close)      // 0 : fermée, 1 : ouverte
        val frames = listOfNotNull(shut, views["entrouverte"], views["mi_ouverte"], opened)
        val pos = k * (frames.size - 1)
        val lower = pos.toInt().coerceAtMost(frames.size - 1)
        val mix = pos - lower
        fun dp(px: Float) = with(density) { px.toDp() }
        Box(Modifier.fillMaxSize().graphicsLayer { val z = 1f + 1.2f * fade * fade; scaleX = z; scaleY = z }) {
            Canvas(Modifier.fillMaxSize()) { drawOval(Color.Black.copy(alpha = 0.5f), Offset(left + wc * 0.04f, top + hc * 0.93f), Size(wc * 0.92f, hc * 0.09f)) }
            val at = Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }.size(dp(wc), dp(hc))
            // Toutes les vues restent chargées (invisibles) pour qu'aucune n'apparaisse en retard : seules la vue courante et la suivante se voient.
            frames.forEachIndexed { i, f ->
                AsyncImage(java.io.File(f), null, at.graphicsLayer { alpha = when (i) { lower -> 1f; lower + 1 -> mix; else -> 0f } }, contentScale = ContentScale.FillBounds)
            }
            if (press > 0.02f && spec.brx > 0f) Canvas(at) {
                drawOval(Color.Black.copy(alpha = 0.34f * press), Offset(size.width * (spec.bx - spec.brx), size.height * (spec.by - spec.bry)), Size(size.width * spec.brx * 2f, size.height * spec.bry * 2f))
            }
            val d = spec.rx * 2f * wc
            val tilt = Math.toDegrees(kotlin.math.acos(spec.squash.coerceIn(0.2f, 1f)).toDouble()).toFloat()
            val settle = sin(click * Math.PI).toFloat() * hc * 0.004f
            support(dp(d), Modifier.offset { IntOffset((left + spec.cx * wc - d / 2f).roundToInt(), (top + spec.cy * hc - d / 2f).roundToInt()) }.graphicsLayer {
                cameraDistance = 60f * this.density
                rotationX = tilt
                translationY = -(1f - drop) * hc * 0.7f + settle
                alpha = ((k - 0.35f) / 0.25f).coerceIn(0f, 1f)      // le disque disparaît sous le couvercle qui redescend
            })
        }
    }
}
