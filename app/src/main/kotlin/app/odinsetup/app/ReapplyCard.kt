package app.odinsetup.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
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
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Premier lancement guidé", style = MaterialTheme.typography.titleMedium)
        Text(
            "Ouvre RetroArch, Flycast et Eden quelques secondes chacun (ils créent leurs fichiers seuls), puis PPSSPP et Azahar l'un après l'autre : choisis leur dossier (par exemple Gaming/Psp et Gaming/Azahar) et accepte les autorisations, puis ferme l'émulateur : le suivant s'ouvre tout seul. Tu peux rester devant sans toucher Odin Setup. Les réglages sont écrits à la fin.",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(vm::firstLaunchAll, enabled = !ui.firstLaunchRunning && !ui.reapplyRunning && !ui.running && !ui.resetting) {
            Text(if (ui.firstLaunchRunning) "En cours…" else "Lancer les 5 émulateurs puis réappliquer")
        }
        if (ui.firstLaunchRunning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            ui.firstLaunchItem?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        ui.firstLaunchWait?.let { name ->
            Text("Dans ${name} : choisis le dossier demandé, accepte les autorisations jusqu'à son menu principal, puis ferme-le (retour à l'accueil) : la suite démarre seule.", style = MaterialTheme.typography.bodySmall)
            androidx.compose.material3.OutlinedButton(vm::firstLaunchContinue) { Text("Passer $name") }
        }
        Text("Réappliquer les réglages", style = MaterialTheme.typography.titleMedium)
        Text(
            "Certains émulateurs (PPSSPP, DuckStation, Azahar, Eden) ne créent leurs fichiers qu'au premier lancement. Ouvre-les une fois jusqu'à leur menu principal, puis touche ce bouton : les réglages sont écrits sans rien réinstaller. Une sauvegarde .bak est faite avant chaque modification.",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(vm::reapplyConfigs, enabled = !ui.reapplyRunning && !ui.running && !ui.resetting) {
            Text(if (ui.reapplyRunning) "Écriture en cours…" else "Réappliquer les réglages")
        }
        if (ui.reapplyRunning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        ui.reapplyLog.forEach { l ->
            Text(l.text, color = if (l.error) Color(0xFFFF6B6B) else Color(0xFFD0D0D8), style = MaterialTheme.typography.bodySmall)
        }
    }
}
