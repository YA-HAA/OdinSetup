package app.odinsetup.library

import app.odinsetup.catalog.Http
import kotlinx.serialization.json.Json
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

    /** [hash] : MD5 (32 caractères) ou CRC (8 caractères) du contenu ; ScreenScraper reconnaît alors le jeu même si le fichier est mal nommé. */
    fun requestUrl(login: ScreenScraperLogin, systemId: Int, romName: String, hash: String? = null, size: Long? = null): String {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val sb = StringBuilder(API)
        sb.append("?devid=").append(enc(login.devId)).append("&devpassword=").append(enc(login.devPassword))
        sb.append("&softname=").append(SOFTNAME).append("&output=json")
        if (login.user.isNotBlank() && login.password.isNotBlank())
            sb.append("&ssid=").append(enc(login.user)).append("&sspassword=").append(enc(login.password))
        sb.append("&systemeid=").append(systemId).append("&romtype=rom&romnom=").append(enc(romName))
        when (hash?.length) { 32 -> sb.append("&md5=").append(hash.lowercase()); 8 -> sb.append("&crc=").append(hash.uppercase()) }
        if (hash?.length == 32 && size != null) sb.append("&romtaille=").append(size)
        return sb.toString()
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
    fun pickFromSearch(json: String, title: String, fileName: String): SupportResult.Image? {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        val jeux = runCatching { root["response"]!!.jsonObject["jeux"]!!.jsonArray }.getOrNull() ?: return null
        val w = CoverMatcher.words(title).toSet()
        if (w.isEmpty()) return null
        var best: kotlinx.serialization.json.JsonArray? = null; var bestSim = 0.0
        for (j in jeux) {
            val o = j as? JsonObject ?: continue
            val medias = runCatching { o["medias"]!!.jsonArray }.getOrNull() ?: continue
            val names = runCatching { o["noms"]!!.jsonArray.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.content } }.getOrDefault(emptyList())
            val sim = names.maxOfOrNull { n ->
                val cw = CoverMatcher.words(n).toSet()
                val inter = w.count { it in cw }
                if (cw.isEmpty()) 0.0 else inter.toDouble() / (w.size + cw.size - inter)
            } ?: 0.0
            if (sim > bestSim && pickMedia(medias, fileName) != null) { bestSim = sim; best = medias }
        }
        return if (bestSim >= 0.6) best?.let { pickMedia(it, fileName) } else null
    }

    private const val SYSTEMS = "https://api.screenscraper.fr/api2/systemesListe.php"
    /** Types d'images de console acceptés, du meilleur au moins bon (photo détourée d'abord). */
    val consoleTypes = listOf("photo", "illustration", "BoitierConsole3D", "wheel")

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
    fun pickConsoleImages(json: String, wanted: Set<Int>): Map<Int, Pair<SupportResult.Image?, List<String>>> {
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
                val tr = consoleTypes.indexOf(t); if (tr < 0) continue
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
        (resp["jeu"] as? JsonObject)?.let { j -> val t = types(j); return "jeu trouvé, ${t.size} type(s) d'image, support : " + t.filter { "support" in it }.ifEmpty { listOf("aucun") }.joinToString("/") }
        val jeux = runCatching { resp["jeux"]!!.jsonArray }.getOrNull() ?: return "200 sans jeu"
        val objs = jeux.mapNotNull { it as? JsonObject }.filter { it.isNotEmpty() }
        val w = title?.let { CoverMatcher.words(it).toSet() }.orEmpty()
        var best = 0.0; var bestTypes = emptyList<String>()
        for (o in objs) {
            val names = runCatching { o["noms"]!!.jsonArray.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.content } }.getOrDefault(emptyList())
            val sim = names.maxOfOrNull { n -> val cw = CoverMatcher.words(n).toSet(); val i = w.count { it in cw }; if (cw.isEmpty() || w.isEmpty()) 0.0 else i.toDouble() / (w.size + cw.size - i) } ?: 0.0
            if (sim >= best) { best = sim; bestTypes = types(o) }
        }
        return "${objs.size} résultat(s), meilleure ressemblance ${(best * 100).toInt()} %, support du meilleur : " + bestTypes.filter { "support" in it }.ifEmpty { listOf("aucun") }.joinToString("/") + " (${bestTypes.size} type(s) d'image)"
    }

    /** Choisit le meilleur « support-2D » d'une réponse jeuInfos (JSON), ou null s'il n'y en a pas. */
    fun pickSupport(json: String, fileName: String): SupportResult.Image? {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        val medias = runCatching { root["response"]!!.jsonObject["jeu"]!!.jsonObject["medias"]!!.jsonArray }.getOrNull() ?: return null
        return pickMedia(medias, fileName)
    }

    private fun pickMedia(medias: kotlinx.serialization.json.JsonArray, fileName: String): SupportResult.Image? {
        val wanted = CoverMatcher.tagsOf(fileName).mapNotNull { tagRegions[it] }
        val order = wanted + regionOrder.filter { it !in wanted }
        var best: SupportResult.Image? = null; var bestRank = Int.MAX_VALUE
        for (m in medias) {
            val o = m as? JsonObject ?: continue
            if (o["type"]?.jsonPrimitive?.content != "support-2D") continue
            val url = o["url"]?.jsonPrimitive?.content ?: continue
            val region = o["region"]?.jsonPrimitive?.content ?: "ss"
            val rank = order.indexOf(region).let { if (it < 0) order.size else it }
            if (rank < bestRank) { bestRank = rank; best = SupportResult.Image(url, (o["format"]?.jsonPrimitive?.content ?: "png").lowercase()) }
        }
        return best
    }

    /** Interprète le code HTTP et le corps d'une réponse : quota dépassé, API fermée, identifiants refusés, jeu inconnu. */
    fun interpret(code: Int, body: String, fileName: String): SupportResult = when {
        code == 200 -> pickSupport(body, fileName) ?: SupportResult.NotFound
        code == 404 -> SupportResult.NotFound
        code == 401 -> SupportResult.Stop("API fermée par ScreenScraper pour le moment (réessaie plus tard)")
        code == 403 -> SupportResult.Stop("identifiants développeur refusés par ScreenScraper")
        code == 429 || code == 430 || code == 431 -> SupportResult.Stop("quota ScreenScraper atteint pour aujourd'hui (reprise demain, ou ajoute ton compte ScreenScraper)")
        code in 500..599 -> SupportResult.Stop("ScreenScraper est surchargé (code $code) ; réessaie plus tard")
        else -> SupportResult.NotFound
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

/** Télécharge les supports de ScreenScraper dans [dir] (un fichier par jeu) ; les jeux sans support sont notés pour ne pas être redemandés. */
class SupportDownloader(private val http: Http, private val dir: File) {
    private val missFile = File(dir, "missing.txt")

    private fun key(g: Game) = g.path.hashCode().toString(16)
    fun fileFor(g: Game): File? = dir.listFiles()?.firstOrNull { it.nameWithoutExtension == key(g) && it.extension != "txt" }

    /** Supprime les fichiers enregistrés qui ne sont pas de vraies images (réponse texte de ScreenScraper) ; renvoie leur nombre. */
    fun purgeInvalid(): Int {
        var n = 0
        dir.listFiles()?.forEach { f ->
            if (f.extension == "txt") return@forEach
            val head = runCatching { f.inputStream().use { it.readNBytes(256) } }.getOrDefault(ByteArray(0))
            if (!ScreenScraper.isImage(head)) { f.delete(); n++ }
        }
        return n
    }

    /** Images présentes sur l'appareil pour ces jeux (lecture hors ligne, sans Shizuku). */
    fun saved(games: List<Game>): Map<String, String> {
        val files = dir.listFiles()?.filter { it.extension != "txt" }?.associateBy { it.nameWithoutExtension } ?: return emptyMap()
        return games.mapNotNull { g -> files[key(g)]?.let { g.path to it.absolutePath } }.toMap()
    }
    private fun misses(): MutableSet<String> = if (missFile.exists()) missFile.readLines().toMutableSet() else mutableSetOf()

    data class Report(val downloaded: Int, val notFound: Int, val stopped: String?, val done: Int, val total: Int, val missBySystem: Map<String, Int> = emptyMap())

    /**
     * Passe les jeux en revue (un seul appel à la fois, avec une pause : ScreenScraper limite les débits).
     * [onProgress] reçoit (jeux traités, total) ; [onFile] reçoit chaque image dès qu'elle est enregistrée.
     */
    suspend fun run(
        login: ScreenScraperLogin, games: List<Game>, have: (Game) -> Boolean,
        onProgress: (Int, Int) -> Unit, onFile: (Game, File) -> Unit,
        altName: (Game) -> String? = { null },
        hashOf: (Game) -> Pair<Long, List<String>>? = { null },
    ): Report {
        dir.mkdirs()
        val missing = misses()
        val todo = games.filter { ScreenScraper.systemIds.containsKey(it.system) && !have(it) && key(it) !in missing && fileFor(it) == null }
        var ok = 0; var nf = 0; var stop: String? = null; var n = 0
        val trace = mutableListOf<String>()
        val missBySystem = sortedMapOf<String, Int>()
        for (g in todo) {
            onProgress(n, todo.size)
            val sys = ScreenScraper.systemIds.getValue(g.system)
            val steps = mutableListOf<String>()
            suspend fun ask(name: String, hash: String? = null, size: Long? = null) = runCatching { http.get(ScreenScraper.requestUrl(login, sys, name, hash, size), useToken = false) }
                .map { steps += (if (hash != null) "empreinte" else "nom") + " → " + ScreenScraper.describe(it.code, it.body); ScreenScraper.interpret(it.code, it.body, g.fileName) }
                .getOrElse { SupportResult.Stop("pas de connexion à ScreenScraper") }
            // 1. Par le contenu du fichier (empreinte) : le nom de la ROM ne compte pas. 2. Par le nom du fichier. 3. Par le nom officiel.
            val h = hashOf(g)
            val hash = h?.second?.firstOrNull { it.length == 32 || it.length == 8 }
            var r = ask(g.fileName, hash, h?.first)
            if (r is SupportResult.NotFound && hash != null) { kotlinx.coroutines.delay(1200); r = ask(g.fileName) }
            // Nom de fichier inconnu (version française, nom perso…) : second essai avec le nom officiel reconnu pour la jaquette.
            val alt = altName(g)?.takeIf { it.isNotBlank() && !it.equals(g.baseName, ignoreCase = true) }
            if (r is SupportResult.NotFound && alt != null) {
                kotlinx.coroutines.delay(1200)
                r = ask(alt + "." + g.fileName.substringAfterLast('.', "zip"))
            }
            // Dernier recours : recherche par titre (sans les mentions entre parenthèses ou crochets).
            if (r is SupportResult.NotFound) {
                kotlinx.coroutines.delay(1200)
                val title = alt?.let { Game(it, g.system, g.dir).title } ?: g.title
                r = runCatching { http.get(ScreenScraper.searchUrl(login, sys, title), useToken = false) }
                    .map { resp ->
                        steps += "titre (${CoverMatcher.words(title).size} mot(s)) → " + ScreenScraper.describe(resp.code, resp.body, title)
                        if (resp.code == 200) ScreenScraper.pickFromSearch(resp.body, title, g.fileName) ?: SupportResult.NotFound
                        else ScreenScraper.interpret(resp.code, "", g.fileName)
                    }.getOrElse { SupportResult.Stop("pas de connexion à ScreenScraper") }
            }
            when (r) {
                is SupportResult.Stop -> { stop = r.reason; break }
                is SupportResult.NotFound -> { missing.add(key(g)); nf++; missBySystem.merge(g.system, 1, Int::plus); trace += "${g.system} .${g.fileName.substringAfterLast('.')} : " + steps.joinToString(" | ") }
                is SupportResult.Image -> {
                    val url = ScreenScraper.mediaUrl(r.url, login)
                    val bytes = url?.let { runCatching { http.getBytes(it) }.getOrNull() }
                    if (bytes == null || !ScreenScraper.isImage(bytes)) { nf++; missBySystem.merge(g.system, 1, Int::plus) }
                    else {
                        val f = File(dir, "${key(g)}.${r.extension.filter { it.isLetterOrDigit() }.ifBlank { "png" }}")
                        f.writeBytes(bytes); ok++; onFile(g, f)
                    }
                }
            }
            n++
            kotlinx.coroutines.delay(1200)
        }
        runCatching { missFile.writeText(missing.joinToString("\n")) }
        runCatching { File(dir, "trace.txt").writeText(trace.joinToString("\n")) }
        onProgress(n, todo.size)
        return Report(ok, nf, stop, n, todo.size, missBySystem)
    }

    /** Photos de consoles déjà sur l'appareil : console → fichier. */
    fun consolePhotos(): Map<String, String> =
        dir.listFiles()?.filter { it.name.startsWith("console_") && it.extension != "txt" }?.associate { it.nameWithoutExtension.removePrefix("console_") to it.absolutePath }.orEmpty()

    /** Télécharge la photo des consoles demandées qui manquent (une seule demande de liste, puis une image par console). Renvoie un compte rendu pour le diagnostic. */
    suspend fun downloadConsoles(login: ScreenScraperLogin, systems: Set<String>): String {
        dir.mkdirs()
        val have = consolePhotos().keys
        val todo = systems.filter { it !in have && ScreenScraper.systemIds.containsKey(it) }
        if (todo.isEmpty()) return "consoles : rien à télécharger"
        val resp = runCatching { http.get(ScreenScraper.systemsUrl(login), useToken = false) }.getOrNull() ?: return "consoles : pas de connexion"
        if (resp.code != 200) return "consoles : code ${resp.code} " + resp.body.take(60).replace('\n', ' ')
        val picks = ScreenScraper.pickConsoleImages(resp.body, todo.map { ScreenScraper.systemIds.getValue(it) }.toSet())
        val lines = mutableListOf<String>()
        var ok = 0
        for (sys in todo) {
            val (img, types) = picks[ScreenScraper.systemIds.getValue(sys)] ?: (null to emptyList())
            if (img == null) { lines += "$sys : aucune image utilisable (types : ${types.joinToString(",").ifEmpty { "système absent de la liste" }})"; continue }
            val url = ScreenScraper.mediaUrl(img.url, login)
            val bytes = url?.let { runCatching { http.getBytes(it, 8_000_000) }.getOrNull() }
            if (bytes == null || !ScreenScraper.isImage(bytes)) { lines += "$sys : image refusée ou illisible (${bytes?.size ?: 0} octets)"; continue }
            File(dir, "console_$sys.${img.extension.filter { it.isLetterOrDigit() }.ifBlank { "png" }}").writeBytes(bytes); ok++
            lines += "$sys : ok (${bytes.size / 1024} Ko, types : ${types.joinToString(",")})"
            kotlinx.coroutines.delay(1200)
        }
        val report = "consoles : $ok/${todo.size} photo(s)\n" + lines.joinToString("\n")
        runCatching { File(dir, "consoles.txt").writeText(report) }
        return "consoles : $ok/${todo.size} photo(s)"
    }

    fun forgetMisses() { runCatching { missFile.delete() } }
}
