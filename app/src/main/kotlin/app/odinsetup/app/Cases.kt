package app.odinsetup.app

import androidx.compose.foundation.background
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

/** Boîtier d'une console : famille, rapport largeur / hauteur habituel de la jaquette, couleur du plastique. */
internal class CaseSpec(val kind: CaseKind, val ratio: Float, val plastic: Color)

internal fun caseSpec(system: String): CaseSpec = when (system) {
    "gc" -> CaseSpec(CaseKind.DVD, 0.71f, Color(0xFF15171B))
    "wii" -> CaseSpec(CaseKind.DVD, 0.71f, Color(0xFFF1F2F4))
    "wiiu" -> CaseSpec(CaseKind.DVD, 0.71f, Color(0xFF2A8FD6))
    "ps2" -> CaseSpec(CaseKind.DVD, 0.71f, Color(0xFF101114))
    "psx", "dreamcast", "saturn", "pcengine" -> CaseSpec(CaseKind.JEWEL, 1.12f, Color(0xFF1B1D21))
    "psp" -> CaseSpec(CaseKind.SLIM, 0.59f, Color(0xFFE6E8EB))
    "switch" -> CaseSpec(CaseKind.SLIM, 0.62f, Color(0xFFD93636))
    "nds" -> CaseSpec(CaseKind.DVD, 1.1f, Color(0xFF17191D))
    "n3ds" -> CaseSpec(CaseKind.DVD, 1.1f, Color(0xFFF1F2F4))
    "megadrive", "mastersystem", "gamegear" -> CaseSpec(CaseKind.CLAMSHELL, 0.72f, Color(0xFF0D0E11))
    "snes", "n64" -> CaseSpec(CaseKind.CARDBOARD, 1.4f, Color(0xFF2A2D33))
    "gb", "gbc", "gba" -> CaseSpec(CaseKind.CARDBOARD, 1f, Color(0xFF2A2D33))
    "nes", "arcade" -> CaseSpec(CaseKind.CARDBOARD, 0.72f, Color(0xFF2A2D33))
    else -> CaseSpec(CaseKind.DVD, 0.71f, Color(0xFF15171B))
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
    val border = when (spec.kind) { CaseKind.CARDBOARD -> 0.dp; CaseKind.JEWEL -> h * 0.018f; else -> h * 0.026f }
    val spine = when (spec.kind) { CaseKind.JEWEL -> h * 0.09f; CaseKind.CARDBOARD -> h * 0.012f; else -> h * 0.035f }
    val corner = when (spec.kind) { CaseKind.CARDBOARD -> 2.dp; CaseKind.JEWEL -> 3.dp; else -> 6.dp }
    Box(modifier.width(w).height(h).shadow(12.dp, RoundedCornerShape(corner), clip = false).clip(RoundedCornerShape(corner)).background(spec.plastic)) {
        Box(
            Modifier.fillMaxSize().padding(start = spine + border, top = border, end = border, bottom = border).clip(RoundedCornerShape(2.dp)).background(Color(0xFF242932)),
            contentAlignment = Alignment.Center,
        ) {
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
        // Tranche du boîtier (charnière striée d'un boîtier CD, tranche plus sombre d'un boîtier DVD, arête d'une boîte en carton).
        val edge = if (spec.plastic.red + spec.plastic.green + spec.plastic.blue > 2f) Color(0x33000000) else Color(0x55000000)
        if (spec.kind == CaseKind.JEWEL) {
            // Charnière d'un boîtier CD : bande noire à gauche, avec deux nervures plus claires.
            Box(Modifier.width(spine + border).fillMaxHeight().background(Color(0xFF0B0C0E))) {
                Box(Modifier.padding(start = spine * 0.28f).width(spine * 0.12f).fillMaxHeight().background(Color(0xFF2E3138)))
                Box(Modifier.padding(start = spine * 0.66f).width(spine * 0.12f).fillMaxHeight().background(Color(0xFF2E3138)))
            }
        } else Box(Modifier.width(spine + border).fillMaxHeight().background(Brush.horizontalGradient(listOf(edge, Color.Transparent))))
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
