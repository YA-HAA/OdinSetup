package app.odinsetup.app

import app.odinsetup.app.logic.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.odinsetup.library.Game
import app.odinsetup.library.LibrarySystems
import app.odinsetup.library.RomCheck

/** Collection qui se remplit toute seule, d'après ce que l'appli sait déjà (favoris, temps de jeu, jeux terminés). */
internal class AutoCollection(val key: String, val name: String, val about: String, val games: List<Game>)

internal fun autoCollections(ui: AppUi): List<AutoCollection> {
    val lib = ui.library
    val byPath = lib.associateBy { it.path }
    val time: (Game) -> Long = { ui.playTotals[it.path] ?: 0L }
    val played: (Game) -> Boolean = { time(it) > 0L || it.path in ui.recents }
    return listOf(
        AutoCollection("fav", "Favoris", "tes préférés", lib.filter { it.path in ui.favorites }),
        AutoCollection("recent", "Joués récemment", "les derniers lancés", ui.recents.mapNotNull { byPath[it] }),
        AutoCollection("top", "Les plus joués", "classés par temps de jeu", lib.filter { time(it) > 0L }.sortedByDescending(time)),
        AutoCollection("todo", "À finir", "commencés, pas terminés", lib.filter { played(it) && it.path !in ui.finished }),
        AutoCollection("short", "Session courte", "tes parties y durent moins de 15 minutes", lib.filter { val n = ui.playCounts[it.path] ?: 0L; n > 0L && time(it) / n < 900L }),
        AutoCollection("never", "Jamais lancés", "ils attendent leur tour", lib.filter { !played(it) }),
        AutoCollection("coop", "Coop local", "2 joueurs et plus sur le même écran", lib.filter { (ui.gameInfos[it.path]?.maxPlayers ?: 0) >= 2 }),
        AutoCollection("best", "Les mieux notés", "16 sur 20 et plus, d'après ScreenScraper", lib.filter { (ui.gameInfos[it.path]?.score ?: 0.0) >= 16.0 }.sortedByDescending { ui.gameInfos[it.path]?.score ?: 0.0 }),
        AutoCollection("fr", "En français", "d'après le nom du fichier : (France), (Fr), traduction", lib.filter { french.containsMatchIn(it.fileName) }),
        AutoCollection("done", "Terminés", "ceux que tu as marqués terminés", lib.filter { it.path in ui.finished }),
    )
}

/** Mention de langue française dans le nom d'un fichier : « (France) », « (En,Fr,De) », « [T-Fr] »… */
private val french = Regex("[(\\[][^)\\]]*\\b(france|fr|fre|fra|french|français)\\b[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)

private fun coverOf(ui: AppUi, g: Game): String? = LibrarySystems.coverUrl(g, ui.covers[g.path]) ?: ui.coverUrls[g.path]

/** Sans majuscules ni accents, pour chercher « pokemon » et trouver « Pokémon ». */
private fun fold(s: String): String = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

@Composable
private fun Heading(text: String) = Text(text, color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)

/** Grille de boîtiers : un appui ouvre la fiche du jeu. */
@Composable
private fun GameGrid(games: List<Game>, ui: AppUi, modifier: Modifier = Modifier, onOpen: (Game) -> Unit) {
    LazyVerticalGrid(GridCells.Adaptive(124.dp), modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(games, key = { it.path }) { g ->
            val shape = RoundedCornerShape(12.dp)
            Column(Modifier.focusRing(shape).clip(shape).clickable(role = Role.Button) { onOpen(g) }.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.fillMaxWidth().height(124.dp), contentAlignment = Alignment.BottomCenter) { GameCase(g.system, g.title, coverOf(ui, g), 118.dp, maxWidth = 110.dp) }
                Text(g.title, color = Skin.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(g.systemLabel, color = Skin.muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Jeux › Collections : les collections automatiques, puis celles de l'utilisateur ; une collection ouverte montre ses jeux. */
@Composable
internal fun CollectionsScreen(vm: AppViewModel, ui: AppUi) {
    // « a:clé » : collection automatique ; « m:nom » : collection de l'utilisateur.
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(ui.library.size) { vm.images.loadGameInfos() }
    val autos = remember(ui.library, ui.favorites, ui.recents, ui.playTotals, ui.playCounts, ui.finished, ui.gameInfos) { autoCollections(ui) }
    val byPath = remember(ui.library) { ui.library.associateBy { it.path } }
    val key = open
    val current: Pair<String, List<Game>>? = when {
        key == null -> null
        key.startsWith("a:") -> autos.firstOrNull { it.key == key.drop(2) }?.let { it.name to it.games }
        else -> ui.collections[key.drop(2)]?.let { paths -> key.drop(2) to paths.mapNotNull { byPath[it] } }
    }
    if (current != null && key != null) {
        BackHandler { open = null }
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SkinButton("◀ Collections") { open = null }
                Text("${current.first} (${current.second.size})", Modifier.weight(1f), color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (key.startsWith("m:")) SkinButton("Supprimer") { vm.library.deleteCollection(current.first); open = null }
            }
            if (current.second.isEmpty()) Text(
                if (key.startsWith("m:")) "Aucun jeu ici pour l'instant. Ouvre la fiche d'un jeu, puis « Collections », pour l'ajouter." else "Aucun jeu ici pour l'instant.",
                color = Skin.muted, fontSize = 14.sp,
            )
            GameGrid(current.second, ui, Modifier.fillMaxSize(), vm.library::openFiche)
        }
        return
    }
    LazyVerticalGrid(
        GridCells.Adaptive(220.dp), Modifier.fillMaxSize().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { Heading("Collections automatiques") }
        items(autos, key = { "a:" + it.key }) { c -> CollectionTile(c.name, c.about, c.games.size) { open = "a:" + c.key } }
        item(span = { GridItemSpan(maxLineSpan) }) { Heading("Tes collections") }
        items(ui.collections.entries.toList(), key = { "m:" + it.key }) { (name, paths) -> CollectionTile(name, "ta collection", paths.count { it in byPath }) { open = "m:$name" } }
        item { CollectionTile("Nouvelle collection", "donne-lui un nom, ajoute des jeux depuis leur fiche", null) { naming = true } }
    }
    if (naming) NameDialog("Nouvelle collection", onDismiss = { naming = false }) { vm.library.createCollection(it); naming = false }
}

@Composable
private fun CollectionTile(name: String, about: String, count: Int?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().height(112.dp).focusRing(shape).clip(shape).background(Skin.surface).clickable(role = Role.Button, onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), color = Skin.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (count != null) Text(count.toString(), color = Skin.accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Text(about, color = Skin.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NameDialog(title: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(200); runCatching { field.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(name, { name = it.take(40) }, Modifier.focusRequester(field), singleLine = true, label = { Text("Nom de la collection") }) },
        confirmButton = { TextButton({ onOk(name) }, enabled = name.isNotBlank()) { Text("Créer") } },
        dismissButton = { TextButton(onDismiss) { Text("Annuler") } },
    )
}

/** Endroits de l'appli que la recherche sait ouvrir : libellé, onglet, sous-menu. */
private val places = listOf(
    Triple("À régler", 4, 0), Triple("Appareil, profils de puissance et mode Salon", 4, 1), Triple("Copier vers un autre appareil", 4, 1),
    Triple("Installation des émulateurs", 4, 2), Triple("Optimisation de l'appareil", 4, 3), Triple("Réglages", 4, 4), Triple("Auto-test", 4, 4),
    Triple("Diagnostic", 4, 4), Triple("Jaquettes et compte ScreenScraper", 4, 4), Triple("Catalogue des émulateurs", 3, 1), Triple("Mes applis installées et retour en arrière", 3, 2), Triple("Homebrew : jeux gratuits", 3, 3),
    Triple("Mods, patchs et traductions", 3, 4), Triple("Thèmes et couleurs", 3, 5), Triple("Listes GitHub et dépôts suivis", 3, 6),
    Triple("Collections", 1, 1), Triple("Ports : recomp et décomp", 2, 0), Triple("Switch natif (Peanuts Native)", 2, 1), Triple("Jeux PC avec DroidDeck", 2, 2),
)

/** Jeux › Recherche : une seule case pour trouver un jeu, un port, une appli du catalogue ou un réglage. */
@Composable
internal fun SearchScreen(vm: AppViewModel, ui: AppUi, onGoto: (Int, Int) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val needle = fold(q.trim())
    // Un jeu mis de côté se retrouve ici aussi (c'est même le moyen le plus rapide de le retrouver).
    val games = remember(needle, ui.library, ui.aside) { if (needle.length < 2) emptyList() else (ui.library + ui.aside).filter { fold(it.title).contains(needle) }.take(30) }
    val away = remember(ui.aside) { ui.aside.map { it.path }.toSet() }
    val apps = remember(needle, ui.emulators) { if (needle.length < 2) emptyList() else ui.emulators.filter { fold(it.name).contains(needle) }.take(8) }
    val spots = if (needle.length < 2) emptyList() else places.filter { fold(it.first).contains(needle) }
    // Consoles de la bibliothèque et catégories des réglages : on les trouve aussi par leur nom (ou par ce qu'elles contiennent, pour les réglages).
    val consoles = remember(needle, ui.library) {
        if (needle.length < 2) emptyList() else ui.library.groupingBy { it.system }.eachCount().filterKeys { fold(app.odinsetup.autosetup.RomSystems.label(it)).contains(needle) }.toList().sortedBy { app.odinsetup.autosetup.RomSystems.label(it.first) }
    }
    val cats = if (needle.length < 2) emptyList() else settingsCats.filter { fold(it.second + " " + it.third).contains(needle) }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, shape = RoundedCornerShape(14.dp), label = { Text("Rechercher un jeu, une console, une appli, un réglage") })
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (needle.length < 2) item { Text("Tape au moins deux lettres.", color = Skin.muted, fontSize = 14.sp) }
            else if (games.isEmpty() && apps.isEmpty() && spots.isEmpty() && consoles.isEmpty() && cats.isEmpty()) item { Text("Rien trouvé pour « ${q.trim()} ».", color = Skin.muted, fontSize = 14.sp) }
            if (consoles.isNotEmpty()) item { Label("CONSOLES") }
            items(consoles, key = { "c" + it.first }) { (sys, n) ->
                ResultRow(app.odinsetup.autosetup.RomSystems.label(sys), "${nb(n, "jeu", "jeux")} · ouvrir la console") { vm.library.openConsole(sys); onGoto(1, 0) }
            }
            if (games.isNotEmpty()) item { Label("JEUX ET PORTS") }
            items(games, key = { "g" + it.path }) { g -> ResultRow(g.title, g.systemLabel + (ui.playTotals[g.path]?.let { " · " + playLabel(it) } ?: "") + if (g.path in away) " · mis de côté" else "") { vm.library.openFiche(g) } }
            if (apps.isNotEmpty()) item { Label("DÉCOUVRIR") }
            items(apps, key = { "e" + it.id }) { e ->
                ResultRow(e.name, (if (e.installedVersion != null) "Installé" else "Pas installé") + when (e.group) { app.odinsetup.catalog.ConsoleGroup.PORTS -> " · Ports"; app.odinsetup.catalog.ConsoleGroup.PC -> " · Jeux PC"; else -> "" }) {
                    when {
                        // Les ports et les lanceurs de jeux PC ont leur onglet ; Peanuts Native a son sous-menu.
                        e.id == app.odinsetup.catalog.CatalogExtras.PEANUTS -> onGoto(2, 1)
                        e.group == app.odinsetup.catalog.ConsoleGroup.PORTS -> onGoto(2, 0)
                        e.group == app.odinsetup.catalog.ConsoleGroup.PC -> onGoto(2, 2)
                        else -> onGoto(3, if (e.installedVersion != null) 2 else 1)
                    }
                }
            }
            // Les écrans de l'appli d'abord (peu nombreux), puis les catégories des réglages.
            if (spots.isNotEmpty()) item { Label("DANS L'APPLI") }
            items(spots, key = { "p" + it.first }) { p ->
                ResultRow(p.first, mainTabs[p.second]) {
                    // Réglages : on arrive dans la bonne catégorie (ou sur le menu).
                    if (p.second == 4 && p.third == 4) vm.settings.openSettings(when (p.first) { "Auto-test", "Diagnostic" -> "test"; "Jaquettes et compte ScreenScraper" -> "comptes"; else -> null })
                    onGoto(p.second, p.third)
                }
            }
            if (cats.isNotEmpty()) item { Label("RÉGLAGES") }
            items(cats, key = { "s" + it.first }) { c -> ResultRow(c.second, c.third) { vm.settings.openSettings(c.first); onGoto(4, 4) } }
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, color = Skin.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, modifier = Modifier.padding(top = 4.dp))

@Composable
private fun ResultRow(title: String, sub: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.fillMaxWidth().focusRing(shape).clip(shape).background(Skin.surface).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp)) {
        Text(title, color = Skin.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, color = Skin.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun dateLabel(epochSec: Long): String =
    java.time.Instant.ofEpochSecond(epochSec).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM 'à' HH:mm"))

/** Sauvegardes rapides de RetroArch pour ce jeu (les plus récentes d'abord). */
private fun retroArchStates(game: Game): List<java.io.File> = runCatching {
    java.io.File("/storage/emulated/0/RetroArch/states").walkTopDown().maxDepth(3)
        .filter { it.isFile && it.name.startsWith(game.baseName + ".state") && !it.name.endsWith(".png") }
        .sortedByDescending { it.lastModified() }.take(8).toList()
}.getOrDefault(emptyList())

/**
 * Fiche d'un jeu, par-dessus n'importe quel écran : jouer, favori, terminé, collections, temps de jeu, état du fichier, émulateur utilisé.
 * [playFocus] reçoit le focus à l'ouverture, pour que la manette tombe sur « Jouer ».
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun GameFiche(vm: AppViewModel, ui: AppUi, game: Game, playFocus: FocusRequester) {
    BackHandler { vm.library.closeFiche() }
    var picking by remember { mutableStateOf(false) }
    val played = ui.playTotals[game.path] ?: 0L
    val count = ui.playCounts[game.path] ?: 0L
    val emulator = remember(game.path, ui.emulators, ui.gameEmu) { runCatching { vm.launcher.emulatorFor(game) }.getOrNull() }
    val emuChoices = remember(game.path, ui.emulators) { runCatching { vm.launcher.emulatorsFor(game) }.getOrDefault(emptyList()) }
    val port = game.system == app.odinsetup.autosetup.RomSystems.PORTS
    val cheats = remember(game.path, ui.emulators, ui.gameEmu) { !port && runCatching { vm.cheats.cheatsPossible(game) }.getOrDefault(false) }
    // Les sauvegardes rapides ne sont lues que si la lecture directe des fichiers est active (réglage de l'appli).
    val states by produceState(emptyList<java.io.File>(), game.path, ui.directFiles) {
        value = if (!ui.directFiles || port) emptyList() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { retroArchStates(game) }
    }
    val favorite = game.path in ui.favorites
    val info = ui.gameInfos[game.path]
    var fullText by remember(game.path) { mutableStateOf(false) }
    val finished = game.path in ui.finished
    val mine = ui.collections.filterValues { game.path in it }.keys
    // La fiche prend la manette dès l'ouverture : d'abord la fiche entière (toujours possible, même après un appui tactile),
    // puis le bouton « Jouer » (seulement quand on navigue déjà à la manette). Rien ne reste donc actif sur l'écran du dessous.
    val paneFocus = remember { FocusRequester() }
    var paneFocused by remember { mutableStateOf(false) }
    LaunchedEffect(game.path) {
        var tries = 0
        while (runCatching { paneFocus.requestFocus() }.isFailure && tries++ < 4) kotlinx.coroutines.delay(60)
        runCatching { playFocus.requestFocus() }
    }
    Box(
        Modifier.fillMaxSize().themeBackdrop().semantics { paneTitle = "Fiche du jeu" }.pointerInput(Unit) { detectTapGestures { } }
            .focusRequester(paneFocus).onFocusChanged { paneFocused = it.isFocused }.focusable().onKeyEvent { e ->
                when {
                    // B ferme la fiche (l'appui et le relâchement sont pris tous les deux, pour que rien ne parte à l'écran du dessous).
                    e.key == Key.ButtonB || e.key == Key.Escape -> { if (e.type == KeyEventType.KeyUp) vm.library.closeFiche(); true }
                    // Aucun bouton choisi encore : A lance le jeu, c'est l'action principale de la fiche.
                    paneFocused && (e.key == Key.ButtonA || e.key == Key.Enter || e.key == Key.DirectionCenter) -> { if (e.type == KeyEventType.KeyUp) vm.launcher.play(game); true }
                    else -> false
                }
            },
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SkinButton("◀ Retour") { vm.library.closeFiche() }
            Box(Modifier.fillMaxWidth()) {
                val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp > 640
                val details: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            listOfNotNull(
                                game.systemLabel, info?.year?.takeIf { it.isNotBlank() }, info?.genre?.takeIf { it.isNotBlank() },
                                info?.players?.takeIf { it.isNotBlank() }?.let { if (it == "1") "1 joueur" else "$it joueurs" }, if (finished) "terminé" else null,
                            ).joinToString(" · ").uppercase(),
                            color = Skin.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        Text(game.title, color = Skin.text, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (info != null && info.synopsis.isNotBlank()) {
                            // Trois lignes, le reste se déplie.
                            val shape = RoundedCornerShape(8.dp)
                            Text(
                                info.synopsis, Modifier.focusRing(shape).clip(shape).clickable { fullText = !fullText }, color = Skin.soft, fontSize = 14.sp, lineHeight = 19.sp,
                                maxLines = if (fullText) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                            )
                        } else if (!port) Text(
                            "Pas encore de résumé pour ce jeu : il arrive avec les jaquettes (Atelier › Réglages › « Récupérer ce qui manque »).",
                            color = Skin.muted, fontSize = 13.sp, lineHeight = 17.sp,
                        )
                        // Écran étroit : « Jouer » prend toute la largeur, les autres actions défilent dessous.
                        if (!wide) SkinButton("Jouer", primary = true, modifier = Modifier.fillMaxWidth().focusRequester(playFocus)) { vm.launcher.play(game) }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (wide) SkinButton("Jouer", primary = true, modifier = Modifier.focusRequester(playFocus)) { vm.launcher.play(game) }
                            SkinButton(if (favorite) "Favori : oui" else "Mettre en favori") { vm.library.toggleFavorite(game) }
                            SkinButton(if (finished) "Terminé : oui" else "Marquer terminé") { vm.library.toggleFinished(game) }
                            SkinButton("Ranger dans une collection") { picking = true }
                            if (cheats) SkinButton(if (game.path in ui.cheatGames) "Codes de triche : oui" else "Codes de triche") { vm.cheats.openCheats(game) }
                        }
                        // Les chiffres du jeu : cinq de front sur un grand écran, deux par ligne sur un téléphone.
                        val stats = buildList {
                            add("Temps de jeu" to (if (played > 0) playLabel(played) else "—"))
                            add("Parties" to (if (count > 0) count.toString() else "—"))
                            add("Dernière partie" to (ui.playLast[game.path]?.let(::dateLabel) ?: "—"))
                            info?.note?.takeIf { it.isNotBlank() }?.let { add("Note" to "$it / 20") }
                            if (!port) add("Fichier" to when (ui.romChecks[game.path]) { is RomCheck.Ok -> "Conforme"; is RomCheck.Broken -> "Abîmé"; is RomCheck.Unknown -> "Non reconnu"; else -> "Pas analysé" })
                        }
                        stats.chunked(if (wide) 5 else 2).forEach { line ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                line.forEach { (label, value) -> Stat(label, value, Modifier.weight(1f)) }
                                if (!wide && line.size == 1) Box(Modifier.weight(1f))
                            }
                        }
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Skin.surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Pour ce jeu", color = Skin.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            if (port) Info("Type", "Port ou jeu natif : il se lance tout seul, sans émulateur")
                            else {
                                Info("Émulateur", emulator ?: "aucun installé pour cette console")
                                // Plusieurs émulateurs installés savent lancer ce jeu : on peut en choisir un pour lui seul.
                                if (emuChoices.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val chosen = ui.gameEmu[game.path]
                                    Pill("Choix de la console", chosen == null, true) { vm.launcher.setGameEmulator(game, null) }
                                    emuChoices.forEach { (pkg, name) -> Pill(name, chosen == pkg, true) { vm.launcher.setGameEmulator(game, pkg) } }
                                }
                                Info("Fichier", game.fileName)
                            }
                            ui.issueOf(game.path)?.let { Info("À savoir", it, Skin.warn) }
                            info?.publisher?.takeIf { it.isNotBlank() }?.let { Info("Éditeur", it) }
                            Info("Collections", if (mine.isEmpty()) "aucune" else mine.joinToString())
                            if (states.isNotEmpty()) Info("Sauvegardes rapides RetroArch", "${states.size}, la dernière le ${dateLabel(states.first().lastModified() / 1000)}")
                        }
                        // Faire le tri : ranger hors de la vue, signaler, supprimer.
                        val away = ui.aside.any { it.path == game.path }
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SkinButton(if (away) "Remettre dans mes jeux" else "Mettre de côté") { vm.library.setAside(listOf(game), !away); vm.library.closeFiche() }
                            if (!port) SkinButton(if (ui.problems[game.path] != null) "Ne bugge plus" else "Signaler un bug") { vm.library.toggleProblem(game) }
                            if (!port) SkinButton("Supprimer") { vm.library.closeFiche(); vm.cleanup.askDelete(listOf(game)) }
                        }
                    }
                }
                if (wide) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    GameCase(game.system, game.title, coverOf(ui, game), 260.dp, maxWidth = 260.dp)
                    Box(Modifier.weight(1f)) { details() }
                } else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    GameCase(game.system, game.title, coverOf(ui, game), 190.dp, maxWidth = 220.dp)
                    details()
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    if (picking) AlertDialog(
        onDismissRequest = { picking = false }, title = { Text("Collections") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (ui.collections.isEmpty()) Text("Tu n'as pas encore de collection. Crée-en une dans Jeux › Collections.")
                ui.collections.forEach { (name, paths) ->
                    Row(Modifier.fillMaxWidth().clickable { vm.library.toggleInCollection(name, game) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(game.path in paths, { vm.library.toggleInCollection(name, game) })
                        Text(name)
                    }
                }
            }
        },
        confirmButton = { TextButton({ picking = false }) { Text("Fermer") } },
    )
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Skin.surface).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(label, color = Skin.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = Skin.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Info(label: String, value: String, color: Color = Skin.text) {
    Column {
        Text(label, color = Skin.muted, fontSize = 12.sp)
        Text(value, color = color, fontSize = 14.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
