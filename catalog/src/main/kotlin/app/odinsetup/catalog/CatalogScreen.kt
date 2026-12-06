package app.odinsetup.catalog

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

private fun badge(i: ItemUi): String = when (i.status) {
    AppStatus.NOT_INSTALLED -> "Non installé"
    AppStatus.INSTALLED_UNCHECKED -> "Installé (v${i.installedVersion})"
    AppStatus.UP_TO_DATE -> "À jour (v${i.installedVersion})"
    AppStatus.UPDATE_AVAILABLE -> "Mise à jour disponible (v${i.installedVersion} → v${i.remote?.version})"
    AppStatus.VERSION_DIFFERS -> "Version différente : v${i.installedVersion} / v${i.remote?.version} (à vérifier)"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(vm: CatalogViewModel = viewModel()) {
    val s by vm.state.collectAsState()
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    val shown = if (q.isEmpty()) s.visible else s.items.filter { it.entry.installable && (
        q in it.entry.name.lowercase() || q in it.entry.id.lowercase() || q in it.entry.group.label.lowercase())
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Émulateurs") }) },
        bottomBar = {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                s.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::refreshCatalog, enabled = !s.refreshing) {
                        Text(if (s.refreshing) "Actualisation…" else "Actualiser le catalogue")
                    }
                    if (s.installing) {
                        Button(onClick = vm::cancelInstall) { Text("Arrêter") }
                    } else {
                        Button(onClick = vm::installSelected, enabled = s.selected.isNotEmpty()) {
                            Text("Installer (${s.selected.size})")
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.selectPreset(CatalogExtras.fullPortal) }, enabled = !s.installing) { Text("Pack complet", maxLines = 1, softWrap = false) }
                    OutlinedButton(onClick = { vm.selectPreset(CatalogExtras.retroOnly) }, enabled = !s.installing) { Text("Rétro seul", maxLines = 1, softWrap = false) }
                    OutlinedButton(onClick = { vm.selectPreset(CatalogExtras.streamingAndPorts) }, enabled = !s.installing) { Text("Streaming et ports", maxLines = 1, softWrap = false) }
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Text(
                when (s.origin) {
                    CatalogRepository.Origin.SNAPSHOT -> "Catalogue : instantané embarqué (hors ligne)"
                    CatalogRepository.Origin.CACHE -> "Catalogue : copie locale"
                    CatalogRepository.Origin.NETWORK -> "Catalogue : à jour"
                    null -> "Chargement…"
                },
                Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                label = { Text("🔍 Rechercher une appli") },
                trailingIcon = { if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("✕") } },
            )
            LazyRow(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { FilterChip(selected = s.filter == null, onClick = { vm.setFilter(null) }, label = { Text("Tout") }) }
                items(ConsoleGroup.entries.filter { g -> s.items.any { it.entry.group == g && it.entry.installable } }) { g ->
                    FilterChip(selected = s.filter == g, onClick = { vm.setFilter(g) }, label = { Text(g.label) })
                }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.entry.id }) { item ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = item.entry.id in s.selected, onCheckedChange = { vm.toggle(item.entry.id) }, enabled = !s.installing)
                        Column(Modifier.weight(1f)) {
                            Text(item.entry.name, style = MaterialTheme.typography.titleSmall)
                            Text(item.entry.group.label, style = MaterialTheme.typography.bodySmall)
                            AssistChip(onClick = {}, label = { Text(if (item.checking) "Vérification…" else badge(item)) })
                            item.step?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            item.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
                            item.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
    }
}
