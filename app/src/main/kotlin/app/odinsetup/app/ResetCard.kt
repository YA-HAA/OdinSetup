package app.odinsetup.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.odinsetup.autosetup.ResetOptions

/** « Tout annuler » : remet l'appareil comme avant Odin Setup, sans supprimer de ROM. */
@Composable
fun ResetCard(vm: AppViewModel, ui: AppUi) {
    var open by remember { mutableStateOf(false) }
    var o by remember { mutableStateOf(ResetOptions()) }
    val j = remember(open, ui.resetting) { vm.journalSummary }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Tout annuler", style = MaterialTheme.typography.titleMedium, color = Color(0xFFFF8A80))
        Text(
            "Désinstalle les émulateurs installés par l'appli, retire les fichiers et dossiers qu'elle a créés, restaure les configs et les réglages Android. Tes ROMs ne sont jamais supprimées.",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(
            { open = true }, enabled = !ui.resetting && !ui.running,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7F1D1D), contentColor = Color.White),
        ) { Text("Tout annuler…") }
        if (ui.resetting) {
            val f = ui.resetProgress ?: 0f
            Text("Annulation en cours… ${(f * 100).toInt()} %", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
            ui.resetItem?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        ui.resetLog.forEach { l ->
            Text(l.text, color = if (l.error) Color(0xFFFF6B6B) else if (l.text.startsWith("▶")) Color.White else Color(0xFFD0D0D8), style = MaterialTheme.typography.bodySmall)
        }
    }

    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Tout annuler ?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ResetOpt("Désinstaller les applis installées", if (j.packages.isEmpty()) "aucune" else "${j.packages.size} : ${j.packages.joinToString()}", o.uninstallApps) { o = o.copy(uninstallApps = it) }
                    ResetOpt("Retirer les fichiers créés", "${j.files} fichier(s) (cœurs, pilotes…), ${j.dirs} dossier(s) retirés seulement s'ils sont vides", o.removeFiles) { o = o.copy(removeFiles = it) }
                    ResetOpt("Remettre les ROMs à leur place d'origine", if (j.romMoves) "selon le journal des déplacements" else "aucun déplacement enregistré", o.putRomsBack) { o = o.copy(putRomsBack = it) }
                    ResetOpt("Restaurer les configs (.bak)", "émulateurs déjà présents avant l'appli", o.restoreConfigs) { o = o.copy(restoreConfigs = it) }
                    ResetOpt("Réglages Android d'origine", if (j.systemBackup) "Hz, animations, performance, Doze, batterie, applis gelées" else "rien à restaurer", o.restoreSystem) { o = o.copy(restoreSystem = it) }
                    Text("Aucune ROM n'est supprimée.", color = Color(0xFF43A047), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton({ open = false; vm.resetAll(o) }) { Text("Tout annuler") } },
            dismissButton = { TextButton({ open = false }) { Text("Garder") } },
        )
    }
}

@Composable
private fun ResetOpt(label: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange)
        Column { Text(label); Text(note, style = MaterialTheme.typography.bodySmall, color = Color(0xFFB0B0BA)) }
    }
}
