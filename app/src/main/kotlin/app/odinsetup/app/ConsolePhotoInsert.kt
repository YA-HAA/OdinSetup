package app.odinsetup.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.roundToInt

/**
 * Où le jeu entre, sur la vraie photo d'une console. Les mesures sont des fractions du cadre de la console dans l'image (sa partie non
 * transparente), pour ne pas dépendre des marges de la photo.
 * [lid] vrai : couvercle rond vu de trois quarts, centre ([cx], [cy]) et demi-axes ([rx], [ry]).
 * [lid] faux : fente à cartouche, milieu de la fente en ([cx], [cy]), demi-largeur de la cartouche [rx], penchée de [angle] degrés.
 */
internal class PhotoZone(val lid: Boolean, val cx: Float, val cy: Float, val rx: Float, val ry: Float = 0f, val angle: Float = 0f)

/** Zones connues, mesurées sur les photos téléchargées. Une console absente d'ici garde le gros plan dessiné. */
internal fun photoZone(system: String): PhotoZone? = when (system) {
    "gc" -> PhotoZone(true, 0.515f, 0.231f, 0.19f, 0.105f)
    "gba" -> PhotoZone(false, 0.51f, 0.09f, 0.21f, angle = 6.5f)
    else -> null
}

/** Cadre de la partie visible (non transparente) d'une photo, en fractions de l'image, et rapport largeur / hauteur de l'image. */
internal class PhotoFrame(val l: Float, val t: Float, val r: Float, val b: Float, val ratio: Float)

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
    for (y in 0 until h) for (x in 0 until w) if ((px[y * w + x] ushr 24) > 24) {
        if (x < l) l = x
        if (x > r) r = x
        if (y < t) t = y
        if (y > b) b = y
    }
    if (r < l || b < t) PhotoFrame(0f, 0f, 1f, 1f, w.toFloat() / h)
    else PhotoFrame(l.toFloat() / w, t.toFloat() / h, (r + 1f) / w, (b + 1f) / h, w.toFloat() / h)
}.getOrNull()

/**
 * Insertion sur la vraie photo de la console.
 * Couvercle : il est découpé dans la photo elle-même et bascule vers l'arrière autour de sa charnière ; la cuve du lecteur apparaît dessous,
 * le disque s'y pose à plat, puis le couvercle retombe et la photo redevient entière.
 * Cartouche : elle descend derrière la console, penchée comme elle, et s'enfonce dans la fente.
 */
@Composable
internal fun PhotoInsert(
    photo: String, frame: PhotoFrame, zone: PhotoZone, open: Float, drop: Float, click: Float, close: Float, modifier: Modifier,
    support: @Composable (Dp, Modifier) -> Unit,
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
        val zx = (bw - iw) / 2f + frame.l * iw + zone.cx * cw
        val zy = (bh - ih) / 2f + frame.t * ih + zone.cy * ch
        val zrx = zone.rx * cw
        val file = java.io.File(photo)
        if (zone.lid) {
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
            val fall = with(density) { 300.dp.toPx() }
            val settle = kotlin.math.sin(click * Math.PI).toFloat() * 2f * density.density
            support(with(density) { d.toDp() }, Modifier.offset { IntOffset((zx - d / 2f).roundToInt(), (zy - d / 2f).roundToInt()) }.graphicsLayer {
                cameraDistance = 60f * this.density
                rotationX = tilt
                translationY = -(1f - drop) * fall + settle
            })
            if (close >= 0.5f) lid()
        } else {
            // Cartouche : dessinée avant la photo, elle passe derrière la console et disparaît dans la fente.
            val w = zrx * 2f
            val fall = with(density) { 280.dp.toPx() }
            val push = (click * 2.2f).coerceAtMost(1f)
            val bounce = if (click > 0.45f) kotlin.math.sin((click - 0.45f) / 0.55f * Math.PI).toFloat() * -3f * density.density else 0f
            support(with(density) { w.toDp() }, Modifier.offset { IntOffset((zx - w / 2f).roundToInt(), (zy - w).roundToInt()) }.graphicsLayer {
                rotationZ = zone.angle
                translationY = -(1f - drop) * fall + push * w * 0.45f + bounce
            })
            AsyncImage(file, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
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
