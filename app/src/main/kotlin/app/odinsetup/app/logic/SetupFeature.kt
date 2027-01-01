package app.odinsetup.app.logic

import android.os.Build
import app.odinsetup.app.*
import app.odinsetup.autosetup.ConfigInjector
import app.odinsetup.autosetup.DetectedRomFolder
import app.odinsetup.autosetup.FullAutoSetupManager
import app.odinsetup.autosetup.IniEditor
import app.odinsetup.autosetup.ProfileBuilder
import app.odinsetup.autosetup.ResetManager
import app.odinsetup.autosetup.ResetOptions
import app.odinsetup.autosetup.RetroArchCoreInstaller
import app.odinsetup.autosetup.RomOrganizer
import app.odinsetup.autosetup.SetupEvent
import app.odinsetup.autosetup.SetupOptions
import app.odinsetup.autosetup.SharedAccess
import app.odinsetup.autosetup.TurnipFetcher
import app.odinsetup.booster.BoostOptions
import app.odinsetup.booster.Booster
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.DebloatCatalog
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.booster.StepResult
import app.odinsetup.catalog.ApkDownloader
import app.odinsetup.catalog.ReleaseResolver
import app.odinsetup.util.attempt
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Assistant d'installation, booster, réapplication des réglages et remise à zéro. */
class SetupFeature(vm: AppViewModel) : Feature(vm) {
    fun start() {
        refreshVolumes()
        scope.launch {
            val profiles = profileRepo.load()
            val detected = DeviceProfileDetector.detect(profiles, state.value.info)
            state.update { s ->
                val active = profiles.firstOrNull { it.id == s.manualProfileId } ?: detected
                s.copy(
                    profiles = profiles, detected = detected,
                    allowDebloat = prefs.allowDebloat ?: Reco.debloat(active),
                    useTurnip = active?.useTurnip ?: true, boost = Reco.boost(active), retroUpscale = Reco.retroUpscale(active).first,
                )
            }
        }
    }

    fun refreshVolumes() {
        val v = StorageChoice.list(context)
        state.update { s -> s.copy(volumes = v, storageBase = if (v.any { it.base == s.storageBase }) s.storageBase else v.firstOrNull()?.base ?: s.storageBase) }
    }

    fun goStep(i: Int) {
        val n = i.coerceIn(0, WizardSteps.LAST)
        state.update { it.copy(step = n) }
        if (n == WizardSteps.STORAGE && state.value.detectedRomFolders.isEmpty()) detectRomFolders()
    }

    fun toggleEmu(id: String) = state.update { it.copy(selectedEmus = if (id in it.selectedEmus) it.selectedEmus - id else it.selectedEmus + id) }

    fun selectEmus(ids: Collection<String>) = state.update { it.copy(selectedEmus = ids.toSet()) }

    fun setStorageBase(b: String) { prefs.storageBase = b; prefs.romsRootOverride = null; state.update { it.copy(storageBase = b, romsRootOverride = null) } }

    /** Destination = un dossier précis (existant ou choisi). Le stockage suit le volume de ce dossier. */
    fun setRomsRoot(path: String) {
        state.update { s ->
            val vol = s.volumes.filter { path.startsWith(it.base + "/") || path == it.base }.maxByOrNull { it.base.length }
            s.copy(romsRootOverride = path, storageBase = vol?.base ?: s.storageBase)
        }
        prefs.romsRootOverride = path
        prefs.storageBase = state.value.storageBase
    }

    /** « Garder mes ROMs où elles sont » : le dossier trouvé devient à la fois source et destination. */
    fun keepInPlace(d: DetectedRomFolder) {
        setRomsRoot(d.path)
        state.update { it.copy(scanRoots = (it.scanRoots + d.path).distinct(), destFolders = d.systems) }
    }

    fun detectRomFolders() {
        if (state.value.shizuku != ShizukuShell.State.READY || state.value.detecting) return
        state.update { it.copy(detecting = true) }
        scope.launch {
            try {
                val found = RomOrganizer(shizuku).detectRomFolders(state.value.volumes.map { it.base }.ifEmpty { listOf("/storage/emulated/0") })
                state.update { s ->
                    val auto = if (s.romsRootOverride == null && found.size == 1) found.first() else null
                    s.copy(
                        detectedRomFolders = found,
                        scanRoots = (s.scanRoots + found.map { it.path }).distinct(),
                    ).let { if (auto != null) it.copy(romsRootOverride = auto.path, destFolders = auto.systems) else it }
                }
                state.value.romsRootOverride?.let { prefs.romsRootOverride = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                state.update { it.copy(detecting = false) }
            }
        }
    }

    internal suspend fun refreshDestFolders(): Map<String, String> {
        val f = attempt { vm.roms.organizer().existingFolders() }.getOrDefault(emptyMap())
        state.update { it.copy(destFolders = f) }
        return f
    }

    fun addScanRoot(path: String) = state.update { if (path in it.scanRoots) it else it.copy(scanRoots = it.scanRoots + path) }

    fun removeScanRoot(path: String) = state.update { it.copy(scanRoots = it.scanRoots - path) }

    fun setBoost(b: BoostOptions) = state.update { it.copy(boost = b) }

    fun applyRecommendedEmus() = state.update { s -> s.copy(selectedEmus = s.emulators.filter { Reco.isRecommendedEmu(it.id, s.active) }.map { it.id }.toSet()) }

    fun applyRecommendedGame() {
        vm.settings.setAspect(Reco.aspect.first); vm.settings.setConfirm(Reco.confirm.first); vm.settings.setShader(Reco.shader.first); vm.settings.setMenuTheme(Reco.theme.first)
        vm.settings.setRetroUpscale(Reco.retroUpscale(state.value.active).first); vm.settings.setIntegerScale(false); vm.settings.setWidescreen3d(true); vm.settings.setSmoothStretch(true)
        vm.settings.setControlMode(ControlMode.AUTO)
    }

    fun applyRecommendedSystem() {
        val p = state.value.active
        vm.settings.setAllowDebloat(Reco.debloat(p))
        state.update { it.copy(boost = Reco.boost(p), installCores = true, useTurnip = p?.useTurnip ?: true, applyUnverified = true) }
        prefs.applyUnverified = true
    }

    val journalSummary: JournalSummary get() = journal.snapshot().let { j ->
        JournalSummary(j.installedPackages.toList(), j.createdFiles.size + j.createdTrees.size, j.createdDirs.size, j.romRoots.isNotEmpty(), store.load() != null)
    }

    fun resetAll(o: ResetOptions) {
        if (job?.isActive == true || !requireReady()) return
        state.update { it.copy(resetLog = emptyList(), resetting = true, resetProgress = 0f, resetItem = null) }
        job = scope.launch {
            try {
                val ctx = context
                val j = journal.snapshot()
                val roots = (j.romRoots + state.value.romsRoot).distinct()
                ResetManager(
                    shell = shizuku, journal = journal, booster = booster(),
                    injector = ConfigInjector(shizuku, File(ctx.cacheDir, "inject")),
                    romOrganizers = roots.map { RomOrganizer(shizuku, it, state.value.biosRoot) },
                    profile = ProfileBuilder.build(state.value.choices, romsRoot = state.value.romsRoot, biosRoot = state.value.biosRoot, folderNames = state.value.destFolders),
                    uninstallWithConfirmation = { pkg -> vm.apps.uninstallWithConfirmation(pkg) },
                ).run(o, onProgress = { f, item -> state.update { it.copy(resetProgress = f, resetItem = item) } }) { t, e -> state.update { it.copy(resetLog = it.resetLog + LogLine(t, e)) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(resetLog = it.resetLog + LogLine("Erreur : ${e.message}", true)) }
            } finally {
                state.update { it.copy(resetting = false, resetProgress = null, resetItem = null) }
                vm.catalogue.reload()
            }
        }
    }

    fun setInstallCores(v: Boolean) = state.update { it.copy(installCores = v) }

    fun setUseTurnip(v: Boolean) = state.update { it.copy(useTurnip = v) }

    fun logText(): String = state.value.log.joinToString("\n") { (if (it.error) "[ERREUR] " else "") + it.text }

    internal fun lines(r: List<StepResult>) = r.map { LogLine((if (it.ok) "OK  " else "ÉCHEC  ") + it.label + (if (!it.ok && it.detail.isNotBlank()) " : ${it.detail}" else ""), !it.ok) }

    private fun booster() = Booster(shizuku, store, state.value.active?.refreshHz ?: 120f)

    private fun launchBoost(block: suspend () -> List<LogLine>) {
        if (job?.isActive == true || !requireReady()) return
        job = scope.launch {
            try { val l = block(); state.update { it.copy(boosterLines = l) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { state.update { it.copy(boosterLines = listOf(LogLine("Erreur : ${e.message}", true))) } }
        }
    }

    fun boostNow() = launchBoost {
        val pkgs = catalogRepo.load().entries.flatMap { it.packageCandidates }.filter { p ->
            attempt { @Suppress("DEPRECATION") context.packageManager.getPackageInfo(p, 0) }.isSuccess
        }
        lines(booster().applyBoost(pkgs, state.value.boost))
    }

    fun restoreOriginal() = launchBoost { lines(booster().restore()) }

    fun killRam() = launchBoost { lines(listOf(booster().killBackground())) }

    fun setDebloat(pkg: String, frozen: Boolean) = launchBoost {
        if (!state.value.allowDebloat) listOf(LogLine("Debloat désactivé (allow_debloat = false).", true))
        else lines(listOf(if (frozen) booster().disable(pkg) else booster().enable(pkg)))
    }

    fun restoreConfigBackups() = launchBoost {
        val inj = ConfigInjector(shizuku, File(context.cacheDir, "inject"))
        inj.restoreBackups(ProfileBuilder.build(state.value.choices, romsRoot = state.value.romsRoot, biosRoot = state.value.biosRoot, folderNames = state.value.destFolders)).map { LogLine("${it.target} : ${it.message}", !it.ok) }
    }

    val debloatItems get() = DebloatCatalog.items

    fun runAutoSetup() {
        if (job?.isActive == true || !requireReady()) return
        val s = state.value
        vm.apps.manualCount = 0
        state.update { it.copy(running = true, setupDone = false, log = emptyList(), progress = 0f, stepTitle = "Préparation…", message = null, step = WizardSteps.RUN, stepStates = emptyMap(), currentStep = 0, currentItem = null, itemProgress = null) }
        job = scope.launch {
            try {
                val ctx = context
                val folders = refreshDestFolders()
                val entries = catalogRepo.load().entries
                val work = File(ctx.cacheDir, "setup").apply { mkdirs() }
                val manager = FullAutoSetupManager(
                    shell = shizuku,
                    booster = Booster(shizuku, store, s.active?.refreshHz ?: 120f),
                    catalog = entries,
                    resolver = ReleaseResolver(http, Build.SUPPORTED_ABIS.toList()),
                    downloader = downloader,
                    installer = vm.apps.buildInstaller(ctx),
                    pm = ctx.packageManager,
                    injector = ConfigInjector(shizuku, work, journal),
                    coreInstaller = RetroArchCoreInstaller(shizuku, downloader, work, journal),
                    turnip = TurnipFetcher(http, downloader, shizuku, journal),
                    packageNameOf = { ApkDownloader.packageNameOf(ctx.packageManager, it) },
                    journal = journal,
                    onProgress = { p -> state.update { it.copy(progress = p.overall, currentItem = p.item, itemProgress = p.itemFraction) } },
                )
                val opts = SetupOptions(
                    dryRun = s.dryRun, applyUnverifiedKeys = s.applyUnverified, choices = s.choices,
                    allowDebloat = s.allowDebloat, refreshHz = s.active?.refreshHz ?: 120f,
                    retroArchSharedCoresDir = s.sharedCoresDir, useTurnip = s.useTurnip,
                    turnipRepo = prefs.turnipRepo, turnipNameRegex = prefs.turnipRegex,
                    adreno = Reco.adreno(s.info.soc, s.info.board),
                    installPackages = s.emulators.filter { it.id in s.selectedEmus }.map { it.id },
                    installRetroArchCores = s.installCores, boost = s.boost,
                    romsRoot = s.romsRoot, biosRoot = s.biosRoot, folderNames = folders,
                )
                manager.run(opts).collect { ev ->
                    when (ev) {
                        is SetupEvent.StepStarted -> state.update { it.copy(currentStep = ev.index, stepTitle = ev.title, log = it.log + LogLine("▶ ${ev.title}", false)) }
                        is SetupEvent.StepDone -> state.update { it.copy(stepStates = it.stepStates + (ev.index to ev.ok)) }
                        is SetupEvent.Log -> state.update { it.copy(log = it.log + LogLine(ev.text, ev.error)) }
                        is SetupEvent.Progress -> state.update { it.copy(progress = ev.fraction) }
                        is SetupEvent.Finished -> state.update { it.copy(message = "Terminé : ${ev.okSteps} étape(s) OK, ${ev.failedSteps} avec erreur(s).") }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(log = it.log + LogLine("Erreur : ${e.message}", true)) }
            } finally {
                state.update { it.copy(running = false, setupDone = true, currentItem = null, itemProgress = null) }
                attempt { File(context.filesDir, "last_setup.log").writeText(logText()) }
                vm.catalogue.reload()
            }
        }
    }

    fun cancelAutoSetup() { job?.cancel() }

    fun reapplyConfigs() {
        if (state.value.reapplyRunning || job?.isActive == true || !requireReady()) return
        state.update { it.copy(reapplyRunning = true, reapplyLog = emptyList()) }
        job = scope.launch {
            try {
                val ctx = context
                val folders = refreshDestFolders()
                val s = state.value
                val profile = ProfileBuilder.build(s.choices, romsRoot = s.romsRoot, biosRoot = s.biosRoot, folderNames = folders)
                val injector = ConfigInjector(shizuku, File(ctx.cacheDir, "inject"), journal)
                // Les fichiers créés par le shell appartiennent à « shell » : l'émulateur ne peut ni les lire ni les réécrire
                // (Dolphin oubliait son dossier de jeux à chaque fermeture). On les lui ouvre avant tout.
                val stillClosed = profile.flatMap { it.packages }.distinct().filter { versionOf(listOf(it)) != null }
                    .associateWith { SharedAccess.repair(shizuku, it) }.filterValues { it > 0 }
                // Un émulateur resté ouvert réécrit sa config en se fermant et efface nos réglages : on ferme d'abord
                // seulement ceux dont la config va changer (un essai à blanc le dit). Les autres restent tranquilles :
                // fermer de force Dolphin faisait disparaître sa liste de jeux.
                val preview = injector.applyProfile(profile, { versionOf(listOf(it)) != null }, s.applyUnverified, dryRun = true)
                val toChange = preview.filter { it.message.startsWith("(test)") }.map { it.target }.toSet()
                profile.filter { it.name in toChange }.flatMap { it.packages }.distinct().filter { versionOf(listOf(it)) != null }
                    .forEach { shizuku.exec("am force-stop $it") }
                val lines = injector
                    .applyProfile(profile, { versionOf(listOf(it)) != null }, s.applyUnverified, dryRun = false)
                    .filter { !it.message.startsWith("non installé") }
                val extra = mutableListOf<LogLine>()
                // RetroArch ne charge un cœur que depuis son dossier interne, où l'appli n'a pas le droit d'écrire. On dépose donc
                // les cœurs téléchargés là où son menu « Installer ou restaurer un cœur » les propose (dossier de téléchargements).
                val raPkg = listOf("com.retroarch.aarch64", "com.retroarch").firstOrNull { versionOf(listOf(it)) != null }
                if (raPkg != null) {
                    val q = Cmd::quote
                    val src = "/storage/emulated/0/RetroArch/cores"
                    val cfg = shizuku.exec("cat ${q("/sdcard/Android/data/$raPkg/files/retroarch.cfg")} 2>/dev/null").output
                    val dl = Regex("(?m)^core_assets_directory\\s*=\\s*\"([^\"]*)\"").find(cfg)?.groupValues?.get(1)
                        ?.takeIf { it.startsWith("/storage/") && Cmd.validPath(it) } ?: "/storage/emulated/0/RetroArch/downloads"
                    val n = shizuku.exec("ls ${q(src)}/*_libretro_android.so 2>/dev/null | wc -l").output.trim().toIntOrNull() ?: 0
                    if (n > 0) {
                        shizuku.exec("mkdir -p ${q(dl)} && cp -n ${q(src)}/*_libretro_android.so ${q(dl)}/ 2>/dev/null")
                        extra += LogLine("RetroArch : $n cœur(s) prêts dans $dl. À faire une fois dans RetroArch : Charger un cœur → Installer ou restaurer un cœur → choisir chaque fichier. (Ou « Télécharger un cœur ».) Sans ça, les jeux rétro restent sur écran noir.", false)
                    }
                }
                for ((p, n) in stillClosed) extra += LogLine("$p : $n fichier(s) créés par Odin Setup restent illisibles pour l'émulateur (droits non modifiables).", true)
                if (versionOf(listOf("org.dolphinemu.dolphinemu")) != null) {
                    // Dossiers de jeux GameCube / Wii écrits directement dans Dolphin.ini (essai : Dolphin a l'accès « tous les
                    // fichiers » via l'import). On ne touche jamais à un choix fait dans Dolphin : lien content://, ou fichier
                    // réécrit par Dolphin (propriétaire différent de « shell ») qui a déjà des dossiers.
                    val ini = "/sdcard/Android/data/org.dolphinemu.dolphinemu/files/Config/Dolphin.ini"
                    val q = Cmd.quote(ini)
                    val text = shizuku.exec("cat $q 2>/dev/null").output
                    val owner = shizuku.exec("stat -c %U $q 2>/dev/null").output.trim()
                    val current = Regex("(?m)^ISOPath\\d+\\s*=").findAll(text).count()
                    val theirs = "content://" in text || (current > 0 && owner != "shell")
                    if (text.isNotBlank() && !theirs && SharedAccess.usable(shizuku, ini)) {
                        suspend fun firstDir(vararg n: String) = n.map { "${s.romsRoot}/$it" }.firstOrNull {
                            shizuku.exec("[ -d ${Cmd.quote(it)} ] && echo Y").output.contains("Y")
                        }
                        val dirs = listOfNotNull(firstDir("gamecube", "gc"), firstDir("wii"))
                        val lines = IniEditor.parse(text).toMutableList()
                        lines.removeAll { Regex("^ISOPath\\d*\\s*=").containsMatchIn(it.trim()) }
                        var changed = current != dirs.size || dirs.isEmpty() && current > 0
                        if (dirs.isNotEmpty()) {
                            IniEditor.set(lines, "General", "ISOPaths", dirs.size.toString(), " = ")
                            dirs.forEachIndexed { i, d -> IniEditor.set(lines, "General", "ISOPath$i", d, " = ") }
                            changed = changed || dirs.indices.any { i -> !text.contains("ISOPath$i = ${dirs[i]}") }
                        }
                        if (changed) {
                            shizuku.exec("am force-stop org.dolphinemu.dolphinemu")
                            shizuku.exec("[ -f ${Cmd.quote("$ini.avant-auto")} ] || cp $q ${Cmd.quote("$ini.avant-auto")}")
                            val tmp = File(ctx.cacheDir, "dolphin.ini.tmp").also { it.writeText(lines.joinToString("\n")) }
                            val ok = shizuku.exec("cat > $q", stdin = tmp).ok
                            SharedAccess.open(shizuku, ini)
                            extra += LogLine(if (ok) "Dolphin : dossiers de jeux réglés (${dirs.joinToString { it.substringAfterLast('/') }}). Ouvre Dolphin : tes jeux doivent y être." else "Dolphin : écriture des dossiers de jeux refusée", !ok)
                        }
                    }
                    extra += LogLine("Dolphin : si tes jeux n'apparaissent pas, choisis le dossier une fois avec le bouton « + » ; l'appli ne touchera plus à ce choix.", false)
                }
                val other = "${s.gamingRoot}/Roms"
                if (other != s.romsRoot) {
                    val n = shizuku.exec("find ${Cmd.quote(other)} -mindepth 2 -type f 2>/dev/null | wc -l").output.trim().toIntOrNull() ?: 0
                    if (n > 0) extra += LogLine("Attention : $n fichier(s) dans $other, alors que les émulateurs regardent ${s.romsRoot}. Déplace-les dans ${s.romsRoot}, ou choisis $other comme dossier de jeux.", true)
                }
                val log = lines.map { l -> LogLine("${l.target} : ${l.message}", !l.ok) }.ifEmpty { listOf(LogLine("Aucun émulateur à configurer.", false)) } + extra
                attempt { File(ctx.filesDir, "last_reapply.log").writeText(log.joinToString("\n") { it.text }) }
                state.update { it.copy(reapplyLog = log) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(reapplyLog = listOf(LogLine("Erreur : ${e.message}", true))) }
            } finally {
                state.update { it.copy(reapplyRunning = false) }
            }
        }
    }
}
