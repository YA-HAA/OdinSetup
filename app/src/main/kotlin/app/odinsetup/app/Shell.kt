package app.odinsetup.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Un jeu de couleurs : le fond, les surfaces, et l'accent (avec la couleur du texte posé dessus). */
internal class Palette(val name: String, val about: String, val bg: Color, val surface: Color, val surface2: Color, val line: Color, val accent: Color, val onAccent: Color)

/** Thèmes proposés dans Découvrir › Thèmes. Le premier est celui de la maquette validée. */
internal val palettes = listOf(
    Palette("Ambre", "Sombre, accent ambre : celui d'origine", Color(0xFF0C0E13), Color(0xFF151922), Color(0xFF171B24), Color(0xFF232836), Color(0xFFFFB547), Color(0xFF14110A)),
    Palette("Néon", "Noir profond, accent rose vif", Color(0xFF08080D), Color(0xFF14121C), Color(0xFF181624), Color(0xFF2A2440), Color(0xFFFF4FA3), Color(0xFF16040D)),
    Palette("Menthe", "Vert nuit, accent menthe", Color(0xFF0A1110), Color(0xFF121C1A), Color(0xFF15211F), Color(0xFF21322E), Color(0xFF5FE0B0), Color(0xFF04150F)),
    Palette("Océan", "Bleu nuit, accent cyan", Color(0xFF0A0F16), Color(0xFF121A26), Color(0xFF15202E), Color(0xFF213044), Color(0xFF5CC8FF), Color(0xFF03121C)),
    Palette("Console grise", "Gris anthracite, accent rouge", Color(0xFF111214), Color(0xFF1B1D21), Color(0xFF1F2126), Color(0xFF2E3138), Color(0xFFFF5A52), Color(0xFF180403)),
)

/** Couleurs de l'interface. Elles changent d'un coup quand l'utilisateur choisit un thème : tous les écrans qui les lisent se redessinent. */
internal object Skin {
    var bg by mutableStateOf(palettes[0].bg); private set
    var surface by mutableStateOf(palettes[0].surface); private set
    var surface2 by mutableStateOf(palettes[0].surface2); private set
    var line by mutableStateOf(palettes[0].line); private set
    var accent by mutableStateOf(palettes[0].accent); private set
    var onAccent by mutableStateOf(palettes[0].onAccent); private set
    val text = Color(0xFFEEF0F4)
    val muted = Color(0xFFB5BAC6)
    val soft = Color(0xFFC9CEDA)
    val ok = Color(0xFF6FD08C)
    val warn = Color(0xFFF2994A)
    val blue = Color(0xFF7CC4F2)

    fun use(name: String) {
        val p = palettes.firstOrNull { it.name == name } ?: palettes[0]
        bg = p.bg; surface = p.surface; surface2 = p.surface2; line = p.line; accent = p.accent; onAccent = p.onAccent
    }
}

/** Les cinq onglets, dans l'ordre : jouer à gauche, installer au milieu, régler à droite. */
internal val mainTabs = listOf("Accueil", "Jeux", "Ports", "Découvrir", "Atelier")

/** Sous-menus de chaque onglet (vide : un seul écran). */
internal val subTabs = listOf(
    emptyList(),
    listOf("Consoles", "Collections", "Recherche"),
    listOf("Recomp et décomp", "Switch natif", "Jeux PC"),
    listOf("À la une", "Émulateurs", "Mes applis", "Homebrew", "Mods et packs", "Thèmes", "Listes GitHub"),
    listOf("À régler", "Appareil et profils", "Installation", "Optimisation", "Réglages"),
)

/** Anneau ambre autour de l'élément qui a le focus : indispensable à la manette, où rien d'autre ne montre où l'on est. */
internal fun Modifier.focusRing(shape: Shape): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    onFocusChanged { focused = it.isFocused }.then(if (focused) Modifier.border(3.dp, Skin.accent, shape) else Modifier)
}

/** Pastille d'onglet. [accent] : rangée du haut (ambre quand elle est choisie) ; sinon rangée des sous-menus (claire quand elle est choisie). */
@Composable
internal fun Pill(text: String, selected: Boolean, accent: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val bg = when { selected && accent -> Skin.accent; selected -> Skin.text; accent -> Color.Transparent; else -> Skin.surface2 }
    val fg = when { selected && accent -> Skin.onAccent; selected -> Skin.bg; accent -> Skin.muted; else -> Skin.soft }
    Text(
        text, Modifier.focusRing(shape).clip(shape).background(bg).clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
        color = fg, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, softWrap = false,
    )
}

/** Bouton de la nouvelle interface : ambre pour l'action principale, sombre pour les autres. */
@Composable
internal fun SkinButton(text: String, primary: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Text(
        text, modifier.focusRing(shape).clip(shape).background(if (primary) Skin.accent else Skin.line).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        color = if (primary) Skin.onAccent else Skin.text, fontSize = 15.sp, fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, softWrap = false,
    )
}

/** Barre du haut : le nom de l'appli (sur écran large) et les cinq onglets. */
@Composable
internal fun TopBar(tab: Int, wide: Boolean, onTab: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (wide) Text("ODIN·SETUP", Modifier.padding(end = 14.dp), color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        mainTabs.forEachIndexed { i, t -> Pill(t, tab == i, accent = true) { onTab(i) } }
    }
}

/** Rangée des sous-menus de l'onglet courant. */
@Composable
internal fun SubBar(items: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { items.forEachIndexed { i, t -> Pill(t, selected == i, accent = false) { onPick(i) } } }
}
