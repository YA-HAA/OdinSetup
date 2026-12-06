package app.odinsetup.autosetup

import android.content.pm.PackageManager
import app.odinsetup.booster.Booster
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.DebloatCatalog
import app.odinsetup.booster.PrivilegedShell
import app.odinsetup.catalog.ApkDownloader
import app.odinsetup.catalog.CatalogEntry
import app.odinsetup.catalog.acceptsPackage
import app.odinsetup.catalog.ConsoleGroup
import app.odinsetup.catalog.ConsoleMap
import app.odinsetup.catalog.InstallResult
import app.odinsetup.catalog.InstalledTags
import app.odinsetup.catalog.ReleaseResolver
import app.odinsetup.catalog.UpdateState
import app.odinsetup.catalog.Versions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withPermit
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
    /**
     * Appelée quand le système bloque l'installation silencieuse. Renvoie true pour réessayer en silencieux
     * (l'utilisateur vient d'activer les options développeur), false pour passer aux confirmations Android.
     */
    private val onRestricted: suspend (String) -> Boolean,
    /** Appelée avant chaque installation avec confirmation (n-ième, nom du fichier). */
    private val onManual: suspend (File) -> Unit = {},
) : ApkInstaller {
    private var useFallback = false
    override suspend fun install(apk: File): InstallResult {
        while (!useFallback) {
            val r = primary.install(apk)
            if (r !is InstallResult.Failure || !isUserRestricted(r.message)) return r
            val retry = onRestricted(
                "Installation silencieuse bloquée par le système (INSTALL_FAILED_USER_RESTRICTED). " +
                    "Sur Xiaomi / POCO / Redmi : Options développeur → active « Installer via USB » et « Débogage USB (paramètres de sécurité) ».",
            )
            if (!retry) useFallback = true
        }
        onManual(apk)
        return fallback.install(apk)
    }

    companion object {
        fun isUserRestricted(msg: String) = msg.contains("INSTALL_FAILED_USER_RESTRICTED", ignoreCase = true)
    }
}

data class SetupProgress(val overall: Float, val item: String?, val itemFraction: Float?)

sealed interface SetupEvent {
    data class StepStarted(val index: Int, val total: Int, val title: String) : SetupEvent
    data class Log(val text: String, val error: Boolean = false) : SetupEvent
    /** 0..1 pour l'ensemble de l'auto-setup. */
    data class Progress(val fraction: Float) : SetupEvent
    data class StepDone(val index: Int, val ok: Boolean) : SetupEvent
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
    /** Génération du GPU (740, 750, 830…), pour choisir le bon pilote. null = inconnue. */
    val adreno: Int? = null,
    /** Coupe temporairement la vérification Play Protect des installations par Shizuku (remise à la fin de l'étape). */
    val quietInstall: Boolean = true,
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
    /** Progression fine (téléchargements) : appelée souvent, hors du flux d'événements. */
    private val onProgress: (SetupProgress) -> Unit = {},
) {
    companion object {
        /** Poids de chaque étape dans le pourcentage global. */
        val WEIGHTS = floatArrayOf(0.03f, 0.42f, 0.15f, 0.15f, 0.10f, 0.15f)
        val TITLES = listOf(
            "Réglages système", "Téléchargement des émulateurs", "Installation des émulateurs",
            "Cœurs RetroArch", "Pilotes GPU Turnip", "Configurations",
        )

        fun overall(step: Int, within: Float): Float {
            var base = 0f
            for (i in 0 until step - 1) base += WEIGHTS[i]
            return (base + WEIGHTS[step - 1] * within.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        }
    }

    private fun report(step: Int, within: Float, item: String?, itemFraction: Float?) =
        onProgress(SetupProgress(overall(step, within), item, itemFraction))
    private fun installedVersion(entry: CatalogEntry): String? = entry.packageCandidates.firstNotNullOfOrNull { p ->
        runCatching { @Suppress("DEPRECATION") pm.getPackageInfo(p, 0).versionName }.getOrNull()
    }

    fun isInstalled(pkg: String): Boolean = runCatching { @Suppress("DEPRECATION") pm.getPackageInfo(pkg, 0) }.isSuccess

    private suspend fun FlowCollector<SetupEvent>.log(text: String, error: Boolean = false) = emit(SetupEvent.Log(text, error))

    private suspend fun closeApp(pkg: String) {
        if (Cmd.validPackage(pkg)) shell.exec("am force-stop $pkg")
    }

    /** Retire aussi les cartes de la liste des applis récentes (force-stop seul les laisse). Au mieux : la commande varie selon la version d'Android. */
    private suspend fun clearRecents(pkgs: List<String>) {
        val dump = shell.exec("dumpsys activity recents 2>/dev/null").output
        val ids = Regex("""Task\{[^}]*#(\d+)[^}]*\}""").findAll(dump)
            .filter { m -> pkgs.any { m.value.contains(it) } }
            .map { it.groupValues[1] }.distinct().toList()
        for (id in ids) shell.exec("cmd activity task remove $id 2>/dev/null || am task remove $id 2>/dev/null")
    }

    private data class Pending(val entry: CatalogEntry, val apk: File, val pkg: String, val wasInstalled: Boolean, val version: String)

    fun run(o: SetupOptions): Flow<SetupEvent> = flow {
        val total = TITLES.size
        var ok = 0
        var failed = 0
        val collector = this

        suspend fun step(i: Int, body: suspend FlowCollector<SetupEvent>.() -> Boolean) {
            emit(SetupEvent.StepStarted(i, total, TITLES[i - 1]))
            report(i, 0f, null, null)
            val t0 = System.nanoTime()
            val good = try {
                collector.body()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emit(SetupEvent.Log("Erreur : ${e.message}", true)); false
            }
            val secs = (System.nanoTime() - t0) / 1_000_000_000
            emit(SetupEvent.Log("⏱ ${TITLES[i - 1]} : ${secs / 60} min ${secs % 60} s", false))
            if (good) ok++ else failed++
            emit(SetupEvent.StepDone(i, good))
            report(i, 1f, null, null)
            emit(SetupEvent.Progress(overall(i, 1f)))
        }

        // 1 — Système
        step(1) {
            if (o.dryRun) { log("(test) aucun réglage système modifié"); return@step true }
            val pkgs = catalog.filter { it.group != ConsoleGroup.TOOLS }
                .flatMap { it.packageCandidates }.filter { isInstalled(it) }.filter { Cmd.validPackage(it) }
            val res = booster.applyBoost(pkgs, o.boost).toMutableList()
            if (o.allowDebloat) {
                for (item in DebloatCatalog.items) if (isInstalled(item.pkg)) res += booster.disable(item.pkg)
            }
            res.forEach { log((if (it.ok) "OK  " else "ÉCHEC  ") + it.label + (if (it.detail.isNotBlank() && !it.ok) " : ${it.detail}" else ""), !it.ok) }
            res.none { !it.ok }
        }

        // 2 — Tout télécharger d'abord (les installations s'enchaînent ensuite sans attente)
        val pending = mutableListOf<Pending>()
        step(2) {
            val ids = o.installPackages
            class Res(val logs: List<Pair<String, Boolean>>, val pending: Pending?, val ok: Boolean)
            val progress = java.util.concurrent.atomic.AtomicIntegerArray(ids.size) // millièmes
            val results = kotlinx.coroutines.coroutineScope {
                val gate = kotlinx.coroutines.sync.Semaphore(3) // 3 téléchargements à la fois
                val jobs = ids.mapIndexed { idx, id ->
                    async(kotlinx.coroutines.Dispatchers.IO) {
                        gate.withPermit {
                            val entry = catalog.firstOrNull { it.id == id && it.installable }
                                ?: return@withPermit Res(listOf("$id : absent du catalogue" to true), null, false)
                            try {
                                val rel = resolver.resolve(entry)
                                val local = installedVersion(entry)
                                if (local != null && InstalledTags.state(entry.id, local, rel.version) == UpdateState.UP_TO_DATE) {
                                    progress.set(idx, 1000)
                                    return@withPermit Res(listOf("${entry.name} : déjà à jour ($local)" to false), null, true)
                                }
                                if (o.dryRun) {
                                    progress.set(idx, 1000)
                                    return@withPermit Res(listOf("(test) ${entry.name} : téléchargerait ${rel.version}" to false), null, true)
                                }
                                val t0 = System.nanoTime()
                                val (apk, pkg) = downloader.downloadMatching(
                                    rel, "${entry.id}-${rel.version}.apk",
                                    { f -> packageNameOf(f) }, { p -> p != null && entry.acceptsPackage(p, catalog) },
                                ) { f -> progress.set(idx, (f * 1000).toInt()) }
                                val secs = (System.nanoTime() - t0) / 1_000_000_000
                                progress.set(idx, 1000)
                                if (apk == null || pkg == null) {
                                    return@withPermit Res(listOf("${entry.name} : APK refusé (paquet inattendu : $pkg)" to true), null, false)
                                }
                                Res(listOf("${entry.name} ${rel.version} : téléchargé en ${secs} s" to false), Pending(entry, apk, pkg, local != null, rel.version), true)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                progress.set(idx, 1000)
                                Res(listOf("${entry.name} : ${e.message}" to true), null, false)
                            }
                        }
                    }
                }
                while (jobs.any { it.isActive }) {
                    val done = (0 until ids.size).sumOf { progress.get(it) } / (1000f * ids.size.coerceAtLeast(1))
                    report(2, done, "Téléchargement (3 à la fois) : ${jobs.count { !it.isActive }}/${ids.size}", done)
                    delay(300)
                }
                jobs.map { it.await() }
            }
            var all = true
            for (r in results) {
                r.logs.forEach { (t, e) -> log(t, e) }
                r.pending?.let { pending += it }
                if (!r.ok) all = false
            }
            if (!o.dryRun) log("${pending.size} appli(s) prête(s) à installer.")
            all
        }

        // 3 — Installation
        step(3) {
            var all = true
            val key = "verifier_verify_adb_installs"
            var origVerify: String? = null
            val quiet = o.quietInstall && !o.dryRun && pending.isNotEmpty()
            if (quiet) {
                val r = shell.exec("settings get global $key")
                origVerify = r.output.trim().takeIf { r.ok && it.isNotEmpty() && it != "null" }
                val set = shell.exec("settings put global $key 0")
                log(if (set.ok) "Vérification Play Protect coupée pendant l'installation (remise après)." else "Vérification Play Protect : réglage refusé, des avertissements peuvent apparaître.")
            }
            try {
                pending.forEachIndexed { idx, p ->
                    report(3, idx / pending.size.toFloat(), "Installation de ${p.entry.name} (${idx + 1}/${pending.size})", null)
                    val result = installer.install(p.apk)
                    p.apk.delete()
                    when (result) {
                        InstallResult.Success -> {
                            if (!p.wasInstalled) journal?.addPackage(p.pkg)
                            InstalledTags.mark(p.entry.id, installedVersion(p.entry), p.version)
                            log("${p.entry.name} ${p.version} : installé")
                            closeApp(p.pkg)
                        }
                        InstallResult.Cancelled -> { log("${p.entry.name} : annulé", true); all = false }
                        is InstallResult.Failure -> { log("${p.entry.name} : ${result.message}", true); all = false }
                    }
                }
            } finally {
                if (quiet) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    shell.exec(if (origVerify != null && Cmd.validValue(origVerify)) "settings put global $key $origVerify" else "settings delete global $key")
                }
            }
            if (pending.isEmpty()) log("Rien à installer.")
            all
        }

        // 4 — Cœurs RetroArch
        step(4) {
            val raInstalled = isInstalled("com.retroarch.aarch64") || isInstalled("com.retroarch")
            when {
                !o.installRetroArchCores -> { log("Non demandé."); true }
                o.dryRun -> { log("(test) téléchargerait ${RetroArchCoreInstaller.cores.size} cœurs + info.zip"); true }
                !raInstalled -> { log("RetroArch non installé : cœurs ignorés", true); false }
                else -> {
                    val root = ConfigProfiles.RETROARCH_DIR
                    val n = coreInstaller.installCores(root, { t, e -> log(t, e) }) { i, count, name, f ->
                        report(4, (i + (f ?: 0f)) / (count + 1), "Cœur $name", f)
                    }
                    report(4, 0.9f, "info.zip", null)
                    coreInstaller.installInfo(root) { t, e -> log(t, e) }
                    if (o.choices.shader != ShaderChoice.NONE) coreInstaller.installShaders(root) { t, e -> log(t, e) }
                    log("$n/${RetroArchCoreInstaller.cores.size} cœurs copiés dans $root/cores")
                    n > 0
                }
            }
        }

        // 5 — Pilotes Turnip
        step(5) {
            if (!o.useTurnip) { log("Non demandé : pilote Vulkan du système conservé."); return@step true }
            val rx = runCatching { Regex(o.turnipNameRegex) }.getOrElse { Regex(".*") }
            o.adreno?.let { log("GPU détecté : Adreno $it : pilotes classés pour ce GPU.") }
            val found = turnip.discover(o.turnipRepo, rx, limit = 5, adreno = o.adreno)
            if (found.isEmpty()) {
                log("Aucun .zip de pilote trouvé dans ${o.turnipRepo}. Renseigne un autre dépôt ou un filtre dans Outils → Réglages.", true)
                return@step false
            }
            found.forEachIndexed { i, c -> log((if (i == 0) "Recommandé : " else "Alternative : ") + c.name) }
            if (o.dryRun) { log("(test) téléchargerait ${found.size} pilote(s) vers ${TurnipFetcher.DEST_DIR}"); return@step true }
            val n = turnip.downloadAll(found, { t, e -> log(t, e) }) { i, count, name, f ->
                report(5, (i + (f ?: 0f)) / count, name, f)
            }
            log("Les pilotes sont à choisir dans les réglages GPU de l'émulateur (Dolphin, Eden, Vita3K…).")
            n > 0
        }

        // 6 — Configurations
        step(6) {
            val profile = ProfileBuilder.build(o.choices, romsRoot = o.romsRoot, biosRoot = o.biosRoot, folderNames = o.folderNames) +
                if (o.retroArchSharedCoresDir) listOf(ConfigProfiles.retroArchPublicCores) else emptyList()
            val lines = injector.applyProfile(
                profile, { isInstalled(it) }, o.applyUnverifiedKeys, o.dryRun,
            )
            lines.forEach { log("${it.target} : ${it.message}", !it.ok) }
            lines.all { it.ok }
        }

        // On ferme tout ce qui a pu s'ouvrir (installateur « Ouvrir », premier lancement) et on revient sur Odin Setup.
        if (!o.dryRun && pending.isNotEmpty()) {
            pending.forEach { closeApp(it.pkg) }
            clearRecents(pending.map { it.pkg })
            shell.exec("monkey -p app.odinsetup -c android.intent.category.LAUNCHER 1")
            log("Émulateurs fermés en arrière-plan.")
        }
        emit(SetupEvent.Finished(ok, failed))
    }
}
