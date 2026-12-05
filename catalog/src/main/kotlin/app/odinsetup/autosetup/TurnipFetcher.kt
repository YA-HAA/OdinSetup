package app.odinsetup.autosetup

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import app.odinsetup.catalog.ApkDownloader
import app.odinsetup.catalog.Asset
import app.odinsetup.catalog.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Récupère des pilotes Turnip (.zip) dans les releases GitHub d'un dépôt puis les copie dans /storage/emulated/0/Drivers_Turnip/.
 * Le nom des assets de K11MCH1/AdrenoToolsDrivers n'a pas pu être vérifié : on prend les .zip publiés, filtrés par une regex
 * réglable, et à défaut les .zip présents à la racine du dépôt. Si rien n'est trouvé on le dit, on n'invente pas d'URL.
 */
class TurnipFetcher(
    private val http: Http,
    private val downloader: ApkDownloader,
    private val shell: PrivilegedShell,
    private val journal: SetupJournal? = null,
) {
    data class Candidate(val name: String, val url: String, val size: Long, val origin: String)

    companion object {
        const val DEFAULT_REPO = "K11MCH1/AdrenoToolsDrivers"
        const val DEST_DIR = "/storage/emulated/0/Drivers_Turnip"
        private const val MAX_BYTES = 80L * 1024 * 1024
        private val repoRx = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

        /**
         * Classe les pilotes selon le GPU (génération Adreno : 740, 750, 830, 840…). Les pilotes Turnip « a8xx »
         * sont écartés sur un Adreno 7xx ; sur un 8xx ils passent en premier. Sans GPU connu : ordre des releases.
         */
        fun rank(candidates: List<Candidate>, adreno: Int?): List<Candidate> {
            if (adreno == null) return candidates
            val a8 = Regex("a8xx|a8\\d\\d", RegexOption.IGNORE_CASE)
            fun score(c: Candidate): Int? {
                val n = c.name.lowercase()
                return when {
                    a8.containsMatchIn(n) -> if (adreno >= 800) 4 else null
                    "turnip" in n -> (if (adreno < 800) 4 else 1) - (if ("gmem" in n) 1 else 0)
                    "qualcomm" in n || "adpkg" in n -> 2
                    else -> 1
                }
            }
            return candidates.mapIndexedNotNull { i, c -> score(c)?.let { Triple(c, it, i) } }
                .sortedWith(compareByDescending<Triple<Candidate, Int, Int>> { it.second }.thenBy { it.third })
                .map { it.first }
        }

        fun safeFileName(n: String) = n.replace(Regex("[^A-Za-z0-9._-]"), "_")

        /** Extrait les .zip d'une réponse `releases` GitHub (la plus récente d'abord). */
        fun parseReleases(json: String, nameRegex: Regex): List<Candidate> {
            val root = Json.parseToJsonElement(json)
            if (root !is JsonArray) return emptyList()
            val out = mutableListOf<Candidate>()
            for (rel in root) {
                val o = rel.jsonObject
                if (o["draft"]?.jsonPrimitive?.booleanOrNull == true) continue
                val tag = o["tag_name"]?.jsonPrimitive?.content ?: "?"
                val assets = o["assets"] as? JsonArray ?: continue
                for (a in assets) {
                    val ao = a.jsonObject
                    val name = ao["name"]?.jsonPrimitive?.content ?: continue
                    val url = ao["browser_download_url"]?.jsonPrimitive?.content ?: continue
                    if (!name.endsWith(".zip", true) || !nameRegex.containsMatchIn(name)) continue
                    out += Candidate(name, url, ao["size"]?.jsonPrimitive?.longOrNull ?: 0, "release $tag")
                }
            }
            return out
        }

        fun parseContents(json: String, nameRegex: Regex): List<Candidate> {
            val root = Json.parseToJsonElement(json)
            if (root !is JsonArray) return emptyList()
            return root.mapNotNull { el ->
                val o: JsonObject = el.jsonObject
                val name = o["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val url = o["download_url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                if (o["type"]?.jsonPrimitive?.content != "file" || !name.endsWith(".zip", true) || !nameRegex.containsMatchIn(name)) null
                else Candidate(name, url, o["size"]?.jsonPrimitive?.longOrNull ?: 0, "dépôt")
            }
        }
    }

    /** @return la liste (la 1re = recommandée, jusqu'à [limit] − 1 alternatives). Vide si rien de téléchargeable. */
    suspend fun discover(repo: String = DEFAULT_REPO, nameRegex: Regex = Regex(".*"), limit: Int = 5, adreno: Int? = null): List<Candidate> {
        require(repoRx.matches(repo)) { "Dépôt invalide : $repo" }
        val rel = http.get("https://api.github.com/repos/$repo/releases?per_page=10")
        var found = if (rel.code == 200) parseReleases(rel.body, nameRegex) else emptyList()
        if (found.isEmpty()) {
            val c = http.get("https://api.github.com/repos/$repo/contents")
            if (c.code == 200) found = parseContents(c.body, nameRegex)
        }
        return rank(found.filter { it.size == 0L || it.size <= MAX_BYTES }.distinctBy { it.name }, adreno).take(limit)
    }

    suspend fun downloadAll(
        candidates: List<Candidate>,
        log: suspend (String, Boolean) -> Unit,
        progress: (Int, Int, String, Float?) -> Unit = { _, _, _, _ -> },
    ): Int {
        shell.mkdirsJournaled(DEST_DIR, journal)
        var ok = 0
        for ((i, c) in candidates.withIndex()) {
            try {
                val zip = downloader.download(Asset(c.name, c.url, c.size), "turnip-${safeFileName(c.name)}") { f -> progress(i, candidates.size, c.name, f) }
                val dest = "$DEST_DIR/${safeFileName(c.name)}"
                val existed = shell.exec("[ -e ${Cmd.quote(dest)} ] && echo Y").output.contains("Y")
                val r = shell.exec("cat > ${Cmd.quote(dest)}", stdin = zip)
                if (r.ok && !existed) journal?.addFile(dest)
                zip.delete()
                if (r.ok) { ok++; log("Pilote ${c.name} (${c.origin}) → $dest", false) } else log("Pilote ${c.name} : copie refusée", true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                log("Pilote ${c.name} : ${e.message}", true)
            }
        }
        return ok
    }
}
