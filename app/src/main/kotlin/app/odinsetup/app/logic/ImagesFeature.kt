package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.catalog.Http
import app.odinsetup.library.ContentIdentifier
import app.odinsetup.library.CoverRepository
import app.odinsetup.library.DiscIdentifier
import app.odinsetup.library.FormatProbe
import app.odinsetup.library.Game
import app.odinsetup.library.PeanutsCompat
import app.odinsetup.library.PeanutsCompatRepository
import app.odinsetup.library.RomCheck
import app.odinsetup.library.ScreenScraper
import app.odinsetup.library.ScreenScraperLogin
import app.odinsetup.library.ShellLines
import app.odinsetup.library.SteamGridCovers
import app.odinsetup.library.SupportDownloader
import app.odinsetup.util.attempt
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Tout ce qui habille les jeux : jaquettes, reconnaissance, supports, vidéos, logos, musiques. */
class ImagesFeature(vm: AppViewModel) : Feature(vm) {
    /** Logos des consoles : ceux de ScreenScraper, remplacés par les images que l'utilisateur pose dans OdinSetup/Assets/Logos (gb.png, switch.png…). */
    internal fun loadLogos(): Map<String, String> {
        val base = attempt { supportDl.consoleLogos() }.getOrDefault(emptyMap())
        val own = attempt {
            File("/storage/emulated/0/OdinSetup/Assets/Logos").listFiles()
                ?.filter { it.isFile && it.extension.lowercase() in setOf("png", "webp", "jpg", "jpeg") }
                ?.associate { it.nameWithoutExtension.lowercase() to it.absolutePath }
        }.getOrNull().orEmpty()
        return base + own
    }

    private var logosTried = false

    /** Télécharge sans rien demander les logos des consoles qui manquent (une fois par ouverture de l'appli), si le compte ScreenScraper est rempli. */
    fun ensureLogos() {
        val u = state.value
        if (logosTried || u.ssBusy || prefs.ssDevId.isBlank() || prefs.ssDevPass.isBlank()) return
        val systems = u.library.map { it.system }.toSet()
        if (systems.none { it !in u.consoleLogos && ScreenScraper.systemIds.containsKey(it) }) return
        logosTried = true
        scope.launch {
            val login = ScreenScraperLogin(prefs.ssDevId, prefs.ssDevPass, prefs.ssUser, prefs.ssPass)
            attempt { withContext(Dispatchers.IO) { supportDl.downloadConsoles(login, systems, photos = false) } }
            state.update { it.copy(consoleLogos = loadLogos()) }
        }
    }

    /**
     * Lit /storage/emulated/0/OdinSetup/Assets (logos .svg, textures .png/.jpg/.webp, ≤ 5 Mo) et les copie dans l'appli.
     * « <console>.svg » = logo du ruban ; « <console>_cartouche.png », « <console>_boitier.png », « <console>_disque.png » = textures de cartouche, de boîtier et de disque de cette console.
     */
    internal suspend fun loadCustomAssets(): Map<String, String> = withContext(Dispatchers.IO) {
        val dir = "${state.value.storageBase}/OdinSetup/Assets"
        if (!Cmd.validPath(dir)) return@withContext emptyMap()
        val out = File(context.filesDir, "custom_assets").apply { mkdirs() }
        // Ce qui a déjà été copié (fichier d'origine, taille, date) : seuls les fichiers nouveaux ou modifiés sont recopiés, le démarrage est bien plus rapide.
        val manifest = File(out, "manifest.tsv")
        val known = HashMap<String, Triple<Long, Long, String>>()
        attempt { manifest.readLines().forEach { l -> val p = l.split('\t'); if (p.size == 4) known[p[0]] = Triple(p[1].toLong(), p[2].toLong(), p[3]) } }
        val keep = HashMap<String, Triple<Long, Long, String>>()
        val result = linkedMapOf<String, String>()
        suspend fun take(source: String, size: Long, mtime: Long, localName: String): String? {
            val f = File(out, localName)
            val old = known[source]
            if (old != null && old.first == size && old.second == mtime && old.third == localName && f.length() == size) { keep[source] = old; return f.absolutePath }
            if (!fileAccess.copyTo(source, f, 8_000_000)) return null
            keep[source] = Triple(size, mtime, localName)
            return f.absolutePath
        }
        val files = attempt { fileAccess.list(dir) }.getOrDefault(emptyList())
        // Les .webp animés passent en dernier : ils remplacent un logo fixe de la même console.
        for ((n, size, mtime) in files.sortedBy { if (it.first.substringAfterLast('.', "").lowercase() == "webp") 1 else 0 }.take(200)) {
            val ext = n.substringAfterLast('.', "").lowercase()
            if (ext !in setOf("svg", "png", "jpg", "jpeg", "webp") || !Regex("[A-Za-z0-9 _.()%+-]+").matches(n) || size <= 0 || size > 8_000_000) continue
            val base = n.substringBeforeLast('.').lowercase()
            // Pack « Icons webP » : « gb 24fps_12 frames… » → « gb » ; alias de console (ps1 → psx, 3ds → n3ds…).
            val key0 = base.substringBefore(" 24fps").replace(' ', '_')
            val key = packAliases[key0] ?: key0
            attempt { take("$dir/$n", size, mtime, "$key.$ext") }.getOrNull()?.let { result[key] = it }
        }
        // Overlays de supports (pack « retro-media-overlay », CC BY-NC-SA, à copier soi-même dans OdinSetup/Assets/overlays) : un par console.
        val overlays = attempt { fileAccess.list("$dir/overlays") }.getOrDefault(emptyList()).associateBy { it.first }
        for ((system, ov) in OverlayTable.all) {
            val f = overlays[ov.file] ?: continue
            attempt { take("$dir/overlays/${ov.file}", f.second, f.third, "overlay_$system.png") }.getOrNull()?.let { result["overlay:$system"] = it }
        }
        // Ménage : copies qui ne correspondent plus à rien dans OdinSetup/Assets.
        val used = keep.values.map { it.third }.toSet() + manifest.name
        out.listFiles()?.forEach { if (it.name !in used) it.delete() }
        attempt { manifest.writeText(keep.entries.joinToString("\n") { (k, v) -> "$k\t${v.first}\t${v.second}\t${v.third}" }) }
        result
    }

    /**
     * Musiques d'ambiance fournies par l'utilisateur : fichiers audio de OdinSetup/Musique (ou Gaming/Musique), nommés d'après la console
     * (« gba.mp3 », « ps1.ogg »…) ; « menu » pour l'écran des consoles. Rien n'est fourni avec l'appli.
     */
    internal suspend fun loadMusic(): Map<String, String> = withContext(Dispatchers.IO) {
        val s = state.value
        val out = linkedMapOf<String, String>()
        val local = File(context.filesDir, "music").apply { mkdirs() }
        val used = HashSet<String>()
        for (dir in listOf("${s.storageBase}/OdinSetup/Musique", "${s.gamingRoot}/Musique", "${s.storageBase}/OdinSetup/Music")) {
            if (!Cmd.validPath(dir)) continue
            for ((n, size, mtime) in attempt { fileAccess.list(dir) }.getOrDefault(emptyList())) {
                val ext = n.substringAfterLast('.', "").lowercase()
                if (ext !in setOf("mp3", "ogg", "m4a", "opus", "flac", "wav", "aac") || size <= 0 || size > 60_000_000) continue
                val base = n.substringBeforeLast('.').lowercase().filter { it.isLetterOrDigit() }
                val key = when (base) {
                    "menu", "accueil", "consoles", "home" -> "menu"
                    "favoris", "favorites" -> "favoris"
                    "recents", "recent" -> "recents"
                    "ports", "natif" -> RomSystems.PORTS
                    else -> packAliases[base] ?: continue
                }
                if (key in out) continue
                val path = "$dir/$n"
                if (fileAccess.direct(path)) { out[key] = path; continue }
                // Pas d'accès direct : copie dans l'appli (une fois ; refaite seulement si le fichier change).
                val f = File(local, "$key-$size-$mtime.$ext")
                if (f.length() == size || attempt { fileAccess.copyTo(path, f, 60_000_000) }.getOrDefault(false)) { out[key] = f.absolutePath; used += f.name }
            }
        }
        local.listFiles()?.forEach { if (it.name !in used) it.delete() }
        android.util.Log.i("OdinMedia", "musiques trouvées : ${out.keys.joinToString()}")
        out
    }

    private val packAliases: Map<String, String> = mapOf(
        "nes" to "nes", "famicom" to "nes", "snes" to "snes", "sfc" to "snes", "superfamicom" to "snes", "n64" to "n64", "nintendo64" to "n64",
        "gc" to "gc", "gamecube" to "gc", "ngc" to "gc", "wii" to "wii", "wiiu" to "wiiu", "switch" to "switch", "gb" to "gb", "gameboy" to "gb",
        "gbc" to "gbc", "gameboycolor" to "gbc", "gba" to "gba", "gameboyadvance" to "gba", "nds" to "nds", "ds" to "nds", "3ds" to "n3ds", "n3ds" to "n3ds",
        "psx" to "psx", "ps1" to "psx", "playstation" to "psx", "ps2" to "ps2", "playstation2" to "ps2", "psp" to "psp", "vita" to "psvita", "psvita" to "psvita",
        "megadrive" to "megadrive", "genesis" to "megadrive", "dreamcast" to "dreamcast", "saturn" to "saturn", "arcade" to "arcade", "fbneo" to "arcade", "mame" to "arcade",
        "pcengine" to "pcengine", "tg16" to "pcengine", "turbografx16" to "pcengine", "mastersystem" to "mastersystem", "sms" to "mastersystem", "gamegear" to "gamegear",
        "32x" to "sega32x", "sega32x" to "sega32x", "segacd" to "segacd", "megacd" to "segacd", "ps3" to "ps3", "playstation3" to "ps3",
        "xbox" to "xbox", "xbox360" to "xbox360",
    )

    /**
     * Télécharge, sur demande, un .zip d'icônes de consoles (GitHub uniquement) et en extrait les logos .svg/.png dont le nom correspond à une console,
     * vers OdinSetup/Assets/<console>.<ext>. Rien n'est embarqué dans l'APK ; les fichiers déjà présents ne sont pas écrasés.
     */
    fun downloadIconPack(url: String) {
        val u = url.trim()
        val host = attempt { URI(u).host.orEmpty().lowercase() }.getOrDefault("")
        if (!u.startsWith("https://") || host !in setOf("github.com", "codeload.github.com")) {
            state.update { it.copy(iconPackMsg = "Adresse refusée : un lien https://github.com/… vers une archive .zip est attendu.") }; return
        }
        if (state.value.iconPackBusy) return
        state.update { it.copy(iconPackBusy = true, iconPackMsg = "Téléchargement…") }
        scope.launch {
            val tmpDir = File(context.cacheDir, "iconpack").apply { deleteRecursively(); mkdirs() }
            try {
                val zip = File(tmpDir, "pack.zip")
                withContext(Dispatchers.IO) {
                    client.newCall(okhttp3.Request.Builder().url(u).header("User-Agent", Http.USER_AGENT).build()).execute().use { r ->
                        require(r.isSuccessful) { "HTTP ${r.code}" }
                        require(r.request.url.host in setOf("github.com", "codeload.github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")) { "redirection refusée" }
                        val body = r.body ?: error("réponse vide")
                        require(body.contentLength() <= 150_000_000L) { "archive trop grosse (> 150 Mo)" }
                        zip.outputStream().use { o -> body.byteStream().copyTo(o) }
                    }
                }
                state.update { it.copy(iconPackMsg = "Extraction des logos…") }
                val chosen = linkedMapOf<String, Pair<String, ByteArray>>()   // console → (extension, octets)
                withContext(Dispatchers.IO) {
                    ZipInputStream(zip.inputStream().buffered()).use { zin ->
                        var e = zin.nextEntry
                        while (e != null) {
                            val parts = e.name.lowercase().split('/')
                            val file = parts.last(); val ext = file.substringAfterLast('.', "")
                            if (!e.isDirectory && ext in setOf("svg", "png")) {
                                val base = file.substringBeforeLast('.')
                                val name = (if (base in setOf("logo", "system", "console", "icon") && parts.size >= 2) parts[parts.size - 2] else base).filter { it.isLetterOrDigit() }
                                val key = packAliases[name]
                                if (key != null) {
                                    val bos = ByteArrayOutputStream(); val buf = ByteArray(8192); var total = 0
                                    while (total <= 5_000_000) { val n = zin.read(buf); if (n <= 0) break; bos.write(buf, 0, n); total += n }
                                    val bytes = bos.toByteArray()
                                    val old = chosen[key]
                                    if (bytes.size <= 5_000_000 && (old == null || (ext == "svg" && old.first == "png"))) chosen[key] = ext to bytes
                                }
                            }
                            e = zin.nextEntry
                        }
                    }
                }
                val dir = "${state.value.storageBase}/OdinSetup/Assets"
                shizuku.exec("mkdir -p ${Cmd.quote(dir)}")
                var written = 0; var kept = 0
                for ((key, v) in chosen) {
                    val dest = "$dir/$key.${v.first}"
                    if (!Cmd.validPath(dest)) continue
                    if (shizuku.exec("[ -e ${Cmd.quote(dest)} ] && echo Y").output.contains("Y")) { kept++; continue }
                    val f = File(tmpDir, "$key.${v.first}").apply { writeBytes(v.second) }
                    if (shizuku.exec("cat > ${Cmd.quote(dest)}", stdin = f).ok) written++
                }
                val assets = loadCustomAssets()
                state.update { it.copy(customAssets = assets, iconPackMsg = if (chosen.isEmpty()) "Aucun logo de console reconnu dans cette archive." else "$written logo(s) installé(s), $kept déjà présent(s) laissé(s) en place. Ouvre « Ma Bibliothèque » pour les voir.") }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                state.update { it.copy(iconPackMsg = "Échec : ${e.message}") }
            } finally { tmpDir.deleteRecursively(); state.update { it.copy(iconPackBusy = false) } }
        }
    }

    private val coverRepo by lazy { CoverRepository(http, File(context.filesDir, "covers")) }

    internal val identifier by lazy { ContentIdentifier(shizuku, http, File(context.filesDir, "covers"), fileAccess) }

    private val peanutsRepo by lazy { PeanutsCompatRepository(http, File(context.filesDir, "covers")) }

    internal val steamGrid by lazy { SteamGridCovers(http, { prefs.steamGridKey }, File(context.filesDir, "covers/steamgriddb.tsv")) }

    internal suspend fun loadCovers(games: List<Game>) {
        state.update { it.copy(coversBusy = true) }
        try {
            val byName = withContext(Dispatchers.IO) { coverRepo.match(games) }
            state.update { it.copy(covers = byName) }
            // Reconnaissance par le contenu du fichier : plus fiable que le nom, elle prend le dessus quand les deux diffèrent.
            val byContent = attempt {
                withContext(Dispatchers.IO) {
                    // Chaque reconnaissance est indépendante : si l'une échoue, l'autre sert quand même.
                    val ids = try {
                        identifier.identify(games, nameGuess = { byName[it.path] }) { d, t -> state.update { it.copy(identifyPercent = if (t == 0 || d >= t) null else d * 100 / t) } }
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyMap() }
                    // Jeux sur disque : numéro de série lu dans le fichier, puis nom officiel (listes Redump). Le nom du fichier ne compte pas.
                    val discs = try {
                        discIdentifier.identify(games) { d, t -> state.update { it.copy(identifyPercent = if (t == 0 || d >= t) null else d * 100 / t) } }
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                    discChecks = discs?.checks.orEmpty()
                    discSerials = discs?.serials.orEmpty()
                    coverRepo.resolve(games, ids + discs?.names.orEmpty())
                }
            }.getOrDefault(emptyMap())
            // Consoles sans liste officielle (Switch, 3DS, Wii U, PS3, Xbox) : quelques octets disent si le fichier est bien ce qu'il annonce.
            val quick = attempt { FormatProbe.identify(games, fileAccess) }.getOrDefault(emptyMap())
            state.update { it.copy(identifyPercent = null, romChecks = identifier.checks + discChecks + quick) }
            val covers = byName + byContent
            state.update { it.copy(covers = covers, contentMatched = byContent.size) }
            // Jeux Switch : compatibilité avec la liste officielle de Peanuts Native (copie gardée si pas de réseau).
            attempt {
                val list = withContext(Dispatchers.IO) { peanutsRepo.load() }
                state.update { it.copy(peanutsBadges = PeanutsCompat.badges(games, list), peanutsListSize = list.size) }
            }
            // SteamGridDB en complément, seulement pour les jeux restés sans jaquette (Switch, noms inconnus de libretro).
            val missing = games.filter { it.path !in covers && it.system != RomSystems.PORTS }
            val urls = withContext(Dispatchers.IO) { steamGrid.match(missing) }
            // Jeux de « Ports & Natif » : l'icône de l'appli sert de jaquette.
            // Jaquette de secours choisie par l'utilisateur (OdinSetup/Assets/jaquette_defaut.png) pour les jeux restés sans jaquette.
            val def = withContext(Dispatchers.IO) { File("${state.value.storageBase}/OdinSetup/Assets/jaquette_defaut.png").takeIf { it.isFile && it.canRead() }?.path }
            val fallback = if (def == null) emptyMap() else games.filter { g -> g.path !in covers && g.path !in urls && g.system != RomSystems.PORTS }.associate { g -> g.path to def }
            state.update { it.copy(coverUrls = fallback + urls + it.portIcons) }
        } finally { state.update { it.copy(coversBusy = false) } }
    }

    /** Dernière jaquette qui n'a pas pu s'afficher : gardée pour le diagnostic (sans nom de jeu). */
    @Volatile internal var coverErrors = 0
    @Volatile internal var lastCoverError = ""
    @Volatile private var supportIndex: Map<String, List<String>>? = null

    private val supportLock = Mutex()

    private val supportMissing: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Jeux déjà cherchés parmi les images téléchargées depuis la dernière lecture de la bibliothèque. */
    private val supportChecked: MutableSet<String> = ConcurrentHashMap.newKeySet()

    internal val discIdentifier by lazy { DiscIdentifier(fileAccess, http, File(context.filesDir, "covers")) }

    /** Résultats de la lecture des disques au dernier passage : verdicts et numéros de série (chemin du jeu → valeur). */
    @Volatile private var discChecks: Map<String, RomCheck> = emptyMap()
    @Volatile private var discSerials: Map<String, String> = emptyMap()

    fun setDlSupports(v: Boolean) { prefs.dlSupports = v; state.update { it.copy(dlSupports = v) } }

    fun setDlConsoles(v: Boolean) { prefs.dlConsoles = v; state.update { it.copy(dlConsoles = v) } }

    fun finishWelcome() { prefs.libraryWelcomed = true; state.update { it.copy(libraryWelcomed = true) } }

    fun setDlVideos(v: Boolean) { prefs.dlVideos = v; state.update { it.copy(dlVideos = v) } }

    fun setDlInfos(v: Boolean) { prefs.dlInfos = v; state.update { it.copy(dlInfos = v) } }

    fun setDlTitles(v: Boolean) { prefs.dlTitles = v; state.update { it.copy(dlTitles = v) } }

    /** Écran-titre du jeu, s'il a été téléchargé : c'est lui que l'écran de la console affiche pendant l'insertion. */
    fun titleShot(game: Game): String? = attempt { supportDl.titleFile(game)?.absolutePath }.getOrNull()

    /** Relit les fiches des jeux gardées sur l'appareil (quelques lignes de texte par jeu). */
    fun loadGameInfos() {
        scope.launch {
            val games = state.value.library
            val map = withContext(Dispatchers.IO) { attempt { supportDl.infos(games) }.getOrDefault(emptyMap()) }
            state.update { it.copy(gameInfos = map) }
        }
    }

    fun setPreviewMode(v: String) { prefs.previewMode = v; state.update { it.copy(previewMode = v) } }

    fun setMusicOn(v: Boolean) {
        prefs.musicOn = v; state.update { it.copy(musicOn = v) }
        if (v && state.value.musicFiles.isEmpty() && state.value.shizuku == ShizukuShell.State.READY) scope.launch { val music = attempt { loadMusic() }.getOrDefault(emptyMap()); state.update { it.copy(musicFiles = music) } }
    }

    fun refreshImagesCache() {
        state.update { it.copy(libraryWelcomed = prefs.libraryWelcomed, dlSupports = prefs.dlSupports, dlConsoles = prefs.dlConsoles, dlVideos = prefs.dlVideos, dlInfos = prefs.dlInfos, dlTitles = prefs.dlTitles) }
        // Le dossier peut contenir des milliers de fichiers : la place utilisée est comptée hors du fil de l'écran.
        scope.launch {
            val ko = withContext(Dispatchers.IO) { (imagesDir().listFiles()?.sumOf { it.length() } ?: 0L) / 1024 }
            state.update { it.copy(imagesCacheKo = ko) }
        }
    }

    /** Efface les supports et photos téléchargés puis les retélécharge tous. Les vidéos, plus lourdes, sont gardées. */
    fun redownloadAllImages() {
        if (state.value.ssBusy) return
        state.update { it.copy(ssBusy = true, ssMsg = "Suppression des images…") }
        scope.launch {
            withContext(Dispatchers.IO) { attempt { supportDl.clear(videos = false) } }
            supportMissing.clear(); supportChecked.clear()
            state.update { it.copy(supportImages = emptyMap(), consolePhotos = emptyMap(), consoleLogos = loadLogos(), ssBusy = false) }
            refreshImagesCache()
            downloadSupports()
        }
    }

    /** Efface les vidéos d'aperçu téléchargées (pour récupérer de la place). */
    fun deleteVideos() {
        if (state.value.ssBusy) return
        state.update { it.copy(videos = emptyMap()) }
        scope.launch {
            withContext(Dispatchers.IO) {
                attempt { imagesDir().listFiles()?.forEach { if (it.name.startsWith("v_") || it.name == "missing_video.txt") it.delete() } }
            }
            refreshImagesCache()
        }
    }

    val ssDevId get() = prefs.ssDevId

    val ssDevPass get() = prefs.ssDevPass

    val ssUser get() = prefs.ssUser

    val ssPass get() = prefs.ssPass

    fun setSsDevId(v: String) { prefs.ssDevId = v }

    fun setSsDevPass(v: String) { prefs.ssDevPass = v }

    fun setSsUser(v: String) { prefs.ssUser = v }

    fun setSsPass(v: String) { prefs.ssPass = v }

    /** Une nouvelle lecture commence : les images qui manquaient sont cherchées de nouveau. */
    internal fun forgetSupports() { supportIndex = null; supportMissing.clear(); supportChecked.clear() }

    internal val supportDl by lazy { SupportDownloader(http, File(context.filesDir, "supports_ss")) }

    private var ssJob: Job? = null

    /** Arrête le téléchargement ScreenScraper en cours ; tout ce qui est déjà téléchargé est gardé, et il reprendra là où il en était. */
    fun stopDownload() {
        if (!state.value.ssBusy) return
        ssJob?.cancel()
        state.update { it.copy(ssMsg = "Téléchargement arrêté : ce qui est déjà sur l'appareil est gardé. « Récupérer ce qui manque » reprend la suite.") }
    }

    /** Télécharge depuis ScreenScraper ce qui manque : supports (vrais disques / cartouches), vidéos d'aperçu et photos de consoles, selon les réglages. */
    fun downloadSupports(retryMissing: Boolean = false) {
        if (state.value.ssBusy) return
        val login = ScreenScraperLogin(prefs.ssDevId, prefs.ssDevPass, prefs.ssUser, prefs.ssPass)
        if (!login.ready) { state.update { it.copy(ssMsg = "Renseigne d'abord l'identifiant et le mot de passe développeur ScreenScraper.") }; return }
        ssJob = scope.launch {
            state.update { it.copy(ssBusy = true, ssMsg = "Préparation…") }
            try {
                // Bouton pressé depuis Réglages sans avoir ouvert la bibliothèque : on la lit d'abord.
                if ((state.value.library.isEmpty() || !state.value.libraryScanned) && !vm.library.scanning && !state.value.libraryBusy && !state.value.coversBusy) {
                    refreshShizuku()
                    if (state.value.shizuku == ShizukuShell.State.READY) {
                        state.update { it.copy(ssMsg = "Lecture de ta bibliothèque…") }
                        vm.library.scanNow()
                    }
                }
                // Noms officiels, empreintes et numéros de série servent à retrouver les jeux : on attend la fin de leur reconnaissance.
                state.update { it.copy(ssMsg = "Reconnaissance des jeux…") }
                withTimeoutOrNull(600_000) { while (vm.library.scanning || state.value.coversBusy || state.value.libraryBusy) delay(250) }
                val games = state.value.library
                if (games.isEmpty()) { state.update { it.copy(ssMsg = "Aucun jeu dans la bibliothèque : ouvre d'abord « Ma Bibliothèque » (Shizuku doit être prêt).") }; return@launch }
                // Lectures du disque (des milliers de petits fichiers) hors du fil de l'écran.
                class Ready(val bad: Int, val hashes: Map<String, Pair<Long, List<String>>>, val images: Map<String, String>, val videos: Map<String, String>, val kept: Map<String, String>)
                val shownNow = state.value.supportImages
                val ready = withContext(Dispatchers.IO) {
                    if (retryMissing) supportDl.forgetMisses()
                    val bad = supportDl.purgeInvalid()
                    Ready(bad, attempt { identifier.knownHashes() }.getOrDefault(emptyMap()), supportDl.saved(games), supportDl.savedVideos(games), shownNow.filterValues { f -> File(f).exists() })
                }
                val bad = ready.bad
                val hashes = ready.hashes
                state.update { it.copy(supportImages = it.supportImages.filterKeys { k -> k in ready.kept } + ready.images, videos = ready.videos) }
                val report = supportDl.run(
                    login, games, have = { it.path in state.value.supportImages },
                    onProgress = { n, t -> state.update { s -> s.copy(ssMsg = "Téléchargement : jeu $n sur $t") } },
                    onFile = { g, f -> state.update { s -> s.copy(supportImages = s.supportImages + (g.path to f.absolutePath)) } },
                    altName = { state.value.covers[it.path] }, hashOf = { hashes[it.path] }, serialOf = { discSerials[it.path] },
                    wantSupports = prefs.dlSupports, wantVideos = prefs.dlVideos,
                    onVideo = { g, f -> state.update { s -> s.copy(videos = s.videos + (g.path to f.absolutePath)) } },
                    wantInfos = prefs.dlInfos, onInfo = { g, i -> state.update { s -> s.copy(gameInfos = s.gameInfos + (g.path to i)) } },
                    wantTitles = prefs.dlTitles,
                )
                // Photos des consoles (une fois par console), seulement si ScreenScraper n'a pas demandé d'arrêter.
                val consoles = if (report.stopped == null && prefs.dlConsoles) {
                    state.update { it.copy(ssMsg = "Téléchargement des photos de consoles…") }
                    attempt { supportDl.downloadConsoles(login, games.map { it.system }.toSet()) }.getOrDefault("consoles : erreur")
                } else null
                state.update { it.copy(consolePhotos = supportDl.consolePhotos(), consoleLogos = loadLogos()) }
                val msg = buildString {
                    if (report.total == 0 && report.stopped == null && (prefs.dlSupports || prefs.dlVideos || prefs.dlInfos || prefs.dlTitles)) append("Jeux : rien de nouveau à télécharger, tout ce qui existe est déjà sur l'appareil.")
                    else {
                        if (prefs.dlSupports) append("${report.downloaded} support(s) téléchargé(s), ${report.notFound} jeu(x) sans support chez ScreenScraper.")
                        if (prefs.dlVideos) append(" ${report.videos} vidéo(s) téléchargée(s), ${report.videosMissing} jeu(x) sans vidéo.")
                        if (prefs.dlInfos && report.infos > 0) append(" ${report.infos} fiche(s) de jeu gardée(s).")
                        if (report.titles > 0) append(" ${report.titles} écran(s)-titre(s).")
                    }
                    if (report.missBySystem.isNotEmpty()) append(" Sans support par console : " + report.missBySystem.entries.joinToString(", ") { "${it.key} ${it.value}" } + ".")
                    consoles?.let { append(" Photos de $it.") }
                    if (bad > 0) append(" $bad fichier(s) invalide(s) supprimé(s) et redemandé(s).")
                    report.stopped?.let { append(" Arrêt : $it (${report.done}/${report.total} traités).") }
                    if (isBlank()) append("Rien à télécharger : coche au moins un type d'image.")
                }.trim()
                state.update { it.copy(ssMsg = msg) }
                vm.library.noteFrontEnd("ScreenScraper : $msg")
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                state.update { it.copy(ssMsg = "Erreur : ${e.message}") }
            } finally {
                state.update { it.copy(ssBusy = false) }
                refreshImagesCache()
            }
        }
    }

    fun setSupportsDir(v: String) { prefs.supportsDir = v; state.update { it.copy(supportsDir = v) } }

    /** Index « nom de ROM → images de supports » : seuls les dossiers dont un segment parle de support / physicalmedia / cartouche / disque comptent (pas les jaquettes ni les captures). */
    private suspend fun buildSupportIndex(): Map<String, List<String>> {
        val base = state.value.storageBase
        val roots = listOf("$base/${prefs.supportsDir.trim('/')}", "$base/ES-DE/downloaded_media").filter { Cmd.validPath(it) }
        val out = HashMap<String, MutableList<String>>()
        for (r in roots) {
            val lines = attempt { ShellLines.of(shizuku, "find ${Cmd.quote(r)} -type f \\( -iname '*.png' -o -iname '*.webp' -o -iname '*.jpg' \\) 2>/dev/null", 30000) }.getOrDefault(emptyList())
            for (l in lines.asSequence().map { it.trim() }.filter { it.startsWith("/") }.take(30000)) {
                val parts = l.lowercase().split('/')
                val dirs = parts.dropLast(1)
                if (dirs.none { it.contains("support") || it.contains("physical") || it == "cart" || it == "cartridge" || it == "cartridges" || it == "disc" || it == "discs" }) continue
                out.getOrPut(parts.last().substringBeforeLast('.')) { mutableListOf() }.add(l)
            }
        }
        return out
    }

    /** Cherche (ou re-cherche) les images de supports et dit combien ont été trouvées. */
    fun refreshSupports() {
        scope.launch {
            supportLock.withLock {
                supportMissing.clear(); supportChecked.clear(); supportIndex = null
                // Les images téléchargées depuis ScreenScraper restent affichées ; seules celles du dossier de l'utilisateur sont recherchées à nouveau.
                val downloaded = attempt { supportDl.saved(state.value.library) }.getOrDefault(emptyMap())
                state.update { it.copy(supportImages = downloaded, supportsMsg = "Recherche des images…") }
                if (state.value.shizuku != ShizukuShell.State.READY) { state.update { it.copy(supportsMsg = "Shizuku n'est pas prêt.") }; return@withLock }
                val idx = buildSupportIndex(); supportIndex = idx
                state.update { it.copy(supportsMsg = "${idx.values.sumOf { v -> v.size }} image(s) de support trouvée(s) dans « ${prefs.supportsDir} » et ES-DE/downloaded_media.") }
            }
        }
    }

    /** Copie dans l'appli les images de supports des jeux demandés (à la demande, quelques-uns à la fois). */
    fun loadSupports(games: List<Game>) {
        if (games.isEmpty()) return
        // Images téléchargées depuis ScreenScraper : dans les fichiers de l'appli, pas besoin de Shizuku ni du dossier Supports.
        // Chaque jeu n'est cherché sur le disque qu'une fois par lecture de la bibliothèque : cette fonction est appelée à chaque défilement.
        val have = state.value.supportImages
        val fresh = games.filter { it.path !in have && supportChecked.add(it.path) }
        if (fresh.isEmpty() && games.all { it.path in have || it.path in supportMissing }) return
        scope.launch(Dispatchers.IO) {
            val saved = if (fresh.isEmpty()) emptyMap() else supportDl.saved(fresh)
            if (saved.isNotEmpty()) state.update { it.copy(supportImages = it.supportImages + saved) }
            if (state.value.shizuku != ShizukuShell.State.READY || games.all { it.path in state.value.supportImages || it.path in supportMissing }) return@launch
            supportLock.withLock {
                val idx = supportIndex ?: buildSupportIndex().also { supportIndex = it }
                if (idx.isEmpty()) return@withLock
                val dir = File(context.filesDir, "supports").apply { mkdirs() }
                for (g in games) {
                    if (g.path in state.value.supportImages || g.path in supportMissing) continue
                    val saved = supportDl.fileFor(g)
                    if (saved != null) { state.update { it.copy(supportImages = it.supportImages + (g.path to saved.absolutePath)) }; continue }
                    val stem = g.path.substringAfterLast('/').substringBeforeLast('.').lowercase()
                    val cands = idx[stem].orEmpty()
                    val folder = g.dir.substringAfterLast('/').lowercase()
                    val pick = cands.firstOrNull { "/$folder/" in it.lowercase() } ?: cands.firstOrNull()
                    if (pick == null) { supportMissing.add(g.path); continue }
                    val f = File(dir, "${pick.hashCode().toString(16)}.${pick.substringAfterLast('.', "png").lowercase()}")
                    if (!f.exists()) {
                        // Copie directe si l'appli lit le stockage, sinon par morceaux à travers Shizuku (les grosses images passent aussi).
                        val copied = attempt { fileAccess.copyTo(pick, f, 8_000_000) }.getOrDefault(false)
                        if (!copied) { supportMissing.add(g.path); continue }
                    }
                    state.update { it.copy(supportImages = it.supportImages + (g.path to f.absolutePath)) }
                }
            }
        }
    }

    fun coverFailed(error: String) { coverErrors++; lastCoverError = error.take(160) }
}
