package app.odinsetup.library

import app.odinsetup.catalog.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.text.Normalizer

/** Un jeu de la liste officielle de Peanuts Native. [update] = version de mise à jour attendue (ex. « 1.10 »), vide si inconnue. */
data class PeanutsGame(val titleId: String, val name: String, val update: String)

/** Verdict pour un jeu Switch de la bibliothèque. */
sealed class PeanutsBadge {
    /** Titre reconnu par son Title ID dans le nom du fichier. */
    data class Native(val game: PeanutsGame) : PeanutsBadge()
    /** Titre reconnu seulement par son nom : la version de mise à jour doit être vérifiée. */
    data class NeedsUpdate(val game: PeanutsGame) : PeanutsBadge()
    object Emulator : PeanutsBadge()
}

/** Liste officielle des jeux pris en charge (peanuts/games.json du dépôt igawa6/peanuts-native), gardée sur l'appareil. */
object PeanutsCompat {
    const val URL = "https://raw.githubusercontent.com/igawa6/peanuts-native/main/peanuts/games.json"
    private val titleId = Regex("(?<![0-9A-Fa-f])(01[0-9A-Fa-f]{14})(?![0-9A-Fa-f])")

    fun parse(json: String): List<PeanutsGame> = runCatching {
        Json.parseToJsonElement(json).jsonObject["games"]!!.jsonArray.mapNotNull {
            val o = it.jsonObject
            val id = o["title_id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val name = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            PeanutsGame(id.uppercase(), name, o["readme_update"]?.jsonPrimitive?.content.orEmpty().takeIf { u -> u != "?" }.orEmpty())
        }
    }.getOrDefault(emptyList())

    private fun key(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().filter { it.isLetterOrDigit() }

    /** Title ID présent dans un nom de fichier du type « Jeu [0100152000022000][v0].nsp ». */
    fun titleIdOf(fileName: String): String? = titleId.find(fileName)?.groupValues?.get(1)?.uppercase()

    fun badge(game: Game, list: List<PeanutsGame>): PeanutsBadge {
        if (game.system != "switch") return PeanutsBadge.Emulator
        // Une mise à jour d'un jeu a le Title ID du jeu avec « 800 » à la fin (le jeu de base finit par « 000 »).
        val byId = titleIdOf(game.fileName)?.let { id ->
            val base = if (id.endsWith("800")) id.dropLast(3) + "000" else id
            list.firstOrNull { it.titleId == base }
        }
        if (byId != null) return PeanutsBadge.Native(byId)
        // Sans Title ID : rapprochement par le nom (sans région, version ni crochets) ; la version reste à vérifier.
        val k = key(CoverMatcher.words(game.baseName).joinToString(" "))
        if (k.length >= 4) list.firstOrNull { key(CoverMatcher.words(it.name).joinToString(" ")) == k }?.let { return PeanutsBadge.NeedsUpdate(it) }
        return PeanutsBadge.Emulator
    }

    /** Résultat pour tous les jeux Switch : chemin → verdict. */
    fun badges(games: List<Game>, list: List<PeanutsGame>): Map<String, PeanutsBadge> =
        if (list.isEmpty()) emptyMap() else games.filter { it.system == "switch" }.associate { it.path to badge(it, list) }
}

class PeanutsCompatRepository(private val http: Http, private val dir: File) {
    private val cache = File(dir, "peanuts-games.json")

    /** Liste à jour si le réseau répond, sinon la copie gardée sur l'appareil. */
    suspend fun load(): List<PeanutsGame> {
        // La liste change rarement : on ne la retélécharge qu'après 12 h.
        if (cache.exists() && System.currentTimeMillis() - cache.lastModified() < 12L * 3600_000) {
            PeanutsCompat.parse(runCatching { cache.readText() }.getOrDefault("")).takeIf { it.isNotEmpty() }?.let { return it }
        }
        val fresh = runCatching { http.get(PeanutsCompat.URL, useToken = false) }.getOrNull()?.takeIf { it.code == 200 }?.body
        val list = fresh?.let { PeanutsCompat.parse(it) }.orEmpty()
        if (list.isNotEmpty()) { runCatching { dir.mkdirs(); cache.writeText(fresh!!) }; return list }
        return runCatching { PeanutsCompat.parse(cache.readText()) }.getOrDefault(emptyList())
    }
}
