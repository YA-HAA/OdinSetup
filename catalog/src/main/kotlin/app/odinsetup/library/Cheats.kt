package app.odinsetup.library

import app.odinsetup.autosetup.ConfigProfiles
import app.odinsetup.autosetup.ConfigTarget
import app.odinsetup.autosetup.Edit
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import app.odinsetup.catalog.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/** Un code de triche d'un fichier .cht : son numéro dans le fichier, ce qu'il fait, et s'il est allumé. */
data class Cheat(val index: Int, val name: String, val on: Boolean)

/**
 * Codes de triche de RetroArch. La base publique de libretro donne un fichier .cht par jeu ; RetroArch le charge tout seul s'il est rangé dans
 * « dossier des triches / nom du cœur / nom du jeu.cht » (cheat_manager.c). L'appli l'y dépose, avec seulement les codes choisis allumés.
 */
object CheatBook {
    const val DIR = "${ConfigProfiles.RETROARCH_DIR}/cheats"

    /** Nom que chaque cœur se donne dans RetroArch : c'est le nom de son dossier de triches. */
    val coreFolder: Map<String, String> = mapOf(
        "gambatte" to "Gambatte", "mgba" to "mGBA", "nestopia" to "Nestopia", "snes9x" to "Snes9x",
        "mupen64plus_next_gles3" to "Mupen64Plus-Next", "genesis_plus_gx" to "Genesis Plus GX", "mednafen_saturn" to "Beetle Saturn",
        "mednafen_pce_fast" to "Beetle PCE Fast", "fbneo" to "FinalBurn Neo", "picodrive" to "PicoDrive", "swanstation" to "SwanStation",
    )

    /** Réglages de RetroArch : où sont les triches, et les appliquer dès que le jeu s'ouvre. */
    val target = ConfigTarget(
        "RetroArch : codes de triche", listOf("com.retroarch.aarch64", "com.retroarch"),
        listOf("com.retroarch.aarch64", "com.retroarch").map { "/sdcard/Android/data/$it/files/retroarch.cfg" }, null,
        listOf(Edit(null, "cheat_database_path", "\"$DIR\""), Edit(null, "apply_cheats_after_load", "\"true\"")),
    )

    /** Dossier de la base libretro pour cette console ; null si RetroArch ne la lance pas ici. */
    fun folder(system: String): String? = if (system in GameLauncher.cores) LibrarySystems.thumbnails[system] else null

    /** Où RetroArch cherchera les triches de ce jeu. */
    fun pathFor(game: Game): String? = GameLauncher.cores[game.system]?.let { coreFolder[it] }?.let { "$DIR/$it/${game.baseName}.cht" }

    private val line = Regex("^\\s*cheat(\\d+)_(desc|enable)\\s*=\\s*\"?(.*?)\"?\\s*$")

    fun parse(text: String): List<Cheat> {
        val names = sortedMapOf<Int, String>(); val on = mutableSetOf<Int>()
        for (l in text.lineSequence()) {
            val m = line.find(l) ?: continue
            val i = m.groupValues[1].toIntOrNull() ?: continue
            if (m.groupValues[2] == "desc") names[i] = m.groupValues[3].trim() else if (m.groupValues[3].equals("true", ignoreCase = true)) on += i
        }
        return names.filterValues { it.isNotEmpty() }.map { (i, n) -> Cheat(i, n, i in on) }
    }

    /** Le même fichier avec seulement les codes [enabled] allumés ; tout le reste est gardé tel quel. */
    fun withEnabled(text: String, enabled: Set<Int>): String {
        val seen = mutableSetOf<Int>()
        val out = text.lines().map { it.trimEnd('\r') }.mapTo(mutableListOf()) { l ->
            val m = line.find(l)
            if (m == null || m.groupValues[2] != "enable") l
            else { val i = m.groupValues[1].toInt(); seen += i; "cheat${i}_enable = ${i in enabled}" }
        }
        // Un code sans ligne « enable » en reçoit une : sans elle, RetroArch le laisserait toujours éteint.
        (enabled - seen).sorted().forEach { out += "cheat${it}_enable = true" }
        return out.joinToString("\n")
    }

    private val regions = linkedMapOf(
        "USA" to setOf("usa", "u", "ue", "canada"), "Europe" to setOf("europe", "e", "ue", "france", "f", "fr", "germany", "g", "spain", "s", "italy", "i", "australia", "a", "uk"),
        "Japon" to setOf("japan", "j"), "Monde" to setOf("world", "w"),
    )
    private val letterTags = Regex("\\(([A-Z])\\)")

    /** Régions citées dans un nom de fichier, aux deux façons de les écrire : « (Europe) » et « (E) ». */
    fun regionsOf(name: String): Set<String> {
        val tags = CoverMatcher.tagsOf(name) + letterTags.findAll(name).map { it.groupValues[1].lowercase() }
        return regions.filterValues { set -> tags.any { it in set } }.keys
    }

    /** Un code dépend de la version du jeu : vrai si la liste [list] est faite pour une autre région que le fichier [file]. */
    fun otherRegion(file: String, list: String): Boolean {
        val a = regionsOf(file); val b = regionsOf(list)
        return a.isNotEmpty() && b.isNotEmpty() && "Monde" !in a && "Monde" !in b && a.none { it in b }
    }

    /** Listes de la base qui parlent de ce jeu, la plus sûre d'abord : même région, puis la plus proche par le nom. */
    fun candidates(baseName: String, index: Map<String, List<String>>): List<String> {
        val exact = index[CoverMatcher.key(baseName)]
        val found = exact ?: CoverMatcher.match(baseName, index)?.let { index[CoverMatcher.key(it)] } ?: return emptyList()
        return found.sortedWith(compareBy({ otherRegion(baseName, it) }, { -CoverMatcher.score(baseName, it) }, { it }))
    }

    /** Ce qui distingue une liste d'une autre pour le même jeu : sa région et l'outil d'origine (« USA · GameShark »). */
    fun label(list: String): String = Regex("\\(([^)]+)\\)").findAll(list).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() && !Regex("^(En|Fr|De|Es|It|Nl|Pt|Sv|No|Da|Fi|Ja)(,.*)?$").matches(it) }.joinToString(" · ").ifEmpty { "Liste libre" }
}

/** Lit la base de triches de libretro (GitHub) : la liste des jeux par console est gardée sur l'appareil, chaque fichier n'est pris qu'à la demande. */
class CheatRepository(private val http: Http, private val dir: File) {
    private val memory = mutableMapOf<String, Map<String, List<String>>>()

    private suspend fun tree(url: String): Map<String, String>? {
        var r = http.get(url)
        if (r.code != 200) r = http.get(url, useToken = false)
        if (r.code != 200) return null
        return runCatching {
            Json.parseToJsonElement(r.body).jsonObject["tree"]!!.jsonArray.associate { it.jsonObject["path"]!!.jsonPrimitive.content to it.jsonObject["sha"]!!.jsonPrimitive.content }
        }.getOrNull()
    }

    /** Index « clé du titre → fichiers » d'une console ; null si la liste n'a pas pu être lue. */
    suspend fun index(system: String): Map<String, List<String>>? {
        memory[system]?.let { return it }
        val folder = CheatBook.folder(system) ?: return null
        val cache = File(dir, "$system.txt")
        val names = withContext(Dispatchers.IO) { cache.takeIf { it.exists() && it.length() > 0 && System.currentTimeMillis() - it.lastModified() < MAX_AGE_MS }?.readLines() }
            ?: tree("$API/git/trees/master:cht")?.get(folder)?.let { sha -> tree("$API/git/trees/$sha") }?.keys?.filter { it.endsWith(".cht") }?.map { it.removeSuffix(".cht") }
                ?.also { list -> if (list.isNotEmpty()) withContext(Dispatchers.IO) { runCatching { dir.mkdirs(); cache.writeText(list.joinToString("\n")) } } }
            ?: withContext(Dispatchers.IO) { cache.takeIf { it.exists() }?.readLines() } ?: return null
        return CoverMatcher.index(names).also { memory[system] = it }
    }

    /** Le texte d'une liste, ou null s'il n'a pas pu être lu ou ne contient aucun code. */
    suspend fun read(system: String, name: String): String? {
        val folder = CheatBook.folder(system) ?: return null
        fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        val r = http.get("https://raw.githubusercontent.com/libretro/libretro-database/master/cht/${enc(folder)}/${enc("$name.cht")}", useToken = false)
        return r.body.takeIf { r.code == 200 && it.length < 2_000_000 && CheatBook.parse(it).isNotEmpty() }
    }

    private companion object {
        const val API = "https://api.github.com/repos/libretro/libretro-database"
        const val MAX_AGE_MS = 30L * 24 * 3600 * 1000
    }
}

/** Pose, relit et retire le fichier de triches d'un jeu. */
class CheatFiles(private val shell: PrivilegedShell, private val workDir: File) {
    suspend fun read(game: Game): String? {
        val path = CheatBook.pathFor(game)?.takeIf(Cmd::validPath) ?: return null
        val r = shell.exec("cat ${Cmd.quote(path)} 2>/dev/null")
        return r.output.takeIf { it.contains("_desc") }
    }

    suspend fun write(game: Game, text: String): Boolean {
        val path = CheatBook.pathFor(game)?.takeIf(Cmd::validPath) ?: return false
        val tmp = File(workDir, "triches.tmp").also { it.parentFile?.mkdirs(); it.writeText(text) }
        shell.exec("mkdir -p ${Cmd.quote(path.substringBeforeLast('/'))}")
        return try { shell.exec("cat > ${Cmd.quote(path)}", stdin = tmp).ok } finally { tmp.delete() }
    }

    suspend fun remove(game: Game): Boolean {
        val path = CheatBook.pathFor(game)?.takeIf(Cmd::validPath) ?: return false
        return shell.exec("rm -f ${Cmd.quote(path)}").ok
    }
}
