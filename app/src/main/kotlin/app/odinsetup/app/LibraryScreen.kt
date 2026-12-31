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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LibraryList(vm: AppViewModel, onFrontEnd: () -> Unit) {
    val ui by vm.ui.collectAsState()
    val resumed by rememberResumed()
    LaunchedEffect(Unit) { vm.refreshManualSteps() }
    LaunchedEffect(resumed) { if (resumed && !ui.libraryScanned) vm.scanLibrary() }
    var system by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    val label = app.odinsetup.autosetup.RomSystems::label
    val counts = remember(ui.library) { ui.library.groupingBy { it.system }.eachCount() }
    if (system != null && system !in counts) system = null
    // Console demandée depuis l'accueil (« Tes consoles ») ou depuis la recherche.
    LaunchedEffect(ui.openSystem, counts) { ui.openSystem?.let { s -> if (s in counts) { system = s; vm.consoleOpened() } } }
    val order = remember(counts) { counts.keys.sortedBy { label(it) } }
    // Une console choisie : ses jeux par ordre alphabétique. Toutes : console par console, chacune sous son nom.
    val groups = remember(ui.library, system, order) {
        (system?.let { listOf(it) } ?: order).map { k -> k to ui.library.filter { it.system == k }.sortedBy { it.title.lowercase() } }
    }
    val busy = ui.libraryBusy || ui.coversBusy
    val skipped = ui.archivesToTell
    Column(Modifier.fillMaxSize()) {
        // Une seule rangée en haut : le mode console, les consoles, et le menu des outils. La recherche est la loupe de la barre du haut.
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Pill("Mode console", false, false, onFrontEnd) }
                if (counts.isNotEmpty()) item { Pill("Tout (${ui.library.size})", system == null, true) { system = null } }
                items(order) { k -> Pill("${label(k)} (${counts[k]})", system == k, true) { system = if (system == k) null else k } }
            }
            Box(Modifier.padding(start = 6.dp)) {
                val round = androidx.compose.foundation.shape.CircleShape
                Box(
                    Modifier.size(40.dp).focusRing(round).clip(round).background(Skin.line).clickable(onClickLabel = "Outils de la liste", role = androidx.compose.ui.semantics.Role.Button) { menu = true }
                        .semantics { contentDescription = "Outils de la liste" },
                    contentAlignment = Alignment.Center,
                ) { Picto(R.drawable.ic_m_more_vert, Skin.text, 22.dp) }
                androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                    @Composable fun entry(text: String, enabled: Boolean = true, action: () -> Unit) =
                        androidx.compose.material3.DropdownMenuItem(text = { Text(text) }, enabled = enabled, onClick = { menu = false; action() })
                    entry(if (busy) "Lecture en cours…" else "Actualiser", !busy) { vm.scanLibrary() }
                    if (ui.library.isNotEmpty() && !ui.libraryBusy) {
                        if (ui.romChecks.isNotEmpty()) entry("Analyser les ROMs") { vm.openRomReport(true) }
                        if (ui.covers.isNotEmpty()) entry("Renommer d'après les jaquettes") { vm.planRename() }
                        if (ui.canUndoRename) entry("Annuler le renommage") { vm.undoRename() }
                    }
                    if (ui.canRestoreRoms && !ui.libraryBusy) entry("Remettre les ROMs isolées") { vm.restoreIsolated() }
                    entry("Fichiers compressés : zip, 7z, rar") { vm.showArchives(true) }
                }
            }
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
        // Une ligne par jeu ; sur un écran large, les lignes se rangent en colonnes.
        LazyVerticalGrid(
            GridCells.Adaptive(330.dp), Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Ce qui est en cours (seulement tant que ça dure) et l'annonce des fichiers compressés : en tête de liste, ils partent avec elle quand on la fait défiler.
            if (busy || ui.libraryMsg != null || skipped > 0) item(key = "entête", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            if (ui.coversBusy) ui.identifyPercent?.let { "Reconnaissance des jeux par leur contenu… $it %" } ?: "Recherche des jaquettes…" else "Lecture du dossier de jeux…",
                            color = Skin.muted, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    ui.libraryMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    if (skipped > 0) ArchivesBanner(skipped) { vm.showArchives(true) }
                }
            }
            groups.forEach { (k, games) ->
                if (system == null) item(key = "titre:$k", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 1.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(label(k), color = Skin.accent, style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text("${games.size} jeu(x)", color = Skin.muted, style = MaterialTheme.typography.labelMedium)
                    }
                }
                items(games, key = { it.path }) { g ->
                    GameRow(
                        g, ui.covers[g.path], ui.coverUrls[g.path], ui.peanutsBadges[g.path], ui.romChecks[g.path], g.path in ui.favorites, ui.playTotals[g.path],
                        showSystem = system != null, enabled = !ui.libraryBusy, onCoverError = vm::coverFailed, onFiche = { vm.openFiche(g) },
                    ) { vm.play(g) }
                }
            }
        }
    }
}

/** Une ligne de la liste : petite jaquette, nom, ce qu'il y a à savoir sur le jeu. Un appui le lance (insertion comprise), « i » ou un appui long ouvre sa fiche. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GameRow(
    game: Game, cover: String?, coverUrl: String?, badge: app.odinsetup.library.PeanutsBadge?, romCheck: app.odinsetup.library.RomCheck?, favorite: Boolean, played: Long?,
    showSystem: Boolean, enabled: Boolean, onCoverError: (String) -> Unit, onFiche: () -> Unit, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val ports = game.system == app.odinsetup.autosetup.RomSystems.PORTS
    // Une seule ligne de détail : ce qui cloche d'abord, puis le type de jeu, puis le temps passé dessus.
    val broken = romCheck is app.odinsetup.library.RomCheck.Broken
    val detail = listOfNotNull(
        if (broken) "ROM abîmée" else null,
        when (badge) {
            is app.odinsetup.library.PeanutsBadge.Native -> "Natif Peanuts"
            is app.odinsetup.library.PeanutsBadge.NeedsUpdate -> "Natif Peanuts · mise à jour ${badge.game.update.ifBlank { "?" }} requise"
            app.odinsetup.library.PeanutsBadge.Emulator -> "Émulateur"
            null -> null
        },
        played?.takeIf { it > 0 }?.let { playLabel(it) },
        if (romCheck is app.odinsetup.library.RomCheck.Unknown) "Non reconnue" else null,
    ).joinToString(" · ").ifEmpty { if (showSystem) game.systemLabel else "Jamais lancé" }
    Row(
        Modifier.fillMaxWidth().focusRing(shape).clip(shape).background(Skin.surface)
            .combinedClickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onLongClick = onFiche, onClick = onClick).padding(start = 5.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(width = 34.dp, height = 44.dp).clip(RoundedCornerShape(6.dp)).background(Skin.surface2), contentAlignment = Alignment.Center) {
            // L'initiale reste dessous : si la jaquette n'existe pas, c'est elle qu'on voit.
            Text(game.title.take(1).uppercase(), color = Skin.muted, style = MaterialTheme.typography.titleMedium)
            (coverUrl ?: LibrarySystems.coverUrl(game, cover))?.let {
                AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = if (ports) ContentScale.Fit else ContentScale.Crop, onError = { e -> onCoverError(e.result.throwable.toString()) })
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(game.title, color = Skin.text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(detail, color = if (broken) MaterialTheme.colorScheme.error else Skin.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
        if (favorite) Picto(R.drawable.ic_m_star, Skin.accent, 18.dp)
        // Fiche du jeu : un rond « i » assez grand pour le doigt.
        Box(
            Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .clickable(enabled = enabled, onClickLabel = "Fiche du jeu", role = androidx.compose.ui.semantics.Role.Button, onClick = onFiche)
                .semantics { contentDescription = "Fiche de ${game.title}" },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(26.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Skin.line), contentAlignment = Alignment.Center) {
                Text("i", color = Skin.text, style = MaterialTheme.typography.labelLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
        }
    }
}

/** Bandeau : des fichiers compressés du dossier de jeux ne sont pas lus. Un appui ouvre le détail. */
@Composable
internal fun ArchivesBanner(count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.fillMaxWidth().focusRing(shape).clip(shape).background(Skin.warn.copy(alpha = 0.16f)).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Picto(R.drawable.ic_m_folder_zip, Skin.warn, 22.dp)
        Text("$count fichier(s) compressé(s) à extraire : ils ne sont pas lus.", Modifier.weight(1f), color = Skin.text, style = MaterialTheme.typography.bodyMedium)
        Text("Voir", color = Skin.warn, style = MaterialTheme.typography.labelLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
    }
}

/** Fenêtre « Fichiers compressés » : ce que l'appli a trouvé et ne lit pas, puis la règle console par console. */
@Composable
internal fun ArchivesDialog(ui: AppUi, onClose: () -> Unit) {
    val label = app.odinsetup.autosetup.RomSystems::label
    val systems = LibrarySystems.extensions.keys.sortedBy { label(it) }
    val direct = systems.filter { LibrarySystems.readsArchives(it) }
    val extract = systems.filter { !LibrarySystems.readsArchives(it) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Fichiers compressés") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ui.skippedArchives.isEmpty()) item { Text("Rien à extraire : tous les fichiers compressés de ton dossier de jeux sont lus tels quels.", color = Skin.ok, style = MaterialTheme.typography.bodyMedium) }
                else {
                    item { Text("À extraire (ces fichiers n'apparaissent pas dans tes jeux) :", style = MaterialTheme.typography.titleSmall) }
                    items(ui.skippedArchives.entries.sortedBy { label(it.key) }) { (sys, exts) ->
                        Text(
                            label(sys) + " : " + exts.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.value} .${it.key}" } +
                                "\nFormats lus : " + LibrarySystems.extensions[sys].orEmpty().joinToString(", ") { ".$it" },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                item { Text("Lus directement en .zip et .7z", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall) }
                item { Text(direct.joinToString(", ") { label(it) } + ".", style = MaterialTheme.typography.bodySmall) }
                item { Text("À extraire avant de jouer", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall) }
                item { Text(extract.joinToString(", ") { label(it) } + ".", style = MaterialTheme.typography.bodySmall) }
                item { Text("Les .rar ne sont lus par aucune console : il faut toujours les extraire. Un jeu extrait garde son nom de fichier ; relance ensuite « Actualiser ».", Modifier.padding(top = 6.dp), color = Skin.muted, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClose) { Text("Fermer") } },
    )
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
