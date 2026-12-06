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

/** Liste des jaquettes d'une console (dépôt GitHub libretro-thumbnails), gardée sur l'appareil après le premier téléchargement. */
class CoverRepository(private val http: Http, private val cacheDir: File) {
    private val memory = mutableMapOf<String, Map<String, List<String>>>()

    suspend fun index(system: String): Map<String, List<String>>? {
        memory[system]?.let { return it }
        val folder = LibrarySystems.thumbnails[system] ?: return null
        if (system == "arcade") return null // noms courts de MAME : pas de rapprochement possible par le titre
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

    /** chemin du jeu → nom de jaquette, pour les jeux dont on a trouvé la jaquette. */
    suspend fun match(games: List<Game>): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for ((system, list) in games.groupBy { it.system }) {
            val idx = runCatching { index(system) }.getOrNull() ?: continue
            for (g in list) CoverMatcher.match(g.baseName, idx)?.let { out[g.path] = it }
        }
        return out
    }
}

data class Rename(val from: String, val to: String)
data class RenamePlan(val games: List<Rename>, val companions: List<Rename>, val skippedDiscs: Int, val skippedExisting: Int)

/** Renomme les jeux d'après leur jaquette, avec leurs sauvegardes. Rien n'est écrasé (mv -n) et tout est annulable. */
class RomRenamer(private val shell: PrivilegedShell, private val logFile: File) {
    companion object {
        private val sheets = setOf("cue", "gdi", "m3u", "bin")
        private val saveExt = Regex("^(sav|srm|dsv|eep|fla|mpk|sra|rtc|ss\\d|state.*|[a-z0-9]+\\.sav)$", RegexOption.IGNORE_CASE)
        val saveDirs = listOf(
            "/storage/emulated/0/RetroArch/saves", "/storage/emulated/0/RetroArch/states",
            "/storage/emulated/0/Android/data/com.retroarch.aarch64/files/saves", "/storage/emulated/0/Android/data/com.retroarch.aarch64/files/states",
            "/storage/emulated/0/Android/data/com.retroarch/files/saves", "/storage/emulated/0/Android/data/com.retroarch/files/states",
        )

        /** [siblings] : fichiers des dossiers de jeux et de sauvegardes (pour renommer les sauvegardes avec le jeu). */
        fun plan(games: List<Game>, covers: Map<String, String>, siblings: List<String>, existing: Set<String>): RenamePlan {
            val moves = mutableListOf<Rename>(); val comp = mutableListOf<Rename>()
            var discs = 0; var exists = 0
            val targets = mutableSetOf<String>()
            for (g in games) {
                val name = covers[g.path] ?: continue
                if (name == g.baseName) continue
                if (RomOrganizer.ext(g.path) in sheets) { discs++; continue }
                val to = g.path.substringBeforeLast('/') + "/" + name + "." + g.fileName.substringAfterLast('.')
                if (!Cmd.validPath(to) || to in existing || !targets.add(to.lowercase())) { exists++; continue }
                moves += Rename(g.path, to)
                val prefix = g.baseName + "."
                val romDir = g.path.substringBeforeLast('/')
                for (s in siblings) {
                    val file = s.substringAfterLast('/')
                    if (s == g.path || !file.startsWith(prefix)) continue
                    val dir = s.substringBeforeLast('/')
                    val rest = file.removePrefix(prefix)
                    if (!saveExt.matches(rest) || (dir != romDir && saveDirs.none { dir == it || dir.startsWith("$it/") })) continue
                    val dest = "$dir/$name.$rest"
                    if (dest !in existing) comp += Rename(s, dest)
                }
            }
            return RenamePlan(moves, comp, discs, exists)
        }
    }

    suspend fun siblings(games: List<Game>): List<String> {
        val dirs = (games.map { it.path.substringBeforeLast('/') }.distinct() + saveDirs).filter(Cmd::validPath)
        if (dirs.isEmpty()) return emptyList()
        return shell.exec("find ${dirs.joinToString(" ") { Cmd.quote(it) }} -maxdepth 2 -type f 2>/dev/null | head -n 40000").output.lines().filter { it.startsWith("/") }
    }

    /** Applique le plan. Renvoie le nombre de jeux renommés. */
    suspend fun apply(plan: RenamePlan): Int {
        val done = mutableListOf<Rename>()
        var games = 0
        for (m in plan.games + plan.companions) {
            if (!Cmd.validPath(m.from) || !Cmd.validPath(m.to)) continue
            val ok = shell.exec("[ -e ${Cmd.quote(m.to)} ] || mv -n ${Cmd.quote(m.from)} ${Cmd.quote(m.to)}; [ -e ${Cmd.quote(m.from)} ] || echo OK").output.contains("OK")
            if (ok) { done += m; if (m in plan.games) games++ }
        }
        runCatching { logFile.writeText(done.joinToString("\n") { it.to + "\t" + it.from }) }
        return games
    }

    fun canUndo() = logFile.exists() && logFile.length() > 0

    /** Remet les anciens noms du dernier renommage. Renvoie le nombre de fichiers remis. */
    suspend fun undo(): Int {
        val lines = runCatching { logFile.readLines() }.getOrDefault(emptyList())
        var n = 0
        for (l in lines.reversed()) {
            val now = l.substringBefore('\t'); val old = l.substringAfter('\t', "")
            if (!Cmd.validPath(now) || !Cmd.validPath(old)) continue
            if (shell.exec("[ -e ${Cmd.quote(old)} ] || mv -n ${Cmd.quote(now)} ${Cmd.quote(old)}; [ -e ${Cmd.quote(now)} ] || echo OK").output.contains("OK")) n++
        }
        runCatching { logFile.delete() }
        return n
    }
}
