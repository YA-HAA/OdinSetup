package app.odinsetup.library

import app.odinsetup.catalog.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.URLEncoder

/** Identifiants ScreenScraper : ceux de développeur (demandés une fois sur le forum de ScreenScraper) et, en option, le compte de l'utilisateur (plus de quota). */
data class ScreenScraperLogin(val devId: String, val devPassword: String, val user: String = "", val password: String = "") {
    val ready: Boolean get() = devId.isNotBlank() && devPassword.isNotBlank()
}

/** Résultat d'une demande : une image, « pas de support pour ce jeu », ou une raison de s'arrêter (quota, API fermée, identifiants refusés). */
sealed class SupportResult {
    data class Image(val url: String, val extension: String) : SupportResult()
    object NotFound : SupportResult()
    data class Stop(val reason: String) : SupportResult()
}

/** Ce que la fiche d'un jeu affiche : année, genre, nombre de joueurs, note sur 20, éditeur et résumé (gardés sur l'appareil, lus hors ligne). */
data class GameInfo(val year: String = "", val genre: String = "", val players: String = "", val note: String = "", val publisher: String = "", val synopsis: String = "") {
    /** Une ligne de fichier : champs séparés par des tabulations, sans retour à la ligne. */
    fun line(): String = listOf(year, genre, players, note, publisher, synopsis).joinToString("\t") { it.replace('\t', ' ').replace("\r", "").replace("\n", "\\n") }
    /** Plus grand nombre de joueurs annoncé (« 1-4 » → 4), 0 si inconnu. */
    val maxPlayers: Int get() = Regex("\\d+").findAll(players).mapNotNull { it.value.toIntOrNull() }.maxOrNull() ?: 0
    /** Note sur 20, ou null si elle n'est pas donnée. */
    val score: Double? get() = note.replace(',', '.').toDoubleOrNull()
    val isEmpty: Boolean get() = year.isBlank() && genre.isBlank() && players.isBlank() && note.isBlank() && publisher.isBlank() && synopsis.isBlank()

    companion object {
        fun parse(line: String): GameInfo? {
            val f = line.split('\t')
            return if (f.size < 6) null else GameInfo(f[0], f[1], f[2], f[3], f[4], f[5].replace("\\n", "\n"))
        }
    }
}

/** Images « support-2D » (vrai disque ou vraie cartouche scannée) de ScreenScraper, téléchargées une fois puis lues hors ligne. */
object ScreenScraper {
    private const val API = "https://api.screenscraper.fr/api2/jeuInfos.php"
    const val SOFTNAME = "OdinSetup"

    /** Numéros de systèmes ScreenScraper ; une console absente de cette liste est ignorée. */
    val systemIds: Map<String, Int> = mapOf(
        "megadrive" to 1, "mastersystem" to 2, "nes" to 3, "snes" to 4, "gb" to 9, "gbc" to 10, "gba" to 12,
        "gc" to 13, "n64" to 14, "nds" to 15, "wii" to 16, "n3ds" to 17, "wiiu" to 18, "gamegear" to 21,
        "saturn" to 22, "dreamcast" to 23, "pcengine" to 31, "psx" to 57, "ps2" to 58, "psp" to 61,
        "arcade" to 75, "switch" to 225,
        "sega32x" to 19, "segacd" to 20, "xbox" to 32, "xbox360" to 33, "ps3" to 59,
    )

    /** Ordre de préférence des régions : celle du fichier d'abord, puis France, Europe, Monde, USA, Japon. */
    private val regionOrder = listOf("fr", "eu", "wor", "us", "ss", "jp")
    private val tagRegions = mapOf(
        "france" to "fr", "europe" to "eu", "world" to "wor", "usa" to "us", "japan" to "jp",
        "fr" to "fr", "eu" to "eu", "us" to "us", "jp" to "jp",
    )

    /** Vrai si les octets sont bien une image (PNG, JPEG, GIF, WebP) : ScreenScraper répond parfois un texte (« NOMEDIA ») avec un code 200. */
    fun isImage(b: ByteArray): Boolean {
        if (b.size < 200) return false
        fun at(i: Int) = b[i].toInt() and 0xFF
        return (at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47) || (at(0) == 0xFF && at(1) == 0xD8) ||
            (at(0) == 0x47 && at(1) == 0x49 && at(2) == 0x46) || (at(0) == 0x52 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x46)
    }

    /** Vrai si les octets ouvrent bien une vidéo (MP4 / MOV : « ftyp » ; WebM / MKV : en-tête EBML). */
    fun isVideo(b: ByteArray): Boolean {
        if (b.size < 12) return false
        fun at(i: Int) = b[i].toInt() and 0xFF
        return (at(4) == 0x66 && at(5) == 0x74 && at(6) == 0x79 && at(7) == 0x70) || (at(0) == 0x1A && at(1) == 0x45 && at(2) == 0xDF && at(3) == 0xA3)
    }

    /** Types d'image qui tiennent lieu de « support » : la cartouche ou le disque scanné ; pour l'arcade, qui n'en a pas, le bandeau lumineux de la borne. */
    fun supportTypes(system: String): List<String> =
        if (system == "arcade") listOf("support-2D", "marquee", "screenmarquee", "flyer") else listOf("support-2D")

    /** Vidéo d'aperçu : la version allégée d'abord. */
    val videoTypes = listOf("video-normalized", "video")
    /** Ce que la console affiche au démarrage du jeu : son écran-titre, sinon une capture du jeu. */
    val titleTypes = listOf("sstitle", "ss")

    /**
     * [hash] : MD5 (32 caractères) ou CRC (8 caractères) du contenu ; ScreenScraper reconnaît alors le jeu même si le fichier est mal nommé.
     * [serial] : numéro de série lu sur le disque. [gameId] : numéro du jeu chez ScreenScraper, quand on le connaît déjà.
     */
    fun requestUrl(login: ScreenScraperLogin, systemId: Int, romName: String, hash: String? = null, size: Long? = null, serial: String? = null, gameId: String? = null): String {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val sb = StringBuilder(API)
        sb.append("?devid=").append(enc(login.devId)).append("&devpassword=").append(enc(login.devPassword))
        sb.append("&softname=").append(SOFTNAME).append("&output=json")
        if (login.user.isNotBlank() && login.password.isNotBlank())
            sb.append("&ssid=").append(enc(login.user)).append("&sspassword=").append(enc(login.password))
        if (gameId != null) return sb.append("&gameid=").append(enc(gameId)).toString()
        sb.append("&systemeid=").append(systemId).append("&romtype=rom&romnom=").append(enc(romName))
        when (hash?.length) { 32 -> sb.append("&md5=").append(hash.lowercase()); 8 -> sb.append("&crc=").append(hash.uppercase()) }
        if (hash?.length == 32 && size != null) sb.append("&romtaille=").append(size)
        if (serial != null) sb.append("&serialnum=").append(enc(serial))
        return sb.toString()
    }

    /** Raison de s'arrêter pour un code de réponse (quota, API fermée, identifiants refusés) ; null si on peut continuer. */
    fun stopReason(code: Int): String? = when {
        code == 401 -> "API fermée par ScreenScraper pour le moment (réessaie plus tard)"
        code == 403 -> "identifiants développeur refusés par ScreenScraper"
        code == 429 || code == 430 || code == 431 -> "quota ScreenScraper atteint pour aujourd'hui (reprise demain, ou ajoute ton compte ScreenScraper)"
        code in 500..599 -> "ScreenScraper est surchargé (code $code) ; réessaie plus tard"
        else -> null
    }

    /** L'objet « jeu » d'une réponse jeuInfos ; null si elle ne décrit pas un jeu. */
    fun jeuOf(json: String): JsonObject? {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        return runCatching { root["response"]!!.jsonObject["jeu"]!!.jsonObject }.getOrNull()
    }

    /** (images et vidéos, numéro du jeu) d'un objet « jeu ». */
    fun gameOf(jeu: JsonObject): Pair<JsonArray, String?> {
        val medias = runCatching { jeu["medias"]!!.jsonArray }.getOrNull() ?: JsonArray(emptyList())
        return medias to runCatching { jeu["id"]?.jsonPrimitive?.content }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** (images et vidéos, numéro du jeu) d'une réponse jeuInfos ; null si elle ne décrit pas un jeu. */
    fun gameOf(json: String): Pair<JsonArray, String?>? = jeuOf(json)?.let { gameOf(it) }

    /** Année, genre, joueurs, note, éditeur et résumé d'un objet « jeu » : en français quand ScreenScraper l'a, en anglais sinon. */
    fun infoOf(jeu: JsonObject): GameInfo {
        fun text(e: Any?): String = runCatching { (e as? JsonObject)?.get("text")?.jsonPrimitive?.content }.getOrNull().orEmpty().trim()
        fun lang(e: JsonObject): String = runCatching { e["langue"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        fun localized(items: List<JsonObject>): String =
            (items.firstOrNull { lang(it) == "fr" && text(it).isNotBlank() } ?: items.firstOrNull { lang(it) == "en" && text(it).isNotBlank() } ?: items.firstOrNull { text(it).isNotBlank() })?.let { text(it) }.orEmpty()
        fun objects(key: String): List<JsonObject> = runCatching { jeu[key]!!.jsonArray.mapNotNull { it as? JsonObject } }.getOrDefault(emptyList())
        val year = objects("dates").mapNotNull { text(it).take(4).takeIf { y -> y.length == 4 && y.all(Char::isDigit) } }.minOrNull().orEmpty()
        val genres = objects("genres")
        val mainGenre = genres.firstOrNull { runCatching { it["principale"]?.jsonPrimitive?.content }.getOrNull() == "1" } ?: genres.firstOrNull()
        val genre = mainGenre?.let { g -> localized(runCatching { g["noms"]!!.jsonArray.mapNotNull { it as? JsonObject } }.getOrDefault(emptyList())) }.orEmpty()
        return GameInfo(
            year = year, genre = genre, players = text(jeu["joueurs"]), note = text(jeu["note"]), publisher = text(jeu["editeur"]),
            synopsis = localized(objects("synopsis")).take(4000),
        )
    }

    /** Dans une réponse jeuRecherche, le jeu dont un des noms ressemble le plus au titre et qui a ce qu'on cherche ([useful]) ; null si aucun ne ressemble assez. */
    fun bestFromSearch(json: String, title: String, useful: (JsonArray) -> Boolean): Pair<JsonArray, String?>? = bestJeuFromSearch(json, title, useful)?.let { gameOf(it) }

    /** Comme [bestFromSearch], mais renvoie l'objet « jeu » entier (pour en lire aussi la fiche). */
    fun bestJeuFromSearch(json: String, title: String, useful: (JsonArray) -> Boolean): JsonObject? {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        val jeux = runCatching { root["response"]!!.jsonObject["jeux"]!!.jsonArray }.getOrNull() ?: return null
        val w = CoverMatcher.words(title).toSet()
        if (w.isEmpty()) return null
        var best: JsonObject? = null; var bestSim = 0.0
        for (j in jeux) {
            val o = j as? JsonObject ?: continue
            val medias = runCatching { o["medias"]!!.jsonArray }.getOrNull() ?: continue
            val names = runCatching { o["noms"]!!.jsonArray.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.content } }.getOrDefault(emptyList())
            val sim = names.maxOfOrNull { n ->
                val cw = CoverMatcher.words(n).toSet()
                val inter = w.count { it in cw }
                if (cw.isEmpty()) 0.0 else inter.toDouble() / (w.size + cw.size - inter)
            } ?: 0.0
            if (sim > bestSim && useful(medias)) { bestSim = sim; best = o }
        }
        return if (bestSim >= 0.6) best else null
    }

    private const val SEARCH = "https://api.screenscraper.fr/api2/jeuRecherche.php"

    /** Recherche par titre (jeux dont ni l'empreinte ni le nom de fichier ne sont connus : Switch, disques renommés…). */
    fun searchUrl(login: ScreenScraperLogin, systemId: Int, title: String): String {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val sb = StringBuilder(SEARCH)
        sb.append("?devid=").append(enc(login.devId)).append("&devpassword=").append(enc(login.devPassword))
        sb.append("&softname=").append(SOFTNAME).append("&output=json")
        if (login.user.isNotBlank() && login.password.isNotBlank())
            sb.append("&ssid=").append(enc(login.user)).append("&sspassword=").append(enc(login.password))
        sb.append("&systemeid=").append(systemId).append("&recherche=").append(enc(title))
        return sb.toString()
    }

    /** Dans une réponse jeuRecherche, prend le jeu dont un des noms ressemble le plus au titre, puis son meilleur support. */
    fun pickFromSearch(json: String, title: String, fileName: String, types: List<String> = listOf("support-2D")): SupportResult.Image? =
        bestFromSearch(json, title) { pickMedia(it, fileName, types) != null }?.let { pickMedia(it.first, fileName, types) }

    private const val SYSTEMS = "https://api.screenscraper.fr/api2/systemesListe.php"
    /** Types d'images de console acceptés, du meilleur au moins bon (photo détourée d'abord). */
    val consoleTypes = listOf("photo", "illustration", "BoitierConsole3D", "wheel")
    /** Logo d'une console, du meilleur au moins bon : le logo en couleurs détouré d'abord. */
    val logoTypes = listOf("wheel", "wheel-carbon", "wheel-steel", "logo-monochrome")

    fun systemsUrl(login: ScreenScraperLogin): String {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val sb = StringBuilder(SYSTEMS)
        sb.append("?devid=").append(enc(login.devId)).append("&devpassword=").append(enc(login.devPassword))
        sb.append("&softname=").append(SOFTNAME).append("&output=json")
        if (login.user.isNotBlank() && login.password.isNotBlank())
            sb.append("&ssid=").append(enc(login.user)).append("&sspassword=").append(enc(login.password))
        return sb.toString()
    }

    /** numéro de système → (image choisie, types d'images disponibles) d'après la liste des systèmes. */
    fun pickConsoleImages(json: String, wanted: Set<Int>, accepted: List<String> = consoleTypes): Map<Int, Pair<SupportResult.Image?, List<String>>> {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return emptyMap()
        val systems = runCatching { root["response"]!!.jsonObject["systemes"]!!.jsonArray }.getOrNull() ?: return emptyMap()
        val out = HashMap<Int, Pair<SupportResult.Image?, List<String>>>()
        for (e in systems) {
            val o = e as? JsonObject ?: continue
            val id = o["id"]?.jsonPrimitive?.content?.toIntOrNull() ?: continue
            if (id !in wanted) continue
            val medias = runCatching { o["medias"]!!.jsonArray.mapNotNull { it as? JsonObject } }.getOrDefault(emptyList())
            val types = medias.mapNotNull { it["type"]?.jsonPrimitive?.content }.distinct()
            var best: SupportResult.Image? = null; var bestRank = Int.MAX_VALUE
            for (m in medias) {
                val t = m["type"]?.jsonPrimitive?.content ?: continue
                val url = m["url"]?.jsonPrimitive?.content ?: continue
                val region = m["region"]?.jsonPrimitive?.content ?: "ss"
                val tr = accepted.indexOf(t); if (tr < 0) continue
                // Un logo vectoriel ne s'affiche pas tel quel : on ne garde que les images.
                if ((m["format"]?.jsonPrimitive?.content ?: "png").lowercase() == "svg") continue
                val rr = regionOrder.indexOf(region).let { if (it < 0) regionOrder.size else it }
                val rank = tr * 10 + rr
                if (rank < bestRank) { bestRank = rank; best = SupportResult.Image(url, (m["format"]?.jsonPrimitive?.content ?: "png").lowercase()) }
            }
            out[id] = best to types
        }
        return out
    }

    /** Pour le diagnostic : ce que contient une réponse (jeu trouvé ou non, types d'images présents), sans nom de jeu. */
    fun describe(code: Int, body: String, title: String? = null): String {
        if (code != 200) return "code $code " + body.take(60).replace('\n', ' ')
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return "200 mais réponse illisible : " + body.take(60).replace('\n', ' ')
        val resp = root["response"] as? JsonObject ?: return "200 sans « response »"
        fun types(o: JsonObject) = runCatching { o["medias"]!!.jsonArray.mapNotNull { (it as? JsonObject)?.get("type")?.jsonPrimitive?.content }.distinct() }.getOrDefault(emptyList())
        fun shown(t: List<String>) = t.filter { "support" in it || "marquee" in it || "video" in it || it == "flyer" }.ifEmpty { listOf("aucun") }.joinToString("/")
        (resp["jeu"] as? JsonObject)?.let { j -> val t = types(j); return "jeu trouvé, ${t.size} type(s) d'image, support/vidéo : " + shown(t) }
        val jeux = runCatching { resp["jeux"]!!.jsonArray }.getOrNull() ?: return "200 sans jeu"
        val objs = jeux.mapNotNull { it as? JsonObject }.filter { it.isNotEmpty() }
        val w = title?.let { CoverMatcher.words(it).toSet() }.orEmpty()
        var best = 0.0; var bestTypes = emptyList<String>()
        for (o in objs) {
            val names = runCatching { o["noms"]!!.jsonArray.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.content } }.getOrDefault(emptyList())
            val sim = names.maxOfOrNull { n -> val cw = CoverMatcher.words(n).toSet(); val i = w.count { it in cw }; if (cw.isEmpty() || w.isEmpty()) 0.0 else i.toDouble() / (w.size + cw.size - i) } ?: 0.0
            if (sim >= best) { best = sim; bestTypes = types(o) }
        }
        return "${objs.size} résultat(s), meilleure ressemblance ${(best * 100).toInt()} %, support/vidéo du meilleur : " + shown(bestTypes) + " (${bestTypes.size} type(s) d'image)"
    }

    /** Choisit le meilleur « support-2D » d'une réponse jeuInfos (JSON), ou null s'il n'y en a pas. */
    fun pickSupport(json: String, fileName: String, types: List<String> = listOf("support-2D")): SupportResult.Image? =
        gameOf(json)?.let { pickMedia(it.first, fileName, types) }

    /** Meilleure image parmi [types] (le premier type d'abord) ; à type égal, la région du fichier puis France, Europe, Monde, USA, Japon. */
    fun pickMedia(medias: JsonArray, fileName: String, types: List<String>): SupportResult.Image? {
        val wanted = CoverMatcher.tagsOf(fileName).mapNotNull { tagRegions[it] }
        val order = wanted + regionOrder.filter { it !in wanted }
        var best: SupportResult.Image? = null; var bestRank = Int.MAX_VALUE
        for (m in medias) {
            val o = m as? JsonObject ?: continue
            val type = types.indexOf(o["type"]?.jsonPrimitive?.content)
            if (type < 0) continue
            val url = o["url"]?.jsonPrimitive?.content ?: continue
            val region = o["region"]?.jsonPrimitive?.content ?: "ss"
            val rank = type * 100 + order.indexOf(region).let { if (it < 0) order.size else it }
            if (rank < bestRank) { bestRank = rank; best = SupportResult.Image(url, (o["format"]?.jsonPrimitive?.content ?: "png").lowercase()) }
        }
        return best
    }

    /** Interprète le code HTTP et le corps d'une réponse : quota dépassé, API fermée, identifiants refusés, jeu inconnu. */
    fun interpret(code: Int, body: String, fileName: String, types: List<String> = listOf("support-2D")): SupportResult {
        stopReason(code)?.let { return SupportResult.Stop(it) }
        return if (code == 200) pickSupport(body, fileName, types) ?: SupportResult.NotFound else SupportResult.NotFound
    }

    /** Ajoute les identifiants à l'URL d'une image si elle n'en porte pas, et refuse tout hôte qui n'est pas ScreenScraper. */
    fun mediaUrl(url: String, login: ScreenScraperLogin): String? {
        val full = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url
        val host = runCatching { java.net.URI(full).host.orEmpty().lowercase() }.getOrDefault("")
        if (host != "screenscraper.fr" && !host.endsWith(".screenscraper.fr")) return null
        if ("devid=" in full) return full
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val extra = buildString {
            append("&devid=").append(enc(login.devId)).append("&devpassword=").append(enc(login.devPassword)).append("&softname=").append(SOFTNAME)
            if (login.user.isNotBlank() && login.password.isNotBlank()) append("&ssid=").append(enc(login.user)).append("&sspassword=").append(enc(login.password))
        }
        return full + (if ('?' in full) "" else "?") + extra
    }
}

/**
 * Télécharge dans [dir] ce que ScreenScraper a pour chaque jeu : le support scanné (un fichier par jeu), la vidéo d'aperçu si on la veut,
 * et la photo de chaque console. Les jeux sans support sont notés pour ne pas être redemandés ; le numéro ScreenScraper d'un jeu trouvé est gardé.
 */
class SupportDownloader(private val http: Http, private val dir: File) {
    private val missFile = File(dir, "missing.txt")
    private val missVideoFile = File(dir, "missing_video.txt")
    private val missTitleFile = File(dir, "missing_title.txt")

    /** Écran-titre déjà téléchargé pour ce jeu (affiché sur l'écran de la console pendant l'insertion) ; null sinon. */
    fun titleFile(g: Game): File? = listOf("png", "jpg", "jpeg", "webp", "gif").map { File(dir, "t_${key(g)}.$it") }.firstOrNull { it.isFile && it.length() > 0 }
    private val idFile = File(dir, "ids.tsv")
    private val infoFile = File(dir, "infos.tsv")
    private val missInfoFile = File(dir, "missing_info.txt")

    private fun key(g: Game) = g.path.hashCode().toString(16)
    /** Premiers octets d'un fichier (vide s'il est illisible). */
    private fun head(f: File, n: Int): ByteArray = try {
        f.inputStream().use { input -> val buf = ByteArray(n); var got = 0; while (got < n) { val k = input.read(buf, got, n - got); if (k <= 0) break; got += k }; buf.copyOf(got) }
    } catch (e: Exception) { ByteArray(0) }
    /** Fichiers de suivi (listes, journal, copie en cours) : ni images ni vidéos. */
    private fun isMeta(f: File) = f.extension == "txt" || f.extension == "tsv" || f.extension == "part"
    private fun isVideoFile(f: File) = f.name.startsWith("v_")

    fun fileFor(g: Game): File? = dir.listFiles()?.firstOrNull { it.nameWithoutExtension == key(g) && !isMeta(it) }

    /** Supprime les fichiers enregistrés qui ne sont pas de vraies images ou vidéos (réponse texte de ScreenScraper) ; renvoie leur nombre. */
    fun purgeInvalid(): Int {
        var n = 0
        dir.listFiles()?.forEach { f ->
            if (isMeta(f) || !f.isFile) return@forEach
            val start = head(f, 256)
            val valid = if (isVideoFile(f)) ScreenScraper.isVideo(start) else ScreenScraper.isImage(start)
            if (!valid) { f.delete(); n++ }
        }
        return n
    }

    /** Images présentes sur l'appareil pour ces jeux (lecture hors ligne, sans Shizuku). */
    fun saved(games: List<Game>): Map<String, String> {
        val files = dir.listFiles()?.filter { !isMeta(it) && !isVideoFile(it) }?.associateBy { it.nameWithoutExtension } ?: return emptyMap()
        return games.mapNotNull { g -> files[key(g)]?.let { g.path to it.absolutePath } }.toMap()
    }

    private fun readInfos(): MutableMap<String, GameInfo> {
        val out = HashMap<String, GameInfo>()
        runCatching { infoFile.readLines().forEach { l -> val i = l.indexOf('\t'); if (i > 0) GameInfo.parse(l.substring(i + 1))?.let { out[l.substring(0, i)] = it } } }
        return out
    }
    private fun writeInfos(infos: Map<String, GameInfo>) = infoFile.writeText(infos.entries.joinToString("\n") { it.key + "\t" + it.value.line() })

    /** Fiches (année, genre, joueurs, note, résumé) présentes sur l'appareil pour ces jeux. */
    fun infos(games: List<Game>): Map<String, GameInfo> {
        val all = readInfos()
        if (all.isEmpty()) return emptyMap()
        return games.mapNotNull { g -> all[key(g)]?.takeIf { !it.isEmpty }?.let { g.path to it } }.toMap()
    }

    /** Vidéos d'aperçu présentes sur l'appareil pour ces jeux. */
    fun savedVideos(games: List<Game>): Map<String, String> {
        val names = dir.list()?.filter { it.startsWith("v_") && it.endsWith(".mp4") }?.toSet() ?: return emptyMap()
        return games.mapNotNull { g -> "v_${key(g)}.mp4".takeIf { it in names }?.let { g.path to File(dir, it).absolutePath } }.toMap()
    }

    /** (nombre de supports, nombre de vidéos, place totale en octets) : pour les réglages et le diagnostic. */
    fun usage(): Triple<Int, Int, Long> {
        val files = dir.listFiles().orEmpty().filter { it.isFile }
        return Triple(files.count { !isMeta(it) && !isVideoFile(it) && !it.name.startsWith("console_") && !it.name.startsWith("logo_") && !it.name.startsWith("t_") }, files.count { isVideoFile(it) && !isMeta(it) }, files.sumOf { it.length() })
    }

    /** Efface les images (supports, photos de consoles) et ce qu'on sait des jeux sans support ; les vidéos ne sont effacées que si [videos]. */
    fun clear(videos: Boolean) {
        // Les numéros des jeux et leurs fiches (quelques lignes de texte) sont gardés : ils évitent de tout redemander.
        dir.listFiles()?.forEach { f -> if (f.name == idFile.name || f.name == infoFile.name) return@forEach; if (isVideoFile(f) && !videos) return@forEach; if (f.name == missVideoFile.name && !videos) return@forEach; f.delete() }
    }

    private fun readSet(f: File): MutableSet<String> = if (f.exists()) runCatching { f.readLines().filter { it.isNotBlank() }.toMutableSet() }.getOrDefault(mutableSetOf()) else mutableSetOf()
    private fun readIds(): MutableMap<String, String> {
        val out = HashMap<String, String>()
        runCatching { idFile.readLines().forEach { l -> val i = l.indexOf('\t'); if (i > 0) out[l.substring(0, i)] = l.substring(i + 1) } }
        return out
    }

    data class Report(
        val downloaded: Int, val notFound: Int, val stopped: String?, val done: Int, val total: Int, val missBySystem: Map<String, Int> = emptyMap(),
        val videos: Int = 0, val videosMissing: Int = 0, val infos: Int = 0, val titles: Int = 0,
    )

    private sealed class Lookup {
        class Found(val medias: JsonArray, val id: String?, val info: GameInfo? = null) : Lookup()
        object NotFound : Lookup()
        class Stop(val reason: String) : Lookup()
    }

    /**
     * Cherche le jeu chez ScreenScraper, du plus sûr au moins sûr : numéro déjà connu, contenu du fichier (empreinte), numéro de série du disque,
     * nom du fichier, nom officiel, puis recherche par titre. S'arrête au premier jeu qui a ce qu'on veut ([useful]) ; à défaut renvoie le premier jeu trouvé.
     */
    private suspend fun lookup(
        login: ScreenScraperLogin, g: Game, sys: Int, knownId: String?, hash: String?, size: Long?, serial: String?, alt: String?,
        useful: (JsonArray) -> Boolean, steps: MutableList<String>,
    ): Lookup {
        var fallback: Lookup.Found? = null
        var first = true
        /** Une demande jeuInfos ; renvoie un résultat définitif (jeu utile ou arrêt), ou null pour passer à l'étape suivante. */
        suspend fun ask(label: String, url: String): Lookup? {
            if (!first) kotlinx.coroutines.delay(PAUSE)
            first = false
            val r = try { http.get(url, useToken = false) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return Lookup.Stop("pas de connexion à ScreenScraper") }
            steps += label + " → " + ScreenScraper.describe(r.code, r.body)
            ScreenScraper.stopReason(r.code)?.let { return Lookup.Stop(it) }
            val jeu = if (r.code == 200) ScreenScraper.jeuOf(r.body) else null
            val game = jeu?.let { ScreenScraper.gameOf(it) }
            if (jeu != null && game != null) {
                val found = Lookup.Found(game.first, game.second, ScreenScraper.infoOf(jeu))
                if (useful(game.first)) return found
                if (fallback == null) fallback = found
            }
            return null
        }
        if (knownId != null) {
            ask("numéro connu", ScreenScraper.requestUrl(login, sys, g.fileName, gameId = knownId))?.let { return it }
            // Jeu déjà identifié à un passage précédent : inutile de le rechercher autrement, il n'a simplement pas ce qu'on veut.
            fallback?.let { return it }
        }
        if (hash != null) ask("empreinte", ScreenScraper.requestUrl(login, sys, g.fileName, hash, size))?.let { return it }
        if (serial != null) ask("numéro de série", ScreenScraper.requestUrl(login, sys, g.fileName, serial = serial))?.let { return it }
        ask("nom", ScreenScraper.requestUrl(login, sys, g.fileName))?.let { return it }
        // Nom de fichier inconnu (version française, nom perso…) : essai avec le nom officiel reconnu pour la jaquette.
        if (alt != null) ask("nom officiel", ScreenScraper.requestUrl(login, sys, alt + "." + g.fileName.substringAfterLast('.', "zip")))?.let { return it }
        // Dernier recours : recherche par titre (sans les mentions entre parenthèses ou crochets).
        kotlinx.coroutines.delay(PAUSE)
        val title = alt?.let { Game(it, g.system, g.dir).title } ?: g.title
        val r = try { http.get(ScreenScraper.searchUrl(login, sys, title), useToken = false) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return Lookup.Stop("pas de connexion à ScreenScraper") }
        steps += "titre (${CoverMatcher.words(title).size} mot(s)) → " + ScreenScraper.describe(r.code, r.body, title)
        ScreenScraper.stopReason(r.code)?.let { return Lookup.Stop(it) }
        if (r.code == 200) ScreenScraper.bestJeuFromSearch(r.body, title, useful)?.let { j -> val g2 = ScreenScraper.gameOf(j); return Lookup.Found(g2.first, g2.second, ScreenScraper.infoOf(j)) }
        return fallback ?: Lookup.NotFound
    }

    /**
     * Passe les jeux en revue (un seul appel à la fois, avec une pause : ScreenScraper limite les débits).
     * [onProgress] reçoit (jeux traités, total) ; [onFile] et [onVideo] reçoivent chaque fichier dès qu'il est enregistré.
     * [have] : le jeu a déjà une image de support (venue d'ailleurs). [altName] : nom officiel du jeu. [hashOf] : (taille, empreintes) du fichier.
     * [serialOf] : numéro de série lu sur le disque. [wantInfos] : garder aussi la fiche de chaque jeu (année, genre, joueurs, note, résumé) ;
     * elle vient de la même réponse que le support, et coûte une demande pour les jeux qui ont déjà tout le reste.
     */
    suspend fun run(
        login: ScreenScraperLogin, games: List<Game>, have: (Game) -> Boolean,
        onProgress: (Int, Int) -> Unit, onFile: (Game, File) -> Unit,
        altName: (Game) -> String? = { null },
        hashOf: (Game) -> Pair<Long, List<String>>? = { null },
        serialOf: (Game) -> String? = { null },
        wantSupports: Boolean = true, wantVideos: Boolean = false, onVideo: (Game, File) -> Unit = { _, _ -> },
        wantInfos: Boolean = false, onInfo: (Game, GameInfo) -> Unit = { _, _ -> },
        wantTitles: Boolean = false,
    ): Report {
        dir.mkdirs()
        val missing = readSet(missFile)
        val missingTitle = readSet(missTitleFile)
        val missingVideo = readSet(missVideoFile)
        val ids = readIds()
        val infos = readInfos()
        val missingInfo = readSet(missInfoFile)
        // Arcade : le bandeau de la borne sert désormais de support. Les jeux d'arcade notés « sans support » avant cela sont redemandés une fois.
        val marqueeMark = File(dir, "arcade_bandeau.txt")
        if (wantSupports && !marqueeMark.exists() && games.any { it.system == "arcade" }) {
            games.forEach { if (it.system == "arcade") missing.remove(key(it)) }
            runCatching { marqueeMark.writeText("1") }
        }
        // Jeux sur disque : le numéro de série lu dans le fichier sert désormais à les retrouver. Ceux notés « sans support » avant cela sont redemandés une fois.
        val serialMark = File(dir, "serie_disques.txt")
        if (wantSupports && !serialMark.exists()) {
            val withSerial = games.filter { !serialOf(it).isNullOrBlank() }
            if (withSerial.isNotEmpty()) { withSerial.forEach { missing.remove(key(it)) }; runCatching { serialMark.writeText("1") } }
        }
        // Ce qui est déjà sur l'appareil, lu une seule fois : le dossier peut contenir des milliers de fichiers.
        val present = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            dir.listFiles().orEmpty().filter { it.isFile && !isMeta(it) && it.length() > 0 }.map { it.nameWithoutExtension }.toHashSet()
        }
        fun needSupport(g: Game) = wantSupports && !have(g) && key(g) !in missing && key(g) !in present
        fun needVideo(g: Game) = wantVideos && key(g) !in missingVideo && "v_${key(g)}" !in present
        fun needInfo(g: Game) = wantInfos && key(g) !in infos && key(g) !in missingInfo
        fun needTitle(g: Game) = wantTitles && key(g) !in missingTitle && "t_${key(g)}" !in present
        val todo = games.filter { ScreenScraper.systemIds.containsKey(it.system) && (needSupport(it) || needVideo(it) || needInfo(it) || needTitle(it)) }
        var ok = 0; var nf = 0; var stop: String? = null; var n = 0; var videos = 0; var videosMissing = 0; var newInfos = 0; var titles = 0
        val trace = mutableListOf<String>()
        val missBySystem = sortedMapOf<String, Int>()
        try {
        for (g in todo) {
            onProgress(n, todo.size)
            val sys = ScreenScraper.systemIds.getValue(g.system)
            val wantS = needSupport(g)
            val wantV = needVideo(g)
            val wantI = needInfo(g)
            val wantT = needTitle(g)
            val types = ScreenScraper.supportTypes(g.system)
            val steps = mutableListOf<String>()
            val h = hashOf(g)
            val hash = h?.second?.firstOrNull { it.length == 32 || it.length == 8 }
            val alt = altName(g)?.takeIf { it.isNotBlank() && !it.equals(g.baseName, ignoreCase = true) }
            // Ce qu'on cherche en priorité : le support quand on le veut, sinon la vidéo.
            // Seule la fiche manque : le premier jeu reconnu suffit.
            val useful: (JsonArray) -> Boolean = { m ->
                if (wantS) ScreenScraper.pickMedia(m, g.fileName, types) != null else if (wantV) ScreenScraper.pickMedia(m, g.fileName, ScreenScraper.videoTypes) != null else true
            }
            val found = lookup(login, g, sys, ids[key(g)], hash, h?.first, serialOf(g)?.takeIf { it.isNotBlank() }, alt, useful, steps)
            fun noSupport() { missing.add(key(g)); nf++; missBySystem.merge(g.system, 1, Int::plus); trace += "${g.system} .${g.fileName.substringAfterLast('.')} : " + steps.joinToString(" | ") }
            when (found) {
                is Lookup.Stop -> { stop = found.reason; break }
                is Lookup.NotFound -> { if (wantS) noSupport(); if (wantV) { missingVideo.add(key(g)); videosMissing++ }; if (wantI) missingInfo.add(key(g)); if (wantT) missingTitle.add(key(g)) }
                is Lookup.Found -> {
                    found.id?.let { ids[key(g)] = it }
                    // La fiche est gardée dès qu'on la reçoit, même si elle n'était pas demandée cette fois-ci.
                    if (wantInfos) found.info?.let { i -> if (key(g) !in infos) newInfos++; infos[key(g)] = i; if (!i.isEmpty) onInfo(g, i) }
                    if (wantS) {
                        val img = ScreenScraper.pickMedia(found.medias, g.fileName, types)
                        if (img == null) noSupport()
                        else {
                            val url = ScreenScraper.mediaUrl(img.url, login)
                            val bytes = url?.let { u -> try { http.getBytes(u) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null } }
                            // Image refusée ou illisible : rien n'est noté, on la redemandera au prochain passage.
                            if (bytes == null || !ScreenScraper.isImage(bytes)) { nf++; missBySystem.merge(g.system, 1, Int::plus); trace += "${g.system} : image trouvée mais non téléchargée (${bytes?.size ?: 0} octets)" }
                            else {
                                val f = File(dir, "${key(g)}.${img.extension.filter { it.isLetterOrDigit() }.ifBlank { "png" }}")
                                f.writeBytes(bytes); present += key(g); ok++; onFile(g, f)
                            }
                        }
                    }
                    if (wantT) {
                        val t = ScreenScraper.pickMedia(found.medias, g.fileName, ScreenScraper.titleTypes)
                        if (t == null) missingTitle.add(key(g))
                        else {
                            kotlinx.coroutines.delay(PAUSE)
                            val bytes = ScreenScraper.mediaUrl(t.url, login)?.let { u -> try { http.getBytes(u, 3_000_000) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null } }
                            // Image refusée ou illisible : rien n'est noté, on la redemandera au prochain passage.
                            if (bytes != null && ScreenScraper.isImage(bytes)) {
                                File(dir, "t_${key(g)}.${t.extension.filter { it.isLetterOrDigit() }.ifBlank { "png" }}").writeBytes(bytes); present += "t_${key(g)}"; titles++
                            }
                        }
                    }
                    if (wantV) {
                        val v = ScreenScraper.pickMedia(found.medias, g.fileName, ScreenScraper.videoTypes)
                        if (v == null) { missingVideo.add(key(g)); videosMissing++ }
                        else {
                            val url = ScreenScraper.mediaUrl(v.url, login)
                            val tmp = File(dir, "v_${key(g)}.part")
                            val got = url != null && (try { http.getToFile(url, tmp, MAX_VIDEO) } catch (e: kotlinx.coroutines.CancellationException) { tmp.delete(); throw e } catch (e: Exception) { false })
                            if (got && ScreenScraper.isVideo(head(tmp, 64))) {
                                val f = File(dir, "v_${key(g)}.mp4"); f.delete()
                                if (tmp.renameTo(f)) { present += "v_${key(g)}"; videos++; onVideo(g, f) } else tmp.delete()
                            } else { tmp.delete(); videosMissing++ }
                        }
                    }
                }
            }
            n++
            kotlinx.coroutines.delay(PAUSE)
        }
        } finally {
            // Écrit même si le téléchargement est arrêté en route : ce qui a été appris (jeux sans support, numéros des jeux) n'est pas redemandé.
            runCatching { missFile.writeText(missing.joinToString("\n")) }
            runCatching { missVideoFile.writeText(missingVideo.joinToString("\n")) }
            if (wantTitles) runCatching { missTitleFile.writeText(missingTitle.joinToString("\n")) }
            runCatching { idFile.writeText(ids.entries.joinToString("\n") { it.key + "\t" + it.value }) }
            if (wantInfos) { runCatching { writeInfos(infos) }; runCatching { missInfoFile.writeText(missingInfo.joinToString("\n")) } }
            runCatching { File(dir, "trace.txt").writeText(trace.joinToString("\n")) }
        }
        onProgress(n, todo.size)
        return Report(ok, nf, stop, n, todo.size, missBySystem, videos, videosMissing, newInfos, titles)
    }

    /** Photos de consoles déjà sur l'appareil : console → fichier. */
    fun consolePhotos(): Map<String, String> =
        dir.listFiles()?.filter { it.name.startsWith("console_") && !isMeta(it) }?.associate { it.nameWithoutExtension.removePrefix("console_") to it.absolutePath }.orEmpty()

    /** Logos de consoles déjà sur l'appareil : console → fichier. */
    fun consoleLogos(): Map<String, String> =
        dir.listFiles()?.filter { it.name.startsWith("logo_") && !isMeta(it) }?.associate { it.nameWithoutExtension.removePrefix("logo_") to it.absolutePath }.orEmpty()

    /** Télécharge la photo et le logo des consoles demandées qui manquent (une seule demande de liste, puis une image à la fois). Renvoie un compte rendu pour le diagnostic. */
    suspend fun downloadConsoles(login: ScreenScraperLogin, systems: Set<String>, photos: Boolean = true): String {
        dir.mkdirs()
        val have = consolePhotos().keys
        val haveLogos = consoleLogos().keys
        val known = systems.filter { ScreenScraper.systemIds.containsKey(it) }
        val todo = if (photos) known.filter { it !in have } else emptyList()
        // Consoles pour lesquelles ScreenScraper n'a pas de logo : notées une fois, pour ne pas redemander la liste à chaque ouverture.
        val noLogoFile = File(dir, "logos_absents.txt")
        val noLogo = readSet(noLogoFile)
        val todoLogos = known.filter { it !in haveLogos && it !in noLogo }
        if (todo.isEmpty() && todoLogos.isEmpty()) return "consoles : rien à télécharger"
        val resp = runCatching { http.get(ScreenScraper.systemsUrl(login), useToken = false) }.getOrNull() ?: return "consoles : pas de connexion"
        if (resp.code != 200) return "consoles : code ${resp.code} " + resp.body.take(60).replace('\n', ' ')
        val picks = ScreenScraper.pickConsoleImages(resp.body, todo.map { ScreenScraper.systemIds.getValue(it) }.toSet())
        val lines = mutableListOf<String>()
        var ok = 0
        var logos = 0
        val logoPicks = ScreenScraper.pickConsoleImages(resp.body, todoLogos.map { ScreenScraper.systemIds.getValue(it) }.toSet(), ScreenScraper.logoTypes)
        for (sys in todoLogos) {
            val img = logoPicks[ScreenScraper.systemIds.getValue(sys)]?.first
            if (img == null) { noLogo.add(sys); continue }
            val url = ScreenScraper.mediaUrl(img.url, login)
            val bytes = url?.let { runCatching { http.getBytes(it, 4_000_000) }.getOrNull() }
            if (bytes == null || !ScreenScraper.isImage(bytes)) continue
            File(dir, "logo_$sys.${img.extension.filter { it.isLetterOrDigit() }.ifBlank { "png" }}").writeBytes(bytes); logos++
            kotlinx.coroutines.delay(PAUSE)
        }
        if (noLogo.isNotEmpty()) runCatching { noLogoFile.writeText(noLogo.joinToString("\n")) }
        if (todo.isEmpty()) return "consoles : $logos logo(s)"
        for (sys in todo) {
            val (img, types) = picks[ScreenScraper.systemIds.getValue(sys)] ?: (null to emptyList())
            if (img == null) { lines += "$sys : aucune image utilisable (types : ${types.joinToString(",").ifEmpty { "système absent de la liste" }})"; continue }
            val url = ScreenScraper.mediaUrl(img.url, login)
            val bytes = url?.let { runCatching { http.getBytes(it, 8_000_000) }.getOrNull() }
            if (bytes == null || !ScreenScraper.isImage(bytes)) { lines += "$sys : image refusée ou illisible (${bytes?.size ?: 0} octets)"; continue }
            File(dir, "console_$sys.${img.extension.filter { it.isLetterOrDigit() }.ifBlank { "png" }}").writeBytes(bytes); ok++
            lines += "$sys : ok (${bytes.size / 1024} Ko, types : ${types.joinToString(",")})"
            kotlinx.coroutines.delay(PAUSE)
        }
        val report = "consoles : $ok/${todo.size} photo(s), $logos logo(s)\n" + lines.joinToString("\n")
        runCatching { File(dir, "consoles.txt").writeText(report) }
        return "consoles : $ok/${todo.size} photo(s), $logos logo(s)"
    }

    /**
     * « Réessayer » : oublie les jeux notés sans support ou sans vidéo. Les jeux restés sans support repartent de zéro
     * (leur numéro ScreenScraper est oublié aussi, au cas où il désignerait le mauvais jeu).
     */
    fun forgetMisses() {
        runCatching {
            val gone = readSet(missFile)
            if (gone.isNotEmpty()) { val ids = readIds(); if (ids.keys.removeAll(gone)) idFile.writeText(ids.entries.joinToString("\n") { it.key + "\t" + it.value }) }
        }
        runCatching { missFile.delete() }; runCatching { missVideoFile.delete() }; runCatching { missInfoFile.delete() }; runCatching { missTitleFile.delete() }
        runCatching { File(dir, "logos_absents.txt").delete() }
    }

    /**
     * Après un renommage de jeux ([moves] : ancien chemin → nouveau chemin) : images, vidéos et notes suivent le nouveau nom,
     * rien n'est à retélécharger.
     */
    fun follow(moves: Map<String, String>) {
        if (moves.isEmpty()) return
        fun k(path: String) = path.hashCode().toString(16)
        val files = dir.listFiles().orEmpty().filter { it.isFile && !isMeta(it) }
        val ids = readIds(); val missing = readSet(missFile); val missingVideo = readSet(missVideoFile)
        val infos = readInfos(); val missingInfo = readSet(missInfoFile)
        for ((from, to) in moves) {
            val a = k(from); val b = k(to)
            if (a == b) continue
            for (f in files) {
                val target = when (f.nameWithoutExtension) { a -> "$b.${f.extension}"; "v_$a" -> "v_$b.${f.extension}"; else -> null } ?: continue
                val dest = File(dir, target)
                // Une image existe déjà pour le nouveau nom : elle est gardée, l'ancienne ne sert plus.
                if (dest.exists()) f.delete() else f.renameTo(dest)
            }
            ids.remove(a)?.let { if (b !in ids) ids[b] = it }
            if (missing.remove(a)) missing.add(b)
            if (missingVideo.remove(a)) missingVideo.add(b)
            infos.remove(a)?.let { if (b !in infos) infos[b] = it }
            if (missingInfo.remove(a)) missingInfo.add(b)
        }
        if (infos.isNotEmpty()) runCatching { writeInfos(infos) }
        if (missingInfo.isNotEmpty()) runCatching { missInfoFile.writeText(missingInfo.joinToString("\n")) }
        runCatching { missFile.writeText(missing.joinToString("\n")) }
        runCatching { missVideoFile.writeText(missingVideo.joinToString("\n")) }
        runCatching { idFile.writeText(ids.entries.joinToString("\n") { it.key + "\t" + it.value }) }
    }

    companion object {
        /** Pause entre deux demandes à ScreenScraper. */
        const val PAUSE = 1200L
        const val MAX_VIDEO = 60L * 1024 * 1024
    }
}
