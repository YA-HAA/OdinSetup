package app.odinsetup.app.logic

import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Environment
import app.odinsetup.app.DeviceProfileRepository
import app.odinsetup.app.Prefs
import app.odinsetup.app.ShizukuInstaller
import app.odinsetup.app.isShizukuInstalled
import app.odinsetup.autosetup.SetupJournal
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.FileBackupStore
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.catalog.ApkDownloader
import app.odinsetup.catalog.CatalogRepository
import app.odinsetup.catalog.Http
import app.odinsetup.catalog.ListsRepository
import app.odinsetup.library.FileAccess
import app.odinsetup.util.attempt
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Socle commun à tous les domaines : l'état affiché, les réglages gardés, le réseau, Shizuku, et la règle « une seule opération longue à la fois ». */
@OptIn(ExperimentalCoroutinesApi::class)
class AppCore(val context: Application, val scope: CoroutineScope) {
    val prefs = Prefs(context)
    val client = Http.defaultClient(context.cacheDir)
    val http = Http(client) { prefs.githubToken.ifBlank { null } }
    val profileRepo = DeviceProfileRepository(context)
    val catalogRepo = CatalogRepository(context, http)
    val listsRepo = ListsRepository(File(context.filesDir, "listes"), http)
    val downloader = ApkDownloader(client, context.cacheDir)
    val shizuku = ShizukuShell(context)
    val store = FileBackupStore(File(context.filesDir, "booster_backup.json"))
    val journal = SetupJournal(File(context.filesDir, "setup_journal.json"))
    val fileAccess by lazy { FileAccess(shizuku) }
    val installed = InstalledApps(context)

    val state = MutableStateFlow(savedState(context, prefs))

    /** Opération longue en cours (installation, mise à jour, booster…) : une nouvelle ne démarre pas tant qu'elle n'est pas finie. */
    var job: Job? = null

    /** Message affiché en bas de l'écran. */
    fun say(m: String) = state.update { it.copy(message = m) }
    fun clearMessage() = state.update { it.copy(message = null) }

    // ---- Shizuku ----
    fun refreshShizuku() {
        val st = runCatching { shizuku.state() }.getOrDefault(ShizukuShell.State.NOT_RUNNING)
        state.update { it.copy(shizuku = st, shizukuInstalled = isShizukuInstalled(context)) }
    }

    /** Vrai si Shizuku répond ; sinon le dit à l'utilisateur. */
    fun requireReady(): Boolean {
        refreshShizuku()
        if (state.value.shizuku != ShizukuShell.State.READY) { say("Shizuku n'est pas prêt : relance-le, puis réessaie."); return false }
        return true
    }

    fun requestShizukuPermission() { runCatching { shizuku.requestPermission() }; refreshShizuku() }

    fun installShizuku() {
        if (state.value.shizukuDownload != null) return
        state.update { it.copy(shizukuDownload = 0f, message = null) }
        scope.launch {
            val msg = attempt { ShizukuInstaller(context, http, downloader).install { p -> state.update { it.copy(shizukuDownload = p) } } }
                .getOrElse { "Shizuku non installé : ${it.message}. Utilise le bouton « Page GitHub »." }
            state.update { it.copy(shizukuDownload = null, message = msg) }
            refreshShizuku()
        }
    }

    // ---- Applis installées ----
    /** Version de la première de ces applis présente sur l'appareil, demandée à Android à l'instant même. */
    fun versionOf(pkgs: List<String>): String? = pkgs.firstNotNullOfOrNull { installed.versionNow(it) }

    fun launchApp(pkgs: List<String>) {
        pkgs.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }
            ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Ouvre une appli par Shizuku, même quand Android refuse de la lancer d'ici. */
    fun openApp(pkg: String) {
        if (!Cmd.validPackage(pkg)) return
        scope.launch { attempt { shizuku.exec("monkey -p $pkg -c android.intent.category.LAUNCHER 1") } }
    }

    /** Ramène Odin Setup devant, sans le relancer. Dans sa propre tâche : on y compte aussi quand l'opération en cours vient d'être arrêtée. */
    fun comeBack() = openApp(context.packageName)

    // ---- Dossiers ----
    /** Android a-t-il accordé la lecture de tous les fichiers ? (notion absente avant Android 11) */
    fun allFilesGranted(): Boolean = Build.VERSION.SDK_INT >= 30 && runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)

    /** Dossier de jeux d'une console : celui que la bibliothèque utilise déjà, sinon le dossier prévu par l'installation. */
    fun romDir(system: String): String =
        state.value.library.firstOrNull { it.system == system }?.dir ?: "${state.value.romsRoot}/${state.value.destFolders[system] ?: system}"

    /** Images et vidéos téléchargées. */
    fun imagesDir() = File(context.filesDir, "supports_ss")

    private val journalWriter = Dispatchers.IO.limitedParallelism(1)

    /** Écrit un petit journal de diagnostic hors du fil d'affichage, dans l'ordre des appels. Rater une écriture n'a pas de conséquence. */
    fun writeLater(block: () -> Unit) { scope.launch(journalWriter) { attempt { block() } } }

    // ---- Historique et listes gardées ----
    @Synchronized
    fun remember(text: String, error: Boolean = false) {
        val now = (listOf(HistoryLine(System.currentTimeMillis(), text.replace('\t', ' ').replace('\n', ' '), error)) + state.value.history).take(40)
        prefs.setLines("history", now.map { "${it.at}\t${if (it.error) 1 else 0}\t${it.text}" })
        state.update { it.copy(history = now) }
    }

    fun clearHistory() { prefs.setLines("history", emptyList()); state.update { it.copy(history = emptyList()) } }

    fun saveMap(key: String, map: Map<String, String>) = prefs.setLines(key, map.map { it.key + "\t" + it.value })
}

/**
 * Un domaine de l'appli (bibliothèque, lancement, triches…). Il lit et modifie l'état commun, et appelle les autres domaines par [vm].
 * Règle : aucun domaine n'en appelle un autre pendant sa construction ; ce qui doit démarrer avec l'appli part de [AppViewModel].
 */
abstract class Feature(protected val vm: AppViewModel) {
    protected val core: AppCore = vm.core
    protected val context get() = core.context
    protected val scope get() = core.scope
    protected val state get() = core.state
    protected val prefs get() = core.prefs
    protected val client get() = core.client
    protected val http get() = core.http
    protected val profileRepo get() = core.profileRepo
    protected val catalogRepo get() = core.catalogRepo
    protected val listsRepo get() = core.listsRepo
    protected val downloader get() = core.downloader
    protected val shizuku get() = core.shizuku
    protected val store get() = core.store
    protected val journal get() = core.journal
    protected val fileAccess get() = core.fileAccess
    protected var job: Job?
        get() = core.job
        set(v) { core.job = v }

    protected fun say(m: String) = core.say(m)
    protected fun refreshShizuku() = core.refreshShizuku()
    protected fun requireReady() = core.requireReady()
    protected fun versionOf(pkgs: List<String>) = core.versionOf(pkgs)
    protected fun romDir(system: String) = core.romDir(system)
    protected fun imagesDir() = core.imagesDir()
    protected fun remember(text: String, error: Boolean = false) = core.remember(text, error)
    protected fun saveMap(key: String, map: Map<String, String>) = core.saveMap(key, map)
}
