package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.library.FolderGrants
import app.odinsetup.library.Game
import app.odinsetup.library.GameLauncher
import app.odinsetup.library.LaunchIntent
import app.odinsetup.library.PeanutsBadge
import app.odinsetup.library.PlayClock
import app.odinsetup.library.RomCheck
import app.odinsetup.util.attempt
import java.io.File
import java.net.URLEncoder
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lancer un jeu, suivre la partie, y revenir, la fermer. */
class LauncherFeature(vm: AppViewModel) : Feature(vm) {
    /** Lancer un jeu comme sur l'étagère : s'il est resté ouvert on y retourne, sinon l'insertion se joue puis il démarre. */
    fun play(game: Game) {
        val open = state.value.openGames.entries.firstOrNull { it.value == game.path }
        when {
            open != null -> backToGame(open.key)
            game.system == RomSystems.PORTS -> launchGame(game)
            else -> vm.library.playWithInsert(game)
        }
    }

    private val biosOf = mapOf("psx" to "PlayStation 1", "ps2" to "PlayStation 2", "dreamcast" to "Dreamcast", "saturn" to "Saturn", "segacd" to "Sega CD / Mega-CD", "gba" to "Game Boy Advance", "nds" to "Nintendo DS")

    /**
     * Construit l'explication d'un lancement raté : ce qui a été vérifié (fichier, BIOS, cœur, commande) et le bouton qui répare.
     * Rien pendant l'auto-test ou les captures, qui ont leur propre compte rendu.
     */
    private suspend fun diagnose(game: Game, kind: String, detail: String = "", core: String? = null, accepted: Boolean? = null) {
        val s = state.value
        if (s.selfTest.stage != 0 || s.demo != null) return
        val ready = s.shizuku == ShizukuShell.State.READY
        val exists: Boolean? = when {
            s.directFiles -> withContext(Dispatchers.IO) { File(game.path).exists() }
            ready && Cmd.validPath(game.path) -> attempt { shizuku.exec("[ -e ${Cmd.quote(game.path)} ] && echo oui").output.contains("oui") }.getOrNull()
            else -> null
        }
        val rom = s.romChecks[game.path]
        val bios = biosOf[game.system]?.let { label -> s.biosStatus.firstOrNull { it.system == label } }
        val missingBios = bios != null && !bios.present && !bios.optional
        // Le fichier a disparu, ou le BIOS obligatoire manque : c'est la vraie cause, quelle que soit la façon dont le lancement a fini.
        val k = when { exists == false && kind != "shizuku" -> "fichier"; missingBios && (kind == "refus" || kind == "ferme") -> "bios"; else -> kind }
        val checks = listOf(
            DiagCheck("Fichier du jeu", when { exists == false -> "introuvable"; rom is RomCheck.Broken -> "trouvé, mais abîmé"; rom is RomCheck.Ok -> "trouvé et conforme"; exists == true -> "trouvé"; else -> "non vérifié" },
                when { exists == false || rom is RomCheck.Broken -> false; exists == true -> true; else -> null }),
            DiagCheck("BIOS", when { biosOf[game.system] == null -> "pas nécessaire ici"; bios == null -> "non vérifié"; bios.present -> "présent"; bios.optional -> "absent (facultatif)"; else -> "absent" },
                when { biosOf[game.system] == null -> null; bios == null -> null; bios.present -> true; bios.optional -> null; else -> false }),
            DiagCheck("Cœur", when { k == "coeur" -> "manquant dans RetroArch"; core != null -> "chargé"; else -> "sans objet ici" }, when { k == "coeur" -> false; core != null && accepted == true -> true; else -> null }),
            DiagCheck("Commande", when (accepted) { true -> "acceptée par Android"; false -> "refusée"; null -> "pas envoyée" }, accepted),
        )
        val sys = game.systemLabel
        val (headline, text, repair) = when (k) {
            "shizuku" -> Triple("Shizuku n'est pas prêt", "L'appli passe par Shizuku pour ouvrir un jeu dans son émulateur. Il s'arrête à chaque redémarrage de l'appareil : il suffit de le relancer.", "Voir ce qu'il faut régler")
            "emulateur" -> Triple("Aucun émulateur installé pour $sys", "Le fichier du jeu n'est pas en cause : il n'y a simplement rien pour le lire. L'appli t'emmène à l'installation, l'émulateur conseillé est déjà coché.", "Installer un émulateur")
            "coeur" -> Triple("RetroArch n'a pas le cœur $sys", "Le fichier est bon, c'est RetroArch qui n'a pas de quoi le lire${core?.let { " ($it)" }.orEmpty()}. Android réserve cette étape à RetroArch : l'appli te montre le menu et compte avec toi.", "Me guider")
            "fichier" -> Triple("Le fichier du jeu est introuvable", "Il a été déplacé, renommé ou sa carte mémoire n'est pas montée. Une relecture de la bibliothèque remet la liste à jour.", "Relire la bibliothèque")
            "bios" -> Triple("Le BIOS de $sys manque", "L'émulateur a été lancé mais cette console ne démarre pas sans son BIOS (${bios?.expected.orEmpty()}). L'appli ne fournit pas ce fichier : pose le tien dans le dossier Gaming, puis importe.", "Voir les BIOS")
            "ferme" -> Triple("L'émulateur s'est fermé tout seul", "Android a accepté la commande, puis l'émulateur s'est arrêté dans les six secondes. Le journal de ce lancement est gardé : envoie le diagnostic pour qu'il soit regardé.", null)
            else -> Triple("L'émulateur a refusé le lancement", detail.ifBlank { "Android n'a pas accepté la commande de lancement." } + " Le journal de ce lancement est gardé : envoie le diagnostic pour qu'il soit regardé.", null)
        }
        if (k in setOf("coeur", "refus", "ferme")) setProblem(game.path, k)
        state.update { it.copy(launchDiag = LaunchDiag(game.title, sys, k, headline, text, checks, repair)) }
    }

    fun closeLaunchDiag() = state.update { it.copy(launchDiag = null) }

    /**
     * Ferme une appli dont on n'a plus besoin, comme si on la balayait des applis récentes : sa carte est retirée, puis elle est arrêtée.
     * À appeler quand elle n'est plus à l'écran depuis un instant (elle a eu le temps d'enregistrer ses réglages).
     */
    internal suspend fun closeApp(pkg: String) {
        if (!Cmd.validPackage(pkg) || pkg == context.packageName) return
        shizuku.exec(
            "for t in $(am stack list 2>/dev/null | grep -E 'taskId=[0-9]+: $pkg/' | sed -E 's/.*taskId=([0-9]+).*/\\1/'); do am stack remove \$t >/dev/null 2>&1; done; am force-stop $pkg",
        )
    }

    /** Émulateur du dernier jeu lancé depuis la bibliothèque, et quand. */
    private var lastGamePkg: String? = null

    private var lastGameAt = 0L

    /** Réglage « Fermer l'émulateur au retour dans la bibliothèque ». */
    fun setCloseOnReturn(v: Boolean) { prefs.closeOnReturn = v; state.update { it.copy(closeOnReturn = v) } }

    private var resumedAt = 0L

    /** Un jeu vient de démarrer. Noté sur l'appareil : si Android ferme l'appli pendant la partie, le temps de jeu n'est pas perdu. */
    private fun startSession(path: String, pkg: String, at: Long) {
        prefs.session = listOf(path, pkg, at.toString(), android.os.SystemClock.elapsedRealtime().toString())
        // Il tourne : ce qui l'empêchait de se lancer est réglé (un problème signalé à la main reste, lui).
        if (prefs.problems[path].let { it != null && it != "signale" }) setProblem(path, null)
    }

    /** L'utilisateur est revenu : la partie en cours, s'il y en avait une, est ajoutée au temps de jeu. */
    private fun closeSession(now: Long) {
        val s = prefs.session
        if (s.isEmpty()) return
        prefs.session = emptyList()
        val path = s.getOrNull(0) ?: return
        val pkg = s.getOrNull(1)?.takeIf { Cmd.validPackage(it) } ?: return
        val since = s.getOrNull(2)?.toLongOrNull() ?: return
        // L'appareil a redémarré entre-temps : l'heure de fin n'est connue que par le journal d'Android.
        val rebooted = android.os.SystemClock.elapsedRealtime() < (s.getOrNull(3)?.toLongOrNull() ?: 0L)
        scope.launch {
            val wall = (now - since) / 1000
            // L'appli vient peut-être de redémarrer : Shizuku met un instant à se reconnecter.
            var waited = 0
            while (state.value.shizuku != ShizukuShell.State.READY && waited++ < 12) { delay(300); refreshShizuku() }
            // Le temps réellement passé à l'écran, d'après Android ; sinon la durée entre le lancement et le retour dans l'appli.
            val real = if (state.value.shizuku == ShizukuShell.State.READY)
                attempt { PlayClock.seconds(shizuku.exec(PlayClock.command(pkg)).output, pkg, since, now) }.getOrNull() else null
            val sec = real ?: if (rebooted) 0L else wall
            // Moins de 20 s : un essai, pas une partie. Plus de 8 h d'affilée : l'appareil est resté en veille sur le jeu.
            if (sec in 20..8 * 3600) recordPlay(path, sec)
        }
    }

    private fun setOpenGames(change: (Map<String, String>) -> Map<String, String>) {
        val now = change(state.value.openGames)
        prefs.openGames = now
        state.update { it.copy(openGames = now) }
    }

    internal fun setProblem(path: String, why: String?) {
        val now = if (why == null) prefs.problems - path else prefs.problems + (path to why)
        prefs.problems = now
        state.update { it.copy(problems = now) }
    }

    private fun recordPlay(path: String, sec: Long) {
        val totals = prefs.playTotals + (path to ((prefs.playTotals[path] ?: 0L) + sec))
        val day = LocalDate.now().toString()
        val all = prefs.playDays + (day to ((prefs.playDays[day] ?: 0L) + sec))
        val days = all.filterKeys { it in all.keys.sorted().takeLast(60) }
        val counts = prefs.playCounts + (path to ((prefs.playCounts[path] ?: 0L) + 1L))
        val lastMap = prefs.playLast + (path to System.currentTimeMillis() / 1000L)
        val kept = days.keys
        val log = (prefs.playLog + ((day to path) to ((prefs.playLog[day to path] ?: 0L) + sec))).filterKeys { it.first in kept }
        prefs.playTotals = totals; prefs.playDays = days; prefs.playCounts = counts; prefs.playLast = lastMap; prefs.playLog = log
        state.update { it.copy(playTotals = totals, playDays = days, playCounts = counts, playLast = lastMap, playLog = log) }
    }

    /** Ferme un jeu resté ouvert en arrière-plan. */
    fun closeOpenGame(pkg: String) {
        if (!Cmd.validPackage(pkg)) return
        scope.launch { attempt { closeApp(pkg) }; setOpenGames { it - pkg } }
    }

    /** Nom de l'émulateur qui lancera ce jeu (le premier installé), ou null. */
    fun emulatorFor(game: Game): String? {
        val pkg = launchCommands(game).firstOrNull()?.let { GameLauncher.packageOf(it) } ?: return null
        return emulatorName(pkg)
    }

    internal fun emulatorName(pkg: String) = state.value.emulators.firstOrNull { pkg == it.id || pkg in it.packages }?.name?.substringBefore(" (") ?: pkg

    /** Résultat d'un lancement : la commande retenue et sa réponse. [lent] : le jeu a été prêté par l'appli (dossier jamais choisi dans l'émulateur). */
    internal class Started(val ok: Boolean, val command: String, val output: String, val lent: Boolean = false)

    /**
     * Lance un jeu avec la première commande acceptée. Si l'émulateur n'a pas le droit de lire le dossier du jeu, l'appli lui prête ce fichier ;
     * s'il a ce droit sur un dossier plus haut, le lien passe par celui-là. Dans le doute, rien ne change : la commande part telle quelle.
     */
    internal suspend fun startGame(game: Game, cmds: List<String>): Started {
        var list = cmds
        val first = cmds.firstOrNull()
        val pkg = first?.let { GameLauncher.packageOf(it) }
        val saf = GameLauncher.safUri(game)
        if (first != null && pkg != null && saf != null && saf in first) {
            val uid = attempt { context.packageManager.getApplicationInfo(pkg, 0).uid }.getOrNull()
            val access = uid?.let { FolderGrants.access(shizuku.exec(FolderGrants.COMMAND).output, it, game) }
            // Ni droit connu, ni prêt possible : on tente quand même de faire accorder la lecture par le shell, puis la commande simple.
            if (access?.state != FolderGrants.State.GRANTED) list = cmds.flatMap { c ->
                val end = " -d '$saf'"
                if (c.endsWith(end)) listOf(c.removeSuffix(end) + " --grant-read-uri-permission" + end, c) else listOf(c)
            }
            when (access?.state) {
                FolderGrants.State.NONE -> if (state.value.directFiles && FolderGrants.lendable(game)) {
                    val spec = LaunchIntent.parse(first)
                    val sent = spec != null && attempt { GameLender.launch(context, spec, saf, game.path) }.isSuccess
                    if (sent) return Started(true, first, "jeu prêté par l'appli : aucun dossier n'est choisi dans l'émulateur pour cette console", lent = true)
                }
                FolderGrants.State.GRANTED -> access.tree?.let { t -> GameLauncher.safUri(game, t)?.let { better -> list = cmds.map { it.replace(saf, better) } } }
                else -> {}
            }
        }
        var used = ""; var out = ""
        val ok = list.any { c -> used = c; out = shizuku.exec(c).output; !GameLauncher.failed(out) }
        return Started(ok, used, out)
    }

    /** Commandes de lancement d'un jeu, l'émulateur choisi pour ce jeu (s'il y en a un et qu'il est installé) passant en premier. */
    internal fun launchCommands(game: Game): List<String> {
        val all = GameLauncher.commands(game) { it in core.installed }
        val wanted = state.value.gameEmu[game.path] ?: return all
        return all.sortedByDescending { GameLauncher.packageOf(it) == wanted }
    }

    /** Émulateurs installés capables de lancer ce jeu : (paquet, nom). Plus d'un : la fiche propose de choisir. */
    fun emulatorsFor(game: Game): List<Pair<String, String>> =
        GameLauncher.commands(game) { it in core.installed }
            .mapNotNull { GameLauncher.packageOf(it) }.distinct().map { it to emulatorName(it) }

    /** Choisit l'émulateur de ce jeu-là seulement ([pkg] null : retour au choix de la console). */
    fun setGameEmulator(game: Game, pkg: String?) {
        val map = if (pkg == null) state.value.gameEmu - game.path else state.value.gameEmu + (game.path to pkg)
        saveMap("game_emu", map)
        state.update { it.copy(gameEmu = map) }
    }

    /** Revient à un jeu resté ouvert en arrière-plan, sans le relancer : son émulateur repasse devant, là où il en était. */
    fun backToGame(pkg: String) {
        if (!Cmd.validPackage(pkg)) return
        val path = state.value.openGames[pkg]
        scope.launch {
            attempt { shizuku.exec("monkey -p $pkg -c android.intent.category.LAUNCHER 1") }
            lastGamePkg = pkg; lastGameAt = System.currentTimeMillis()
            if (path != null) startSession(path, pkg, lastGameAt)
        }
    }

    /** Jeux encore ouverts : on ne garde que ceux dont l'émulateur tourne toujours. */
    private suspend fun refreshOpenGames() {
        // Sans Shizuku on ne peut rien vérifier : la liste est gardée telle quelle plutôt que vidée à tort.
        if (state.value.shizuku != ShizukuShell.State.READY) return
        val alive = state.value.openGames.filterKeys { attempt { shizuku.exec("pidof $it").output.trim().isNotEmpty() }.getOrDefault(true) }
        setOpenGames { alive }
    }

    /** L'appli revient à l'écran : si le réglage le demande, l'émulateur du jeu qu'on vient de quitter est fermé (il n'occupe plus la mémoire). */
    fun onAppResumed() {
        vm.busy.inFront.value = true
        resumedAt = System.currentTimeMillis()
        core.installed.forget() // Android peut retenir l'annonce d'une installation faite pendant que l'appli était en arrière-plan
        refreshShizuku()
        closeSession(resumedAt)
        // Après la fermeture éventuelle de l'émulateur (réglage « fermer en revenant »), on regarde quels jeux tournent encore.
        if (state.value.openGames.isNotEmpty()) scope.launch { delay(4500); attempt { refreshOpenGames() } }
        val pkg = lastGamePkg ?: return
        if (!prefs.closeOnReturn || System.currentTimeMillis() - lastGameAt < 15_000L || state.value.shizuku != ShizukuShell.State.READY) return
        lastGamePkg = null
        scope.launch {
            delay(2500)
            // Reparti dans le jeu entre-temps : on ne touche à rien.
            if (shizuku.exec("dumpsys activity activities 2>/dev/null | grep -E 'topResumedActivity|mResumedActivity' | head -n 2").output.contains(pkg)) { lastGamePkg = pkg; return@launch }
            closeApp(pkg)
        }
    }

    /** Répond à « un autre jeu est encore ouvert dans cet émulateur » : y retourner, ou le fermer pour lancer le nouveau. */
    fun answerSwitch(close: Boolean) {
        val a = state.value.switchAsk ?: return
        state.update { it.copy(switchAsk = null) }
        if (close) launchGame(a.game, closeOther = true) else backToGame(a.pkg)
    }

    fun dismissSwitch() = state.update { it.copy(switchAsk = null) }

    /** Ouvre le jeu dans son émulateur ; si le lancement direct échoue, ouvre au moins l'émulateur. */
    fun launchGame(game: Game, closeOther: Boolean = false) {
        // Pendant un renommage ou un isolement, les fichiers bougent : on attend. Pendant une simple relecture de la bibliothèque, on peut jouer.
        if (state.value.libraryBusy && !vm.library.scanning) return
        refreshShizuku()
        if (state.value.shizuku != ShizukuShell.State.READY) {
            state.update { it.copy(libraryMsg = "Shizuku n'est pas prêt : impossible de lancer « ${game.title} ». Démarre Shizuku (Réglages), puis réessaie.") }
            scope.launch { diagnose(game, "shizuku") }
            return
        }
        vm.library.noteRecent(game)
        scope.launch {
          try {
            if (game.system == RomSystems.PORTS) {
                val pkg = state.value.portPackages[game.path]
                if (pkg == null || !Cmd.validPackage(pkg)) return@launch
                val r = shizuku.exec("monkey -p $pkg -c android.intent.category.LAUNCHER 1")
                if (r.output.contains("No activities found", ignoreCase = true) || r.output.contains("Error", ignoreCase = true))
                    state.update { it.copy(libraryMsg = "Impossible d'ouvrir « ${game.title} » : ${r.output.trim().take(120)}") }
                else {
                    // Un port compte comme un jeu : temps de jeu, « Encore ouverts », fermeture au retour si le réglage le demande.
                    lastGamePkg = pkg; lastGameAt = System.currentTimeMillis()
                    delay(6000)
                    if (shizuku.exec("pidof $pkg").output.trim().isNotBlank() && resumedAt < lastGameAt) {
                        startSession(game.path, pkg, lastGameAt)
                        setOpenGames { it + (pkg to game.path) }
                    }
                }
                return@launch
            }
            // Jeu Switch jugé « natif » par Peanuts : on ouvre l'appli Peanuts Native (la conversion), pas Eden.
            val pb = state.value.peanutsBadges[game.path]
            if (game.system == "switch" && (pb is PeanutsBadge.Native || pb is PeanutsBadge.NeedsUpdate)) {
                val peanuts = state.value.portPackages.values.firstOrNull { it.startsWith("dev.nxnative") || it.startsWith("dev.bananative") }
                if (peanuts != null && Cmd.validPackage(peanuts)) {
                    shizuku.exec("monkey -p $peanuts -c android.intent.category.LAUNCHER 1")
                    state.update { it.copy(libraryMsg = "Peanuts Native ouvert : choisis « ${game.title} » dedans.") }
                    return@launch
                }
            }
            val cmds = launchCommands(game)
            val openOnly = GameLauncher.openOnlyFor(game.system) { it in core.installed }
            // L'émulateur tourne encore. Le relancer par-dessus lui-même le fait planter (RetroArch) : si c'est ce jeu-là on y retourne ;
            // si c'en est un autre, on demande avant de le fermer (une partie non sauvegardée serait perdue).
            val running = cmds.mapNotNull { GameLauncher.packageOf(it) }.distinct()
                .filter { Cmd.validPackage(it) && shizuku.exec("pidof $it").output.trim().isNotEmpty() }
            if (running.isNotEmpty() && state.value.selfTest.stage != 1 && state.value.demo == null) {
                val same = running.firstOrNull { state.value.openGames[it] == game.path }
                if (same != null) { backToGame(same); return@launch }
                val other = running.firstNotNullOfOrNull { p -> state.value.openGames[p]?.let { path -> vm.library.allGames().firstOrNull { it.path == path }?.let { p to it } } }
                if (other != null && !closeOther) {
                    state.update { it.copy(switchAsk = SwitchAsk(other.first, other.second.title, game)) }
                    return@launch
                }
                running.forEach { shizuku.exec("am force-stop $it") }
                setOpenGames { it - running.toSet() }
                delay(600)
            }
            val msg = when {
                cmds.isEmpty() && openOnly != null -> {
                    shizuku.exec("monkey -p $openOnly -c android.intent.category.LAUNCHER 1")
                    "${game.systemLabel} : cet émulateur ne sait pas démarrer un jeu depuis l'extérieur, choisis « ${game.title} » dedans."
                }
                cmds.isEmpty() -> { diagnose(game, "emulateur"); "${game.systemLabel} : aucun émulateur installé pour lancer « ${game.title} »." }
                else -> {
                    var last = ""
                    var used = ""
                    shizuku.exec("logcat -c 2>/dev/null")
                    val begun = System.currentTimeMillis()
                    val started = startGame(game, cmds)
                    val ok = started.ok; used = started.command; last = started.output
                    // Ce que l'émulateur a dit en démarrant (erreurs seulement) : sert au diagnostic quand l'écran reste noir.
                    val pkg = GameLauncher.packageOf(used)
                    if (ok && pkg != null && Cmd.validPackage(pkg)) {
                        lastGamePkg = pkg; lastGameAt = System.currentTimeMillis()
                        delay(6000)
                        val alive = shizuku.exec("pidof $pkg").output.trim()
                        last += "\nprocessus après 6 s : ${alive.ifBlank { "arrêté" }}\n" + vm.diagnostics.emulatorLog(pkg).takeLast(7000)
                        // Jeu prêté mais jamais ouvert : cet émulateur n'accepte que les jeux de ses propres dossiers.
                        if (started.lent && alive.isNotBlank()) {
                            val read = GameLender.lastRead?.let { it.first == game.path && it.second >= begun } == true
                            last += "\njeu prêté par l'appli : ${if (read) "ouvert par l'émulateur" else "pas encore ouvert"}"
                            if (!read) say("Si « ${game.title} » ne démarre pas : choisis une fois le dossier « ${game.dir.substringAfterLast('/')} » dans ${emulatorName(pkg)}.")
                        }
                        // Le jeu tourne et l'utilisateur n'est pas revenu entre-temps : le temps de jeu commence à compter.
                        if (alive.isNotBlank() && !vm.diagnostics.coreRefused(last) && resumedAt < lastGameAt) {
                            startSession(game.path, pkg, lastGameAt)
                            setOpenGames { it + (pkg to game.path) }
                        }
                    }
                    val answer = last
                    core.writeLater { File(context.filesDir, "last_launch.log").writeText(
                        // Pas de nom de jeu dans le diagnostic : le fichier est remplacé par « jeu.ext ».
                        ("${game.system} · ${cmds.joinToString("\n")}\n→ ${answer.take(7000)}")
                            .replace(game.baseName, "jeu").replace(URLEncoder.encode(game.baseName, "UTF-8").replace("+", "%20"), "jeu"),
                    ) }
                    val core = Regex("cores/([A-Za-z0-9_]+_libretro_android\\.so)").find(used)?.groupValues?.get(1)
                    // Fermé tout seul : seulement si l'utilisateur n'est pas revenu lui-même dans l'appli pendant ces six secondes.
                    val died = ok && pkg != null && last.contains("processus après 6 s : arrêté") && resumedAt < lastGameAt
                    // Émulateurs dont le lancement direct est récent (PS3, Xbox, Wii U) : commande refusée, on ouvre au moins l'émulateur.
                    val opened = !ok && openOnly != null && game.system in GameLauncher.young
                    if (opened) shizuku.exec("monkey -p $openOnly -c android.intent.category.LAUNCHER 1")
                    when {
                        opened -> {}
                        ok && vm.diagnostics.coreRefused(last) -> diagnose(game, "coeur", core = core, accepted = true)
                        !ok -> diagnose(game, "refus", detail = last.lines().firstOrNull { it.contains("Error") }.orEmpty().take(160), core = core, accepted = false)
                        died -> diagnose(game, "ferme", core = core, accepted = true)
                    }
                    if (ok && vm.diagnostics.coreRefused(last)) "RetroArch n'a pas le cœur de ${game.systemLabel} (${core ?: "cœur"}). Dans RetroArch : Charger un cœur → Installer ou restaurer un cœur → dossier RetroArch/cores → touche ce fichier. À faire une fois par cœur : Android réserve ce dossier à RetroArch."
                    else if (ok) null else if (opened) "${game.systemLabel} : l'émulateur n'a pas pris le jeu directement, il est ouvert : choisis « ${game.title} » dedans."
                    else "Lancement de « ${game.title} » refusé par l'émulateur : ${last.lines().firstOrNull { it.contains("Error") }.orEmpty().take(120)}"
                }
            }
            state.update { it.copy(libraryMsg = msg) }
          } catch (e: CancellationException) { throw e } catch (e: Exception) {
            state.update { it.copy(libraryMsg = "Lancement de « ${game.title} » impossible : ${e.message ?: e.javaClass.simpleName}") }
          }
        }
    }
}
