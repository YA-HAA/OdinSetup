package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.catalog.AppNotes
import app.odinsetup.catalog.ConsoleMap
import app.odinsetup.catalog.ModCatalog
import app.odinsetup.catalog.PortCatalog
import app.odinsetup.util.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Catalogue des émulateurs, listes de ports et de mods. */
class CatalogueFeature(vm: AppViewModel) : Feature(vm) {
    fun start() {
        scope.launch {
            loadLists()
            loadEmulators()
            // Le catalogue et les listes en ligne se mettent à jour tout seuls (trois jours, un jour) ; hors ligne, la dernière copie reste en place.
            val lists = attempt { listsRepo.refresh() }.getOrDefault(false)
            if (attempt { catalogRepo.refreshIfOld() }.getOrDefault(false) || lists) { publishLists(); loadEmulators() }
            // Nouvelles versions des applis et des ports installés : cherchées seules, deux fois par jour au plus.
            if (System.currentTimeMillis() - prefs.appsCheckedAt > 12L * 3600 * 1000) vm.apps.checkAppUpdates()
        }
    }

    /** Ports et sources de mods : les copies gardées sur l'appareil, sauf si l'appli vient d'être mise à jour (elle en apporte de plus fraîches). */
    private suspend fun loadLists() {
        val ctx = context
        val at = attempt { ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        listsRepo.load(at)
        publishLists()
    }

    private fun publishLists() = state.update { it.copy(ports = PortCatalog.all, mods = ModCatalog.all) }

    /** « Actualiser » : relit le catalogue des émulateurs et les listes de ports et de mods, puis cherche les nouvelles versions. */
    fun refreshCatalog() {
        if (state.value.catalogBusy) return
        state.update { it.copy(catalogBusy = true, catalogMsg = null) }
        scope.launch {
            val lists = attempt { listsRepo.refresh(force = true) }.getOrDefault(false)
            val r = catalogRepo.refresh()
            publishLists()
            loadEmulators()
            state.update { s ->
                s.copy(catalogBusy = false, catalogMsg = when {
                    r.isSuccess -> "Catalogue à jour : ${s.emulators.size} applis."
                    lists -> "Ports et mods à jour. Le catalogue des émulateurs n'a pas répondu : la copie d'avant reste en place."
                    else -> "Pas de réponse : vérifie ta connexion. La copie d'avant reste en place."
                })
            }
            vm.apps.checkAppUpdates()
        }
    }

    /** Relit le catalogue et ce qui est installé, hors du fil d'affichage. */
    internal suspend fun loadEmulators() {
        val (list, at) = withContext(Dispatchers.IO) {
            val loaded = catalogRepo.load()
            val preset = ConsoleMap.odinPortalPreset.toSet()
            core.installed.forget()
            loaded.entries.filter { it.installable }.map {
                EmuChoice(
                    id = it.id, name = it.name, group = it.group, installedVersion = it.packageCandidates.firstNotNullOfOrNull { p -> core.installed.version(p) },
                    recommended = it.id in preset, why = Reco.emulators[it.id] ?: Reco.optional[it.id], packages = it.packageCandidates,
                    url = it.app.url.trimEnd('/').lowercase(), about = AppNotes.of(it.app), page = it.app.url,
                )
            }.sortedWith(compareBy({ it.group.ordinal }, { !it.recommended }, { it.name.lowercase() })) to loaded.updatedAtMillis
        }
        state.update { s -> s.copy(emulators = list, catalogAt = at, selectedEmus = s.selectedEmus.ifEmpty { list.filter { Reco.isRecommendedEmu(it.id, s.active) }.map { it.id }.toSet() }) }
    }

    /** Pareil, dans sa propre tâche : à appeler à la fin d'une opération, même annulée (une tâche annulée ne peut plus rien attendre). */
    internal fun reload() { scope.launch { loadEmulators() } }
}
