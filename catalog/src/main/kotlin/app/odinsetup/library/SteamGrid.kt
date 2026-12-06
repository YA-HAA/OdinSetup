package app.odinsetup.library

import app.odinsetup.catalog.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.URLEncoder

/**
 * Jaquettes SteamGridDB (clé API gratuite de l'utilisateur), pour les jeux sans jaquette libretro (Switch surtout).
 * Recherche par titre, puis première affiche verticale 600x900. Les réponses sont gardées sur l'appareil.
 */
class SteamGridCovers(private val http: Http, private val key: () -> String, private val cacheFile: File) {
    companion object {
        const val BASE = "https://www.steamgriddb.com/api/v2"
        private const val NONE = "-"
        fun searchUrl(title: String) = "$BASE/search/autocomplete/" + URLEncoder.encode(title, "UTF-8").replace("+", "%20")
        fun gridsUrl(gameId: String) = "$BASE/grids/game/$gameId?dimensions=600x900"

        /** Identifiant du premier jeu d'une réponse de recherche. */
        fun firstGameId(json: String): String? = runCatching {
            Json.parseToJsonElement(json).jsonObject["data"]!!.jsonArray.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.content
        }.getOrNull()

        /** Vignette (ou image) de la première affiche d'une réponse « grids ». */
        fun firstGrid(json: String): String? = runCatching {
            val g = Json.parseToJsonElement(json).jsonObject["data"]!!.jsonArray.firstOrNull()?.jsonObject ?: return null
            (g["thumb"] ?: g["url"])?.jsonPrimitive?.content?.takeIf { it.startsWith("https://") }
        }.getOrNull()
    }

    /** Dernier refus de l'API (clé invalide, quota…), pour le diagnostic. */
    @Volatile var lastError: String = ""
        private set

    private val cache: MutableMap<String, String> by lazy {
        runCatching { cacheFile.readLines().filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') } }
            .getOrDefault(emptyMap()).toMutableMap()
    }

    val enabled get() = key().isNotBlank()

    /** chemin du jeu → adresse de l'affiche, pour les jeux demandés. */
    suspend fun match(games: List<Game>): Map<String, String> {
        if (!enabled) return emptyMap()
        val out = mutableMapOf<String, String>()
        var dirty = false
        for (g in games) {
            val k = g.system + "/" + g.title.lowercase()
            val known = cache[k]
            val url = if (known != null) known else {
                val found = runCatching { lookup(g.title) }.getOrNull() ?: continue // erreur réseau ou clé : on réessaiera
                cache[k] = found; dirty = true
                found
            }
            if (url != NONE) out[g.path] = url
        }
        if (dirty) runCatching { cacheFile.parentFile?.mkdirs(); cacheFile.writeText(cache.entries.joinToString("\n") { it.key + "\t" + it.value }) }
        return out
    }

    /** Adresse trouvée, [NONE] si le jeu n'existe pas chez SteamGridDB, null si l'API a refusé (à réessayer plus tard). */
    private suspend fun lookup(title: String): String? {
        val auth = mapOf("Authorization" to "Bearer ${key().trim()}")
        val s = http.get(searchUrl(title), auth)
        if (s.code != 200) { lastError = "recherche : HTTP ${s.code}"; return null }
        val id = firstGameId(s.body) ?: return NONE
        val g = http.get(gridsUrl(id), auth)
        if (g.code != 200) { lastError = "affiches : HTTP ${g.code}"; return null }
        return firstGrid(g.body) ?: NONE
    }
}
