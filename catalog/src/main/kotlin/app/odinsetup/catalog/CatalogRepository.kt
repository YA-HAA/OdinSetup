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

    /** Rafraîchit le catalogue s'il a plus de trois jours (ou s'il n'a jamais été téléchargé). Vrai si une nouvelle copie a été prise. */
    suspend fun refreshIfOld(now: Long = System.currentTimeMillis()): Boolean {
        val age = withContext(Dispatchers.IO) { cacheFile.takeIf { it.exists() }?.let { now - it.lastModified() } }
        if (age != null && age in 0..MAX_AGE_MS) return false
        return refresh().isSuccess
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
        // La dernière version publiée d'abord ; l'ancienne adresse directe (retirée par son auteur fin 2026) sert de secours si elle revient.
        runCatching {
            val rel = fetchOk(RELEASE_API)
            val assets = Json.parseToJsonElement(rel).jsonObject["assets"]?.jsonArray.orEmpty()
            val url = assets.map { it.jsonObject }
                .firstOrNull { it["name"]?.jsonPrimitive?.content?.let { n -> n.startsWith("obtainium-emulation-pack") && n.endsWith(".json") } == true }
                ?.get("browser_download_url")?.jsonPrimitive?.content
                ?: error("aucun fichier .json dans la dernière release")
            fetchOk(url)
        }.onSuccess { return it }.onFailure { errors += "release : ${it.message}" }
        runCatching { fetchOk(PRIMARY_URL) }.onSuccess { return it }.onFailure { errors += "latest.json : ${it.message}" }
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

        /** Entrées du pack qui installeraient par-dessus une autre : RetroArch « nightly » a le même paquet que la version stable. */
        private val ignored = setOf("487343355")

        /** Au-delà, la copie gardée est rafraîchie toute seule à l'ouverture de l'appli. */
        const val MAX_AGE_MS = 3L * 24 * 3600 * 1000

        /** Corrections locales, appliquées aussi au catalogue téléchargé (le cache écrase sinon la copie intégrée). */
        private val apkFilterOverrides = mapOf("com.droiddeck.launcher" to "(?i)DroidDeck.*\\.apk$")

        private fun applyOverrides(id: String, s: SourceSettings): SourceSettings =
            apkFilterOverrides[id]?.let { s.copy(apkFilterRegEx = it, invertApkFilter = false) } ?: s

        /** Décode le pack puis le second JSON (additionalSettings) de chaque app. */
        fun parse(json: String): List<CatalogEntry> {
            val pack = CatalogJson.decodeFromString(ObtainiumPack.serializer(), json)
            require(pack.apps.isNotEmpty()) { "Catalogue vide" }
            fun key(a: ObtainiumApp) = a.url.trimEnd('/').lowercase()
            // Les ajouts de l'appli passent devant : le pack peut se mettre à suivre un de ces dépôts sous un autre identifiant, et les écrans
            // (Switch natif, Ports) les cherchent par le leur. Puis le pack, puis les dépôts que l'utilisateur a ajoutés lui-même.
            val ours = CatalogExtras.apps
            val ourUrls = ours.map(::key).toSet()
            val known = pack.apps.filter { key(it) !in ourUrls && it.id !in ignored }
            val urls = (ours + known).map(::key).toSet()
            return (known + ours + CatalogExtras.customApps.filter { key(it) !in urls })
                .filter { it.url.startsWith("https://") && it.id.isNotBlank() }
                // Le pack contient parfois deux variantes sous le même identifiant (version stable et version de test) : une seule est gardée.
                .distinctBy { it.id }
                .map { CatalogEntry(it, applyOverrides(it.id, SourceSettings.parse(it.additionalSettings)), ConsoleMap.groupOf(it)) }
                .sortedWith(compareBy({ it.group.ordinal }, { it.name.lowercase() }))
        }
    }
}
