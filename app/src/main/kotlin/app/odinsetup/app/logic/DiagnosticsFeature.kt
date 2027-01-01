package app.odinsetup.app.logic

import android.os.Build
import app.odinsetup.app.*
import app.odinsetup.autosetup.DiagApp
import app.odinsetup.autosetup.DiagnosticUploader
import app.odinsetup.autosetup.DiagnosticsCollector
import app.odinsetup.autosetup.ProfileBuilder
import app.odinsetup.booster.Cmd
import app.odinsetup.catalog.RecentErrors
import app.odinsetup.library.LibrarySystems
import app.odinsetup.library.PeanutsBadge
import app.odinsetup.library.RomCheck
import app.odinsetup.util.attempt
import java.io.File
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Diagnostic et envoi. */
class DiagnosticsFeature(vm: AppViewModel) : Feature(vm) {
    /** Dépose le dernier diagnostic dans une issue du dépôt privé. */
    fun sendDiagnostic(note: String) {
        val report = state.value.diagReport ?: return
        if (state.value.diagSending) return
        state.update { it.copy(diagSending = true, diagSent = null) }
        scope.launch {
            val s = state.value
            val title = "Diagnostic ${s.info.marketName.ifBlank { s.info.model }} · ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.FRANCE).format(Date())}"
            val r = DiagnosticUploader(client, prefs.githubToken).send(title, note, report)
            val msg = when (r) {
                is DiagnosticUploader.Result.Sent -> "Envoyé : diagnostic n° ${r.number}. Dis simplement « fait » à Claude."
                is DiagnosticUploader.Result.Failed -> r.message
            }
            state.update { it.copy(diagSending = false, diagSent = msg) }
        }
    }

    /** RetroArch a refusé de démarrer faute de cœur dans son dossier interne. */
    internal fun coreRefused(log: String): Boolean = log.contains("is not a file, core name or directory") || log.contains("path is not set. Cannot continue")

    /**
     * Ce que l'émulateur a dit en démarrant : d'abord ses propres messages (RetroArch écrit sous son nom), puis les plantages et fermetures
     * qui le concernent. Les messages du système qui citent seulement son nom (Xiaomi en écrit des dizaines) noyaient tout : ils sont écartés.
     */
    internal suspend fun emulatorLog(pkg: String): String {
        val own = shizuku.exec("logcat -d -t 9000 -s RetroArch:V 2>/dev/null | grep -v -e '^-----' | tail -n 45").output.trim()
        val pid = shizuku.exec("pidof $pkg").output.trim().substringBefore(' ')
        val byPid = if (pid.isEmpty() || own.isNotEmpty()) "" else
            shizuku.exec("logcat -d -t 9000 --pid=$pid 2>/dev/null | grep -v -E 'nativeloader|vulkan|AdrenoVK|InsetsController|ViewRootImpl|^-----' | tail -n 30").output.trim()
        val deaths = shizuku.exec(
            "logcat -d -t 9000 2>/dev/null | grep -E 'FATAL EXCEPTION|Fatal signal|AndroidRuntime|dlopen failed|has died|Killing |Force finishing|ANR in' | grep -F '$pkg' | tail -n 15",
        ).output.trim()
        return listOf("messages de l'émulateur :" to own.ifEmpty { byPid }, "plantages et fermetures :" to deaths)
            .joinToString("\n") { (t, v) -> t + "\n" + v.ifEmpty { "(rien)" }.lines().joinToString("\n") { "  " + it.take(200) } }
    }

    fun runDiagnostic() {
        if (state.value.diagRunning || job?.isActive == true || !requireReady()) return
        state.update { it.copy(diagRunning = true, diagProgress = 0f, diagItem = null, diagReport = null) }
        scope.launch {
            try {
                val ctx = context
                val s = state.value
                val entries = catalogRepo.load().entries.filter { it.installable }
                val apps = entries.map { DiagApp(it.name, it.packageCandidates) }
                    .filter { a -> a.packages.any { versionOf(listOf(it)) != null } }
                val me = attempt { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
                val header = buildString {
                    appendLine("Odin Setup v$me · ${Date()}")
                    appendLine("Appareil : ${s.info.manufacturer} ${s.info.model} (${s.info.marketName.ifBlank { "-" }}) · SoC ${s.info.soc} · carte ${s.info.board}")
                    appendLine("Profil : ${s.active?.title ?: "-"} · Adreno ${Reco.adreno(s.info.soc, s.info.board) ?: "?"} · ABI ${android.os.Build.SUPPORTED_ABIS.joinToString()}")
                    appendLine("Shizuku : ${s.shizuku} · manettes : ${s.controllers.joinToString().ifBlank { "aucune" }}")
                    appendLine("Dossier jeux : ${s.romsRoot} · BIOS : ${s.biosRoot}")
                    append("Choix : ratio ${s.aspect}, bouton ${s.confirm}, shader ${s.shader}, upscale ${s.retroUpscale}, échelle entière ${s.integerScale}")
                }
                val j = journal.snapshot()
                val footer = buildString {
                    appendLine("Paquets installés par l'appli : ${j.installedPackages.joinToString().ifBlank { "aucun" }}")
                    appendLine("Fichiers créés : ${j.createdFiles.size} · dossiers créés : ${j.createdDirs.size} · arbres : ${j.createdTrees.size}")
                    appendLine("--- Dernier import Gaming ---")
                    appendLine(attempt { File(ctx.filesDir, "last_import.log").readText().lines().takeLast(60).joinToString("\n") }.getOrDefault("(aucun import enregistré)"))
                    val reapply = File(ctx.filesDir, "last_reapply.log")
                    appendLine("--- Dernier « Réappliquer les réglages » (" + (if (reapply.exists())
                        "du " + java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(reapply.lastModified())) else "jamais lancé") + ") ---")
                    if (reapply.exists()) appendLine(attempt { reapply.readText() }.getOrDefault(""))
                    appendLine("--- Jaquettes : ${s.covers.size} rapprochée(s) sur ${s.library.size} jeu(x), ${s.coverUrls.size} via SteamGridDB (clé ${if (prefs.steamGridKey.isBlank()) "absente" else "présente"}" +
                        (if (vm.images.steamGrid.lastError.isNotBlank()) ", ${vm.images.steamGrid.lastError}" else "") + "), $vm.images.coverErrors image(s) en échec" +
                        (if (vm.images.lastCoverError.isNotBlank()) " · dernière erreur : $vm.images.lastCoverError" else "") + " ---")
                    appendLine("--- Reconnaissance par contenu : ${vm.images.identifier.summary} ---")
                    appendLine("--- Disques : ${vm.images.discIdentifier.summary} ---")
                    appendLine("--- Analyse des ROMs : ${s.romChecks.values.count { it is RomCheck.Ok }} conforme(s), " +
                        "${s.romChecks.values.count { it is RomCheck.Unknown }} inconnue(s), ${s.romChecks.values.count { it is RomCheck.Broken }} abîmée(s) ---")
                    appendLine("--- Peanuts Native : ${s.peanutsListSize} jeu(x) dans la liste officielle, ${s.peanutsBadges.size} jeu(x) Switch évalué(s) (" +
                        "${s.peanutsBadges.values.count { it is PeanutsBadge.Native }} natif, ${s.peanutsBadges.values.count { it is PeanutsBadge.NeedsUpdate }} MàJ à vérifier) ---")
                    val selfTest = File(ctx.filesDir, "last_selftest.log")
                    if (selfTest.exists()) {
                        appendLine("--- Dernier auto-test (" + java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(selfTest.lastModified())) + ") ---")
                        appendLine(attempt { selfTest.readText().take(6000) }.getOrDefault(""))
                    }
                    val coreTest = File(ctx.filesDir, "last_core_test.log")
                    if (coreTest.exists()) {
                        appendLine("--- Dernier test des cœurs RetroArch ---")
                        appendLine(attempt { coreTest.readText().take(5000) }.getOrDefault(""))
                    }
                    val upd = shizuku.exec("cat /data/local/tmp/odinsetup-update.log 2>/dev/null").output.trim()
                    if (upd.isNotEmpty()) { appendLine("--- Dernière mise à jour de l'appli ---"); appendLine(upd.take(2000)) }
                    appendLine("--- Mode console (front-end 2.5D) ---")
                    appendLine("Mode : " + (if (prefs.frontEnd) "console" else "liste"))
                    val parSysteme = s.library.groupBy { it.system }
                    appendLine("Consoles affichées : ${parSysteme.size} · jeux : ${s.library.size}")
                    parSysteme.entries.sortedBy { it.key }.forEach { (k, v) ->
                        appendLine("  $k : ${v.size} jeu(x), support ${LibrarySystems.media(k)}, jaquettes ${v.count { g -> s.covers[g.path] != null || s.coverUrls[g.path] != null }}/${v.size}")
                    }
                    val (ssSupports, ssVideos, ssBytes) = vm.images.supportDl.usage()
                    appendLine("Supports ScreenScraper : $ssSupports fichier(s) sur l'appareil, $ssVideos vidéo(s), ${ssBytes / 1024} Ko en tout, ${s.supportImages.size} support(s) affiché(s)")
                    appendLine("Vidéos d'aperçu : mode ${s.previewMode}, téléchargement ${if (s.dlVideos) "activé" else "coupé"} · musique ${if (s.musicOn) "activée" else "coupée"}, pistes : ${s.musicFiles.keys.sorted().joinToString(",").ifEmpty { "aucune" }}")
                    appendLine("Lecture : ${MediaLog.summary()}")
                    appendLine("Favoris : ${s.favorites.size} · récents : ${s.recents.size} · icônes d'applis natives : ${s.portIcons.size}")
                    appendLine("Accès direct aux fichiers : ${if (s.directFiles) "oui" else "non (lectures par Shizuku)"} · réglage ${if (s.directFilesWanted) "activé" else "coupé"}")
                    parSysteme.entries.sortedBy { it.key }.forEach { (k, v) -> appendLine("  $k : supports affichés ${v.count { g -> s.supportImages[g.path] != null }}/${v.size}") }
                    // Vues détourées posées par l'utilisateur : ce que l'appli a trouvé et ce qu'elle en fait (aucun nom de jeu ici).
                    val vues = scanConsoleViews()
                    appendLine("Vues de consoles (OdinSetup/Assets/Consoles) : ${vues.size} console(s)")
                    vues.entries.sortedBy { it.key }.forEach { (k, v) ->
                        appendLine("  $k : ${viewMode(k, v) ?: "vues incomplètes ou console non mesurée"} (${v.keys.sorted().joinToString(", ")})")
                    }
                    appendLine("Fichiers compressés non lus : " + s.skippedArchives.entries.sortedBy { it.key }.joinToString(" ; ") { (k, v) -> "$k " + v.entries.joinToString(", ") { "${it.value} .${it.key}" } }.ifEmpty { "aucun" })
                    // Le tri, en nombres seulement : aucun nom de jeu ne part dans un rapport.
                    appendLine("Tri : ${s.aside.size} jeu(x) mis de côté · corbeille ${s.trash.size} · signalés ou en échec ${s.problems.size} · à vérifier ${(s.library + s.aside).count { g -> s.issueOf(g.path) != null }} · codes de triche ${s.cheatGames.size}")
                    appendLine("Fichiers que l'appli ne peut pas afficher : " + s.unread.groupBy { it.system to it.kind }.entries.sortedBy { it.key.first }.joinToString(" ; ") { (k, v) -> "${k.first} ${v.size} (${k.second.name.lowercase()})" }.ifEmpty { "aucun" })
                    appendLine("Listes : ${s.ports.size} port(s), ${s.mods.size} source(s) de mods, ${s.emulators.size} appli(s) au catalogue" + (s.catalogAt?.let { ", relu le " + java.text.SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE).format(Date(it)) } ?: ", copie livrée avec l'appli"))
                    val ssCons = File(ctx.filesDir, "supports_ss/consoles.txt")
                    if (ssCons.exists()) { appendLine("Photos de consoles (dernier téléchargement) :"); appendLine(attempt { ssCons.readText().take(2500) }.getOrDefault("")) }
                    appendLine("Photos de consoles affichées : ${s.consolePhotos.keys.sorted().joinToString(",").ifEmpty { "aucune" }}")
                    val ssTrace = File(ctx.filesDir, "supports_ss/trace.txt")
                    if (ssTrace.exists()) { appendLine("Jeux sans support au dernier passage (étapes, sans nom de jeu) :"); appendLine(attempt { ssTrace.readText().take(3000) }.getOrDefault("")) }
                    val fe = File(ctx.filesDir, "frontend.log")
                    if (fe.exists()) { appendLine("Dernières actions :"); appendLine(attempt { fe.readText().takeLast(1500) }.getOrDefault("")) }
                    val launch = File(ctx.filesDir, "last_launch.log")
                    if (launch.exists()) {
                        appendLine("--- Dernier lancement depuis Ma Bibliothèque ---")
                        appendLine(attempt { launch.readText() }.getOrDefault(""))
                    }
                    val otherRoms = "${s.gamingRoot}/Roms"
                    if (otherRoms != s.romsRoot) {
                        appendLine("--- Autre dossier de jeux : $otherRoms (fichiers par sous-dossier) ---")
                        appendLine(shizuku.exec("cd ${Cmd.quote(otherRoms)} 2>/dev/null && for d in */; do echo \"\$d \$(find \"\$d\" -type f | wc -l)\"; done").output.ifBlank { "(absent ou vide)" })
                    }
                    appendLine("--- Erreurs récentes (Émulateurs / Mes applis) ---")
                    appendLine(RecentErrors.snapshot().joinToString("\n").ifBlank { "(aucune depuis l'ouverture de l'appli)" })
                    val setupLog = File(ctx.filesDir, "last_setup.log")
                    val logDate = if (s.log.isNotEmpty()) "session en cours" else if (setupLog.exists())
                        "du " + java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(setupLog.lastModified())) else "aucun"
                    appendLine("--- Dernier journal d'installation ($logDate" + (if (s.dryRun) ", mode test activé" else "") + ") ---")
                    if (s.log.isNotEmpty()) s.log.takeLast(120).forEach { appendLine((if (it.error) "[ERREUR] " else "") + it.text) }
                    else appendLine(attempt { File(ctx.filesDir, "last_setup.log").readText().lines().takeLast(120).joinToString("\n") }.getOrDefault("(aucun journal enregistré)"))
                }
                val profile = ProfileBuilder.build(s.choices, romsRoot = s.romsRoot, biosRoot = s.biosRoot, folderNames = s.destFolders)
                val report = DiagnosticsCollector(shizuku).run(header, apps, profile, s.romsRoot, s.biosRoot, footer) { f, item ->
                    state.update { it.copy(diagProgress = f, diagItem = item) }
                }
                state.update { it.copy(diagReport = report) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(diagReport = "Diagnostic impossible : ${e.message}") }
            } finally {
                state.update { it.copy(diagRunning = false, diagProgress = null, diagItem = null) }
            }
        }
    }
}
