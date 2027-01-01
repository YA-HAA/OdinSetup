package app.odinsetup.app.logic

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.odinsetup.app.ControllerMonitor
import app.odinsetup.catalog.CatalogExtras
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

/** Point d'entrée des écrans : l'état à afficher ([ui]) et un objet par domaine. La logique est dans les domaines, pas ici. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val core = AppCore(app, viewModelScope)
    val ui: StateFlow<AppUi> = core.state.asStateFlow()

    val settings = SettingsFeature(this)
    val catalogue = CatalogueFeature(this)
    val apps = AppsFeature(this)
    val repos = ReposFeature(this)
    val selfUpdate = SelfUpdateFeature(this)
    val setup = SetupFeature(this)
    val roms = RomsFeature(this)
    val gaming = GamingFeature(this)
    val firstLaunch = FirstLaunchFeature(this)
    val library = LibraryFeature(this)
    val cleanup = CleanupFeature(this)
    val images = ImagesFeature(this)
    val launcher = LauncherFeature(this)
    val cheats = CheatsFeature(this)
    val patches = PatchesFeature(this)
    val homebrew = HomebrewFeature(this)
    val share = ShareFeature(this)
    val atelier = AtelierFeature(this)
    val busy = BusyFeature(this)
    val selfTest = SelfTestFeature(this)
    val diagnostics = DiagnosticsFeature(this)

    private val monitor = ControllerMonitor(app)
    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> core.refreshShizuku() }
    private val binderListener = Shizuku.OnBinderReceivedListener { core.refreshShizuku() }
    private val deadListener = Shizuku.OnBinderDeadListener { core.refreshShizuku() }

    /** Tout ce qui démarre avec l'appli est ici, une fois chaque domaine construit : l'ordre des déclarations ne peut plus faire planter le lancement. */
    init {
        CatalogExtras.bind(app.getSharedPreferences("odinsetup", 0))
        runCatching { repos.adoptOwnRepos() }
        core.installed.start()
        Shizuku.addRequestPermissionResultListener(permListener)
        Shizuku.addBinderReceivedListener(binderListener)
        Shizuku.addBinderDeadListener(deadListener)
        monitor.start()
        viewModelScope.launch { monitor.names.collect { n -> core.state.update { it.copy(controllers = n) } } }
        core.refreshShizuku()
        setup.start()
        catalogue.start()
        busy.start()
        selfTest.restoreHeadsUp()
    }

    override fun onCleared() {
        share.close()
        core.installed.stop()
        Shizuku.removeRequestPermissionResultListener(permListener)
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(deadListener)
        monitor.stop()
    }
}
