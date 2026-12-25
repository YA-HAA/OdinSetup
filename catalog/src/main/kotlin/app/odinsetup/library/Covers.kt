package app.odinsetup.library

import app.odinsetup.autosetup.RomOrganizer
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import app.odinsetup.catalog.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.text.Normalizer

/** Retrouve la jaquette libretro la plus proche d'un nom de fichier (région, version, casse et ponctuation ignorées). */
object CoverMatcher {
    private val tags = Regex("[(\\[]([^)\\]]*)[)\\]]")
    private val bad = listOf("beta", "proto", "demo", "sample", "hack", "pirate", "unl", "aftermarket", "kiosk")
    private val minor = listOf("virtual console", "rev ", "switch online", "collection", "classic mini", "gamecube", "wii")

    /** Mots du titre, sans mentions entre parenthèses, sans accents, sans « the ». */
    fun words(name: String): List<String> {
        val plain = Normalizer.normalize(name.replace(tags, " "), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return plain.lowercase().replace("&", " and ").replace("_", " ").split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() && it != "the" }
    }
    fun key(name: String) = words(name).joinToString("")
    fun tagsOf(name: String): List<String> = tags.findAll(name).flatMap { it.groupValues[1].lowercase().split(',') }.map { it.trim() }.filter { it.isNotEmpty() }.toList()

    /** Préférence quand plusieurs jaquettes portent le même titre : même région que le fichier, puis France, Europe, Monde, USA. */
    fun score(fileName: String, candidate: String): Int {
        if (candidate.equals(fileName, ignoreCase = true)) return 1000
        val ft = tagsOf(fileName); val ct = tagsOf(candidate)
        var s = 0
        if (ft.isNotEmpty()) s += 40 * ft.count { it in ct }
        s += when {
            "france" in ct -> 30
            "fr" in ct -> 25
            "europe" in ct -> 20
            "world" in ct -> 15
            "usa" in ct -> 10
            else -> 0
        }
        val low = candidate.lowercase(); val flow = fileName.lowercase()
        s -= 40 * bad.count { it in low && it !in flow }
        s -= 5 * minor.count { it in low && it !in flow }
        return s - ct.size
    }

    /** Index « clé → noms de jaquettes ». */
    fun index(names: List<String>): Map<String, List<String>> = names.groupBy { key(it) }.filterKeys { it.isNotEmpty() }

    fun match(fileName: String, index: Map<String, List<String>>): String? {
        val k = key(fileName)
        if (k.isEmpty()) return null
        index[k]?.let { c -> return c.maxByOrNull { score(fileName, it) } }
        // Titre incomplet d'un côté ou de l'autre (« Zelda Minish Cap » / « Legend of Zelda, The - The Minish Cap »).
        val w = words(fileName).toSet()
        if (w.size < 2) return null
        var best: String? = null; var bestSim = 0.0; var bestScore = Int.MIN_VALUE
        for ((ck, cands) in index) {
            if (kotlin.math.abs(ck.length - k.length) > maxOf(ck.length, k.length) * 0.6) continue
            val cw = words(cands[0]).toSet()
            val inter = w.count { it in cw }
            if (inter < 2) continue
            val sim = inter.toDouble() / (w.size + cw.size - inter)
            val contained = inter == w.size || inter == cw.size
            val value = if (contained) maxOf(sim, 0.76) else sim
            if (value < 0.75) continue
            val pick = cands.maxByOrNull { score(fileName, it) } ?: continue
            val sc = score(fileName, pick)
            if (value > bestSim || (value == bestSim && sc > bestScore)) { best = pick; bestSim = value; bestScore = sc }
        }
        return best
    }
}

/** Noms courts de ROMs d'arcade (« 99lstwark.zip ») → titre complet (« '99: The Last War (Kyugo) »), d'après la liste FBNeo de libretro. */
object ArcadeNames {
    const val URL = "https://raw.githubusercontent.com/libretro/libretro-database/master/metadat/fbneo-split/FBNeo%20-%20Arcade%20Games.dat"
    private val rom = Regex("""rom \(\s*name\s+(\S+?)\.zip\b""")
    private val illegal = Regex("[&*/:`<>?\\\\|\"]")

    /** Lit le fichier .dat : chaque bloc « game ( name "Titre" … rom ( name court.zip … ) ) » donne court → Titre. */
    fun parse(text: String): Map<String, String> {
        val out = HashMap<String, String>()
        var title: String? = null
        var inGame = false
        for (raw in text.lineSequence()) {
            val l = raw.trim()
            if (l == "game (") { inGame = true; title = null; continue }
            if (!inGame) continue
            if (title == null && l.startsWith("name \"") && l.endsWith("\"")) { title = l.substring(6, l.length - 1); continue }
            val t = title ?: continue
            rom.find(l)?.let { out.putIfAbsent(it.groupValues[1].lowercase(), t) }
        }
        return out
    }

    /** Même nettoyage que les noms de fichiers libretro-thumbnails (les caractères interdits deviennent « _ »). */
    fun asThumbnailName(title: String) = title.replace(illegal, "_")
}

/** Liste des jaquettes d'une console (dépôt GitHub libretro-thumbnails), gardée sur l'appareil après le premier téléchargement. */
class CoverRepository(private val http: Http, private val cacheDir: File) {
    private val memory = mutableMapOf<String, Map<String, List<String>>>()
    private var arcadeTitles: Map<String, String>? = null

    /** Titres complets des jeux d'arcade, téléchargés une fois puis gardés sur l'appareil ; vide si le téléchargement échoue. */
    private suspend fun arcadeNames(): Map<String, String> {
        arcadeTitles?.let { return it }
        val cache = File(cacheDir, "arcade_names.txt")
        val text = if (cache.exists() && cache.length() > 0) cache.readText() else {
            val r = http.get(ArcadeNames.URL, useToken = false)
            if (r.code != 200) return emptyMap()
            runCatching { cacheDir.mkdirs(); cache.writeText(r.body) }
            r.body
        }
        return ArcadeNames.parse(text).also { if (it.isNotEmpty()) arcadeTitles = it }
    }

    suspend fun index(system: String): Map<String, List<String>>? {
        memory[system]?.let { return it }
        val folder = LibrarySystems.thumbnails[system] ?: return null
        val cache = File(cacheDir, "$system.txt")
        val names = if (cache.exists() && cache.length() > 0) cache.readLines() else {
            val url = "https://api.github.com/repos/libretro-thumbnails/${folder.replace(' ', '_')}/git/trees/master?recursive=1"
            var r = http.get(url)
            if (r.code != 200) r = http.get(url, useToken = false)
            if (r.code != 200) return null
            val list = runCatching {
                Json.parseToJsonElement(r.body).jsonObject["tree"]!!.jsonArray.mapNotNull { it.jsonObject["path"]?.jsonPrimitive?.content }
                    .filter { it.startsWith("Named_Boxarts/") && it.endsWith(".png") }.map { it.removePrefix("Named_Boxarts/").removeSuffix(".png") }
            }.getOrNull() ?: return null
            if (list.isNotEmpty()) runCatching { cacheDir.mkdirs(); cache.writeText(list.joinToString("\n")) }
            list
        }
        return CoverMatcher.index(names).also { memory[system] = it }
    }

    /** Noms officiels trouvés par le contenu → nom de jaquette réellement présent chez libretro (sinon le plus proche, sinon rien). */
    suspend fun resolve(games: List<Game>, identified: Map<String, String>): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for ((system, list) in games.groupBy { it.system }) {
            val idx = runCatching { index(system) }.getOrNull()
            for (g in list) {
                val name = identified[g.path] ?: continue
                if (idx == null) { out[g.path] = name; continue }
                val exact = idx[CoverMatcher.key(name)]?.firstOrNull { it == name }
                (exact ?: CoverMatcher.match(name, idx))?.let { out[g.path] = it }
            }
        }
        return out
    }

    /** chemin du jeu → nom de jaquette, pour les jeux dont on a trouvé la jaquette. */
    suspend fun match(games: List<Game>): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for ((system, list) in games.groupBy { it.system }) {
            val idx = runCatching { index(system) }.getOrNull() ?: continue
            // Arcade : le fichier porte le nom court de MAME, on cherche la jaquette avec le titre complet.
            val titles = if (system == "arcade") runCatching { arcadeNames() }.getOrDefault(emptyMap()) else emptyMap()
            for (g in list) {
                val name = titles[g.baseName.lowercase()]?.let(ArcadeNames::asThumbnailName) ?: g.baseName
                CoverMatcher.match(name, idx)?.let { out[g.path] = it }
            }
        }
        return out
    }
}

data class Rename(val from: String, val to: String)
/** Feuille de disque (.cue / .gdi / .m3u) dont le contenu cite des fichiers renommés : [content] est le nouveau texte. */
data class SheetEdit(val path: String, val content: String)
data class RenamePlan(
    val games: List<Rename>, val companions: List<Rename>, val skippedDiscs: Int, val skippedExisting: Int,
    val edits: List<SheetEdit> = emptyList(),
)

/** Renomme les jeux d'après leur jaquette, avec leurs sauvegardes et leurs pistes. Rien n'est écrasé (mv -n) et tout est annulable. */
class RomRenamer(private val shell: PrivilegedShell, private val logFile: File) {
    companion object {
        val sheetExt = setOf("cue", "gdi", "m3u")
        private val saveExt = Regex("^(sav|srm|dsv|eep|fla|mpk|sra|rtc|ss\\d|state.*|[a-z0-9]+\\.sav)$", RegexOption.IGNORE_CASE)
        val saveDirs = listOf(
            "/storage/emulated/0/RetroArch/saves", "/storage/emulated/0/RetroArch/states",
            "/storage/emulated/0/Android/data/com.retroarch.aarch64/files/saves", "/storage/emulated/0/Android/data/com.retroarch.aarch64/files/states",
            "/storage/emulated/0/Android/data/com.retroarch/files/saves", "/storage/emulated/0/Android/data/com.retroarch/files/states",
        )

        /**
         * [siblings] : fichiers des dossiers de jeux et de sauvegardes. [sheets] : contenu des .cue / .gdi / .m3u de ces dossiers.
         * Un jeu sur disque n'est renommé que si sa feuille a pu être lue (sinon ses pistes ne seraient plus retrouvées).
         */
        fun plan(
            games: List<Game>, covers: Map<String, String>, siblings: List<String>, existing: Set<String>,
            sheets: Map<String, String> = emptyMap(),
        ): RenamePlan {
            val moves = mutableListOf<Rename>(); val comp = mutableListOf<Rename>()
            var discs = 0; var exists = 0
            val targets = mutableSetOf<String>()
            val byDir = siblings.groupBy { it.substringBeforeLast('/') }
            for (g in games) {
                val name = covers[g.path] ?: continue
                if (name == g.baseName) continue
                val isSheet = RomOrganizer.ext(g.path) in sheetExt
                val sheet = sheets[g.path]
                if (isSheet && (sheet == null || '\uFFFD' in sheet)) { discs++; continue }
                val to = g.path.substringBeforeLast('/') + "/" + name + "." + g.fileName.substringAfterLast('.')
                if (!Cmd.validPath(to) || to in existing || !targets.add(to.lowercase())) { exists++; continue }
                moves += Rename(g.path, to)
                val prefix = g.baseName + "."
                val romDir = g.path.substringBeforeLast('/')
                // Pistes citées par la feuille (« Jeu (Track 1).bin ») : elles suivent le nouveau nom quand elles portaient l'ancien.
                if (sheet != null) for (s in byDir[romDir].orEmpty()) {
                    val file = s.substringAfterLast('/')
                    if (s == g.path || !file.startsWith(g.baseName) || file !in sheet || RomOrganizer.ext(s) in sheetExt) continue
                    val dest = "$romDir/$name${file.removePrefix(g.baseName)}"
                    if (dest !in existing && Cmd.validPath(dest) && targets.add(dest.lowercase())) comp += Rename(s, dest)
                }
                for (s in siblings) {
                    val file = s.substringAfterLast('/')
                    if (s == g.path || !file.startsWith(prefix)) continue
                    val dir = s.substringBeforeLast('/')
                    val rest = file.removePrefix(prefix)
                    if (!saveExt.matches(rest) || (dir != romDir && saveDirs.none { dir == it || dir.startsWith("$it/") })) continue
                    val dest = "$dir/$name.$rest"
                    if (dest !in existing && comp.none { it.from == s }) comp += Rename(s, dest)
                }
            }
            // Feuilles qui citent un fichier renommé (pistes d'un .cue, disques d'un .m3u) : leur contenu suit.
            val all = moves + comp
            val edits = sheets.mapNotNull { (path, content) ->
                if ('\uFFFD' in content) return@mapNotNull null
                val dir = path.substringBeforeLast('/')
                var text = content
                for (m in all.filter { it.from.substringBeforeLast('/') == dir && it.from != path }.sortedByDescending { it.from.length }) {
                    text = text.replace(m.from.substringAfterLast('/'), m.to.substringAfterLast('/'))
                }
                if (text != content) SheetEdit(path, text) else null
            }
            return RenamePlan(moves, comp, discs, exists, edits)
        }
    }

    /** Contenu des feuilles de disque des dossiers de jeux (petits fichiers texte). */
    suspend fun sheets(siblings: List<String>): Map<String, String> =
        siblings.filter { RomOrganizer.ext(it) in sheetExt && saveDirs.none { d -> it.startsWith("$d/") } && Cmd.validPath(it) }.take(400)
            .associateWith { shell.exec("head -c 65536 ${Cmd.quote(it)} 2>/dev/null").output }.filterValues { it.isNotBlank() }

    suspend fun siblings(games: List<Game>): List<String> {
        val dirs = (games.map { it.path.substringBeforeLast('/') }.distinct() + saveDirs).filter(Cmd::validPath)
        if (dirs.isEmpty()) return emptyList()
        return shell.exec("find ${dirs.joinToString(" ") { Cmd.quote(it) }} -maxdepth 2 -type f 2>/dev/null | head -n 40000").output.lines().filter { it.startsWith("/") }
    }

    /** Applique le plan : contenu des feuilles d'abord (copie gardée), puis les fichiers. Renvoie le nombre de jeux renommés. */
    suspend fun apply(plan: RenamePlan, workDir: File): Int {
        val log = mutableListOf<String>()
        workDir.mkdirs()
        val failedSheets = mutableSetOf<String>()
        for (e in plan.edits) {
            val bak = e.path + ".avant-renommage"
            if (!Cmd.validPath(e.path) || !Cmd.validPath(bak)) { failedSheets += e.path; continue }
            val tmp = File(workDir, "sheet.tmp").also { it.writeText(e.content) }
            val ok = shell.exec("cp -f ${Cmd.quote(e.path)} ${Cmd.quote(bak)} && echo OK").output.contains("OK") &&
                shell.exec("cat > ${Cmd.quote(e.path)}", stdin = tmp).ok
            if (ok) log += "E\t${e.path}\t$bak" else failedSheets += e.path
        }
        var games = 0
        // Une feuille qu'on n'a pas pu réécrire garde ses pistes telles quelles : on ne touche pas aux fichiers de son dossier.
        val blockedDirs = failedSheets.map { it.substringBeforeLast('/') }.toSet()
        for (m in plan.games + plan.companions) {
            if (!Cmd.validPath(m.from) || !Cmd.validPath(m.to) || m.from.substringBeforeLast('/') in blockedDirs) continue
            val ok = shell.exec("[ -e ${Cmd.quote(m.to)} ] || mv -n ${Cmd.quote(m.from)} ${Cmd.quote(m.to)}; [ -e ${Cmd.quote(m.from)} ] || echo OK").output.contains("OK")
            if (ok) { log += "M\t${m.to}\t${m.from}"; if (m in plan.games) games++ }
        }
        runCatching { logFile.writeText(log.joinToString("\n")) }
        return games
    }

    fun canUndo() = logFile.exists() && logFile.length() > 0

    /** Fichiers renommés au dernier renommage (ancien nom → nouveau nom), d'après le journal ; vide s'il n'y en a pas. */
    fun lastMoves(): List<Rename> = runCatching { logFile.readLines() }.getOrDefault(emptyList()).mapNotNull { l ->
        val parts = l.split('\t')
        when {
            parts.size == 3 && parts[0] == "M" -> Rename(parts[2], parts[1])
            parts.size == 2 -> Rename(parts[1], parts[0])
            else -> null
        }
    }

    /** Remet les anciens noms (et l'ancien contenu des feuilles) du dernier renommage. Renvoie le nombre de fichiers remis. */
    suspend fun undo(): Int {
        val lines = runCatching { logFile.readLines() }.getOrDefault(emptyList())
        var n = 0
        for (l in lines.reversed()) {
            val parts = l.split('\t')
            // Ancien format du journal : « nouveau<TAB>ancien ».
            val (kind, a, b) = if (parts.size == 3) Triple(parts[0], parts[1], parts[2]) else if (parts.size == 2) Triple("M", parts[0], parts[1]) else continue
            if (!Cmd.validPath(a) || !Cmd.validPath(b)) continue
            if (kind == "E") { shell.exec("[ -e ${Cmd.quote(b)} ] && mv -f ${Cmd.quote(b)} ${Cmd.quote(a)}"); continue }
            if (shell.exec("[ -e ${Cmd.quote(b)} ] || mv -n ${Cmd.quote(a)} ${Cmd.quote(b)}; [ -e ${Cmd.quote(a)} ] || echo OK").output.contains("OK")) n++
        }
        runCatching { logFile.delete() }
        return n
    }
}
