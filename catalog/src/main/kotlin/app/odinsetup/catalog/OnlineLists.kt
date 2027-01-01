package app.odinsetup.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File

/**
 * Une source de mods : un site ou un dépôt à ouvrir, avec ce qu'on y trouve. L'appli n'héberge et ne télécharge rien d'ici : elle y emmène.
 * [kind] : rayon (voir [ModCatalog.kinds]). [systems] : consoles concernées, vide = toutes. [how] : quoi en faire une fois sur place.
 */
@Serializable
data class ModSource(
    val id: String, val name: String, val about: String, val kind: String, val url: String,
    val systems: List<String> = emptyList(), val how: String = "", val added: String = "",
)

/** Les sources de l'écran Mods et packs, rangées par rayon. Même principe que [PortCatalog] : copie intégrée, puis version en ligne. */
object ModCatalog {
    /** Rayons, dans l'ordre d'affichage : identifiant → nom. */
    val kinds: Map<String, String> = linkedMapOf(
        "traductions" to "Traductions", "images" to "Écran large et 60 images/s", "textures" to "Textures HD",
        "triche" to "Codes de triche", "ecran" to "Filtres et cadres", "jeux" to "Mods de jeux",
    )

    @Volatile var all: List<ModSource> = OnlineLists.parseMods(OnlineLists.bundled(OnlineLists.MODS))
        private set

    fun use(list: List<ModSource>) { if (list.isNotEmpty()) all = list }

    /** Les sources d'un rayon (null : toutes), celles qui servent aux consoles de l'utilisateur d'abord. */
    fun pick(kind: String?, mine: Set<String>): List<ModSource> =
        all.filter { kind == null || it.kind == kind }.sortedWith(compareBy({ s -> mine.isNotEmpty() && s.systems.isNotEmpty() && s.systems.none { it in mine } }, { kinds.keys.indexOf(it.kind) }))
}

/**
 * Listes tenues dans le dépôt d'Odin Setup : ajouter un port ou une source là-bas suffit, sans nouvelle version de l'appli.
 * Ce qui arrive du réseau est vérifié avant d'être utilisé : une entrée mal formée est ignorée, un fichier illisible laisse la liste d'avant.
 */
object OnlineLists {
    const val PORTS = "ports"
    const val MODS = "mods"
    const val BASE = "https://raw.githubusercontent.com/YA-HAA/OdinSetup/main/catalog/src/main/resources/lists/"

    @Serializable private data class PortsFile(val version: Int = 1, val ports: List<PortInfo> = emptyList())
    @Serializable private data class ModsFile(val version: Int = 1, val sources: List<ModSource> = emptyList())

    private val portId = Regex("^extra\\.[a-z0-9_]{2,40}$")
    private val modId = Regex("^[a-z0-9_-]{2,40}$")
    private val repo = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,99}/[A-Za-z0-9_.-]{1,100}$")

    /** La copie livrée avec l'appli. */
    fun bundled(name: String): String =
        checkNotNull(OnlineLists::class.java.getResourceAsStream("/lists/$name.json")) { "Liste $name absente de l'appli" }.bufferedReader().use { it.readText() }

    fun parsePorts(text: String): List<PortInfo> = CatalogJson.decodeFromString(PortsFile.serializer(), text).ports
        .filter { portId.matches(it.id) && repo.matches(it.repo) && it.name.isNotBlank() && it.game.isNotBlank() }.distinctBy { it.id }

    fun parseMods(text: String): List<ModSource> = CatalogJson.decodeFromString(ModsFile.serializer(), text).sources
        .filter { modId.matches(it.id) && it.kind in ModCatalog.kinds && it.url.startsWith("https://") && it.url.none { c -> c.isWhitespace() } && it.name.isNotBlank() }.distinctBy { it.id }

    /** Vrai pendant les trente jours qui suivent [added] (AAAA-MM-JJ). */
    fun isNew(added: String, today: java.time.LocalDate = java.time.LocalDate.now()): Boolean =
        runCatching { java.time.LocalDate.parse(added) }.getOrNull()?.let { !today.isBefore(it) && today.isBefore(it.plusDays(30)) } ?: false
}

/** Garde la dernière version en ligne des listes dans [dir] et la met en service. */
class ListsRepository(private val dir: File, private val http: Http) {
    private fun file(name: String) = File(dir, "liste-$name.json")

    private fun use(name: String, text: String): Boolean = runCatching {
        when (name) {
            OnlineLists.PORTS -> OnlineLists.parsePorts(text).also { PortCatalog.use(it) }.isNotEmpty()
            else -> OnlineLists.parseMods(text).also { ModCatalog.use(it) }.isNotEmpty()
        }
    }.getOrDefault(false)

    /** Met en service les copies gardées, si elles sont plus récentes que l'appli installée ([appInstalledAt] : une mise à jour livre des listes fraîches). */
    suspend fun load(appInstalledAt: Long) = withContext(Dispatchers.IO) {
        for (n in names) file(n).takeIf { it.exists() && it.lastModified() > appInstalledAt }?.let { f -> runCatching { use(n, f.readText()) } }
    }

    /** Relit les listes en ligne si la dernière lecture date de plus d'un jour. Vrai si au moins une a été reprise. */
    suspend fun refresh(force: Boolean = false, now: Long = System.currentTimeMillis()): Boolean {
        var changed = false
        for (n in names) {
            val f = file(n)
            if (!force && withContext(Dispatchers.IO) { f.exists() && now - f.lastModified() in 0..MAX_AGE_MS }) continue
            val body = runCatching { http.get(OnlineLists.BASE + n + ".json", useToken = false) }.getOrNull()?.takeIf { it.code == 200 && it.body.length < 500_000 }?.body ?: continue
            if (use(n, body)) { changed = true; withContext(Dispatchers.IO) { runCatching { dir.mkdirs(); f.writeText(body) } } }
        }
        return changed
    }

    private companion object {
        val names = listOf(OnlineLists.PORTS, OnlineLists.MODS)
        const val MAX_AGE_MS = 24L * 3600 * 1000
    }
}
