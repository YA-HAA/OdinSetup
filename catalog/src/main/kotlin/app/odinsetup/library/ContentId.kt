package app.odinsetup.library

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import app.odinsetup.catalog.Http
import java.io.File

/** Lecture des listes « No-Intro » du dépôt libretro-database : empreinte (CRC32 ou MD5) → nom officiel du jeu. */
object DatParser {
    private val game = Regex("""game \(\s*name "([^"]+)"(.*?)\n\)""", RegexOption.DOT_MATCHES_ALL)
    private val crc = Regex("""\b(?:crc|md5) ([0-9A-Fa-f]{8}|[0-9A-Fa-f]{32})\b""")

    fun parse(text: String): Map<String, String> {
        val out = HashMap<String, String>(8192)
        for (m in game.findAll(text)) {
            val name = m.groupValues[1]
            for (c in crc.findAll(m.groupValues[2])) out.putIfAbsent(c.groupValues[1].uppercase(), name)
        }
        return out
    }
}

/** Empreintes CRC32 des fichiers d'un .zip, lues dans l'annuaire central (fin du fichier) : pas besoin de décompresser. */
object ZipDirectory {
    /** [tail] = derniers octets du .zip. Renvoie les CRC32 (hexa majuscules) des fichiers de l'archive, ou vide si l'annuaire n'est pas dans [tail]. */
    fun crcs(tail: ByteArray): List<String> {
        fun u16(o: Int) = (tail[o].toInt() and 0xFF) or ((tail[o + 1].toInt() and 0xFF) shl 8)
        fun u32(o: Int) = u16(o).toLong() or (u16(o + 2).toLong() shl 16)
        var eocd = -1
        for (i in tail.size - 22 downTo maxOf(0, tail.size - 22 - 65535)) {
            if (u32(i) == 0x06054b50L) { eocd = i; break }
        }
        if (eocd < 0) return emptyList()
        val count = u16(eocd + 10); val size = u32(eocd + 12)
        // Le décalage de l'annuaire est absolu dans le fichier : on le retrouve en comptant depuis la fin.
        var p = eocd - size.toInt()
        if (p < 0 || size > tail.size) return emptyList()
        val out = mutableListOf<String>()
        repeat(count) {
            if (p + 46 > tail.size || u32(p) != 0x02014b50L) return out
            val crc = u32(p + 16)
            val nameLen = u16(p + 28); val extra = u16(p + 30); val comment = u16(p + 32)
            val isDir = nameLen > 0 && p + 46 + nameLen <= tail.size && tail[p + 46 + nameLen - 1] == '/'.code.toByte()
            if (!isDir) out += "%08X".format(crc)
            p += 46 + nameLen + extra + comment
        }
        return out
    }

    /** Sortie de `od -An -v -tx1` → octets. */
    fun fromHex(text: String): ByteArray {
        val toks = text.split(Regex("\\s+")).filter { it.length == 2 }
        return ByteArray(toks.size) { toks[it].toInt(16).toByte() }
    }
}

/**
 * Reconnaît les jeux par le contenu du fichier (CRC32) et non par son nom : jaquette et nom officiel
 * sont trouvés même si le fichier est mal nommé. Cartouches seulement (les disques demandent un autre procédé).
 */
class ContentIdentifier(private val shell: PrivilegedShell, private val http: Http, private val dir: File) {
    companion object {
        /** Console → liste No-Intro de libretro-database. */
        val dats: Map<String, String> = mapOf(
            "gb" to "Nintendo - Game Boy", "gbc" to "Nintendo - Game Boy Color", "gba" to "Nintendo - Game Boy Advance",
            "nes" to "Nintendo - Nintendo Entertainment System", "snes" to "Nintendo - Super Nintendo Entertainment System",
            "n64" to "Nintendo - Nintendo 64", "nds" to "Nintendo - Nintendo DS",
            "mastersystem" to "Sega - Master System - Mark III", "megadrive" to "Sega - Mega Drive - Genesis",
            "gamegear" to "Sega - Game Gear", "pcengine" to "NEC - PC Engine - TurboGrafx 16",
        )
        private const val BATCH = 5
        private const val MAX_SIZE = 600L * 1024 * 1024
        /** Les .n64 et .v64 n'ont pas l'ordre d'octets des listes (.z64) : leur CRC ne correspondrait à rien. */
        private val skipExt = setOf("n64", "v64", "7z")
        private val hashToken = Regex("^[0-9a-fA-F]{32}\\b")

        /** Même nettoyage que les noms de jaquettes libretro. */
        fun thumbName(name: String) = name.replace(Regex("[&*/:`<>?\\\\|\"]"), "_")
    }

    private val tables = mutableMapOf<String, Map<String, String>>()

    /** Résumé pour le diagnostic : fichiers examinés, empreintes calculées, jeux reconnus, listes chargées. */
    @Volatile var summary: String = "pas encore lancée"
        private set
    private val cacheFile = File(dir, "contentid3.tsv")

    private suspend fun table(system: String): Map<String, String>? {
        tables[system]?.let { return it }
        val dat = dats[system] ?: return null
        val cache = File(dir, "dat2-$system.tsv")
        val map: Map<String, String> = if (cache.exists() && cache.length() > 0) {
            cache.readLines().mapNotNull { l -> l.split('\t', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        } else {
            val url = "https://raw.githubusercontent.com/libretro/libretro-database/master/metadat/no-intro/" + dat.replace(" ", "%20") + ".dat"
            val r = http.get(url)
            if (r.code != 200) return null
            val parsed = DatParser.parse(r.body)
            if (parsed.isEmpty()) return null
            runCatching { dir.mkdirs(); cache.writeText(parsed.entries.joinToString("\n") { "${it.key}\t${it.value}" }) }
            parsed
        }
        return map.also { tables[system] = it }
    }

    private data class Key(val path: String, val size: Long, val mtime: Long)

    private fun loadCache(): MutableMap<String, Pair<Key, List<String>>> {
        val out = mutableMapOf<String, Pair<Key, List<String>>>()
        runCatching {
            for (l in cacheFile.readLines()) {
                val p = l.split('\t')
                if (p.size == 4) out[p[0]] = Key(p[0], p[1].toLong(), p[2].toLong()) to p[3].split(',').filter { it.isNotEmpty() }
            }
        }
        return out
    }

    private suspend fun statAll(games: List<Game>): Map<String, Pair<Long, Long>> {
        val out = mutableMapOf<String, Pair<Long, Long>>()
        for (chunk in games.chunked(60)) {
            val script = chunk.mapIndexed { i, g -> "echo @@$i; stat -c '%s %Y' ${Cmd.quote(g.path)} 2>/dev/null" }.joinToString("; ")
            val text = shell.exec(script).output
            for ((i, block) in splitBlocks(text)) {
                val t = block.trim().split(' ')
                if (t.size == 2) out[chunk.getOrNull(i)?.path ?: continue] = (t[0].toLongOrNull() ?: continue) to (t[1].toLongOrNull() ?: continue)
            }
        }
        return out
    }

    private fun splitBlocks(text: String): List<Pair<Int, String>> {
        val parts = text.split(Regex("(?m)^@@(\\d+)\\s*$"))
        val ids = Regex("(?m)^@@(\\d+)\\s*$").findAll(text).map { it.groupValues[1].toInt() }.toList()
        return ids.mapIndexed { k, id -> id to parts.getOrElse(k + 1) { "" } }
    }

    /** Dernière erreur rencontrée (pour le diagnostic). */
    @Volatile private var lastError = ""

    /**
     * Empreintes d'un fichier : MD5 du fichier entier, ou CRC32 des fichiers d'un .zip (lus dans l'annuaire, sans décompresser).
     * Un fichier à la fois : la sortie de `od` sur un lot de .zip dépassait la taille qu'Android laisse passer entre les deux processus.
     */
    private suspend fun hashOne(g: Game, size: Long): List<String> {
        val q = Cmd.quote(g.path)
        val ext = g.path.substringAfterLast('.', "").lowercase()
        if (ext == "zip") {
            for (n in listOf(4096, 65600)) {
                val bytes = ZipDirectory.fromHex(shell.exec("tail -c $n $q 2>/dev/null | od -An -v -tx1").output)
                val crcs = ZipDirectory.crcs(bytes)
                if (crcs.isNotEmpty()) return crcs
                if (bytes.size < n) break
            }
            val head = shell.exec("tail -c 4096 $q 2>/dev/null | od -An -v -tx1").output
            val b = ZipDirectory.fromHex(head)
            lastError = "zip illisible : ${g.fileName.takeLast(40)} (taille $size, ${b.size} octets lus en fin de fichier, début sans annuaire : " +
                (if (b.size >= 4) "%02x%02x%02x%02x".format(b[0], b[1], b[2], b[3]) else "vide") + ")"
            return emptyList()
        }
        // Copieurs SNES : 512 octets d'en-tête ajoutés devant la ROM, absents des listes.
        val cmd = if (g.system == "snes" && size % 1024 == 512L) "tail -c +513 $q 2>&1 | md5sum 2>&1" else "md5sum $q 2>&1"
        val out = shell.exec(cmd).output
        val h = out.lines().map { it.trim() }.firstOrNull { hashToken.containsMatchIn(it) }?.take(32)?.uppercase()
        if (h == null) lastError = "md5sum : " + out.trim().take(120)
        return listOfNotNull(h)
    }

    /**
     * chemin du jeu → nom de jaquette officiel (sans les caractères interdits dans les noms de fichiers libretro).
     * [onProgress] reçoit (fichiers lus, total).
     */
    suspend fun identify(games: List<Game>, onProgress: (Int, Int) -> Unit = { _, _ -> }): Map<String, String> {
        val todo = games.filter {
            it.system in dats && it.path.substringAfterLast('.', "").lowercase() !in skipExt && Cmd.validPath(it.path)
        }
        if (todo.isEmpty()) return emptyMap()
        val cache = loadCache()
        val stats = statAll(todo)
        val missing = todo.filter { g ->
            val st = stats[g.path] ?: return@filter false
            if (st.first > MAX_SIZE) return@filter false
            val c = cache[g.path]?.first
            c == null || c.size != st.first || c.mtime != st.second
        }
        var done = 0
        onProgress(0, missing.size)
        for (chunk in missing.chunked(BATCH)) {
            for (g in chunk) {
                val st = stats[g.path] ?: continue
                val h = runCatching { hashOne(g, st.first) }.onFailure { lastError = it.toString().take(120) }.getOrDefault(emptyList())
                // Un échec n'est pas gardé : on réessaiera au prochain passage.
                if (h.isNotEmpty()) cache[g.path] = Key(g.path, st.first, st.second) to h else cache.remove(g.path)
            }
            done += chunk.size
            onProgress(done, missing.size)
        }
        if (missing.isNotEmpty()) runCatching {
            dir.mkdirs()
            cacheFile.writeText(cache.values.joinToString("\n") { (k, v) -> "${k.path}\t${k.size}\t${k.mtime}\t${v.joinToString(",")}" })
        }
        val out = mutableMapOf<String, String>()
        var tablesOk = 0; var tablesKo = 0
        for ((system, list) in todo.groupBy { it.system }) {
            val table = runCatching { table(system) }.getOrNull()
            if (table == null) { tablesKo++; continue }
            tablesOk++
            for (g in list) {
                val name = cache[g.path]?.second.orEmpty().firstNotNullOfOrNull { table[it] } ?: continue
                out[g.path] = thumbName(name)
            }
        }
        val hashed = todo.count { cache[it.path]?.second.orEmpty().isNotEmpty() }
        summary = "${todo.size} cartouche(s) examinée(s), ${stats.size} lue(s) par stat, $hashed avec empreinte, ${out.size} reconnue(s), listes No-Intro : $tablesOk chargée(s) / $tablesKo en échec" + (if (lastError.isNotBlank()) " · dernière erreur : $lastError" else "")
        return out
    }
}
