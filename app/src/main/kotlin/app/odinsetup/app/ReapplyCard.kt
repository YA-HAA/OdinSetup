package app.odinsetup.app

import app.odinsetup.app.logic.*
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** À utiliser après avoir ouvert chaque émulateur une fois : écrit les réglages sans rien réinstaller. */
@Composable
fun ReapplyCard(vm: AppViewModel, ui: AppUi) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SkinBlock("Premier lancement guidé", icon = R.drawable.ic_m_rocket_launch) {
        Text(
            "Ouvre RetroArch, Flycast et Eden quelques secondes chacun (ils créent leurs fichiers seuls), puis PPSSPP et Azahar l'un après l'autre : choisis leur dossier (par exemple Gaming/Psp et Gaming/Azahar) et accepte les autorisations, puis ferme l'émulateur : le suivant s'ouvre tout seul. Tu peux rester devant sans toucher Odin Setup. Les réglages sont écrits à la fin.",
            color = Skin.muted, fontSize = 13.sp, lineHeight = 17.5.sp,
        )
        FilledAction(vm.firstLaunch::firstLaunchAll, enabled = !ui.firstLaunchRunning && !ui.reapplyRunning && !ui.running && !ui.resetting) {
            Text(if (ui.firstLaunchRunning) "En cours…" else "Lancer les 5 émulateurs puis réappliquer")
        }
        if (ui.firstLaunchRunning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            ui.firstLaunchItem?.let { Text(it, color = Skin.muted, fontSize = 13.sp, lineHeight = 17.5.sp) }
        }
        ui.firstLaunchWait?.let { name ->
            Text("Dans ${name} : choisis le dossier demandé, accepte les autorisations jusqu'à son menu principal, puis ferme-le (retour à l'accueil) : la suite démarre seule.", color = Skin.muted, fontSize = 13.sp, lineHeight = 17.5.sp)
            PlainAction(vm.firstLaunch::firstLaunchContinue) { Text("Passer $name") }
        }
    }
    SkinBlock("Réappliquer les réglages", icon = R.drawable.ic_m_tune) {
        Text(
            "Certains émulateurs (PPSSPP, DuckStation, Azahar, Eden) ne créent leurs fichiers qu'au premier lancement. Ouvre-les une fois jusqu'à leur menu principal, puis touche ce bouton : les réglages sont écrits sans rien réinstaller. Une sauvegarde .bak est faite avant chaque modification.",
            color = Skin.muted, fontSize = 13.sp, lineHeight = 17.5.sp,
        )
        FilledAction(vm.setup::reapplyConfigs, enabled = !ui.reapplyRunning && !ui.running && !ui.resetting) {
            Text(if (ui.reapplyRunning) "Écriture en cours…" else "Réappliquer les réglages")
        }
        if (ui.reapplyRunning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        ui.reapplyLog.forEach { l ->
            Text(l.text, color = if (l.error) Color(0xFFFF7A7A) else Skin.soft, style = MaterialTheme.typography.bodySmall)
        }
    }
    }
}
