package app.odinsetup.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Briques communes à tous les écrans : un bloc posé sur le fond du thème, des boutons, des interrupteurs et des cases qui ont partout la même
 * forme. Les anciens écrans (Installation, Réglages, auto-test) utilisent celles-ci au lieu des composants d'origine d'Android.
 */
@Composable
internal fun SkinBlock(title: String? = null, note: String? = null, icon: Int? = null, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Skin.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (title != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (icon != null) Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(Skin.accent.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) { Picto(icon, Skin.accent, 22.dp) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Skin.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (note != null) Text(note, color = Skin.muted, fontSize = 13.sp, lineHeight = 17.5.sp)
            }
        }
        content()
    }
}

/** « 1 jeu », « 8 jeux » : un nombre suivi de son nom, accordé. */
internal fun nb(n: Int, one: String, many: String = one + "s"): String = "$n " + if (n > 1) many else one

/** Petit texte d'explication, toujours dans la même taille et la même couleur. */
@Composable
internal fun SkinNote(text: String, color: Color = Skin.muted) = Text(text, color = color, fontSize = 13.sp, lineHeight = 17.5.sp)

@Composable
private fun ActionBox(onClick: () -> Unit, modifier: Modifier, enabled: Boolean, bg: Color, fg: Color, strong: Boolean, content: @Composable RowScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.focusRing(shape).clip(shape).background(bg).clickable(enabled = enabled, role = Role.Button, onClick = onClick).alpha(if (enabled) 1f else 0.45f).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            ProvideTextStyle(TextStyle(color = fg, fontSize = 15.sp, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Medium, textAlign = TextAlign.Center)) { content() }
        }
    }
}

/** Action principale. Même signature que le bouton d'Android, pour que les anciens écrans l'utilisent sans rien changer d'autre. */
@Composable
internal fun FilledAction(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, content: @Composable RowScope.() -> Unit) =
    ActionBox(onClick, modifier, enabled, if (danger) Color(0xFF8E2A2A) else if (enabled) Skin.accent else Skin.line, if (danger) Color.White else if (enabled) Skin.onAccent else Skin.muted, true, content)

/** Action secondaire. */
@Composable
internal fun PlainAction(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    ActionBox(onClick, modifier, enabled, Skin.line, Skin.text, false, content)

/** Rangée de boutons : ceux qui ne tiennent pas passent à la ligne, au lieu d'être écrasés sur un téléphone. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ActionFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    androidx.compose.foundation.layout.FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** Interrupteur : le nom et l'explication à gauche, l'interrupteur à droite ; toute la ligne se touche. */
@Composable
internal fun SwitchLine(label: String, note: String? = null, value: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, role = Role.Switch) { onChange(!value) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = Skin.text, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            if (!note.isNullOrBlank()) SkinNote(note)
        }
        Switch(value, onChange, enabled = enabled)
    }
}

/** Rond à cocher : plein avec une coche quand c'est choisi. */
@Composable
internal fun CheckDot(checked: Boolean) {
    if (checked) Picto(R.drawable.ic_m_check_circle, Skin.accent, 28.dp)
    else Box(Modifier.padding(3.dp).size(22.dp).clip(CircleShape).border(2.dp, Skin.muted, CircleShape))
}

/** Ligne à cocher : le rond, le nom, l'explication ; toute la ligne se touche. */
@Composable
internal fun CheckLine(label: String, note: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().focusRing(shape).clip(shape).clickable(enabled = enabled, role = Role.Checkbox) { onChange(!checked) }.padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CheckDot(checked)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = Skin.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (!note.isNullOrBlank()) SkinNote(note)
        }
    }
}
