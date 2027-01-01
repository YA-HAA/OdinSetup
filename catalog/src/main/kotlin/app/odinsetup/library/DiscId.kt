package app.odinsetup.library

import app.odinsetup.autosetup.RomOrganizer
import app.odinsetup.booster.Cmd
import app.odinsetup.catalog.Http
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException

/**
 * Ce qu'on lit dans un jeu sur disque sans le décompresser.
 * [serial] : « GALE01 », « SLUS-00594 », « T-8101N »… [disc] : numéro du disque quand le jeu en a plusieurs.
 * [broken] : raison si le fichier est abîmé (tronqué, piste manquante). [note] : pourquoi on n'a pas de numéro de série.
 * [odd] : le format devrait être lisible et ne l'est pas (fichier suspect).
 * [soft] : le numéro peut légitimement manquer dans la liste officielle (jeu converti ou acheté en ligne) : pas de verdict « inconnu ».
 */
data class DiscInfo(
    val serial: String? = null, val disc: Int? = null, val version: Int? = null,
    val broken: String? = null, val note: String? = null, val odd: Boolean = false, val soft: Boolean = false,
)

/** Lecture des en-têtes de jeux sur disque : quelques octets par fichier, aucune décompression. */
object DiscFormats {
    /** Consoles à disque dont on sait lire le numéro de série. */
    val systems = setOf("gc", "wii", "psx", "ps2", "psp", "saturn", "dreamcast")

    private fun u8(b: ByteArray, o: Int) = b[o].toInt() and 0xFF
    fun u32be(b: ByteArray, o: Int): Long = (u8(b, o).toLong() shl 24) or (u8(b, o + 1).toLong() shl 16) or (u8(b, o + 2).toLong() shl 8) or u8(b, o + 3).toLong()
    fun u32le(b: ByteArray, o: Int): Long = u8(b, o).toLong() or (u8(b, o + 1).toLong() shl 8) or (u8(b, o + 2).toLong() shl 16) or (u8(b, o + 3).toLong() shl 24)
    fun u64be(b: ByteArray, o: Int): Long = (u32be(b, o) shl 32) or u32be(b, o + 4)
    fun u64le(b: ByteArray, o: Int): Long = u32le(b, o) or (u32le(b, o + 4) shl 32)
    private fun ascii(b: ByteArray, o: Int, n: Int) = String(b, o, n, Charsets.ISO_8859_1)

    // --- GameCube / Wii --------------------------------------------------------------------------
    class Nintendo(val id: String, val disc: Int, val version: Int, val wii: Boolean)
    private val gameId = Regex("[A-Z0-9]{6}")

    /** En-tête d'un disque GameCube ou Wii placé à [o] dans [h] (0x20 octets au moins) ; null si ce n'en est pas un. */
    fun nintendo(h: ByteArray, o: Int = 0): Nintendo? {
        if (o < 0 || h.size < o + 0x20) return null
        val id = ascii(h, o, 6)
        if (!gameId.matches(id)) return null
        val wii = u32be(h, o + 0x18) == 0x5D1C9EA3L
        val gc = u32be(h, o + 0x1C) == 0xC2339F3DL
        if (!wii && !gc) return null
        return Nintendo(id, u8(h, o + 6) + 1, u8(h, o + 7), wii)
    }

    /** Dans un .rvz / .wia, l'en-tête du disque est recopié tel quel à cet endroit. */
    const val WIA_DISC_HEADER = 0x58

    /** Fichier .rvz / .wia : taille que le fichier annonce pour lui-même ; null si ce n'est pas ce format. */
    fun wiaDeclaredSize(h: ByteArray): Long? {
        if (h.size < 0x34) return null
        val magic = ascii(h, 0, 3)
        if ((magic != "RVZ" && magic != "WIA") || u8(h, 3) != 1) return null
        return u64be(h, 0x2C)
    }

    /** Fichier .wbfs : position de l'en-tête du disque (un secteur du conteneur) ; null si ce n'est pas ce format. */
    fun wbfsDiscOffset(h: ByteArray): Int? {
        if (h.size < 10 || ascii(h, 0, 4) != "WBFS") return null
        val shift = u8(h, 8)
        return if (shift in 9..15) 1 shl shift else null
    }

    class Gcz(val firstBlock: Long, val compressed: Boolean)

    /** [h] = 40 premiers octets d'un .gcz : position du premier bloc (celui qui contient l'en-tête du disque). */
    fun gcz(h: ByteArray): Gcz? {
        if (h.size < 40 || u32le(h, 0) != 0xB10BC001L) return null
        val blocks = u32le(h, 28)
        if (blocks <= 0 || blocks > 4_000_000) return null
        val pointer = u64le(h, 32)
        // Bit 63 : bloc rangé sans compression.
        return Gcz(32 + blocks * 12 + (pointer and Long.MAX_VALUE), pointer >= 0)
    }

    /** Début d'un bloc compressé zlib : les [want] premiers octets, ou moins si [data] est trop court. */
    fun inflateStart(data: ByteArray, want: Int): ByteArray? = try {
        val inf = java.util.zip.Inflater()
        inf.setInput(data)
        val out = ByteArray(want)
        var n = 0
        while (n < want) { val k = inf.inflate(out, n, want - n); if (k <= 0) break; n += k }
        inf.end()
        if (n >= 0x20) out.copyOf(n) else null
    } catch (e: Exception) { null }

    // --- CHD -------------------------------------------------------------------------------------
    /** Fichier .chd version 5 : vrai s'il est incomplet (sa table des blocs, écrite à la fin, tombe hors du fichier) ; null si ce n'est pas un CHD v5. */
    fun chdTruncated(h: ByteArray, fileSize: Long): Boolean? {
        if (h.size < 56 || ascii(h, 0, 8) != "MComprHD" || u32be(h, 12) != 5L) return null
        val map = u64be(h, 40)
        val meta = u64be(h, 48)
        return map <= 0 || map >= fileSize || meta < 0 || meta >= fileSize
    }

    // --- ISO 9660 --------------------------------------------------------------------------------
    /** Nombre de secteurs annoncé par le système de fichiers ISO 9660 dont le descripteur principal est à [o] dans [b] ; null s'il n'y est pas. */
    fun isoBlocks(b: ByteArray, o: Int): Long? {
        if (o < 0 || b.size < o + 0x58 || u8(b, o) != 1 || ascii(b, o + 1, 5) != "CD001") return null
        return u32le(b, o + 0x50).takeIf { it > 0 }
    }

    /** Répertoire racine annoncé par le descripteur principal ISO 9660 placé à [o] dans [b] : (secteur, taille en octets) ; null s'il n'y est pas. */
    fun isoRoot(b: ByteArray, o: Int): Pair<Long, Long>? {
        if (o < 0 || b.size < o + 190 || u8(b, o) != 1 || ascii(b, o + 1, 5) != "CD001") return null
        return u32le(b, o + 158) to u32le(b, o + 166)
    }

    /** Fiche d'un fichier dans un répertoire ISO 9660. */
    class IsoEntry(val name: String, val lba: Long, val size: Long)

    /** Fichiers d'un répertoire ISO 9660 ([dir] = contenu brut du répertoire, par secteurs de 2048 octets). */
    fun isoEntries(dir: ByteArray): List<IsoEntry> {
        val out = ArrayList<IsoEntry>()
        var p = 0
        while (p + 34 <= dir.size) {
            val len = u8(dir, p)
            // Longueur nulle : fin des fiches de ce secteur (une fiche ne chevauche jamais deux secteurs).
            if (len == 0) { p = (p / 2048 + 1) * 2048; continue }
            if (len < 34 || p + len > dir.size) break
            val nameLen = u8(dir, p + 32)
            if (33 + nameLen <= len) out += IsoEntry(ascii(dir, p + 33, nameLen), u32le(dir, p + 2), u32le(dir, p + 10))
            p += len
        }
        return out
    }

    // --- CSO (PSP, PS2) --------------------------------------------------------------------------
    /** Image .cso (CISO version 1) : l'ISO découpée en blocs de 2048 octets compressés un par un. [blocks] : nombre de blocs. */
    class Cso(val align: Int, val blocks: Long)

    /** [h] = 24 premiers octets d'un .cso ; null si ce n'en est pas un (ou si ses blocs ne font pas 2048 octets). */
    fun cso(h: ByteArray): Cso? {
        if (h.size < 24 || ascii(h, 0, 4) != "CISO") return null
        val total = u64le(h, 8)
        val align = u8(h, 21)
        if (u32le(h, 16) != 2048L || total <= 0 || total > (1L shl 40) || align > 8) return null
        return Cso(align, (total + 2047) / 2048)
    }

    /** Position d'un bloc d'après deux entrées consécutives de la table ([index] = 8 octets) : (début, longueur, compressé) ; null si incohérent. */
    fun csoBlock(index: ByteArray, align: Int): Triple<Long, Int, Boolean>? {
        if (index.size < 8) return null
        val a = u32le(index, 0)
        val from = (a and 0x7FFFFFFFL) shl align
        val n = ((u32le(index, 4) and 0x7FFFFFFFL) shl align) - from
        if (n <= 0 || n > 4096) return null
        // Bit 31 : bloc rangé tel quel, sans compression.
        return Triple(from, n.toInt(), a and 0x80000000L == 0L)
    }

    /** Bloc compressé sans en-tête (« raw deflate ») : ses [want] octets d'origine, ou null s'il est illisible. */
    fun inflateRaw(data: ByteArray, want: Int): ByteArray? = try {
        val inf = java.util.zip.Inflater(true)
        // Sans en-tête, le décompresseur demande un octet de plus que les données.
        inf.setInput(data.copyOf(data.size + 1))
        val out = ByteArray(want)
        var n = 0
        while (n < want) { val k = inf.inflate(out, n, want - n); if (k <= 0) break; n += k }
        inf.end()
        if (n == want) out else null
    } catch (e: Exception) { null }

    // --- PlayStation / PS2 / PSP -----------------------------------------------------------------
    /** « SLUS_005.94 », « SCES-50916 », « ULUS-10041 »… */
    val psSerialRegex = Regex("(?<![A-Z0-9])((?:SL|SC|PA|PB|PC|PD|PE|PT|PU|SI|ES|TC|TL|UL|UC|NP|LS)[A-Z]{2})[_-]([0-9]{3})\\.?([0-9]{2})(?![0-9])")
    /** Motif équivalent pour `grep -E`, sur un texte déjà découpé en morceaux. */
    const val PS_GREP = "^[A-Z]{4}[_-][0-9]{3}[.]?[0-9]{2}"

    /** Numéro de série PlayStation trouvé dans un texte, sous sa forme habituelle (« SLUS-00594 »). */
    fun psSerial(text: String): String? = psSerialRegex.find(text)?.let { it.groupValues[1] + "-" + it.groupValues[2] + it.groupValues[3] }

    private val sfoSerialRegex = Regex("(?<![A-Z0-9])((?:SL|SC|PA|PB|PC|PD|PE|PT|PU|SI|ES|TC|TL|UL|UC|NP|LS)[A-Z]{2})-?([0-9]{5})(?![0-9])")

    /** Numéro écrit sans séparateur dans la fiche d'un .pbp (« SLUS00594 ») → « SLUS-00594 ». */
    fun sfoSerial(text: String): String? = sfoSerialRegex.find(text)?.let { it.groupValues[1] + "-" + it.groupValues[2] }

    /** Vrai si [h] ouvre un fichier .pbp (jeu PSP ou PlayStation converti). */
    fun isPbp(h: ByteArray): Boolean = h.size >= 8 && h[0].toInt() == 0 && ascii(h, 1, 3) == "PBP"

    // --- Saturn / Dreamcast ----------------------------------------------------------------------
    class Sega(val saturn: Boolean, val product: String, val disc: Int?)
    private val discOf = Regex("(\\d+)/(\\d+)")

    /** En-tête Saturn (« SEGA SEGASATURN ») ou Dreamcast (« SEGA SEGAKATANA ») au début de la piste de données (secteurs de 2048 ou de 2352 octets). */
    fun sega(b: ByteArray): Sega? {
        for (o in intArrayOf(0, 16)) {
            if (b.size < o + 0x50) continue
            val hw = ascii(b, o, 16)
            val saturn = hw.startsWith("SEGA SEGASATURN")
            if (!saturn && !hw.startsWith("SEGA SEGAKATANA")) continue
            val product = ascii(b, o + (if (saturn) 0x20 else 0x40), 10).trim().takeWhile { it > ' ' && it < '\u007f' }
            if (product.isEmpty()) return null
            // « CD-1/2 » (Saturn) ou « GD-ROM1/2 » (Dreamcast) : disque 1 sur 2. Un jeu à disque unique ne donne pas de numéro.
            val device = ascii(b, o + (if (saturn) 0x38 else 0x25), if (saturn) 8 else 11)
            val disc = discOf.find(device)?.let { m -> m.groupValues[1].toIntOrNull()?.takeIf { (m.groupValues[2].toIntOrNull() ?: 1) > 1 } }
            return Sega(saturn, product, disc)
        }
        return null
    }

    // --- Feuilles de disque ----------------------------------------------------------------------
    private val cueFile = Regex("(?im)^\\s*FILE\\s+(?:\"([^\"]+)\"|(\\S+))")
    private val gdiLine = Regex("(?m)^\\s*(\\d+)\\s+\\d+\\s+\\d+\\s+\\d+\\s+(?:\"([^\"]+)\"|(\\S+))\\s+-?\\d+")

    /** Fichiers cités par un .cue, dans l'ordre. */
    fun cueFiles(text: String): List<String> = cueFile.findAll(text).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList()

    /** Pistes d'un .gdi : (numéro, fichier). */
    fun gdiTracks(text: String): List<Pair<Int, String>> =
        gdiLine.findAll(text).map { it.groupValues[1].toInt() to it.groupValues[2].ifEmpty { it.groupValues[3] } }.toList()

    /** Disques cités par un .m3u. */
    fun m3uFiles(text: String): List<String> = text.lines().map { it.trim().trimStart('\uFEFF') }.filter { it.isNotEmpty() && !it.startsWith("#") }

    /** Chemin d'un fichier cité par une feuille, à côté d'elle ; null si le nom sort de son dossier. */
    fun sibling(sheetPath: String, name: String): String? {
        val n = name.replace('\\', '/').trim()
        if (n.isEmpty() || n.startsWith("/") || n.split('/').any { it == ".." || it.isEmpty() }) return null
        return (sheetPath.substringBeforeLast('/') + "/" + n).takeIf { Cmd.validPath(it) }
    }
}

/** Listes « Redump » de libretro-database : numéro de série → nom officiel du jeu (le même nom que les jaquettes libretro). */
object SerialDb {
    val dats: Map<String, String> = mapOf(
        "gc" to "Nintendo - GameCube", "wii" to "Nintendo - Wii", "psx" to "Sony - PlayStation", "ps2" to "Sony - PlayStation 2",
        "psp" to "Sony - PlayStation Portable", "saturn" to "Sega - Saturn", "dreamcast" to "Sega - Dreamcast",
    )

    fun url(system: String): String? = dats[system]?.let { "https://raw.githubusercontent.com/libretro/libretro-database/master/metadat/redump/" + it.replace(" ", "%20") + ".dat" }

    private val nameLine = Regex("^name \"(.*)\"$")
    private val serialRx = Regex("\\bserial \"([^\"]+)\"")
    private val psKey = Regex("^[A-Z]{4}-[0-9]{5}")
    private val revision = Regex("\\(Rev [0-9A-Za-z]+\\)|\\(v[0-9][0-9.]*\\)")

    private fun plain(s: String) = s.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    /** Clé de recherche d'un numéro de série tel qu'il est écrit dans la liste (« DL-DOL-GW7P-EUR » → « GW7P », « SLES-55345/ANZ » → « SLES-55345 »). */
    fun datKey(system: String, raw: String): String? = when (system) {
        "gc" -> raw.split('-').let { p -> if (p.size >= 3 && p[0] == "DL" && p[1] == "DOL" && p[2].length == 4) p[2] else null }
        "wii" -> raw.split('-').let { p -> if (p.size >= 2 && p[0] == "RVL" && p[1].length == 4) p[1] else null }
        "psx", "ps2", "psp" -> if (psKey.containsMatchIn(raw)) raw.take(10) else null
        else -> plain(raw).takeIf { it.length >= 4 }
    }

    /** Clé de recherche d'un numéro lu sur le disque. */
    fun discKey(system: String, serial: String): String? = when (system) {
        "gc", "wii" -> serial.take(4).takeIf { it.length == 4 }
        "psx", "ps2", "psp" -> serial.take(10).takeIf { psKey.matches(it) }
        else -> plain(serial).takeIf { it.length >= 4 }
    }

    /** (clé, nom du jeu) de chaque entrée d'une liste Redump (format clrmamepro). */
    fun parse(system: String, text: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(8192)
        val seen = HashSet<String>()
        var inGame = false
        var name: String? = null
        for (raw in text.lineSequence()) {
            val l = raw.trim()
            if (l == "game (") { inGame = true; name = null; continue }
            if (!inGame) continue
            if (name == null) { nameLine.find(l)?.let { name = it.groupValues[1] }; continue }
            val n = name ?: continue
            for (m in serialRx.findAll(l)) {
                val k = datKey(system, m.groupValues[1]) ?: continue
                if (seen.add(k + "\u0000" + n)) out += k to n
            }
        }
        return out
    }

    /** Parmi les jeux qui portent ce numéro : celui du bon disque et de la bonne révision, sinon le premier sans mention de révision. */
    fun choose(names: List<String>, disc: Int?, version: Int?): String? {
        if (names.isEmpty()) return null
        var c = names
        if (disc != null) names.filter { Regex("\\(Dis[ck] $disc\\)").containsMatchIn(it) }.takeIf { it.isNotEmpty() }?.let { c = it }
        if (version != null && version > 0) c.firstOrNull { it.contains("(Rev $version)") }?.let { return it }
        return c.firstOrNull { !revision.containsMatchIn(it) } ?: c.first()
    }

    /**
     * Nom officiel pour un numéro lu sur le disque. Saturn / Dreamcast : le numéro du disque peut être plus court ou
     * plus long que celui de la liste (préfixe « MK », suffixe de région « -50 »), d'où le rapprochement par début commun.
     */
    fun lookup(system: String, table: Map<String, List<String>>, serial: String, disc: Int? = null, version: Int? = null): String? {
        val k = discKey(system, serial) ?: return null
        table[k]?.let { return choose(it, disc, version) }
        if (system != "saturn" && system != "dreamcast") return null
        val alt = if (k.startsWith("MK")) k.removePrefix("MK") else "MK$k"
        table[alt]?.let { return choose(it, disc, version) }
        var best: String? = null
        var bestLen = 0
        for (key in table.keys) {
            for (cand in arrayOf(k, alt)) {
                val common = minOf(key.length, cand.length)
                if (common >= 5 && common > bestLen && (key.startsWith(cand) || cand.startsWith(key))) { best = key; bestLen = common }
            }
        }
        return best?.let { choose(table.getValue(it), disc, version) }
    }

    /** Même nettoyage que les noms de fichiers des jaquettes libretro. */
    fun thumbName(name: String) = name.replace(Regex("[&*/:`<>?\\\\|\"]"), "_")
}

/**
 * Reconnaît les jeux sur disque par leur contenu (numéro de série lu dans le fichier) et vérifie qu'ils sont entiers :
 * fichier tronqué, piste manquante. Le résultat est gardé tant que le fichier ne change pas.
 */
class DiscIdentifier(private val files: FileAccess, private val http: Http, private val dir: File) {
    companion object {
        /** Début du disque parcouru pour trouver le numéro de série PlayStation (le dossier racine et SYSTEM.CNF y sont). */
        const val SCAN_BYTES = 3 * 1024 * 1024
    }

    class Result(val names: Map<String, String>, val checks: Map<String, RomCheck>, val serials: Map<String, String>)

    /** Résumé pour le diagnostic (aucun nom de jeu). */
    @Volatile var summary: String = "pas encore lancée"
        private set

    private data class Saved(val size: Long, val mtime: Long, val info: DiscInfo)
    private val cacheFile = File(dir, "discid1.tsv")
    private val tables = HashMap<String, Map<String, List<String>>>()

    private fun clean(s: String?) = s.orEmpty().replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    private fun load(): MutableMap<String, Saved> {
        val out = HashMap<String, Saved>()
        try {
            for (l in cacheFile.readLines()) {
                val p = l.split('\t')
                if (p.size != 10) continue
                out[p[0]] = Saved(p[1].toLong(), p[2].toLong(), DiscInfo(
                    p[3].ifEmpty { null }, p[4].toIntOrNull(), p[5].toIntOrNull(), p[6].ifEmpty { null }, p[7].ifEmpty { null }, p[8] == "1", p[9] == "1",
                ))
            }
        } catch (e: Exception) { /* pas encore de cache, ou cache illisible : on recalcule */ }
        return out
    }

    private fun save(all: Map<String, Saved>) {
        try {
            dir.mkdirs()
            cacheFile.writeText(all.entries.joinToString("\n") { (path, s) ->
                val i = s.info
                listOf(path, s.size, s.mtime, clean(i.serial), i.disc ?: "", i.version ?: "", clean(i.broken), clean(i.note), if (i.odd) "1" else "0", if (i.soft) "1" else "0").joinToString("\t")
            })
        } catch (e: Exception) { /* le cache est facultatif */ }
    }

    private suspend fun table(system: String): Map<String, List<String>>? {
        tables[system]?.let { return it }
        val cache = File(dir, "serial1-$system.tsv")
        val rows: List<Pair<String, String>> = if (cache.exists() && cache.length() > 0) {
            cache.readLines().mapNotNull { l -> val i = l.indexOf('\t'); if (i > 0) l.substring(0, i) to l.substring(i + 1) else null }
        } else {
            val url = SerialDb.url(system) ?: return null
            val r = http.get(url, useToken = false)
            if (r.code != 200) return null
            val parsed = SerialDb.parse(system, r.body)
            if (parsed.isEmpty()) return null
            try { dir.mkdirs(); cache.writeText(parsed.joinToString("\n") { it.first + "\t" + it.second }) } catch (e: Exception) { /* cache facultatif */ }
            parsed
        }
        val map = LinkedHashMap<String, MutableList<String>>(rows.size)
        for ((k, n) in rows) map.getOrPut(k) { mutableListOf() }.add(n)
        return map.also { tables[system] = it }
    }

    private fun mb(bytes: Long) = "${bytes / 1048576} Mo"
    private fun truncated(size: Long, expected: Long) = "fichier tronqué : ${mb(size)} au lieu de ${mb(expected)}"

    /** Octets demandés ; null si le fichier est trop court ; exception si la lecture échoue (on réessaiera au prochain passage). */
    private suspend fun need(path: String, offset: Long, len: Int, size: Long): ByteArray? {
        if (size < offset + len) return null
        return files.read(path, offset, len) ?: throw IOException("lecture impossible")
    }

    private suspend fun sizeOf(path: String): Long = files.stat(listOf(path))[path]?.first ?: throw IOException("fichier introuvable")
    private suspend fun sheet(path: String): String = files.text(path) ?: throw IOException("feuille illisible")

    private suspend fun nintendo(path: String, ext: String, size: Long): DiscInfo {
        fun from(n: DiscFormats.Nintendo?, broken: String? = null) =
            if (n == null) DiscInfo(broken = broken, note = "en-tête de disque GameCube / Wii introuvable", odd = true) else DiscInfo(n.id, n.disc, n.version, broken)
        return when (ext) {
            "iso", "gcm" -> from(need(path, 0, 0x80, size)?.let { DiscFormats.nintendo(it) })
            "rvz", "wia" -> {
                val h = need(path, 0, 0xD8, size) ?: return DiscInfo(broken = "fichier trop court pour être une image de disque")
                val declared = DiscFormats.wiaDeclaredSize(h) ?: return DiscInfo(note = "en-tête RVZ / WIA introuvable", odd = true)
                from(DiscFormats.nintendo(h, DiscFormats.WIA_DISC_HEADER), if (declared > size) truncated(size, declared) else null)
            }
            "wbfs" -> {
                val off = need(path, 0, 16, size)?.let { DiscFormats.wbfsDiscOffset(it) } ?: return DiscInfo(note = "en-tête WBFS introuvable", odd = true)
                from(need(path, off.toLong(), 0x80, size)?.let { DiscFormats.nintendo(it) })
            }
            "ciso" -> {
                val h = need(path, 0, 4, size)
                if (h == null || String(h, Charsets.ISO_8859_1) != "CISO") return DiscInfo(note = "en-tête CISO introuvable", odd = true)
                from(need(path, 0x8000, 0x80, size)?.let { DiscFormats.nintendo(it) })
            }
            "gcz" -> {
                val z = need(path, 0, 40, size)?.let { DiscFormats.gcz(it) } ?: return DiscInfo(note = "en-tête GCZ introuvable", odd = true)
                val n = minOf(4096L, size - z.firstBlock).toInt()
                if (n <= 0) return DiscInfo(broken = "fichier .gcz incomplet ou tronqué")
                val data = need(path, z.firstBlock, n, size) ?: return DiscInfo(broken = "fichier .gcz incomplet ou tronqué")
                from((if (z.compressed) DiscFormats.inflateStart(data, 0x80) else data)?.let { DiscFormats.nintendo(it) })
            }
            else -> DiscInfo(note = "format inconnu (.$ext) : numéro de série non lisible")
        }
    }

    private suspend fun chd(path: String, size: Long): DiscInfo {
        val h = need(path, 0, 64, size) ?: return DiscInfo(broken = "fichier trop court pour être un .chd")
        return if (DiscFormats.chdTruncated(h, size) == true) DiscInfo(broken = "fichier .chd incomplet ou tronqué")
        else DiscInfo(note = "format compressé (.chd) : numéro de série non lisible")
    }

    /** Un secteur (2048 octets) d'une image .cso ; null s'il est hors du fichier ou illisible. */
    private suspend fun csoSector(path: String, size: Long, c: DiscFormats.Cso, lba: Long): ByteArray? {
        if (lba < 0 || lba >= c.blocks) return null
        val (from, n, packed) = need(path, 24 + lba * 4, 8, size)?.let { DiscFormats.csoBlock(it, c.align) } ?: return null
        val data = need(path, from, n, size) ?: return null
        return if (packed) DiscFormats.inflateRaw(data, 2048) else data.takeIf { it.size >= 2048 }?.copyOf(2048)
    }

    /** Image .cso (PSP, PS2) : on lit le répertoire du disque à travers la compression, quelques blocs seulement. */
    private suspend fun cso(path: String, size: Long): DiscInfo {
        val c = need(path, 0, 24, size)?.let { DiscFormats.cso(it) } ?: return DiscInfo(note = "format compressé (.cso) inhabituel : numéro de série non lisible")
        // La table des blocs finit par la position de fin des données : plus loin que le fichier lui-même, l'image est tronquée.
        val end = need(path, 24 + c.blocks * 4, 4, size)?.let { (DiscFormats.u32le(it, 0) and 0x7FFFFFFFL) shl c.align }
        val broken = if (end == null || end > size) "fichier .cso incomplet ou tronqué" else null
        val root = csoSector(path, size, c, 16)?.let { DiscFormats.isoRoot(it, 0) }
            ?: return DiscInfo(broken = broken, note = "contenu du .cso illisible", odd = broken == null)
        var dir = ByteArray(0)
        for (i in 0 until ((root.second + 2047) / 2048).coerceIn(1, 4)) dir += csoSector(path, size, c, root.first + i) ?: break
        val entries = DiscFormats.isoEntries(dir)
        // PlayStation 2 : le programme du jeu porte le numéro de série (« SLUS_202.65 »).
        entries.firstNotNullOfOrNull { DiscFormats.psSerial(it.name) }?.let { return DiscInfo(it, broken = broken) }
        // PSP : le numéro est écrit au début du fichier UMD_DATA.BIN.
        val serial = entries.firstOrNull { it.name.startsWith("UMD_DATA.BIN") }?.let { csoSector(path, size, c, it.lba) }
            ?.let { DiscFormats.psSerial(String(it, 0, 64, Charsets.ISO_8859_1)) }
        return DiscInfo(serial, broken = broken, note = if (serial == null) "numéro de série introuvable dans le .cso" else null)
    }

    /** Fichier .pbp (jeu PSP, ou PlayStation converti) : le numéro est dans la fiche du jeu, au début du fichier. */
    private suspend fun pbp(path: String, size: Long): DiscInfo {
        val h = need(path, 0, minOf(size, 8192L).toInt(), size) ?: return DiscInfo(note = "fichier .pbp illisible")
        if (!DiscFormats.isPbp(h)) return DiscInfo(note = "en-tête PBP introuvable", odd = true)
        val serial = DiscFormats.sfoSerial(String(h, Charsets.ISO_8859_1))
        return DiscInfo(serial, note = if (serial == null) "numéro de série introuvable dans le .pbp" else null, soft = true)
    }

    /** Image ISO 9660 (secteurs de 2048 octets, ou bruts de 2352) plus petite que la taille qu'elle annonce : tronquée. */
    private suspend fun isoTruncated(path: String, size: Long): String? {
        var expected = need(path, 0x8000, 0x58, size)?.let { DiscFormats.isoBlocks(it, 0) }?.let { it * 2048 }
        if (expected == null) expected = need(path, 16L * 2352, 24 + 0x58, size)?.let { DiscFormats.isoBlocks(it, 16) ?: DiscFormats.isoBlocks(it, 24) }?.let { it * 2352 }
        val e = expected ?: return null
        // Marge : une image un peu plus courte que l'annonce existe (fin de disque non copiée) ; il doit manquer au moins 2 % et 1 Mo.
        return if (e - size > maxOf(1L shl 20, e / 50)) truncated(size, e) else null
    }

    /** Fichiers cités par une feuille, vérifiés : (chemins, raison si l'un manque). */
    private suspend fun cited(sheetPath: String, names: List<String>): Pair<List<String>, String?> {
        val paths = names.mapNotNull { DiscFormats.sibling(sheetPath, it) }
        if (paths.isEmpty()) return paths to null
        val gone = files.missing(paths)
        return paths to gone.firstOrNull()?.let { "fichier manquant : ${it.substringAfterLast('/')}" + if (gone.size > 1) " (et ${gone.size - 1} autre(s))" else "" }
    }

    private suspend fun playstation(g: Game, size: Long): DiscInfo {
        var target = g.path
        var tSize = size
        var single = true
        if (RomOrganizer.ext(target) == "m3u") {
            val (discs, gone) = cited(target, DiscFormats.m3uFiles(sheet(target)))
            if (gone != null) return DiscInfo(broken = gone)
            target = discs.firstOrNull() ?: return DiscInfo(note = "liste .m3u vide", odd = true)
            tSize = sizeOf(target)
        }
        if (RomOrganizer.ext(target) == "cue") {
            val (tracks, gone) = cited(target, DiscFormats.cueFiles(sheet(target)))
            if (gone != null) return DiscInfo(broken = gone)
            single = tracks.size == 1
            target = tracks.firstOrNull() ?: return DiscInfo(note = "feuille .cue sans piste lisible", odd = true)
            tSize = sizeOf(target)
        }
        return when (val ext = RomOrganizer.ext(target)) {
            "chd" -> chd(target, tSize)
            "cso" -> cso(target, tSize)
            "pbp" -> pbp(target, tSize)
            "iso", "bin", "img" -> {
                val serial = files.tokens(target, SCAN_BYTES, DiscFormats.psSerialRegex, DiscFormats.PS_GREP).firstNotNullOfOrNull { DiscFormats.psSerial(it) }
                DiscInfo(serial, broken = if (single) isoTruncated(target, tSize) else null, note = if (serial == null) "numéro de série introuvable au début du disque" else null)
            }
            else -> DiscInfo(note = "format compressé (.$ext) : numéro de série non lisible")
        }
    }

    private suspend fun sega(g: Game, size: Long, depth: Int = 0): DiscInfo {
        var target = g.path
        var tSize = size
        when (RomOrganizer.ext(target)) {
            "m3u" -> {
                val (discs, gone) = cited(target, DiscFormats.m3uFiles(sheet(target)))
                if (gone != null) return DiscInfo(broken = gone)
                val first = discs.firstOrNull() ?: return DiscInfo(note = "liste .m3u vide", odd = true)
                return if (depth > 0) DiscInfo(note = "liste .m3u imbriquée") else sega(Game(first, g.system, g.dir), sizeOf(first), depth + 1)
            }
            "gdi" -> {
                val tracks = DiscFormats.gdiTracks(sheet(target))
                val (paths, gone) = cited(target, tracks.map { it.second })
                if (gone != null) return DiscInfo(broken = gone)
                if (tracks.isEmpty() || paths.size != tracks.size) return DiscInfo(note = "feuille .gdi sans piste lisible", odd = true)
                // L'en-tête du jeu (IP.BIN) ouvre la piste 3, la première de la zone haute densité ; à défaut, la dernière piste.
                val i = tracks.indexOfFirst { it.first == 3 }.let { if (it < 0) tracks.lastIndex else it }
                target = paths[i]; tSize = sizeOf(target)
            }
            "cue" -> {
                val (tracks, gone) = cited(target, DiscFormats.cueFiles(sheet(target)))
                if (gone != null) return DiscInfo(broken = gone)
                target = (if (g.system == "dreamcast") tracks.getOrNull(2) else null) ?: tracks.firstOrNull() ?: return DiscInfo(note = "feuille .cue sans piste lisible", odd = true)
                tSize = sizeOf(target)
            }
        }
        return when (val ext = RomOrganizer.ext(target)) {
            "chd" -> chd(target, tSize)
            "iso", "bin", "img" -> {
                val s = need(target, 0, 0x80, tSize)?.let { DiscFormats.sega(it) }
                if (s == null) DiscInfo(note = "en-tête Sega introuvable au début de la piste") else DiscInfo(s.product, s.disc)
            }
            else -> DiscInfo(note = "format inconnu (.$ext) : numéro de série non lisible")
        }
    }

    private suspend fun inspect(g: Game, size: Long): DiscInfo {
        if (size == 0L) return DiscInfo(broken = "fichier vide")
        return when (g.system) {
            "gc", "wii" -> nintendo(g.path, RomOrganizer.ext(g.path), size)
            "psx", "ps2", "psp" -> playstation(g, size)
            else -> sega(g, size)
        }
    }

    /** [onProgress] reçoit (jeux lus, jeux à lire) pour les fichiers nouveaux ou modifiés. */
    suspend fun identify(games: List<Game>, onProgress: (Int, Int) -> Unit = { _, _ -> }): Result {
        val todo = games.filter { it.system in DiscFormats.systems && Cmd.validPath(it.path) }
        if (todo.isEmpty()) { summary = "aucun jeu sur disque"; return Result(emptyMap(), emptyMap(), emptyMap()) }
        val stats = files.stat(todo.map { it.path })
        val saved = load()
        val infos = HashMap<String, DiscInfo>()
        val keep = HashMap<String, Saved>()
        val pending = ArrayList<Game>()
        for (g in todo) {
            val st = stats[g.path] ?: continue
            val s = saved[g.path]
            if (s != null && s.size == st.first && s.mtime == st.second) { infos[g.path] = s.info; keep[g.path] = s } else pending += g
        }
        var failed = 0
        var lastError = ""
        onProgress(0, pending.size)
        pending.forEachIndexed { i, g ->
            val st = stats.getValue(g.path)
            try {
                val info = inspect(g, st.first)
                infos[g.path] = info
                keep[g.path] = Saved(st.first, st.second, info)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                // Lecture ratée : rien n'est gardé, on réessaiera au prochain passage.
                failed++; lastError = e.toString().take(100)
            }
            onProgress(i + 1, pending.size)
        }
        if (pending.isNotEmpty() || keep.size != saved.size) save(keep)

        val names = HashMap<String, String>()
        val checks = HashMap<String, RomCheck>()
        val serials = HashMap<String, String>()
        var tablesOk = 0
        var tablesKo = 0
        for ((system, list) in todo.groupBy { it.system }) {
            val anySerial = list.any { infos[it.path]?.serial != null }
            val table = if (!anySerial) null else try { table(system) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            if (anySerial) { if (table == null) tablesKo++ else tablesOk++ }
            for (g in list) {
                val info = infos[g.path] ?: continue
                info.serial?.let { serials[g.path] = it }
                val name = if (info.serial != null && table != null) SerialDb.lookup(system, table, info.serial, info.disc, info.version) else null
                if (name != null) names[g.path] = SerialDb.thumbName(name)
                when {
                    info.broken != null -> checks[g.path] = RomCheck.Broken(info.broken)
                    name != null -> checks[g.path] = RomCheck.Ok
                    info.serial != null && table != null && !info.soft -> checks[g.path] = RomCheck.Unknown("numéro de série ${info.serial} absent de la liste officielle")
                    info.odd -> checks[g.path] = RomCheck.Unknown(info.note ?: "en-tête de disque introuvable")
                }
            }
        }
        val bySystem = todo.groupBy { it.system }.entries.sortedBy { it.key }.joinToString(", ") { (k, v) ->
            "$k ${v.count { names[it.path] != null }}/${v.size}"
        }
        summary = "${todo.size} disque(s) examiné(s), ${todo.size - pending.size} repris du cache, ${serials.size} numéro(s) de série lu(s), ${names.size} reconnu(s) ($bySystem), " +
            "${checks.values.count { it is RomCheck.Broken }} abîmé(s), listes Redump : $tablesOk chargée(s) / $tablesKo en échec" +
            (if (failed > 0) " · $failed lecture(s) en échec : $lastError" else "") +
            infos.values.mapNotNull { it.note }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(4).joinToString("") { " · ${it.value} × ${it.key}" }
        return Result(names, checks, serials)
    }
}
