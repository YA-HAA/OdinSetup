package app.odinsetup.catalog

import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

class ApkDownloader(private val client: OkHttpClient, cacheDir: File) {

    private val dir = File(cacheDir, "apks").apply { mkdirs() }

    /** Télécharge vers cacheDir/apks avec progression 0..1 ; vérifie le SHA-256 quand la forge le fournit. */
    suspend fun download(asset: Asset, fileName: String, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            require(asset.url.startsWith("https://")) { "HTTPS obligatoire : ${asset.url}" }
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val out = File(dir, safeName)
            val part = File(dir, "$safeName.part")
            val req = Request.Builder().url(asset.url).header("User-Agent", Http.USER_AGENT).build()
            client.newCall(req).execute().use { r ->
                check(r.isSuccessful) { "Téléchargement refusé (HTTP ${r.code})" }
                val body = checkNotNull(r.body) { "Réponse vide" }
                val total = body.contentLength().takeIf { it > 0 } ?: asset.size
                val md = MessageDigest.getInstance("SHA-256")
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            md.update(buf, 0, n)
                            done += n
                            if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
                asset.sha256?.let { expected ->
                    val got = md.digest().joinToString("") { "%02x".format(it) }
                    if (!got.equals(expected, ignoreCase = true)) {
                        part.delete()
                        error("Somme SHA-256 invalide : fichier corrompu ou modifié.")
                    }
                }
            }
            out.delete()
            check(part.renameTo(out)) { "Impossible de finaliser le fichier téléchargé." }
            out
        }

    /**
     * Télécharge l'APK de [rel] ; si son paquet n'est pas accepté, essaie les autres APK de la release.
     * @return le fichier et son paquet, ou (null, dernier paquet vu) si aucun ne convient.
     */
    suspend fun downloadMatching(
        rel: ResolvedRelease,
        fileName: String,
        packageOf: (File) -> String?,
        accepts: (String?) -> Boolean,
        onProgress: (Float) -> Unit,
    ): Pair<File?, String?> {
        var last: String? = null
        for (asset in listOf(rel.asset) + rel.alternatives) {
            val apk = download(asset, fileName, onProgress)
            val pkg = packageOf(apk)
            if (accepts(pkg)) return apk to pkg
            last = pkg
            apk.delete()
        }
        return null to last
    }

    fun clearCache() = dir.listFiles()?.forEach { it.delete() }

    companion object {
        /** Lit le nom de paquet de l'APK : on refuse d'installer un fichier qui n'est pas celui attendu. */
        @Suppress("DEPRECATION")
        fun packageNameOf(pm: PackageManager, apk: File): String? =
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(0))?.packageName
            } else {
                pm.getPackageArchiveInfo(apk.path, 0)?.packageName
            }
    }
}
