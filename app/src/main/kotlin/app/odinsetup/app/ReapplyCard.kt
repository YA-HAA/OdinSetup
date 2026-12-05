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
