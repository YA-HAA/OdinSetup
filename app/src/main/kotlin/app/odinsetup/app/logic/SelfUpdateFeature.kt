package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.autosetup.DiagnosticUploader
import app.odinsetup.catalog.ApkDownloader
import app.odinsetup.catalog.Asset
import app.odinsetup.util.attempt
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Mise à jour d'Odin Setup lui-même. */
class SelfUpdateFeature(vm: AppViewModel) : Feature(vm) {
    /** Met à jour Odin Setup lui-même depuis la dernière release du dépôt (public : aucun jeton), installée par Shizuku. */
    fun selfUpdate() {
        if (state.value.selfUpdateRunning || job?.isActive == true || !requireReady()) return
        state.update { it.copy(selfUpdateRunning = true, selfUpdateProgress = null, selfUpdateMsg = "Recherche de la dernière version…") }
        job = scope.launch {
            try {
                val msg = attempt { fetchAndInstall() }.getOrElse { "Mise à jour impossible : ${it.message}" }
                state.update { it.copy(selfUpdateMsg = msg) }
            } finally {
                // Arrêtée en route : l'écran ne doit pas rester sur « Téléchargement… ».
                state.update { it.copy(selfUpdateRunning = false, selfUpdateProgress = null, selfUpdateMsg = it.selfUpdateMsg?.takeUnless { m -> m.endsWith("…") } ?: "Mise à jour arrêtée.") }
            }
        }
    }

    private suspend fun fetchAndInstall(): String = withContext(Dispatchers.IO) {
        val ctx = context
        val r = http.get("https://api.github.com/repos/${DiagnosticUploader.REPO}/releases/latest", useToken = false)
        if (r.code == 403 || r.code == 429) return@withContext "GitHub limite les demandes pour l'instant : réessaie dans une heure."
        if (r.code != 200) return@withContext "GitHub a répondu ${r.code} : réessaie plus tard."
        val o = Json.parseToJsonElement(r.body) as JsonObject
        val tag = (o["tag_name"] as? JsonPrimitive)?.content.orEmpty()
        val latest = tag.removePrefix("build-").toLongOrNull() ?: return@withContext "Release inattendue : $tag"
        val mine = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
        val notes = (o["body"] as? JsonPrimitive)?.content.orEmpty().trim().take(1500)
        if (latest <= mine) return@withContext "Déjà à jour (0.1.$mine).\n$notes"
        val url = (o["assets"] as? JsonArray)?.map { it as JsonObject }
            ?.firstOrNull { (it["name"] as? JsonPrimitive)?.content?.endsWith(".apk") == true }
            ?.let { (it["browser_download_url"] as? JsonPrimitive)?.content }
            ?: return@withContext "Aucun APK dans la release $tag."
        val apk = downloader.download(Asset("OdinSetup.apk", url), "self-update.apk") { p ->
            state.update { it.copy(selfUpdateProgress = p, selfUpdateMsg = "Téléchargement de 0.1.$latest…") }
        }
        if (ApkDownloader.packageNameOf(ctx.packageManager, apk) != ctx.packageName) { apk.delete(); return@withContext "Fichier refusé : ce n'est pas Odin Setup." }
        val tmp = "/data/local/tmp/odinsetup-update.apk"
        if (!shizuku.exec("cat > $tmp", stdin = apk).ok) return@withContext "Copie refusée par le système."
        apk.delete()
        state.update { it.copy(selfUpdateMsg = "Installation de 0.1.$latest : l'appli va se fermer et se rouvrir seule.", selfUpdateProgress = null) }
        // Script détaché dans son propre groupe (setsid) : l'installation tue notre processus, la suite doit survivre.
        // Il note ce qui se passe (lu par le diagnostic) et relance l'appli plusieurs fois, par deux moyens.
        val pkg = ctx.packageName
        val log = "/data/local/tmp/odinsetup-update.log"
        val script = "/data/local/tmp/odinsetup-update.sh"
        val body = """
            exec >$log 2>&1
            date; echo "installation"
            sleep 1
            pm install -r $tmp; echo "pm install -> $?"
            rm -f $tmp
            comp=${'$'}(cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $pkg | tail -n 1)
            case "${'$'}comp" in */*) ;; *) comp="$pkg/$pkg.app.MainActivity" ;; esac
            echo "activité : ${'$'}comp"
            for i in 1 2 3 4 5 6; do
              sleep 2
              am start -n "${'$'}comp"; echo "am start -> ${'$'}?"
              sleep 3
              if dumpsys activity activities | grep -E "ResumedActivity|topResumedActivity" | grep -q "$pkg"; then echo "relancée (essai ${'$'}i)"; exit 0; fi
              monkey -p $pkg -c android.intent.category.LAUNCHER 1; echo "monkey -> ${'$'}?"
            done
            echo "relance impossible"
        """.trimIndent()
        shizuku.exec("cat > $script", stdin = body.toByteArray().let { b -> File(ctx.cacheDir, "upd.sh").also { it.writeBytes(b) } })
        File(ctx.cacheDir, "upd.sh").delete()
        shizuku.exec("chmod 755 $script; setsid nohup sh $script >/dev/null 2>&1 &")
        "Installation de 0.1.$latest lancée : l'appli va se fermer et se rouvrir seule. Si rien ne se passe, active « Installer via USB » dans les options développeur.\n$notes"
    }
}
