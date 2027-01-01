package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.autosetup.AspectChoice
import app.odinsetup.autosetup.BiosStatus
import app.odinsetup.autosetup.ConfirmButton
import app.odinsetup.autosetup.DetectedRomFolder
import app.odinsetup.autosetup.ManualStep
import app.odinsetup.autosetup.MenuTheme
import app.odinsetup.autosetup.RetroUpscale
import app.odinsetup.autosetup.RomPlan
import app.odinsetup.autosetup.SetupChoices
import app.odinsetup.autosetup.ShaderChoice
import app.odinsetup.autosetup.UpscaleLevel
import app.odinsetup.booster.BoostOptions
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.catalog.ConsoleGroup
import app.odinsetup.catalog.Homebrew
import app.odinsetup.catalog.ModCatalog
import app.odinsetup.catalog.ModSource
import app.odinsetup.catalog.PortCatalog
import app.odinsetup.catalog.PortInfo
import app.odinsetup.library.Cheat
import app.odinsetup.library.Game
import app.odinsetup.library.GameInfo
import app.odinsetup.library.PeanutsBadge
import app.odinsetup.library.RenamePlan
import app.odinsetup.library.RomCheck
import app.odinsetup.library.StoredGame
import app.odinsetup.library.UnreadFile

data class LogLine(val text: String, val error: Boolean)

/** Jeux que l'utilisateur veut supprimer. [size] : place occupée avec toutes leurs pistes, en octets (null : en cours de calcul). [open] : l'un d'eux tourne encore. */
data class DeleteAsk(val games: List<Game>, val size: Long? = null, val files: Int = 0, val open: Boolean = false)

/** Question posée quand un jeu est demandé alors qu'un autre est encore ouvert dans le même émulateur. */
data class SwitchAsk(val pkg: String, val openTitle: String, val game: Game)

data class AppUi(
    val profiles: List<DeviceProfile> = emptyList(),
    val detected: DeviceProfile? = null,
    val manualProfileId: String? = null,
    val info: DeviceInfo = DeviceInfo("", "", ""),
    val controllers: List<String> = emptyList(),
    val controlMode: ControlMode = ControlMode.AUTO,
    val aspect: AspectChoice = AspectChoice.ORIGINAL_4_3,
    val confirm: ConfirmButton = ConfirmButton.SOUTH,
    val shader: ShaderChoice = ShaderChoice.NONE,
    val menuTheme: MenuTheme = MenuTheme.OZONE,
    val glassStyle: Boolean = false,
    val frontView: String = "carousel",
    val supportsDir: String = "OdinSetup/Supports",
    val supportImages: Map<String, String> = emptyMap(),
    val consolePhotos: Map<String, String> = emptyMap(),
    /** Vues détourées posées dans OdinSetup/Assets/Consoles : console → (vue → fichier). */
    val consoleViews: Map<String, Map<String, String>> = emptyMap(),
    /** Logo de chaque console (ScreenScraper, ou image posée dans OdinSetup/Assets/Logos). */
    val consoleLogos: Map<String, String> = emptyMap(),
    /** Vidéos d'aperçu téléchargées : chemin du jeu → fichier. */
    val videos: Map<String, String> = emptyMap(),
    val dlVideos: Boolean = false,
    val dlInfos: Boolean = true,
    val dlTitles: Boolean = true,
    /** Fiches des jeux gardées sur l'appareil : chemin du jeu → année, genre, joueurs, note, résumé. */
    val gameInfos: Map<String, GameInfo> = emptyMap(),
    val previewMode: String = "mute",
    val musicOn: Boolean = true,
    /** Musiques d'ambiance trouvées : console (ou « menu ») → fichier. */
    val musicFiles: Map<String, String> = emptyMap(),
    val favorites: Set<String> = emptySet(),
    val recents: List<String> = emptyList(),
    /** Temps de jeu : par jeu (chemin → secondes) et par jour (date → secondes). */
    val playTotals: Map<String, Long> = emptyMap(),
    val playDays: Map<String, Long> = emptyMap(),
    /** Nombre de parties et date de la dernière, par jeu. */
    val playCounts: Map<String, Long> = emptyMap(),
    val playLast: Map<String, Long> = emptyMap(),
    /** Jeux marqués « terminé », et collections de l'utilisateur (nom → chemins). */
    val finished: Set<String> = emptySet(),
    val collections: Map<String, List<String>> = emptyMap(),
    /** Profil de puissance choisi (« eco », « equilibre », « max ») ; vide : réglage de l'appareil. */
    val powerProfile: String = "",
    /** Mode Salon : le réglage (« auto », « on », « off ») et s'il est actif en ce moment. */
    val salonMode: String = "auto",
    val salonActive: Boolean = false,
    /** Explication affichée quand un jeu ne se lance pas, ou null. */
    val launchDiag: LaunchDiag? = null,
    /** Atelier › À régler : consoles sans émulateur, et fréquence de l'écran (actuelle, maximale). */
    val noEmulator: List<String> = emptyList(),
    val screenHz: Pair<Int, Int>? = null,
    /** Partage du dossier Gaming vers un autre appareil, en cours ou non. */
    val share: ShareUi? = null,
    val shareMsg: String? = null,
    /** Nom du thème de couleurs. */
    val theme: String = "Ambre",
    /** Catalogue homebrew : la page affichée, et les jeux déjà installés (identifiant du site → chemin du fichier). */
    val hb: HbUi = HbUi(),
    val hbInstalled: Map<String, String> = emptyMap(),
    /** Dépôts suivis, et leur dernière vérification. */
    val followed: List<Followed> = emptyList(),
    val reposBusy: Boolean = false,
    val reposMsg: String? = null,
    /** Ce que l'appli a installé, mis à jour ou appliqué, du plus récent au plus ancien. */
    val history: List<HistoryLine> = emptyList(),
    /** Patchs posés dans le dossier OdinSetup/Patchs, et copies de jeux déjà patchées (chemin de la copie → nom du patch). */
    val patches: List<PatchFile> = emptyList(),
    val patchBusy: Boolean = false,
    val patchMsg: String? = null,
    val patched: Map<String, String> = emptyMap(),
    /** Version d'avant gardée pour chaque appli mise à jour (paquet → version), et mises à jour ignorées après un retour en arrière (appli → version). */
    val rollbacks: Map<String, String> = emptyMap(),
    val held: Map<String, String> = emptyMap(),
    val keepPrevious: Boolean = true,
    /** Appareil prêt pour les jeux PC (DroidDeck) ? null tant que rien n'a été vérifié. */
    val pcCheck: PcCheck? = null,
    val pcChecking: Boolean = false,
    /** Fiche de jeu ouverte (chemin du jeu), ou null. */
    val fiche: String? = null,
    /** Jeu dont l'insertion se joue par-dessus l'écran avant son lancement (chemin), ou null. */
    val insertPath: String? = null,
    /** Console à ouvrir dans l'onglet Jeux (demandée depuis l'accueil), ou null. */
    val openSystem: String? = null,
    /** Jeux restés ouverts en arrière-plan : paquet de l'émulateur → chemin du jeu. */
    val openGames: Map<String, String> = emptyMap(),
    /** Icônes des applis de « Ports & Natif » : chemin du jeu → fichier. */
    val portIcons: Map<String, String> = emptyMap(),
    /** Vrai quand l'appli lit elle-même les fichiers du stockage (sinon tout passe par Shizuku, plus lentement). */
    val directFiles: Boolean = false,
    /** Réglage « Lecture directe des fichiers » (ce que l'utilisateur veut ; [directFiles] dit si Android l'a réellement accordée). */
    val directFilesWanted: Boolean = true,
    /** Réglage : fermer l'émulateur du jeu quitté quand on revient dans l'appli. */
    val closeOnReturn: Boolean = false,
    val supportsMsg: String? = null,
    val ssBusy: Boolean = false,
    val libraryWelcomed: Boolean = true,
    val dlSupports: Boolean = true,
    val dlConsoles: Boolean = true,
    val imagesCacheKo: Long = 0,
    val ssMsg: String? = null,
    val frontBg: String = "mix",
    val retroUpscale: RetroUpscale = RetroUpscale.FHD,
    val integerScale: Boolean = false,
    val widescreen3d: Boolean = true,
    val smoothStretch: Boolean = true,
    val todoDone: Set<String> = emptySet(),
    val allowDebloat: Boolean = false,
    val applyUnverified: Boolean = true,
    val sharedCoresDir: Boolean = false,
    val shizuku: ShizukuShell.State = ShizukuShell.State.NOT_RUNNING,
    val shizukuInstalled: Boolean = false,
    val shizukuDownload: Float? = null,
    val dryRun: Boolean = false,
    val running: Boolean = false,
    /** Non null : l'installation silencieuse est bloquée, on attend le choix de l'utilisateur. */
    val installBlocked: String? = null,
    /** Émulateur choisi pour un jeu précis : chemin du jeu → paquet. */
    val gameEmu: Map<String, String> = emptyMap(),
    /** Catégorie des réglages ouverte ; null = le menu des catégories. */
    val settingsCat: String? = null,
    /** Un autre jeu est encore ouvert dans l'émulateur qu'on s'apprête à relancer. */
    val switchAsk: SwitchAsk? = null,
    val stepTitle: String = "",
    val progress: Float = 0f,
    val currentItem: String? = null,
    val itemProgress: Float? = null,
    /** État de chaque étape d'installation : null = à venir, true = OK, false = erreur. */
    val stepStates: Map<Int, Boolean> = emptyMap(),
    val currentStep: Int = 0,
    val log: List<LogLine> = emptyList(),
    // --- Assistant ---
    val step: Int = 0,
    val emulators: List<EmuChoice> = emptyList(),
    val selectedEmus: Set<String> = emptySet(),
    val volumes: List<StorageChoice> = emptyList(),
    val storageBase: String = "/storage/emulated/0",
    /** Dossier ROMs choisi à la main (null = « ROMs » à la racine du stockage choisi). */
    val romsRootOverride: String? = null,
    val scanRoots: List<String> = listOf("/storage/emulated/0/Download", "/storage/emulated/0/Documents"),
    val detectedRomFolders: List<DetectedRomFolder> = emptyList(),
    val detecting: Boolean = false,
    val destFolders: Map<String, String> = emptyMap(),
    val library: List<Game> = emptyList(),
    val libraryBusy: Boolean = false,
    val libraryScanned: Boolean = false,
    val libraryMsg: String? = null,
    /** Fichiers compressés trouvés dans les dossiers de jeux et que l'appli ne lit pas : console → (extension → nombre). */
    val skippedArchives: Map<String, Map<String, Int>> = emptyMap(),
    /** Nombre de fichiers compressés déjà annoncés (la fenêtre a été ouverte) : le bandeau ne revient que si ce nombre change. */
    val archivesSeen: Int = 0,
    /** Fenêtre « Fichiers compressés » ouverte. */
    val archivesOpen: Boolean = false,
    /** Fichiers du dossier de jeux qui ne peuvent pas s'afficher, avec leur raison (compressé, mauvais format, mauvais dossier). */
    val unread: List<UnreadFile> = emptyList(),
    /** Jeux mis de côté par l'utilisateur : hors de [library], donc absents de tous les écrans sauf « Mis de côté ». */
    val aside: List<Game> = emptyList(),
    /** Jeux qui ne se lancent pas, ou signalés par l'utilisateur : chemin → raison. */
    val problems: Map<String, String> = emptyMap(),
    /** Suppression demandée, en attente de la réponse de l'utilisateur. */
    val deleteAsk: DeleteAsk? = null,
    /** Corbeille : ce qu'elle contient, et sa taille (null : pas encore mesurée). */
    val trash: List<StoredGame> = emptyList(),
    val trashSize: Long? = null,
    val trashOpen: Boolean = false,
    /** Codes de triche du jeu ouvert ; null : fenêtre fermée. */
    val cheat: CheatUi? = null,
    /** Jeux qui ont des codes de triche posés. */
    val cheatGames: Set<String> = emptySet(),
    /** Catalogue des émulateurs : date de la copie en service (null : celle livrée avec l'appli), et relecture en cours. */
    val catalogAt: Long? = null,
    val catalogBusy: Boolean = false,
    val catalogMsg: String? = null,
    /** Listes tenues en ligne : ports et sources de mods. */
    val ports: List<PortInfo> = PortCatalog.all,
    val mods: List<ModSource> = ModCatalog.all,
    /** Temps de jeu par jour et par jeu : (date, chemin) → secondes. */
    val playLog: Map<Pair<String, String>, Long> = emptyMap(),
    /** Applis installées par l'utilisateur (nom affiché, paquet) : sert à relier un dépôt ajouté à l'une d'elles. Null : pas encore lues. */
    val userApps: List<Pair<String, String>>? = null,
    /** chemin du jeu → nom de la jaquette libretro la plus proche. */
    val covers: Map<String, String> = emptyMap(),
    val coversBusy: Boolean = false,
    /** Avancement (0-100) de la reconnaissance des jeux par leur contenu ; null quand elle ne tourne pas. */
    val identifyPercent: Int? = null,
    val contentMatched: Int = 0,
    /** Jeux Switch : chemin → verdict Peanuts Native (natif, mise à jour à vérifier, ou émulateur). */
    val peanutsBadges: Map<String, PeanutsBadge> = emptyMap(),
    val peanutsListSize: Int = 0,
    /** Analyse des ROMs de cartouche : chemin → verdict (conforme, inconnue, abîmée). */
    val romChecks: Map<String, RomCheck> = emptyMap(),
    val romReportOpen: Boolean = false,
    /** Catégorie « Ports & Natif » : chemin fictif du jeu → nom de paquet de l'appli à ouvrir. */
    val portPackages: Map<String, String> = emptyMap(),
    /** Images perso de /storage/emulated/0/OdinSetup/Assets : nom (sans extension, minuscules) → fichier copié dans l'appli. */
    val customAssets: Map<String, String> = emptyMap(),
    val iconPackBusy: Boolean = false,
    val iconPackMsg: String? = null,
    val romDeleteConfirm: Boolean = false,
    val canRestoreRoms: Boolean = false,
    /** Ce qu'il reste à faire à la main (Android ne laisse pas l'appli le faire). */
    val manualSteps: List<ManualStep> = emptyList(),
    val manualBusy: Boolean = false,
    /** Avancement du test des cœurs RetroArch (ex. « mgba 3/9 »), null hors test. */
    val coresTest: String? = null,
    val coresFraction: Float = 0f,
    /** Résultat du dernier test des cœurs, une ligne par cœur. */
    val coresReport: List<String> = emptyList(),
    /** chemin du jeu → adresse d'une affiche SteamGridDB (jeux sans jaquette libretro). */
    val coverUrls: Map<String, String> = emptyMap(),
    val renamePlan: RenamePlan? = null,
    val canUndoRename: Boolean = false,
    val boost: BoostOptions = BoostOptions(),
    val installCores: Boolean = true,
    val useTurnip: Boolean = true,
    val setupDone: Boolean = false,
    // --- ROMs ---
    val romPlan: RomPlan? = null,
    val romChoices: Map<String, String?> = emptyMap(),
    val romBusy: String? = null,
    val romBusyFraction: Float? = null,
    val romReport: List<LogLine> = emptyList(),
    val resetLog: List<LogLine> = emptyList(),
    val resetProgress: Float? = null,
    val importRunning: Boolean = false,
    val importProgress: Float? = null,
    val importItem: String? = null,
    val importLog: List<LogLine> = emptyList(),
    val reapplyRunning: Boolean = false,
    val reapplyLog: List<LogLine> = emptyList(),
    val firstLaunchRunning: Boolean = false,
    val firstLaunchItem: String? = null,
    /** Émulateur ouvert qui attend que l'utilisateur ait choisi ses dossiers. */
    val firstLaunchWait: String? = null,
    val diagRunning: Boolean = false,
    val diagProgress: Float? = null,
    val diagItem: String? = null,
    val diagReport: String? = null,
    val selfTest: SelfTestUi = SelfTestUi(),
    val demo: Demo? = null,
    /** Mode console affiché : l'en-tête et les onglets des outils s'effacent pour lui laisser tout l'écran. */
    val immersive: Boolean = false,
    val selfUpdateRunning: Boolean = false,
    val selfUpdateProgress: Float? = null,
    val selfUpdateMsg: String? = null,
    val biosStatus: List<BiosStatus> = emptyList(),
    val biosChecking: Boolean = false,
    val diagSending: Boolean = false,
    val diagSent: String? = null,
    val resetItem: String? = null,
    // --- Onglet « Mes applis » ---
    val appsSel: Set<String> = emptySet(),
    val appsRemote: Map<String, String> = emptyMap(),
    val appsChecking: Boolean = false,
    val appsBusy: String? = null,
    val appsProgress: Float? = null,
    val appsItem: String? = null,
    val appsItemProgress: Float? = null,
    val appsLog: List<LogLine> = emptyList(),
    val resetting: Boolean = false,
    val boosterLines: List<LogLine> = emptyList(),
    val message: String? = null,
) {
    /** Ce qui cloche avec ce jeu, en une phrase courte ; null si rien n'est connu. */
    fun issueOf(path: String): String? {
        when (val c = romChecks[path]) {
            is RomCheck.Broken -> return "Fichier abîmé : ${c.reason}"
            is RomCheck.Unknown -> if (c.reason.startsWith("jeu 3DS chiffré") || "XISO" in c.reason) return c.reason.replaceFirstChar { it.uppercase() }
            else -> {}
        }
        return when (problems[path]) {
            null -> null
            "coeur" -> "Pas lancé : RetroArch n'a pas le cœur de cette console"
            "refus" -> "Pas lancé : l'émulateur a refusé ce fichier"
            "ferme" -> "Se ferme tout seul au lancement"
            else -> "Signalé par toi comme buggé"
        }
    }

    /** Fichiers compressés à annoncer par le bandeau : zéro une fois la fenêtre lue, tant que leur nombre ne change pas. */
    /** Une installation ou un réglage est en cours : Android peut demander une confirmation par-dessus l'appli. */
    val awaitsAndroid: Boolean get() = (running || appsBusy != null || reapplyRunning || selfUpdateRunning) && coresTest == null
    /** Une opération pendant laquelle l'écran d'attente peut être affiché. */
    val longOperation: Boolean get() = running || appsBusy != null || reapplyRunning || selfUpdateRunning || coresTest != null || firstLaunchRunning || selfTest.stage == 1
    val archivesToTell: Int get() = skippedArchives.values.sumOf { it.values.sum() }.let { if (it == archivesSeen) 0 else it }
    val active: DeviceProfile? get() = profiles.firstOrNull { it.id == manualProfileId } ?: detected
    val gamepadConnected: Boolean get() = controllers.isNotEmpty()
    val touchOverlays: Boolean get() = ControlsResolver.touchOverlays(controlMode, active, gamepadConnected)
    /** Résolution des consoles 3D : celle du profil de puissance choisi, sinon celle conseillée pour l'appareil. */
    val upscale: UpscaleLevel get() = when (powerProfile) {
        "eco" -> UpscaleLevel.LOW
        "max" -> UpscaleLevel.MAX
        else -> if (active?.upscale == "low") UpscaleLevel.LOW else UpscaleLevel.HIGH
    }
    val choices: SetupChoices
        get() = SetupChoices(aspect, confirm, shader, upscale, touchOverlays, menuTheme, retroUpscale, integerScale, widescreen3d, smoothStretch)
    /** Dossier unique à copier sur l'appareil : BIOS, clés, firmwares et jeux. */
    val gamingRoot: String get() = "$storageBase/Gaming"
    val romsRoot: String get() = romsRootOverride ?: "$gamingRoot/Roms"
    val biosRoot: String get() = "$gamingRoot/BIOS"
}

data class JournalSummary(val packages: List<String>, val files: Int, val dirs: Int, val romMoves: Boolean, val systemBackup: Boolean) {
    val isEmpty get() = packages.isEmpty() && files == 0 && dirs == 0 && !romMoves && !systemBackup
}

/** Une vérification du diagnostic de lancement : [ok] null quand elle est sans objet. */
data class DiagCheck(val label: String, val value: String, val ok: Boolean?)

/**
 * Pourquoi un jeu ne s'est pas lancé. [kind] : « shizuku », « emulateur », « coeur », « fichier », « bios », « refus », « ferme ».
 * [repair] : libellé du bouton de réparation, ou null quand il n'y a que le diagnostic à envoyer.
 */
data class LaunchDiag(val gameTitle: String, val systemLabel: String, val kind: String, val headline: String, val text: String, val checks: List<DiagCheck>, val repair: String?)

/** Partage en cours : adresse et code à saisir sur l'autre appareil, ce qui est proposé et ce qui est déjà parti. */
data class ShareUi(val address: String, val code: String, val files: Int, val bytes: Long, val withGames: Boolean, val sentFiles: Long = 0, val sentBytes: Long = 0)

/** Page du catalogue homebrew affichée. [installing] : identifiant du jeu en cours de téléchargement. */
data class HbUi(
    val platform: String = "GB", val type: String = "game", val query: String = "", val entries: List<Homebrew> = emptyList(),
    val page: Int = 0, val pages: Int = 0, val total: Int = 0, val loading: Boolean = false, val error: String? = null, val installing: String? = null,
)

/** Dépôt suivi : [seen] est la version déjà vue par l'utilisateur, [latest] la dernière publiée (vide si pas encore vérifiée). */
data class Followed(val key: String, val seen: String, val latest: String, val checkedAt: Long) {
    val isNew: Boolean get() = latest.isNotEmpty() && latest != seen
    val label: String get() = key.substringAfter('/')
}

data class HistoryLine(val at: Long, val text: String, val error: Boolean)

/** Patch trouvé dans le dossier de l'utilisateur. [target] : chemin du jeu reconnu pour ce patch, ou null. */
data class PatchFile(val path: String, val name: String, val format: String, val sourceSize: Long?, val sourceCrc: Long?, val target: String?)

/**
 * Ce que l'appli a relevé sur l'appareil pour les jeux PC. [childLimitOff] : la limite Android des « processus enfants » est levée
 * (null : pas lisible ou sans objet). [sdk] : niveau d'API Android.
 */
data class PcCheck(val gpu: String, val adreno: Int?, val ramGb: Int, val freeGb: Long, val childLimitOff: Boolean?, val sdk: Int, val note: String? = null) {
    /** DroidDeck annonce une puce Adreno 730 ou plus récente. */
    val gpuOk: Boolean get() = adreno != null && adreno >= 730
    val ramOk: Boolean get() = ramGb >= 12
    /** La limite n'existe qu'à partir d'Android 12. */
    val childLimitMatters: Boolean get() = sdk >= 31
}

data class EmuChoice(
    val id: String, val name: String, val group: ConsoleGroup, val installedVersion: String?, val recommended: Boolean,
    val why: String? = null, val packages: List<String> = emptyList(),
    /** Adresse du dépôt de l'appli, en minuscules et sans barre finale. */
    val url: String = "",
    /** Ce que fait l'appli, en une phrase, et la page de son auteur. */
    val about: String = "", val page: String = "",
)

/** Fenêtre « Codes de triche » d'un jeu : les listes qui existent pour lui, celle qui est ouverte, et les codes allumés. */
data class CheatUi(
    val game: Game, val busy: Boolean = true, val lists: List<String> = emptyList(), val list: String? = null,
    val text: String = "", val cheats: List<Cheat> = emptyList(), val on: Set<Int> = emptySet(),
    /** Codes allumés dans le fichier déjà posé (vide : rien n'est posé). */
    val saved: Set<Int> = emptySet(), val savedList: String? = null, val error: String? = null,
) {
    val changed: Boolean get() = on != saved || (on.isNotEmpty() && list != savedList)
}

/** État de départ : tout ce que l'utilisateur a réglé ou accumulé lors des ouvertures précédentes. */
internal fun savedState(context: android.content.Context, prefs: Prefs): AppUi =
    AppUi(
        info = DeviceInfo.fromBuild(context), controlMode = prefs.controlMode, aspect = prefs.aspect, confirm = prefs.confirm,
        shader = prefs.shader, menuTheme = prefs.menuTheme, glassStyle = prefs.glassStyle, frontView = prefs.frontView, supportsDir = prefs.supportsDir, frontBg = prefs.frontBg, manualProfileId = prefs.manualProfileId,
        applyUnverified = prefs.applyUnverified, sharedCoresDir = prefs.sharedCoresDir,
        romsRootOverride = prefs.romsRootOverride, storageBase = prefs.storageBase ?: "/storage/emulated/0",
        libraryWelcomed = prefs.libraryWelcomed, dlSupports = prefs.dlSupports, dlConsoles = prefs.dlConsoles, dlVideos = prefs.dlVideos, dlInfos = prefs.dlInfos, dlTitles = prefs.dlTitles,
        previewMode = prefs.previewMode, musicOn = prefs.musicOn, favorites = prefs.favorites, recents = prefs.recents, theme = prefs.theme, powerProfile = prefs.powerProfile, salonMode = prefs.salonMode, keepPrevious = prefs.keepPrevious, history = readHistory(prefs), followed = readFollowed(prefs), archivesSeen = prefs.archivesSeen, problems = prefs.problems, openGames = prefs.openGames, playLog = prefs.playLog,
        hbInstalled = readMap(prefs, "homebrew"), gameEmu = readMap(prefs, "game_emu"), cheatGames = readMap(prefs, "cheat_lists").keys, appsRemote = readMap(prefs, "apps_remote"), patched = readMap(prefs, "patched"), held = readMap(prefs, "held"),
        playTotals = prefs.playTotals, playDays = prefs.playDays, playCounts = prefs.playCounts, playLast = prefs.playLast, finished = prefs.finished, collections = prefs.collections,
        directFilesWanted = prefs.directFiles,
        closeOnReturn = prefs.closeOnReturn,
    )

internal fun readMap(prefs: Prefs, key: String): Map<String, String> =
    prefs.lines(key).mapNotNull { l -> val i = l.indexOf('\t'); if (i <= 0) null else l.substring(0, i) to l.substring(i + 1) }.toMap()

private fun readHistory(prefs: Prefs): List<HistoryLine> = prefs.lines("history").mapNotNull { l ->
    val f = l.split('\t', limit = 3)
    if (f.size < 3) null else f[0].toLongOrNull()?.let { HistoryLine(it, f[2], f[1] == "1") }
}

internal fun readFollowed(prefs: Prefs): List<Followed> = prefs.lines("followed").mapNotNull { l ->
    val f = l.split('\t')
    if (f.size < 4) null else Followed(f[0], f[1], f[2], f[3].toLongOrNull() ?: 0L)
}
