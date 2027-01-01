package app.odinsetup.app

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlin.math.abs

/**
 * Overlay de support (PNG transparent du pack « retro-media-overlay », CC BY-NC-SA 4.0).
 * Rien n'est embarqué dans l'APK : l'utilisateur copie les PNG dans OdinSetup/Assets/overlays.
 * [ratio] = hauteur / largeur ; [wx], [wy], [ww], [wh] = fenêtre transparente où passe la jaquette (cartouches) ; [disc] = disque rond ; [hole] = rayon du trou central (fraction de la largeur).
 */
internal class Overlay(val file: String, val ratio: Float, val wx: Float, val wy: Float, val ww: Float, val wh: Float, val disc: Boolean = false, val hole: Float = 0f)

internal object OverlayTable {
    val all: Map<String, Overlay> = mapOf(
        "nes" to Overlay("NES_Cartridge.png", 1.128f, 0.396f, 0.000f, 0.480f, 0.681f),
        "snes" to Overlay("SNES_Cartridge.png", 0.700f, 0.388f, 0.060f, 0.370f, 0.417f),
        "n64" to Overlay("N64_Cartridge.png", 0.666f, 0.249f, 0.083f, 0.502f, 0.839f),
        "gb" to Overlay("GB_Cartridge.png", 1.146f, 0.110f, 0.277f, 0.773f, 0.598f),
        "gbc" to Overlay("GBC_Cartridge_Clear.png", 1.130f, 0.138f, 0.352f, 0.724f, 0.554f),
        "gba" to Overlay("GBA_Cartridge.png", 0.579f, 0.125f, 0.212f, 0.750f, 0.674f),
        "nds" to Overlay("NDS_Cartridge.png", 1.058f, 0.126f, 0.223f, 0.750f, 0.531f),
        "n3ds" to Overlay("3DS_Cartridge.png", 0.996f, 0.084f, 0.227f, 0.760f, 0.584f),
        "megadrive" to Overlay("MegaDrive_Cartridge.png", 0.684f, 0.158f, 0.003f, 0.690f, 0.673f),
        "mastersystem" to Overlay("MasterSystem_Cartridge.png", 0.655f, 0.035f, 0.390f, 0.935f, 0.561f),
        "psvita" to Overlay("PSVita_Cartridge.png", 1.202f, 0.064f, 0.349f, 0.868f, 0.584f),
        "gc" to Overlay("GC_Disk.png", 1f, 0f, 0f, 1f, 1f, disc = true, hole = 0.065f),
        "wii" to Overlay("Wii_Disk.png", 1f, 0f, 0f, 1f, 1f, disc = true, hole = 0.065f),
        "wiiu" to Overlay("WiiU_Disk.png", 1f, 0f, 0f, 1f, 1f, disc = true, hole = 0.065f),
        "dreamcast" to Overlay("DreamCast_Disk.png", 1f, 0f, 0f, 1f, 1f, disc = true, hole = 0.074f),
        "saturn" to Overlay("SegaSaturn_Disk.png", 1f, 0f, 0f, 1f, 1f, disc = true, hole = 0.065f),
        "psx" to Overlay("PlayStation_Disk.png", 1f, 0f, 0f, 1f, 1f, disc = true, hole = 0.068f),
        "ps2" to Overlay("PS2_Disk.png", 1f, 0f, 0f, 1f, 1f, disc = true, hole = 0.064f),
        "ps3" to Overlay("PS3_Disk.png", 1f, 0f, 0f, 1f, 1f, disc = true, hole = 0.064f),
        "psp" to Overlay("PSP_Disk.png", 1f, 0f, 0f, 1f, 1f, disc = true),
    )
}

/** Support dessiné par un overlay : la jaquette est posée dessous, l'overlay (cartouche ou disque) par-dessus. Un disque tourne avec [spin]. */
@Composable
internal fun OverlayView(
    ov: Overlay, overlayFile: String, url: String?, title: String, width: Dp, spin: () -> Float, tiltY: Float, near: Float,
    modifier: Modifier = Modifier, onCoverError: (String) -> Unit = {},
) {
    if (ov.disc) {
        Box(modifier.size(width).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; rotationZ = spin() }.shadow((3f + 17f * near).dp, CircleShape, clip = false)) {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF1B1E24))) {
                url?.let { AsyncImage(it, title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { e -> onCoverError(e.result.throwable.toString()) }) }
            }
            AsyncImage(java.io.File(overlayFile), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            if (ov.hole > 0f) Canvas(Modifier.fillMaxSize()) { drawCircle(Color.Black, size.width * ov.hole, Offset(size.width / 2f, size.height / 2f), blendMode = BlendMode.Clear) }
        }
    } else {
        val h = width * ov.ratio
        Box(modifier.width(width).height(h).shadow((3f + 17f * near).dp, androidx.compose.foundation.shape.RoundedCornerShape(10.dp), clip = false)) {
            Box(Modifier.offset(width * ov.wx, h * ov.wy).width(width * ov.ww).height(h * ov.wh).background(Color(0xFF1E2228))) {
                url?.let { AsyncImage(it, title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { e -> onCoverError(e.result.throwable.toString()) }) }
            }
            AsyncImage(java.io.File(overlayFile), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            // Léger reflet qui bouge avec l'inclinaison.
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.10f + abs(tiltY) / 200f), Color.Transparent, Color.White.copy(alpha = 0.04f)), start = Offset(tiltY * 6f, 0f), end = Offset(300f + tiltY * 6f, 600f))))
        }
    }
}

/** Image de support scannée (Skraper / ScreenScraper « support-2D ») : le vrai disque ou la vraie cartouche, avec sa jaquette imprimée. Un disque tourne avec [spin]. */
@Composable
internal fun ScanView(file: String, disc: Boolean, width: Dp, spin: () -> Float, modifier: Modifier = Modifier) {
    if (!disc) {
        AsyncImage(java.io.File(file), null, modifier = modifier.size(width), imageLoader = svgLoader(), contentScale = ContentScale.Fit)
        return
    }
    // Le disque tourne, mais la lumière qui s'y reflète ne tourne pas avec lui : deux éclats fixes, comme sur un vrai disque.
    Box(modifier.size(width)) {
        AsyncImage(java.io.File(file), null, modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = spin() }, imageLoader = svgLoader(), contentScale = ContentScale.Fit)
        Canvas(Modifier.fillMaxSize()) { discSheen() }
    }
}

/**
 * Support scanné cadré au plus juste : l'image est recadrée sur sa partie visible (sans ses marges transparentes), et c'est cette partie
 * qui prend exactement la largeur demandée. Sert à l'insertion, où le bord de la cartouche doit tomber pile sur la fente de la console
 * (dans un carré, une cartouche haute paraissait plus étroite que la fente et une cartouche large flottait au-dessus).
 */
@Composable
internal fun TightScan(file: String, width: Dp, modifier: Modifier = Modifier) {
    val frame = remember(file) { photoFrame(file) }
    if (frame == null) { AsyncImage(java.io.File(file), null, modifier = modifier.size(width), imageLoader = svgLoader(), contentScale = ContentScale.Fit); return }
    val fw = (frame.r - frame.l).coerceAtLeast(0.05f)
    val fh = (frame.b - frame.t).coerceAtLeast(0.05f)
    val fullW = width / fw                       // largeur de l'image entière pour que sa partie visible fasse la largeur demandée
    val fullH = fullW / frame.ratio
    Box(modifier.size(width, fullH * fh).clipToBounds()) {
        AsyncImage(
            java.io.File(file), null,
            modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(x = -(fullW * frame.l), y = -(fullH * frame.t)).requiredSize(fullW, fullH),
            imageLoader = svgLoader(), contentScale = ContentScale.FillBounds,
        )
    }
}

/** Éclats de lumière fixes sur un disque : deux secteurs clairs opposés, adoucis sur leurs bords, entre le trou central et le bord. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.discSheen() {
    val r = size.minDimension / 2f
    val c = Offset(size.width / 2f, size.height / 2f)
    val ring = r * 0.59f
    val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = r * 0.74f)
    val box = androidx.compose.ui.geometry.Size(ring * 2f, ring * 2f)
    val corner = Offset(c.x - ring, c.y - ring)
    // Trois arcs superposés de plus en plus étroits : le centre de l'éclat est plus lumineux que ses bords.
    for ((start, strength) in listOf(-62f to 1f, 118f to 0.6f)) {
        for ((half, alpha) in listOf(17f to 0.06f, 11f to 0.07f, 5f to 0.08f)) {
            drawArc(Color.White.copy(alpha = alpha * strength), start - half, half * 2f, useCenter = false, topLeft = corner, size = box, style = stroke)
        }
    }
}
