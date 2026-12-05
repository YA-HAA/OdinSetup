package app.odinsetup.autosetup

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/**
 * Restaure ta propre sauvegarde « Gaming » depuis une archive .zip que TU héberges (Nextcloud/WebDAV, serveur perso, lien direct…).
 * L'appli ne fournit ni n'indique aucun BIOS, clé ou firmware : elle récupère seulement le fichier que tu lui désignes.
 * Sécurité : https obligatoire (http seulement sur le réseau local), chemins de l'archive vérifiés avant l'envoi,
 * jamais d'écrasement de fichiers existants.
 */
class UrlRestorer(
    private val shell: PrivilegedShell,
    private val workDir: File,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build(),
) {
    companion object {
        private val privateHost = Regex("""^(10\.\d+\.\d+\.\d+|192\.168\.\d+\.\d+|172\.(1[6-9]|2\d|3[01])\.\d+\.\d+|[a-z0-9-]+\.local)$""", RegexOption.IGNORE_CASE)

        /** https partout ; http seulement vers une adresse locale. Renvoie l'adresse validée ou null. */
        fun checkUrl(input: String): String? {
            val u = input.trim().toHttpUrlOrNull() ?: return null
            if (u.isHttps) return u.toString()
            return if (privateHost.matches(u.host)) u.toString() else null
        }

        /** Entrée d'archive acceptable : relative, sans « .. », sans antislash. */
        fun safeEntry(name: String): Boolean {
            val n = name.trimEnd('/')
            return n.isNotEmpty() && !n.startsWith("/") && !n.contains('\\') && n.none { it.code < 32 } &&
                n.split('/').none { it.isEmpty() || it == ".." }
        }
    }

    suspend fun restore(
        url: String, user: String, password: String, destRoot: String,
        onProgress: (Float, String) -> Unit,
        log: suspend (String, Boolean) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        val safe = checkUrl(url) ?: run { log("Adresse refusée : https obligatoire (http seulement sur ton réseau local).", true); return@withContext false }
        if (!Cmd.validPath(destRoot)) { log("Dossier de destination invalide.", true); return@withContext false }
        workDir.mkdirs()
        val zip = File(workDir, "restore.zip")
        try {
            onProgress(0f, "Téléchargement de ta sauvegarde")
            val rb = Request.Builder().url(safe)
            if (user.isNotBlank()) rb.header("Authorization", Credentials.basic(user, password))
            client.newCall(rb.build()).execute().use { r ->
                if (r.code == 401 || r.code == 403) { log("Accès refusé (${r.code}) : identifiant ou mot de passe ?", true); return@withContext false }
                if (!r.isSuccessful) { log("Le serveur a répondu ${r.code}.", true); return@withContext false }
                val body = r.body ?: run { log("Réponse vide.", true); return@withContext false }
                val total = body.contentLength().coerceAtLeast(1L)
                var got = 0L
                zip.outputStream().use { out ->
                    body.byteStream().use { inp ->
                        val buf = ByteArray(256 * 1024)
                        var tick = 0
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); got += n
                            if (++tick % 8 == 0) onProgress((got / total.toFloat()).coerceAtMost(0.45f) , "Téléchargement : ${got / 1_048_576} Mo")
                        }
                    }
                }
            }
            val entries = try {
                ZipFile(zip).use { z -> z.entries().toList().map { it.name } }
            } catch (e: Exception) {
                log("Ce n'est pas une archive .zip valide (lien Drive/page web ? il faut un lien direct vers le fichier).", true); return@withContext false
            }
            val bad = entries.filter { !safeEntry(it) }
            if (bad.isNotEmpty()) { log("Archive refusée : ${bad.size} chemin(s) non sûr(s), par exemple « ${bad.first().take(60)} ».", true); return@withContext false }

            onProgress(0.5f, "Envoi vers le stockage")
            val tmp = "$destRoot/.restore_tmp"
            shell.exec("rm -rf ${Cmd.quote(tmp)}; mkdir -p ${Cmd.quote(tmp)} ${Cmd.quote(destRoot)}")
            if (!shell.exec("cat > ${Cmd.quote("$tmp/restore.zip")}", stdin = zip).ok) { log("Écriture refusée dans $destRoot.", true); return@withContext false }
            onProgress(0.75f, "Décompression")
            val u = shell.exec("unzip -o -q ${Cmd.quote("$tmp/restore.zip")} -d ${Cmd.quote("$tmp/x")} 2>&1")
            val extracted = shell.exec("find ${Cmd.quote("$tmp/x")} -type f 2>/dev/null | wc -l").output.trim().toIntOrNull() ?: 0
            if (extracted == 0) { log("Décompression impossible : ${u.output.trim().take(120)}", true); shell.exec("rm -rf ${Cmd.quote(tmp)}"); return@withContext false }
            onProgress(0.9f, "Rangement sans rien écraser")
            // « le contenu de l'archive est soit directement Gaming, soit un dossier Gaming à l'intérieur »
            val inner = shell.exec("[ -d ${Cmd.quote("$tmp/x/Gaming")} ] && echo Y").output.contains("Y")
            val src = if (inner) "$tmp/x/Gaming" else "$tmp/x"
            shell.exec("cp -rn ${Cmd.quote("$src/.")} ${Cmd.quote(destRoot)}/ 2>&1")
            shell.exec("rm -rf ${Cmd.quote(tmp)}")
            log("$extracted fichier(s) restauré(s) dans $destRoot (les fichiers déjà présents sont conservés).", false)
            onProgress(1f, "Terminé")
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Échec : ${e.message}", true); false
        } finally {
            zip.delete()
        }
    }
}
