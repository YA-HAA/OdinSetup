package app.odinsetup.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.catalog.ApkDownloader
import app.odinsetup.catalog.Asset
import app.odinsetup.catalog.Http
import app.odinsetup.catalog.InstallResult
import app.odinsetup.catalog.SessionInstaller
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
private const val SHIZUKU_RELEASES = "https://github.com/RikkaApps/Shizuku/releases/latest"

fun isShizukuInstalled(ctx: Context): Boolean =
    runCatching { @Suppress("DEPRECATION") ctx.packageManager.getPackageInfo(SHIZUKU_PKG, 0) }.isSuccess

/** Télécharge le dernier APK Shizuku publié sur GitHub (RikkaApps/Shizuku) et lance l'installation Android. */
class ShizukuInstaller(private val ctx: Context, private val http: Http, private val downloader: ApkDownloader) {
    suspend fun install(onProgress: (Float) -> Unit): String {
        val r = http.get("https://api.github.com/repos/RikkaApps/Shizuku/releases/latest")
        check(r.code == 200) { "GitHub a répondu HTTP ${r.code}" }
        val root = Json.parseToJsonElement(r.body).jsonObject
        val tag = root["tag_name"]?.jsonPrimitive?.content.orEmpty()
        val asset = (root["assets"] as? JsonArray).orEmpty().map { it.jsonObject }.firstOrNull {
            it["name"]?.jsonPrimitive?.content?.endsWith(".apk", true) == true
        } ?: error("aucun APK dans la release $tag")
        val name = asset["name"]!!.jsonPrimitive.content
        val url = asset["browser_download_url"]!!.jsonPrimitive.content
        val apk = downloader.download(Asset(name, url), "shizuku-$tag.apk", onProgress)
        val pkg = ApkDownloader.packageNameOf(ctx.packageManager, apk)
        if (pkg != SHIZUKU_PKG) { apk.delete(); error("APK refusé : paquet inattendu ($pkg)") }
        val res = SessionInstaller(ctx).install(apk)
        apk.delete()
        return when (res) {
            InstallResult.Success -> "Shizuku $tag installé."
            InstallResult.Cancelled -> "Installation annulée."
            is InstallResult.Failure -> "Échec : ${res.message}"
        }
    }
}

@Composable
private fun StepRow(n: Int, title: String, done: Boolean, active: Boolean, content: @Composable () -> Unit) {
    val color = when { done -> Color(0xFF43A047); active -> Color(0xFF6EA8FF); else -> Color(0xFF55555F) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF14161B)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (done) "✓" else "$n", color = color, style = MaterialTheme.typography.titleMedium)
            Text(title, color = if (done) Color(0xFFB0B0BA) else Color.White, style = MaterialTheme.typography.titleSmall)
        }
        if (active) content()
    }
}

/** Assistant Shizuku : état de chaque étape, et seulement l'action utile à l'étape en cours. */
@Composable
fun ShizukuSetupCard(vm: AppViewModel, ui: AppUi, compact: Boolean = false) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) vm.refreshShizuku() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val installed = ui.shizukuInstalled
    val running = ui.shizuku != ShizukuShell.State.NOT_RUNNING
    val ready = ui.shizuku == ShizukuShell.State.READY

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (ready) "Accès privilégié : prêt ✓" else "Accès privilégié (Shizuku) : ${listOf(installed, running, ready).count { it }}/3",
            style = MaterialTheme.typography.titleMedium, color = if (ready) Color(0xFF43A047) else Color(0xFFFFB74D),
        )
        if (!(ready && compact)) ShizukuSteps(vm, ui, installed, running, ready)
    }
}

@Composable
private fun ShizukuSteps(vm: AppViewModel, ui: AppUi, installed: Boolean, running: Boolean, ready: Boolean) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!ready) {
            Text(
                "Shizuku donne à Odin Setup les droits du débogage ADB, sans root : réglages système (120 Hz, Doze…), " +
                    "installation silencieuse des émulateurs, écriture des configs dans Android/data.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        StepRow(1, "Installer Shizuku", installed || running, !installed && !running) {
            Text("Application gratuite et open source (RikkaApps). Téléchargée depuis GitHub, Android te demandera de confirmer.", style = MaterialTheme.typography.bodySmall)
            ui.shizukuDownload?.let { p -> LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth()) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(vm::installShizuku, enabled = ui.shizukuDownload == null) { Text("Télécharger et installer") }
                OutlinedButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_RELEASES)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Page GitHub") }
            }
        }

        StepRow(2, "Démarrer Shizuku (débogage sans fil)", running, (installed || running) && !running) {
            Text(
                "À refaire après chaque redémarrage de l'appareil :\n" +
                    "a. Wi-Fi activé (pas besoin d'Internet).\n" +
                    "b. Options développeur → active « Débogage sans fil ». (Si les Options développeur sont cachées : Paramètres → À propos → touche 7 fois « Numéro de build ».)\n" +
                    "c. Ouvre Shizuku → « Associer » (première fois) : une notification apparaît. Dans Débogage sans fil → « Associer avec un code », puis tape le code à 6 chiffres dans la notification Shizuku.\n" +
                    "d. Dans Shizuku → « Démarrer ». Reviens ici : l'état se met à jour tout seul.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Options développeur") }
                OutlinedButton({ ctx.packageManager.getLaunchIntentForPackage(SHIZUKU_PKG)?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }) { Text("Ouvrir Shizuku") }
            }
        }

        StepRow(3, "Autoriser Odin Setup", ready, running && !ready) {
            Text("Shizuku va afficher « Autoriser Odin Setup ? » : choisis « Toujours autoriser ».", style = MaterialTheme.typography.bodySmall)
            Button(vm::requestShizukuPermission) { Text("Autoriser") }
        }

        if (!ready) OutlinedButton(vm::refreshShizuku) { Text("Revérifier") }
    }
}
