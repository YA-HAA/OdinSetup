package app.odinsetup.autosetup

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import app.odinsetup.catalog.ApkDownloader
import app.odinsetup.catalog.Asset
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Télécharge les cœurs libretro (arm64) et les fichiers .info, puis les copie dans /storage/emulated/0/RetroArch/.
 *
 * ATTENTION — non vérifié sur Odin : Android interdit en général d'exécuter du code situé sur le stockage partagé
 * (noexec). RetroArch peut donc refuser de charger un .so depuis ce dossier. Le test se fait sur la console
 * (voir README). Le téléchargement et la copie fonctionnent dans tous les cas ; seul le chargement est incertain.
 */
class RetroArchCoreInstaller(
    private val shell: PrivilegedShell,
    private val downloader: ApkDownloader,
    private val workDir: File,
    private val journal: SetupJournal? = null,
) {
    companion object {
        const val BASE = "https://buildbot.libretro.com"
        const val INFO_URL = "$BASE/assets/frontend/info.zip"
        const val SHADERS_URL = "$BASE/assets/frontend/shaders_slang.zip"

        val cores = listOf(
            "snes9x", "nestopia", "mgba", "gambatte", "genesis_plus_gx", "fbneo",
            "mednafen_pce_fast", "mednafen_saturn", "mupen64plus_next_gles3", "picodrive", "swanstation",
        )

        fun coreUrl(core: String) = "$BASE/nightly/android/latest/arm64-v8a/${core}_libretro_android.so.zip"

        /** Protection « zip slip » : refuse les chemins absolus ou contenant « .. ». */
        fun safeEntryName(name: String): String? {
            val n = name.replace('\\', '/')
            if (n.startsWith("/") || n.split('/').any { it == ".." }) return null
            return n
        }

        /** Les cœurs sont livrés sous le nom `xxx_libretro_android.so` ; RetroArch attend `xxx_libretro_android.so` aussi. */
        fun targetName(entry: String) = entry.substringAfterLast('/')
    }

    private fun unzip(zip: File, outDir: File): List<Pair<String, File>> {
        outDir.deleteRecursively(); outDir.mkdirs()
        val canonicalRoot = outDir.canonicalPath + File.separator
        val out = mutableListOf<Pair<String, File>>()
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                if (e.isDirectory) continue
                val name = safeEntryName(e.name) ?: continue
                val f = File(outDir, name)
                if (!f.canonicalPath.startsWith(canonicalRoot)) continue
                f.parentFile?.mkdirs()
                f.outputStream().use { zin.copyTo(it) }
                out += name to f
            }
        }
        return out
    }

    private suspend fun push(local: File, remotePath: String): Boolean {
        if (!Cmd.validPath(remotePath)) return false
        shell.mkdirsJournaled(remotePath.substringBeforeLast('/'), journal)
        val existed = shell.exec("[ -e ${Cmd.quote(remotePath)} ] && echo Y").output.contains("Y")
        val ok = shell.exec("cat > ${Cmd.quote(remotePath)}", stdin = local).ok
        if (ok && !existed) journal?.addFile(remotePath)
        return ok
    }

    /** @return nombre de cœurs copiés. Les échecs (404, etc.) sont journalisés sans arrêter les autres. */
    suspend fun installCores(
        root: String,
        log: suspend (String, Boolean) -> Unit,
        progress: (Int, Int, String, Float?) -> Unit = { _, _, _, _ -> },
    ): Int {
        var ok = 0
        for ((i, core) in cores.withIndex()) {
            try {
                progress(i, cores.size, core, 0f)
                val zip = downloader.download(Asset("$core.zip", coreUrl(core)), "core-$core.zip") { f -> progress(i, cores.size, core, f) }
                val files = unzip(zip, File(workDir, "core-$core"))
                val so = files.firstOrNull { it.first.endsWith(".so") }
                if (so == null) { log("Cœur $core : aucun .so dans l'archive", true); continue }
                if (push(so.second, "$root/cores/${targetName(so.first)}")) { ok++; log("Cœur $core copié", false) }
                else log("Cœur $core : copie refusée", true)
                zip.delete()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                log("Cœur $core : ${e.message}", true)
            }
        }
        return ok
    }

    /** info.zip : essaie `unzip` sur la console (rapide), sinon copie fichier par fichier. */
    suspend fun installInfo(root: String, log: suspend (String, Boolean) -> Unit): Boolean = installZipTree(INFO_URL, "info.zip", "$root/info", log, allowSlowFallback = true)

    /** Shaders slang : trop de fichiers pour une copie un par un ; uniquement via `unzip` sur la console. */
    suspend fun installShaders(root: String, log: suspend (String, Boolean) -> Unit): Boolean = installZipTree(SHADERS_URL, "shaders_slang.zip", "$root/shaders", log, allowSlowFallback = false)

    private suspend fun installZipTree(
        url: String, name: String, destDir: String, log: suspend (String, Boolean) -> Unit, allowSlowFallback: Boolean,
    ): Boolean {
        try {
            val zip = downloader.download(Asset(name, url), name) { }
            val remoteZip = "${destDir.substringBeforeLast('/')}/$name"
            if (!push(zip, remoteZip)) { log("$name : copie refusée", true); return false }
            if (!shell.exec("[ -d ${Cmd.quote(destDir)} ] && echo Y").output.contains("Y")) journal?.addTree(destDir)
            shell.exec("mkdir -p ${Cmd.quote(destDir)}")
            val r = shell.exec("unzip -o ${Cmd.quote(remoteZip)} -d ${Cmd.quote(destDir)}")
            if (r.ok) { shell.exec("rm ${Cmd.quote(remoteZip)}"); log("$name décompressé dans $destDir", false); return true }
            if (!allowSlowFallback) { log("$name : `unzip` indisponible sur la console, shaders non installés", true); return false }
            val files = unzip(zip, File(workDir, "tree-$name"))
            var okCount = 0
            for ((rel, f) in files) if (push(f, "$destDir/$rel")) okCount++
            log("$name : $okCount/${files.size} fichiers copiés", okCount != files.size)
            shell.exec("rm ${Cmd.quote(remoteZip)}")
            return okCount > 0
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            log("$name : ${e.message}", true)
            return false
        }
    }
}
