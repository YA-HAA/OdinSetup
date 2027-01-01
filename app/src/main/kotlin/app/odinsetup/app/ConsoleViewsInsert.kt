package app.odinsetup.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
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
 * Vues détourées d'une console, posées par l'utilisateur dans OdinSetup/Assets/Consoles sous le nom « console_vue » (png ou webp) :
 * - portable : gb_face, gb_dos, gb_tranche ;
 * - couvercle : gc_fermee, gc_ouverte, et en option gc_entrouverte, gc_mi_ouverte (toutes au même cadre) ;
 * - tiroir : ps2_fermee, ps2_tiroir (le tiroir sorti seul, au même cadre) et en option ps2_trou (l'ouverture laissée dans la façade) ;
 * - fente : snes_vue (une seule vue), ou nes_fermee et nes_ouverte quand un volet s'ouvre d'abord.
 * Avec elles, l'insertion montre la console sous ses vrais angles. Renvoie console → (vue → fichier).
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
 * [lip] : hauteur du bord sous lequel la cartouche disparaît ; [cartX] : milieu de la fente sur la largeur du dos.
 * Écran : [sl], [st], [sr], [sb] sur la vue de face ; [second] : l'autre écran des consoles qui en ont deux (gauche, haut, droite, bas) ;
 * voyant en ([ledX], [ledY]), négatif s'il n'y en a pas.
 */
internal class HandheldSpec(
    val cartW: Float, val cartTop: Float, val lip: Float, val sl: Float, val st: Float, val sr: Float, val sb: Float,
    val ledX: Float, val ledY: Float, val lit: Color, val cartX: Float = 0.5f, val second: FloatArray? = null,
)

/**
 * Console à couvercle (vues « fermee » et « ouverte » superposables, « entrouverte » et « mi_ouverte » en option) : centre du plateau,
 * demi-largeur du disque, aplatissement de l'ovale ; puis le bouton d'ouverture sur la vue fermée (centre et demi-axes, 0 : pas de bouton).
 */
internal class LidSpec(
    val cx: Float, val cy: Float, val rx: Float, val squash: Float,
    val bx: Float = 0f, val by: Float = 0f, val brx: Float = 0f, val bry: Float = 0f,
)

/**
 * Console à tiroir (vue « fermee », calque « tiroir » et, en option, calque « trou », tous au même cadre) : centre du disque posé sur le
 * tiroir sorti, sa demi-largeur, l'aplatissement de l'ovale ; ([sx], [sy]) : le déplacement du tiroir quand il rentre complètement ;
 * ([lx0], [ly0]) – ([lx1], [ly1]) : la ligne de la façade, au-delà de laquelle le tiroir est rentré donc caché.
 */
internal class TraySpec(
    val cx: Float, val cy: Float, val rx: Float, val squash: Float, val sx: Float, val sy: Float,
    val lx0: Float, val ly0: Float, val lx1: Float, val ly1: Float,
)

/**
 * Console où le jeu entre par une fente visible (vue « vue », ou « fermee » + « ouverte » quand un volet s'ouvre d'abord).
 * ([cx], [cy]) : milieu de la fente ; [rx] : demi-largeur du support le long de la fente ; [slant] : pente de la fente (0 : horizontale,
 * positif : elle descend vers la droite) ; [way] : sens dans lequel le support avance (90 : il descend tout droit, 0 : vers la droite,
 * négatif : il monte) ; [flat] : écrasement du support dans ce sens-là (1 : vu de face, 0,5 : couché) ; [depth] : ce qui s'enfonce après
 * le déclic, en largeurs de support ; [disc] : c'est un disque qui entre, quel que soit le support du jeu ; [coin] : une pièce (borne
 * d'arcade) ; [screen] : l'écran qui s'allume ensuite, s'il y en a un sur la vue ; [topFirst] : le support entre par le haut de son étiquette
 * (carte PC Engine : ses contacts sont de ce côté-là, et le joueur lit l'étiquette à l'endroit).
 */
internal class SlotSpec(
    val cx: Float, val cy: Float, val rx: Float, val slant: Float = 0f, val way: Float = 90f, val flat: Float = 0.9f, val depth: Float = 0.3f,
    val disc: Boolean = false, val coin: Boolean = false, val screen: PhotoScreen? = null, val topFirst: Boolean = false,
)

/** Écran clair par défaut : la console démarre sur fond sombre (seul un écran vert garde sa teinte). */
private val plain = Color(0xFFF2F4F5)

// Toutes ces mesures ont été prises sur les vues de l'utilisateur ; d'autres vues des mêmes consoles tomberont à peu près juste si elles
// sont cadrées serré et prises sous le même angle.
internal fun handheldSpec(system: String): HandheldSpec? = when (system) {
    "gb" -> HandheldSpec(0.64f, 0.005f, 0.232f, 0.228f, 0.137f, 0.775f, 0.425f, 0.143f, 0.236f, Color(0xFF9BBC0F))
    "gbc" -> HandheldSpec(0.73f, 0.005f, 0.165f, 0.225f, 0.105f, 0.775f, 0.395f, 0.11f, 0.185f, plain)
    // La cartouche remplit le logement visible au dos (jusqu'à la rangée de contacts), et pas seulement la fine fente du haut.
    "gba" -> HandheldSpec(0.37f, 0.02f, 0.33f, 0.29f, 0.21f, 0.72f, 0.7f, 0.82f, 0.19f, plain, cartX = 0.505f)
    "nds" -> HandheldSpec(0.22f, 0.497f, 0.515f, 0.283f, 0.1f, 0.722f, 0.417f, 0.7f, 0.955f, plain, second = floatArrayOf(0.285f, 0.56f, 0.72f, 0.85f))
    "n3ds" -> HandheldSpec(0.245f, 0.49f, 0.505f, 0.217f, 0.11f, 0.79f, 0.445f, 0.865f, 0.935f, plain, second = floatArrayOf(0.27f, 0.565f, 0.735f, 0.905f))
    "gamegear" -> HandheldSpec(0.33f, 0f, 0.29f, 0.345f, 0.16f, 0.66f, 0.6f, 0.265f, 0.365f, plain)
    "psp" -> HandheldSpec(0.38f, 0f, 0.37f, 0.215f, 0.11f, 0.79f, 0.86f, 0.965f, 0.715f, plain, cartX = 0.495f)
    "psvita" -> HandheldSpec(0.115f, 0.17f, 0.225f, 0.205f, 0.236f, 0.795f, 0.89f, 0.115f, 0.83f, plain, cartX = 0.32f)
    "switch" -> HandheldSpec(0.088f, 0.06f, 0.105f, 0.21f, 0.217f, 0.79f, 0.874f, -1f, -1f, plain, cartX = 0.75f)
    else -> null
}

internal fun lidSpec(system: String): LidSpec? = when (system) {
    "gc" -> LidSpec(0.491f, 0.376f, 0.196f, 0.61f, 0.340f, 0.173f, 0.045f, 0.025f)
    "psx" -> LidSpec(0.515f, 0.497f, 0.235f, 0.55f, 0.775f, 0.705f, 0.058f, 0.048f)
    "saturn" -> LidSpec(0.495f, 0.475f, 0.215f, 0.54f, 0.36f, 0.655f, 0.05f, 0.022f)
    "dreamcast" -> LidSpec(0.5f, 0.535f, 0.27f, 0.53f, 0.6f, 0.755f, 0.045f, 0.04f)
    "segacd" -> LidSpec(0.755f, 0.56f, 0.155f, 0.49f, 0.895f, 0.765f, 0.022f, 0.03f)
    else -> null
}

internal fun traySpec(system: String): TraySpec? = when (system) {
    "ps2" -> TraySpec(0.465f, 0.725f, 0.125f, 0.56f, 0.105f, -0.212f, 0.33f, 0.585f, 0.72f, 0.668f)
    "xbox" -> TraySpec(0.215f, 0.665f, 0.088f, 0.5f, 0.098f, -0.192f, 0.09f, 0.525f, 0.41f, 0.6f)
    "xbox360" -> TraySpec(0.225f, 0.705f, 0.098f, 0.5f, 0.145f, -0.245f, 0.14f, 0.548f, 0.47f, 0.652f)
    else -> null
}

internal fun slotSpec(system: String): SlotSpec? = when (system) {
    // Cartouche debout qui descend dans la fente du dessus.
    "snes" -> SlotSpec(0.538f, 0.325f, 0.193f, slant = 14.7f)
    "n64" -> SlotSpec(0.605f, 0.255f, 0.188f, slant = 8.8f)
    "megadrive" -> SlotSpec(0.635f, 0.295f, 0.157f, slant = 11.6f)
    "mastersystem" -> SlotSpec(0.68f, 0.255f, 0.109f, slant = 9.7f)
    "sega32x" -> SlotSpec(0.71f, 0.095f, 0.152f, slant = 11.1f)
    // Carte ou cartouche couchée, poussée par l'avant.
    "pcengine" -> SlotSpec(0.482f, 0.438f, 0.134f, slant = 17.4f, way = -62f, flat = 0.75f, depth = 1f, topFirst = true)
    "nes" -> SlotSpec(0.378f, 0.438f, 0.177f, slant = 10.1f, way = -39f, flat = 0.585f, depth = 0.75f)
    // Disque avalé par la fente.
    "wii" -> SlotSpec(0.265f, 0.465f, 0.385f, slant = 93.5f, way = -18f, flat = 0.53f, depth = 1.1f, disc = true)
    "wiiu" -> SlotSpec(0.32f, 0.69f, 0.226f, slant = 15f, way = -27.9f, flat = 0.54f, depth = 1.1f, disc = true)
    "ps3" -> SlotSpec(0.615f, 0.62f, 0.169f, slant = 10.3f, way = -47f, flat = 0.5f, depth = 1.1f, disc = true)
    // Borne : la pièce tombe dans le monnayeur, puis l'écran s'allume.
    "arcade" -> SlotSpec(0.325f, 0.645f, 0.032f, coin = true, screen = PhotoScreen(0.491f, 0.3135f, 0.445f, 0.198f, 1f))
    else -> null
}

/** Ce que les vues fournies permettent pour cette console : "portable", "tiroir", "couvercle", "fente" ou rien. */
internal fun viewMode(system: String, views: Map<String, String>?): String? = when {
    views == null -> null
    handheldSpec(system) != null && listOf("face", "dos", "tranche").all { it in views } -> "portable"
    traySpec(system) != null && listOf("fermee", "tiroir").all { it in views } -> "tiroir"
    lidSpec(system) != null && listOf("fermee", "ouverte").all { it in views } -> "couvercle"
    slotSpec(system) != null && ("vue" in views || listOf("fermee", "ouverte").all { it in views }) -> "fente"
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
        // Petite carte (Switch, PS Vita, DS…) : elle ferait quelques millimètres à l'écran. Une fois la console de dos, on s'approche de la
        // fente le temps que la carte entre, puis on recule quand la console se retourne.
        val near = (0.30f / spec.cartW).coerceIn(1f, 2.6f)
        val closeUp = if (near <= 1.02f) 0f else {
            val arrive = ((open - 0.72f) / 0.28f).coerceIn(0f, 1f); val leave = (close / 0.30f).coerceIn(0f, 1f)
            (arrive * arrive * (3f - 2f * arrive)) * (1f - leave * leave * (3f - 2f * leave))
        }
        val slotX = (bw - wb) / 2f + spec.cartX * wb
        val slotY = top + spec.lip * hc
        // Une face de la « boîte » : posée par son bord gauche et resserrée en largeur ; assombrie quand elle se détourne de la lumière.
        val plane: @Composable (Float, Float, Float, @Composable () -> Unit) -> Unit = { x, w, k, content ->
            Box(Modifier.offset { IntOffset(x.roundToInt(), top.roundToInt()) }.size(dp(w), dp(hc)).graphicsLayer { transformOrigin = TransformOrigin(0f, 0.5f); scaleX = k }) { content() }
        }
        val img: @Composable (String, Float) -> Unit = { path, dark ->
            AsyncImage(java.io.File(path), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds,
                colorFilter = if (dark > 0.02f) ColorFilter.tint(Color.Black.copy(alpha = dark), BlendMode.SrcAtop) else null)
        }
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { val z = 1f + (near - 1f) * closeUp; scaleX = z; scaleY = z; transformOrigin = TransformOrigin(slotX / bw, slotY / bh) }
                .graphicsLayer { val z = 1f + 2.8f * fade * fade; scaleX = z; scaleY = z; transformOrigin = TransformOrigin(scx / bw, scy / bh) },
        ) {
            Canvas(Modifier.fillMaxSize()) { drawOval(Color.Black.copy(alpha = 0.5f), Offset(bw / 2f - total * 0.56f, top + hc * 0.975f), Size(total * 1.12f, hc * 0.05f)) }
            if (front) {
                plane(x0, wf, c) {
                    img(face, 0.4f * (1f - c))
                    if (boot > 0f) {
                        val w = (spec.sr - spec.sl) * wf
                        val h = (spec.sb - spec.st) * hc
                        if (spec.ledX >= 0f) Box(Modifier.offset { IntOffset((spec.ledX * wf - hc * 0.008f).roundToInt(), (spec.ledY * hc - hc * 0.008f).roundToInt()) }.size(dp(hc * 0.016f)).clip(CircleShape).background(Color(0xFFFF3B30)))
                        BootScreen(boot, title, cover, spec.lit, Modifier.offset { IntOffset((spec.sl * wf).roundToInt(), (spec.st * hc).roundToInt()) }.size(dp(w), dp(h)))
                        // Console à deux écrans : l'autre s'allume en même temps.
                        spec.second?.let { r ->
                            BootScreen(boot, title, cover, spec.lit, Modifier.offset { IntOffset((r[0] * wf).roundToInt(), (r[1] * hc).roundToInt()) }.size(dp((r[2] - r[0]) * wf), dp((r[3] - r[1]) * hc)))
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
                        support(dp(cw), Modifier.offset { IntOffset((spec.cartX * wb - cw / 2f).roundToInt(), (spec.cartTop * hc).roundToInt()) }.graphicsLayer { translationY = travel })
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

/**
 * Console à tiroir, comme en vrai : le tiroir sort de la façade (son calque glisse, caché tant qu'il est derrière la ligne de façade),
 * le disque descend et se pose dessus, puis le tiroir rentre en l'emportant. Pendant ce temps, l'ouverture reste visible dans la façade.
 */
@Composable
internal fun TrayInsert(
    views: Map<String, String>, spec: TraySpec, open: Float, drop: Float, click: Float, close: Float, fade: Float,
    modifier: Modifier, support: @Composable (Dp, Modifier) -> Unit,
) {
    val shut = views.getValue("fermee"); val tray = views.getValue("tiroir"); val hole = views["trou"]
    val ratio = remember(shut) { imageRatio(shut) }
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val bw = constraints.maxWidth.toFloat()
        val bh = constraints.maxHeight.toFloat()
        val wc = minOf(bw * 0.96f, bh * 0.82f * ratio)
        val hc = wc / ratio
        val left = (bw - wc) / 2f
        val top = (bh - hc) / 2f + bh * 0.05f
        val out = open * (1f - close)                       // 0 : tiroir rentré, 1 : sorti
        val dx = (1f - out) * spec.sx * wc
        val dy = (1f - out) * spec.sy * hc
        val shown = (out / 0.12f).coerceIn(0f, 1f)           // sur les derniers millimètres, le tiroir se fond dans la façade fermée
        fun dp(px: Float) = with(density) { px.toDp() }
        // Ligne de façade dans la scène : ce qui la dépasse vers le haut est rentré dans la console, donc caché.
        val x0 = left + spec.lx0 * wc; val y0 = top + spec.ly0 * hc
        val x1 = left + spec.lx1 * wc; val y1 = top + spec.ly1 * hc
        val len = kotlin.math.hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
        val ux = (x1 - x0) / len; val uy = (y1 - y0) / len
        val far = (bw + bh) * 3f
        val outside = GenericShape { _, _ ->
            moveTo(x0 - ux * far, y0 - uy * far); lineTo(x1 + ux * far, y1 + uy * far)
            lineTo(x1 + ux * far - uy * far, y1 + uy * far + ux * far); lineTo(x0 - ux * far - uy * far, y0 - uy * far + ux * far); close()
        }
        val d = spec.rx * 2f * wc
        val tilt = Math.toDegrees(kotlin.math.acos(spec.squash.coerceIn(0.2f, 1f)).toDouble()).toFloat()
        val settle = sin(click * Math.PI).toFloat() * hc * 0.004f
        val disc: @Composable (Float) -> Unit = { a ->
            support(dp(d), Modifier.offset { IntOffset((left + spec.cx * wc - d / 2f).roundToInt(), (top + spec.cy * hc - d / 2f).roundToInt()) }.graphicsLayer {
                cameraDistance = 60f * this.density
                rotationX = tilt
                translationX = dx
                translationY = dy - (1f - drop) * hc * 0.7f + settle
                alpha = a
            })
        }
        Box(Modifier.fillMaxSize().graphicsLayer { val z = 1f + 1.2f * fade * fade; scaleX = z; scaleY = z }) {
            Canvas(Modifier.fillMaxSize()) { drawOval(Color.Black.copy(alpha = 0.5f), Offset(left + wc * 0.04f, top + hc * 0.93f), Size(wc * 0.92f, hc * 0.09f)) }
            val at = Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }.size(dp(wc), dp(hc))
            AsyncImage(java.io.File(shut), null, at, contentScale = ContentScale.FillBounds)
            if (hole != null) AsyncImage(java.io.File(hole), null, at.graphicsLayer { alpha = shown }, contentScale = ContentScale.FillBounds)
            Box(Modifier.fillMaxSize().clip(outside)) {
                AsyncImage(java.io.File(tray), null, at.graphicsLayer { translationX = dx; translationY = dy; alpha = shown }, contentScale = ContentScale.FillBounds)
                // Le disque est posé : il rentre avec le tiroir et disparaît derrière la façade.
                if (close > 0f) disc(shown)
            }
            // Tant que le tiroir n'a pas commencé à rentrer, le disque arrive par le dessus, devant la console.
            if (close <= 0f) disc(((open - 0.6f) / 0.3f).coerceIn(0f, 1f))
        }
    }
}

/**
 * Console où le jeu entre par une fente visible sur la vue. Le support est posé dans un parallélogramme : son bord bas suit la fente et
 * sa hauteur suit le sens où il avance (debout pour une cartouche qui descend, couché pour une carte ou un disque poussés par l'avant) ;
 * tout ce qui a franchi la fente est caché. Avec deux vues, le volet s'ouvre d'abord et se referme ensuite. Borne d'arcade : c'est une
 * pièce qui tombe dans le monnayeur, puis l'écran s'allume.
 */
@Composable
internal fun SlotInsert(
    views: Map<String, String>, spec: SlotSpec, open: Float, drop: Float, click: Float, close: Float, boot: Float, fade: Float,
    title: String, cover: String?, modifier: Modifier, support: @Composable (Dp, Modifier) -> Unit,
) {
    val shut = views["vue"] ?: views.getValue("fermee")
    val opened = if ("vue" in views) null else views["ouverte"]
    val ratio = remember(shut) { imageRatio(shut) }
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val bw = constraints.maxWidth.toFloat()
        val bh = constraints.maxHeight.toFloat()
        // Une cartouche qui arrive par le dessus a besoin de place au-dessus de la console.
        val upright = !spec.coin && spec.way > 45f && spec.way < 135f
        val wc = minOf(bw * 0.96f, bh * (if (upright) 0.60f else 0.78f) * ratio)
        val hc = wc / ratio
        val left = (bw - wc) / 2f
        val top = (bh - hc) / 2f + bh * (if (upright) 0.12f else 0.04f)
        val ex = left + spec.cx * wc
        val ey = top + spec.cy * hc
        val w = spec.rx * 2f * wc
        val boxH = w * 2.6f
        val scr = spec.screen
        val sx = if (scr != null) left + scr.cx * wc else bw / 2f
        val sy = if (scr != null) top + scr.cy * hc else bh / 2f
        fun dp(px: Float) = with(density) { px.toDp() }
        val up = open * (1f - close)                         // volet : 0 fermé, 1 ouvert
        val slant = Math.toRadians(spec.slant.toDouble())
        val way = Math.toRadians(spec.way.toDouble())
        val ux = cos(slant).toFloat(); val uy = sin(slant).toFloat()
        val vx = cos(way).toFloat() * spec.flat; val vy = sin(way).toFloat() * spec.flat
        // Avancée du bord bas du support le long de sa hauteur : négative tant qu'il n'a pas atteint la fente, puis ce qui s'enfonce.
        val push = (click * 2.2f).coerceAtMost(1f)
        val bounce = if (click > 0.45f && spec.depth < 0.6f) sin((click - 0.45f) / 0.55f * Math.PI).toFloat() * -w * 0.02f else 0f
        val tau = -(1f - drop) * w * 1.9f + push * spec.depth * w + bounce
        // Un support qui s'enfonce vers le fond (en montant dans l'image) serait vu comme dans un miroir : on le remet à l'endroit. Carte PC Engine
        // et disques : étiquette lisible, c'est le haut qui entre. Cartouche NES : les contacts entrent, l'étiquette est à l'envers pour le joueur.
        val mirrored = ux * vy - uy * vx < 0f
        val facing = if (!mirrored) Modifier else if (spec.topFirst || spec.disc) Modifier.graphicsLayer { scaleY = -1f } else Modifier.graphicsLayer { scaleX = -1f }
        // Point (x, y) du support → fente + (x − w/2)·u + (y − hauteur + avancée)·v.
        val m = Matrix()
        m.values[0] = ux; m.values[1] = uy; m.values[4] = vx; m.values[5] = vy
        m.values[12] = ex - w / 2f * ux + (tau - boxH) * vx
        m.values[13] = ey - w / 2f * uy + (tau - boxH) * vy
        // Côté « pas encore entré » : celui d'où vient le support.
        var nx = -uy; var ny = ux
        if (nx * vx + ny * vy < 0f) { nx = -nx; ny = -ny }
        val far = (bw + bh) * 3f
        val before = GenericShape { _, _ ->
            moveTo(ex - ux * far, ey - uy * far); lineTo(ex + ux * far, ey + uy * far)
            lineTo(ex + ux * far - nx * far, ey + uy * far - ny * far); lineTo(ex - ux * far - nx * far, ey - uy * far - ny * far); close()
        }
        Box(Modifier.fillMaxSize().graphicsLayer { val z = 1f + (if (scr != null) 2.6f else 1.2f) * fade * fade; scaleX = z; scaleY = z; transformOrigin = TransformOrigin(sx / bw, sy / bh) }) {
            Canvas(Modifier.fillMaxSize()) { drawOval(Color.Black.copy(alpha = 0.45f), Offset(left + wc * 0.05f, top + hc * 0.94f), Size(wc * 0.9f, hc * 0.07f)) }
            val at = Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }.size(dp(wc), dp(hc))
            AsyncImage(java.io.File(shut), null, at, contentScale = ContentScale.FillBounds)
            if (opened != null) AsyncImage(java.io.File(opened), null, at.graphicsLayer { alpha = (up * 2.5f).coerceAtMost(1f) }, contentScale = ContentScale.FillBounds)
            if (spec.coin) {
                // La pièce arrive en cloche, se présente de profil devant la fente et disparaît dedans.
                val d = w * 1.7f
                val px = ex - (1f - drop) * wc * 0.42f
                val py = ey - (1f - drop) * hc * 0.16f - sin(drop * Math.PI).toFloat() * hc * 0.10f
                Box(
                    Modifier.offset { IntOffset((px - d / 2f).roundToInt(), (py - d / 2f).roundToInt()) }.size(dp(d)).graphicsLayer {
                        scaleX = 1f - 0.8f * drop
                        alpha = if (drop >= 1f) (1f - click * 6f).coerceAtLeast(0f) else (drop * 6f).coerceAtMost(1f)
                    }.clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFFFFE9A0), Color(0xFFD9A520)))).border(dp(d * 0.08f), Color(0xFFB8860B), CircleShape),
                )
            } else {
                // Le fondu du volet qui se referme emporte ce qui dépasse encore.
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (opened != null) 1f - close else 1f }.clip(before)) {
                    Box(
                        Modifier.size(dp(w), dp(boxH)).drawWithContent { withTransform({ transform(m) }) { this@drawWithContent.drawContent() } },
                        contentAlignment = Alignment.BottomCenter,
                    ) { support(dp(w), facing) }
                }
            }
            if (scr != null && boot > 0f) {
                val sw = scr.w * wc
                val sh = scr.h * hc
                BootScreen(
                    boot, title, cover, scr.lit,
                    Modifier.offset { IntOffset((sx - sw / 2f).roundToInt(), (sy - sh / 2f).roundToInt()) }.size(dp(sw), dp(sh)).graphicsLayer { rotationZ = scr.angle },
                )
            }
        }
    }
}
