package app.odinsetup.catalog

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class AppStatus { NOT_INSTALLED, INSTALLED_UNCHECKED, UP_TO_DATE, UPDATE_AVAILABLE, VERSION_DIFFERS }

data class ItemUi(
    val entry: CatalogEntry,
    val installedVersion: String? = null,
    val remote: ResolvedRelease? = null,
    val error: String? = null,
    val checking: Boolean = false,
    val progress: Float? = null,
    val step: String? = null,
) {
    val status: AppStatus
        get() = when {
            installedVersion == null -> AppStatus.NOT_INSTALLED
            remote == null -> AppStatus.INSTALLED_UNCHECKED
            else -> when (InstalledTags.state(entry.id, installedVersion, remote.version)) {
                UpdateState.UP_TO_DATE -> AppStatus.UP_TO_DATE
                UpdateState.UPDATE_AVAILABLE -> AppStatus.UPDATE_AVAILABLE
                UpdateState.DIFFERENT_UNKNOWN_ORDER -> AppStatus.VERSION_DIFFERS
            }
        }
}

data class CatalogUiState(
    val items: List<ItemUi> = emptyList(),
    val filter: ConsoleGroup? = null,
    val selected: Set<String> = emptySet(),
    val refreshing: Boolean = false,
    val installing: Boolean = false,
    val origin: CatalogRepository.Origin? = null,
    val updatedAtMillis: Long? = null,
    val message: String? = null,
) {
    val visible: List<ItemUi> get() = items.filter { it.entry.installable && (filter == null || it.entry.group == filter) }
}

class CatalogViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("odinsetup", 0).also { CatalogExtras.bind(it) }
    private val client = Http.defaultClient(app.cacheDir)
    private val http = Http(client) { prefs.getString("github_token", null) }
    private val repo = CatalogRepository(app, http)
    private val abis = Build.SUPPORTED_ABIS.toList()
    private val resolver = ReleaseResolver(http, abis)
    private val downloader = ApkDownloader(client, app.cacheDir)
    private val installer = SessionInstaller(app)
    private val pm: PackageManager = app.packageManager

    private val _state = MutableStateFlow(CatalogUiState())
    val state: StateFlow<CatalogUiState> = _state.asStateFlow()
    private var installJob: Job? = null

    init { viewModelScope.launch { load() } }

    fun setGithubToken(token: String) { prefs.edit().putString("github_token", token.trim()).apply() }

    private fun versionOf(entry: CatalogEntry): String? = entry.packageCandidates.firstNotNullOfOrNull { p ->
        runCatching { @Suppress("DEPRECATION") pm.getPackageInfo(p, 0).versionName }.getOrNull()
    }

    private fun patch(id: String, f: (ItemUi) -> ItemUi) =
        _state.update { s -> s.copy(items = s.items.map { if (it.entry.id == id) f(it) else it }) }

    private suspend fun load() {
        val loaded = repo.load()
        publish(loaded)
        checkInstalled()
    }

    private fun publish(l: CatalogRepository.Loaded) = _state.update {
        it.copy(
            items = l.entries.map { e -> ItemUi(e, installedVersion = versionOf(e)) },
            origin = l.origin, updatedAtMillis = l.updatedAtMillis, selected = emptySet(),
        )
    }

    /** Bouton « Actualiser le catalogue ». */
    fun refreshCatalog() = viewModelScope.launch {
        _state.update { it.copy(refreshing = true, message = null) }
        repo.refresh()
            .onSuccess { publish(it); _state.update { s -> s.copy(message = "Catalogue à jour (${it.entries.size} apps).") } }
            .onFailure { e -> _state.update { it.copy(message = "Actualisation impossible : ${e.message}. Catalogue précédent conservé.") } }
        _state.update { it.copy(refreshing = false) }
        checkInstalled()
    }

    /** Vérifie les mises à jour des seules apps installées (limite l'usage de l'API GitHub). */
    fun checkInstalled() = viewModelScope.launch {
        val gate = Semaphore(3)
        _state.value.items.filter { it.installedVersion != null && it.entry.installable }.map { item ->
            async {
                gate.withPermit {
                    patch(item.entry.id) { it.copy(checking = true, error = null) }
                    runCatching { resolver.resolve(item.entry) }
                        .onSuccess { r -> patch(item.entry.id) { it.copy(remote = r, checking = false) } }
                        .onFailure { e -> patch(item.entry.id) { it.copy(error = e.message, checking = false) } }
                }
            }
        }.awaitAll()
    }

    fun setFilter(g: ConsoleGroup?) = _state.update { it.copy(filter = g) }

    fun toggle(id: String) = _state.update {
        it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id)
    }

    /** Preset « Pack Complet Odin 2 Portal » : sélectionne ce qui manque ou a une mise à jour. */
    fun selectPreset(ids: List<String> = CatalogExtras.fullPortal) = _state.update { s ->
        val wanted = ids.filter { id -> s.items.any { it.entry.id == id && it.entry.installable } }
        // Seulement ce qui manque ou a une vraie mise à jour : une appli déjà installée (version à jour ou non comparable) n'est jamais re-sélectionnée.
        val todo = wanted.filter { id -> s.items.first { it.entry.id == id }.status.let { st -> st == AppStatus.NOT_INSTALLED || st == AppStatus.UPDATE_AVAILABLE } }.toSet()
        s.copy(selected = todo, message = if (todo.isEmpty()) "Tout ce preset est déjà installé." else "${todo.size} appli(s) à installer : vérifie la liste puis appuie sur Installer.")
    }

    fun installSelected() {
        if (installJob?.isActive == true) return
        installJob = viewModelScope.launch {
            _state.update { it.copy(installing = true, message = null) }
            // Une appli à la fois : on installe la première de la sélection, les autres restent cochées pour l'appui suivant.
            val ids = _state.value.selected.toList().take(1)
            var ok = 0
            for (id in ids) {
                val item = _state.value.items.firstOrNull { it.entry.id == id } ?: continue
                try {
                    patch(id) { it.copy(step = "Recherche de la version…", error = null) }
                    val rel = item.remote ?: resolver.resolve(item.entry).also { r -> patch(id) { it.copy(remote = r) } }
                    patch(id) { it.copy(step = "Téléchargement ${rel.version}", progress = 0f) }
                    val all = _state.value.items.map { it.entry }
                    val (apk, pkg) = downloader.downloadMatching(
                        rel, "${item.entry.id}-${rel.version}.apk",
                        { f -> ApkDownloader.packageNameOf(pm, f) }, { p -> p != null && item.entry.acceptsPackage(p, all) },
                    ) { p -> patch(id) { it.copy(progress = p) } }
                    if (apk == null) {
                        patch(id) { it.copy(error = "APK refusé : paquet inattendu ($pkg).", step = null, progress = null) }
                        RecentErrors.add("${item.entry.name} : APK refusé, paquet inattendu ($pkg)")
                        continue
                    }
                    patch(id) { it.copy(step = "Installation (confirme à l'écran)", progress = null) }
                    when (val r = installer.install(apk)) {
                        InstallResult.Success -> {
                            ok++
                            InstalledTags.mark(id, versionOf(item.entry), rel.version)
                            patch(id) { it.copy(installedVersion = versionOf(it.entry), step = null) }
                        }
                        InstallResult.Cancelled -> { patch(id) { it.copy(error = "Installation annulée.", step = null) }; RecentErrors.add("${item.entry.name} : installation annulée") }
                        is InstallResult.Failure -> {
                            // HyperOS / MIUI : message clair sur l'option à activer, au lieu du code d'erreur brut.
                            val msg = if (app.odinsetup.autosetup.FallbackApkInstaller.isUserRestricted(r.message))
                                "Xiaomi a bloqué l'installation. Active « Installer via USB » et « Débogage USB (paramètres de sécurité) » dans Options pour les développeurs, puis réessaie."
                            else r.message
                            patch(id) { it.copy(error = msg, step = null) }; RecentErrors.add("${item.entry.name} : ${r.message}")
                        }
                    }
                    apk.delete()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    patch(id) { it.copy(error = e.message, step = null, progress = null) }
                    RecentErrors.add("${item.entry.name} : ${e.message}")
                }
            }
            _state.update { st ->
                val left = st.selected - ids.toSet()
                st.copy(installing = false, selected = left, message = (if (ok > 0) "Installé. " else "Non installé (voir l'erreur). ") +
                    if (left.isEmpty()) "Terminé." else "${left.size} restante(s) : appuie sur Installer pour la suivante.")
            }
        }
    }

    /** Arrête la file : l'appli en cours est abandonnée, celles déjà installées restent. */
    fun cancelInstall() {
        val job = installJob ?: return
        job.cancel()
        _state.update { s ->
            s.copy(installing = false, message = "Installation arrêtée.",
                items = s.items.map { it.copy(step = null, progress = null) })
        }
    }
}
