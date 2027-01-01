package app.odinsetup.app.logic

import java.util.concurrent.atomic.AtomicInteger
import app.odinsetup.app.*
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.catalog.ConsoleGroup
import app.odinsetup.library.Game
import app.odinsetup.library.LibraryScanner
import app.odinsetup.library.Rename
import app.odinsetup.library.UnreadFile
import app.odinsetup.util.attempt
import java.io.File
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** La bibliothèque : lecture du dossier de jeux, copie gardée, favoris, collections. */
class LibraryFeature(vm: AppViewModel) : Feature(vm) {
    /** Icône d'une appli installée, enregistrée en PNG dans l'appli : elle sert de jaquette aux jeux de « Ports & Natif ». null si elle est illisible. */
    private fun appIconFile(pkg: String): String? = attempt {
        val ctx = context
        val f = File(File(ctx.filesDir, "port_icons").apply { mkdirs() }, "$pkg.png")
        if (f.exists() && f.length() > 0) return@attempt f.absolutePath
        val icon = ctx.packageManager.getApplicationIcon(pkg)
        val size = 256
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, size, size)
        icon.draw(android.graphics.Canvas(bmp))
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        f.absolutePath
    }.getOrNull()

    /** Applis natives installées (ports recompilés, Peanuts Native et ses variantes) présentées comme des jeux de la catégorie « Ports & Natif ». */
    private suspend fun portGames(): Pair<List<Game>, Map<String, String>> {
        val out = mutableListOf<Game>(); val pkgs = linkedMapOf<String, String>()
        fun add(label: String, pkg: String) {
            val path = "/ports/" + label.replace('/', '-') + ".app"
            if (pkgs.values.contains(pkg)) return
            out += Game(path, RomSystems.PORTS, "/ports"); pkgs[path] = pkg
        }
        val entries = attempt { catalogRepo.load().entries.filter { it.installable && it.group == ConsoleGroup.PORTS } }.getOrDefault(emptyList())
        for (e in entries) {
            val pkg = e.packageCandidates.firstOrNull { it in core.installed } ?: continue
            add(e.name.substringBefore(" (").trim(), pkg)
        }
        // Peanuts Native et ses copies (une par jeu converti) : leurs noms de paquet commencent par dev.nxnative / dev.bananative.
        val extra = core.installed.startingWith("dev.nxnative", "dev.bananative").filter { Cmd.validPackage(it) }
        for (p in extra) add("Peanuts Native" + (p.removePrefix("dev.nxnative.android").removePrefix("dev.bananative.android").trim('.').takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: ""), p)
        return out to pkgs
    }

    /** Nombre de lectures de la bibliothèque en cours (dossier de jeux, puis jaquettes et reconnaissance) : tant qu'il y en a une, on n'en lance pas d'autre. */
    private val scans = AtomicInteger(0)

    internal val scanning get() = scans.get() > 0

    private var rescanJob: Job? = null

    /**
     * Relit la bibliothèque après un changement de fichiers (patch, homebrew, port) : tout de suite si rien n'est en cours, sinon dès la fin
     * de la lecture ou de la recherche de jaquettes en cours. Sans cela, une relecture demandée au mauvais moment serait perdue.
     */
    internal fun rescanSoon() {
        rescanJob?.cancel()
        rescanJob = scope.launch {
            var waited = 0
            while ((scanning || state.value.libraryBusy || state.value.coversBusy) && waited++ < 240) delay(500)
            scanLibrary()
        }
    }

    fun scanLibrary() {
        if (scanning || state.value.libraryBusy || state.value.coversBusy) return
        scans.incrementAndGet()
        scope.launch {
            try {
                // Dernière bibliothèque connue : affichée tout de suite, avant même la lecture du dossier de jeux (et même si Shizuku n'est pas prêt).
                if (state.value.library.isEmpty()) restoreSnapshot()
                refreshShizuku()
                if (state.value.shizuku != ShizukuShell.State.READY) {
                    state.update { it.copy(libraryMsg = "Shizuku n'est pas prêt : la bibliothèque en a besoin pour lire ton dossier de jeux" + (if (it.library.isEmpty()) "." else " et pour lancer un jeu.")) }
                    return@launch
                }
                scanNow()
            } finally { scans.decrementAndGet() }
        }
    }

    private var filesGrantTried = false

    /**
     * Lecture directe des fichiers : l'appli se donne, par Shizuku, l'accès « tous les fichiers » d'Android. Elle lit alors elle-même jeux, images et
     * musiques, vite et sans limite de taille. Réglage « Lecture directe des fichiers » coupé : rien n'est demandé et tout passe par Shizuku.
     */
    private suspend fun ensureFileAccess() {
        val wanted = prefs.directFiles
        fileAccess.allowDirect = wanted
        if (wanted && !core.allFilesGranted() && !filesGrantTried) {
            filesGrantTried = true
            val pkg = context.packageName
            attempt { shizuku.exec("appops set --uid $pkg MANAGE_EXTERNAL_STORAGE allow 2>/dev/null; appops set $pkg MANAGE_EXTERNAL_STORAGE allow 2>/dev/null") }
        }
        state.update { it.copy(directFiles = wanted && core.allFilesGranted(), directFilesWanted = wanted) }
    }

    fun openFiche(game: Game) { state.update { it.copy(fiche = game.path) }; if (game.path !in state.value.gameInfos) vm.images.loadGameInfos() }

    fun closeFiche() = state.update { it.copy(fiche = null) }

    /** « Jouer » depuis la fiche : la fiche se ferme, l'insertion se joue, puis le jeu démarre. */
    fun playWithInsert(game: Game) = state.update { it.copy(fiche = null, insertPath = game.path) }

    fun endInsert() = state.update { it.copy(insertPath = null) }

    fun openConsole(system: String) = state.update { it.copy(openSystem = system) }

    /** Ouvre ou ferme la fenêtre « Fichiers compressés ». Une fois lue, le bandeau se retire jusqu'à ce que le nombre de fichiers change. */
    fun showArchives(open: Boolean) {
        if (open) prefs.archivesSeen = state.value.skippedArchives.values.sumOf { it.values.sum() }
        state.update { it.copy(archivesOpen = open, archivesSeen = prefs.archivesSeen) }
    }

    fun consoleOpened() = state.update { it.copy(openSystem = null) }

    fun toggleFinished(game: Game) {
        val now = prefs.finished.let { if (game.path in it) it - game.path else it + game.path }
        prefs.finished = now
        state.update { it.copy(finished = now) }
    }

    fun createCollection(name: String) {
        val n = name.replace('\t', ' ').replace('\n', ' ').trim().take(40)
        if (n.isEmpty() || n in prefs.collections) return
        val now = prefs.collections + (n to emptyList())
        prefs.collections = now
        state.update { it.copy(collections = now) }
    }

    fun deleteCollection(name: String) {
        val now = prefs.collections - name
        prefs.collections = now
        state.update { it.copy(collections = now) }
    }

    fun toggleInCollection(name: String, game: Game) {
        val cur = prefs.collections[name] ?: return
        val now = prefs.collections + (name to (if (game.path in cur) cur - game.path else cur + game.path))
        prefs.collections = now
        state.update { it.copy(collections = now) }
    }

    /** Réglage « Lecture directe des fichiers ». Coupé, l'appli n'utilise plus cet accès ; l'autorisation Android elle-même se retire dans les paramètres du système. */
    fun setDirectFiles(v: Boolean) {
        prefs.directFiles = v
        fileAccess.allowDirect = v
        if (v) filesGrantTried = false
        state.update { it.copy(directFilesWanted = v, directFiles = v && core.allFilesGranted()) }
        if (v && state.value.shizuku == ShizukuShell.State.READY) scope.launch { attempt { ensureFileAccess() } }
    }

    private val snapshotFile get() = File(context.filesDir, "library_snapshot.json")

    /** Garde la bibliothèque telle qu'elle est affichée (jeux, jaquettes, logos, musiques) pour la remontrer instantanément au prochain démarrage. */
    private suspend fun saveSnapshot() {
        val s = state.value
        if (s.library.isEmpty() && s.aside.isEmpty()) return
        withContext(Dispatchers.IO) {
            attempt {
                val json = buildJsonObject {
                    put("root", JsonPrimitive(s.romsRoot))
                    put("games", JsonArray((s.library + s.aside).map { g ->
                        JsonObject(mapOf("p" to JsonPrimitive(g.path), "s" to JsonPrimitive(g.system), "d" to JsonPrimitive(g.dir)))
                    }))
                    for ((name, map) in listOf("covers" to s.covers, "coverUrls" to s.coverUrls, "ports" to s.portPackages, "portIcons" to s.portIcons, "assets" to s.customAssets, "music" to s.musicFiles))
                        put(name, JsonObject(map.mapValues { JsonPrimitive(it.value) }))
                }
                // Écriture en deux temps : un arrêt de l'appli au mauvais moment ne laisse pas un fichier à moitié écrit.
                val tmp = File(snapshotFile.parentFile, snapshotFile.name + ".tmp")
                tmp.writeText(json.toString())
                if (!tmp.renameTo(snapshotFile)) { snapshotFile.delete(); tmp.renameTo(snapshotFile) }
            }
        }
    }

    private suspend fun restoreSnapshot() {
        val root = state.value.romsRoot
        class Snapshot(val games: List<Game>, val maps: Map<String, Map<String, String>>, val images: Map<String, String>, val videos: Map<String, String>, val photos: Map<String, String>)
        val snap = withContext(Dispatchers.IO) {
            attempt {
                if (!snapshotFile.exists()) return@attempt null
                val o = Json.parseToJsonElement(snapshotFile.readText()) as JsonObject
                // Dossier de jeux changé depuis : la copie ne vaut plus rien.
                if ((o["root"] as? JsonPrimitive)?.content != root) return@attempt null
                fun str(e: JsonElement?) = (e as JsonPrimitive).content
                val games = (o["games"] as JsonArray).map { val g = it as JsonObject; Game(str(g["p"]), str(g["s"]), str(g["d"])) }
                if (games.isEmpty()) return@attempt null
                val maps = listOf("covers", "coverUrls", "ports", "portIcons", "assets", "music").associateWith { k ->
                    val m = (o[k] as? JsonObject)?.mapValues { str(it.value) }.orEmpty()
                    // Fichiers de l'appareil (icônes, logos, musiques) : seuls ceux qui existent encore sont repris.
                    if (k == "portIcons" || k == "assets" || k == "music") m.filterValues { f -> File(f).exists() } else m
                }
                Snapshot(games, maps, vm.images.supportDl.saved(games), vm.images.supportDl.savedVideos(games), vm.images.supportDl.consolePhotos())
            }.getOrNull()
        } ?: return
        // Entre-temps une vraie lecture a pu aboutir : elle a priorité.
        if (state.value.library.isNotEmpty() || state.value.romsRoot != root) return
        val (shown, hidden) = splitAside(snap.games)
        val (views, logos) = withContext(Dispatchers.IO) { scanConsoleViews() to vm.images.loadLogos() }
        state.update {
            it.copy(
                library = shown, aside = hidden, consoleViews = views, covers = snap.maps.getValue("covers"), coverUrls = snap.maps.getValue("coverUrls"),
                portPackages = snap.maps.getValue("ports"), portIcons = snap.maps.getValue("portIcons"),
                customAssets = it.customAssets.ifEmpty { snap.maps.getValue("assets") }, musicFiles = it.musicFiles.ifEmpty { snap.maps.getValue("music") },
                supportImages = it.supportImages + snap.images, videos = snap.videos, consolePhotos = snap.photos, consoleLogos = logos,
            )
        }
    }

    /** Lit le dossier de jeux, puis tout ce qui s'affiche avec (applis natives, logos, musiques, images déjà téléchargées, jaquettes). */
    internal suspend fun scanNow() {
        scans.incrementAndGet()
        try { readLibrary() } finally { scans.decrementAndGet() }
    }

    private suspend fun readLibrary() {
        state.update { it.copy(libraryBusy = true, libraryMsg = null) }
        vm.images.forgetSupports()
        var games: List<Game> = emptyList()
        try {
            ensureFileAccess()
            val scanner = LibraryScanner(shizuku, state.value.romsRoot)
            games = scanner.scan()
            var skipped = scanner.skipped
            var unread = scanner.unread
            if (games.isEmpty() && state.value.romsRootOverride == null) {
                // Le dossier par défaut est vide : on essaie les emplacements habituels et on garde celui qui contient des jeux.
                val base = state.value.storageBase
                val best = listOf("$base/Roms", "$base/ROMs", "$base/roms", "$base/Games/Roms", "$base/Gaming/ROMs")
                    .distinct().filter { it != state.value.romsRoot }
                    .map { root -> val sc = LibraryScanner(shizuku, root); Triple(root, sc.scan(), sc) }
                    .maxByOrNull { it.second.size }
                if (best != null && best.second.isNotEmpty()) {
                    games = best.second
                    skipped = best.third.skipped
                    unread = best.third.unread
                    prefs.romsRootOverride = best.first
                    state.update { it.copy(romsRootOverride = best.first) }
                }
            }
            if (games.isEmpty() && state.value.library.any { it.system != RomSystems.PORTS }) {
                // Plus aucun jeu alors qu'on en connaissait : si le dossier lui-même a disparu (carte SD retirée ou pas encore montée), on garde la dernière liste.
                val root = state.value.romsRoot
                val there = attempt { shizuku.exec("[ -d ${Cmd.quote(root)} ] && echo present").output.contains("present") }.getOrDefault(true)
                if (!there) {
                    state.update { it.copy(libraryMsg = "Dossier de jeux introuvable ($root) : carte SD retirée ? La dernière liste connue reste affichée.") }
                    return
                }
            }
            if (games.isNotEmpty()) prefs.startOnLibrary = true
            val (ports, portPkgs) = portGames()
            games = games + ports
            // Plus rien à extraire : la prochaine archive trouvée sera annoncée, même si leur nombre retombe sur l'ancien.
            if (skipped.isEmpty() && prefs.archivesSeen != 0) prefs.archivesSeen = 0
            display(games, portPkgs, skipped, unread, if (games.isEmpty()) "Aucun jeu trouvé dans ${state.value.romsRoot}." else null)
            val assets = attempt { vm.images.loadCustomAssets() }.getOrDefault(emptyMap())
            val views = withContext(Dispatchers.IO) { scanConsoleViews() }
            state.update { it.copy(customAssets = assets, consoleViews = views) }
            if (prefs.musicOn) { val music = attempt { vm.images.loadMusic() }.getOrDefault(emptyMap()); state.update { it.copy(musicFiles = music) } }
            saveSnapshot()
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            state.update { it.copy(libraryMsg = "Erreur : ${e.message}") }
        } finally { state.update { it.copy(libraryBusy = false) } }
        // Jaquettes et reconnaissance par le contenu : en tâche de fond, les jeux sont déjà affichés et jouables.
        if (games.isNotEmpty()) {
            try { vm.images.loadCovers(games); saveSnapshot() } catch (e: CancellationException) { throw e } catch (e: Exception) { state.update { it.copy(libraryMsg = "Erreur : ${e.message}") } }
        }
    }

    /** Tous les jeux de l'appareil, ceux mis de côté compris. */
    internal fun allGames(): List<Game> = state.value.let { it.library + it.aside }

    private fun splitAside(all: List<Game>): Pair<List<Game>, List<Game>> { val away = prefs.aside; return all.partition { it.path !in away } }

    /** Range des jeux hors de la vue (ou les remet). Un jeu mis de côté quitte aussi les favoris ; son fichier et son temps de jeu ne bougent pas. */
    fun setAside(games: List<Game>, away: Boolean) {
        val paths = games.map { it.path }.toSet()
        if (paths.isEmpty()) return
        prefs.aside = if (away) prefs.aside + paths else prefs.aside - paths
        if (away) prefs.favorites = prefs.favorites - paths
        val (visible, hidden) = splitAside(allGames().sortedWith(compareBy({ it.system == RomSystems.PORTS }, { it.system }, { it.title.lowercase() }, { it.disc ?: 0 })))
        state.update { it.copy(library = visible, aside = hidden, favorites = prefs.favorites, libraryMsg = null) }
        scope.launch { saveSnapshot() }
    }

    /** Met des jeux en favori, ou les en retire. */
    fun setFavorites(games: List<Game>, on: Boolean) {
        val paths = games.map { it.path }.toSet()
        prefs.favorites = if (on) prefs.favorites + paths else prefs.favorites - paths
        state.update { it.copy(favorites = prefs.favorites) }
    }

    /** « Ce jeu bugge » : noté par l'utilisateur, affiché dans « À vérifier ». */
    fun toggleProblem(game: Game) = vm.launcher.setProblem(game.path, if (state.value.problems[game.path] == null) "signale" else null)

    fun clearLibraryMsg() = state.update { it.copy(libraryMsg = null) }

    /**
     * Relit le dossier de jeux après une opération sur les fichiers (renommage, isolement) en gardant le message affiché.
     * [moves] : renommages demandés ; pour ceux qui ont réellement eu lieu, images téléchargées, vidéos, favoris et récents suivent le nouveau nom.
     */
    /**
     * Affiche ces jeux avec tout ce que l'appareil garde déjà pour eux (images, vidéos, photos et logos de consoles, icônes des applis natives) :
     * rien n'attend le réseau. Les jeux sont jouables dès cet instant, pendant que musiques et jaquettes arrivent.
     */
    private suspend fun display(games: List<Game>, portPkgs: Map<String, String>, skipped: Map<String, Map<String, Int>>, unread: List<UnreadFile>, msg: String?) {
        val paths = games.mapTo(HashSet()) { it.path }
        val dl = vm.images.supportDl
        val (visible, hidden) = splitAside(games)
        withContext(Dispatchers.IO) {
            val icons = portPkgs.mapNotNull { (path, pkg) -> appIconFile(pkg)?.let { path to it } }.toMap()
            attempt { dl.purgeInvalid() }
            val saved = attempt { dl.saved(games) }.getOrDefault(emptyMap())
            val videos = attempt { dl.savedVideos(games) }.getOrDefault(emptyMap())
            val photos = attempt { dl.consolePhotos() }.getOrDefault(emptyMap())
            val logos = vm.images.loadLogos()
            val inTrash = vm.cleanup.trashBin.stored()
            val undoRename = vm.cleanup.renamer.canUndo(); val restore = vm.cleanup.quarantine.canUndo()
            val seen = prefs.archivesSeen
            state.update {
                it.copy(
                    library = visible, aside = hidden, unread = unread, trash = inTrash, libraryScanned = true, portPackages = portPkgs, portIcons = icons,
                    skippedArchives = skipped, archivesSeen = seen, supportImages = it.supportImages.filterKeys { k -> k in paths } + saved, videos = videos,
                    consolePhotos = photos, consoleLogos = logos, coverUrls = it.coverUrls + icons, canUndoRename = undoRename, canRestoreRoms = restore,
                    libraryMsg = msg, libraryBusy = false,
                )
            }
        }
    }

    internal suspend fun rescanKeepingMessage(moves: List<Rename> = emptyList()) {
        scans.incrementAndGet()
        try {
            val msg = state.value.libraryMsg
            val scanner = LibraryScanner(shizuku, state.value.romsRoot)
            val games = attempt { scanner.scan() }.getOrNull() ?: return
            val paths = games.map { it.path }.toSet()
            val done = moves.filter { it.to in paths && it.from !in paths }
            if (done.isNotEmpty()) attempt { withContext(Dispatchers.IO) { vm.images.supportDl.follow(done.associate { it.from to it.to }) }; withContext(Dispatchers.Main) { followRenames(done) }; vm.cheats.follow(done) }
            val (ports, portPkgs) = attempt { portGames() }.getOrDefault(emptyList<Game>() to emptyMap())
            val all = games + ports
            display(all, portPkgs, scanner.skipped, scanner.unread, msg)
            vm.images.loadCovers(all)
            saveSnapshot()
        } finally { scans.decrementAndGet() }
    }

    /** Ajoute le jeu aux favoris, ou l'en retire. */
    fun toggleFavorite(game: Game) {
        val now = prefs.favorites.let { if (game.path in it) it - game.path else it + game.path }
        prefs.favorites = now
        state.update { it.copy(favorites = now) }
    }

    internal fun noteRecent(game: Game) {
        val now = (listOf(game.path) + prefs.recents.filter { it != game.path }).take(24)
        prefs.recents = now
        state.update { it.copy(recents = now) }
    }

    /** Après un renommage : favoris et récents suivent le nouveau nom du fichier. */
    private fun followRenames(moves: List<Rename>) {
        val map = moves.associate { it.from to it.to }
        if (map.isEmpty()) return
        val fav = prefs.favorites.map { map[it] ?: it }.toSet()
        val rec = prefs.recents.map { map[it] ?: it }
        val totals = prefs.playTotals.mapKeys { map[it.key] ?: it.key }
        val counts = prefs.playCounts.mapKeys { map[it.key] ?: it.key }
        val lastMap = prefs.playLast.mapKeys { map[it.key] ?: it.key }
        val fin = prefs.finished.map { map[it] ?: it }.toSet()
        val cols = prefs.collections.mapValues { e -> e.value.map { map[it] ?: it } }
        prefs.aside = prefs.aside.map { map[it] ?: it }.toSet()
        prefs.problems = prefs.problems.mapKeys { map[it.key] ?: it.key }
        prefs.playLog = prefs.playLog.mapKeys { (k, _) -> k.first to (map[k.second] ?: k.second) }
        state.update { it.copy(problems = prefs.problems, playLog = prefs.playLog) }
        prefs.playTotals = totals; prefs.playCounts = counts; prefs.playLast = lastMap; prefs.finished = fin; prefs.collections = cols
        state.update { it.copy(playTotals = totals, playCounts = counts, playLast = lastMap, finished = fin, collections = cols, gameInfos = it.gameInfos.mapKeys { e -> map[e.key] ?: e.key }) }
        prefs.favorites = fav; prefs.recents = rec
        // L'émulateur choisi, le jeu resté ouvert, le homebrew installé et la copie patchée suivent aussi le nouveau nom.
        val emu = state.value.gameEmu.mapKeys { map[it.key] ?: it.key }
        val open = state.value.openGames.mapValues { map[it.value] ?: it.value }
        val hb = state.value.hbInstalled.mapValues { map[it.value] ?: it.value }
        val patched = state.value.patched.mapKeys { map[it.key] ?: it.key }
        saveMap("game_emu", emu); saveMap("homebrew", hb); saveMap("patched", patched); prefs.openGames = open
        state.update { it.copy(favorites = fav, recents = rec, gameEmu = emu, openGames = open, hbInstalled = hb, patched = patched) }
    }

    /** Petit journal du mode console (consoles ouvertes, gestes de lancement) : pas de noms de jeux, repris par le diagnostic. */
    fun noteFrontEnd(line: String) {
        core.writeLater {
            val f = File(context.filesDir, "frontend.log")
            val old = if (f.exists()) f.readLines().takeLast(40) else emptyList()
            f.writeText((old + "${java.text.SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(Date())} $line").joinToString("\n"))
        }
    }
}
