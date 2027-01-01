package app.odinsetup.app.logic

import kotlinx.coroutines.withContext
import app.odinsetup.app.*
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.booster.Cmd
import app.odinsetup.library.Game
import app.odinsetup.library.GameFiles
import app.odinsetup.library.Rename
import app.odinsetup.library.RomCheck
import app.odinsetup.library.RomQuarantine
import app.odinsetup.library.RomRenamer
import app.odinsetup.library.UnreadFile
import app.odinsetup.util.attempt
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Supprimer, mettre à la corbeille, isoler, ranger et renommer des jeux. */
class CleanupFeature(vm: AppViewModel) : Feature(vm) {
    internal val renamer by lazy { RomRenamer(shizuku, File(context.filesDir, "last_rename.log")) }

    internal val quarantine by lazy { RomQuarantine(shizuku, File(context.filesDir, "last_quarantine.log")) }

    private fun brokenGames(): List<Game> {
        val s = state.value
        return vm.library.allGames().filter { s.romChecks[it.path] is RomCheck.Broken }
    }

    internal val trashBin by lazy { RomQuarantine(shizuku, File(context.filesDir, "trash.log"), RomQuarantine.TRASH) }

    fun askDelete(games: List<Game>) {
        // Les applis de « Ports & Natif » ne sont pas des fichiers : elles se désinstallent depuis « Mes applis ».
        val files = games.filter { it.system != RomSystems.PORTS }
        if (files.isEmpty()) { state.update { it.copy(libraryMsg = "Une appli de « Ports & Natif » se désinstalle dans Découvrir › Mes applis.") }; return }
        if (state.value.libraryBusy || !requireReady()) return
        val busy = state.value.openGames.values.any { p -> files.any { it.path == p } }
        state.update { it.copy(deleteAsk = DeleteAsk(files, open = busy)) }
        scope.launch(Dispatchers.IO) {
            val tool = GameFiles(shizuku)
            val parts = attempt { tool.of(files).values }.getOrDefault(emptyList())
            val size = attempt { tool.size(parts) }.getOrNull()
            state.update { u -> u.deleteAsk?.takeIf { it.games == files }?.let { a -> u.copy(deleteAsk = a.copy(size = size, files = parts.sumOf { it.all.size })) } ?: u }
        }
    }

    fun cancelDelete() = state.update { it.copy(deleteAsk = null) }

    /** [forGood] faux : dans la corbeille, d'où tout peut revenir. Vrai : effacé, la place est libérée tout de suite. */
    fun confirmDelete(forGood: Boolean) {
        val games = state.value.deleteAsk?.games ?: return
        if (state.value.libraryBusy || !requireReady()) return
        state.update { it.copy(deleteAsk = null, libraryBusy = true) }
        scope.launch(Dispatchers.IO) {
            val done = attempt { if (forGood) quarantine.delete(games) else trashBin.isolate(games, state.value.romsRoot) }.getOrDefault(emptyList())
            val paths = done.map { it.path }.toSet()
            if (forGood) forget(paths)
            val left = games.size - done.size
            state.update {
                it.copy(
                    libraryBusy = false, library = it.library.filter { g -> g.path !in paths }, aside = it.aside.filter { g -> g.path !in paths }, trash = trashBin.stored(), trashSize = null,
                    libraryMsg = (if (forGood) nb(done.size, "jeu supprimé.", "jeux supprimés.") else nb(done.size, "jeu", "jeux") + " dans la corbeille : outils de la liste › Corbeille pour les remettre ou libérer la place.") +
                        if (left > 0) " $left n'ont pas pu l'être (fichier protégé ou déjà parti)." else "",
                )
            }
            vm.library.rescanKeepingMessage()
        }
    }

    fun showTrash(open: Boolean) {
        state.update { it.copy(trashOpen = open) }
        if (open) scope.launch(Dispatchers.IO) {
            val stored = trashBin.stored()
            state.update { it.copy(trash = stored) }
            if (stored.isNotEmpty()) { val size = attempt { trashBin.size() }.getOrNull(); state.update { it.copy(trashSize = size) } }
        }
    }

    /** Remet des jeux de la corbeille à leur place ([only] null : tous). */
    fun restoreTrash(only: Set<String>? = null) {
        if (state.value.libraryBusy || !requireReady()) return
        state.update { it.copy(libraryBusy = true) }
        scope.launch(Dispatchers.IO) {
            val n = attempt { trashBin.restore(only) }.getOrDefault(0)
            state.update { it.copy(libraryBusy = false, trash = trashBin.stored(), trashSize = null, trashOpen = trashBin.canUndo(), libraryMsg = nb(n, "jeu remis à sa place.", "jeux remis à leur place.")) }
            vm.library.rescanKeepingMessage()
        }
    }

    fun emptyTrash() {
        if (state.value.libraryBusy || !requireReady()) return
        state.update { it.copy(libraryBusy = true) }
        scope.launch(Dispatchers.IO) {
            val gone = attempt { trashBin.empty(state.value.romsRoot) }.getOrDefault(emptyList())
            forget(gone)
            state.update { it.copy(libraryBusy = false, trash = trashBin.stored(), trashSize = null, trashOpen = trashBin.canUndo(), libraryMsg = "Corbeille vidée : " + nb(gone.size, "jeu effacé.", "jeux effacés.")) }
        }
    }

    /** Un jeu effacé pour de bon sort des listes de l'utilisateur. Son temps de jeu reste compté : il fait partie de l'historique. */
    private suspend fun forget(paths: Collection<String>) = withContext(Dispatchers.Main) {
        val gone = paths.toSet()
        if (gone.isEmpty()) return@withContext
        prefs.favorites = prefs.favorites - gone; prefs.recents = prefs.recents.filter { it !in gone }; prefs.finished = prefs.finished - gone
        prefs.aside = prefs.aside - gone; prefs.problems = prefs.problems - gone
        prefs.collections = prefs.collections.mapValues { e -> e.value.filter { it !in gone } }
        val hb = state.value.hbInstalled.filterValues { it !in gone }; val pt = state.value.patched - gone; val emu = state.value.gameEmu - gone
        if (hb.size != state.value.hbInstalled.size) saveMap("homebrew", hb)
        if (pt.size != state.value.patched.size) saveMap("patched", pt)
        if (emu.size != state.value.gameEmu.size) saveMap("game_emu", emu)
        state.update {
            it.copy(favorites = prefs.favorites, recents = prefs.recents, finished = prefs.finished, collections = prefs.collections, problems = prefs.problems, hbInstalled = hb, patched = pt, gameEmu = emu)
        }
    }

    /** Range un fichier trouvé dans le dossier d'une autre console à sa vraie place (rien n'est écrasé). */
    fun moveUnread(f: UnreadFile) {
        val target = f.target ?: return
        val dest = "${romDir(target)}/${f.fileName}"
        val q = Cmd::quote
        if (state.value.libraryBusy || !requireReady() || !Cmd.validPath(dest) || !Cmd.validPath(f.path)) return
        state.update { it.copy(libraryBusy = true) }
        scope.launch(Dispatchers.IO) {
            val ok = attempt { shizuku.exec("mkdir -p ${q(dest.substringBeforeLast('/'))} && ([ -e ${q(dest)} ] || mv -n ${q(f.path)} ${q(dest)}); [ -e ${q(f.path)} ] || echo OK").output.contains("OK") }.getOrDefault(false)
            state.update { it.copy(libraryBusy = false, libraryMsg = if (ok) "« ${f.fileName} » est rangé dans ${RomSystems.label(target)}." else "« ${f.fileName} » n'a pas pu être déplacé (un fichier du même nom existe déjà ?).") }
            vm.library.rescanKeepingMessage()
        }
    }

    /** Un fichier illisible part à la corbeille, comme un jeu. */
    fun deleteUnread(f: UnreadFile) {
        val dir = f.path.removePrefix(state.value.romsRoot.trimEnd('/') + "/").substringBefore('/')
        askDelete(listOf(Game(f.path, f.system, "${state.value.romsRoot.trimEnd('/')}/$dir")))
    }

    fun askDeleteBroken(ask: Boolean) { state.update { it.copy(romDeleteConfirm = ask) } }

    fun isolateBroken() {
        if (state.value.libraryBusy || !requireReady()) return
        val games = brokenGames(); if (games.isEmpty()) return
        state.update { it.copy(libraryBusy = true, romReportOpen = false) }
        scope.launch(Dispatchers.IO) {
            val n = attempt { quarantine.isolate(games, state.value.romsRoot).size }.getOrDefault(0)
            state.update { it.copy(libraryBusy = false, canRestoreRoms = quarantine.canUndo(), libraryMsg = "$n ROM(s) abîmée(s) isolée(s) dans « ${RomQuarantine.FOLDER} » (dans ton dossier de jeux). « Remettre les ROMs isolées » les replace.") }
            vm.library.rescanKeepingMessage()
        }
    }

    fun deleteBroken() {
        if (state.value.libraryBusy || !requireReady()) return
        val games = brokenGames(); if (games.isEmpty()) return
        state.update { it.copy(libraryBusy = true, romReportOpen = false, romDeleteConfirm = false) }
        scope.launch(Dispatchers.IO) {
            val gone = attempt { quarantine.delete(games) }.getOrDefault(emptyList())
            val n = gone.size
            forget(gone.map { it.path })
            state.update { it.copy(libraryBusy = false, libraryMsg = "$n ROM(s) abîmée(s) supprimée(s).") }
            vm.library.rescanKeepingMessage()
        }
    }

    fun restoreIsolated() {
        if (state.value.libraryBusy || !requireReady()) return
        state.update { it.copy(libraryBusy = true) }
        scope.launch(Dispatchers.IO) {
            val n = attempt { quarantine.restore() }.getOrDefault(0)
            state.update { it.copy(libraryBusy = false, canRestoreRoms = false, libraryMsg = "$n ROM(s) remise(s) à leur place.") }
            vm.library.rescanKeepingMessage()
        }
    }

    fun openRomReport(open: Boolean) { state.update { it.copy(romReportOpen = open) } }

    /** Prépare le renommage des jeux d'après leur jaquette ; rien n'est fait avant confirmation. */
    fun planRename() {
        if (state.value.libraryBusy || !requireReady()) return
        state.update { it.copy(libraryBusy = true, libraryMsg = null) }
        scope.launch(Dispatchers.IO) {
            try {
                val s = state.value
                val siblings = renamer.siblings(s.library)
                val plan = RomRenamer.plan(s.library, s.covers, siblings, siblings.toSet(), renamer.sheets(siblings))
                state.update {
                    if (plan.games.isEmpty()) it.copy(libraryMsg = "Rien à renommer : les noms correspondent déjà aux jaquettes trouvées" +
                        (if (plan.skippedDiscs > 0) " (${plan.skippedDiscs} jeu(x) sur disque laissés tels quels : feuille illisible)." else "."))
                    else it.copy(renamePlan = plan)
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                state.update { it.copy(libraryMsg = "Erreur : ${e.message}") }
            } finally { state.update { it.copy(libraryBusy = false) } }
        }
    }

    fun cancelRename() = state.update { it.copy(renamePlan = null) }

    fun confirmRename() {
        val plan = state.value.renamePlan ?: return
        state.update { it.copy(renamePlan = null, libraryBusy = true) }
        scope.launch(Dispatchers.IO) {
            val n = attempt { renamer.apply(plan, File(context.cacheDir, "rename")) }.getOrDefault(0)
            state.update { it.copy(libraryBusy = false, libraryMsg = "$n jeu(x) renommé(s), ${plan.companions.size} sauvegarde(s) suivie(s). « Annuler le renommage » remet les anciens noms.") }
            vm.library.rescanKeepingMessage(plan.games)
        }
    }

    fun undoRename() {
        if (state.value.libraryBusy || !requireReady()) return
        state.update { it.copy(libraryBusy = true) }
        scope.launch(Dispatchers.IO) {
            // Les noms qu'on va remettre : images, favoris et récents feront le chemin inverse.
            val back = attempt { renamer.lastMoves().map { Rename(it.to, it.from) } }.getOrDefault(emptyList())
            val n = attempt { renamer.undo() }.getOrDefault(0)
            state.update { it.copy(libraryBusy = false, libraryMsg = "$n fichier(s) remis à leur ancien nom.") }
            vm.library.rescanKeepingMessage(back)
        }
    }
}
