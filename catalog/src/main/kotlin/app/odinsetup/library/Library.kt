package app.odinsetup.library

import app.odinsetup.autosetup.RomOrganizer
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import java.net.URLEncoder

/** Un jeu trouvé dans le dossier de jeux. [dir] = dossier de la console (racine choisie dans l'émulateur). */
data class Game(val path: String, val system: String, val dir: String) {
    val fileName: String get() = path.substringAfterLast('/')
    /** Nom du fichier sans extension : sert à trouver la jaquette. */
    val baseName: String get() = fileName.substringBeforeLast('.')
    /** Nom affiché : sans les mentions entre parenthèses ou crochets (région, version…). */
    val title: String get() = baseName.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").trim().ifBlank { baseName }
    val systemLabel: String get() = RomSystems.label(system)
    /** Numéro du disque d'un jeu en plusieurs disques, d'après son nom (« (Disc 2) ») ; null sinon. */
    val disc: Int? get() = LibrarySystems.discTag.find(baseName)?.groupValues?.get(1)?.toIntOrNull()
}

/** Pourquoi un fichier du dossier de jeux n'apparaît pas dans la bibliothèque. */
enum class UnreadKind { ARCHIVE, FORMAT, FOLDER }

/**
 * Un fichier que la bibliothèque ne peut pas proposer : compressé, dans un format que l'émulateur ne lit pas, ou rangé dans le dossier
 * d'une autre console ([target] : la bonne console, quand le nom du fichier le dit).
 */
data class UnreadFile(val path: String, val system: String, val kind: UnreadKind, val why: String, val target: String? = null) {
    val fileName: String get() = path.substringAfterLast('/')
}

object LibrarySystems {
    private val cart = listOf("zip", "7z")
    /** Extensions acceptées par console. */
    val extensions: Map<String, List<String>> = mapOf(
        "gb" to listOf("gb") + cart, "gbc" to listOf("gbc", "gb") + cart, "gba" to listOf("gba") + cart,
        "nes" to listOf("nes", "fds") + cart, "snes" to listOf("sfc", "smc") + cart, "n64" to listOf("z64", "n64", "v64") + cart,
        "nds" to listOf("nds"), "n3ds" to listOf("3ds", "cci", "cxi", "3dsx", "zcci"),
        "gc" to listOf("rvz", "iso", "gcm", "gcz", "ciso", "wbfs"), "wii" to listOf("rvz", "iso", "wbfs", "wad", "wia", "gcz"),
        "wiiu" to listOf("wua", "wux", "wud", "wuhb", "rpx"), "switch" to listOf("nsp", "xci"),
        "psx" to listOf("chd", "cue", "pbp", "m3u", "iso", "bin"), "ps2" to listOf("iso", "chd", "cso"),
        "psp" to listOf("iso", "cso", "pbp"),
        "mastersystem" to listOf("sms") + cart, "megadrive" to listOf("md", "gen", "smd", "bin") + cart,
        "gamegear" to listOf("gg") + cart, "saturn" to listOf("chd", "cue", "iso"),
        "dreamcast" to listOf("chd", "gdi", "cdi", "cue"), "pcengine" to listOf("pce", "chd", "cue") + cart,
        "arcade" to cart,
        "sega32x" to listOf("32x") + cart, "segacd" to listOf("chd", "cue", "iso"),
        "ps3" to listOf("iso"), "xbox" to listOf("iso", "xiso"), "xbox360" to listOf("iso", "xex", "zar"),
    )

    /** Nom du dossier de jaquettes libretro pour chaque console. */
    val thumbnails: Map<String, String> = mapOf(
        "gb" to "Nintendo - Game Boy", "gbc" to "Nintendo - Game Boy Color", "gba" to "Nintendo - Game Boy Advance",
        "nes" to "Nintendo - Nintendo Entertainment System", "snes" to "Nintendo - Super Nintendo Entertainment System",
        "n64" to "Nintendo - Nintendo 64", "nds" to "Nintendo - Nintendo DS", "n3ds" to "Nintendo - Nintendo 3DS",
        "gc" to "Nintendo - GameCube", "wii" to "Nintendo - Wii", "wiiu" to "Nintendo - Wii U",
        "psx" to "Sony - PlayStation", "ps2" to "Sony - PlayStation 2", "psp" to "Sony - PlayStation Portable",
        "mastersystem" to "Sega - Master System - Mark III", "megadrive" to "Sega - Mega Drive - Genesis",
        "gamegear" to "Sega - Game Gear", "saturn" to "Sega - Saturn", "dreamcast" to "Sega - Dreamcast",
        "pcengine" to "NEC - PC Engine - TurboGrafx 16", "arcade" to "FBNeo - Arcade Games",
        "sega32x" to "Sega - 32X", "segacd" to "Sega - Mega-CD - Sega CD", "ps3" to "Sony - PlayStation 3",
        "xbox" to "Microsoft - Xbox", "xbox360" to "Microsoft - Xbox 360",
    )

    /** Jaquette libretro (gratuite, sans compte) d'après le nom du fichier ; null si la console n'en a pas. */
    fun coverUrl(game: Game, matched: String? = null): String? {
        val sys = thumbnails[game.system] ?: return null
        val name = matched ?: game.baseName.replace(Regex("[&*/:`<>?\\\\|\"]"), "_")
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        // Dépôt GitHub des jaquettes libretro (le même que la liste servant au rapprochement).
        return "https://raw.githubusercontent.com/libretro-thumbnails/${sys.replace(' ', '_')}/master/Named_Boxarts/${enc(name)}.png"
    }

    /** Capture d'écran libretro du jeu (sert de fond animé) ; même nom que la jaquette, autre dossier. */
    fun snapUrl(game: Game, matched: String? = null): String? = coverUrl(game, matched)?.replace("/Named_Boxarts/", "/Named_Snaps/")

    /** Forme du support physique dessiné dans le front-end : cartouche, boîtier ou disque. */
    fun media(system: String): String = when (system) {
        "psx", "saturn", "dreamcast", "gc", "wii", "ps2", "pcengine", "segacd", "ps3", "xbox", "xbox360" -> "disc"
        "wiiu", "ports" -> "box"
        else -> "cart"
    }

    /** Fichiers compressés qu'on peut croiser dans un dossier de jeux. */
    val archives = setOf("zip", "7z", "rar", "gz", "tar", "bz2", "xz")

    /** Vrai si cette console lit directement les jeux compressés en .zip et .7z (les autres archives ne sont lues par aucune). */
    fun readsArchives(system: String): Boolean = "zip" in extensions[system].orEmpty()

    /**
     * Fichiers compressés trouvés dans le dossier d'une console et que l'appli ne lit pas : il faut les extraire.
     * Renvoie console → (extension → nombre). Les .zip et .7z des consoles qui les lisent n'y figurent pas.
     */
    fun skippedArchives(paths: List<String>, romsRoot: String): Map<String, Map<String, Int>> {
        val root = romsRoot.trimEnd('/')
        val out = HashMap<String, HashMap<String, Int>>()
        for (line in paths) {
            val p = line.trim()
            if (!p.startsWith("$root/") || p.substringAfterLast('/').startsWith(".")) continue
            val ext = RomOrganizer.ext(p)
            if (ext !in archives) continue
            val key = RomOrganizer.folderKey(p.removePrefix("$root/").substringBefore('/')) ?: continue
            if (ext in extensions[key].orEmpty()) continue
            val per = out.getOrPut(key) { HashMap() }
            per[ext] = (per[ext] ?: 0) + 1
        }
        return out
    }

    /** « (Disc 1) », « [CD2] », « (Disque 3) » dans un nom de fichier. */
    val discTag = Regex("\\s*[(\\[](?:disc|disk|disque|cd)\\s*(\\d{1,2})[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)

    /** Formats de jeux que l'appli ne lance pas, et quoi en faire. La clé est l'extension. */
    private val formatHelp: Map<String, String> = mapOf(
        "nsz" to "jeu Switch compressé : à convertir en .nsp", "xcz" to "jeu Switch compressé : à convertir en .xci",
        "cia" to "fichier d'installation 3DS : il s'installe depuis Azahar, ou se convertit en .cci",
        "vpk" to "jeu PS Vita : il s'installe dans Vita3K", "pkg" to "paquet PlayStation : il s'installe dans l'émulateur",
        "ecm" to "image disque compressée (ecm) : à convertir en .chd", "mdf" to "image disque .mdf : à convertir en .chd ou .iso",
        "nrg" to "image disque Nero : à convertir en .chd ou .iso", "isz" to "image disque compressée (isz) : à convertir en .iso",
        "daa" to "image disque .daa : à convertir en .iso", "uif" to "image disque .uif : à convertir en .iso", "ccd" to "image CloneCD : à convertir en .chd ou .cue",
        "part" to "téléchargement pas terminé", "crdownload" to "téléchargement pas terminé", "tmp" to "fichier temporaire : téléchargement pas terminé", "!qb" to "téléchargement pas terminé",
    )
    private val notGames = Regex("^(read ?me|lisez ?moi|licen[cs]e|changelog|credits|notes?)\\b.*", RegexOption.IGNORE_CASE)

    /** Fichiers du dossier de jeux qui ressemblent à des jeux et que la bibliothèque ne montre pas, avec la raison de chacun. */
    fun unreadFiles(paths: List<String>, romsRoot: String): List<UnreadFile> {
        val root = romsRoot.trimEnd('/')
        return paths.asSequence().map { it.trim() }.filter { it.startsWith("$root/") }.mapNotNull { p ->
            val parts = p.removePrefix("$root/").split('/')
            val name = parts.last()
            // Un jeu en dossier (Switch extrait, Wii U) contient toutes sortes de fichiers : on ne regarde que les deux premiers niveaux.
            if (parts.size !in 2..3 || name.startsWith(".") || notGames.matches(name) || RomOrganizer.isBios(p)) return@mapNotNull null
            val key = RomOrganizer.folderKey(parts[0]) ?: return@mapNotNull null
            val ext = RomOrganizer.ext(p)
            if (ext.isEmpty() || ext in extensions[key].orEmpty()) return@mapNotNull null
            val home = RomOrganizer.classify(p)
            when {
                ext in archives -> UnreadFile(p, key, UnreadKind.ARCHIVE, "compressé en .$ext : à extraire (formats lus : " + extensions[key].orEmpty().joinToString(", ") { ".$it" } + ")")
                ext in formatHelp && (home == null || home == key || ext == "vpk" || ext == "cia") -> UnreadFile(p, key, UnreadKind.FORMAT, formatHelp.getValue(ext))
                // Un fichier au format d'une autre console : il est dans le mauvais dossier.
                home != null && home != key && ext in extensions[home].orEmpty() -> UnreadFile(p, key, UnreadKind.FOLDER, "c'est un jeu ${RomSystems.label(home)} : mauvais dossier", home)
                else -> null
            }
        }.distinctBy { it.path }.sortedWith(compareBy({ it.system }, { it.fileName.lowercase() })).toList()
    }

    /**
     * Jeu en plusieurs disques avec sa liste .m3u : seul le .m3u reste affiché (il enchaîne les disques), au lieu d'une ligne par disque en plus.
     * Sans .m3u, chaque disque garde sa ligne.
     */
    fun hideListedDiscs(games: List<Game>): List<Game> {
        val lists = games.filter { RomOrganizer.ext(it.path) == "m3u" }.map { Triple(it.system, it.path.substringBeforeLast('/'), it.baseName.replace(discTag, "").trim().lowercase()) }.toSet()
        if (lists.isEmpty()) return games
        return games.filter { g ->
            if (RomOrganizer.ext(g.path) == "m3u" || g.disc == null) return@filter true
            val name = g.baseName.replace(discTag, "").trim().lowercase()
            val dir = g.path.substringBeforeLast('/')
            Triple(g.system, dir, name) !in lists && Triple(g.system, dir.substringBeforeLast('/'), name) !in lists
        }
    }

    /** Garde les jeux : bonne extension, et pas les .bin / .iso qui accompagnent un .cue / .gdi / .m3u du même dossier. */
    fun pick(paths: List<String>, romsRoot: String): List<Game> {
        val root = romsRoot.trimEnd('/')
        val bySystem = paths.asSequence().map { it.trim() }.filter { it.startsWith("$root/") }.mapNotNull { p ->
            val folder = p.removePrefix("$root/").substringBefore('/')
            val key = RomOrganizer.folderKey(folder) ?: return@mapNotNull null
            val ext = RomOrganizer.ext(p)
            if (ext !in extensions[key].orEmpty() || p.substringAfterLast('/').startsWith(".")) null else Game(p, key, "$root/$folder")
        }.toList()
        val sheets = setOf("cue", "gdi", "m3u")
        val dirsWithSheet = bySystem.filter { RomOrganizer.ext(it.path) in sheets }.map { it.path.substringBeforeLast('/') }.toSet()
        return hideListedDiscs(bySystem.filter { g ->
            val ext = RomOrganizer.ext(g.path)
            !((ext == "bin" || ext == "iso") && g.path.substringBeforeLast('/') in dirsWithSheet && g.system !in setOf("megadrive", "gc", "wii", "ps2", "psp"))
        }).distinctBy { it.path }.sortedWith(compareBy({ it.system }, { it.title.lowercase() }, { it.disc ?: 0 }))
    }
}

class LibraryScanner(private val shell: PrivilegedShell, private val romsRoot: String) {
    /** Fichiers compressés non lus relevés pendant la dernière lecture : console → (extension → nombre). */
    var skipped: Map<String, Map<String, Int>> = emptyMap()
        private set

    /** Fichiers que la bibliothèque ne peut pas proposer, avec leur raison, relevés pendant la dernière lecture. */
    var unread: List<UnreadFile> = emptyList()
        private set

    suspend fun scan(): List<Game> {
        if (!Cmd.validPath(romsRoot)) return emptyList()
        // Un seul parcours du dossier de jeux ; si la liste est trop longue pour passer d'un coup, elle est lue par pages.
        val lines = ShellLines.of(shell, "find ${Cmd.quote(romsRoot)} -mindepth 2 -maxdepth 4 -type f 2>/dev/null", 60000)
        skipped = LibrarySystems.skippedArchives(lines, romsRoot)
        unread = LibrarySystems.unreadFiles(lines, romsRoot).take(500)
        return fromListing(lines, romsRoot)
    }

    companion object {
        /** Jeux d'une liste de fichiers (ceux du dossier de jeux, jusqu'à 4 niveaux). */
        fun fromListing(lines: List<String>, romsRoot: String): List<Game> {
            val games = LibrarySystems.pick(lines, romsRoot)
            val root = romsRoot.trimEnd('/')
            // Jeu Switch « dossier extrait » : un sous-dossier de la console Switch qui contient au moins un fichier (exefs/, main…) = un jeu.
            val extracted = lines.asSequence().map { it.trim() }.filter { it.startsWith("$root/") && RomOrganizer.ext(it) !in setOf("nsp", "xci") }.mapNotNull { p ->
                val parts = p.removePrefix("$root/").split('/')
                if (parts.size < 3 || RomOrganizer.folderKey(parts[0]) != "switch" || parts[1].substringAfterLast('.', "").lowercase() in setOf("nsp", "xci", "nsz", "xcz")) null
                else Game("$root/${parts[0]}/${parts[1]}", "switch", "$root/${parts[0]}")
            }.distinctBy { it.path }.toList()
            return (games + extracted).distinctBy { it.path }.sortedWith(compareBy({ it.system }, { it.title.lowercase() }))
        }
    }
}

/** Commandes `am start` qui ouvrent un jeu directement dans son émulateur (règles reprises d'ES-DE pour Android). */
object GameLauncher {
    private const val RA_ACTIVITY = "com.retroarch.browser.retroactivity.RetroActivityFuture"
    private const val CLEAR = "--activity-clear-task --activity-clear-top"
    private const val VIEW = "-a android.intent.action.VIEW"
    private val cemu = listOf("info.cemu.cemu", "info.cemu.cemu.watermelonu", "info.cemu.cemu.debug")

    /** Cœur RetroArch par console (ceux qu'Odin Setup installe). */
    val cores: Map<String, String> = mapOf(
        "gb" to "gambatte", "gbc" to "gambatte", "gba" to "mgba", "nes" to "nestopia", "snes" to "snes9x",
        "n64" to "mupen64plus_next_gles3", "megadrive" to "genesis_plus_gx", "mastersystem" to "genesis_plus_gx",
        "gamegear" to "genesis_plus_gx", "saturn" to "mednafen_saturn", "pcengine" to "mednafen_pce_fast", "arcade" to "fbneo",
        "sega32x" to "picodrive", "segacd" to "genesis_plus_gx",
        // PlayStation 1 : en secours, quand ni DuckStation ni ARMSX1 ne sont là (même moteur que DuckStation).
        "psx" to "swanstation",
    )

    /** Émulateurs qui ne savent pas démarrer un jeu depuis l'extérieur : on ouvre seulement l'émulateur. */
    val openOnly: Map<String, List<String>> = mapOf(
        "wiiu" to cemu,
        "gc" to listOf("org.dolphinemu.mmjr"), "wii" to listOf("org.dolphinemu.mmjr"),
        // Leur écran de jeu n'est pas ouvert aux autres applis (RPCSX, X360 Mobile), ou le lancement direct vient d'échouer : on ouvre l'émulateur.
        "ps3" to listOf("aenu.aps3e", "com.armsx3", "net.rpcsx"),
        "xbox" to listOf("com.izzy2lost.x1box", "com.rfandango.haku_x"),
        "xbox360" to listOf("xendroid.compose", "aenu.ax360e", "emu.x360mobile.controller", "emu.x360mobile.com", "emu.x360.mobile"),
    )

    /** Consoles dont le lancement direct est récent : si la commande est refusée, l'appli ouvre l'émulateur au lieu d'afficher un échec. */
    val young = setOf("ps3", "xbox", "xbox360", "wiiu")

    /** Premier émulateur installé à ouvrir pour une console sans lancement direct ; null s'il n'y en a pas. */
    fun openOnlyFor(system: String, isInstalled: (String) -> Boolean): String? = openOnly[system]?.firstOrNull(isInstalled)

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** « primary:Roms/gc/jeu.rvz » pour /storage/emulated/0/Roms/gc/jeu.rvz ; « 1234-ABCD:… » pour une carte SD. */
    fun docId(path: String): String? {
        val internal = "/storage/emulated/0/"
        if (path.startsWith(internal)) return "primary:" + path.removePrefix(internal)
        val m = Regex("^/storage/([^/]+)/(.*)$").find(path) ?: return if (path.startsWith("/sdcard/")) "primary:" + path.removePrefix("/sdcard/") else null
        return m.groupValues[1] + ":" + m.groupValues[2]
    }

    /** Lien SAF du jeu, dans l'arbre du dossier de la console (celui qu'on choisit dans l'émulateur). */
    fun safUri(game: Game, treeId: String? = docId(game.dir)): String? {
        val tree = treeId ?: return null
        val doc = docId(game.path) ?: return null
        return "content://com.android.externalstorage.documents/tree/${enc(tree)}/document/${enc(doc)}"
    }

    /** Commandes à essayer dans l'ordre. Vide : pas de lancement direct pour cette console. */
    fun commands(game: Game, isInstalled: (String) -> Boolean): List<String> {
        val saf = safUri(game)?.let(::q) ?: return emptyList()
        val rom = q(game.path)
        fun n(pkg: String, activity: String) = "am start -n $pkg/$activity"
        val cmds: List<Pair<String, String>> = when (game.system) {
            "gc", "wii" -> listOf(
                "org.dolphinemu.dolphinemu" to "${n("org.dolphinemu.dolphinemu", ".ui.main.MainActivity")} -a android.intent.action.MAIN -e AutoStartFile $saf",
                "org.dolphinemu.dolphinemu" to "${n("org.dolphinemu.dolphinemu", ".ui.main.TvMainActivity")} -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -e AutoStartFile $saf",
                "com.joeyos.dolphinemu" to "${n("com.joeyos.dolphinemu", "org.dolphinemu.dolphinemu.ui.main.MainActivity")} -a android.intent.action.MAIN -e AutoStartFile $saf",
                "org.dolphinemu.mmjr" to "${n("org.dolphinemu.mmjr", "org.dolphinemu.dolphinemu.ui.main.MainActivity")} -a android.intent.action.MAIN -e AutoStartFile $saf",
            )
            "psx" -> listOf(
                "com.github.stenzek.duckstation" to "${n("com.github.stenzek.duckstation", ".EmulationActivity")} $CLEAR --ez resumeState false -e bootPath $saf",
                "com.nanodata.armsx" to "${n("com.nanodata.armsx", "com.armsx2.Main")} $VIEW -d $saf",
            ) + retroArch("psx", rom)
            "ps2" -> listOf("xyz.aethersx2.android", "xyz.aethersx2.tturnip", "xyz.aethersx2.cturnip").map { it to "${n(it, "xyz.aethersx2.android.EmulationActivity")} $CLEAR -a android.intent.action.MAIN -e bootPath $saf" } +
                listOf("com.armsx2", "com.armsx2.nightly").map { it to "${n(it, "com.armsx2.Main")} $VIEW -d $saf" }
            // Les émulateurs qui suivent reçoivent le jeu par un lien : écran et action lus dans le manifeste de leur dernière version.
            "ps3" -> listOf(
                "aenu.aps3e" to "${n("aenu.aps3e", ".EmulatorActivity")} -a aenu.intent.action.APS3E -e iso_uri $saf",
                "com.armsx3" to "${n("com.armsx3", "com.armsx2.Main")} $VIEW -d $saf",
            )
            "xbox" -> listOf("com.izzy2lost.x1box", "com.rfandango.haku_x").map { it to "${n(it, ".LauncherActivity")} $CLEAR $VIEW -d $saf" }
            "xbox360" -> listOf(
                "xendroid.compose" to "${n("xendroid.compose", ".EmulatorHostActivity")} $VIEW -d $saf",
                "aenu.ax360e" to "${n("aenu.ax360e", ".EmulatorActivity")} -a aenu.intent.action.AX360E -e game_uri $saf",
            )
            "wiiu" -> cemu.map { it to "${n(it, "info.cemu.cemu.emulation.EmulationActivity")} $VIEW -d $saf" }
            "psp" -> listOf("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold").map { it to "${n(it, "org.ppsspp.ppsspp.PpssppActivity")} -a android.intent.action.VIEW -c android.intent.category.DEFAULT -d $saf" }
            "n3ds" -> listOf("org.azahar_emu.azahar", "io.github.rfandango.azahar").map { it to "${n(it, "org.citra.citra_emu.activities.EmulationActivity")} $CLEAR -d $saf" } +
                ("org.citra.emu" to "${n("org.citra.emu", ".ui.EmulationActivity")} -e GamePath $rom")
            // Même écran chez les trois, mais chacun n'accepte que l'action à son propre nom.
            "nds" -> listOf("me.magnum.melonds", "me.magnum.melonds.nightly", "me.magnum.melondualds").map { it to "${n(it, "me.magnum.melonds.ui.emulator.EmulatorActivity")} -a $it.LAUNCH_ROM -e uri $saf" } +
                ("com.seedlessds.app" to "${n("com.seedlessds.app", ".emu.EmulatorActivity")} $VIEW -d $saf")
            // Flycast lit ses jeux par lien SAF (dossier choisi dedans) : un chemin simple donne « Impossible d'ouvrir le fichier ».
            "dreamcast" -> listOf("com.flycast.emulator.MainActivity", "com.reicast.emulator.MainActivity").map { "com.flycast.emulator" to "${n("com.flycast.emulator", it)} -a android.intent.action.VIEW -d $saf" }
            "switch" -> listOf(
                "dev.eden.eden_emulator" to "org.yuzu.yuzu_emu", "dev.eden.eden_emulator.nightly" to "org.yuzu.yuzu_emu", "dev.igawa6.edenduo" to "org.yuzu.yuzu_emu",
                "org.citron.citron_emu" to "org.citron.citron_emu", "dev.lemon.lemon_emulator" to "dev.lemon.lemon_emu",
            ).map { (pkg, code) -> pkg to "${n(pkg, "$code.activities.EmulationActivity")} -a android.nfc.action.TECH_DISCOVERED -d $saf" }
            "n64" -> retroArch("n64", rom) + listOf("io.github.gopher64.gopher64" to ".SlintActivity", "com.joeysretro.joey64" to ".MainActivity").map { (pkg, act) -> pkg to "${n(pkg, act)} $VIEW -d $saf" }
            else -> retroArch(game.system, rom)
        }
        // Le droit de lire le jeu n'est pas demandé ici : Android refuse au shell de l'accorder (constaté émulateur par émulateur). Voir FolderGrants.
        return cmds.filter { isInstalled(it.first) }.map { it.second }
    }

    /** RetroArch avec le cœur de la console ; vide si aucun cœur n'est prévu pour elle. */
    private fun retroArch(system: String, rom: String): List<Pair<String, String>> {
        val core = cores[system] ?: return emptyList()
        return listOf("com.retroarch.aarch64", "com.retroarch").map { p ->
            p to "am start -n $p/$RA_ACTIVITY $CLEAR -e ROM $rom -e LIBRETRO /data/data/$p/cores/${core}_libretro_android.so -e CONFIGFILE /storage/emulated/0/Android/data/$p/files/retroarch.cfg" +
                " -e DATADIR /data/data/$p -e SDCARD /storage/emulated/0 -e EXTERNAL /storage/emulated/0/Android/data/$p/files"
        }
    }

    /** Paquet visé par une commande de lancement (« am start -n paquet/activité »). */
    fun packageOf(command: String): String? = Regex("am start -n ([A-Za-z0-9_.]+)/").find(command)?.groupValues?.get(1)

    /** `am start` signale ses échecs dans sa sortie, pas par son code de retour. */
    fun failed(output: String) = Regex("Error|Exception|does not exist|not found", RegexOption.IGNORE_CASE).containsMatchIn(output)
}
