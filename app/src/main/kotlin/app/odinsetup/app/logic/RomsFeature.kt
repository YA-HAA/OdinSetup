package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.autosetup.PlannedMove
import app.odinsetup.autosetup.RomOrganizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Rangement des ROMs trouvées sur le stockage. */
class RomsFeature(vm: AppViewModel) : Feature(vm) {
    internal fun organizer(s: AppUi = state.value) = RomOrganizer(shizuku, s.romsRoot, s.biosRoot, journal)

    fun scanRoms() {
        if (!requireReady() || state.value.romBusy != null) return
        val s = state.value
        state.update { it.copy(romBusy = "Recherche…", romPlan = null, romReport = emptyList()) }
        scope.launch {
            try {
                vm.setup.refreshDestFolders()
                val plan = organizer(s).plan(s.scanRoots) { msg, f -> state.update { it.copy(romBusy = msg, romBusyFraction = f) } }
                val choices = plan.items.filter { !it.isBios && it.companionOf == null }.associate { it.path to it.system }
                state.update { it.copy(romPlan = plan, romChoices = choices) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(romReport = listOf(LogLine("Analyse impossible : ${e.message}", true))) }
            } finally {
                state.update { it.copy(romBusy = null, romBusyFraction = null) }
            }
        }
    }

    fun setRomChoice(path: String, system: String?) = state.update { it.copy(romChoices = it.romChoices + (path to system)) }

    fun pendingMoves(): List<PlannedMove> {
        val s = state.value
        val plan = s.romPlan ?: return emptyList()
        return organizer(s).moves(plan, s.romChoices, s.destFolders)
    }

    fun confirmRomMove() {
        val s = state.value
        if (s.romPlan == null || !requireReady() || s.romBusy != null) return
        val moves = pendingMoves()
        scope.launch {
            try {
                journal.addRomRoot(s.romsRoot)
                val rep = organizer(s).execute(moves, confirmed = true) { i, n -> state.update { it.copy(romBusy = "Déplacement $i / $n…", romBusyFraction = if (n == 0) 1f else i / n.toFloat()) } }
                state.update { it.copy(romPlan = null, romReport = rep.map { r -> LogLine(r, r.startsWith("échec")) }) }
            } finally {
                state.update { it.copy(romBusy = null, romBusyFraction = null) }
            }
        }
    }

    fun dismissRomPlan() = state.update { it.copy(romPlan = null, romReport = listOf(LogLine("Tri des ROMs : rien déplacé.", false))) }

    fun undoRomMove() {
        if (!requireReady()) return
        scope.launch {
            val rep = organizer().undo()
            state.update { it.copy(romReport = rep.map { r -> LogLine(r, r.startsWith("échec")) }.ifEmpty { listOf(LogLine("Rien à annuler.", false)) }) }
        }
    }
}
