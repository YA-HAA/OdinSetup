package app.odinsetup.autosetup

import android.content.pm.PackageManager
import app.odinsetup.booster.Booster
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.DebloatCatalog
import app.odinsetup.booster.PrivilegedShell
import app.odinsetup.catalog.ApkDownloader
import app.odinsetup.catalog.CatalogEntry
import app.odinsetup.catalog.ConsoleGroup
import app.odinsetup.catalog.ConsoleMap
import app.odinsetup.catalog.InstallResult
import app.odinsetup.catalog.ReleaseResolver
import app.odinsetup.catalog.UpdateState
import app.odinsetup.catalog.Versions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import java.io.File

/** Installe un APK : confirmation Android (SessionInstaller) ou silencieux (Shizuku). */
interface ApkInstaller {
    suspend fun install(apk: File): InstallResult
}

/** Installation silencieuse : l'APK est envoyé au shell Shizuku en flux (le shell ne peut pas lire le cache de l'appli). */
class ShizukuApkInstaller(private val shell: PrivilegedShell) : ApkInstaller {
    override suspend fun install(apk: File): InstallResult {
        val r = shell.exec("pm install -r -S ${apk.length()}", stdin = apk)
        return if (r.ok && r.output.contains("Success")) InstallResult.Success
        else InstallResult.Failure(r.output.trim().ifEmpty { "pm install a échoué (code ${r.exitCode})" })
    }
}

/**
 * Essaie d'abord l'installation silencieuse (Shizuku). Si le système la bloque (Xiaomi/HyperOS :
 * INSTALL_FAILED_USER_RESTRICTED), bascule sur l'installation Android classique avec confirmation.
 */
class FallbackApkInstaller(
    private val primary: ApkInstaller,
    private val fallback: ApkInstaller,
    private val onFallback: suspend (String) -> Unit,
) : ApkInstaller {
    private var useFallback = false
    override suspend fun install(apk: File): InstallResult {
        if (!useFallback) {
            val r = primary.install(apk)
            if (r !is InstallResult.Failure || !isUserRestricted(r.message)) return r
            useFallback = true
            onFallback(
                "Installation silencieuse bloquée par le système (INSTALL_FAILED_USER_RESTRICTED). " +
                    "Sur Xiaomi / POCO / Redmi : Options développeur → active « Installer via USB » et « Débogage USB (paramètres de sécurité) ». " +
                    "En attendant, Android va te demander de confirmer chaque installation.",
            )
        }
        return fallback.install(apk)
    }

    companion object {
        fun isUserRestricted(msg: String) = msg.contains("INSTALL_FAILED_USER_RESTRICTED", ignoreCase = true)
    }
}

sealed interface SetupEvent {
    data class StepStarted(val index: Int, val total: Int, val title: String) : SetupEvent
    data class Log(val text: String, val error: Boolean = false) : SetupEvent
    /** 0..1 pour l'ensemble de l'auto-setup. */
    data class Progress(val fraction: Float) : SetupEvent
    data class Finished(val okSteps: Int, val failedSteps: Int) : SetupEvent
}

data class SetupOptions(
    val dryRun: Boolean = false,
    /** Écrit aussi les clés de config non recoupées (choix de l'utilisateur : activé par défaut). */
    val applyUnverifiedKeys: Boolean = true,
    val installPackages: List<String> = ConsoleMap.odinPortalPreset,
    val choices: SetupChoices = SetupChoices(),
    val allowDebloat: Boolean = false,
    val refreshHz: Float = 120f,
    val installRetroArchCores: Boolean = true,
    /** Expérimental : écrit libretro_directory vers le dossier partagé. Peut empêcher RetroArch de trouver ses cœurs. */
    val retroArchSharedCoresDir: Boolean = false,
    val useTurnip: Boolean = true,
    val turnipRepo: String = TurnipFetcher.DEFAULT_REPO,
    val turnipNameRegex: String = ".*",
    val boost: app.odinsetup.booster.BoostOptions = app.odinsetup.booster.BoostOptions(),
    /** Dossiers choisis pour les ROMs et les BIOS (interne ou carte microSD). */
    val romsRoot: String = ConfigProfiles.ROMS,
    val biosRoot: String = ConfigProfiles.BIOS,
    /** Sous-dossiers déjà présents dans romsRoot, par console (ex. « nds » → « Nds »). */
    val folderNames: Map<String, String> = emptyMap(),
)

class FullAutoSetupManager(
    private val shell: PrivilegedShell,
    private val booster: Booster,
    private val catalog: List<CatalogEntry>,
    private val resolver: ReleaseResolver,
    private val downloader: ApkDownloader,
    private val installer: ApkInstaller,
    private val pm: PackageManager,
    private val injector: ConfigInjector,
    private val coreInstaller: RetroArchCoreInstaller,
    private val turnip: TurnipFetcher,
    private val packageNameOf: (File) -> String?,
    private val journal: SetupJournal? = null,
) {
    private fun installedVersion(entry: CatalogEntry): String? = entry.packageCandidates.firstNotNullOfOrNull { p ->
        runCatching { @Suppress("DEPRECATION") pm.getPackageInfo(p, 0).versionName }.getOrNull()
    }

    fun isInstalled(pkg: String): Boolean = runCatching { @Suppress("DEPRECATION") pm.getPackageInfo(pkg, 0) }.isSuccess

    private suspend fun FlowCollector<SetupEvent>.log(text: String, error: Boolean = false) = emit(SetupEvent.Log(text, error))

    /** @return true si l'app est à jour ou installée à la fin. */
    private suspend fun FlowCollector<SetupEvent>.installEntry(entry: CatalogEntry, o: SetupOptions): Boolean {
        try {
            val rel = resolver.resolve(entry)
            val local = installedVersion(entry)
            if (local != null && Versions.state(local, rel.version) == UpdateState.UP_TO_DATE) {
                log("${entry.name} : déjà à jour ($local)"); return true
            }
            if (o.dryRun) { log("(test) ${entry.name} : installerait ${rel.version}"); return true }
            log("${entry.name} : téléchargement ${rel.version}…")
            val apk = downloader.download(rel.asset, "${entry.id}-${rel.version}.apk") { }
            val pkg = packageNameOf(apk)
            if (pkg == null || pkg !in entry.packageCandidates) {
                apk.delete(); log("${entry.name} : APK refusé (paquet inattendu : $pkg)", true); return false
            }
            val result = installer.install(apk)
            apk.delete()
            return when (result) {
                InstallResult.Success -> {
                    if (local == null) journal?.addPackage(pkg)
                    log("${entry.name} : installé"); true
                }
                InstallResult.Cancelled -> { log("${entry.name} : annulé", true); false }
                is InstallResult.Failure -> { log("${entry.name} : ${result.message}", true); false }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("${entry.name} : ${e.message}", true)
            return false
        }
    }

    fun run(o: SetupOptions): Flow<SetupEvent> = flow {
        val total = 4
        var ok = 0
        var failed = 0
        val collector = this

        suspend fun step(i: Int, title: String, body: suspend FlowCollector<SetupEvent>.() -> Boolean) {
            emit(SetupEvent.StepStarted(i, total, title))
            val good = try {
                collector.body()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emit(SetupEvent.Log("Erreur : ${e.message}", true)); false
            }
            if (good) ok++ else failed++
            emit(SetupEvent.Progress(i / total.toFloat()))
        }

        // 1 — Système
        step(1, "Réglages système (Booster)") {
            if (o.dryRun) { log("(test) aucun réglage système modifié"); return@step true }
            val pkgs = catalog.filter { it.group != ConsoleGroup.TOOLS }
                .flatMap { it.packageCandidates }.filter { isInstalled(it) }.filter { Cmd.validPackage(it) }
            val res = booster.applyBoost(pkgs, o.boost).toMutableList()
            if (o.allowDebloat) {
                for (item in DebloatCatalog.items) if (isInstalled(item.pkg)) res += booster.disable(item.pkg)
            } else {
                log("Debloat désactivé (allow_debloat = false) : aucun paquet gelé.")
            }
            res.forEach { log((if (it.ok) "OK  " else "ÉCHEC  ") + it.label + (if (it.detail.isNotBlank() && !it.ok) " : ${it.detail}" else ""), !it.ok) }
            res.none { !it.ok }
        }

        // 2 — Émulateurs + cœurs RetroArch
        step(2, "Émulateurs et cœurs RetroArch") {
            var all = true
            for (id in o.installPackages) {
                val entry = catalog.firstOrNull { it.id == id && it.installable }
                if (entry == null) { log("$id : absent du catalogue", true); all = false; continue }
                if (!installEntry(entry, o)) all = false
            }
            val raInstalled = isInstalled("com.retroarch.aarch64") || isInstalled("com.retroarch")
            if (o.installRetroArchCores) {
                when {
                    o.dryRun -> log("(test) téléchargerait ${RetroArchCoreInstaller.cores.size} cœurs + info.zip")
                    !raInstalled -> { log("RetroArch non installé : cœurs ignorés", true); all = false }
                    else -> {
                        val root = ConfigProfiles.RETROARCH_DIR
                        val n = coreInstaller.installCores(root) { t, e -> log(t, e) }
                        coreInstaller.installInfo(root) { t, e -> log(t, e) }
                        if (o.choices.shader != ShaderChoice.NONE) coreInstaller.installShaders(root) { t, e -> log(t, e) }
                        log("$n/${RetroArchCoreInstaller.cores.size} cœurs copiés dans $root/cores")
                        if (n == 0) all = false
                    }
                }
            }
            all
        }

        // 3 — Pilotes Turnip
        step(3, "Pilotes GPU Turnip") {
            if (!o.useTurnip) { log("Profil sans Turnip : pilote Vulkan du système conservé."); return@step true }
            val rx = runCatching { Regex(o.turnipNameRegex) }.getOrElse { Regex(".*") }
            val found = turnip.discover(o.turnipRepo, rx, limit = 5)
            if (found.isEmpty()) {
                log("Aucun .zip de pilote trouvé dans ${o.turnipRepo} (releases ni racine du dépôt). Renseigne un autre dépôt ou un filtre dans Réglages.", true)
                return@step false
            }
            found.forEachIndexed { i, c -> log((if (i == 0) "Recommandé : " else "Alternative : ") + c.name) }
            if (o.dryRun) { log("(test) téléchargerait ${found.size} pilote(s) vers ${TurnipFetcher.DEST_DIR}"); return@step true }
            val n = turnip.downloadAll(found) { t, e -> log(t, e) }
            log("Les pilotes sont à importer depuis les réglages GPU de l'émulateur (Dolphin, Eden, Vita3K…).")
            n > 0
        }

        // 4 — Configurations
        step(4, "Configurations (sauvegarde .bak)") {
            val profile = ProfileBuilder.build(o.choices, romsRoot = o.romsRoot, biosRoot = o.biosRoot, folderNames = o.folderNames) + if (o.retroArchSharedCoresDir) listOf(ConfigProfiles.retroArchPublicCores) else emptyList()
            val lines = injector.applyProfile(
                profile, { isInstalled(it) }, o.applyUnverifiedKeys, o.dryRun,
                launchOnce = { pkg ->
                    if (Cmd.validPackage(pkg)) {
                        shell.exec("monkey -p $pkg -c android.intent.category.LAUNCHER 1")
                        delay(4000)
                        shell.exec("am force-stop $pkg")
                    }
                },
            )
            lines.forEach { log("${it.target} : ${it.message}", !it.ok) }
            lines.all { it.ok }
        }

        emit(SetupEvent.Finished(ok, failed))
    }
}
