package app.odinsetup.app.logic

import android.os.Build
import app.odinsetup.app.*
import app.odinsetup.autosetup.ConfigInjector
import app.odinsetup.autosetup.CoreCheck
import app.odinsetup.autosetup.ManualSteps
import app.odinsetup.autosetup.ProfileBuilder
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.library.GameLauncher
import app.odinsetup.library.LibraryScanner
import app.odinsetup.util.attempt
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Premier lancement guidé des émulateurs, étapes à la main, test des cœurs RetroArch. */
class FirstLaunchFeature(vm: AppViewModel) : Feature(vm) {
    private var firstLaunchGate: CompletableDeferred<Unit>? = null

    fun firstLaunchContinue() { firstLaunchGate?.complete(Unit) }

    /** Ouvre RetroArch, Flycast et Eden quelques secondes (ils créent leur config seuls), puis PPSSPP et Azahar un par un (choix de dossier à faire), puis réapplique. */
    fun firstLaunchAll() {
        if (state.value.firstLaunchRunning || state.value.reapplyRunning || job?.isActive == true || !requireReady()) return
        state.update { it.copy(firstLaunchRunning = true, firstLaunchItem = null, firstLaunchWait = null) }
        scope.launch {
            try {
                val auto = listOf("RetroArch" to listOf("com.retroarch.aarch64", "com.retroarch"), "Flycast" to listOf("com.flycast.emulator"), "Eden" to listOf("dev.eden.eden_emulator"))
                val manual = listOf("PPSSPP" to listOf("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold"), "Azahar" to listOf("org.azahar_emu.azahar"))
                val back = "monkey -p app.odinsetup -c android.intent.category.LAUNCHER 1"
                for ((name, pk) in auto) {
                    val pkg = pk.firstOrNull { versionOf(listOf(it)) != null } ?: continue
                    state.update { it.copy(firstLaunchItem = "Ouverture de $name…") }
                    shizuku.exec("monkey -p $pkg -c android.intent.category.LAUNCHER 1")
                    delay(7000)
                    // Retour d'abord (l'émulateur enregistre ses fichiers en quittant l'écran), puis fermeture complète.
                    shizuku.exec(back)
                    delay(1500)
                    vm.launcher.closeApp(pkg)
                }
                for ((name, pk) in manual) {
                    val pkg = pk.firstOrNull { versionOf(listOf(it)) != null } ?: continue
                    state.update { it.copy(firstLaunchItem = "$name est ouvert : choisis ses dossiers, puis ferme-le, le suivant s'ouvrira seul", firstLaunchWait = name) }
                    val gate = CompletableDeferred<Unit>().also { firstLaunchGate = it }
                    shizuku.exec("monkey -p $pkg -c android.intent.category.LAUNCHER 1")
                    // On attend que l'utilisateur ferme l'émulateur (retour à l'accueil ou ailleurs) ; le sélecteur de dossier
                    // et les demandes d'autorisation du système comptent comme « encore dedans ». Bouton « J'ai fini » en secours.
                    val helpers = Regex("permissioncontroller|documentsui|packageinstaller|externalstorage")
                    var seen = false
                    var away = 0
                    val t0 = System.currentTimeMillis()
                    while (!gate.isCompleted && System.currentTimeMillis() - t0 < 15 * 60_000L) {
                        delay(2000)
                        val top = shizuku.exec("dumpsys activity activities 2>/dev/null | grep -E 'topResumedActivity|mResumedActivity' | head -3").output
                        val inside = top.contains(pkg) || helpers.containsMatchIn(top)
                        if (inside) { seen = true; away = 0 } else if (seen) away++ else if (System.currentTimeMillis() - t0 > 25_000L) away = 3
                        if (away >= 3) break
                    }
                    vm.launcher.closeApp(pkg)
                    state.update { it.copy(firstLaunchWait = null) }
                    delay(800)
                }
                shizuku.exec(back)
            } finally {
                firstLaunchGate = null
                state.update { it.copy(firstLaunchRunning = false, firstLaunchItem = null, firstLaunchWait = null) }
            }
            vm.setup.reapplyConfigs()
        }
    }

    fun refreshManualSteps() {
        if (state.value.manualBusy) return
        refreshShizuku()
        state.update { it.copy(manualBusy = true) }
        scope.launch(Dispatchers.IO) {
            try {
                val s = state.value
                val ready = s.shizuku == ShizukuShell.State.READY
                val installed: (String) -> Boolean = { versionOf(listOf(it)) != null }
                val missing = if (!ready) emptyList() else attempt {
                    val folders = vm.roms.organizer().existingFolders()
                    val profile = ProfileBuilder.build(s.choices, romsRoot = s.romsRoot, biosRoot = s.biosRoot, folderNames = folders)
                    ConfigInjector(shizuku, File(context.cacheDir, "inject"), null)
                        .applyProfile(profile, installed, s.applyUnverified, dryRun = true)
                        .filter { it.message.contains(ManualSteps.FIRST_RUN) }
                        .map { l -> l.target to profile.firstOrNull { it.name == l.target }?.packages?.firstOrNull(installed) }
                }.getOrDefault(emptyList())
                val ticked = prefs.manualDone
                val steps = ManualSteps.build(
                    shizuku, ready, installed, missing, prefs.steamGridKey.isNotBlank(),
                    coresVerified = prefs.coresVerified, coresNoGame = prefs.coresNoGame,
                    xiaomi = s.info.manufacturer.contains("xiaomi", true) || android.os.Build.BRAND.orEmpty().lowercase().let { it == "poco" || it == "redmi" || it == "xiaomi" },
                ).map { if (it.done == null && it.id in ticked) it.copy(done = true) else it }
                state.update { it.copy(manualSteps = steps) }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
            } finally { state.update { it.copy(manualBusy = false) } }
        }
    }

    /**
     * Lance chaque cœur RetroArch seul, sans jeu, et lit son journal : chargé = vérifié, absent = à installer.
     * RetroArch passe un instant à l'écran ; l'appli revient ensuite d'elle-même.
     */
    fun testCores() {
        val ra = listOf("com.retroarch.aarch64", "com.retroarch").firstOrNull { versionOf(listOf(it)) != null } ?: return
        if (state.value.coresTest != null || !requireReady()) return
        state.update { it.copy(coresTest = "préparation…", coresFraction = 0f, coresReport = emptyList()) }
        scope.launch {
            val ctx = context
            val report = StringBuilder()
            try {
                val cores = CoreCheck.coreFiles(shizuku.exec("ls /storage/emulated/0/RetroArch/cores 2>/dev/null").output)
                var games = state.value.library
                if (games.isEmpty()) games = LibraryScanner(shizuku, state.value.romsRoot).scan()
                val cfgDir = "/storage/emulated/0/Android/data/$ra/files"
                val ok = mutableSetOf<String>(); val noGame = mutableSetOf<String>()
                val lines = mutableListOf<String>()
                // Échauffement : le premier lancement de RetroArch (démarrage à froid) se bloque souvent plus de 15 s sur Xiaomi et faussait le premier cœur.
                state.update { it.copy(coresTest = "préparation de RetroArch…") }
                shizuku.exec("am force-stop $ra; monkey -p $ra -c android.intent.category.LAUNCHER 1")
                delay(9000)
                cores.forEachIndexed { i, core ->
                    val label = core.removeSuffix("_libretro_android.so")
                    state.update { it.copy(coresTest = "$label (${i + 1}/${cores.size})", coresFraction = i / cores.size.toFloat()) }
                    val game = games.firstOrNull { GameLauncher.cores[it.system] == label }
                    if (game == null) {
                        // Pas de jeu pour ce cœur : repli sur un fichier factice. Seuls certains cœurs écrivent alors « Libretro path ».
                        shizuku.exec("printf 'odinsetup' > /storage/emulated/0/RetroArch/odinsetup-test.bin; am force-stop $ra; logcat -c 2>/dev/null")
                        shizuku.exec(
                            "am start -n $ra/com.retroarch.browser.retroactivity.RetroActivityFuture --activity-clear-task --activity-clear-top " +
                                "-e ROM /storage/emulated/0/RetroArch/odinsetup-test.bin -e LIBRETRO /data/data/$ra/cores/$core -e CONFIGFILE $cfgDir/retroarch.cfg " +
                                "-e DATADIR /data/data/$ra -e SDCARD /storage/emulated/0 -e EXTERNAL $cfgDir",
                        )
                        delay(4500)
                        val l2 = shizuku.exec("logcat -d -t 4000 2>/dev/null | grep -i -E 'RetroArch|libretro|dlopen' | tail -n 40").output
                        shizuku.exec("rm -f /storage/emulated/0/RetroArch/odinsetup-test.bin")
                        if (CoreCheck.classify(l2) == true) {
                            ok += core; lines += "✓ $label : chargé (test sans jeu)"; report.appendLine("$core → chargé (fichier factice)")
                        } else {
                            noGame += core; lines += "– $label : aucun jeu de ce type dans ta bibliothèque, impossible à tester"; report.appendLine("$core → sans jeu")
                        }
                        state.update { it.copy(coresReport = lines.toList()) }
                        return@forEachIndexed
                    }
                    val cmd = GameLauncher.commands(game) { it == ra }.firstOrNull()
                    if (cmd == null) { lines += "✗ $label : lancement impossible"; state.update { it.copy(coresReport = lines.toList()) }; return@forEachIndexed }
                    var inHistory = false
                    var log = ""
                    var verdict = false
                    // Trois essais : RetroArch peut se bloquer un instant au démarrage (déjà vu sur Xiaomi) sans que le cœur soit en cause.
                    for (attempt in 1..3) {
                    shizuku.exec("am force-stop $ra"); shizuku.exec("logcat -c 2>/dev/null")
                    shizuku.exec("touch /data/local/tmp/odinsetup-core-mark")
                    delay(1100)
                    shizuku.exec(cmd)
                    // Jeux zippés ou lourds : RetroArch met du temps à écrire son historique. On sonde jusqu'à 22 s.
                    for (t in 1..11) {
                        delay(2000)
                        val hist = shizuku.exec(
                            "for f in $(find /storage/emulated/0/RetroArch $cfgDir -maxdepth 4 -name 'content_history.lpl' -newer /data/local/tmp/odinsetup-core-mark 2>/dev/null); do cat \"\$f\"; done",
                        ).output
                        inHistory = hist.contains(core) && hist.contains(game.fileName.take(40))
                        log = shizuku.exec("logcat -d -t 6000 2>/dev/null | grep -i -E 'RetroArch|libretro|dlopen' | tail -n 40").output
                        if (inHistory || CoreCheck.classify(log) != null) break
                    }
                    verdict = inHistory || CoreCheck.classify(log) == true
                    if (verdict) break
                    }
                    if (verdict) ok += core
                    lines += if (verdict) "✓ $label : chargé (${game.title.take(28)})" else "✗ $label : pas chargé (à installer dans RetroArch)"
                    state.update { it.copy(coresReport = lines.toList()) }
                    report.appendLine("$core → ${if (verdict) "chargé" else "non chargé"} (jeu : ${game.system}${if (inHistory) ", historique" else ""})")
                    if (!verdict) report.appendLine(log.lines().takeLast(8).joinToString("\n") { "    " + it.take(170) })
                }
                vm.launcher.closeApp(ra); shizuku.exec("rm -f /data/local/tmp/odinsetup-core-mark")
                // Seuls les cœurs testés comptent : un cœur supprimé du dossier sort de la liste.
                // Un cœur vérifié une fois reste vérifié (il est installé dans RetroArch) : RetroArch se bloque au hasard sur Xiaomi,
                // un échec isolé ne doit pas effacer un succès précédent. « Marquer à refaire » remet tout à zéro.
                prefs.coresVerified = ok + prefs.coresVerified.filter { it in cores }
                prefs.coresNoGame = noGame
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                report.appendLine("Erreur : ${e.message}")
            } finally {
                attempt { File(ctx.filesDir, "last_core_test.log").writeText(report.toString()) }
                core.comeBack()
                state.update { it.copy(coresTest = null, coresFraction = 1f) }
                refreshManualSteps()
            }
        }
    }

    /** Coche ou décoche une étape que l'appli ne sait pas vérifier elle-même. */
    fun toggleManualStep(id: String) {
        // Les cœurs sont vérifiés par l'appli : « à refaire » efface ce qu'elle a vérifié, sinon l'étape resterait verte.
        if (id == "retroarch-coeurs" && state.value.manualSteps.firstOrNull { it.id == id }?.done == true) {
            prefs.coresVerified = emptySet(); prefs.coresNoGame = emptySet()
            state.update { it.copy(coresReport = emptyList()) }
            refreshManualSteps(); return
        }
        val now = prefs.manualDone
        prefs.manualDone = if (id in now) now - id else now + id
        refreshManualSteps()
    }
}
