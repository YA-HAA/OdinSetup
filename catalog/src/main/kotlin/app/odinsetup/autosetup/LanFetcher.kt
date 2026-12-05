package app.odinsetup.autosetup

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable data class LanFile(val p: String, val s: Long)
@Serializable data class LanManifest(val name: String = "", val files: List<LanFile> = emptyList())

/**
 * Récupère le dossier « Gaming » depuis le PC (script Servir_Gaming.pyw) sur le réseau local.
 * Sécurité : adresses privées uniquement, code exigé à chaque requête, chemins relatifs filtrés,
 * jamais d'écrasement, rien n'est envoyé hors du réseau local. L'appli ne contient aucun de ces fichiers.
 */
class LanFetcher(
    private val shell: PrivilegedShell,
    private val workDir: File,
    private val journal: SetupJournal? = null,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build(),
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val privateV4 = Regex("""^(10\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|172\.(1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3}|169\.254\.\d{1,3}\.\d{1,3})$""")

        /** « 192.168.1.23 » ou « 192.168.1.23:8765 » → http://hôte:port ; null si l'adresse n'est pas locale. */
        fun baseUrl(input: String): String? {
            val t = input.trim().removePrefix("http://").trimEnd('/')
            val host = t.substringBefore(':')
            val port = t.substringAfter(':', "8765").toIntOrNull() ?: return null
            if (!privateV4.matches(host) || port !in 1..65535) return null
            if (host.split('.').any { it.toInt() > 255 }) return null
            return "http://$host:$port"
        }

        /** Chemin relatif accepté : pas de « .. », pas de barre oblique initiale, pas d'antislash, pas de caractère de contrôle. */
        fun safeRelative(p: String): Boolean =
            p.isNotBlank() && !p.startsWith("/") && !p.contains('\\') && p.none { it.code < 32 } &&
                p.split('/').none { it.isEmpty() || it == ".." || it == "." }

        fun parseManifest(text: String): LanManifest = json.decodeFromString(LanManifest.serializer(), text)
    }

    private suspend fun remoteSize(path: String): Long =
        shell.exec("stat -c %s ${Cmd.quote(path)} 2>/dev/null").output.trim().toLongOrNull() ?: -1L

    /** @return nombre de fichiers copiés */
    suspend fun fetch(
        host: String, code: String, destRoot: String,
        onProgress: (Float, String) -> Unit,
        log: suspend (String, Boolean) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        val base = baseUrl(host) ?: run { log("Adresse refusée : « $host ». Entre l'adresse affichée par le script sur ton PC (ex. 192.168.1.23:8765).", true); return@withContext 0 }
        if (!Regex("""\d{6}""").matches(code.trim())) { log("Le code comporte 6 chiffres.", true); return@withContext 0 }
        if (!Cmd.validPath(destRoot)) { log("Dossier de destination invalide.", true); return@withContext 0 }
        val c = code.trim()

        onProgress(0f, "Connexion à $host")
        val manifest = try {
            client.newCall(Request.Builder().url("$base/manifest?code=$c").build()).execute().use { r ->
                when {
                    r.code == 403 -> { log("Code refusé : vérifie les 6 chiffres affichés sur le PC.", true); return@withContext 0 }
                    r.code == 429 -> { log("Trop d'essais : attends une minute.", true); return@withContext 0 }
                    !r.isSuccessful -> { log("Le PC a répondu ${r.code}.", true); return@withContext 0 }
                    else -> parseManifest(r.body?.string().orEmpty())
                }
            }
        } catch (e: Exception) {
            log("PC injoignable (${e.message}). Même Wi-Fi ? Script démarré ? Pare-feu Windows : autorise les réseaux privés.", true)
            return@withContext 0
        }

        val wanted = manifest.files.filter { safeRelative(it.p) && Cmd.validPath("$destRoot/${it.p}") }
        val skipped = manifest.files.size - wanted.size
        if (skipped > 0) log("$skipped fichier(s) ignoré(s) (nom ou chemin non sûr).", true)
        val todo = mutableListOf<LanFile>()
        for (f in wanted) if (remoteSize("$destRoot/${f.p}") != f.s) todo += f
        val already = wanted.size - todo.size
        if (already > 0) log("$already fichier(s) déjà en place, conservés.", false)
        val total = todo.sumOf { it.s }.coerceAtLeast(1L)
        var done = 0L
        var copied = 0
        workDir.mkdirs()
        val tmp = File(workDir, "lan.tmp")

        for ((i, f) in todo.withIndex()) {
            currentCoroutineContext().ensureActive()
            val dest = "$destRoot/${f.p}"
            val label = "${f.p} (${i + 1}/${todo.size})"
            onProgress(done / total.toFloat(), label)
            try {
                val url = base.toHttpUrl().newBuilder().addPathSegment("file").addQueryParameter("code", c).addQueryParameter("p", f.p).build()
                client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (!r.isSuccessful) { log("${f.p} : le PC a répondu ${r.code}", true); return@use }
                    val body = r.body ?: return@use
                    var got = 0L
                    tmp.outputStream().use { out ->
                        body.byteStream().use { inp ->
                            val buf = ByteArray(256 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = inp.read(buf); if (n < 0) break
                                out.write(buf, 0, n); got += n
                                if ((got / buf.size) % 4L == 0L) onProgress((done + got) / total.toFloat(), label)
                            }
                        }
                    }
                    if (got != f.s) { log("${f.p} : reçu $got octets au lieu de ${f.s}, ignoré", true); return@use }
                    val existed = remoteSize(dest) >= 0
                    shell.mkdirsJournaled(dest.substringBeforeLast('/'), journal)
                    val ok = shell.exec("cat > ${Cmd.quote(dest)}", stdin = tmp).ok && remoteSize(dest) == f.s
                    if (ok) { if (!existed) journal?.addFile(dest); copied++ } else log("${f.p} : écriture refusée", true)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                log("${f.p} : ${e.message}", true)
            } finally {
                tmp.delete()
            }
            done += f.s
        }
        onProgress(1f, "Terminé")
        log("$copied fichier(s) copié(s) dans $destRoot.", false)
        copied
    }
}
