package app.odinsetup.catalog

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.net.URLEncoder

/** Un jeu gratuit de Homebrew Hub (hh.gbdev.io) : fait par un amateur ou un studio indépendant, proposé par son auteur. */
data class Homebrew(
    val slug: String, val title: String, val developer: String, val platform: String, val type: String,
    val license: String, val tags: List<String>, val file: String,
    /** Dossier du jeu chez Homebrew Hub (« database-gb », « database-gba », « database-nes »). */
    val basepath: String = "", val screenshot: String = "",
) {
    /** Console de la bibliothèque où ranger ce jeu ; null si l'appli ne la connaît pas. */
    val system: String? get() = HomebrewHub.platforms[platform.uppercase()]
    val fileUrl: String get() = HomebrewHub.fileUrl(basepath, slug, file)
    /** Une capture du jeu, fournie par son auteur ; null s'il n'y en a pas. */
    val screenshotUrl: String? get() = screenshot.takeIf { it.isNotEmpty() }?.let { HomebrewHub.fileUrl(basepath, slug, it) }
}

data class HomebrewPage(val entries: List<Homebrew>, val total: Int, val page: Int, val pages: Int)

/**
 * Lecture du catalogue public de Homebrew Hub (API documentée dans gbdev/homebrewhub, API.md).
 * Les fichiers d'un jeu se téléchargent sous /static/<dossier>/entries/<jeu>/<fichier> : la route « /api/entry/<jeu>/<fichier> » de la
 * documentation répond 404 (vérifié depuis le test cloud).
 * Rien n'est embarqué dans l'appli : chaque page est demandée au site quand l'utilisateur la consulte, chaque jeu téléchargé chez lui à la demande.
 * Les « hackrom » (jeux du commerce modifiés) ne sont jamais demandés.
 */
object HomebrewHub {
    const val API = "https://hh3.gbdev.io/api"
    const val SITE = "https://hh.gbdev.io"

    /** Plateforme du site → console de la bibliothèque. */
    val platforms: Map<String, String> = mapOf("GB" to "gb", "GBC" to "gbc", "GBA" to "gba", "NES" to "nes")

    /** Types proposés (libellé → valeur de l'API). */
    val types: List<Pair<String, String>> = listOf("Jeux" to "game", "Démos" to "demo", "Outils" to "homebrew")

    private val romExt = setOf("gb", "gbc", "gba", "nes")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun searchUrl(platform: String, type: String, title: String, page: Int): String {
        val t = if (type in types.map { it.second }) type else "game"
        return "$API/search?platform=${enc(platform)}&type=$t&page=$page&page_elements=10&order_by=title" +
            (if (title.isNotBlank()) "&title=${enc(title.trim())}" else "")
    }

    const val STATIC = "https://hh3.gbdev.io/static"
    private val basepaths = mapOf("GB" to "database-gb", "GBC" to "database-gb", "GBA" to "database-gba", "NES" to "database-nes")

    /** Adresse d'un fichier du jeu (ROM ou capture) ; [filename] peut être dans un sous-dossier (« files/jeu.gb »). */
    fun fileUrl(basepath: String, slug: String, filename: String): String =
        "$STATIC/${enc(basepath)}/entries/${enc(slug)}/" + filename.split('/').joinToString("/") { enc(it) }

    /** Chemin relatif sans danger : pas de retour en arrière, pas de segment caché ni vide. */
    private fun safeRel(n: String) = n.isNotEmpty() && '\\' !in n && n.none { it.code < 0x20 } && n.split('/').all { it.isNotEmpty() && !it.startsWith(".") }
    fun pageUrl(slug: String): String = "$SITE/game/${enc(slug)}"

    private fun str(e: JsonElement?): String = when (e) {
        is JsonPrimitive -> e.content
        is JsonObject -> str(e["name"])
        is JsonArray -> e.map { str(it) }.filter { it.isNotBlank() }.joinToString(", ")
        else -> ""
    }.trim()

    /** Un jeu, que la réponse le donne tel quel ou enveloppé dans « data ». Null s'il n'a pas de fichier jouable pour une console connue. */
    fun parseEntry(el: JsonElement): Homebrew? {
        val o = (el as? JsonObject) ?: return null
        val m = (o["data"] as? JsonObject) ?: o
        val slug = str(m["slug"]); val platform = str(m["platform"]).uppercase()
        if (slug.isEmpty() || platform !in platforms || slug.any { it == '/' || it == '\\' || it.code < 0x20 }) return null
        val type = str(m["typetag"]).lowercase()
        if (type == "hackrom") return null
        val files = (m["files"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        fun ok(f: JsonObject): Boolean {
            val n = str(f["filename"])
            return safeRel(n) && n.substringAfterLast('.', "").lowercase() in romExt
        }
        fun flag(f: JsonObject, k: String) = (f[k] as? JsonPrimitive)?.booleanOrNull == true
        val file = files.firstOrNull { ok(it) && flag(it, "default") } ?: files.firstOrNull { ok(it) && flag(it, "playable") } ?: files.firstOrNull { ok(it) } ?: return null
        val base = str(m["basepath"]).ifEmpty { str(o["basepath"]) }.takeIf { b -> b.isNotEmpty() && b.all { it.isLetterOrDigit() || it == '-' || it == '_' } } ?: basepaths.getValue(platform)
        val shot = (m["screenshots"] as? JsonArray).orEmpty().map { str(it) }
            .firstOrNull { safeRel(it) && it.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "gif", "webp") }.orEmpty()
        return Homebrew(
            slug, str(m["title"]).ifEmpty { slug }, str(m["developer"]), platform, type, str(m["gameLicense"]).ifEmpty { str(m["license"]) },
            (m["tags"] as? JsonArray).orEmpty().map { str(it) }.filter { it.isNotBlank() }, str(file["filename"]), base, shot,
        )
    }

    /** Une page de résultats : la liste est sous « entries » ; les compteurs sont « results », « page_current » et « page_total ». */
    fun parsePage(body: String): HomebrewPage {
        val root = json.parseToJsonElement(body)
        val list: List<JsonElement> = when (root) {
            is JsonArray -> root
            is JsonObject -> (root["entries"] as? JsonArray) ?: (root["results"] as? JsonArray) ?: JsonArray(emptyList())
            else -> emptyList()
        }
        val o = root as? JsonObject
        fun int(k: String) = (o?.get(k) as? JsonPrimitive)?.intOrNull
        val entries = list.mapNotNull { runCatching { parseEntry(it) }.getOrNull() }
        return HomebrewPage(entries, int("results") ?: entries.size, int("page_current") ?: 1, int("page_total") ?: 1)
    }

    /** Nom du fichier rangé dans le dossier de jeux : le titre, marqué « (Homebrew) », avec l'extension d'origine. */
    fun fileName(h: Homebrew): String {
        val ext = h.file.substringAfterLast('.', "").lowercase()
        val clean = h.title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(80).ifEmpty { h.slug }
        return "$clean (Homebrew).$ext"
    }
}

/** Un dépôt public sur GitHub ou Codeberg. */
data class RepoRef(val host: String, val owner: String, val name: String) {
    val key: String get() = "$host/$owner/$name"
    val label: String get() = "$owner/$name"
    val pageUrl: String get() = "https://$host/$owner/$name"
    /** Adresse qui donne la dernière version publiée. */
    val latestUrl: String get() = if (host == "github.com") "https://api.github.com/repos/$owner/$name/releases/latest" else "https://$host/api/v1/repos/$owner/$name/releases/latest"
}

/** Un dépôt de la liste proposée : sa catégorie, ce que c'est, et son lien avec l'appli. */
data class CuratedRepo(val ref: RepoRef, val category: String, val about: String, val role: String)

object Repos {
    private val part = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,99}$")
    private val hosts = setOf("github.com", "codeberg.org")

    /** « auteur/depot », ou une adresse GitHub / Codeberg complète. Null si ce n'est pas un dépôt reconnu. */
    fun parse(input: String): RepoRef? {
        var s = input.trim().removePrefix("https://").removePrefix("http://").removePrefix("www.").substringBefore('?').substringBefore('#').trimEnd('/')
        var host = "github.com"
        val first = s.substringBefore('/').lowercase()
        if (first in hosts) { host = first; s = s.substringAfter('/', "") } else if ('.' in first && s.count { it == '/' } >= 2) return null
        val parts = s.split('/').filter { it.isNotEmpty() }
        if (parts.size < 2) return null
        val owner = parts[0]; val name = parts[1].removeSuffix(".git")
        if (!part.matches(owner) || !part.matches(name) || name == "." || name == "..") return null
        return RepoRef(host, owner, name)
    }

    /** Nom de la dernière version dans la réponse de l'API (« tag_name ») ; null si elle n'en donne pas. */
    fun latestTag(body: String): String? = runCatching {
        (Json.parseToJsonElement(body).jsonObject["tag_name"] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun gh(owner: String, name: String, category: String, about: String, role: String) = CuratedRepo(RepoRef("github.com", owner, name), category, about, role)

    /** Projets à connaître : ceux dont l'appli se sert, et quelques listes à parcourir. */
    val curated: List<CuratedRepo> = listOf(
        gh("RJNY", "Obtainium-Emulation-Pack", "Émulateurs", "La liste d'émulateurs que l'appli suit déjà.", "Alimente Découvrir › Émulateurs"),
        gh("kalasyan", "recompa", "Ports", "Catalogue de ports natifs, dans sa propre appli.", "S'installe depuis Ports"),
        CuratedRepo(RepoRef("codeberg.org", "BBoi34", "Obtainium-Recomp-Decomp"), "Ports", "Ports testés à la manette. Hébergé sur Codeberg.", "A inspiré la sélection de Ports"),
        gh("igawa6", "peanuts-native", "Ports", "Convertit tes jeux Switch en applis Android.", "Alimente Ports › Switch natif"),
        gh("Droid-Deck", "DroidDeck", "Jeux PC", "Steam en local sur Android, interface façon console.", "Alimente Ports › Jeux PC"),
        gh("gbdev", "database", "Homebrew", "Les jeux Game Boy de Homebrew Hub.", "Alimente Découvrir › Homebrew"),
        gh("PCSX2", "pcsx2_patches", "Mods", "Patchs écran large et image stable pour PlayStation 2.", "À connaître pour tes jeux PS2"),
        gh("masagrator", "NXGraphicsPatches", "Mods", "Patchs graphiques et 60 images par seconde pour des jeux Switch.", "À connaître pour tes jeux Switch"),
        gh("libretro", "libretro-database", "Mods", "Base de RetroArch : noms des jeux, codes de triche.", "Sert à reconnaître tes jeux"),
        gh("daedric7", "awesome-emulators-android", "Listes", "Tous les émulateurs Android, console par console.", "À parcourir pour trouver une console en plus"),
    )
}
