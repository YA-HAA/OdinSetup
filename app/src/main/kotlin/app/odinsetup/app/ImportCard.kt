package app.odinsetup.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Dossier Gaming : tes BIOS, clés et firmwares rangés par émulateur, importés d'un coup. */
@Composable
fun ImportCard(vm: AppViewModel, ui: AppUi) {
    var perms by remember { mutableStateOf(true) }
    val busy = ui.importRunning || ui.running || ui.resetting || ui.reapplyRunning
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Mon dossier Gaming", style = MaterialTheme.typography.titleMedium)
        Text(
            "Copie ton dossier de sauvegarde dans ${ui.gamingRoot} (un sous-dossier par émulateur : Duckstation, NetherSX2, Eden, Cemu, Flycast, retroarch, Vita3K, aPS3e). L'import range chaque BIOS, clé et firmware au bon endroit, sans rien écraser. L'appli ne fournit aucun de ces fichiers.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(perms, { perms = it }, enabled = !busy)
            Text("Accorder aussi l'accès aux fichiers et les notifications aux émulateurs (micro et caméra pour Azahar)", style = MaterialTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(vm::createGamingTree, enabled = !busy) { Text("Créer les dossiers") }
            Button({ vm.importGaming(perms) }, enabled = !busy) { Text(if (ui.importRunning) "Import en cours…" else "Importer") }
        }
        if (ui.importRunning) {
            val f = ui.importProgress
            if (f != null) {
                Text("${(f * 100).toInt()} %" + (ui.importItem?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
            } else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        ui.importLog.forEach { l ->
            Text(l.text, color = if (l.error) Color(0xFFFF6B6B) else Color(0xFFD0D0D8), style = MaterialTheme.typography.bodySmall)
        }
    }
}
