package app.odinsetup.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/** Famille de boîtier : boîtier DVD, boîtier CD cristal à charnière, boîte en carton, coque plastique noire, boîtier fin. */
internal enum class CaseKind { DVD, JEWEL, CARDBOARD, CLAMSHELL, SLIM }

/** Boîtier d'une console : famille et rapport largeur / hauteur habituel de la jaquette. */
internal class CaseSpec(val kind: CaseKind, val ratio: Float)

internal fun caseSpec(system: String): CaseSpec = when (system) {
    "gc", "wii", "wiiu", "ps2", "ps3", "xbox", "xbox360" -> CaseSpec(CaseKind.DVD, 0.71f)
    "psx", "dreamcast", "saturn", "pcengine", "segacd" -> CaseSpec(CaseKind.JEWEL, 1.12f)
    "psp" -> CaseSpec(CaseKind.SLIM, 0.59f)
    "switch" -> CaseSpec(CaseKind.SLIM, 0.62f)
    "nds", "n3ds" -> CaseSpec(CaseKind.DVD, 1.1f)
    "megadrive", "mastersystem", "gamegear", "sega32x" -> CaseSpec(CaseKind.CLAMSHELL, 0.72f)
    "snes", "n64" -> CaseSpec(CaseKind.CARDBOARD, 1.4f)
    "gb", "gbc", "gba" -> CaseSpec(CaseKind.CARDBOARD, 1f)
    "nes", "arcade" -> CaseSpec(CaseKind.CARDBOARD, 0.72f)
    else -> CaseSpec(CaseKind.DVD, 0.71f)
}

/**
 * La jaquette dans son boîtier, à la façon de la console : plastique et tranche d'un boîtier DVD, charnière d'un boîtier CD, bord d'une boîte
 * en carton. Le boîtier prend les proportions de l'image une fois chargée (les jaquettes n'ont pas toutes le même format selon la région).
 */
@Composable
internal fun GameCase(
    system: String, title: String, url: String?, height: Dp, modifier: Modifier = Modifier, maxWidth: Dp = height * 1.5f, tiltY: Float = 0f,
    fit: Boolean = false, onCoverError: (String) -> Unit = {},
) {
    val spec = caseSpec(system)
    var ratio by remember(url) { mutableStateOf(spec.ratio) }
    var sized by remember(url) { mutableStateOf(false) }
    val w = if (height * ratio > maxWidth) maxWidth else height * ratio
    val h = w / ratio
    // Boîtier en plastique transparent : pas de cadre noir autour de la jaquette, seulement une arête claire et, pour un boîtier CD,
    // la charnière translucide à gauche.
    val hinge = if (spec.kind == CaseKind.JEWEL) h * 0.085f else 0.dp
    val corner = when (spec.kind) { CaseKind.CARDBOARD -> 2.dp; CaseKind.JEWEL -> 3.dp; else -> 5.dp }
    val shape = RoundedCornerShape(corner)
    Box(modifier.width(w).height(h).shadow(12.dp, shape, clip = false).clip(shape)) {
        Box(Modifier.fillMaxSize().padding(start = hinge).background(Color(0xFF242932)), contentAlignment = Alignment.Center) {
            Text(title, color = Color.White, textAlign = TextAlign.Center, fontSize = 12.sp, maxLines = 5, modifier = Modifier.padding(8.dp))
            if (url != null) AsyncImage(
                url, title, Modifier.fillMaxSize(), contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                onSuccess = { s ->
                    // Une seule fois, et arrondi : changer la taille du boîtier relance le chargement de l'image, qui ne doit pas la rechanger en boucle.
                    val d = s.result.drawable
                    if (!sized && d.intrinsicWidth > 0 && d.intrinsicHeight > 0) {
                        sized = true
                        ratio = (Math.round(d.intrinsicWidth.toFloat() / d.intrinsicHeight * 20f) / 20f).coerceIn(0.55f, 1.6f)
                    }
                },
                onError = { e -> onCoverError(e.result.throwable.toString()) },
            )
        }
        when (spec.kind) {
            CaseKind.JEWEL -> Box(Modifier.width(hinge).fillMaxHeight().background(Color(0x40FFFFFF))) {
                Box(Modifier.padding(start = hinge * 0.28f).width(hinge * 0.12f).fillMaxHeight().background(Color(0x59FFFFFF)))
                Box(Modifier.padding(start = hinge * 0.66f).width(hinge * 0.12f).fillMaxHeight().background(Color(0x59FFFFFF)))
            }
            CaseKind.CARDBOARD -> Box(Modifier.width(h * 0.012f).fillMaxHeight().background(Color(0x33000000)))
            else -> Box(Modifier.width(h * 0.035f).fillMaxHeight().background(Brush.horizontalGradient(listOf(Color(0x47FFFFFF), Color.Transparent))))
        }
        if (spec.kind != CaseKind.CARDBOARD) Box(
            Modifier.fillMaxSize().border(if (h * 0.008f > 1.dp) h * 0.008f else 1.dp, Brush.linearGradient(listOf(Color(0x99FFFFFF), Color(0x26FFFFFF), Color(0x59FFFFFF))), shape),
        )
        // Brillance du plastique : une bande claire en biais, qui glisse un peu avec l'inclinaison.
        Box(
            Modifier.fillMaxSize().background(
                Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.20f), 0.22f to Color.White.copy(alpha = 0.04f), 0.5f to Color.Transparent, 0.82f to Color.Transparent, 1f to Color.White.copy(alpha = 0.07f),
                    start = Offset(-tiltY * 10f, 0f), end = Offset(520f - tiltY * 10f, 760f),
                ),
            ),
        )
    }
}
