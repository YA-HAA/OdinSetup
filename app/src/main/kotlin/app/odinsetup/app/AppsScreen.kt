package app.odinsetup.app

import app.odinsetup.app.logic.*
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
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
    LaunchedEffect(Unit) { if (ui.appsRemote.isEmpty()) vm.apps.checkAppUpdates() }
    var confirmUninstall by remember { mutableStateOf<List<String>?>(null) }
    var confirmRollback by remember { mutableStateOf<EmuChoice?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.apps.loadRollbacks() }
    val apps = vm.apps.installedApps
    val busy = ui.appsBusy != null || ui.running || ui.resetting
    val updatable = apps.count { vm.apps.appHasUpdate(it) }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Mes applis installées (${apps.size})", color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                when { ui.appsChecking -> "Recherche des nouvelles versions…"; updatable > 0 -> nb(updatable, "mise à jour disponible", "mises à jour disponibles"); apps.isEmpty() -> "Rien d'installé pour l'instant"; else -> "Tout est à jour" },
                color = if (updatable > 0) Skin.warn else Skin.muted, fontSize = 13.sp,
            )
        }
        if (ui.appsBusy != null) Text(
            "Tu peux changer d'écran : l'avancement reste en bas. Si Android demande « Installer » ou « Installer quand même », valide-le.",
            color = Skin.warn, fontSize = 13.sp, lineHeight = 17.sp,
        )
        // Une seule ligne d'actions qui défile ; celles de la sélection n'apparaissent que si quelque chose est coché.
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (updatable > 0) SkinButton("Tout mettre à jour ($updatable)", primary = true) { if (!busy) vm.apps.updateApps(emptyList()) }
            SkinButton(if (ui.appsChecking) "Vérification…" else "Vérifier") { if (!busy && !ui.appsChecking) vm.apps.checkAppUpdates() }
            if (ui.appsSel.isNotEmpty()) {
                SkinButton("Mettre à jour (${ui.appsSel.size})") { if (!busy) vm.apps.updateApps(ui.appsSel) }
                SkinButton("Désinstaller (${ui.appsSel.size})") { if (!busy) confirmUninstall = ui.appsSel.toList() }
                SkinButton("Tout décocher") { if (!busy) vm.apps.clearAppSel() }
            } else if (apps.isNotEmpty()) SkinButton("Tout cocher") { if (!busy) vm.apps.selectAllApps() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("Garder la version d'avant : " + if (ui.keepPrevious) "oui" else "non", ui.keepPrevious, true) { if (!busy) vm.apps.setKeepPrevious(!ui.keepPrevious) }
            if (ui.rollbacks.isNotEmpty()) Pill("Vider les versions gardées (${ui.rollbacks.size})", false, true) { if (!busy) vm.apps.clearRollbacks() }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (apps.isEmpty()) item { Text("Aucun émulateur du catalogue n'est installé. Va dans Découvrir, Émulateurs, ou dans l'Atelier, Installation.", color = Skin.muted, fontSize = 13.sp) }
            items(apps, key = { it.id }) { e ->
                val remote = ui.appsRemote[e.id]
                val previous = vm.apps.previousOf(e)
                val heldVersion = ui.held[e.id]
                val picked = e.id in ui.appsSel
                val shape = RoundedCornerShape(14.dp)
                // Toucher la ligne la coche ; ses propres actions sont à droite (ou dessous sur un écran étroit).
                Column(
                    Modifier.fillMaxWidth().focusRing(shape).clip(shape).background(if (picked) Skin.surface2 else Skin.surface)
                        .clickable(enabled = !busy, role = androidx.compose.ui.semantics.Role.Checkbox) { vm.apps.toggleAppSel(e.id) }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CheckDot(picked)
                        AppIcon(e, 40.dp)
                        Column(Modifier.weight(1f)) {
                            Text(e.shortName(), color = Skin.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(
                                when {
                                    vm.apps.appHasUpdate(e) -> "v${e.installedVersion} → v$remote disponible"
                                    remote != null -> "À jour (v${e.installedVersion})"
                                    else -> "v${e.installedVersion}"
                                },
                                color = if (vm.apps.appHasUpdate(e)) Skin.warn else Skin.muted, fontSize = 13.sp,
                            )
                            if (heldVersion != null && heldVersion == remote) Text("Mise à jour v$heldVersion mise de côté après ton retour en arrière.", color = Skin.blue, fontSize = 12.5.sp)
                        }
                    }
                    if (vm.apps.appHasUpdate(e) || previous != null || (heldVersion != null && heldVersion == remote)) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (vm.apps.appHasUpdate(e)) SkinButton("Mettre à jour", primary = true) { if (!busy) vm.apps.updateApps(listOf(e.id)) }
                        if (heldVersion != null && heldVersion == remote) SkinButton("La reproposer") { if (!busy) vm.apps.unhold(e.id) }
                        if (previous != null) SkinButton("Revenir à la v$previous") { if (!busy) confirmRollback = e }
                    }
                }
            }
            items(ui.appsLog) { l -> Text(l.text, color = if (l.error) Color(0xFFFF7A7A) else Skin.soft, fontSize = 12.5.sp, lineHeight = 16.sp) }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp)) }
        }
    }

    confirmRollback?.let { e ->
        AlertDialog(
            onDismissRequest = { confirmRollback = null },
            title = { Text("Revenir à la version d'avant ?") },
            text = { Text("${e.name} : la version ${vm.apps.previousOf(e).orEmpty()}, gardée avant la dernière mise à jour, est réinstallée par-dessus. Rien n'est désinstallé, tes réglages et tes sauvegardes restent en place. Si Android refuse ce retour, rien n'est modifié et l'appli te le dit.") },
            confirmButton = { TextButton({ vm.apps.rollback(e); confirmRollback = null }) { Text("Revenir en arrière") } },
            dismissButton = { TextButton({ confirmRollback = null }) { Text("Annuler") } },
        )
    }

    confirmUninstall?.let { ids ->
        AlertDialog(
            onDismissRequest = { confirmUninstall = null },
            title = { Text("Désinstaller ${nb(ids.size, "appli")} ?") },
            text = { Text("Les émulateurs sélectionnés seront désinstallés, avec leurs données internes. Tes ROMs ne sont jamais supprimées. Si Android demande confirmation, valide chaque fenêtre.") },
            confirmButton = { TextButton({ vm.apps.uninstallApps(ids); confirmUninstall = null }) { Text("Désinstaller", color = Color(0xFFFF8A80)) } },
            dismissButton = { TextButton({ confirmUninstall = null }) { Text("Annuler") } },
        )
    }
}
