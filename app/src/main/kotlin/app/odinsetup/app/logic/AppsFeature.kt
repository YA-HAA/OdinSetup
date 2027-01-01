package app.odinsetup.app.logic

import android.app.Application
import android.os.Build
import app.odinsetup.app.*
import app.odinsetup.autosetup.ApkInstaller
import app.odinsetup.autosetup.FallbackApkInstaller
import app.odinsetup.autosetup.ShizukuApkInstaller
import app.odinsetup.booster.Cmd
import app.odinsetup.catalog.ApkDownloader
import app.odinsetup.catalog.CatalogEntry
import app.odinsetup.catalog.InstallResult
import app.odinsetup.catalog.InstalledTags
import app.odinsetup.catalog.RecentErrors
import app.odinsetup.catalog.ReleaseResolver
import app.odinsetup.catalog.SessionInstaller
import app.odinsetup.catalog.UpdateState
import app.odinsetup.catalog.acceptsPackage
import app.odinsetup.util.attempt
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Installer, mettre à jour, désinstaller une appli, et revenir à sa version précédente. */
class AppsFeature(vm: AppViewModel) : Feature(vm) {
    internal var restrictedAnswer: CompletableDeferred<Boolean>? = null

    internal var manualCount = 0

    /** Réponse à « installation silencieuse bloquée » : true = réessayer en silencieux, false = confirmer à la main. */
    fun answerInstallBlocked(retrySilent: Boolean) { restrictedAnswer?.complete(retrySilent) }

    /** Arrête une installation silencieuse restée sans réponse (fenêtre d'Android cachée, système qui attend). */
    internal suspend fun stopPendingInstall() { attempt { shizuku.exec("pkill -f 'package install' ; pkill -f 'pm install' ; true") } }

    /**
     * Installation silencieuse avec un délai (3 min, plus 1,5 s par Mo) : passé ce délai, Android attend sans doute une confirmation
     * que l'appli ne voit pas. On arrête et on propose la confirmation à la main, au lieu de rester bloqué.
     */
    private fun boundedSilentInstaller(): ApkInstaller = object : ApkInstaller {
        private val inner = ShizukuApkInstaller(shizuku)
        override suspend fun install(apk: File): InstallResult {
            val limit = 180_000L + apk.length() / (1024 * 1024) * 1500L
            return withTimeoutOrNull(limit) { inner.install(apk) } ?: run {
                stopPendingInstall()
                InstallResult.Failure("INSTALL_FAILED_USER_RESTRICTED : aucune réponse d'Android après ${limit / 60000} min")
            }
        }
    }

    internal fun buildInstaller(ctx: Application): ApkInstaller = FallbackApkInstaller(
        boundedSilentInstaller(),
        object : ApkInstaller { override suspend fun install(apk: File): InstallResult = SessionInstaller(ctx).install(apk) },
        onRestricted = { msg ->
            val d = CompletableDeferred<Boolean>()
            restrictedAnswer = d
            state.update { it.copy(log = it.log + LogLine("⚠ $msg", true), installBlocked = msg, currentItem = "En attente de ton choix…", itemProgress = null, appsItem = if (it.appsBusy != null) "En attente de ton choix…" else it.appsItem) }
            try { d.await() } finally { restrictedAnswer = null; state.update { it.copy(installBlocked = null) } }
        },
        onManual = { apk ->
            manualCount++
            if (manualCount > 1) delay(1500) // laisse l'écran de l'installateur se refermer avant la fenêtre suivante
            state.update { it.copy(currentItem = "Confirme dans la fenêtre Android : ${apk.nameWithoutExtension} (une seule à la fois)", itemProgress = null, appsItem = if (it.appsBusy != null) "Confirme dans la fenêtre d'Android" else it.appsItem) }
        },
    )

    /** Désinstallation de secours : Android demande confirmation ; on attend (2 min max) que l'appli ait disparu. */
    internal suspend fun uninstallWithConfirmation(pkg: String): Boolean {
        val ctx = context
        attempt {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_DELETE, android.net.Uri.parse("package:$pkg")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        for (i in 0 until 120) {
            delay(1000)
            if (versionOf(listOf(pkg)) == null) return true
        }
        return false
    }

    /** Arrête l'installation, la mise à jour ou la désinstallation en cours (bouton « Annuler » visible sur tous les écrans). */
    fun cancelApps() {
        if (state.value.appsBusy == null) return
        restrictedAnswer?.cancel()
        job?.cancel()
        scope.launch { stopPendingInstall() }
        remember("${state.value.appsBusy} : arrêt demandé", true)
    }

    val installedApps: List<EmuChoice> get() = state.value.emulators.filter { it.installedVersion != null }

    fun toggleAppSel(id: String) = state.update { it.copy(appsSel = if (id in it.appsSel) it.appsSel - id else it.appsSel + id) }

    fun selectAllApps() = state.update { s -> s.copy(appsSel = s.emulators.filter { it.installedVersion != null }.map { it.id }.toSet()) }

    fun clearAppSel() = state.update { it.copy(appsSel = emptySet()) }

    fun appHasUpdate(e: EmuChoice): Boolean {
        val remote = state.value.appsRemote[e.id] ?: return false
        val local = e.installedVersion ?: return false
        // Après un retour en arrière, cette mise à jour-là est mise de côté jusqu'à ce que l'utilisateur la redemande ou qu'une plus récente sorte.
        if (state.value.held[e.id] == remote) return false
        return InstalledTags.state(e.id, local, remote) == UpdateState.UPDATE_AVAILABLE
    }

    fun checkAppUpdates() {
        if (state.value.appsChecking || state.value.appsBusy != null) return
        state.update { it.copy(appsChecking = true, appsLog = emptyList()) }
        scope.launch {
            try {
                vm.catalogue.loadEmulators()
                val entries = catalogRepo.load().entries
                val resolver = ReleaseResolver(http, android.os.Build.SUPPORTED_ABIS.toList())
                val found = mutableMapOf<String, String>()
                for (e in installedApps) {
                    val entry = entries.firstOrNull { it.id == e.id } ?: continue
                    attempt { resolver.resolve(entry) }.onSuccess { found[e.id] = it.version }
                        .onFailure { err -> state.update { s -> s.copy(appsLog = s.appsLog + LogLine("${e.name} : ${err.message}", true)) } }
                    state.update { it.copy(appsRemote = it.appsRemote + found) }
                }
                // Gardé d'une ouverture à l'autre : les mises à jour trouvées restent annoncées. Une appli désinstallée n'a plus rien à y faire.
                val here = installedApps.map { it.id }.toSet()
                state.update { it.copy(appsRemote = it.appsRemote.filterKeys { k -> k in here }) }
                saveMap("apps_remote", state.value.appsRemote)
                if (found.isNotEmpty() || here.isEmpty()) prefs.appsCheckedAt = System.currentTimeMillis()
            } finally {
                state.update { it.copy(appsChecking = false) }
            }
        }
    }

    /** Met à jour les applis données (ou toutes celles qui ont une mise à jour si [ids] est vide). */
    fun updateApps(ids: Collection<String>) {
        if (job?.isActive == true || state.value.appsBusy != null || !requireReady()) return
        val targets = if (ids.isEmpty()) installedApps.filter { appHasUpdate(it) } else installedApps.filter { it.id in ids }
        if (targets.isEmpty()) { state.update { it.copy(appsLog = listOf(LogLine("Rien à mettre à jour.", false))) }; return }
        fetchAndInstall("Mise à jour", targets, "à jour", { e, p, _ -> p in e.packageCandidates }) {
            state.update { it.copy(appsSel = emptySet()) }
            loadRollbacks()
            checkAppUpdates()
        }
    }

    /** Installe (ou met à jour) des applis du catalogue. À la fin, la bibliothèque est relue : un port de plus y prend sa place. */
    fun installApps(ids: Collection<String>) {
        if (job?.isActive == true || state.value.appsBusy != null || !requireReady()) return
        val targets = state.value.emulators.filter { it.id in ids }
        if (targets.isEmpty()) return
        fetchAndInstall("Installation", targets, "installé", { e, p, all -> e.acceptsPackage(p, all) }) { done -> if (done > 0) vm.library.rescanSoon() }
    }

    /**
     * Une appli après l'autre : version cherchée chez l'auteur, APK téléchargé, paquet vérifié, version d'avant gardée, installation.
     * [accepts] dit si le paquet reçu est bien celui attendu : une mise à jour n'installe jamais une autre appli que celle déjà là.
     * [onEnd] reçoit le nombre d'applis posées ; il est appelé même si l'opération est arrêtée en route.
     */
    private fun fetchAndInstall(title: String, targets: List<EmuChoice>, doneWord: String, accepts: (CatalogEntry, String, List<CatalogEntry>) -> Boolean, onEnd: (Int) -> Unit) {
        manualCount = 0
        state.update { it.copy(appsBusy = title, appsProgress = 0f, appsLog = emptyList(), appsItem = null, appsItemProgress = null) }
        job = scope.launch {
            var done = 0
            try {
                val entries = catalogRepo.load().entries
                val resolver = ReleaseResolver(http, Build.SUPPORTED_ABIS.toList())
                val installer = buildInstaller(context)
                targets.forEachIndexed { i, e ->
                    val entry = entries.firstOrNull { it.id == e.id } ?: return@forEachIndexed
                    val label = e.name.substringBefore(" (")
                    val rank = if (targets.size > 1) " (${i + 1}/${targets.size})" else ""
                    fun step(what: String, part: Float, item: Float? = null) =
                        state.update { it.copy(appsItem = "$label$rank : $what", appsItemProgress = item, appsProgress = (i + part) / targets.size) }
                    fun note(t: String, err: Boolean = false) {
                        if (err) RecentErrors.add("$title · $label : $t")
                        state.update { it.copy(appsLog = it.appsLog + LogLine("$label : $t", err)) }
                        remember("$label : $t", err)
                    }
                    attempt {
                        step("recherche de la dernière version chez son auteur", 0f)
                        val rel = resolver.resolve(entry)
                        val (apk, pkg) = downloader.downloadMatching(
                            rel, "${entry.id}-${rel.version}.apk",
                            { f -> ApkDownloader.packageNameOf(context.packageManager, f) }, { p -> p != null && accepts(entry, p, entries) },
                        ) { f -> step("téléchargement", 0.6f * f, f) }
                        if (apk == null || pkg == null) { note("APK refusé (paquet inattendu : $pkg)", true); return@attempt }
                        try {
                            step("installation, ne touche à rien", 0.7f)
                            keepPrevious(pkg, e.installedVersion)
                            when (val r = installer.install(apk)) {
                                InstallResult.Success -> {
                                    done++
                                    InstalledTags.mark(e.id, versionOf(entry.packageCandidates), rel.version)
                                    note("${rel.version} $doneWord")
                                    shizuku.exec("am force-stop $pkg")
                                }
                                InstallResult.Cancelled -> note("annulé", true)
                                is InstallResult.Failure -> note(r.message, true)
                            }
                        } finally { apk.delete() } // même arrêtée, une installation ne laisse pas des centaines de Mo derrière elle
                    }.onFailure { note(it.message ?: it.javaClass.simpleName, true) }
                }
                core.comeBack()
            } finally {
                endOfApps()
                onEnd(done)
            }
        }
    }

    /** Fin d'une opération sur les applis, réussie, ratée ou arrêtée : la barre disparaît et la liste est relue. */
    private fun endOfApps() {
        state.update { it.copy(appsBusy = null, appsProgress = null, appsItem = null, appsItemProgress = null) }
        vm.catalogue.reload()
    }

    // Atelier : diagnostic de lancement, à régler, profils de puissance, mode Salon, copie vers un autre appareil

    /** Dossier où l'appli garde, avant chaque mise à jour, la version installée (une seule par appli). */
    private val rollbackDir: String get() = "${state.value.storageBase}/OdinSetup/Retour"

    /** Copie l'APK installé avant de le remplacer : c'est lui qui servira au retour en arrière. Seulement pour une appli faite d'un seul fichier. */
    private suspend fun keepPrevious(pkg: String, version: String?) {
        if (!prefs.keepPrevious || version.isNullOrBlank() || !Cmd.validPackage(pkg)) return
        val v = version.replace(Regex("[^A-Za-z0-9._-]"), "_").take(40)
        attempt {
            val dir = Cmd.quote(rollbackDir)
            shizuku.exec("p=\$(pm path $pkg | sed 's/^package://'); n=\$(echo \"\$p\" | grep -c .); if [ \"\$n\" = 1 ] && [ -f \"\$p\" ]; then mkdir -p $dir && rm -f $dir/${pkg}__*.apk && cp \"\$p\" $dir/${pkg}__$v.apk; fi")
        }
    }

    /** Relit les versions d'avant gardées sur l'appareil. */
    fun loadRollbacks() {
        scope.launch {
            val map = attempt {
                shizuku.exec("ls ${Cmd.quote(rollbackDir)} 2>/dev/null").output.lineSequence()
                    .mapNotNull { Regex("^(.+)__(.+)\\.apk$").find(it.trim())?.let { m -> m.groupValues[1] to m.groupValues[2] } }.toMap()
            }.getOrDefault(emptyMap())
            state.update { it.copy(rollbacks = map) }
        }
    }

    fun setKeepPrevious(v: Boolean) { prefs.keepPrevious = v; state.update { it.copy(keepPrevious = v) } }

    /** Efface les versions d'avant gardées (elles prennent de la place). */
    fun clearRollbacks() {
        if (!requireReady()) return
        scope.launch {
            attempt { shizuku.exec("rm -f ${Cmd.quote(rollbackDir)}/*__*.apk") }
            loadRollbacks()
        }
    }

    /** Version d'avant gardée pour cette appli, si elle diffère de celle installée. */
    fun previousOf(e: EmuChoice): String? = e.packages.firstNotNullOfOrNull { state.value.rollbacks[it] }?.takeIf { it != e.installedVersion?.replace(Regex("[^A-Za-z0-9._-]"), "_")?.take(40) }

    /**
     * Retour en arrière : réinstalle par-dessus la version gardée avant la dernière mise à jour, sans désinstaller, donc sans toucher aux données
     * de l'appli. Si Android refuse (certaines versions l'interdisent), rien n'est modifié et le message le dit.
     */
    fun rollback(e: EmuChoice) {
        if (job?.isActive == true || state.value.appsBusy != null || !requireReady()) return
        val pkg = e.packages.firstOrNull { it in state.value.rollbacks } ?: return
        val v = state.value.rollbacks.getValue(pkg)
        val label = e.name.substringBefore(" (")
        if (!Cmd.validPackage(pkg)) return
        state.update { it.copy(appsBusy = "Retour en arrière", appsProgress = 0.3f, appsLog = emptyList(), appsItem = "$label : retour à la version $v, ne touche à rien", appsItemProgress = null) }
        job = scope.launch {
            try {
                val f = Cmd.quote("$rollbackDir/${pkg}__$v.apk")
                shizuku.exec("am force-stop $pkg")
                val r = shizuku.exec("s=\$(stat -c %s $f) && cat $f | pm install -r -d -S \$s")
                val ok = r.output.contains("Success")
                val msg = when {
                    ok -> "$label : revenu à la version $v"
                    r.output.contains("DOWNGRADE") -> "$label : Android refuse de revenir en arrière sans désinstaller l'appli. Rien n'a été modifié."
                    else -> "$label : retour impossible (${r.output.trim().takeLast(160).ifBlank { "aucune réponse" }})"
                }
                if (ok) {
                    shizuku.exec("rm -f $f")
                    // La mise à jour qu'on vient de quitter n'est plus proposée d'office.
                    state.value.appsRemote[e.id]?.let { remote -> val held = state.value.held + (e.id to remote); saveMap("held", held); state.update { it.copy(held = held) } }
                }
                state.update { it.copy(appsLog = listOf(LogLine(msg, !ok))) }
                remember(msg, !ok)
            } finally {
                endOfApps()
                loadRollbacks()
            }
        }
    }

    /** Propose de nouveau la mise à jour mise de côté après un retour en arrière. */
    fun unhold(id: String) { val held = state.value.held - id; saveMap("held", held); state.update { it.copy(held = held) } }

    /** Désinstalle les applis données avec une barre de progression. Jamais de ROMs touchées. */
    fun uninstallApps(ids: Collection<String>) {
        if (job?.isActive == true || state.value.appsBusy != null || !requireReady()) return
        val targets = installedApps.filter { it.id in ids }
        if (targets.isEmpty()) return
        state.update { it.copy(appsBusy = "Désinstallation", appsProgress = 0f, appsLog = emptyList(), appsItem = null, appsItemProgress = null) }
        job = scope.launch {
            try {
                var done = 0
                for (e in targets) {
                    state.update { it.copy(appsItem = "${e.name} (${done + 1}/${targets.size})", appsProgress = done / targets.size.toFloat()) }
                    for (pkg in e.packages.filter { Cmd.validPackage(it) && versionOf(listOf(it)) != null }) {
                        val r = shizuku.exec("pm uninstall $pkg")
                        val ok = (r.ok && r.output.contains("Success")) || uninstallWithConfirmation(pkg)
                        if (ok) journal.removePackage(pkg)
                        state.update { it.copy(appsLog = it.appsLog + LogLine((if (ok) "désinstallé : " else "toujours installé : ") + e.name, !ok)) }
                    }
                    done++
                    state.update { it.copy(appsProgress = done / targets.size.toFloat()) }
                }
            } finally {
                state.update { it.copy(appsSel = emptySet()) }
                endOfApps()
            }
        }
    }
}
