package app.odinsetup.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
fun LibraryScreen(vm: AppViewModel = viewModel(), onGoto: (Int, Int) -> Unit = { _, _ -> }) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var frontEnd by remember { mutableStateOf(Prefs(ctx).frontEnd) }
    // Captures de l'auto-test : le mode console s'affiche le temps des captures, sans changer le réglage.
    val demo = vm.ui.collectAsState().value.demo != null
    androidx.compose.runtime.LaunchedEffect(frontEnd, demo) { vm.setImmersive(frontEnd || demo) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.setImmersive(false) } }
    if (frontEnd || demo) {
        FrontEndScreen(onList = { Prefs(ctx).frontEnd = false; frontEnd = false }, vm = vm, onGoto = onGoto)
        return
    }
    LibraryList(vm, onFrontEnd = { Prefs(ctx).frontEnd = true; frontEnd = true })
}

@Composable
private fun LibraryList(vm: AppViewModel, onFrontEnd: () -> Unit) {
    val ui by vm.ui.collectAsState()
    val resumed by rememberResumed()
    LaunchedEffect(Unit) { vm.refreshManualSteps() }
    LaunchedEffect(resumed) { if (resumed && !ui.libraryScanned) vm.scanLibrary() }
    var query by rememberSaveable { mutableStateOf("") }
    var system by rememberSaveable { mutableStateOf<String?>(null) }
    // Toucher un jeu quitte le champ de recherche : sans cela, le clavier revenait couvrir la liste en fermant la fiche.
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    // Les compteurs des consoles suivent la recherche : « GameCube (1) » veut dire 1 résultat pour ce qui est tapé.
    val found = remember(ui.library, query) { ui.library.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) } }
    val counts = remember(found) { found.groupingBy { it.system }.eachCount() }
    if (system != null && system !in counts) system = null
    // Console demandée depuis l'accueil (« Tes consoles »).
    LaunchedEffect(ui.openSystem, counts) { ui.openSystem?.let { s -> if (s in counts) { system = s; vm.consoleOpened() } } }
    val shown = remember(found, system) { found.filter { system == null || it.system == system } }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp),
            placeholder = { Text("Chercher un jeu", color = Skin.muted) },
        )
        // Actions sur une seule ligne qui défile : rien ne s'écrase sur un écran étroit.
        Row(
            Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Pill("Mode console", false, false, onFrontEnd)
            Pill(if (ui.libraryBusy || ui.coversBusy) "Lecture…" else "Actualiser", false, false) { if (!ui.libraryBusy && !ui.coversBusy) vm.scanLibrary() }
            if (ui.library.isNotEmpty() && !ui.libraryBusy) {
                if (ui.romChecks.isNotEmpty()) Pill("Analyser les ROMs", false, true) { vm.openRomReport(true) }
                if (ui.covers.isNotEmpty()) Pill("Renommer d'après les jaquettes", false, true) { vm.planRename() }
                if (ui.canUndoRename) Pill("Annuler le renommage", false, true) { vm.undoRename() }
            }
            if (ui.canRestoreRoms && !ui.libraryBusy) Pill("Remettre les ROMs isolées", false, true) { vm.restoreIsolated() }
        }
        ui.renamePlan?.let { plan ->
            AlertDialog(
                onDismissRequest = { vm.cancelRename() },
                title = { Text("Renommer ${plan.games.size} jeu(x) ?") },
                text = {
                    LazyColumn {
                        item {
                            Text(
                                "${plan.companions.size} sauvegarde(s) suivront le nouveau nom. Rien n'est écrasé, et tu peux annuler ensuite." +
                                    (if (plan.edits.isNotEmpty()) " ${plan.edits.size} feuille(s) de disque (.cue/.gdi/.m3u) seront mises à jour pour suivre leurs pistes." else "") +
                                    (if (plan.skippedDiscs > 0) " ${plan.skippedDiscs} jeu(x) sur disque restent tels quels (feuille illisible)." else "") +
                                    (if (plan.skippedExisting > 0) " ${plan.skippedExisting} ignoré(s) : le nom existe déjà." else ""),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        items(plan.games) { m ->
                            Text(
                                m.from.substringAfterLast('/') + "\n→ " + m.to.substringAfterLast('/'),
                                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                },
                confirmButton = { Button({ vm.confirmRename() }) { Text("Renommer") } },
                dismissButton = { TextButton({ vm.cancelRename() }) { Text("Annuler") } },
            )
        }
        RomReportDialogs(ui, vm)
        val req = ui.manualSteps.filter { !it.optional }
        if (req.any { it.done != true }) Text("${req.count { it.done == true }}/${req.size} étapes à la main faites : voir Réglages, « À faire à la main ».", Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        if (ui.coversBusy) Text(ui.identifyPercent?.let { "Reconnaissance des jeux par leur contenu… $it %" } ?: "Recherche des jaquettes…", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall)
        else if (ui.library.isNotEmpty() && !ui.libraryBusy) Text("Jaquettes trouvées : ${ui.covers.size + ui.coverUrls.size} sur ${ui.library.size}", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (ui.libraryBusy || ui.coversBusy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
        ui.libraryMsg?.let { Text(it, Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (counts.isNotEmpty()) {
            LazyRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Pill("Tout (${found.size})", system == null, true) { system = null } }
                items(counts.keys.sortedBy { app.odinsetup.autosetup.RomSystems.label(it) }) { k ->
                    Pill("${app.odinsetup.autosetup.RomSystems.label(k)} (${counts[k]})", system == k, true) { system = if (system == k) null else k }
                }
            }
        }
        Text("Un appui lance le jeu avec son insertion · « i » ou appui long : sa fiche", Modifier.padding(top = 8.dp), color = Skin.muted, style = MaterialTheme.typography.bodySmall)
        LazyVerticalGrid(
            GridCells.Adaptive(132.dp), Modifier.fillMaxSize().padding(top = 8.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(shown, key = { it.path }) { g ->
                GameCard(g, ui.covers[g.path], ui.coverUrls[g.path], ui.peanutsBadges[g.path], ui.romChecks[g.path], g.path in ui.favorites, enabled = !ui.libraryBusy, onCoverError = vm::coverFailed, onFiche = { focus.clearFocus(); vm.openFiche(g) }) { focus.clearFocus(); vm.play(g) }
            }
        }
    }
}

/** Un jeu de la liste : sa jaquette, son nom, sa console. Un appui le lance (insertion comprise), le rond « i » ou un appui long ouvre sa fiche. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GameCard(
    game: Game, cover: String?, coverUrl: String?, badge: app.odinsetup.library.PeanutsBadge?, romCheck: app.odinsetup.library.RomCheck?, favorite: Boolean,
    enabled: Boolean, onCoverError: (String) -> Unit, onFiche: () -> Unit, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.focusRing(shape).clip(shape).background(Skin.surface)
            .combinedClickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onLongClick = onFiche, onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.75f).background(Skin.surface2), contentAlignment = Alignment.Center) {
            // Le nom reste dessous : si la jaquette n'existe pas, c'est lui qu'on voit.
            Text(game.title, Modifier.padding(8.dp), color = Skin.soft, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall, maxLines = 5, overflow = TextOverflow.Ellipsis)
            (coverUrl ?: LibrarySystems.coverUrl(game, cover))?.let { AsyncImage(it, game.title, Modifier.fillMaxSize(), contentScale = if (game.system == app.odinsetup.autosetup.RomSystems.PORTS) ContentScale.Fit else ContentScale.Crop, onError = { e -> onCoverError(e.result.throwable.toString()) }) }
            if (favorite) Text("★", Modifier.align(Alignment.TopStart).padding(6.dp), color = Skin.accent, style = MaterialTheme.typography.titleMedium)
            // Fiche du jeu : un rond « i » toujours visible, assez grand pour le doigt.
            Box(
                Modifier.align(Alignment.TopEnd).padding(4.dp).size(38.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xB3000000))
                    .clickable(enabled = enabled, onClickLabel = "Fiche du jeu", role = androidx.compose.ui.semantics.Role.Button, onClick = onFiche)
                    .semantics { contentDescription = "Fiche de ${game.title}" },
                contentAlignment = Alignment.Center,
            ) { Text("i", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
        }
        Column(Modifier.padding(horizontal = 9.dp, vertical = 7.dp)) {
            Text(game.title, color = Skin.text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Text(game.systemLabel, maxLines = 1, style = MaterialTheme.typography.labelSmall, color = Skin.muted)
            when (romCheck) {
                is app.odinsetup.library.RomCheck.Broken -> Text("ROM abîmée", maxLines = 1, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                is app.odinsetup.library.RomCheck.Unknown -> Text("Non reconnue", maxLines = 1, style = MaterialTheme.typography.labelSmall, color = Skin.muted)
                else -> {}
            }
            when (badge) {
                is app.odinsetup.library.PeanutsBadge.Native -> Text("Natif Peanuts · ${badge.game.update.ifBlank { "version à vérifier" }}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = Skin.ok)
                is app.odinsetup.library.PeanutsBadge.NeedsUpdate -> Text("Natif Peanuts · MàJ ${badge.game.update.ifBlank { "?" }} requise", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = Skin.warn)
                app.odinsetup.library.PeanutsBadge.Emulator -> Text("Émulateur (Eden / Sudachi)", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = Skin.blue)
                null -> {}
            }
        }
    }
}

/** Rapport de l'analyse des ROMs et confirmation de suppression : partagés entre la liste et le mode console. */
@Composable
fun RomReportDialogs(ui: AppUi, vm: AppViewModel) {
    if (ui.romReportOpen) {
        val broken = ui.romChecks.filter { it.value is app.odinsetup.library.RomCheck.Broken }
        val unknown = ui.romChecks.filter { it.value is app.odinsetup.library.RomCheck.Unknown }
        val ok = ui.romChecks.count { it.value is app.odinsetup.library.RomCheck.Ok }
        AlertDialog(
            onDismissRequest = { vm.openRomReport(false) },
            title = { Text("Analyse des ROMs") },
            text = {
                LazyColumn {
                    item { Text("$ok reconnu(s) dans la liste officielle · ${unknown.size} inconnu(s) · ${broken.size} abîmé(s)", style = MaterialTheme.typography.bodyMedium) }
                    if (broken.isNotEmpty()) item { Text("À refaire (fichier abîmé) :", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall) }
                    items(broken.entries.toList()) { (path, c) ->
                        Text(path.substringAfterLast('/') + "\n→ " + (c as app.odinsetup.library.RomCheck.Broken).reason, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall)
                    }
                    if (unknown.isNotEmpty()) item { Text("Pas dans la liste officielle (pas forcément abîmées : traductions, hacks…) :", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall) }
                    items(unknown.entries.toList()) { (path, c) -> Text(path.substringAfterLast('/') + ((c as? app.odinsetup.library.RomCheck.Unknown)?.reason?.takeIf { "série" in it || "en-tête" in it }?.let { "\n→ $it" } ?: ""), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall) }
                    item { Text("Cartouches (Game Boy, GBA, NES, SNES, N64, DS, Sega 8/16 bits, PC Engine) : contenu comparé à la liste officielle ; les .n64 et .v64 le sont quand la lecture directe des fichiers est active. Disques (GameCube, Wii, PlayStation, PS2, PSP, Saturn, Dreamcast) : numéro de série lu dans le fichier (y compris .rvz, .gcz, .wbfs, .cso et .pbp), taille et pistes vérifiées ; un .chd n'est contrôlé que sur sa taille.", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton({ vm.openRomReport(false) }) { Text("Fermer") } },
            dismissButton = if (broken.isEmpty()) null else ({
                Row {
                    TextButton({ vm.isolateBroken() }) { Text("Isoler") }
                    TextButton({ vm.askDeleteBroken(true) }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) }
                }
            }),
        )
    }
    if (ui.romDeleteConfirm) {
        val n = ui.romChecks.count { it.value is app.odinsetup.library.RomCheck.Broken }
        AlertDialog(
            onDismissRequest = { vm.askDeleteBroken(false) },
            title = { Text("Supprimer $n ROM(s) abîmée(s) ?") },
            text = { Text("Les fichiers seront effacés définitivement, sans corbeille. Pour pouvoir les récupérer, choisis plutôt « Isoler ».") },
            confirmButton = { Button({ vm.deleteBroken() }) { Text("Supprimer pour de bon") } },
            dismissButton = { TextButton({ vm.askDeleteBroken(false) }) { Text("Annuler") } },
        )
    }
}
