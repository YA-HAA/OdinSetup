package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.autosetup.ConfigInjector
import app.odinsetup.library.CheatBook
import app.odinsetup.library.CheatFiles
import app.odinsetup.library.CheatRepository
import app.odinsetup.library.Game
import app.odinsetup.library.GameLauncher
import app.odinsetup.library.Rename
import app.odinsetup.util.attempt
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Codes de triche des jeux lancés par RetroArch. */
class CheatsFeature(vm: AppViewModel) : Feature(vm) {
    private val cheatRepo by lazy { CheatRepository(http, File(context.filesDir, "triches")) }

    private val cheatFiles by lazy { CheatFiles(shizuku, File(context.cacheDir, "triches")) }

    private var cheatJob: Job? = null

    /** Les codes ne concernent que les jeux que RetroArch lance ici. */
    fun cheatsPossible(game: Game): Boolean = CheatBook.pathFor(game) != null && CheatBook.folder(game.system) != null &&
        vm.launcher.launchCommands(game).firstOrNull()?.let { GameLauncher.packageOf(it) }?.startsWith("com.retroarch") == true

    private fun cheat(f: (CheatUi) -> CheatUi) = state.update { s -> s.copy(cheat = s.cheat?.let(f)) }

    fun openCheats(game: Game) {
        if (!requireReady()) return
        state.update { it.copy(cheat = CheatUi(game)) }
        cheatJob?.cancel()
        cheatJob = scope.launch {
            val book = CheatBook
            val posed = attempt { cheatFiles.read(game) }.getOrNull()
            val name = readMap(prefs, "cheat_lists")[game.path]
            if (posed != null) {
                val list = book.parse(posed); val on = list.filter { it.on }.map { it.index }.toSet()
                cheat { it.copy(text = posed, cheats = list, on = on, saved = on, list = name, savedList = name) }
            }
            val index = attempt { cheatRepo.index(game.system) }.getOrNull()
            val lists = index?.let { book.candidates(game.baseName, it) }.orEmpty()
            cheat { it.copy(lists = lists, busy = false, error = when { posed != null || lists.isNotEmpty() -> null; index == null -> "La base de codes n'a pas répondu. Vérifie ta connexion, puis réessaie."; else -> "Aucun code connu pour ce jeu dans la base de RetroArch." }) }
            if (posed == null) lists.firstOrNull()?.let { pickCheatList(it) }
        }
    }

    fun pickCheatList(name: String) {
        val c = state.value.cheat ?: return
        if (c.list == name && c.cheats.isNotEmpty()) return
        cheat { it.copy(busy = true, error = null) }
        scope.launch {
            val text = attempt { cheatRepo.read(c.game.system, name) }.getOrNull()
            cheat {
                if (text == null) it.copy(busy = false, error = "Cette liste n'a pas pu être lue.")
                // Une autre liste : ses codes n'ont pas les mêmes numéros, on repart de zéro (sauf si c'est celle déjà posée).
                else it.copy(busy = false, list = name, text = text, cheats = CheatBook.parse(text), on = if (name == it.savedList) it.saved else emptySet())
            }
        }
    }

    /** Retire les codes d'un jeu sans ouvrir sa liste. */
    fun removeCheats(game: Game) {
        if (!requireReady()) return
        scope.launch {
            if (!attempt { cheatFiles.remove(game) }.getOrDefault(false)) { say("Le fichier de codes n'a pas pu être retiré."); return@launch }
            saveMap("cheat_lists", readMap(prefs, "cheat_lists") - game.path)
            state.update { it.copy(cheatGames = it.cheatGames - game.path, message = "Codes de triche retirés de « ${game.title} ».") }
        }
    }

    /** Des jeux ont changé de nom : RetroArch cherche les codes sous le nom du fichier, ils sont donc reposés sous le nouveau. */
    internal suspend fun follow(moves: List<Rename>) {
        val known = readMap(prefs, "cheat_lists")
        val mine = moves.filter { it.from in known }
        if (mine.isEmpty()) return
        val now = known.toMutableMap()
        for (m in mine) {
            val new = state.value.library.firstOrNull { it.path == m.from }?.copy(path = m.to) ?: continue
            val old = new.copy(path = m.from)
            val moved = attempt { cheatFiles.read(old)?.let { cheatFiles.write(new, it) && cheatFiles.remove(old) } }.getOrNull() == true
            if (moved) now.remove(m.from)?.let { now[m.to] = it }
        }
        saveMap("cheat_lists", now)
        state.update { it.copy(cheatGames = now.keys) }
    }

    fun toggleCheat(index: Int) = cheat { it.copy(on = if (index in it.on) it.on - index else it.on + index) }

    fun clearCheats() = cheat { it.copy(on = emptySet()) }

    fun closeCheats() { cheatJob?.cancel(); state.update { it.copy(cheat = null) } }

    /** Pose le fichier de codes (ou le retire si aucun n'est allumé) et dit à RetroArch où le lire. */
    fun saveCheats() {
        val c = state.value.cheat ?: return
        if (c.busy || !requireReady()) return
        cheat { it.copy(busy = true, error = null) }
        scope.launch {
            val book = CheatBook
            val error = attempt {
                if (c.on.isEmpty()) { if (cheatFiles.remove(c.game)) null else "Le fichier de codes n'a pas pu être retiré." }
                else {
                    val injector = ConfigInjector(shizuku, File(context.cacheDir, "inject"), journal)
                    val here: (String) -> Boolean = { versionOf(listOf(it)) != null }
                    val preview = injector.applyProfile(listOf(book.target), here, true, dryRun = true).firstOrNull()
                    val needs = preview?.message?.startsWith("(test)") == true
                    // RetroArch réécrit ses réglages en se fermant : on ne les change que lorsqu'il est fermé, sans jamais couper une partie.
                    val open = state.value.openGames.keys.any { it.startsWith("com.retroarch") }
                    when {
                        needs && open -> "Un jeu est encore ouvert dans RetroArch : ferme-le depuis l'accueil (« Encore ouverts »), puis réessaie."
                        preview?.ok == false || preview?.message?.startsWith("config pas encore") == true -> "RetroArch n'a pas encore créé ses réglages : ouvre-le une fois, puis réessaie."
                        else -> {
                            if (needs) {
                                book.target.packages.filter(here).forEach { shizuku.exec("am force-stop $it") }
                                injector.applyProfile(listOf(book.target), here, true, dryRun = false)
                            }
                            if (cheatFiles.write(c.game, book.withEnabled(c.text, c.on))) null else "Le fichier de codes n'a pas pu être écrit."
                        }
                    }
                }
            }.getOrElse { it.message ?: "Enregistrement impossible." }
            if (error == null) {
                saveMap("cheat_lists", if (c.on.isEmpty() || c.list == null) readMap(prefs, "cheat_lists") - c.game.path else readMap(prefs, "cheat_lists") + (c.game.path to c.list))
                state.update { it.copy(cheat = null, cheatGames = readMap(prefs, "cheat_lists").keys, message = if (c.on.isEmpty()) "Codes de triche retirés de « ${c.game.title} »." else "${c.on.size} code(s) de triche prêts : ils s'appliquent au prochain lancement de « ${c.game.title} ».") }
            } else cheat { it.copy(busy = false, error = error) }
        }
    }
}
