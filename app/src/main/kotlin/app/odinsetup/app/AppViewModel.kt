package app.odinsetup.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.odinsetup.autosetup.AspectChoice
import app.odinsetup.autosetup.ConfigInjector
import app.odinsetup.autosetup.ConfirmButton
import app.odinsetup.autosetup.FullAutoSetupManager
import app.odinsetup.autosetup.MenuTheme
import app.odinsetup.autosetup.ProfileBuilder
import app.odinsetup.autosetup.RetroArchCoreInstaller
import app.odinsetup.autosetup.RomOrganizer
import app.odinsetup.autosetup.RomPlan
import app.odinsetup.autosetup.SetupChoices
import app.odinsetup.autosetup.SetupEvent
import app.odinsetup.autosetup.SetupOptions
import app.odinsetup.autosetup.ShaderChoice
import app.odinsetup.autosetup.ShizukuApkInstaller
import app.odinsetup.autosetup.TurnipFetcher
import app.odinsetup.autosetup.UpscaleLevel
import app.odinsetup.booster.Booster
import app.odinsetup.booster.DebloatCatalog
import app.odinsetup.booster.FileBackupStore
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.catalog.ApkDownloader
import app.odinsetup.catalog.CatalogRepository
import app.odinsetup.catalog.Http
import app.odinsetup.catalog.ReleaseResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.io.File

data class LogLine(val text: String, val error: Boolean)

data class AppUi(
    val profiles: List<DeviceProfile> = emptyList(),
    val detected: DeviceProfile? = null,
    val manualProfileId: String? = null,
    val info: DeviceInfo = DeviceInfo("", "", ""),
    val controllers: List<String> = emptyList(),
    val controlMode: ControlMode = ControlMode.AUTO,
    val aspect: AspectChoice = AspectChoice.ORIGINAL_4_3,
    val confirm: ConfirmButton = ConfirmButton.SOUTH,
    val shader: ShaderChoice = ShaderChoice.NONE,
    val menuTheme: MenuTheme = MenuTheme.OZONE,
    val allowDebloat: Boolean = false,
    val applyUnverified: Boolean = true,
    val sharedCoresDir: Boolean = false,
    val shizuku: ShizukuShell.State = ShizukuShell.State.NOT_RUNNING,
    val shizukuInstalled: Boolean = false,
    val shizukuDownload: Float? = null,
    val dryRun: Boolean = false,
    val running: Boolean = false,
    val stepTitle: String = "",
    val progress: Float = 0f,
    val log: List<LogLine> = emptyList(),
    val romPlan: RomPlan? = null,
    val boosterLines: List<LogLine> = emptyList(),
    val message: String? = null,
) {
    val active: DeviceProfile? get() = profiles.firstOrNull { it.id == manualProfileId } ?: detected
    val gamepadConnected: Boolean get() = controllers.isNotEmpty()
    val touchOverlays: Boolean get() = ControlsResolver.touchOverlays(controlMode, active, gamepadConnected)
    val upscale: UpscaleLevel get() = if (active?.upscale == "low") UpscaleLevel.LOW else UpscaleLevel.HIGH
    val choices: SetupChoices
        get() = SetupChoices(aspect, confirm, shader, upscale, touchOverlays, menuTheme)
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val client = Http.defaultClient(app.cacheDir)
    private val http = Http(client) { prefs.githubToken.ifBlank { null } }
    private val profileRepo = DeviceProfileRepository(app)
    private val catalogRepo = CatalogRepository(app, http)
    private val downloader = ApkDownloader(client, app.cacheDir)
    private val shizuku = ShizukuShell(app)
    private val store = FileBackupStore(File(app.filesDir, "booster_backup.json"))
    private val monitor = ControllerMonitor(app)

    private val _ui = MutableStateFlow(
        AppUi(
            info = DeviceInfo.fromBuild(app), controlMode = prefs.controlMode, aspect = prefs.aspect, confirm = prefs.confirm,
            shader = prefs.shader, menuTheme = prefs.menuTheme, manualProfileId = prefs.manualProfileId,
            applyUnverified = prefs.applyUnverified, sharedCoresDir = prefs.sharedCoresDir,
        ),
    )
    val ui: StateFlow<AppUi> = _ui.asStateFlow()
    private var job: Job? = null

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refreshShizuku() }
    private val binderListener = Shizuku.OnBinderReceivedListener { refreshShizuku() }
    private val deadListener = Shizuku.OnBinderDeadListener { refreshShizuku() }

    init {
        Shizuku.addRequestPermissionResultListener(permListener)
        Shizuku.addBinderReceivedListener(binderListener)
        Shizuku.addBinderDeadListener(deadListener)
        monitor.start()
        viewModelScope.launch { monitor.names.collect { n -> _ui.update { it.copy(controllers = n) } } }
        viewModelScope.launch {
            val profiles = profileRepo.load()
            val detected = DeviceProfileDetector.detect(profiles, _ui.value.info)
            _ui.update { s ->
                val active = profiles.firstOrNull { it.id == s.manualProfileId } ?: detected
                s.copy(profiles = profiles, detected = detected, allowDebloat = prefs.allowDebloat ?: (active?.allowDebloatDefault ?: false))
            }
        }
        refreshShizuku()
    }

    override fun onCleared() {
        Shizuku.removeRequestPermissionResultListener(permListener)
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(deadListener)
        monitor.stop()
    }

    fun refreshShizuku() {
        val st = runCatching { shizuku.state() }.getOrDefault(ShizukuShell.State.NOT_RUNNING)
        _ui.update { it.copy(shizuku = st, shizukuInstalled = isShizukuInstalled(getApplication())) }
    }

    fun installShizuku() {
        if (_ui.value.shizukuDownload != null) return
        _ui.update { it.copy(shizukuDownload = 0f, message = null) }
        viewModelScope.launch {
            val msg = try {
                ShizukuInstaller(getApplication(), http, downloader).install { p -> _ui.update { it.copy(shizukuDownload = p) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Shizuku non installé : ${e.message}. Utilise le bouton « Page GitHub »."
            }
            _ui.update { it.copy(shizukuDownload = null, message = msg) }
            refreshShizuku()
        }
    }

    fun logText(): String = _ui.value.log.joinToString("\n") { (if (it.error) "[ERREUR] " else "") + it.text }

    fun requestShizukuPermission() { runCatching { shizuku.requestPermission() }; refreshShizuku() }

    // --- Réglages -----------------------------------------------------------------------------
    fun setControlMode(m: ControlMode) { prefs.controlMode = m; _ui.update { it.copy(controlMode = m) } }
    fun setAspect(v: AspectChoice) { prefs.aspect = v; _ui.update { it.copy(aspect = v) } }
    fun setConfirm(v: ConfirmButton) { prefs.confirm = v; _ui.update { it.copy(confirm = v) } }
    fun setShader(v: ShaderChoice) { prefs.shader = v; _ui.update { it.copy(shader = v) } }
    fun setMenuTheme(v: MenuTheme) { prefs.menuTheme = v; _ui.update { it.copy(menuTheme = v) } }
    fun setDryRun(v: Boolean) = _ui.update { it.copy(dryRun = v) }
    fun setAllowDebloat(v: Boolean) { prefs.allowDebloat = v; _ui.update { it.copy(allowDebloat = v) } }
    fun setApplyUnverified(v: Boolean) { prefs.applyUnverified = v; _ui.update { it.copy(applyUnverified = v) } }
    fun setSharedCoresDir(v: Boolean) { prefs.sharedCoresDir = v; _ui.update { it.copy(sharedCoresDir = v) } }
    fun pickProfile(id: String) {
        prefs.manualProfileId = id
        _ui.update { s ->
            val p = s.profiles.firstOrNull { it.id == id }
            s.copy(manualProfileId = id, allowDebloat = prefs.allowDebloat ?: (p?.allowDebloatDefault ?: false))
        }
    }
    fun clearManualProfile() {
        prefs.manualProfileId = null
        _ui.update { s -> s.copy(manualProfileId = null, allowDebloat = prefs.allowDebloat ?: (s.detected?.allowDebloatDefault ?: false)) }
    }
    val githubToken get() = prefs.githubToken
    fun setGithubToken(v: String) { prefs.githubToken = v }
    val profilesUrl get() = prefs.profilesUrl
    fun setProfilesUrl(v: String) { prefs.profilesUrl = v }
    val turnipRepo get() = prefs.turnipRepo
    fun setTurnipRepo(v: String) { prefs.turnipRepo = v }
    val turnipRegex get() = prefs.turnipRegex
    fun setTurnipRegex(v: String) { prefs.turnipRegex = v }

    fun refreshProfiles() = viewModelScope.launch {
        val url = prefs.profilesUrl
        if (url.isBlank()) { say("Aucune URL de profils configurée (Réglages)."); return@launch }
        profileRepo.refresh(http, url)
            .onSuccess { n ->
                val profiles = profileRepo.load()
                _ui.update { it.copy(profiles = profiles, detected = DeviceProfileDetector.detect(profiles, it.info), message = "$n profil(s) chargé(s).") }
            }
            .onFailure { e -> say("Profils non actualisés : ${e.message}") }
    }

    private fun say(m: String) = _ui.update { it.copy(message = m) }
    private fun requireReady(): Boolean {
        refreshShizuku()
        if (_ui.value.shizuku != ShizukuShell.State.READY) { say("Shizuku n'est pas prêt : suis les 3 étapes « Accès privilégié » en haut de l'Accueil."); return false }
        return true
    }

    private fun lines(r: List<app.odinsetup.booster.StepResult>) = r.map { LogLine((if (it.ok) "OK  " else "ÉCHEC  ") + it.label + (if (!it.ok && it.detail.isNotBlank()) " : ${it.detail}" else ""), !it.ok) }

    // --- Booster ------------------------------------------------------------------------------
    private fun booster() = Booster(shizuku, store, _ui.value.active?.refreshHz ?: 120f)

    private fun launchBoost(block: suspend () -> List<LogLine>) {
        if (job?.isActive == true || !requireReady()) return
        job = viewModelScope.launch {
            try { val l = block(); _ui.update { it.copy(boosterLines = l) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _ui.update { it.copy(boosterLines = listOf(LogLine("Erreur : ${e.message}", true))) } }
        }
    }

    fun boostNow() = launchBoost {
        val pkgs = catalogRepo.load().entries.flatMap { it.packageCandidates }.filter { p ->
            runCatching { @Suppress("DEPRECATION") getApplication<Application>().packageManager.getPackageInfo(p, 0) }.isSuccess
        }
        lines(booster().applyBoost(pkgs))
    }
    fun restoreOriginal() = launchBoost { lines(booster().restore()) }
    fun killRam() = launchBoost { lines(listOf(booster().killBackground())) }
    fun setDebloat(pkg: String, frozen: Boolean) = launchBoost {
        if (!_ui.value.allowDebloat) listOf(LogLine("Debloat désactivé (allow_debloat = false).", true))
        else lines(listOf(if (frozen) booster().disable(pkg) else booster().enable(pkg)))
    }
    fun restoreConfigBackups() = launchBoost {
        val inj = ConfigInjector(shizuku, File(getApplication<Application>().cacheDir, "inject"))
        inj.restoreBackups(ProfileBuilder.build(_ui.value.choices)).map { LogLine("${it.target} : ${it.message}", !it.ok) }
    }
    val debloatItems get() = DebloatCatalog.items

    // --- Auto-setup ---------------------------------------------------------------------------
    fun runAutoSetup() {
        if (job?.isActive == true || !requireReady()) return
        val s = _ui.value
        _ui.update { it.copy(running = true, log = emptyList(), progress = 0f, romPlan = null, stepTitle = "Préparation…", message = null) }
        job = viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val entries = catalogRepo.load().entries
                val work = File(ctx.cacheDir, "setup").apply { mkdirs() }
                val manager = FullAutoSetupManager(
                    shell = shizuku,
                    booster = Booster(shizuku, store, s.active?.refreshHz ?: 120f),
                    catalog = entries,
                    resolver = ReleaseResolver(http, android.os.Build.SUPPORTED_ABIS.toList()),
                    downloader = downloader,
                    installer = ShizukuApkInstaller(shizuku),
                    pm = ctx.packageManager,
                    injector = ConfigInjector(shizuku, work),
                    romOrganizer = RomOrganizer(shizuku),
                    coreInstaller = RetroArchCoreInstaller(shizuku, downloader, work),
                    turnip = TurnipFetcher(http, downloader, shizuku),
                    packageNameOf = { ApkDownloader.packageNameOf(ctx.packageManager, it) },
                )
                val opts = SetupOptions(
                    dryRun = s.dryRun, applyUnverifiedKeys = s.applyUnverified, choices = s.choices,
                    allowDebloat = s.allowDebloat, refreshHz = s.active?.refreshHz ?: 120f,
                    retroArchSharedCoresDir = s.sharedCoresDir, useTurnip = s.active?.useTurnip ?: true,
                    turnipRepo = prefs.turnipRepo, turnipNameRegex = prefs.turnipRegex,
                )
                manager.run(opts).collect { ev ->
                    when (ev) {
                        is SetupEvent.StepStarted -> _ui.update { it.copy(stepTitle = "Étape ${ev.index}/${ev.total} : ${ev.title}", log = it.log + LogLine("▶ ${ev.title}", false)) }
                        is SetupEvent.Log -> _ui.update { it.copy(log = it.log + LogLine(ev.text, ev.error)) }
                        is SetupEvent.Progress -> _ui.update { it.copy(progress = ev.fraction) }
                        is SetupEvent.RomPlanReady -> _ui.update { it.copy(romPlan = ev.plan) }
                        is SetupEvent.Finished -> _ui.update { it.copy(message = "Terminé : ${ev.okSteps} étape(s) OK, ${ev.failedSteps} avec erreur(s).") }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(log = it.log + LogLine("Erreur : ${e.message}", true)) }
            } finally {
                _ui.update { it.copy(running = false) }
            }
        }
    }

    fun cancelAutoSetup() { job?.cancel() }

    fun confirmRomMove() {
        val plan = _ui.value.romPlan ?: return
        if (!requireReady()) return
        viewModelScope.launch {
            val rep = RomOrganizer(shizuku).execute(plan, confirmed = true)
            _ui.update { it.copy(romPlan = null, log = it.log + rep.map { r -> LogLine(r, r.startsWith("échec")) }) }
        }
    }
    fun dismissRomPlan() = _ui.update { it.copy(romPlan = null, log = it.log + LogLine("Tri des ROMs : rien déplacé.", false)) }
    fun undoRomMove() {
        if (!requireReady()) return
        viewModelScope.launch {
            val rep = RomOrganizer(shizuku).undo()
            _ui.update { it.copy(log = it.log + rep.map { r -> LogLine(r, r.startsWith("échec")) }.ifEmpty { listOf(LogLine("Rien à annuler.", false)) }) }
        }
    }
}
