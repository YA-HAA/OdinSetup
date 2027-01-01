package app.odinsetup.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Un thème : le fond (du haut [top] vers le bas [bg], avec une lueur [glow] dans un coin), les surfaces posées dessus, et l'accent
 * (avec la couleur du texte posé dessus).
 */
internal class Palette(
    val name: String, val about: String, val top: Color, val bg: Color, val glow: Color,
    val surface: Color, val surface2: Color, val line: Color, val accent: Color, val onAccent: Color,
)

/** Thèmes proposés dans Découvrir › Thèmes. Le premier est celui de la maquette validée. Chacun a son fond, pas seulement son accent. */
internal val palettes = listOf(
    Palette("Ambre", "Bleu nuit réchauffé d'ambre : celui d'origine", Color(0xFF211A0C), Color(0xFF0C0E13), Color(0x38FFB547), Color(0xFF171A22), Color(0xFF1C2029), Color(0xFF282E3C), Color(0xFFFFB547), Color(0xFF14110A)),
    Palette("Néon", "Violet profond, lueur rose", Color(0xFF34104F), Color(0xFF09060F), Color(0x55FF4FA3), Color(0xFF1A1230), Color(0xFF21183B), Color(0xFF3A2A63), Color(0xFFFF4FA3), Color(0xFF16040D)),
    Palette("Menthe", "Vert sapin, lueur menthe", Color(0xFF0C4038), Color(0xFF06100E), Color(0x405FE0B0), Color(0xFF0F211D), Color(0xFF142A25), Color(0xFF214239), Color(0xFF5FE0B0), Color(0xFF04150F)),
    Palette("Océan", "Bleu des grands fonds, lueur cyan", Color(0xFF0E3A66), Color(0xFF050A13), Color(0x405CC8FF), Color(0xFF0F1D30), Color(0xFF14263C), Color(0xFF213A57), Color(0xFF5CC8FF), Color(0xFF03121C)),
    Palette("Crépuscule", "Prune et orange, comme un coucher de soleil", Color(0xFF6A2250), Color(0xFF140A1E), Color(0x55FF8A3D), Color(0xFF24142F), Color(0xFF2D1A3B), Color(0xFF472D5C), Color(0xFFFF9A4D), Color(0xFF1F0D02)),
    Palette("Game Boy", "Vert olive de l'écran à cristaux", Color(0xFF44561A), Color(0xFF0D1307), Color(0x409BBC0F), Color(0xFF19230E), Color(0xFF1F2C12), Color(0xFF34481C), Color(0xFFB4DC32), Color(0xFF0F1A03)),
    Palette("Arcade", "Rouge sombre de salle de jeux, néon jaune", Color(0xFF5A1018), Color(0xFF0C0606), Color(0x45FFD23F), Color(0xFF1E1011), Color(0xFF271617), Color(0xFF442425), Color(0xFFFFD23F), Color(0xFF1A1300)),
    Palette("Console grise", "Gris clair de console, accent rouge", Color(0xFF4A4D55), Color(0xFF1B1C20), Color(0x26FFFFFF), Color(0xFF282A2F), Color(0xFF2F3137), Color(0xFF41444C), Color(0xFFFF5A52), Color(0xFF180403)),
)

/** Couleurs de l'interface. Elles changent d'un coup quand l'utilisateur choisit un thème : tous les écrans qui les lisent se redessinent. */
internal object Skin {
    var top by mutableStateOf(palettes[0].top); private set
    var bg by mutableStateOf(palettes[0].bg); private set
    var glow by mutableStateOf(palettes[0].glow); private set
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
        top = p.top; bg = p.bg; glow = p.glow; surface = p.surface; surface2 = p.surface2; line = p.line; accent = p.accent; onAccent = p.onAccent
    }
}

/**
 * Fond d'un thème : dégradé du haut vers le bas, et une lueur de la couleur d'accent dans le coin en haut à droite.
 * [strength] atténue le tout (mode console et insertion : le fond passe derrière des images).
 */
internal fun Modifier.themeBackdrop(top: Color = Skin.top, bg: Color = Skin.bg, glow: Color = Skin.glow, strength: Float = 1f): Modifier = drawBehind {
    drawRect(bg)
    drawRect(Brush.verticalGradient(0f to top.copy(alpha = strength), 0.62f to bg.copy(alpha = 0f)))
    val r = maxOf(size.width, size.height) * 0.75f
    drawRect(Brush.radialGradient(listOf(glow.copy(alpha = glow.alpha * strength), Color.Transparent), center = androidx.compose.ui.geometry.Offset(size.width * 0.88f, 0f), radius = r))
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
        // Bouton élargi (toute la largeur, ou une part de la rangée) : le texte reste au milieu ; trop étroit, il se termine par « … » au lieu d'être coupé net.
        textAlign = androidx.compose.ui.text.style.TextAlign.Center, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    )
}

/** Pictos des cinq onglets, dans l'ordre de [mainTabs]. Tous les pictos viennent de Material Symbols (Google, licence Apache 2.0). */
internal val tabIcons = listOf(R.drawable.ic_m_home, R.drawable.ic_m_sports_esports, R.drawable.ic_m_desktop_windows, R.drawable.ic_m_explore, R.drawable.ic_m_build)

/** Picto d'un menu, teinté : il prend la couleur du thème choisi. */
@Composable
internal fun Picto(id: Int, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(id), null, modifier.size(size), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(tint))
}

/** Point orange sur un onglet : il y a du nouveau derrière. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.TabDot() {
    Box(Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-2).dp).size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Skin.warn).semantics { contentDescription = "Nouveau" })
}

/** Barre du haut : le nom de l'appli (sur écran large) et les cinq onglets. */
@Composable
internal fun TopBar(tab: Int, wide: Boolean, searching: Boolean = false, dots: Set<Int> = emptySet(), onSearch: () -> Unit = {}, onTab: (Int) -> Unit) {
    // La loupe : toujours au même endroit, à droite des onglets, sur tous les écrans.
    val loupe: @Composable () -> Unit = {
        Box(
            Modifier.size(42.dp).focusRing(androidx.compose.foundation.shape.CircleShape).clip(androidx.compose.foundation.shape.CircleShape)
                .background(if (searching) Skin.accent else Skin.line).clickable(onClickLabel = "Rechercher", role = Role.Button, onClick = onSearch)
                .semantics { contentDescription = "Rechercher" },
            contentAlignment = Alignment.Center,
        ) { Picto(R.drawable.ic_m_search, if (searching) Skin.onAccent else Skin.text, 22.dp) }
    }
    // Écran étroit (téléphone tenu debout) : les cinq onglets se partagent la largeur, aucun ne sort de l'écran.
    if (!wide) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            mainTabs.forEachIndexed { i, t ->
                // Le picto au-dessus du nom : cinq onglets tiennent côte à côte sans que le texte soit serré.
                val shape = RoundedCornerShape(16.dp)
                val fg = if (tab == i) Skin.onAccent else Skin.muted
                Column(
                    Modifier.weight(1f).focusRing(shape).clip(shape).background(if (tab == i) Skin.accent else Color.Transparent)
                        .clickable(role = Role.Tab) { onTab(i) }.padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Box { Picto(tabIcons[i], fg, 20.dp); if (i in dots) TabDot() }
                    Text(t, color = fg, fontSize = 11.sp, fontWeight = if (tab == i) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, softWrap = false)
                }
            }
            Box(Modifier.padding(start = 4.dp)) { loupe() }
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    Row(
        Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("ODIN·SETUP", Modifier.padding(end = 14.dp), color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        mainTabs.forEachIndexed { i, t ->
            val shape = RoundedCornerShape(50)
            val fg = if (tab == i) Skin.onAccent else Skin.muted
            Row(
                Modifier.focusRing(shape).clip(shape).background(if (tab == i) Skin.accent else Color.Transparent).clickable(role = Role.Tab) { onTab(i) }.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box { Picto(tabIcons[i], fg, 18.dp); if (i in dots) TabDot() }
                Text(t, color = fg, fontSize = 15.sp, fontWeight = if (tab == i) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, softWrap = false)
            }
        }
    }
    loupe()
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


/**
 * Habille tous les écrans, anciens compris, aux couleurs du thème choisi : cartes, boutons, interrupteurs, champs et fenêtres
 * reprennent la même palette et les mêmes arrondis que les nouveaux écrans.
 */
@Composable
internal fun SkinTheme(content: @Composable () -> Unit) {
    val scheme = androidx.compose.material3.darkColorScheme(
        primary = Skin.accent, onPrimary = Skin.onAccent, primaryContainer = Skin.line, onPrimaryContainer = Skin.text,
        secondary = Skin.accent, onSecondary = Skin.onAccent, secondaryContainer = Skin.line, onSecondaryContainer = Skin.text,
        tertiary = Skin.blue, onTertiary = Color.Black,
        background = Skin.bg, onBackground = Skin.text,
        surface = Skin.surface, onSurface = Skin.text, surfaceVariant = Skin.surface2, onSurfaceVariant = Skin.muted,
        surfaceContainerLowest = Skin.bg, surfaceContainerLow = Skin.surface, surfaceContainer = Skin.surface,
        surfaceContainerHigh = Skin.surface2, surfaceContainerHighest = Skin.surface2, surfaceTint = Color.Transparent,
        outline = Skin.muted, outlineVariant = Skin.line,
        error = Color(0xFFFF7A7A), onError = Color.Black,
    )
    val shapes = androidx.compose.material3.Shapes(
        extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(14.dp),
        large = RoundedCornerShape(18.dp), extraLarge = RoundedCornerShape(24.dp),
    )
    androidx.compose.material3.MaterialTheme(colorScheme = scheme, shapes = shapes, content = content)
}

/** Ligne de menu : un titre, ce qu'on y trouve, et une flèche. Sert aux rayons de l'Atelier et aux catégories des réglages. */
@Composable
internal fun MenuRow(
    title: String, note: String, state: String? = null, stateColor: Color = Skin.accent, modifier: Modifier = Modifier, icon: Int? = null, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.fillMaxWidth().focusRing(shape).clip(shape).background(Skin.surface).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Skin.accent.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) { Picto(icon, Skin.accent, 24.dp) }
        androidx.compose.foundation.layout.Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Skin.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(note, color = Skin.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (state != null) Text(state, color = stateColor, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Text("›", color = Skin.muted, fontSize = 24.sp)
    }
}

/** En-tête d'une page ouverte depuis un menu : le bouton qui ramène au menu, puis le nom de la page. */
@Composable
internal fun BackHeader(back: String, title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Pill("‹ $back", false, false, onBack)
        Text(title, color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
