package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.autosetup.DiagnosticUploader
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.library.Game
import app.odinsetup.library.GameLauncher
import app.odinsetup.library.LibraryScanner
import app.odinsetup.library.LibrarySystems
import app.odinsetup.library.RomCheck
import app.odinsetup.library.ScreenScraper
import app.odinsetup.library.ScreenScraperLogin
import app.odinsetup.util.attempt
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLEncoder
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Auto-test : l'appli vérifie elle-même, sur l'appareil, ce qui se teste d'habitude à la main. */
class SelfTestFeature(vm: AppViewModel) : Feature(vm) {
    @Volatile private var demoInsertMs = 0L
    @Volatile private var demoInsertAt = 0L
    /** L'insertion de démonstration vient de démarrer : elle durera [ms]. */
    fun demoInsertStarted(ms: Long) { demoInsertAt = android.os.SystemClock.elapsedRealtime(); demoInsertMs = ms }

    /** Détail des lancements ratés du dernier auto-test (messages de l'émulateur, sans nom de jeu). */
    private var selfLaunchDetails = ""

    /** Captures du dernier auto-test : légende et image JPEG en base64. */
    private var selfCaptures: List<Pair<String, String>> = emptyList()

    /** Réduit une capture pour qu'elle tienne dans un message GitHub (moins de 58 000 caractères en base64). */
    private fun encodeCapture(f: File): String? = attempt {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.path, o)
        val big = maxOf(o.outWidth, o.outHeight)
        if (big <= 0) return null
        val src = android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = if (big >= 2400) 2 else 1 }) ?: return null
        var side = 800
        var q = 55
        while (true) {
            val sc = side.toFloat() / maxOf(src.width, src.height)
            val bmp = if (sc < 1f) android.graphics.Bitmap.createScaledBitmap(src, (src.width * sc).toInt().coerceAtLeast(1), (src.height * sc).toInt().coerceAtLeast(1), true) else src
            val bos = ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, bos)
            val b64 = android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP)
            if (b64.length <= 58_000 || side <= 360) return b64
            if (q > 35) q -= 10 else side -= 120
        }
        @Suppress("UNREACHABLE_CODE") null
    }.getOrNull()

    private var selfTestJob: Job? = null

    private fun selfAdd(name: String, mark: TestMark, detail: String) {
        state.update { it.copy(selfTest = it.selfTest.copy(lines = it.selfTest.lines + TestLine(name, mark, detail))) }
        // Écrit au fur et à mesure : si l'appli est fermée en plein test, le diagnostic garde ce qui a été fait.
        saveSelfTest()
    }

    /** Ce qu'une vérification apprend et que les suivantes réutilisent. */
    private class Run(val launchGames: Boolean, val captures: Boolean) {
        /** Shizuku répond. */
        var ready = false
        /** Un jeu par console, de préférence sain. */
        var firstBySystem: Map<String, Game> = emptyMap()
        /** Consoles dont un émulateur installé sait lancer le jeu : console → commandes. */
        val launchable = LinkedHashMap<String, List<String>>()
    }

    /**
     * Auto-test : l'appli vérifie elle-même, sur l'appareil, ce qui se teste d'habitude à la main. Lecture seule, sauf [launchGames] qui ouvre
     * un jeu par console quelques secondes. Aucune ligne ne contient de nom de jeu. Une vérification qui rate n'empêche pas les suivantes.
     */
    fun runSelfTest(launchGames: Boolean, captures: Boolean = false) {
        if (state.value.selfTest.running) return
        selfLaunchDetails = ""
        selfCaptures = emptyList()
        state.update { it.copy(selfTest = SelfTestUi(stage = 1, item = "Préparation", fraction = 0f)) }
        val run = Run(launchGames, captures)
        val steps: List<Pair<String, suspend () -> Unit>> = listOf(
            "Shizuku" to { run.checkShizuku() },
            "Accès aux fichiers" to { run.checkFileAccess() },
            "Lecture de la bibliothèque" to { run.checkLibrary() },
            "Émulateurs" to { run.checkEmulators() },
            "Lancement d'un jeu par console" to { run.checkLaunches() },
            "ScreenScraper" to { run.checkScreenScraper() },
            "Images, vidéos et musiques" to { run.checkMedia() },
            "Analyse des ROMs" to { run.checkRoms() },
            "Écran, fluidité, manettes" to { run.checkDisplay() },
            "Captures d'écran" to { run.takeCaptures() },
        )
        selfTestJob = scope.launch {
            try {
                steps.forEachIndexed { i, (title, check) ->
                    state.update { it.copy(selfTest = it.selfTest.copy(item = title, fraction = i / steps.size.toFloat())) }
                    attempt { check() }.onFailure { e -> selfAdd(title, TestMark.KO, "erreur ${e.javaClass.simpleName} ${e.message.orEmpty().take(80)}") }
                }
                state.update { it.copy(selfTest = it.selfTest.copy(stage = 2, item = null, fraction = null)) }
            } catch (e: CancellationException) {
                selfAdd("Auto-test", TestMark.WARN, "arrêté avant la fin")
                state.update { it.copy(selfTest = it.selfTest.copy(stage = 4, item = null, fraction = null, showResult = true)) }
                saveSelfTest()
                throw e
            }
        }
    }

    private suspend fun Run.checkShizuku() {
        refreshShizuku()
        ready = state.value.shizuku == ShizukuShell.State.READY
        if (ready) {
            val uid = shizuku.exec("id -u").output.trim()
            selfAdd("Shizuku", if (uid.isNotEmpty()) TestMark.OK else TestMark.KO, if (uid.isNotEmpty()) "prêt, commandes exécutées (uid $uid)" else "prêt mais la commande de test ne répond pas")
        } else selfAdd("Shizuku", TestMark.KO, "pas prêt (${state.value.shizuku}) : la suite est limitée. Démarre-le dans Réglages.")
    }

    private suspend fun Run.checkFileAccess() {
        when {
            !prefs.directFiles -> selfAdd("Lecture directe des fichiers", TestMark.INFO, "coupée dans Réglages : tout passe par Shizuku")
            core.allFilesGranted() -> selfAdd("Lecture directe des fichiers", TestMark.OK, "active")
            else -> selfAdd("Lecture directe des fichiers", TestMark.WARN, "demandée mais pas accordée par Android (elle s'active à l'ouverture de la bibliothèque, Shizuku prêt)")
        }
    }

    private suspend fun Run.checkLibrary() {
        if (!ready) { selfAdd("Bibliothèque", TestMark.WARN, "non testée : Shizuku n'est pas prêt"); return }
        if (!state.value.libraryScanned && !vm.library.scanning && !state.value.libraryBusy && !state.value.coversBusy) {
            vm.library.scanNow()
        }
        var waited = 0
        while ((vm.library.scanning || state.value.libraryBusy) && waited++ < 120) delay(1000)
        val root = state.value.romsRoot
        val roms = vm.library.allGames().filter { it.system != RomSystems.PORTS }
        if (roms.isEmpty()) { selfAdd("Bibliothèque", TestMark.KO, "aucun jeu trouvé dans $root"); return }
        selfAdd("Bibliothèque", TestMark.OK, "${roms.size} jeu(x) sur ${roms.map { it.system }.distinct().size} console(s), ${state.value.library.size - roms.size} appli(s) dans Ports & Natif")
        val t0 = System.currentTimeMillis()
        val viaShell = LibraryScanner(shizuku, root).scan().size
        val ms = System.currentTimeMillis() - t0
        selfAdd("Lecture par Shizuku", if (viaShell == roms.size) TestMark.OK else TestMark.WARN, "$viaShell jeu(x) en $ms ms" + if (viaShell == roms.size) "" else " (la bibliothèque affichée en compte ${roms.size})")
        if (core.allFilesGranted() && prefs.directFiles) {
            val seen = withContext(Dispatchers.IO) { roms.count { attempt { File(it.path).exists() }.getOrDefault(false) } }
            selfAdd("Lecture directe", if (seen == roms.size) TestMark.OK else TestMark.WARN, "$seen fichier(s) lisible(s) sur ${roms.size}")
        }
    }

    private suspend fun Run.checkEmulators() {
        val installed: (String) -> Boolean = { it in core.installed }
        // De préférence un jeu qui est un fichier (avec extension) : un jeu Switch en dossier ne se lance pas de la même façon.
        // Un jeu qu'on sait abîmé ou à problème n'est pris qu'en dernier : il ferait accuser l'émulateur à tort.
        firstBySystem = state.value.library.filter { it.system != RomSystems.PORTS }.groupBy { it.system }.mapValues { e ->
            val sane = e.value.filter { g -> state.value.issueOf(g.path) == null }.ifEmpty { e.value }
            sane.firstOrNull { g -> g.fileName.substringAfterLast('.', "").length in 2..4 } ?: sane.first()
        }.toSortedMap()
        if (firstBySystem.isEmpty()) { selfAdd("Émulateurs", TestMark.INFO, "aucune console à vérifier"); return }
        val missing = ArrayList<String>(); val openOnly = ArrayList<String>()
        for ((sys, game) in firstBySystem) {
            val cmds = GameLauncher.commands(game, installed)
            val only = GameLauncher.openOnlyFor(sys, installed)
            when {
                cmds.isNotEmpty() -> launchable[sys] = cmds
                only != null -> openOnly += RomSystems.label(sys)
                else -> missing += RomSystems.label(sys)
            }
        }
        if (launchable.isNotEmpty()) selfAdd("Émulateurs", TestMark.OK, "prêt pour ${launchable.size} console(s) : ${launchable.keys.joinToString { RomSystems.label(it) }}")
        if (openOnly.isNotEmpty()) selfAdd("Émulateurs", TestMark.INFO, "s'ouvrent sans démarrer le jeu directement : ${openOnly.joinToString()}")
        if (missing.isNotEmpty()) selfAdd("Émulateurs", TestMark.KO, "aucun émulateur installé pour : ${missing.joinToString()}")
    }

    private suspend fun Run.checkLaunches() {
        if (!launchGames) { selfAdd("Lancement des jeux", TestMark.INFO, "non demandé (case non cochée)"); return }
        if (!ready || launchable.isEmpty()) { selfAdd("Lancement des jeux", TestMark.WARN, "non testé : " + if (!ready) "Shizuku n'est pas prêt" else "aucun émulateur prêt"); return }
        val good = ArrayList<String>(); val bad = ArrayList<String>()
        val details = StringBuilder()
        var n = 0
        shizuku.exec("logcat -c 2>/dev/null")
        state.update { it.copy(selfTest = it.selfTest.copy(launching = true)) }
        try {
        // Chaque émulateur installé qui sait lancer un jeu de cette console est essayé, pas seulement le premier.
        val tries = launchable.flatMap { (sys, cmds) ->
            val byPkg = cmds.groupBy { GameLauncher.packageOf(it).orEmpty() }
            byPkg.entries.map { (pkg, list) -> Triple(sys, RomSystems.label(sys) + if (byPkg.size > 1) " avec ${vm.launcher.emulatorName(pkg)}" else "", list) }
        }
        for ((sys, what, cmds) in tries) {
            n++
            val label = "Lancement : $what ($n/${tries.size})\nNe touche à rien, l'appli revient toute seule."
            state.update { it.copy(selfTest = it.selfTest.copy(item = label)) }
            // Deux essais : sur certains appareils (Xiaomi), un émulateur se bloque parfois au premier démarrage sans raison.
            var shown = false
            var why = ""
            for (attempt in 1..2) {
                var used = ""
                var out = ""
                shizuku.exec("logcat -c 2>/dev/null")
                val started = firstBySystem[sys]?.let { vm.launcher.startGame(it, cmds) }
                val accepted = started?.ok == true; used = started?.command.orEmpty(); out = started?.output.orEmpty()
                val pkg = GameLauncher.packageOf(used)?.takeIf { Cmd.validPackage(it) }
                if (!accepted || pkg == null) {
                    // Jamais le texte brut : il contient le chemin du jeu. Seulement le type d'erreur.
                    why = "commande refusée" + (Regex("(does not exist|not found|SecurityException|Permission Denial|Error type \\d+)").find(out)?.value?.let { " ($it)" } ?: "")
                    if (pkg != null) shizuku.exec("am force-stop $pkg")
                    break
                }
                var alive = false
                var focus = ""
                // Jusqu'à 12 s : un jeu zippé ou un gros émulateur met du temps à prendre l'écran.
                for (t in 1..6) {
                    delay(2000)
                    alive = shizuku.exec("pidof $pkg").output.trim().isNotEmpty()
                    focus = shizuku.exec("dumpsys activity activities 2>/dev/null | grep -E 'topResumedActivity|mResumedActivity' | head -n 2").output
                    if (t >= 3 && alive && focus.contains(pkg)) break
                    if (t >= 2 && !alive) break
                }
                shown = alive && focus.contains(pkg)
                // RetroArch reste ouvert sur son menu quand il lui manque le cœur : l'écran est bien le sien, mais le jeu n'a pas démarré.
                val noCore = pkg.contains("retroarch") && vm.diagnostics.coreRefused(shizuku.exec("logcat -d -t 4000 -s RetroArch:V 2>/dev/null | grep -E 'Cannot continue|is not a file, core name' | tail -n 3").output)
                if (noCore) shown = false
                if (!shown && attempt == 2) {
                    val g = firstBySystem[sys]
                    var ev = vm.diagnostics.emulatorLog(pkg).takeLast(3500)
                    if (g != null) ev = ev.replace(g.baseName, "jeu").replace(URLEncoder.encode(g.baseName, "UTF-8").replace("+", "%20"), "jeu")
                    details.append("— ").append(what).append(" —\n").append(ev).append("\n")
                }
                if (!shown) {
                    val top = Regex("u0 ([A-Za-z0-9_.]+)/").find(focus)?.groupValues?.get(1)
                    why = if (noCore) "cœur pas installé dans RetroArch (Charger un cœur → Installer ou restaurer un cœur)" else if (!alive) "s'est fermé tout seul (jeu ou cœur refusé)" else "ouvert mais pas à l'écran (au premier plan : ${top ?: "inconnu"})"
                }
                // Retour par l'intention « icône de l'appli » (elle ramène l'écran existant) : l'émulateur quitte l'écran, enregistre
                // ses fichiers, puis il est fermé pour de bon. Rien ne reste ouvert en arrière-plan.
                core.comeBack()
                delay(1500)
                vm.launcher.closeApp(pkg)
                if (shown) break
                delay(800)
            }
            if (shown) good += what else bad += "$what : $why"
        }
        } finally { state.update { it.copy(selfTest = it.selfTest.copy(launching = false)) } }
        selfLaunchDetails = details.toString()
        selfAdd("Écran de progression par-dessus les émulateurs", if (vm.busy.busyWindow.available) TestMark.OK else TestMark.WARN,
            if (vm.busy.busyWindow.available) "autorisé" else "refusé par Android : autorise « Afficher par-dessus les autres applis » pour Odin Setup")
        if (good.isNotEmpty()) selfAdd("Lancement des jeux", TestMark.OK, "l'émulateur s'ouvre sur le jeu pour : ${good.joinToString()}")
        if (bad.isNotEmpty()) selfAdd("Lancement des jeux", TestMark.KO, "échec après 2 essais · ${bad.joinToString(" · ")}")
    }

    private suspend fun Run.checkScreenScraper() {
        val login = ScreenScraperLogin(prefs.ssDevId, prefs.ssDevPass, prefs.ssUser, prefs.ssPass)
        if (!login.ready) { selfAdd("ScreenScraper", TestMark.WARN, "identifiants développeur non renseignés (Réglages > Images, vidéos et musique)"); return }
        val r = try { http.get(ScreenScraper.systemsUrl(login), useToken = false) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        val stop = r?.let { ScreenScraper.stopReason(it.code) }
        when {
            r == null -> selfAdd("ScreenScraper", TestMark.KO, "pas de connexion")
            stop != null -> selfAdd("ScreenScraper", TestMark.KO, stop)
            r.code == 200 -> {
                fun num(k: String) = Regex("\"$k\"\\s*:\\s*\"?(\\d+)").find(r.body)?.groupValues?.get(1)
                val quota = num("requeststoday")?.let { today -> " · $today requête(s) aujourd'hui" + (num("maxrequestsperday")?.let { " sur $it" } ?: "") }.orEmpty()
                selfAdd("ScreenScraper", TestMark.OK, "identifiants acceptés" + (if (login.user.isBlank()) " (sans compte personnel)" else " avec ton compte") + quota)
            }
            else -> selfAdd("ScreenScraper", TestMark.WARN, "réponse inattendue (code ${r.code})")
        }
    }

    private suspend fun Run.checkMedia() {
        val s = state.value
        withContext(Dispatchers.IO) {
            val images = (s.supportImages.values + s.consolePhotos.values).distinct().take(400)
            val badImages = images.count { p ->
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                attempt { android.graphics.BitmapFactory.decodeFile(p, o) }
                o.outWidth <= 0
            }
            when {
                images.isEmpty() -> selfAdd("Images", TestMark.INFO, "aucune image de support ou de console sur l'appareil")
                badImages == 0 -> selfAdd("Images", TestMark.OK, "${images.size} image(s) lisible(s)")
                else -> selfAdd("Images", TestMark.KO, "$badImages illisible(s) sur ${images.size}")
            }
            val videos = s.videos.values.distinct().take(40)
            val badVideos = videos.count { p ->
                val m = android.media.MediaMetadataRetriever()
                val ok = attempt { m.setDataSource(p); (m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) > 0L }.getOrDefault(false)
                attempt { m.release() }
                !ok
            }
            when {
                videos.isEmpty() -> selfAdd("Vidéos", TestMark.INFO, "aucune vidéo d'aperçu sur l'appareil (téléchargement ${if (s.dlVideos) "activé" else "coupé"})")
                badVideos == 0 -> selfAdd("Vidéos", TestMark.OK, "${videos.size} vidéo(s) lisible(s), aperçu « ${s.previewMode} »")
                else -> selfAdd("Vidéos", TestMark.KO, "$badVideos illisible(s) sur ${videos.size}")
            }
            val badMusic = s.musicFiles.filter { (_, p) ->
                val mp = android.media.MediaPlayer()
                val ok = attempt { mp.setDataSource(p); mp.prepare(); mp.duration > 0 }.getOrDefault(false)
                attempt { mp.release() }
                !ok
            }.keys
            when {
                !s.musicOn -> selfAdd("Musique", TestMark.INFO, "coupée dans Réglages")
                s.musicFiles.isEmpty() -> selfAdd("Musique", TestMark.INFO, "aucun fichier dans OdinSetup/Musique")
                badMusic.isEmpty() -> selfAdd("Musique", TestMark.OK, "${s.musicFiles.size} piste(s) lisible(s) : ${s.musicFiles.keys.sorted().joinToString()} · ${MediaLog.summary()}")
                else -> selfAdd("Musique", TestMark.KO, "piste(s) illisible(s) : ${badMusic.sorted().joinToString()}")
            }
        }
    }

    private suspend fun Run.checkRoms() {
        var waited = 0
        while (state.value.coversBusy && waited++ < 240) {
            state.update { it.copy(selfTest = it.selfTest.copy(item = "Reconnaissance des jeux en cours…" + (it.identifyPercent?.let { p -> " $p %" } ?: ""))) }
            delay(1000)
        }
        val s = state.value
        if (s.coversBusy) selfAdd("Analyse des ROMs", TestMark.WARN, "la reconnaissance n'est pas finie après 4 minutes")
        val ok = s.romChecks.values.count { it is RomCheck.Ok }
        val unknown = s.romChecks.values.count { it is RomCheck.Unknown }
        val broken = s.romChecks.values.count { it is RomCheck.Broken }
        if (s.romChecks.isEmpty()) selfAdd("Analyse des ROMs", TestMark.INFO, "aucun jeu analysé pour l'instant (ouvre la bibliothèque et laisse finir la reconnaissance)")
        else selfAdd("Analyse des ROMs", if (broken > 0) TestMark.WARN else TestMark.OK, "$ok conforme(s), $unknown inconnue(s), $broken abîmée(s)" + if (broken > 0) " : voir « Analyser les ROMs »" else "")
        selfAdd("Cartouches", TestMark.INFO, vm.images.identifier.summary)
        selfAdd("Disques", TestMark.INFO, vm.images.discIdentifier.summary)
        val roms = s.library.size
        if (roms > 0) selfAdd("Jaquettes", TestMark.INFO, "${s.library.count { g -> s.covers[g.path] != null || s.coverUrls[g.path] != null }} sur $roms · supports ${s.supportImages.size} sur $roms")
    }

    private suspend fun Run.checkDisplay() {
        val display = attempt { (context.getSystemService(android.content.Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager).getDisplay(android.view.Display.DEFAULT_DISPLAY) }.getOrNull()
        if (display != null) {
            val max = display.supportedModes.maxOfOrNull { it.refreshRate } ?: display.refreshRate
            val hz = display.refreshRate
            selfAdd("Écran", if (hz + 1f >= max) TestMark.OK else TestMark.WARN, "${hz.toInt()} Hz en ce moment, ${max.toInt()} Hz au maximum" + if (hz + 1f >= max) "" else " (l'appli demande ${max.toInt()} Hz : vérifie la fréquence dans les réglages d'affichage du téléphone)")
        }
        if (ready) {
            val g = shizuku.exec("dumpsys gfxinfo ${context.packageName} 2>/dev/null | grep -E 'Total frames rendered|Janky frames|90th percentile|95th percentile'").output
            val frames = Regex("Total frames rendered: (\\d+)").find(g)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val janky = Regex("Janky frames: \\d+ \\(([\\d.,]+)%\\)").find(g)?.groupValues?.get(1)?.replace(',', '.')?.toFloatOrNull()
            val p90 = Regex("90th percentile: (\\d+)ms").find(g)?.groupValues?.get(1)
            when {
                frames < 300 || janky == null -> selfAdd("Fluidité", TestMark.INFO, "pas assez d'images mesurées ($frames) : parcours la bibliothèque une minute, puis relance l'auto-test")
                else -> selfAdd("Fluidité", if (janky < 15f) TestMark.OK else TestMark.WARN, "$janky % d'images en retard sur $frames" + (p90?.let { " · 90 % des images en moins de $it ms" } ?: ""))
            }
        }
        val pads = android.view.InputDevice.getDeviceIds().toList().mapNotNull { id -> android.view.InputDevice.getDevice(id) }
            // Les périphériques « uinput » sont des entrées logicielles du constructeur (Xiaomi…), pas une manette.
            .filter { it.sources and android.view.InputDevice.SOURCE_GAMEPAD == android.view.InputDevice.SOURCE_GAMEPAD && !it.isVirtual && !it.name.startsWith("uinput", ignoreCase = true) }.map { it.name }
        selfAdd("Manettes détectées", if (pads.isEmpty()) TestMark.INFO else TestMark.OK, pads.joinToString().ifEmpty { "aucune" })
        state.update { it.copy(selfTest = it.selfTest.copy(padFound = pads.isNotEmpty())) }
    }

    private suspend fun Run.takeCaptures() {
        if (!captures) { selfAdd("Captures", TestMark.INFO, "non demandées (case non cochée)"); return }
        if (!ready) { selfAdd("Captures", TestMark.WARN, "impossibles : Shizuku n'est pas prêt"); return }
        val present = state.value.library.map { it.system }.distinct()
        fun pick(order: List<String>, media: String) = order.firstOrNull { it in present } ?: present.firstOrNull { LibrarySystems.media(it) == media }
        val cart = pick(listOf("gba", "snes", "gb", "gbc", "nes", "megadrive", "n64", "nds"), "cart")
        val disc = pick(listOf("gc", "psx", "saturn", "dreamcast", "ps2", "wii"), "disc")
        val dir = "/storage/emulated/0/OdinSetup/.captures"
        val shots = ArrayList<Pair<String, String>>()
        suspend fun shot(label: String) { val f = "$dir/c${shots.size}.png"; shizuku.exec("screencap -p $f"); shots += label to f }
        val oldView = state.value.frontView
        var seq = 0
        fun show(system: String?, view: String, insert: Boolean = false, board: Int = -1) { val d = Demo(system, insert, ++seq, board); state.update { it.copy(frontView = view, demo = d) } }
        hideHeadsUp()
        shizuku.exec("rm -rf $dir; mkdir -p $dir")
        state.update { it.copy(selfTest = it.selfTest.copy(capturing = true)) }
        try {
            show(null, oldView); delay(2000); shot("ruban des consoles")
            // Photos des consoles, six par image : elles servent à placer le couvercle ou la fente de chacune pour l'insertion.
            val boards = (state.value.consolePhotos.size + 5) / 6
            for (pg in 0 until boards) { show(null, oldView, board = pg); delay(1800); shot("photos des consoles, planche ${pg + 1}/$boards") }
            for (sys in listOfNotNull(cart, disc)) {
                val name = RomSystems.label(sys)
                show(sys, "carousel"); delay(2500); shot("$name · carrousel")
                if (sys == disc) { delay(350); shot("$name · carrousel, un instant plus tard (rotation du disque)") }
                show(sys, "grid"); delay(1500); shot("$name · grille")
                show(sys, "list"); delay(1500); shot("$name · liste")
            }
            // Insertion au ralenti ×3 sur chaque console dont la vraie photo s'anime : cinq images réparties sur toute l'animation,
            // pour contrôler que le couvercle, la fente et l'écran tombent au bon endroit.
            val photos = state.value.consolePhotos.keys
            val views = scanConsoleViews()
            for (sys in state.value.library.map { it.system }.distinct().sorted()) {
                if (sys == RomSystems.PORTS) continue
                val name = RomSystems.label(sys)
                show(sys, "carousel"); delay(1800)
                // L'animation annonce elle-même sa durée en démarrant : les cinq images tombent juste, quelle que soit la console.
                demoInsertMs = 0L
                show(sys, "carousel", insert = true)
                val asked = android.os.SystemClock.elapsedRealtime()
                while (demoInsertMs == 0L && android.os.SystemClock.elapsedRealtime() - asked < 4000) delay(40)
                if (demoInsertMs == 0L) { selfAdd("Insertion · $name", TestMark.WARN, "l'animation n'a pas démarré"); continue }
                val total = demoInsertMs
                val t0 = demoInsertAt
                for ((i, at) in listOf(0.20f, 0.42f, 0.60f, 0.74f, 0.88f).withIndex()) {
                    delay(((total * at).toLong() - (android.os.SystemClock.elapsedRealtime() - t0)).coerceAtLeast(0))
                    shot("$name · insertion au ralenti ×3, image ${i + 1}/5")
                }
                delay((total + 1200 - (android.os.SystemClock.elapsedRealtime() - t0)).coerceAtLeast(300))
            }
        } finally {
            state.update { it.copy(frontView = oldView, demo = null, selfTest = it.selfTest.copy(capturing = false)) }
            restoreHeadsUp()
        }
        val out = ArrayList<Pair<String, String>>()
        withContext(Dispatchers.IO) {
            for ((label, f) in shots) {
                val local = File(context.cacheDir, "capture.png")
                if (fileAccess.copyTo(f, local, 60_000_000L)) encodeCapture(local)?.let { out += label to it }
                local.delete()
            }
        }
        shizuku.exec("rm -rf $dir")
        selfCaptures = out
        selfAdd("Captures", if (out.isNotEmpty()) TestMark.OK else TestMark.WARN,
            if (out.isNotEmpty()) "${out.size} image(s) jointe(s) à l'envoi (publiques sur GitHub)" else "aucune image n'a pu être prise")
    }

    /** Les captures sont publiques : aucune notification privée ne doit surgir dessus. L'ancien réglage est noté avant d'être changé. */
    private suspend fun hideHeadsUp() {
        if (prefs.headsUpToRestore == null) {
            prefs.headsUpToRestore = shizuku.exec("settings get global $HEADS_UP").output.trim().takeIf { it == "0" || it == "1" } ?: "1"
        }
        shizuku.exec("settings put global $HEADS_UP 0")
    }

    /** Remet les notifications surgissantes. Dans sa propre tâche : un auto-test arrêté les rend aussi, et l'ouverture suivante réessaie. */
    fun restoreHeadsUp() {
        val old = prefs.headsUpToRestore ?: return
        scope.launch {
            if (attempt { shizuku.exec("settings put global $HEADS_UP $old").ok }.getOrDefault(false)) prefs.headsUpToRestore = null
        }
    }

    fun stopSelfTest() { selfTestJob?.cancel() }

    /** Fin du test de manette : [pressed] = boutons reçus. */
    fun selfTestPad(pressed: Set<androidx.compose.ui.input.key.Key>) {
        if (state.value.selfTest.stage != 2) return
        val missing = PadTest.required.filter { it.first !in pressed }.map { it.second }
        val extra = PadTest.optional.filter { it.first in pressed }.map { it.second }
        when {
            pressed.isEmpty() -> selfAdd("Boutons de la manette", if (state.value.selfTest.padFound) TestMark.WARN else TestMark.INFO, if (state.value.selfTest.padFound) "aucun bouton reçu (test passé)" else "pas de manette branchée, non testé")
            missing.isEmpty() -> selfAdd("Boutons de la manette", TestMark.OK, "tous reçus" + if (extra.isNotEmpty()) " (+ ${extra.joinToString()})" else "")
            else -> selfAdd("Boutons de la manette", TestMark.KO, "non reçus : ${missing.joinToString()}")
        }
        state.update { it.copy(selfTest = it.selfTest.copy(stage = 3)) }
    }

    /** Fin des questions « ça te va ? ». null : « je ne sais pas ». */
    fun selfTestAnswers(answers: List<Boolean?>) {
        if (state.value.selfTest.stage != 3) return
        selfTestQuestions.forEachIndexed { i, q ->
            val a = answers.getOrNull(i)
            selfAdd("Ton avis", when (a) { true -> TestMark.OK; false -> TestMark.KO; null -> TestMark.INFO }, q + " " + when (a) { true -> "Oui"; false -> "Non"; null -> "Je ne sais pas" })
        }
        state.update { it.copy(selfTest = it.selfTest.copy(stage = 4, showResult = true)) }
        saveSelfTest()
    }

    fun closeSelfTestResult() = state.update { it.copy(selfTest = it.selfTest.copy(showResult = false)) }

    private fun selfTestReport(): String {
        val s = state.value
        val ctx = context
        val me = attempt { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        return "Auto-test · Odin Setup v$me · ${s.info.manufacturer} ${s.info.model} (${s.info.marketName.ifBlank { "-" }})\n" +
            "${s.selfTest.lines.count { it.mark == TestMark.OK }} réussi(s), ${s.selfTest.warnings} à regarder, ${s.selfTest.failures} échec(s)\n" +
            s.selfTest.lines.joinToString("\n") { it.text } +
            (if (selfLaunchDetails.isBlank()) "" else "\n\nDétail des lancements ratés :\n$selfLaunchDetails")
    }

    private fun saveSelfTest() = core.writeLater { File(context.filesDir, "last_selftest.log").writeText(selfTestReport()) }

    fun sendSelfTest(note: String) {
        val st = state.value.selfTest
        if (st.stage != 4 || st.sending) return
        state.update { it.copy(selfTest = it.selfTest.copy(sending = true, sent = null)) }
        scope.launch {
            val s = state.value
            val title = "Auto-test ${s.info.marketName.ifBlank { s.info.model }} · ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.FRANCE).format(Date())}"
            val msg = when (val r = DiagnosticUploader(client, prefs.githubToken).send(title, note, selfTestReport(), selfCaptures)) {
                is DiagnosticUploader.Result.Sent -> "Envoyé : diagnostic n° ${r.number}. Dis simplement « fait » à Claude."
                is DiagnosticUploader.Result.Failed -> r.message
            }
            state.update { it.copy(selfTest = it.selfTest.copy(sending = false, sent = msg)) }
        }
    }

    private companion object { const val HEADS_UP = "heads_up_notifications_enabled" }
}
