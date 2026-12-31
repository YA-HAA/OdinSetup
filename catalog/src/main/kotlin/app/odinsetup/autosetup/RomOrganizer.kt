package app.odinsetup.autosetup

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import java.util.Base64

/** Dossiers de destination (noms façon ES-DE, reconnus par la plupart des frontends). */
data class RomSystem(val key: String, val label: String)

object RomSystems {
    val all = listOf(
        RomSystem("gb", "Game Boy"), RomSystem("gbc", "Game Boy Color"), RomSystem("gba", "Game Boy Advance"),
        RomSystem("nes", "NES"), RomSystem("snes", "Super Nintendo"), RomSystem("n64", "Nintendo 64"),
        RomSystem("nds", "Nintendo DS"), RomSystem("n3ds", "Nintendo 3DS"), RomSystem("gc", "GameCube"),
        RomSystem("wii", "Wii"), RomSystem("wiiu", "Wii U"), RomSystem("switch", "Switch"),
        RomSystem("psx", "PlayStation"), RomSystem("ps2", "PlayStation 2"), RomSystem("psp", "PSP"),
        RomSystem("psvita", "PS Vita"), RomSystem("mastersystem", "Master System"), RomSystem("megadrive", "Mega Drive"),
        RomSystem("gamegear", "Game Gear"), RomSystem("saturn", "Saturn"), RomSystem("dreamcast", "Dreamcast"),
        RomSystem("pcengine", "PC Engine"), RomSystem("arcade", "Arcade (MAME / FBNeo)"),
        // Consoles dont l'émulateur était déjà au catalogue (ou dans RetroArch) mais que la bibliothèque ne montrait pas.
        RomSystem("sega32x", "Mega Drive 32X"), RomSystem("segacd", "Mega-CD"), RomSystem("ps3", "PlayStation 3"),
        RomSystem("xbox", "Xbox"), RomSystem("xbox360", "Xbox 360"),
    )
    /** « ports » n'est pas un dossier de ROMs : c'est la catégorie des applis natives de la bibliothèque (ports, Peanuts Native…). */
    const val PORTS = "ports"
    fun label(key: String?) = if (key == PORTS) "Ports & Natif" else all.firstOrNull { it.key == key }?.label ?: "À choisir"
}

/**
 * Un fichier trouvé. [system] = dossier proposé (null = l'utilisateur doit choisir).
 * [companionOf] : fichier .bin qui accompagne un .cue / .gdi et suit son choix.
 */
data class RomCandidate(
    val path: String,
    val system: String?,
    val reason: String,
    val isBios: Boolean = false,
    val companionOf: String? = null,
) {
    val fileName: String get() = path.substringAfterLast('/')
}

data class RomPlan(val items: List<RomCandidate>, val romsRoot: String, val biosRoot: String) {
    val sure: List<RomCandidate> get() = items.filter { it.system != null || it.isBios }
    val toChoose: List<RomCandidate> get() = items.filter { it.system == null && !it.isBios && it.companionOf == null }
}

data class PlannedMove(val from: String, val to: String)

/** Dossier de ROMs trouvé sur l'appareil, avec ses sous-dossiers reconnus (clé console → nom réel). */
data class DetectedRomFolder(val path: String, val systems: Map<String, String>, val fileCount: Int)

/**
 * Tri des ROMs et BIOS. Rien n'est déplacé sans confirmation, rien n'est écrasé (mv -n) ni supprimé.
 * Chaque déplacement est journalisé pour [undo].
 */
class RomOrganizer(
    private val shell: PrivilegedShell,
    val romsRoot: String = "/storage/emulated/0/ROMs",
    val biosRoot: String = "/storage/emulated/0/BIOS",
    private val journal: SetupJournal? = null,
) {
    private val logPath get() = "$romsRoot/.odinsetup_moves.log"

    companion object {
        /** Dossiers à la racine d'un stockage qui ne contiennent jamais de ROMs à trier (données d'applis, médias). */
        val skipAtStorageRoot = listOf(
            "Android", "RetroArch", "Drivers_Turnip", "DCIM", "Pictures", "Music", "Movies", "Ringtones", "Notifications",
            "Alarms", "Podcasts", "Recordings", "Audiobooks", "MIUI", "Azahar", "citra-emu", "yuzu", "eden", "dolphin-emu",
            "Vita3K", "NetherSX2", "AetherSX2", "DuckStation", "ppsspp", "Cemu", "Flycast", "melonDS", "ScummVM",
        )

        /** Extensions sans ambiguïté. */
        val byExtension: Map<String, String> = mapOf(
            "gba" to "gba", "gbc" to "gbc", "gb" to "gb", "nes" to "nes", "fds" to "nes",
            "sfc" to "snes", "smc" to "snes", "nds" to "nds",
            "3ds" to "n3ds", "cci" to "n3ds", "cxi" to "n3ds", "cia" to "n3ds",
            "nsp" to "switch", "xci" to "switch",
            "gcm" to "gc", "gcz" to "gc", "rvz" to "gc", "wbfs" to "wii", "wua" to "wiiu", "wux" to "wiiu",
            "cso" to "psp", "pbp" to "psp", "gdi" to "dreamcast", "cdi" to "dreamcast",
            "z64" to "n64", "n64" to "n64", "v64" to "n64",
            "md" to "megadrive", "gen" to "megadrive", "smd" to "megadrive", "sms" to "mastersystem", "gg" to "gamegear",
            "pce" to "pcengine", "vpk" to "psvita", "32x" to "sega32x",
        )
        /** Peuvent être des jeux mais la console ne se devine pas à l'extension. */
        val ambiguousExt = setOf("zip", "7z", "iso", "bin", "cue", "chd", "img", "m3u", "rar")

        private val biosName = Regex(
            "^(scph[-_]?\\d+.*|ps2-\\d+.*|dc_boot|dc_flash|gba_bios|bios\\d*|bios7|bios9|firmware|syscard\\d?|sega_101|mpr-\\d+.*)\\.(bin|rom)$",
            RegexOption.IGNORE_CASE,
        )

        /** Mots dans un nom de dossier → console. Testés sur des mots entiers. */
        private val folderWords: List<Pair<Regex, String>> = listOf(
            // Les noms composés d'abord : « xbox 360 » ne doit pas être pris pour « xbox », ni « megadrive 32x » pour « megadrive ».
            "xbox[ _-]?360|x360" to "xbox360", "xbox" to "xbox", "ps3|playstation[ _-]?3" to "ps3",
            "32x|sega[ _-]?32x" to "sega32x", "sega[ _-]?cd|mega[ _-]?cd" to "segacd",
            "gba|gameboy[ _-]?advance" to "gba", "gbc|gameboy[ _-]?color" to "gbc", "gb|gameboy" to "gb",
            "snes|super[ _-]?nintendo|super[ _-]?nes|sfc" to "snes", "nes|famicom" to "nes", "n64|nintendo[ _-]?64" to "n64",
            "nds|ds" to "nds", "3ds|n3ds" to "n3ds", "gamecube|gc|ngc" to "gc", "wii[ _-]?u" to "wiiu", "wii" to "wii",
            "switch" to "switch", "psx|ps1|playstation[ _-]?1?" to "psx", "ps2|playstation[ _-]?2" to "ps2",
            "psp" to "psp", "vita|psvita" to "psvita", "megadrive|mega[ _-]?drive|genesis|md" to "megadrive",
            "master[ _-]?system|sms" to "mastersystem", "game[ _-]?gear|gg" to "gamegear", "saturn" to "saturn",
            "dreamcast|dc" to "dreamcast", "pc[ _-]?engine|pce|turbografx" to "pcengine",
            "arcade|mame|fbneo|fba|neogeo" to "arcade",
        ).map { (w, k) -> Regex("(^|[^a-z0-9])($w)([^a-z0-9]|$)") to k }

        /** Lignes « nombre|chemin/ » → clé console → nom du dossier, en préférant le dossier le plus rempli. */
        fun pickFolders(lines: List<String>): Map<String, String> =
            lines.mapNotNull { l ->
                val n = l.substringBefore('|').trim().toIntOrNull() ?: return@mapNotNull null
                val name = l.substringAfter('|').trim().trimEnd('/').substringAfterLast('/')
                if (name.isBlank() || name.startsWith(".")) null else folderKey(name)?.let { Triple(it, name, n) }
            }.sortedByDescending { it.third }.distinctBy { it.first }.associate { it.first to it.second }

        /** Console correspondant à un nom de dossier (« Gb », « GBA roms », « PS1 »…). */
        fun folderKey(name: String): String? = folderHint("/x/$name/f")

        fun ext(path: String) = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        fun classify(path: String): String? = byExtension[ext(path)]
        fun isBios(path: String) = biosName.matches(path.substringAfterLast('/'))

        /** Console devinée d'après les dossiers parents (le plus proche d'abord), ex. « /Documents/GBA roms/x.zip ». */
        fun folderHint(path: String): String? {
            val dirs = path.split('/').dropLast(1).reversed().take(3)
            for (d in dirs) {
                val n = d.lowercase()
                folderWords.firstOrNull { it.first.containsMatchIn(n) }?.let { return it.second }
            }
            return null
        }

        /**
         * Lit le nom du premier fichier d'un .zip à partir de son en-tête local (les 30 premiers octets + nom).
         * Suffit pour les ROMs « 1 jeu = 1 zip ». null si ce n'est pas un zip lisible.
         */
        fun firstZipEntry(head: ByteArray): String? {
            if (head.size < 30) return null
            fun u16(o: Int) = (head[o].toInt() and 0xff) or ((head[o + 1].toInt() and 0xff) shl 8)
            if (u16(0) != 0x4b50 || u16(2) != 0x0403) return null
            val n = u16(26)
            if (n == 0 || 30 + n > head.size) return null
            return String(head, 30, n, Charsets.UTF_8)
        }

        /** Console d'un zip d'après son contenu. Un zip de puces (.bin, .rom, sans extension…) ressemble à de l'arcade. */
        fun classifyZipContent(entry: String?): Pair<String?, String> {
            if (entry == null) return null to "zip illisible"
            val e = ext(entry)
            byExtension[e]?.let { return it to "zip contenant .$e" }
            if (e in setOf("iso", "cue", "bin", "chd")) return null to "zip contenant .$e"
            return "arcade" to "zip de puces (${entry.substringAfterLast('/')}) : probablement arcade"
        }
    }

    private suspend fun zipHead(path: String): ByteArray? {
        val r = shell.exec("head -c 1024 ${Cmd.quote(path)} | base64 -w 0")
        if (!r.ok) return null
        return runCatching { Base64.getDecoder().decode(r.output.trim()) }.getOrNull()
    }

    /** Déjà rangé : dans un sous-dossier de la destination (comparaison sans casse : le stockage Android l'ignore). */
    private fun alreadySorted(p: String): Boolean {
        if (p.startsWith("$biosRoot/", ignoreCase = true)) return true
        if (!p.startsWith("$romsRoot/", ignoreCase = true)) return false
        return p.substring(romsRoot.length + 1).contains('/')
    }

    /** Parcourt [roots] (sans descendre dans Android/ ni dans les dossiers déjà rangés). */
    /** [onProgress] : message + avancement 0..1 (null = recherche des fichiers, durée inconnue). */
    suspend fun plan(roots: List<String>, onProgress: suspend (String, Float?) -> Unit = { _, _ -> }): RomPlan {
        val items = mutableListOf<RomCandidate>()
        val seen = HashSet<String>()
        val rootList = roots.filter(Cmd::validPath).distinct()
        for ((ri, root) in rootList.withIndex()) {
            onProgress("Recherche des fichiers dans $root (${ri + 1}/${rootList.size})…", null)
            // Dossiers d'applis et de médias ignorés (seulement à la racine du stockage, pour ne pas sauter un dossier de ROMs « PSP »).
            val prune = (skipAtStorageRoot.map { "$root/$it" }.filter { root.count { c -> c == '/' } <= 3 } + "$romsRoot" + "$biosRoot")
                .joinToString(" -o ") { "-path ${Cmd.quote(it)}" }
            val listing = shell.exec("find ${Cmd.quote(root)} \\( $prune -o -name '.*' \\) -prune -o -type f -print 2>/dev/null").output
            val files = listing.lineSequence().map { it.trim() }
                .filter { it.startsWith("/") && seen.add(it) }
                .filterNot { "/Android/" in it || "/." in it || alreadySorted(it) }
                .toList()
            val cueStems = files.filter { ext(it) in setOf("cue", "gdi") }.associateBy { it.substringBeforeLast('.') }
            var zips = 0
            for ((fi, p) in files.withIndex()) {
                if (fi % 10 == 0 || ext(p) == "zip") {
                    val f = (ri + fi / files.size.coerceAtLeast(1).toFloat()) / rootList.size
                    onProgress("Analyse de ${files.size} fichier(s) : ${p.substringAfterLast('/')}", f)
                }
                val e = ext(p)
                val c = when {
                    isBios(p) -> RomCandidate(p, null, "BIOS reconnu", isBios = true)
                    byExtension[e] != null -> RomCandidate(p, byExtension[e], "extension .$e")
                    e == "bin" && cueStems.keys.any { p.startsWith(it) } -> {
                        val parent = cueStems.entries.first { p.startsWith(it.key) }.value
                        RomCandidate(p, null, "piste de ${parent.substringAfterLast('/')}", companionOf = parent)
                    }
                    e == "zip" && zips++ < 1000 -> {
                        val (sys, why) = classifyZipContent(zipHead(p)?.let(::firstZipEntry))
                        val hint = folderHint(p)
                        when {
                            sys != null && sys != "arcade" -> RomCandidate(p, sys, why)
                            hint != null -> RomCandidate(p, hint, "dossier « ${p.split('/').dropLast(1).last()} » ; $why")
                            else -> RomCandidate(p, null, why + if (sys == "arcade") " (à confirmer)" else "")
                        }
                    }
                    e == "rar" -> RomCandidate(p, null, "archive .rar : les émulateurs ne la lisent pas, à décompresser (laissée en place par défaut)")
                    e in ambiguousExt -> folderHint(p)?.let { RomCandidate(p, it, "dossier « ${p.split('/').dropLast(1).last()} »") }
                        ?: RomCandidate(p, null, ".$e : console impossible à deviner")
                    else -> null
                }
                if (c != null) items += c
            }
        }
        onProgress("Analyse terminée", 1f)
        return RomPlan(items, romsRoot, biosRoot)
    }

    /** Destinations finales selon les choix de l'utilisateur ([choices] : chemin → console, null = ne pas déplacer). */
    fun moves(plan: RomPlan, choices: Map<String, String?>, folderNames: Map<String, String> = emptyMap()): List<PlannedMove> {
        fun dir(key: String) = "$romsRoot/${folderNames[key] ?: key}"
        fun target(c: RomCandidate): String? = when {
            c.isBios -> biosRoot
            c.companionOf != null -> choices[c.companionOf]?.let(::dir)
            else -> choices[c.path]?.let(::dir)
        }
        return plan.items.mapNotNull { c -> target(c)?.let { PlannedMove(c.path, "$it/${c.fileName}") } }
            .filterNot { it.from.equals(it.to, ignoreCase = true) }
    }

    /** Sous-dossiers existants de la destination, par console. */
    suspend fun existingFolders(): Map<String, String> {
        // « nombre de fichiers|chemin » : si deux dossiers désignent la même console (gc et gamecube), on garde celui qui contient des jeux.
        val out = shell.exec(
            "for d in ${Cmd.quote(romsRoot)}/*/; do [ -d \"\$d\" ] && echo \"\$(find \"\$d\" -type f 2>/dev/null | head -200 | wc -l)|\$d\"; done 2>/dev/null",
        ).output
        return pickFolders(out.lines())
    }

    /** Dossiers de ROMs déjà présents à la racine des stockages (Roms, ROMs, Games, Jeux, Emulation…). */
    suspend fun detectRomFolders(bases: List<String>): List<DetectedRomFolder> {
        val nameRx = Regex("^(roms?|games?|jeux|emulation|retro)$", RegexOption.IGNORE_CASE)
        val found = mutableListOf<DetectedRomFolder>()
        for (b in bases.filter(Cmd::validPath)) {
            val dirs = shell.exec("find ${Cmd.quote(b)} -mindepth 1 -maxdepth 1 -type d 2>/dev/null").output.lineSequence()
                .map { it.trim() }.filter { it.startsWith("/") && nameRx.matches(it.substringAfterLast('/')) }
            for (d in dirs) {
                val subs = shell.exec("find ${Cmd.quote(d)} -mindepth 1 -maxdepth 1 -type d 2>/dev/null").output.lineSequence()
                    .map { it.trim().substringAfterLast('/') }.filter { it.isNotBlank() }.toList()
                val systems = subs.mapNotNull { n -> folderKey(n)?.let { it to n } }.toMap()
                val files = shell.exec("find ${Cmd.quote(d)} -type f 2>/dev/null | wc -l").output.trim().toIntOrNull() ?: 0
                found += DetectedRomFolder(d, systems, files)
            }
        }
        return found
    }

    /** Déplace sans écraser. À n'appeler qu'après confirmation de l'utilisateur. */
    suspend fun execute(moves: List<PlannedMove>, confirmed: Boolean, onProgress: suspend (Int, Int) -> Unit = { _, _ -> }): List<String> {
        require(confirmed) { "Déplacement non confirmé par l'utilisateur." }
        val report = mutableListOf<String>()
        moves.forEachIndexed { i, m ->
            onProgress(i, moves.size)
            if (!Cmd.validPath(m.from) || !Cmd.validPath(m.to)) { report += "ignoré (chemin refusé) : ${m.from}"; return@forEachIndexed }
            shell.mkdirsJournaled(m.to.substringBeforeLast('/'), journal)
            if (shell.exec("[ -e ${Cmd.quote(m.to)} ] && echo Y").output.contains("Y")) {
                report += "déjà présent, laissé en place : ${m.from.substringAfterLast('/')}"; return@forEachIndexed
            }
            val r = shell.exec(
                "mv -n ${Cmd.quote(m.from)} ${Cmd.quote(m.to)} && [ -e ${Cmd.quote(m.to)} ] && " +
                    "printf '%s\\t%s\\n' ${Cmd.quote(m.from)} ${Cmd.quote(m.to)} >> ${Cmd.quote(logPath)}",
            )
            report += if (r.ok) "déplacé : ${m.from.substringAfterLast('/')} → ${m.to.substringBeforeLast('/')}" else "échec : ${m.from} (${r.output.trim()})"
        }
        onProgress(moves.size, moves.size)
        return report
    }

    /** Remet chaque fichier journalisé à son emplacement d'origine (s'il est libre). */
    suspend fun undo(): List<String> {
        val log = shell.exec("cat ${Cmd.quote(logPath)} 2>/dev/null").output
        val report = mutableListOf<String>()
        for (line in log.lineSequence().filter { it.contains('\t') }.toList().reversed()) {
            val (from, to) = line.split('\t', limit = 2)
            if (!Cmd.validPath(from) || !Cmd.validPath(to)) continue
            shell.exec("mkdir -p ${Cmd.quote(from.substringBeforeLast('/'))}")
            val r = shell.exec("mv -n ${Cmd.quote(to)} ${Cmd.quote(from)}")
            report += if (r.ok) "remis : $from" else "échec : $from"
        }
        if (report.isNotEmpty()) {
            if (report.none { it.startsWith("échec") }) shell.exec("rm -f ${Cmd.quote(logPath)}")
            else shell.exec("mv ${Cmd.quote(logPath)} ${Cmd.quote("$logPath.annule")}")
        }
        return report
    }
}
