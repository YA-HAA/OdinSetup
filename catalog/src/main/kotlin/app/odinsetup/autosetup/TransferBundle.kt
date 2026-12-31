package app.odinsetup.autosetup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Réglages d'Odin Setup à emporter vers un autre appareil. Rien de secret n'y figure : ni mot de passe, ni clé, ni jeton.
 * Les chemins des jeux sont écrits depuis la racine du stockage (« ~/Gaming/Roms/… ») pour rester valables sur l'autre appareil.
 */
@Serializable
data class TransferBundle(
    val version: Int = 1,
    val theme: String = "", val powerProfile: String = "", val salonMode: String = "",
    val emulators: List<String> = emptyList(),
    val favorites: List<String> = emptyList(), val finished: List<String> = emptyList(),
    val collections: Map<String, List<String>> = emptyMap(),
    val playTotals: Map<String, Long> = emptyMap(), val playCounts: Map<String, Long> = emptyMap(), val playLast: Map<String, Long> = emptyMap(),
    val playDays: Map<String, Long> = emptyMap(),
    val followed: List<String> = emptyList(),
) {
    /** Les mêmes réglages avec chaque chemin passé par [f] (vers la forme portable, ou vers les chemins de l'appareil). */
    fun mapPaths(f: (String) -> String): TransferBundle = copy(
        favorites = favorites.map(f), finished = finished.map(f), collections = collections.mapValues { it.value.map(f) },
        playTotals = playTotals.mapKeys { f(it.key) }, playCounts = playCounts.mapKeys { f(it.key) }, playLast = playLast.mapKeys { f(it.key) },
    )

    companion object {
        /** Emplacement dans le dossier Gaming : il voyage avec le reste. */
        const val FILE = "OdinSetup/reglages-odinsetup.json"
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

        /** Chemin de l'appareil → forme portable. Un chemin hors du stockage principal (carte SD) est gardé tel quel. */
        fun portable(path: String, base: String): String = if (path.startsWith("$base/")) "~" + path.removePrefix(base) else path
        /** Forme portable → chemin sur cet appareil. */
        fun local(path: String, base: String): String = if (path.startsWith("~/")) base + path.drop(1) else path

        fun encode(b: TransferBundle): String = json.encodeToString(serializer(), b)
        fun decode(text: String): TransferBundle? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()?.takeIf { it.version == 1 }
    }
}
