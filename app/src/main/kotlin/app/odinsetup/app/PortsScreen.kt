package app.odinsetup.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.odinsetup.catalog.ConsoleGroup
import app.odinsetup.autosetup.RomSystems

/**
 * Ports : les jeux qui tournent sans émulateur. D'abord les ports déjà installés sur l'appareil (recompilations, jeux Switch convertis),
 * puis les lanceurs de jeux PC (DroidDeck, GameNative, Winlator) avec leur état.
 */
@Composable
internal fun PortsScreen(vm: AppViewModel, ui: AppUi, onDiscover: () -> Unit) {
    val ports = remember(ui.library) { ui.library.filter { it.system == RomSystems.PORTS }.sortedBy { it.title.lowercase() } }
    val pc = remember(ui.emulators) { ui.emulators.filter { it.group == ConsoleGroup.PC } }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Tes ports installés", color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (ports.isEmpty()) PortRow("Aucun port installé pour l'instant", "Les ports et Peanuts Native s'installent depuis Découvrir.", "Ouvrir Découvrir", false, onDiscover)
        ports.forEach { g -> PortRow(g.title, "Prêt à jouer", "Jouer", true) { vm.launchGame(g) } }
        Text("Jeux PC", color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        pc.forEach { e ->
            val installed = e.installedVersion != null
            PortRow(
                e.name, (if (installed) "Installé · " else "Pas installé · ") + (e.why ?: "Jeux PC sur ton appareil"),
                if (installed) "Ouvrir" else "Voir dans Découvrir", installed,
            ) { if (installed) vm.launchApp(e.packages.ifEmpty { listOf(e.id) }) else onDiscover() }
        }
        if (pc.isEmpty()) Text("La liste des lanceurs de jeux PC se charge avec le catalogue (onglet Découvrir).", color = Skin.muted, fontSize = 13.5.sp)
    }
}

@Composable
private fun PortRow(title: String, sub: String, action: String, primary: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Skin.surface).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Skin.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = Skin.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        SkinButton(action, primary = primary, onClick = onClick)
    }
}
