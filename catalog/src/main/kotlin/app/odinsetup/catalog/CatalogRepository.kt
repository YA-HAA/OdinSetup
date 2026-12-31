package app.odinsetup.catalog

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Catalogue = pack communautaire RJNY/Obtainium-Emulation-Pack (licence Unlicense).
 * Ordre de lecture : cache disque (filesDir/emulators_catalog.json) puis instantané embarqué.
 * Ordre de mise à jour : fichier "latest" du dépôt, puis fichier joint à la dernière release.
 */
class CatalogRepository(private val context: Context, private val http: Http) {

    enum class Origin { NETWORK, CACHE, SNAPSHOT }
    data class Loaded(val entries: List<CatalogEntry>, val origin: Origin, val updatedAtMillis: Long?)

    private val cacheFile get() = File(context.filesDir, CACHE_NAME)

    suspend fun load(): Loaded = withContext(Dispatchers.IO) {
        val cached = cacheFile.takeIf { it.exists() }?.let { f ->
            runCatching { parse(f.readText()) }.getOrNull()?.let { Loaded(it, Origin.CACHE, f.lastModified()) }
        }
        cached ?: Loaded(parse(readSnapshot()), Origin.SNAPSHOT, null)
    }

    /** Télécharge, valide, puis remplace le cache. En cas d'échec, l'ancien cache reste intact. */
    suspend fun refresh(): Result<Loaded> = runCatching {
        val body = downloadFromAnySource()
        val entries = parse(body) // lève une exception si le JSON est invalide ou vide
        withContext(Dispatchers.IO) {
            val tmp = File(context.filesDir, "$CACHE_NAME.tmp")
            tmp.writeText(body)
            check(tmp.renameTo(cacheFile) || (cacheFile.delete() && tmp.renameTo(cacheFile))) {
                "Impossible d'écrire le cache du catalogue."
            }
        }
        Loaded(entries, Origin.NETWORK, System.currentTimeMillis())
    }

    private suspend fun downloadFromAnySource(): String {
        val errors = mutableListOf<String>()
        runCatching { fetchOk(PRIMARY_URL) }.onSuccess { return it }.onFailure { errors += "latest.json : ${it.message}" }
        runCatching {
            val rel = fetchOk(RELEASE_API)
            val assets = Json.parseToJsonElement(rel).jsonObject["assets"]?.jsonArray.orEmpty()
            val url = assets.map { it.jsonObject }
                .firstOrNull { it["name"]?.jsonPrimitive?.content?.let { n -> n.startsWith("obtainium-emulation-pack") && n.endsWith(".json") } == true }
                ?.get("browser_download_url")?.jsonPrimitive?.content
                ?: error("aucun fichier .json dans la dernière release")
            fetchOk(url)
        }.onSuccess { return it }.onFailure { errors += "release : ${it.message}" }
        throw ResolveException("Catalogue injoignable (${errors.joinToString("; ")})")
    }

    private suspend fun fetchOk(url: String): String {
        val r = http.get(url)
        check(r.code in 200..299) { "HTTP ${r.code}" }
        return r.body
    }

    private suspend fun readSnapshot(): String = withContext(Dispatchers.IO) {
        context.assets.open(SNAPSHOT_ASSET).bufferedReader().use { it.readText() }
    }

    companion object {
        const val CACHE_NAME = "emulators_catalog.json"
        const val SNAPSHOT_ASSET = "emulators_catalog_snapshot.json"
        const val PRIMARY_URL =
            "https://raw.githubusercontent.com/RJNY/Obtainium-Emulation-Pack/main/obtainium-emulation-pack-latest.json"
        const val RELEASE_API = "https://api.github.com/repos/RJNY/Obtainium-Emulation-Pack/releases/latest"

        /** Corrections locales, appliquées aussi au catalogue téléchargé (le cache écrase sinon la copie intégrée). */
        private val apkFilterOverrides = mapOf("com.droiddeck.launcher" to "(?i)DroidDeck.*\\.apk$")

        private fun applyOverrides(id: String, s: SourceSettings): SourceSettings =
            apkFilterOverrides[id]?.let { s.copy(apkFilterRegEx = it, invertApkFilter = false) } ?: s

        /** Décode le pack puis le second JSON (additionalSettings) de chaque app. */
        fun parse(json: String): List<CatalogEntry> {
            val pack = CatalogJson.decodeFromString(ObtainiumPack.serializer(), json)
            require(pack.apps.isNotEmpty()) { "Catalogue vide" }
            val urls = pack.apps.map { it.url.trimEnd('/').lowercase() }.toSet()
            // Le pack de la communauté, puis les ajouts de l'appli, puis les dépôts que l'utilisateur a ajoutés lui-même (sans doublon d'adresse).
            return (pack.apps + (CatalogExtras.apps + CatalogExtras.customApps).filter { it.url.trimEnd('/').lowercase() !in urls && pack.apps.none { a -> a.id == it.id } })
                .filter { it.url.startsWith("https://") && it.id.isNotBlank() }
                .map { CatalogEntry(it, applyOverrides(it.id, SourceSettings.parse(it.additionalSettings)), ConsoleMap.groupOf(it)) }
                .sortedWith(compareBy({ it.group.ordinal }, { it.name.lowercase() }))
        }
    }
}
