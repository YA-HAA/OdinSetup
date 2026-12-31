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

/** Couleurs de la nouvelle interface (maquette validée) : fond sombre, un seul accent ambre. */
internal object Skin {
    val bg = Color(0xFF0C0E13)
    val surface = Color(0xFF151922)
    val surface2 = Color(0xFF171B24)
    val line = Color(0xFF232836)
    val text = Color(0xFFEEF0F4)
    val muted = Color(0xFFB5BAC6)
    val soft = Color(0xFFC9CEDA)
    val accent = Color(0xFFFFB547)
    val onAccent = Color(0xFF14110A)
    val ok = Color(0xFF6FD08C)
    val warn = Color(0xFFF2994A)
    val blue = Color(0xFF7CC4F2)
}

/** Les cinq onglets, dans l'ordre : jouer à gauche, installer au milieu, régler à droite. */
internal val mainTabs = listOf("Accueil", "Jeux", "Ports", "Découvrir", "Atelier")

/** Sous-menus de chaque onglet (vide : un seul écran). */
internal val subTabs = listOf(
    emptyList(),
    listOf("Consoles", "Collections", "Recherche"),
    listOf("Recomp et décomp", "Switch natif", "Jeux PC"),
    listOf("Émulateurs", "Mes applis"),
    listOf("Installation", "Optimisation", "Réglages"),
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
