package app.odinsetup.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Client HTTP commun. Le cache disque d'OkHttp rejoue les requêtes conditionnelles (ETag) :
 * une réponse 304 de GitHub ne compte pas dans la limite de 60 requêtes/heure sans jeton.
 */
class Http(
    private val client: OkHttpClient,
    private val githubToken: () -> String? = { null },
) {
    data class Response(val code: Int, val body: String, val finalUrl: String)

    suspend fun get(url: String, headers: Map<String, String> = emptyMap(), useToken: Boolean = true): Response =
        withContext(Dispatchers.IO) {
            require(url.startsWith("https://")) { "HTTPS obligatoire : $url" }
            val rb = Request.Builder().url(url).header("User-Agent", USER_AGENT)
            headers.forEach { (k, v) -> rb.header(k, v) }
            // Le jeton ne part que vers l'API GitHub, jamais vers un autre hôte.
            if (url.startsWith("https://api.github.com/")) {
                rb.header("Accept", "application/vnd.github+json")
                if (useToken) githubToken()?.takeIf { it.isNotBlank() }?.let { rb.header("Authorization", "Bearer $it") }
            }
            client.newCall(rb.build()).execute().use { r ->
                Response(r.code, r.body?.string().orEmpty(), r.request.url.toString())
            }
        }

    /** Télécharge un fichier binaire (image) ; null si le code n'est pas 200 ou si le fichier dépasse [maxBytes]. */
    suspend fun getBytes(url: String, maxBytes: Long = 5_000_000): ByteArray? = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "HTTPS obligatoire : $url" }
        val rb = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        client.newCall(rb.build()).execute().use { r ->
            if (r.code != 200) return@use null
            val len = r.body?.contentLength() ?: -1L
            if (len > maxBytes) return@use null
            val bytes = r.body?.bytes() ?: return@use null
            if (bytes.size > maxBytes) null else bytes
        }
    }

    /**
     * Télécharge un gros fichier (vidéo) directement vers [dest], sans le garder en mémoire ni dans le cache.
     * Faux si le code n'est pas 200, si le fichier dépasse [maxBytes] ou si l'écriture échoue ([dest] est alors effacé).
     */
    suspend fun getToFile(url: String, dest: File, maxBytes: Long): Boolean = fetchToFile(url, dest, maxBytes) == 200

    /**
     * Télécharge un fichier et dit ce qui s'est passé : 200 = enregistré, autre code HTTP = refus du site,
     * -1 = fichier trop gros, -2 = fichier vide ou coupure, -3 = pas de réponse du site.
     */
    suspend fun fetchToFile(url: String, dest: File, maxBytes: Long): Int = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "HTTPS obligatoire : $url" }
        val rb = Request.Builder().url(url).header("User-Agent", USER_AGENT).cacheControl(CacheControl.Builder().noStore().build())
        try {
            client.newCall(rb.build()).execute().use { r ->
                val body = r.body
                if (r.code != 200 || body == null) return@use if (r.code == 200) -2 else r.code
                if (body.contentLength() > maxBytes) return@use -1
                var tooBig = false
                val ok = try {
                    dest.parentFile?.mkdirs()
                    var total = 0L
                    dest.outputStream().use { out ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(65536)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > maxBytes) { tooBig = true; throw java.io.IOException("fichier trop gros") }
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    total > 0
                } catch (e: Exception) { false }
                if (!ok) dest.delete()
                if (ok) 200 else if (tooBig) -1 else -2
            }
        } catch (e: java.io.IOException) { dest.delete(); -3 }
    }

    companion object {
        const val USER_AGENT = "OdinSetup/1.0"

        fun defaultClient(cacheDir: File): OkHttpClient = OkHttpClient.Builder()
            .cache(Cache(File(cacheDir, "http"), 20L * 1024 * 1024))
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false) // refuse une redirection https -> http
            .build()
    }
}
