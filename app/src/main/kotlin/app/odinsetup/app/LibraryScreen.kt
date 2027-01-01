package app.odinsetup.app

import app.odinsetup.app.logic.*
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.border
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
    androidx.compose.runtime.LaunchedEffect(frontEnd, demo) { vm.settings.setImmersive(frontEnd || demo) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.settings.setImmersive(false) } }
    if (frontEnd || demo) {
        FrontEndScreen(onList = { Prefs(ctx).frontEnd = false; frontEnd = false }, vm = vm, onGoto = onGoto)
        return
    }
    LibraryList(vm, onFrontEnd = { Prefs(ctx).frontEnd = true; frontEnd = true })
}

/** Rayons spéciaux de la liste, à côté des consoles. */
private const val PICK_CHECK = "@verifier"
private const val PICK_ASIDE = "@cote"
private const val PICK_FAV = "@favoris"

/** Ordres de tri de la liste : clé enregistrée → libellé. */
private val listSorts = listOf("nom" to "Nom", "temps" to "Temps de jeu", "dernier" to "Joué en dernier")

private fun sortGames(list: List<Game>, sort: String, ui: AppUi): List<Game> {
    val byName = compareBy<Game>({ it.title.lowercase() }, { it.disc ?: 0 })
    return when (sort) {
        "temps" -> list.sortedWith(compareByDescending<Game> { ui.playTotals[it.path] ?: 0L }.then(byName))
        "dernier" -> list.sortedWith(compareByDescending<Game> { ui.playLast[it.path] ?: 0L }.then(byName))
        else -> list.sortedWith(byName)
    }
}

/** Octets en Mo ou Go, à la française. */
internal fun sizeLabel(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> String.format(java.util.Locale.FRANCE, "%.1f Go", bytes / 1e9)
    bytes >= 1_000_000L -> "${bytes / 1_000_000} Mo"
    else -> "${(bytes / 1000).coerceAtLeast(1)} Ko"
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LibraryList(vm: AppViewModel, onFrontEnd: () -> Unit) {
    val ui by vm.ui.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val resumed by rememberResumed()
    LaunchedEffect(Unit) { vm.firstLaunch.refreshManualSteps() }
    LaunchedEffect(resumed) { if (resumed && !ui.libraryScanned) vm.library.scanLibrary() }
    var system by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(Prefs(ctx).listSort) }
    // Sélection en cours (chemins cochés) ; null : un appui lance le jeu, comme d'habitude.
    var picked by remember { mutableStateOf<Set<String>?>(null) }
    var fileAsk by remember { mutableStateOf<app.odinsetup.library.UnreadFile?>(null) }
    val label = app.odinsetup.autosetup.RomSystems::label
    val counts = remember(ui.library) { ui.library.groupingBy { it.system }.eachCount() }
    val troubled = remember(ui.library, ui.romChecks, ui.problems) { ui.library.filter { ui.issueOf(it.path) != null } }
    val favs = remember(ui.library, ui.favorites) { ui.library.filter { it.path in ui.favorites } }
    val toCheck = troubled.size + ui.unread.size
    val special = when (system) { PICK_CHECK -> toCheck; PICK_ASIDE -> ui.aside.size; PICK_FAV -> favs.size; else -> null }
    // Rayon vidé (dernier jeu réparé, remis ou supprimé) : retour à la liste entière.
    if (system != null && (if (special != null) special == 0 else system !in counts)) system = null
    // Console demandée depuis l'accueil (« Tes consoles ») ou depuis la recherche.
    LaunchedEffect(ui.openSystem, counts) { ui.openSystem?.let { s -> if (s in counts) { system = s; vm.library.consoleOpened() } } }
    val order = remember(counts) { counts.keys.sortedBy { label(it) } }
    // Une console choisie : ses jeux. Toutes, ou un rayon spécial : console par console, chacune sous son nom.
    val groups = remember(ui.library, ui.aside, troubled, favs, system, order, sort, ui.playTotals, ui.playLast) {
        val base = when (system) { null -> ui.library; PICK_CHECK -> troubled; PICK_ASIDE -> ui.aside; PICK_FAV -> favs; else -> ui.library.filter { it.system == system } }
        base.groupBy { it.system }.toList().sortedBy { label(it.first) }.map { (k, g) -> k to sortGames(g, sort, ui) }
    }
    val titled = system == null || system!!.startsWith("@")
    val shown = remember(groups) { groups.flatMap { it.second } }
    val busy = ui.libraryBusy || ui.coversBusy
    val skipped = ui.archivesToTell
    val head = busy || ui.libraryMsg != null || skipped > 0 || system == PICK_CHECK || system == PICK_ASIDE
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    LaunchedEffect(system, sort) { grid.scrollToItem(0) }
    androidx.activity.compose.BackHandler(picked != null) { picked = null }
    fun toggle(g: Game) { val now = picked.orEmpty(); picked = if (g.path in now) now - g.path else now + g.path }
    Column(Modifier.fillMaxSize()) {
        // Une seule rangée en haut : le mode console, les consoles, et le menu des outils. Pendant une sélection, ses actions la remplacent.
        val sel = picked
        if (sel != null) {
            val games = remember(sel, shown) { shown.filter { it.path in sel } }
            SelectionBar(
                count = games.size, all = games.size == shown.size && shown.isNotEmpty(), aside = system == PICK_ASIDE, favorite = games.isNotEmpty() && games.all { it.path in ui.favorites },
                onAll = { picked = if (games.size == shown.size) emptySet() else shown.map { it.path }.toSet() },
                onFavorite = { vm.library.setFavorites(games, games.any { it.path !in ui.favorites }); picked = null },
                onAside = { vm.library.setAside(games, system != PICK_ASIDE); picked = null },
                onDelete = { vm.cleanup.askDelete(games); picked = null },
                onClose = { picked = null },
            )
        } else Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Pill("Mode console", false, false, onFrontEnd) }
                if (counts.isNotEmpty()) item { Pill("Tout (${ui.library.size})", system == null, true) { system = null } }
                if (toCheck > 0) item { CheckPill(toCheck, system == PICK_CHECK) { system = if (system == PICK_CHECK) null else PICK_CHECK } }
                if (favs.isNotEmpty()) item { Pill("Favoris (${favs.size})", system == PICK_FAV, true) { system = if (system == PICK_FAV) null else PICK_FAV } }
                items(order) { k -> Pill("${label(k)} (${counts[k]})", system == k, true) { system = if (system == k) null else k } }
                if (ui.aside.isNotEmpty()) item { Pill("Mis de côté (${ui.aside.size})", system == PICK_ASIDE, true) { system = if (system == PICK_ASIDE) null else PICK_ASIDE } }
            }
            Box(Modifier.padding(start = 6.dp)) {
                RoundIcon(R.drawable.ic_m_more_vert, "Outils de la liste") { menu = true }
                androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                    @Composable fun entry(text: String, enabled: Boolean = true, action: () -> Unit) =
                        androidx.compose.material3.DropdownMenuItem(text = { Text(text) }, enabled = enabled, onClick = { menu = false; action() })
                    entry(if (busy) "Lecture en cours…" else "Actualiser", !busy) { vm.library.scanLibrary() }
                    if (shown.isNotEmpty() && !ui.libraryBusy) entry("Sélectionner des jeux") { picked = emptySet() }
                    listSorts.forEach { (k, name) -> if (k != sort) entry("Trier par : ${name.lowercase()}") { Prefs(ctx).listSort = k; sort = k } }
                    if (ui.library.isNotEmpty() && !ui.libraryBusy) {
                        if (ui.romChecks.isNotEmpty()) entry("Analyser les ROMs") { vm.cleanup.openRomReport(true) }
                        if (ui.covers.isNotEmpty()) entry("Renommer d'après les jaquettes") { vm.cleanup.planRename() }
                        if (ui.canUndoRename) entry("Annuler le renommage") { vm.cleanup.undoRename() }
                    }
                    if (ui.canRestoreRoms && !ui.libraryBusy) entry("Remettre les ROMs isolées") { vm.cleanup.restoreIsolated() }
                    if (ui.trash.isNotEmpty()) entry("Corbeille (${ui.trash.size})") { vm.cleanup.showTrash(true) }
                    entry("Fichiers compressés : zip, 7z, rar") { vm.library.showArchives(true) }
                }
            }
        }
        ui.renamePlan?.let { plan ->
            AlertDialog(
                onDismissRequest = { vm.cleanup.cancelRename() },
                title = { Text("Renommer ${nb(plan.games.size, "jeu", "jeux")} ?") },
                text = {
                    LazyColumn {
                        item {
                            Text(
                                "${nb(plan.companions.size, "sauvegarde suivra", "sauvegardes suivront")} le nouveau nom. Rien n'est écrasé, et tu peux annuler ensuite." +
                                    (if (plan.edits.isNotEmpty()) " ${nb(plan.edits.size, "feuille de disque (.cue, .gdi, .m3u) sera mise", "feuilles de disque (.cue, .gdi, .m3u) seront mises")} à jour." else "") +
                                    (if (plan.skippedDiscs > 0) " ${nb(plan.skippedDiscs, "jeu sur disque reste tel quel", "jeux sur disque restent tels quels")} (feuille illisible)." else "") +
                                    (if (plan.skippedExisting > 0) " ${nb(plan.skippedExisting, "ignoré")} : le nom existe déjà." else ""),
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
                confirmButton = { FilledAction({ vm.cleanup.confirmRename() }) { Text("Renommer") } },
                dismissButton = { TextButton({ vm.cleanup.cancelRename() }) { Text("Annuler") } },
            )
        }
        RomReportDialogs(ui, vm)
        fileAsk?.let { f -> UnreadDialog(f, vm) { fileAsk = null } }
        Box(Modifier.fillMaxSize()) {
            // Une ligne par jeu ; sur un écran large, les lignes se rangent en colonnes.
            LazyVerticalGrid(
                GridCells.Adaptive(330.dp), Modifier.fillMaxSize().padding(horizontal = 16.dp), state = grid,
                contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Ce qui est en cours (seulement tant que ça dure) et les annonces : en tête de liste, ils partent avec elle quand on la fait défiler.
                if (head) item(key = "entête", contentType = "entête", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (busy) {
                            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Skin.accent, trackColor = Skin.line)
                            Text(
                                if (ui.coversBusy) ui.identifyPercent?.let { "Reconnaissance des jeux par leur contenu… $it %" } ?: "Recherche des jaquettes…" else "Lecture du dossier de jeux…",
                                color = Skin.muted, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        ui.libraryMsg?.let { LibraryNotice(it) { vm.library.clearLibraryMsg() } }
                        // Un seul bandeau à la fois : à deux, ils prenaient la place des jeux sur un écran couché.
                        if (skipped > 0 && system != PICK_CHECK && ui.libraryMsg == null) ArchivesBanner(skipped) { vm.library.showArchives(true) }
                        if (system == PICK_CHECK) Text(
                            "Jeux abîmés, qui ne se lancent pas ou que tu as signalés, puis les fichiers que l'appli ne peut pas lire. Touche un fichier pour voir quoi en faire.",
                            color = Skin.muted, style = MaterialTheme.typography.bodySmall,
                        )
                        if (system == PICK_ASIDE) Text(
                            "Ces jeux sont toujours sur l'appareil, mais ne s'affichent plus ailleurs. Appui long, puis « Remettre » pour les retrouver.",
                            color = Skin.muted, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                groups.forEach { (k, games) ->
                    if (titled) item(key = "titre:$k", contentType = "titre", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { GroupTitle(label(k), nb(games.size, "jeu", "jeux")) }
                    items(games, key = { it.path }, contentType = { "jeu" }) { g ->
                        GameRow(
                            g, ui.covers[g.path], ui.coverUrls[g.path], ui.peanutsBadges[g.path], ui.romChecks[g.path], g.path in ui.favorites, ui.playTotals[g.path],
                            issue = ui.issueOf(g.path), picked = picked?.let { g.path in it },
                            showSystem = !titled, enabled = !ui.libraryBusy, onCoverError = vm.images::coverFailed, onFiche = { vm.library.openFiche(g) }, onLong = { toggle(g) },
                        ) { if (picked != null) toggle(g) else vm.launcher.play(g) }
                    }
                }
                if (system == PICK_CHECK && ui.unread.isNotEmpty()) {
                    item(key = "titre:fichiers", contentType = "titre", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { GroupTitle("Fichiers non lus", nb(ui.unread.size, "fichier")) }
                    items(ui.unread, key = { "f:" + it.path }, contentType = { "fichier" }) { f -> UnreadRow(f) { fileAsk = f } }
                }
            }
            // Longues listes : une poignée à droite pour aller loin d'un seul geste, avec la lettre ou la console où l'on est.
            val marks = remember(groups, head, titled, sort) {
                buildList {
                    if (head) add("")
                    groups.forEach { (k, games) ->
                        if (titled) add(label(k))
                        games.forEach { g -> add(if (titled) label(k) else if (sort == "nom") g.title.take(1).uppercase() else "") }
                    }
                }
            }
            if (marks.size > 40) FastScroll(grid, marks, Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
private fun GroupTitle(name: String, count: String) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 1.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, color = Skin.accent, style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        Text(count, color = Skin.muted, style = MaterialTheme.typography.labelMedium)
    }
}

/** Bouton rond avec un picto, de la taille d'un doigt. */
@Composable
internal fun RoundIcon(icon: Int, label: String, tint: Color = Skin.text, bg: Color = Skin.line, size: androidx.compose.ui.unit.Dp = 40.dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val round = androidx.compose.foundation.shape.CircleShape
    Box(
        modifier.size(size).focusRing(round).clip(round).background(bg).clickable(onClickLabel = label, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Picto(icon, tint, size * 0.55f) }
}

/** Pastille « À vérifier » : couleur d'alerte, pour qu'on la remarque sans qu'elle prenne une ligne. */
@Composable
private fun CheckPill(count: Int, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.focusRing(shape).clip(shape).background(if (selected) Skin.warn else Skin.warn.copy(alpha = 0.18f)).clickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val fg = if (selected) Color(0xFF1A0E02) else Skin.warn
        Picto(R.drawable.ic_m_warning, fg, 18.dp)
        Text("À vérifier ($count)", color = fg, style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** Barre d'une sélection : ce qu'on fait des jeux cochés. */
@Composable
private fun SelectionBar(count: Int, all: Boolean, aside: Boolean, favorite: Boolean, onAll: () -> Unit, onFavorite: () -> Unit, onAside: () -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RoundIcon(R.drawable.ic_m_close, "Arrêter la sélection", onClick = onClose)
        Text("$count", color = Skin.accent, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        Row(Modifier.weight(1f).horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill(if (all) "Tout décocher" else "Tout cocher", false, false, onAll)
            if (count > 0) {
                if (!aside) Pill(if (favorite) "Retirer des favoris" else "Favori", false, false, onFavorite)
                Pill(if (aside) "Remettre" else "Mettre de côté", false, false, onAside)
                Pill("Supprimer", false, false, onDelete)
            }
        }
    }
}

/** Message de la bibliothèque : neutre quand tout s'est bien passé, rouge quand quelque chose a raté ; un appui le retire. */
@Composable
private fun LibraryNotice(text: String, onClose: () -> Unit) {
    val bad = remember(text) { Regex("erreur|impossible|refusé|introuvable|n'est pas prêt|n'ont pas pu|n'a pas pu|aucun jeu|n'a pas le cœur", RegexOption.IGNORE_CASE).containsMatchIn(text) }
    // Une simple information s'efface seule ; une erreur, ou une action encore en cours (« … »), reste affichée.
    // Le délai ne court que l'appli à l'écran : un conseil donné au lancement d'un jeu est encore là au retour.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    if (!bad && !text.trimEnd().endsWith("…")) androidx.compose.runtime.LaunchedEffect(text, owner) {
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { kotlinx.coroutines.delay(12_000); onClose() }
    }
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (bad) MaterialTheme.colorScheme.error.copy(alpha = 0.14f) else Skin.surface2).padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, Modifier.weight(1f), color = if (bad) MaterialTheme.colorScheme.error else Skin.text, style = MaterialTheme.typography.bodySmall)
        RoundIcon(R.drawable.ic_m_close, "Retirer le message", bg = Color.Transparent, tint = Skin.muted, size = 34.dp, onClick = onClose)
    }
}

/** Une ligne de la liste : petite jaquette, nom, ce qu'il y a à savoir sur le jeu. Un appui le lance (insertion comprise), « i » ouvre sa fiche, un appui long commence une sélection. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GameRow(
    game: Game, cover: String?, coverUrl: String?, badge: app.odinsetup.library.PeanutsBadge?, romCheck: app.odinsetup.library.RomCheck?, favorite: Boolean, played: Long?,
    issue: String?, picked: Boolean?,
    showSystem: Boolean, enabled: Boolean, onCoverError: (String) -> Unit, onFiche: () -> Unit, onLong: () -> Unit, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val ports = game.system == app.odinsetup.autosetup.RomSystems.PORTS
    // Une seule ligne de détail : ce qui cloche d'abord, sinon le numéro du disque, le type de jeu, puis le temps passé dessus.
    val detail = issue ?: listOfNotNull(
        game.disc?.let { "Disque $it" },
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
        Modifier.fillMaxWidth().focusRing(shape).clip(shape).background(if (picked == true) Skin.accent.copy(alpha = 0.22f) else Skin.surface)
            .combinedClickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onLongClickLabel = "Sélectionner", onLongClick = onLong, onClick = onClick).padding(start = 5.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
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
            Text(detail, color = if (issue != null) Skin.warn else Skin.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
        if (favorite) Picto(R.drawable.ic_m_star, Skin.accent, 18.dp)
        if (picked != null) Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            val round = androidx.compose.foundation.shape.CircleShape
            if (picked) Picto(R.drawable.ic_m_check_circle, Skin.accent, 26.dp) else Box(Modifier.size(22.dp).clip(round).border(2.dp, Skin.muted, round))
        } else {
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
}

/** Un fichier que la bibliothèque ne peut pas proposer : son nom, sa console, et pourquoi. */
@Composable
private fun UnreadRow(f: app.odinsetup.library.UnreadFile, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().focusRing(shape).clip(shape).background(Skin.surface).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(start = 10.dp, top = 7.dp, bottom = 7.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Picto(when (f.kind) { app.odinsetup.library.UnreadKind.ARCHIVE -> R.drawable.ic_m_folder_zip; app.odinsetup.library.UnreadKind.FOLDER -> R.drawable.ic_m_drive_file_move; else -> R.drawable.ic_m_report }, Skin.warn, 24.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(f.fileName, color = Skin.text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text("${app.odinsetup.autosetup.RomSystems.label(f.system)} · ${f.why}", color = Skin.warn, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun UnreadDialog(f: app.odinsetup.library.UnreadFile, vm: AppViewModel, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose, title = { Text("Fichier non lu") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(f.fileName, style = MaterialTheme.typography.bodyMedium)
                Text("Dossier : ${app.odinsetup.autosetup.RomSystems.label(f.system)}. " + f.why.replaceFirstChar { it.uppercase() } + ".", color = Skin.muted, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            if (f.target != null) TextButton({ vm.cleanup.moveUnread(f); onClose() }) { Text("Ranger dans ${app.odinsetup.autosetup.RomSystems.label(f.target!!)}") }
            else TextButton(onClose) { Text("Fermer") }
        },
        dismissButton = { TextButton({ onClose(); vm.cleanup.deleteUnread(f) }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) } },
    )
}

/** Poignée de défilement rapide : on la tire, la liste suit, et une bulle dit où l'on est. */
@Composable
private fun FastScroll(grid: androidx.compose.foundation.lazy.grid.LazyGridState, marks: List<String>, modifier: Modifier) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var drag by remember { mutableStateOf<Float?>(null) }
    val first by remember { androidx.compose.runtime.derivedStateOf { grid.firstVisibleItemIndex } }
    val room by remember { androidx.compose.runtime.derivedStateOf { grid.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1) } }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
        val h = constraints.maxHeight.toFloat()
        val thumb = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }
        val last = (marks.size - room).coerceAtLeast(1)
        val at = drag ?: (first / last.toFloat()).coerceIn(0f, 1f)
        val y = at * (h - thumb)
        drag?.let { d ->
            val mark = marks.getOrNull((d * last).toInt().coerceIn(0, marks.lastIndex)).orEmpty()
            if (mark.isNotEmpty()) Text(
                mark, Modifier.align(Alignment.TopEnd).offset { androidx.compose.ui.unit.IntOffset(-40.dp.roundToPx(), y.toInt()) }.clip(RoundedCornerShape(14.dp)).background(Skin.accent).padding(horizontal = 16.dp, vertical = 10.dp),
                color = Skin.onAccent, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1,
            )
        }
        Box(
            Modifier.align(Alignment.TopEnd).offset { androidx.compose.ui.unit.IntOffset(0, y.toInt()) }.size(width = 26.dp, height = 56.dp)
                .pointerInput(marks.size, h) {
                    detectVerticalDragGestures(
                        onDragStart = { drag = (grid.firstVisibleItemIndex / last.toFloat()).coerceIn(0f, 1f) },
                        onDragEnd = { drag = null }, onDragCancel = { drag = null },
                    ) { change, dy ->
                        change.consume()
                        val now = ((drag ?: 0f) + dy / (h - thumb)).coerceIn(0f, 1f)
                        drag = now
                        scope.launch { grid.scrollToItem((now * last).toInt().coerceIn(0, marks.lastIndex)) }
                    }
                }.semantics { contentDescription = "Défilement rapide" },
            contentAlignment = Alignment.CenterEnd,
        ) { Box(Modifier.padding(end = 3.dp).size(width = if (drag != null) 8.dp else 5.dp, height = 48.dp).clip(RoundedCornerShape(50)).background(if (drag != null) Skin.accent else Skin.muted.copy(alpha = 0.55f))) }
    }
}

/** Suppression demandée et corbeille : affichées par-dessus n'importe quel écran (liste, fiche d'un jeu, mode console). */
@Composable
internal fun DeleteDialogs(ui: AppUi, vm: AppViewModel) {
    ui.deleteAsk?.let { a ->
        val one = a.games.singleOrNull()
        AlertDialog(
            onDismissRequest = { vm.cleanup.cancelDelete() },
            title = { Text(if (one != null) "Supprimer « ${one.title} » ?" else "Supprimer ${a.games.size} jeux ?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        (a.size?.let { sizeLabel(it) } ?: "Calcul de la place…") + (if (a.files > a.games.size) " en ${a.files} fichiers, pistes et disques compris" else "") + ". Tes sauvegardes restent en place.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (a.open) Text("Un de ces jeux tourne encore : ferme-le d'abord, sinon il plantera.", color = Skin.warn, style = MaterialTheme.typography.bodyMedium)
                    if (a.games.size > 1) LazyColumn(Modifier.heightIn(max = 150.dp)) { items(a.games) { g -> Text("${g.title} · ${g.systemLabel}", color = Skin.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) } }
                    SkinButton("Mettre à la corbeille", primary = true, modifier = Modifier.fillMaxWidth()) { vm.cleanup.confirmDelete(false) }
                    Text("Tu peux changer d'avis : tout revient à sa place. La mémoire n'est libérée qu'en vidant la corbeille.", color = Skin.muted, style = MaterialTheme.typography.bodySmall)
                    SkinButton("Effacer pour de bon", modifier = Modifier.fillMaxWidth()) { vm.cleanup.confirmDelete(true) }
                }
            },
            confirmButton = { TextButton({ vm.cleanup.cancelDelete() }) { Text("Annuler") } },
        )
    }
    if (ui.trashOpen) {
        var sure by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { vm.cleanup.showTrash(false) },
            title = { Text("Corbeille") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (ui.trash.isEmpty()) "La corbeille est vide." else nb(ui.trash.size, "jeu", "jeux") + (ui.trashSize?.let { " · ${sizeLabel(it)}" } ?: ""), style = MaterialTheme.typography.bodyMedium)
                    LazyColumn(Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ui.trash, key = { it.id }) { t ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(t.game.substringAfterLast('/').substringBeforeLast('.'), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                TextButton({ vm.cleanup.restoreTrash(setOf(t.id)) }, enabled = !ui.libraryBusy) { Text("Remettre") }
                            }
                        }
                    }
                    if (ui.trash.isNotEmpty()) {
                        if (sure) Text("Ces fichiers seront effacés pour de bon.", color = Skin.warn, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SkinButton(if (sure) "Oui, tout effacer" else "Vider") { if (sure) { sure = false; vm.cleanup.emptyTrash() } else sure = true }
                            SkinButton("Tout remettre") { vm.cleanup.restoreTrash() }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ vm.cleanup.showTrash(false) }) { Text("Fermer") } },
        )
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
        Text(nb(count, "fichier compressé à extraire : il n'est pas lu.", "fichiers compressés à extraire : ils ne sont pas lus."), Modifier.weight(1f), color = Skin.text, style = MaterialTheme.typography.bodyMedium)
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
            onDismissRequest = { vm.cleanup.openRomReport(false) },
            title = { Text("Analyse des ROMs") },
            text = {
                LazyColumn {
                    item { Text("${nb(ok, "reconnu")} dans la liste officielle · ${nb(unknown.size, "inconnu")} · ${nb(broken.size, "abîmé")}", style = MaterialTheme.typography.bodyMedium) }
                    if (broken.isNotEmpty()) item { Text("À refaire (fichier abîmé) :", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall) }
                    items(broken.entries.toList()) { (path, c) ->
                        Text(path.substringAfterLast('/') + "\n→ " + (c as app.odinsetup.library.RomCheck.Broken).reason, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall)
                    }
                    if (unknown.isNotEmpty()) item { Text("Pas dans la liste officielle (pas forcément abîmées : traductions, hacks…) :", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall) }
                    items(unknown.entries.toList()) { (path, c) -> Text(path.substringAfterLast('/') + ((c as? app.odinsetup.library.RomCheck.Unknown)?.reason?.takeIf { "série" in it || "en-tête" in it }?.let { "\n→ $it" } ?: ""), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall) }
                    item { Text("Cartouches (Game Boy, GBA, NES, SNES, N64, DS, Sega 8/16 bits, PC Engine) : contenu comparé à la liste officielle ; les .n64 et .v64 le sont quand la lecture directe des fichiers est active. Disques (GameCube, Wii, PlayStation, PS2, PSP, Saturn, Dreamcast) : numéro de série lu dans le fichier (y compris .rvz, .gcz, .wbfs, .cso et .pbp), taille et pistes vérifiées ; un .chd n'est contrôlé que sur sa taille.", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton({ vm.cleanup.openRomReport(false) }) { Text("Fermer") } },
            dismissButton = if (broken.isEmpty()) null else ({
                Row {
                    TextButton({ vm.cleanup.isolateBroken() }) { Text("Isoler") }
                    TextButton({ vm.cleanup.askDeleteBroken(true) }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) }
                }
            }),
        )
    }
    if (ui.romDeleteConfirm) {
        val n = ui.romChecks.count { it.value is app.odinsetup.library.RomCheck.Broken }
        AlertDialog(
            onDismissRequest = { vm.cleanup.askDeleteBroken(false) },
            title = { Text("Supprimer ${nb(n, "jeu abîmé", "jeux abîmés")} ?") },
            text = { Text("Les fichiers seront effacés définitivement, sans corbeille. Pour pouvoir les récupérer, choisis plutôt « Isoler ».") },
            confirmButton = { FilledAction({ vm.cleanup.deleteBroken() }) { Text("Supprimer pour de bon") } },
            dismissButton = { TextButton({ vm.cleanup.askDeleteBroken(false) }) { Text("Annuler") } },
        )
    }
}
