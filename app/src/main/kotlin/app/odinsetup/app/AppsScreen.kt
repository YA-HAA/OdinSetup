package app.odinsetup.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

/** Onglet « Mes applis » : applis installées, mises à jour et désinstallation, avec progression. */
@Composable
fun AppsScreen(vm: AppViewModel = viewModel()) {
    val ui by vm.ui.collectAsState()
    val view = LocalView.current
    DisposableEffect(ui.appsBusy) { view.keepScreenOn = ui.appsBusy != null; onDispose { view.keepScreenOn = false } }
    LaunchedEffect(Unit) { if (ui.appsRemote.isEmpty()) vm.checkAppUpdates() }
    var confirmUninstall by remember { mutableStateOf<List<String>?>(null) }
    var confirmRollback by remember { mutableStateOf<EmuChoice?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.loadRollbacks() }
    val apps = vm.installedApps
    val busy = ui.appsBusy != null || ui.running || ui.resetting
    val updatable = apps.count { vm.appHasUpdate(it) }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Mes applis installées (${apps.size})", style = MaterialTheme.typography.titleMedium)
        if (ui.appsBusy != null) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${ui.appsBusy} en cours… ${((ui.appsProgress ?: 0f) * 100).toInt()} %", color = MaterialTheme.colorScheme.primary)
                LinearProgressIndicator(progress = { ui.appsProgress ?: 0f }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))
                ui.appsItem?.let { Text(it + (ui.appsItemProgress?.let { f -> "  ${(f * 100).toInt()} %" } ?: ""), style = MaterialTheme.typography.bodySmall) }
                ui.appsItemProgress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
                Text(
                    "Ne touche à rien et ne quitte pas l'appli. Si Android te demande « Installer » ou « Installer quand même », valide-le.",
                    color = Color(0xFFFFB74D), style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(vm::checkAppUpdates, enabled = !busy && !ui.appsChecking) { Text(if (ui.appsChecking) "Vérification…" else "Vérifier") }
            Button({ vm.updateApps(emptyList()) }, enabled = !busy && updatable > 0) { Text("Tout mettre à jour ($updatable)") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton({ vm.updateApps(ui.appsSel) }, enabled = !busy && ui.appsSel.isNotEmpty()) { Text("Mettre à jour (${ui.appsSel.size})") }
            OutlinedButton(
                { confirmUninstall = ui.appsSel.toList() }, enabled = !busy && ui.appsSel.isNotEmpty(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A80)),
            ) { Text("Désinstaller (${ui.appsSel.size})") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(vm::selectAllApps, enabled = !busy) { Text("Tout cocher") }
            TextButton(vm::clearAppSel, enabled = !busy) { Text("Tout décocher") }
            TextButton({ confirmUninstall = apps.map { it.id } }, enabled = !busy && apps.isNotEmpty()) { Text("Tout désinstaller", color = Color(0xFFFF8A80)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ vm.setKeepPrevious(!ui.keepPrevious) }, enabled = !busy) { Text("Garder la version d'avant : " + if (ui.keepPrevious) "oui" else "non") }
            if (ui.rollbacks.isNotEmpty()) TextButton(vm::clearRollbacks, enabled = !busy) { Text("Vider les versions gardées (${ui.rollbacks.size})") }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (apps.isEmpty()) item { Text("Aucun émulateur du catalogue n'est installé.", style = MaterialTheme.typography.bodySmall) }
            items(apps, key = { it.id }) { e ->
                val remote = ui.appsRemote[e.id]
                val previous = vm.previousOf(e)
                val heldVersion = ui.held[e.id]
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(e.id in ui.appsSel, { vm.toggleAppSel(e.id) }, enabled = !busy)
                    Column(Modifier.weight(1f)) {
                        Text(e.name, style = MaterialTheme.typography.titleSmall)
                        if (heldVersion != null && heldVersion == remote) Text("Mise à jour v$heldVersion mise de côté après ton retour en arrière.", color = Color(0xFF7CC4F2), style = MaterialTheme.typography.bodySmall)
                        Text(
                            when {
                                vm.appHasUpdate(e) -> "v${e.installedVersion} → v$remote disponible"
                                remote != null -> "À jour (v${e.installedVersion})"
                                else -> "v${e.installedVersion}"
                            },
                            color = if (vm.appHasUpdate(e)) Color(0xFFFFB74D) else Color(0xFFB0B0BA), style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (heldVersion != null && heldVersion == remote) TextButton({ vm.unhold(e.id) }, enabled = !busy) { Text("La reproposer") }
                    if (previous != null) TextButton({ confirmRollback = e }, enabled = !busy) { Text("Revenir à la v$previous") }
                }
            }
            items(ui.appsLog) { l -> Text(l.text, color = if (l.error) Color(0xFFFF6B6B) else Color(0xFFD0D0D8), style = MaterialTheme.typography.bodySmall) }
        }
    }

    confirmRollback?.let { e ->
        AlertDialog(
            onDismissRequest = { confirmRollback = null },
            title = { Text("Revenir à la version d'avant ?") },
            text = { Text("${e.name} : la version ${vm.previousOf(e).orEmpty()}, gardée avant la dernière mise à jour, est réinstallée par-dessus. Rien n'est désinstallé, tes réglages et tes sauvegardes restent en place. Si Android refuse ce retour, rien n'est modifié et l'appli te le dit.") },
            confirmButton = { TextButton({ vm.rollback(e); confirmRollback = null }) { Text("Revenir en arrière") } },
            dismissButton = { TextButton({ confirmRollback = null }) { Text("Annuler") } },
        )
    }

    confirmUninstall?.let { ids ->
        AlertDialog(
            onDismissRequest = { confirmUninstall = null },
            title = { Text("Désinstaller ${ids.size} appli(s) ?") },
            text = { Text("Les émulateurs sélectionnés seront désinstallés, avec leurs données internes. Tes ROMs ne sont jamais supprimées. Si Android demande confirmation, valide chaque fenêtre.") },
            confirmButton = { TextButton({ vm.uninstallApps(ids); confirmUninstall = null }) { Text("Désinstaller", color = Color(0xFFFF8A80)) } },
            dismissButton = { TextButton({ confirmUninstall = null }) { Text("Annuler") } },
        )
    }
}
