package app.odinsetup.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Façon dont le jeu entre dans la console, sur sa vraie photo. */
internal enum class ZoneKind {
    /** Couvercle rond vu de trois quarts : il bascule vers l'arrière, le disque se pose, il retombe. */
    LID,
    /** Fente visible sur la photo : la cartouche passe devant la console et s'enfonce dans la fente. */
    SLOT,
    /** Fente sur la tranche du haut, côté caché : la cartouche descend derrière la console. */
    BEHIND,
    /** Console portable : on la voit de dos le temps d'enfoncer la cartouche, puis elle se retourne du bon côté. */
    FLIP,
}

/** Écran de la console sur la photo : centre, largeur et hauteur (fractions du cadre de la console), penché de [angle] degrés. */
internal class PhotoScreen(val cx: Float, val cy: Float, val w: Float, val h: Float, val angle: Float, val lit: Color = Color(0xFFF2F4F5))

/**
 * Où le jeu entre, sur la vraie photo d'une console. Les mesures sont des fractions du cadre de la console dans l'image (sa partie non
 * transparente), pour ne pas dépendre des marges de la photo.
 * Couvercle : centre ([cx], [cy]) et demi-axes ([rx], [ry]) de l'ovale.
 * Cartouche : ([cx], [cy]) est l'entrée de la fente, [rx] la demi-largeur de la cartouche, [angle] son inclinaison (0 : elle descend tout
 * droit), [depth] ce qui s'enfonce (en largeurs de cartouche), [flat] l'angle sous lequel on la voit quand elle entre couchée.
 */
internal class PhotoZone(
    val kind: ZoneKind, val cx: Float, val cy: Float, val rx: Float, val ry: Float = 0f, val angle: Float = 0f,
    val depth: Float = 0.3f, val flat: Float = 0f, val screen: PhotoScreen? = null,
)

/** Zones mesurées sur les photos téléchargées. Une console absente d'ici garde le gros plan dessiné. */
internal fun photoZone(system: String): PhotoZone? = when (system) {
    "gc" -> PhotoZone(ZoneKind.LID, 0.515f, 0.231f, 0.19f, 0.105f)
    "dreamcast" -> PhotoZone(ZoneKind.LID, 0.52f, 0.25f, 0.29f, 0.19f)
    "saturn" -> PhotoZone(ZoneKind.LID, 0.565f, 0.27f, 0.185f, 0.115f)
    "megadrive" -> PhotoZone(ZoneKind.SLOT, 0.565f, 0.27f, 0.17f, angle = 4f)
    "snes" -> PhotoZone(ZoneKind.SLOT, 0.74f, 0.25f, 0.17f, angle = 3f)
    "n64" -> PhotoZone(ZoneKind.SLOT, 0.62f, 0.195f, 0.19f, angle = 10.8f)
    // Cartouche poussée à plat par l'avant : elle arrive du bas à gauche et disparaît dans la trappe.
    "nes" -> PhotoZone(ZoneKind.SLOT, 0.26f, 0.47f, 0.12f, angle = -113f, depth = 0.65f, flat = 55f)
    "pcengine" -> PhotoZone(ZoneKind.SLOT, 0.46f, 0.29f, 0.11f, angle = -122f, depth = 0.45f, flat = 55f)
    "gb" -> PhotoZone(ZoneKind.FLIP, 0.69f, 0.10f, 0.195f, angle = 13f, depth = 1.1f, screen = PhotoScreen(0.555f, 0.315f, 0.35f, 0.243f, 12f, Color(0xFF9BBC0F)))
    "gbc" -> PhotoZone(ZoneKind.FLIP, 0.65f, 0.10f, 0.255f, angle = 12f, depth = 1.0f, screen = PhotoScreen(0.56f, 0.29f, 0.39f, 0.266f, 14f))
    "gba" -> PhotoZone(ZoneKind.FLIP, 0.51f, 0.09f, 0.21f, angle = 6.5f, depth = 0.45f, screen = PhotoScreen(0.50f, 0.57f, 0.40f, 0.34f, 10f))
    "nds" -> PhotoZone(ZoneKind.BEHIND, 0.64f, 0.13f, 0.08f, angle = 11f, depth = 1.5f, screen = PhotoScreen(0.60f, 0.317f, 0.32f, 0.26f, 11f))
    "switch" -> PhotoZone(ZoneKind.BEHIND, 0.635f, 0.225f, 0.06f, angle = -17f, depth = 1.9f, screen = PhotoScreen(0.485f, 0.567f, 0.57f, 0.435f, -17f))
    else -> null
}

/** Cadre de la partie visible (non transparente) d'une photo, en fractions de l'image, rapport largeur / hauteur, et couleur moyenne de la console. */
internal class PhotoFrame(val l: Float, val t: Float, val r: Float, val b: Float, val ratio: Float, val color: Color = Color(0xFF8A8F98))

internal fun photoFrame(path: String): PhotoFrame? = runCatching {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, o)
    if (o.outWidth <= 0 || o.outHeight <= 0) return null
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / sample > 320) sample *= 2
    val bmp = android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val w = bmp.width
    val h = bmp.height
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    bmp.recycle()
    var l = w; var t = h; var r = -1; var b = -1
    var sr = 0L; var sg = 0L; var sb = 0L; var n = 0L
    for (y in 0 until h) for (x in 0 until w) {
        val c = px[y * w + x]
        val a = c ushr 24
        if (a > 24) {
            if (x < l) l = x
            if (x > r) r = x
            if (y < t) t = y
            if (y > b) b = y
        }
        if (a > 200) { sr += (c shr 16) and 255; sg += (c shr 8) and 255; sb += c and 255; n++ }
    }
    val color = if (n > 0) Color((sr / n).toInt(), (sg / n).toInt(), (sb / n).toInt()) else Color(0xFF8A8F98)
    if (r < l || b < t) PhotoFrame(0f, 0f, 1f, 1f, w.toFloat() / h, color)
    else PhotoFrame(l.toFloat() / w, t.toFloat() / h, (r + 1f) / w, (b + 1f) / h, w.toFloat() / h, color)
}.getOrNull()

private fun Color.shade(k: Float) = Color(red * k, green * k, blue * k, alpha)

/**
 * Insertion sur la vraie photo de la console (voir [ZoneKind] pour les quatre façons).
 * [boot] : la console démarre — si son écran est connu, il s'allume, le titre descend puis la jaquette apparaît.
 * [fade] : on plonge dans l'écran pendant le passage au noir.
 */
@Composable
internal fun PhotoInsert(
    photo: String, frame: PhotoFrame, zone: PhotoZone, open: Float, drop: Float, click: Float, close: Float, boot: Float, fade: Float,
    title: String, cover: String?, modifier: Modifier, support: @Composable (Dp, Modifier) -> Unit,
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val bw = constraints.maxWidth.toFloat()
        val bh = constraints.maxHeight.toFloat()
        // Image affichée entière (« Fit ») : sa place dans la boîte, puis le cadre de la console dans l'image, puis la zone.
        val iw = minOf(bw, bh * frame.ratio)
        val ih = iw / frame.ratio
        val cw = (frame.r - frame.l) * iw
        val ch = (frame.b - frame.t) * ih
        val left = (bw - iw) / 2f + frame.l * iw
        val top = (bh - ih) / 2f + frame.t * ih
        val zx = left + zone.cx * cw
        val zy = top + zone.cy * ch
        val zrx = zone.rx * cw
        val file = java.io.File(photo)
        val scr = zone.screen
        val sx = if (scr != null) left + scr.cx * cw else bw / 2f
        val sy = if (scr != null) top + scr.cy * ch else bh / 2f
        // Cartouche : son bas (les contacts) est posé sur le point (x, y), elle est tournée de [angle] et glisse dans ce sens-là.
        val cart: @Composable (Float, Float, Float, Float) -> Unit = { x, y, angle, travel ->
            val w = zrx * 2f
            val rad = Math.toRadians(angle.toDouble())
            val dx = -sin(rad).toFloat()
            val dy = cos(rad).toFloat()
            Box(
                Modifier.offset { IntOffset((x - w / 2f).roundToInt(), (y - w * 2.4f).roundToInt()) }.size(with(density) { w.toDp() }, with(density) { (w * 2.4f).toDp() })
                    .graphicsLayer { transformOrigin = TransformOrigin(0.5f, 1f); rotationZ = angle; translationX = dx * travel; translationY = dy * travel },
                contentAlignment = Alignment.BottomCenter,
            ) {
                support(with(density) { w.toDp() }, if (zone.flat != 0f) Modifier.graphicsLayer { transformOrigin = TransformOrigin(0.5f, 1f); cameraDistance = 60f * this.density; rotationX = zone.flat } else Modifier)
            }
        }
        val fall = with(density) { 280.dp.toPx() }
        val push = (click * 2.2f).coerceAtMost(1f)
        val bounce = if (click > 0.45f) sin((click - 0.45f) / 0.55f * Math.PI).toFloat() * -3f * density.density else 0f
        val travel = -(1f - drop) * fall + push * zone.depth * zrx * 2f + bounce
        Box(Modifier.fillMaxSize().graphicsLayer { val s = 1f + 2.6f * fade * fade; scaleX = s; scaleY = s; transformOrigin = TransformOrigin(sx / bw, sy / bh) }) {
            when (zone.kind) {
                ZoneKind.LID -> {
                    val zry = zone.ry * ch
                    val up = open * (1f - close)      // 0 : couvercle fermé, 1 : ouvert
                    AsyncImage(file, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    Canvas(Modifier.fillMaxSize()) {
                        val a = (up * 4f).coerceAtMost(1f)
                        drawOval(Color(0xFF050607).copy(alpha = a), Offset(zx - zrx * 0.95f, zy - zry * 0.95f), Size(zrx * 1.9f, zry * 1.9f))
                        drawOval(Color(0xFF1E2228).copy(alpha = a), Offset(zx - zrx * 0.82f, zy - zry * 0.80f), Size(zrx * 1.64f, zry * 1.6f))
                        drawOval(Color(0xFF8E95A3).copy(alpha = a), Offset(zx - zrx * 0.13f, zy - zry * 0.13f), Size(zrx * 0.26f, zry * 0.26f))
                    }
                    val lid: @Composable () -> Unit = {
                        Box(
                            Modifier.fillMaxSize().graphicsLayer {
                                // Charnière à l'arrière du couvercle (le haut de l'ovale) : passé 90°, on voit son dessous, plus sombre.
                                transformOrigin = TransformOrigin(zx / bw, (zy - zry) / bh)
                                cameraDistance = 60f * this.density
                                rotationX = 128f * up
                            }.clip(GenericShape { _, _ -> addOval(Rect(zx - zrx, zy - zry, zx + zrx, zy + zry)) }),
                        ) {
                            AsyncImage(
                                file, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                                colorFilter = if (up > 0.72f) ColorFilter.tint(Color.Black.copy(alpha = 0.4f), BlendMode.SrcAtop) else null,
                            )
                        }
                    }
                    if (close < 0.5f) lid()
                    // Le disque est couché au même angle que le couvercle (rapport des deux axes de l'ovale) et à sa taille.
                    val tilt = Math.toDegrees(kotlin.math.acos((zry / zrx).coerceIn(0.2f, 1f)).toDouble()).toFloat()
                    val d = zrx * 2f * 0.88f
                    val settle = sin(click * Math.PI).toFloat() * 2f * density.density
                    support(with(density) { d.toDp() }, Modifier.offset { IntOffset((zx - d / 2f).roundToInt(), (zy - d / 2f).roundToInt()) }.graphicsLayer {
                        cameraDistance = 60f * this.density
                        rotationX = tilt
                        translationY = -(1f - drop) * with(density) { 300.dp.toPx() } + settle
                    })
                    if (close >= 0.5f) lid()
                }
                ZoneKind.SLOT -> {
                    AsyncImage(file, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    // La cartouche est devant la console ; tout ce qui dépasse la fente est caché, comme si c'était entré dedans.
                    val rad = Math.toRadians(zone.angle.toDouble())
                    val dx = -sin(rad).toFloat()
                    val dy = cos(rad).toFloat()
                    val far = (bw + bh) * 3f
                    Box(Modifier.fillMaxSize().clip(GenericShape { _, _ ->
                        moveTo(zx - dy * far, zy + dx * far); lineTo(zx + dy * far, zy - dx * far)
                        lineTo(zx + dy * far - dx * far, zy - dx * far - dy * far); lineTo(zx - dy * far - dx * far, zy + dx * far - dy * far); close()
                    })) { cart(zx, zy, zone.angle, travel) }
                }
                ZoneKind.BEHIND -> {
                    cart(zx, zy, zone.angle, travel)
                    AsyncImage(file, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
                ZoneKind.FLIP -> {
                    // 0° : de face ; 180° : de dos. La console pivote autour de son milieu.
                    val turn = 180f * (open - close)
                    val mid = (left + cw / 2f) / bw
                    if (turn < 90f) AsyncImage(file, null, Modifier.fillMaxSize().graphicsLayer { transformOrigin = TransformOrigin(mid, 0.5f); cameraDistance = 90f * this.density; rotationY = turn }, contentScale = ContentScale.Fit)
                    else Box(Modifier.fillMaxSize().graphicsLayer { transformOrigin = TransformOrigin(mid, 0.5f); cameraDistance = 90f * this.density; rotationY = turn - 180f }) {
                        // Le dos : la silhouette de la photo, retournée et unie, avec le logement de la cartouche et la trappe des piles.
                        val body = frame.color.shade(0.9f)
                        val w = zrx * 2f
                        AsyncImage(
                            file, null,
                            Modifier.fillMaxSize().graphicsLayer { transformOrigin = TransformOrigin(mid, 0.5f); scaleX = -1f; compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                                drawContent()
                                rotate(zone.angle, Offset(zx, zy)) {
                                    val r = CornerRadius(w * 0.05f)
                                    drawRoundRect(body.shade(0.62f), Offset(zx - w * 0.54f, zy - w * 0.1f), Size(w * 1.08f, w * (zone.depth + 0.14f)), r, blendMode = BlendMode.SrcAtop)
                                    drawRoundRect(body.shade(1.12f), Offset(zx - w * 0.5f, zy + w * (zone.depth + 0.12f)), Size(w, w * 0.035f), r, blendMode = BlendMode.SrcAtop)
                                    drawRoundRect(body.shade(0.8f), Offset(zx - w * 0.42f, zy + w * (zone.depth + 0.55f)), Size(w * 0.84f, w * 0.75f), r, blendMode = BlendMode.SrcAtop)
                                    drawRoundRect(body.shade(0.95f), Offset(zx - w * 0.40f, zy + w * (zone.depth + 0.57f)), Size(w * 0.80f, w * 0.71f), r, blendMode = BlendMode.SrcAtop)
                                }
                            },
                            contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(body, BlendMode.SrcIn),
                        )
                        // De dos, tout est inversé gauche-droite : la fente est de l'autre côté du milieu et penche dans l'autre sens.
                        cart(2f * (left + cw / 2f) - zx, zy, -zone.angle, travel)
                    }
                }
            }
            if (scr != null && boot > 0f) {
                val w = scr.w * cw * 0.94f
                val h = scr.h * ch * 0.94f
                BootScreen(
                    boot, title, cover, scr.lit,
                    Modifier.offset { IntOffset((sx - w / 2f).roundToInt(), (sy - h / 2f).roundToInt()) }.size(with(density) { w.toDp() }, with(density) { h.toDp() })
                        .graphicsLayer { rotationZ = scr.angle },
                )
            }
        }
    }
}

/** Planche des photos de consoles (auto-test avec captures) : sert à repérer, pour chaque console, où se trouvent le couvercle ou la fente. */
@Composable
internal fun ConsoleBoard(photos: Map<String, String>, page: Int) {
    val keys = photos.keys.sorted().drop(page * 6).take(6)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF565B64))) {
        val cols = if (maxWidth > maxHeight) 3 else 2
        Column(Modifier.fillMaxSize().padding(6.dp)) {
            keys.chunked(cols).forEach { line ->
                Row(Modifier.weight(1f).fillMaxSize()) {
                    line.forEach { k ->
                        Box(Modifier.weight(1f).fillMaxSize().padding(4.dp)) {
                            AsyncImage(java.io.File(photos.getValue(k)), k, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            Text(k, Modifier.align(Alignment.TopStart).background(Color.Black).padding(horizontal = 4.dp), color = Color.White, fontSize = 12.sp)
                        }
                    }
                    repeat(cols - line.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}


/** Vrai pour un écran à cristaux verts (Game Boy) : tout y est affiché en nuances de vert. */
private fun Color.isGreenScreen() = green > red + 0.12f && green > blue + 0.3f

/**
 * Ce que l'écran de la console affiche quand le jeu démarre : il s'allume, le nom du jeu descend comme un logo de démarrage,
 * puis l'écran-titre du jeu (à défaut, sa jaquette) remplit tout l'écran, pixels nets. Sur un écran vert, l'image passe en nuances de vert.
 * [lit] : couleur de l'écran allumé ; clair = écran à cristaux, le reste démarre sur fond sombre.
 */
@Composable
internal fun BootScreen(boot: Float, title: String, image: String?, lit: Color, modifier: Modifier) {
    val green = lit.isGreenScreen()
    val back = if (green) lit else Color(0xFF0B0E14)
    val ink = if (green) Color(0xFF14210A) else Color(0xFFF2F4F8)
    BoxWithConstraints(
        modifier.graphicsLayer { alpha = (boot * 5f).coerceAtMost(1f) }.clip(RoundedCornerShape(2.dp)).background(back),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        // Lueur d'allumage, du centre vers les bords.
        if (!green) Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF263247).copy(alpha = (boot * 4f).coerceAtMost(1f)), Color.Transparent))))
        // Le nom descend du haut et s'arrête au milieu ; sa taille suit sa longueur pour toujours tenir dans l'écran.
        val fallIn = ((boot - 0.08f) / 0.42f).coerceIn(0f, 1f)
        val size = w * when { title.length > 30 -> 0.066f; title.length > 18 -> 0.082f; else -> 0.105f }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = with(density) { (w * 0.05f).toDp() }).graphicsLayer { translationY = -(1f - fallIn) * h * 0.8f },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                title, color = ink, fontSize = with(density) { size.toSp() }, lineHeight = with(density) { (size * 1.14f).toSp() },
                fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            Box(Modifier.padding(top = with(density) { (h * 0.04f).toDp() }).size(with(density) { (w * 0.28f).toDp() }, with(density) { (h * 0.022f).coerceAtLeast(1.5f).toDp() }).background(ink.copy(alpha = 0.55f)))
        }
        if (image != null) {
            // Écran vert : l'image est ramenée à sa luminosité puis teintée, comme sur le vrai écran.
            val filter = if (green) androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
                0.299f * lit.red, 0.587f * lit.red, 0.114f * lit.red, 0f, 8f,
                0.299f * lit.green, 0.587f * lit.green, 0.114f * lit.green, 0f, 14f,
                0.299f * lit.blue, 0.587f * lit.blue, 0.114f * lit.blue, 0f, 4f,
                0f, 0f, 0f, 1f, 0f,
            ))) else null
            AsyncImage(
                image, null, Modifier.fillMaxSize().graphicsLayer { alpha = ((boot - 0.6f) / 0.25f).coerceIn(0f, 1f) }.background(back),
                contentScale = ContentScale.Crop, colorFilter = filter, filterQuality = androidx.compose.ui.graphics.FilterQuality.None,
            )
        }
        // Reflet de la vitre : un voile clair en biais, très léger.
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent, Color.Transparent))))
    }
}
