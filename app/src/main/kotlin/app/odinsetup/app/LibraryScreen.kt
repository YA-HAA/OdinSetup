package app.odinsetup.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.odinsetup.library.Game
import app.odinsetup.library.LibrarySystems
import coil.compose.AsyncImage

/** Onglet « Ma Bibliothèque » : les jeux du dossier de jeux, par console, avec jaquette ; un appui lance le jeu. */
@Composable
fun LibraryScreen(vm: AppViewModel = viewModel()) {
    val ui by vm.ui.collectAsState()
    LaunchedEffect(Unit) { if (!ui.libraryScanned) vm.scanLibrary() }
    var query by rememberSaveable { mutableStateOf("") }
    var system by rememberSaveable { mutableStateOf<String?>(null) }
    val counts = remember(ui.library) { ui.library.groupingBy { it.system }.eachCount() }
    val shown = remember(ui.library, query, system) {
        ui.library.filter { (system == null || it.system == system) && (query.isBlank() || it.title.contains(query.trim(), ignoreCase = true)) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("🔍 Chercher un jeu") })
            OutlinedButton({ vm.scanLibrary() }, enabled = !ui.libraryBusy) { Text("Actualiser") }
        }
        if (ui.libraryBusy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
        ui.libraryMsg?.let { Text(it, Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (counts.isNotEmpty()) {
            LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { FilterChip(system == null, { system = null }, label = { Text("Tout (${ui.library.size})") }) }
                items(counts.keys.sortedBy { app.odinsetup.autosetup.RomSystems.label(it) }) { k ->
                    FilterChip(system == k, { system = if (system == k) null else k }, label = { Text("${app.odinsetup.autosetup.RomSystems.label(k)} (${counts[k]})") })
                }
            }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(132.dp), Modifier.fillMaxSize().padding(top = 8.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(shown, key = { it.path }) { g -> GameCard(g, enabled = !ui.libraryBusy) { vm.launchGame(g) } }
        }
    }
}

@Composable
private fun GameCard(game: Game, enabled: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Card(
        onClick, Modifier.onFocusChanged { focused = it.isFocused }, enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF15171C)),
        border = if (focused) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.75f).background(Color(0xFF20232B)), contentAlignment = Alignment.Center) {
            // Le nom reste dessous : si la jaquette n'existe pas, c'est lui qu'on voit.
            Text(game.title, Modifier.padding(8.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall, maxLines = 5, overflow = TextOverflow.Ellipsis)
            LibrarySystems.coverUrl(game)?.let { AsyncImage(it, game.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(game.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Text(game.systemLabel, maxLines = 1, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
