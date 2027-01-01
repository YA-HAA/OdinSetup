package app.odinsetup.app

import app.odinsetup.library.ContentIdentifier
import app.odinsetup.library.CheatFiles
import app.odinsetup.library.CheatRepository
import app.odinsetup.catalog.ListsRepository
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.library.CoverRepository
import app.odinsetup.library.DiscIdentifier
import app.odinsetup.library.FileAccess
import app.odinsetup.library.Game
import app.odinsetup.library.RomQuarantine
import app.odinsetup.library.PeanutsCompat
import app.odinsetup.library.PeanutsCompatRepository
import app.odinsetup.library.RomRenamer
import app.odinsetup.library.SteamGridCovers
import app.odinsetup.library.SupportDownloader
import app.odinsetup.library.ScreenScraperLogin
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.odinsetup.autosetup.AspectChoice
import app.odinsetup.autosetup.ConfigInjector
import app.odinsetup.autosetup.ConfirmButton
import app.odinsetup.autosetup.FullAutoSetupManager
import app.odinsetup.autosetup.MenuTheme
import app.odinsetup.autosetup.RetroUpscale
import app.odinsetup.autosetup.ProfileBuilder
import app.odinsetup.autosetup.RetroArchCoreInstaller
import app.odinsetup.autosetup.RomOrganizer
import app.odinsetup.autosetup.RomPlan
import app.odinsetup.autosetup.SetupChoices
import app.odinsetup.autosetup.SetupEvent
import app.odinsetup.autosetup.SetupOptions
import app.odinsetup.autosetup.ShaderChoice
import app.odinsetup.autosetup.ShizukuApkInstaller
import app.odinsetup.autosetup.TurnipFetcher
import app.odinsetup.autosetup.UpscaleLevel
import app.odinsetup.booster.Booster
import app.odinsetup.booster.BoostOptions
import app.odinsetup.catalog.ConsoleGroup
import app.odinsetup.catalog.ConsoleMap
import app.odinsetup.catalog.InstallResult
import app.odinsetup.catalog.InstalledTags
import app.odinsetup.booster.Cmd
import app.odinsetup.catalog.UpdateState
import app.odinsetup.catalog.Versions
import app.odinsetup.catalog.SessionInstaller
import app.odinsetup.autosetup.ApkInstaller
import app.odinsetup.autosetup.FallbackApkInstaller
import app.odinsetup.autosetup.GamingImporter
import app.odinsetup.autosetup.LanFetcher
import app.odinsetup.autosetup.DiagnosticUploader
import app.odinsetup.autosetup.UrlRestorer
import app.odinsetup.autosetup.DiagnosticsCollector
import app.odinsetup.autosetup.DiagApp
import app.odinsetup.autosetup.PlannedMove
import app.odinsetup.autosetup.SetupJournal
import app.odinsetup.autosetup.ResetManager
import app.odinsetup.autosetup.ResetOptions
import app.odinsetup.autosetup.DetectedRomFolder
import app.odinsetup.booster.DebloatCatalog
import app.odinsetup.booster.FileBackupStore
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.catalog.ApkDownloader
import app.odinsetup.catalog.CatalogRepository
import app.odinsetup.catalog.CatalogExtras
import app.odinsetup.catalog.acceptsPackage
import app.odinsetup.autosetup.BiosCheck
import app.odinsetup.autosetup.BiosStatus
import app.odinsetup.catalog.Http
import app.odinsetup.catalog.ReleaseResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import rikka.shizuku.Shizuku
import java.io.File

data class LogLine(val text: String, val error: Boolean)

/** Question posée quand un jeu est demandé alors qu'un autre est encore ouvert dans le même émulateur. */
/** Jeux que l'utilisateur veut supprimer. [size] : place occupée avec toutes leurs pistes, en octets (null : en cours de calcul). [open] : l'un d'eux tourne encore. */
data class DeleteAsk(val games: List<app.odinsetup.library.Game>, val size: Long? = null, val files: Int = 0, val open: Boolean = false)

data class SwitchAsk(val pkg: String, val openTitle: String, val game: app.odinsetup.library.Game)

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
    val gameInfos: Map<String, app.odinsetup.library.GameInfo> = emptyMap(),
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
    val library: List<app.odinsetup.library.Game> = emptyList(),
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
    val unread: List<app.odinsetup.library.UnreadFile> = emptyList(),
    /** Jeux mis de côté par l'utilisateur : hors de [library], donc absents de tous les écrans sauf « Mis de côté ». */
    val aside: List<app.odinsetup.library.Game> = emptyList(),
    /** Jeux qui ne se lancent pas, ou signalés par l'utilisateur : chemin → raison. */
    val problems: Map<String, String> = emptyMap(),
    /** Suppression demandée, en attente de la réponse de l'utilisateur. */
    val deleteAsk: DeleteAsk? = null,
    /** Corbeille : ce qu'elle contient, et sa taille (null : pas encore mesurée). */
    val trash: List<app.odinsetup.library.StoredGame> = emptyList(),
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
    val ports: List<app.odinsetup.catalog.PortInfo> = app.odinsetup.catalog.PortCatalog.all,
    val mods: List<app.odinsetup.catalog.ModSource> = app.odinsetup.catalog.ModCatalog.all,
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
    val peanutsBadges: Map<String, app.odinsetup.library.PeanutsBadge> = emptyMap(),
    val peanutsListSize: Int = 0,
    /** Analyse des ROMs de cartouche : chemin → verdict (conforme, inconnue, abîmée). */
    val romChecks: Map<String, app.odinsetup.library.RomCheck> = emptyMap(),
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
    val manualSteps: List<app.odinsetup.autosetup.ManualStep> = emptyList(),
    val manualBusy: Boolean = false,
    /** Avancement du test des cœurs RetroArch (ex. « mgba 3/9 »), null hors test. */
    val coresTest: String? = null,
    val coresFraction: Float = 0f,
    /** Résultat du dernier test des cœurs, une ligne par cœur. */
    val coresReport: List<String> = emptyList(),
    /** chemin du jeu → adresse d'une affiche SteamGridDB (jeux sans jaquette libretro). */
    val coverUrls: Map<String, String> = emptyMap(),
    val renamePlan: app.odinsetup.library.RenamePlan? = null,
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
            is app.odinsetup.library.RomCheck.Broken -> return "Fichier abîmé : ${c.reason}"
            is app.odinsetup.library.RomCheck.Unknown -> if (c.reason.startsWith("jeu 3DS chiffré") || "XISO" in c.reason) return c.reason.replaceFirstChar { it.uppercase() }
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
    val platform: String = "GB", val type: String = "game", val query: String = "", val entries: List<app.odinsetup.catalog.Homebrew> = emptyList(),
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
    val game: app.odinsetup.library.Game, val busy: Boolean = true, val lists: List<String> = emptyList(), val list: String? = null,
    val text: String = "", val cheats: List<app.odinsetup.library.Cheat> = emptyList(), val on: Set<Int> = emptySet(),
    /** Codes allumés dans le fichier déjà posé (vide : rien n'est posé). */
    val saved: Set<Int> = emptySet(), val savedList: String? = null, val error: String? = null,
) {
    val changed: Boolean get() = on != saved || (on.isNotEmpty() && list != savedList)
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val client = Http.defaultClient(app.cacheDir)
    private val http = Http(client) { prefs.githubToken.ifBlank { null } }
    private val profileRepo = DeviceProfileRepository(app)
    private val catalogRepo = CatalogRepository(app, http)
    private val listsRepo = ListsRepository(File(app.filesDir, "listes"), http)
    private val downloader = ApkDownloader(client, app.cacheDir)
    private val shizuku = ShizukuShell(app)
    private val store = FileBackupStore(File(app.filesDir, "booster_backup.json"))
    private val monitor = ControllerMonitor(app)
    private val journal = SetupJournal(File(app.filesDir, "setup_journal.json"))

    private val _ui = MutableStateFlow(
        AppUi(
            info = DeviceInfo.fromBuild(app), controlMode = prefs.controlMode, aspect = prefs.aspect, confirm = prefs.confirm,
            shader = prefs.shader, menuTheme = prefs.menuTheme, glassStyle = prefs.glassStyle, frontView = prefs.frontView, supportsDir = prefs.supportsDir, frontBg = prefs.frontBg, manualProfileId = prefs.manualProfileId,
            applyUnverified = prefs.applyUnverified, sharedCoresDir = prefs.sharedCoresDir,
            romsRootOverride = prefs.romsRootOverride, storageBase = prefs.storageBase ?: "/storage/emulated/0",
            libraryWelcomed = prefs.libraryWelcomed, dlSupports = prefs.dlSupports, dlConsoles = prefs.dlConsoles, dlVideos = prefs.dlVideos, dlInfos = prefs.dlInfos, dlTitles = prefs.dlTitles,
            previewMode = prefs.previewMode, musicOn = prefs.musicOn, favorites = prefs.favorites, recents = prefs.recents, theme = prefs.theme, powerProfile = prefs.powerProfile, salonMode = prefs.salonMode, keepPrevious = prefs.keepPrevious, history = readHistory(prefs), followed = readFollowed(prefs), archivesSeen = prefs.archivesSeen, problems = prefs.problems, openGames = prefs.openGames, playLog = prefs.playLog,
            hbInstalled = readMap(prefs, "homebrew"), gameEmu = readMap(prefs, "game_emu"), cheatGames = readMap(prefs, "cheat_lists").keys, appsRemote = readMap(prefs, "apps_remote"), patched = readMap(prefs, "patched"), held = readMap(prefs, "held"),
            playTotals = prefs.playTotals, playDays = prefs.playDays, playCounts = prefs.playCounts, playLast = prefs.playLast, finished = prefs.finished, collections = prefs.collections,
            directFilesWanted = prefs.directFiles,
            closeOnReturn = prefs.closeOnReturn,
        ),
    )
    val ui: StateFlow<AppUi> = _ui.asStateFlow()
    private var job: Job? = null

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refreshShizuku() }
    private val binderListener = Shizuku.OnBinderReceivedListener { refreshShizuku() }
    private val deadListener = Shizuku.OnBinderDeadListener { refreshShizuku() }

    init {
        CatalogExtras.bind(getApplication<Application>().getSharedPreferences("odinsetup", 0))
        runCatching { adoptOwnRepos() }
        Shizuku.addRequestPermissionResultListener(permListener)
        Shizuku.addBinderReceivedListener(binderListener)
        Shizuku.addBinderDeadListener(deadListener)
        monitor.start()
        viewModelScope.launch { monitor.names.collect { n -> _ui.update { it.copy(controllers = n) } } }
        viewModelScope.launch {
            val profiles = profileRepo.load()
            val detected = DeviceProfileDetector.detect(profiles, _ui.value.info)
            _ui.update { s ->
                val active = profiles.firstOrNull { it.id == s.manualProfileId } ?: detected
                s.copy(
                    profiles = profiles, detected = detected,
                    allowDebloat = prefs.allowDebloat ?: Reco.debloat(active),
                    useTurnip = active?.useTurnip ?: true, boost = Reco.boost(active), retroUpscale = Reco.retroUpscale(active).first,
                )
            }
        }
        refreshShizuku()
        viewModelScope.launch {
            loadLists()
            loadEmulators()
            // Le catalogue et les listes en ligne se mettent à jour tout seuls (trois jours, un jour) ; hors ligne, la dernière copie reste en place.
            val lists = runCatching { listsRepo.refresh() }.getOrDefault(false)
            if (runCatching { catalogRepo.refreshIfOld() }.getOrDefault(false) || lists) { publishLists(); loadEmulators() }
            // Nouvelles versions des applis et des ports installés : cherchées seules, deux fois par jour au plus. Sans cela, l'onglet Ports ne
            // signalait une mise à jour qu'après un passage par « Mes applis ».
            if (System.currentTimeMillis() - prefs.appsCheckedAt > 12L * 3600 * 1000) checkAppUpdates()
        }
        refreshVolumes()
    }

    private fun versionOf(pkgs: List<String>): String? = pkgs.firstNotNullOfOrNull { p ->
        runCatching { @Suppress("DEPRECATION") getApplication<Application>().packageManager.getPackageInfo(p, 0).versionName ?: "?" }.getOrNull()
    }

    /** Ports et sources de mods : les copies gardées sur l'appareil, sauf si l'appli vient d'être mise à jour (elle en apporte de plus fraîches). */
    private suspend fun loadLists() {
        val ctx = getApplication<Application>()
        val at = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        listsRepo.load(at)
        publishLists()
    }

    private fun publishLists() = _ui.update { it.copy(ports = app.odinsetup.catalog.PortCatalog.all, mods = app.odinsetup.catalog.ModCatalog.all) }

    /** « Actualiser » : relit le catalogue des émulateurs et les listes de ports et de mods, puis cherche les nouvelles versions. */
    fun refreshCatalog() {
        if (_ui.value.catalogBusy) return
        _ui.update { it.copy(catalogBusy = true, catalogMsg = null) }
        viewModelScope.launch {
            val lists = runCatching { listsRepo.refresh(force = true) }.getOrDefault(false)
            val r = catalogRepo.refresh()
            publishLists()
            loadEmulators()
            _ui.update { s ->
                s.copy(catalogBusy = false, catalogMsg = when {
                    r.isSuccess -> "Catalogue à jour : ${s.emulators.size} applis."
                    lists -> "Ports et mods à jour. Le catalogue des émulateurs n'a pas répondu : la copie d'avant reste en place."
                    else -> "Pas de réponse : vérifie ta connexion. La copie d'avant reste en place."
                })
            }
            checkAppUpdates()
        }
    }

    private suspend fun loadEmulators() {
        val loaded = catalogRepo.load()
        val entries = loaded.entries.filter { it.installable }
        val preset = ConsoleMap.odinPortalPreset.toSet()
        val list = entries
            .map { EmuChoice(it.id, it.name, it.group, versionOf(it.packageCandidates), it.id in preset, Reco.emulators[it.id] ?: Reco.optional[it.id], it.packageCandidates, it.app.url.trimEnd('/').lowercase(), app.odinsetup.catalog.AppNotes.of(it.app), it.app.url) }
            .sortedWith(compareBy({ it.group.ordinal }, { !it.recommended }, { it.name.lowercase() }))
        _ui.update { s -> s.copy(emulators = list, catalogAt = loaded.updatedAtMillis, selectedEmus = if (s.selectedEmus.isEmpty()) list.filter { Reco.isRecommendedEmu(it.id, s.active) }.map { it.id }.toSet() else s.selectedEmus) }
    }

    fun refreshVolumes() {
        val v = StorageChoice.list(getApplication())
        _ui.update { s -> s.copy(volumes = v, storageBase = if (v.any { it.base == s.storageBase }) s.storageBase else v.firstOrNull()?.base ?: s.storageBase) }
    }

    // --- Navigation de l'assistant ------------------------------------------------------------
    fun goStep(i: Int) {
        val n = i.coerceIn(0, WizardSteps.LAST)
        _ui.update { it.copy(step = n) }
        if (n == WizardSteps.STORAGE && _ui.value.detectedRomFolders.isEmpty()) detectRomFolders()
    }
    fun toggleEmu(id: String) = _ui.update { it.copy(selectedEmus = if (id in it.selectedEmus) it.selectedEmus - id else it.selectedEmus + id) }
    fun selectEmus(ids: Collection<String>) = _ui.update { it.copy(selectedEmus = ids.toSet()) }
    fun setStorageBase(b: String) { prefs.storageBase = b; prefs.romsRootOverride = null; _ui.update { it.copy(storageBase = b, romsRootOverride = null) } }

    /** Destination = un dossier précis (existant ou choisi). Le stockage suit le volume de ce dossier. */
    fun setRomsRoot(path: String) {
        _ui.update { s ->
            val vol = s.volumes.filter { path.startsWith(it.base + "/") || path == it.base }.maxByOrNull { it.base.length }
            s.copy(romsRootOverride = path, storageBase = vol?.base ?: s.storageBase)
        }
        prefs.romsRootOverride = path
        prefs.storageBase = _ui.value.storageBase
    }

    /** « Garder mes ROMs où elles sont » : le dossier trouvé devient à la fois source et destination. */
    fun keepInPlace(d: DetectedRomFolder) {
        setRomsRoot(d.path)
        _ui.update { it.copy(scanRoots = (it.scanRoots + d.path).distinct(), destFolders = d.systems) }
    }

    fun detectRomFolders() {
        if (_ui.value.shizuku != ShizukuShell.State.READY || _ui.value.detecting) return
        _ui.update { it.copy(detecting = true) }
        viewModelScope.launch {
            try {
                val found = RomOrganizer(shizuku).detectRomFolders(_ui.value.volumes.map { it.base }.ifEmpty { listOf("/storage/emulated/0") })
                _ui.update { s ->
                    val auto = if (s.romsRootOverride == null && found.size == 1) found.first() else null
                    s.copy(
                        detectedRomFolders = found,
                        scanRoots = (s.scanRoots + found.map { it.path }).distinct(),
                    ).let { if (auto != null) it.copy(romsRootOverride = auto.path, destFolders = auto.systems) else it }
                }
                _ui.value.romsRootOverride?.let { prefs.romsRootOverride = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                _ui.update { it.copy(detecting = false) }
            }
        }
    }

    private suspend fun refreshDestFolders(): Map<String, String> {
        val f = runCatching { organizer().existingFolders() }.getOrDefault(emptyMap())
        _ui.update { it.copy(destFolders = f) }
        return f
    }
    fun addScanRoot(path: String) = _ui.update { if (path in it.scanRoots) it else it.copy(scanRoots = it.scanRoots + path) }
    fun removeScanRoot(path: String) = _ui.update { it.copy(scanRoots = it.scanRoots - path) }
    fun setBoost(b: BoostOptions) = _ui.update { it.copy(boost = b) }
    fun applyRecommendedEmus() = _ui.update { s -> s.copy(selectedEmus = s.emulators.filter { Reco.isRecommendedEmu(it.id, s.active) }.map { it.id }.toSet()) }
    fun applyRecommendedGame() {
        setAspect(Reco.aspect.first); setConfirm(Reco.confirm.first); setShader(Reco.shader.first); setMenuTheme(Reco.theme.first)
        setRetroUpscale(Reco.retroUpscale(_ui.value.active).first); setIntegerScale(false); setWidescreen3d(true); setSmoothStretch(true)
        setControlMode(ControlMode.AUTO)
    }
    fun applyRecommendedSystem() {
        val p = _ui.value.active
        setAllowDebloat(Reco.debloat(p))
        _ui.update { it.copy(boost = Reco.boost(p), installCores = true, useTurnip = p?.useTurnip ?: true, applyUnverified = true) }
        prefs.applyUnverified = true
    }

    // --- Tout annuler --------------------------------------------------------------------------
    val journalSummary: JournalSummary get() = journal.snapshot().let { j ->
        JournalSummary(j.installedPackages.toList(), j.createdFiles.size + j.createdTrees.size, j.createdDirs.size, j.romRoots.isNotEmpty(), store.load() != null)
    }

    fun resetAll(o: ResetOptions) {
        if (job?.isActive == true || !requireReady()) return
        _ui.update { it.copy(resetLog = emptyList(), resetting = true, resetProgress = 0f, resetItem = null) }
        job = viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val j = journal.snapshot()
                val roots = (j.romRoots + _ui.value.romsRoot).distinct()
                ResetManager(
                    shell = shizuku, journal = journal, booster = booster(),
                    injector = ConfigInjector(shizuku, File(ctx.cacheDir, "inject")),
                    romOrganizers = roots.map { RomOrganizer(shizuku, it, _ui.value.biosRoot) },
                    profile = ProfileBuilder.build(_ui.value.choices, romsRoot = _ui.value.romsRoot, biosRoot = _ui.value.biosRoot, folderNames = _ui.value.destFolders),
                    uninstallWithConfirmation = { pkg -> uninstallWithConfirmation(pkg) },
                ).run(o, onProgress = { f, item -> _ui.update { it.copy(resetProgress = f, resetItem = item) } }) { t, e -> _ui.update { it.copy(resetLog = it.resetLog + LogLine(t, e)) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(resetLog = it.resetLog + LogLine("Erreur : ${e.message}", true)) }
            } finally {
                _ui.update { it.copy(resetting = false, resetProgress = null, resetItem = null) }
                loadEmulators()
            }
        }
    }

    fun setInstallCores(v: Boolean) = _ui.update { it.copy(installCores = v) }
    fun setUseTurnip(v: Boolean) = _ui.update { it.copy(useTurnip = v) }

    override fun onCleared() {
        runCatching { lanServer?.stop() }
        Shizuku.removeRequestPermissionResultListener(permListener)
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(deadListener)
        monitor.stop()
    }

    fun refreshShizuku() {
        val st = runCatching { shizuku.state() }.getOrDefault(ShizukuShell.State.NOT_RUNNING)
        _ui.update { it.copy(shizuku = st, shizukuInstalled = isShizukuInstalled(getApplication())) }
    }

    fun installShizuku() {
        if (_ui.value.shizukuDownload != null) return
        _ui.update { it.copy(shizukuDownload = 0f, message = null) }
        viewModelScope.launch {
            val msg = try {
                ShizukuInstaller(getApplication(), http, downloader).install { p -> _ui.update { it.copy(shizukuDownload = p) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Shizuku non installé : ${e.message}. Utilise le bouton « Page GitHub »."
            }
            _ui.update { it.copy(shizukuDownload = null, message = msg) }
            refreshShizuku()
        }
    }

    fun logText(): String = _ui.value.log.joinToString("\n") { (if (it.error) "[ERREUR] " else "") + it.text }

    fun requestShizukuPermission() { runCatching { shizuku.requestPermission() }; refreshShizuku() }

    // --- Réglages -----------------------------------------------------------------------------
    fun setControlMode(m: ControlMode) { prefs.controlMode = m; _ui.update { it.copy(controlMode = m) } }
    fun setAspect(v: AspectChoice) { prefs.aspect = v; _ui.update { it.copy(aspect = v) } }
    fun setConfirm(v: ConfirmButton) { prefs.confirm = v; _ui.update { it.copy(confirm = v) } }
    fun setShader(v: ShaderChoice) { prefs.shader = v; _ui.update { it.copy(shader = v) } }
    fun setRetroUpscale(v: RetroUpscale) = _ui.update { it.copy(retroUpscale = v) }
    fun setIntegerScale(v: Boolean) = _ui.update { it.copy(integerScale = v) }
    fun setWidescreen3d(v: Boolean) = _ui.update { it.copy(widescreen3d = v) }
    fun setSmoothStretch(v: Boolean) = _ui.update { it.copy(smoothStretch = v) }
    fun toggleTodo(key: String) = _ui.update { it.copy(todoDone = if (key in it.todoDone) it.todoDone - key else it.todoDone + key) }
    fun scanAllStorage() = _ui.update { s -> s.copy(scanRoots = s.volumes.map { it.base }.ifEmpty { listOf("/storage/emulated/0") }) }
    fun launchApp(pkgs: List<String>) {
        val ctx = getApplication<Application>()
        pkgs.firstNotNullOfOrNull { ctx.packageManager.getLaunchIntentForPackage(it) }
            ?.let { ctx.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    /** Choisit l'émulateur d'une console (un seul par console dans la vue « consoles »). */
    fun pickEmuForGroup(group: ConsoleGroup, id: String?) = _ui.update { s ->
        val others = s.emulators.filter { it.group == group }.map { it.id }.toSet()
        s.copy(selectedEmus = (s.selectedEmus - others) + listOfNotNull(id))
    }
    fun setFrontView(v: String) { prefs.frontView = v; _ui.update { it.copy(frontView = v) } }
    fun setFrontBg(v: String) { prefs.frontBg = v; _ui.update { it.copy(frontBg = v) } }
    fun setGlassStyle(v: Boolean) { prefs.glassStyle = v; _ui.update { it.copy(glassStyle = v) } }
    fun setMenuTheme(v: MenuTheme) { prefs.menuTheme = v; _ui.update { it.copy(menuTheme = v) } }
    fun setDryRun(v: Boolean) = _ui.update { it.copy(dryRun = v) }
    fun setAllowDebloat(v: Boolean) { prefs.allowDebloat = v; _ui.update { it.copy(allowDebloat = v) } }
    fun setApplyUnverified(v: Boolean) { prefs.applyUnverified = v; _ui.update { it.copy(applyUnverified = v) } }
    fun setSharedCoresDir(v: Boolean) { prefs.sharedCoresDir = v; _ui.update { it.copy(sharedCoresDir = v) } }
    fun pickProfile(id: String) {
        prefs.manualProfileId = id
        _ui.update { s ->
            val p = s.profiles.firstOrNull { it.id == id }
            s.copy(manualProfileId = id, allowDebloat = prefs.allowDebloat ?: (p?.allowDebloatDefault ?: false), useTurnip = p?.useTurnip ?: true)
        }
    }
    fun clearManualProfile() {
        prefs.manualProfileId = null
        _ui.update { s -> s.copy(manualProfileId = null, allowDebloat = prefs.allowDebloat ?: (s.detected?.allowDebloatDefault ?: false)) }
    }
    val githubToken get() = prefs.githubToken
    fun setGithubToken(v: String) { prefs.githubToken = v }
    val steamGridKey get() = prefs.steamGridKey
    fun setSteamGridKey(v: String) { prefs.steamGridKey = v; _ui.update { it.copy(libraryScanned = false) } }
    val profilesUrl get() = prefs.profilesUrl
    fun setProfilesUrl(v: String) { prefs.profilesUrl = v }
    val turnipRepo get() = prefs.turnipRepo
    fun setTurnipRepo(v: String) { prefs.turnipRepo = v }
    val turnipRegex get() = prefs.turnipRegex
    fun setTurnipRegex(v: String) { prefs.turnipRegex = v }

    fun refreshProfiles() = viewModelScope.launch {
        val url = prefs.profilesUrl
        if (url.isBlank()) { say("Aucune URL de profils configurée (Réglages)."); return@launch }
        profileRepo.refresh(http, url)
            .onSuccess { n ->
                val profiles = profileRepo.load()
                _ui.update { it.copy(profiles = profiles, detected = DeviceProfileDetector.detect(profiles, it.info), message = "$n profil(s) chargé(s).") }
            }
            .onFailure { e -> say("Profils non actualisés : ${e.message}") }
    }

    private fun say(m: String) = _ui.update { it.copy(message = m) }
    fun clearMessage() = _ui.update { it.copy(message = null) }
    private fun requireReady(): Boolean {
        refreshShizuku()
        if (_ui.value.shizuku != ShizukuShell.State.READY) { say("Shizuku n'est pas prêt : relance-le, puis réessaie."); return false }
        return true
    }

    private fun lines(r: List<app.odinsetup.booster.StepResult>) = r.map { LogLine((if (it.ok) "OK  " else "ÉCHEC  ") + it.label + (if (!it.ok && it.detail.isNotBlank()) " : ${it.detail}" else ""), !it.ok) }

    // --- Booster ------------------------------------------------------------------------------
    private fun booster() = Booster(shizuku, store, _ui.value.active?.refreshHz ?: 120f)

    private fun launchBoost(block: suspend () -> List<LogLine>) {
        if (job?.isActive == true || !requireReady()) return
        job = viewModelScope.launch {
            try { val l = block(); _ui.update { it.copy(boosterLines = l) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _ui.update { it.copy(boosterLines = listOf(LogLine("Erreur : ${e.message}", true))) } }
        }
    }

    fun boostNow() = launchBoost {
        val pkgs = catalogRepo.load().entries.flatMap { it.packageCandidates }.filter { p ->
            runCatching { @Suppress("DEPRECATION") getApplication<Application>().packageManager.getPackageInfo(p, 0) }.isSuccess
        }
        lines(booster().applyBoost(pkgs, _ui.value.boost))
    }
    fun restoreOriginal() = launchBoost { lines(booster().restore()) }
    fun killRam() = launchBoost { lines(listOf(booster().killBackground())) }
    fun setDebloat(pkg: String, frozen: Boolean) = launchBoost {
        if (!_ui.value.allowDebloat) listOf(LogLine("Debloat désactivé (allow_debloat = false).", true))
        else lines(listOf(if (frozen) booster().disable(pkg) else booster().enable(pkg)))
    }
    fun restoreConfigBackups() = launchBoost {
        val inj = ConfigInjector(shizuku, File(getApplication<Application>().cacheDir, "inject"))
        inj.restoreBackups(ProfileBuilder.build(_ui.value.choices, romsRoot = _ui.value.romsRoot, biosRoot = _ui.value.biosRoot, folderNames = _ui.value.destFolders)).map { LogLine("${it.target} : ${it.message}", !it.ok) }
    }
    val debloatItems get() = DebloatCatalog.items

    // --- Auto-setup ---------------------------------------------------------------------------
    fun runAutoSetup() {
        if (job?.isActive == true || !requireReady()) return
        val s = _ui.value
        manualCount = 0
        _ui.update { it.copy(running = true, setupDone = false, log = emptyList(), progress = 0f, stepTitle = "Préparation…", message = null, step = WizardSteps.RUN, stepStates = emptyMap(), currentStep = 0, currentItem = null, itemProgress = null) }
        job = viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val folders = refreshDestFolders()
                val entries = catalogRepo.load().entries
                val work = File(ctx.cacheDir, "setup").apply { mkdirs() }
                val manager = FullAutoSetupManager(
                    shell = shizuku,
                    booster = Booster(shizuku, store, s.active?.refreshHz ?: 120f),
                    catalog = entries,
                    resolver = ReleaseResolver(http, android.os.Build.SUPPORTED_ABIS.toList()),
                    downloader = downloader,
                    installer = buildInstaller(ctx),
                    pm = ctx.packageManager,
                    injector = ConfigInjector(shizuku, work, journal),
                    coreInstaller = RetroArchCoreInstaller(shizuku, downloader, work, journal),
                    turnip = TurnipFetcher(http, downloader, shizuku, journal),
                    packageNameOf = { ApkDownloader.packageNameOf(ctx.packageManager, it) },
                    journal = journal,
                    onProgress = { p -> _ui.update { it.copy(progress = p.overall, currentItem = p.item, itemProgress = p.itemFraction) } },
                )
                val opts = SetupOptions(
                    dryRun = s.dryRun, applyUnverifiedKeys = s.applyUnverified, choices = s.choices,
                    allowDebloat = s.allowDebloat, refreshHz = s.active?.refreshHz ?: 120f,
                    retroArchSharedCoresDir = s.sharedCoresDir, useTurnip = s.useTurnip,
                    turnipRepo = prefs.turnipRepo, turnipNameRegex = prefs.turnipRegex,
                    adreno = Reco.adreno(s.info.soc, s.info.board),
                    installPackages = s.emulators.filter { it.id in s.selectedEmus }.map { it.id },
                    installRetroArchCores = s.installCores, boost = s.boost,
                    romsRoot = s.romsRoot, biosRoot = s.biosRoot, folderNames = folders,
                )
                manager.run(opts).collect { ev ->
                    when (ev) {
                        is SetupEvent.StepStarted -> _ui.update { it.copy(currentStep = ev.index, stepTitle = ev.title, log = it.log + LogLine("▶ ${ev.title}", false)) }
                        is SetupEvent.StepDone -> _ui.update { it.copy(stepStates = it.stepStates + (ev.index to ev.ok)) }
                        is SetupEvent.Log -> _ui.update { it.copy(log = it.log + LogLine(ev.text, ev.error)) }
                        is SetupEvent.Progress -> _ui.update { it.copy(progress = ev.fraction) }
                        is SetupEvent.Finished -> _ui.update { it.copy(message = "Terminé : ${ev.okSteps} étape(s) OK, ${ev.failedSteps} avec erreur(s).") }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(log = it.log + LogLine("Erreur : ${e.message}", true)) }
            } finally {
                _ui.update { it.copy(running = false, setupDone = true, currentItem = null, itemProgress = null) }
                runCatching { File(getApplication<Application>().filesDir, "last_setup.log").writeText(logText()) }
                loadEmulators()
            }
        }
    }


    private var restrictedAnswer: CompletableDeferred<Boolean>? = null
    private var manualCount = 0

    /** Réponse à « installation silencieuse bloquée » : true = réessayer en silencieux, false = confirmer à la main. */
    fun answerInstallBlocked(retrySilent: Boolean) { restrictedAnswer?.complete(retrySilent) }

    /** Logos des consoles : ceux de ScreenScraper, remplacés par les images que l'utilisateur pose dans OdinSetup/Assets/Logos (gb.png, switch.png…). */
    private fun loadLogos(): Map<String, String> {
        val base = runCatching { supportDl.consoleLogos() }.getOrDefault(emptyMap())
        val own = runCatching {
            File("/storage/emulated/0/OdinSetup/Assets/Logos").listFiles()
                ?.filter { it.isFile && it.extension.lowercase() in setOf("png", "webp", "jpg", "jpeg") }
                ?.associate { it.nameWithoutExtension.lowercase() to it.absolutePath }
        }.getOrNull().orEmpty()
        return base + own
    }

    /** Arrête une installation silencieuse restée sans réponse (fenêtre d'Android cachée, système qui attend). */
    private suspend fun stopPendingInstall() { runCatching { shizuku.exec("pkill -f 'package install' ; pkill -f 'pm install' ; true") } }

    /**
     * Installation silencieuse avec un délai (3 min, plus 1,5 s par Mo) : passé ce délai, Android attend sans doute une confirmation
     * que l'appli ne voit pas. On arrête et on propose la confirmation à la main, au lieu de rester bloqué.
     */
    private fun boundedSilentInstaller(): ApkInstaller = object : ApkInstaller {
        private val inner = ShizukuApkInstaller(shizuku)
        override suspend fun install(apk: File): InstallResult {
            val limit = 180_000L + apk.length() / (1024 * 1024) * 1500L
            return kotlinx.coroutines.withTimeoutOrNull(limit) { inner.install(apk) } ?: run {
                stopPendingInstall()
                InstallResult.Failure("INSTALL_FAILED_USER_RESTRICTED : aucune réponse d'Android après ${limit / 60000} min")
            }
        }
    }

    private fun buildInstaller(ctx: Application): ApkInstaller = FallbackApkInstaller(
        boundedSilentInstaller(),
        object : ApkInstaller { override suspend fun install(apk: File): InstallResult = SessionInstaller(ctx).install(apk) },
        onRestricted = { msg ->
            val d = CompletableDeferred<Boolean>()
            restrictedAnswer = d
            _ui.update { it.copy(log = it.log + LogLine("⚠ $msg", true), installBlocked = msg, currentItem = "En attente de ton choix…", itemProgress = null, appsItem = if (it.appsBusy != null) "En attente de ton choix…" else it.appsItem) }
            try { d.await() } finally { restrictedAnswer = null; _ui.update { it.copy(installBlocked = null) } }
        },
        onManual = { apk ->
            manualCount++
            if (manualCount > 1) delay(1500) // laisse l'écran de l'installateur se refermer avant la fenêtre suivante
            _ui.update { it.copy(currentItem = "Confirme dans la fenêtre Android : ${apk.nameWithoutExtension} (une seule à la fois)", itemProgress = null, appsItem = if (it.appsBusy != null) "Confirme dans la fenêtre d'Android" else it.appsItem) }
        },
    )

    /** Désinstallation de secours : Android demande confirmation ; on attend (2 min max) que l'appli ait disparu. */
    private suspend fun uninstallWithConfirmation(pkg: String): Boolean {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_DELETE, android.net.Uri.parse("package:$pkg")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        for (i in 0 until 120) {
            delay(1000)
            if (versionOf(listOf(pkg)) == null) return true
        }
        return false
    }

    fun cancelAutoSetup() { job?.cancel() }

    /** Ouvre une catégorie des réglages (null : retour au menu). */
    @Volatile private var demoInsertMs = 0L
    @Volatile private var demoInsertAt = 0L
    /** L'insertion de démonstration vient de démarrer : elle durera [ms]. */
    fun demoInsertStarted(ms: Long) { demoInsertAt = android.os.SystemClock.elapsedRealtime(); demoInsertMs = ms }

    fun openSettings(cat: String?) = _ui.update { it.copy(settingsCat = cat) }

    /** Lancer un jeu comme sur l'étagère : s'il est resté ouvert on y retourne, sinon l'insertion se joue puis il démarre. */
    fun play(game: Game) {
        val open = _ui.value.openGames.entries.firstOrNull { it.value == game.path }
        when {
            open != null -> backToGame(open.key)
            game.system == RomSystems.PORTS -> launchGame(game)
            else -> playWithInsert(game)
        }
    }

    // --- Codes de triche (jeux lancés par RetroArch) --------------------------------------------
    private val cheatRepo by lazy { CheatRepository(http, File(getApplication<Application>().filesDir, "triches")) }
    private val cheatFiles by lazy { CheatFiles(shizuku, File(getApplication<Application>().cacheDir, "triches")) }
    private var cheatJob: Job? = null

    /** Les codes ne concernent que les jeux que RetroArch lance ici. */
    fun cheatsPossible(game: Game): Boolean = app.odinsetup.library.CheatBook.pathFor(game) != null && app.odinsetup.library.CheatBook.folder(game.system) != null &&
        launchCommands(game).firstOrNull()?.let { app.odinsetup.library.GameLauncher.packageOf(it) }?.startsWith("com.retroarch") == true

    private fun cheat(f: (CheatUi) -> CheatUi) = _ui.update { s -> s.copy(cheat = s.cheat?.let(f)) }

    fun openCheats(game: Game) {
        if (!requireReady()) return
        _ui.update { it.copy(cheat = CheatUi(game)) }
        cheatJob?.cancel()
        cheatJob = viewModelScope.launch {
            val book = app.odinsetup.library.CheatBook
            val posed = runCatching { cheatFiles.read(game) }.getOrNull()
            val name = readMap(prefs, "cheat_lists")[game.path]
            if (posed != null) {
                val list = book.parse(posed); val on = list.filter { it.on }.map { it.index }.toSet()
                cheat { it.copy(text = posed, cheats = list, on = on, saved = on, list = name, savedList = name) }
            }
            val index = runCatching { cheatRepo.index(game.system) }.getOrNull()
            val lists = index?.let { book.candidates(game.baseName, it) }.orEmpty()
            cheat { it.copy(lists = lists, busy = false, error = when { posed != null || lists.isNotEmpty() -> null; index == null -> "La base de codes n'a pas répondu. Vérifie ta connexion, puis réessaie."; else -> "Aucun code connu pour ce jeu dans la base de RetroArch." }) }
            if (posed == null) lists.firstOrNull()?.let { pickCheatList(it) }
        }
    }

    fun pickCheatList(name: String) {
        val c = _ui.value.cheat ?: return
        if (c.list == name && c.cheats.isNotEmpty()) return
        cheat { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val text = runCatching { cheatRepo.read(c.game.system, name) }.getOrNull()
            cheat {
                if (text == null) it.copy(busy = false, error = "Cette liste n'a pas pu être lue.")
                // Une autre liste : ses codes n'ont pas les mêmes numéros, on repart de zéro (sauf si c'est celle déjà posée).
                else it.copy(busy = false, list = name, text = text, cheats = app.odinsetup.library.CheatBook.parse(text), on = if (name == it.savedList) it.saved else emptySet())
            }
        }
    }

    /** Retire les codes d'un jeu sans ouvrir sa liste. */
    fun removeCheats(game: Game) {
        if (!requireReady()) return
        viewModelScope.launch {
            if (!runCatching { cheatFiles.remove(game) }.getOrDefault(false)) { say("Le fichier de codes n'a pas pu être retiré."); return@launch }
            saveMap("cheat_lists", readMap(prefs, "cheat_lists") - game.path)
            _ui.update { it.copy(cheatGames = it.cheatGames - game.path, message = "Codes de triche retirés de « ${game.title} ».") }
        }
    }

    fun toggleCheat(index: Int) = cheat { it.copy(on = if (index in it.on) it.on - index else it.on + index) }
    fun clearCheats() = cheat { it.copy(on = emptySet()) }
    fun closeCheats() { cheatJob?.cancel(); _ui.update { it.copy(cheat = null) } }

    /** Pose le fichier de codes (ou le retire si aucun n'est allumé) et dit à RetroArch où le lire. */
    fun saveCheats() {
        val c = _ui.value.cheat ?: return
        if (c.busy || !requireReady()) return
        cheat { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val book = app.odinsetup.library.CheatBook
            val error = runCatching {
                if (c.on.isEmpty()) { if (cheatFiles.remove(c.game)) null else "Le fichier de codes n'a pas pu être retiré." }
                else {
                    val injector = ConfigInjector(shizuku, File(getApplication<Application>().cacheDir, "inject"), journal)
                    val here: (String) -> Boolean = { versionOf(listOf(it)) != null }
                    val preview = injector.applyProfile(listOf(book.target), here, true, dryRun = true).firstOrNull()
                    val needs = preview?.message?.startsWith("(test)") == true
                    // RetroArch réécrit ses réglages en se fermant : on ne les change que lorsqu'il est fermé, sans jamais couper une partie.
                    val open = _ui.value.openGames.keys.any { it.startsWith("com.retroarch") }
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
                _ui.update { it.copy(cheat = null, cheatGames = readMap(prefs, "cheat_lists").keys, message = if (c.on.isEmpty()) "Codes de triche retirés de « ${c.game.title} »." else "${c.on.size} code(s) de triche prêts : ils s'appliquent au prochain lancement de « ${c.game.title} ».") }
            } else cheat { it.copy(busy = false, error = error) }
        }
    }

    private var logosTried = false
    /** Télécharge sans rien demander les logos des consoles qui manquent (une fois par ouverture de l'appli), si le compte ScreenScraper est rempli. */
    fun ensureLogos() {
        val u = _ui.value
        if (logosTried || u.ssBusy || prefs.ssDevId.isBlank() || prefs.ssDevPass.isBlank()) return
        val systems = u.library.map { it.system }.toSet()
        if (systems.none { it !in u.consoleLogos && app.odinsetup.library.ScreenScraper.systemIds.containsKey(it) }) return
        logosTried = true
        viewModelScope.launch {
            val login = ScreenScraperLogin(prefs.ssDevId, prefs.ssDevPass, prefs.ssUser, prefs.ssPass)
            runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { supportDl.downloadConsoles(login, systems, photos = false) } }
            _ui.update { it.copy(consoleLogos = loadLogos()) }
        }
    }

    /** Arrête l'installation, la mise à jour ou la désinstallation en cours (bouton « Annuler » visible sur tous les écrans). */
    fun cancelApps() {
        if (_ui.value.appsBusy == null) return
        restrictedAnswer?.cancel()
        job?.cancel()
        viewModelScope.launch { stopPendingInstall() }
        remember("${_ui.value.appsBusy} : arrêt demandé", true)
    }

    // --- Onglet « Mes applis » ------------------------------------------------------------------
    val installedApps: List<EmuChoice> get() = _ui.value.emulators.filter { it.installedVersion != null }

    fun toggleAppSel(id: String) = _ui.update { it.copy(appsSel = if (id in it.appsSel) it.appsSel - id else it.appsSel + id) }
    fun selectAllApps() = _ui.update { s -> s.copy(appsSel = s.emulators.filter { it.installedVersion != null }.map { it.id }.toSet()) }
    fun clearAppSel() = _ui.update { it.copy(appsSel = emptySet()) }

    fun appHasUpdate(e: EmuChoice): Boolean {
        val remote = _ui.value.appsRemote[e.id] ?: return false
        val local = e.installedVersion ?: return false
        // Après un retour en arrière, cette mise à jour-là est mise de côté jusqu'à ce que l'utilisateur la redemande ou qu'une plus récente sorte.
        if (_ui.value.held[e.id] == remote) return false
        return InstalledTags.state(e.id, local, remote) == UpdateState.UPDATE_AVAILABLE
    }

    fun checkAppUpdates() {
        if (_ui.value.appsChecking || _ui.value.appsBusy != null) return
        _ui.update { it.copy(appsChecking = true, appsLog = emptyList()) }
        viewModelScope.launch {
            try {
                loadEmulators()
                val entries = catalogRepo.load().entries
                val resolver = ReleaseResolver(http, android.os.Build.SUPPORTED_ABIS.toList())
                val found = mutableMapOf<String, String>()
                for (e in installedApps) {
                    val entry = entries.firstOrNull { it.id == e.id } ?: continue
                    runCatching { resolver.resolve(entry) }.onSuccess { found[e.id] = it.version }
                        .onFailure { err -> _ui.update { s -> s.copy(appsLog = s.appsLog + LogLine("${e.name} : ${err.message}", true)) } }
                    _ui.update { it.copy(appsRemote = it.appsRemote + found) }
                }
                // Gardé d'une ouverture à l'autre : les mises à jour trouvées restent annoncées. Une appli désinstallée n'a plus rien à y faire.
                val here = installedApps.map { it.id }.toSet()
                _ui.update { it.copy(appsRemote = it.appsRemote.filterKeys { k -> k in here }) }
                saveMap("apps_remote", _ui.value.appsRemote)
                if (found.isNotEmpty() || here.isEmpty()) prefs.appsCheckedAt = System.currentTimeMillis()
            } finally {
                _ui.update { it.copy(appsChecking = false) }
            }
        }
    }

    /** Met à jour les applis données (ou toutes celles qui ont une mise à jour si [ids] est vide). */
    fun updateApps(ids: Collection<String>) {
        if (job?.isActive == true || _ui.value.appsBusy != null || !requireReady()) return
        val targets = installedApps.filter { (ids.isEmpty() || it.id in ids) && (ids.isNotEmpty() || appHasUpdate(it)) }
        if (targets.isEmpty()) { _ui.update { it.copy(appsLog = listOf(LogLine("Rien à mettre à jour.", false))) }; return }
        manualCount = 0
        _ui.update { it.copy(appsBusy = "Mise à jour", appsProgress = 0f, appsLog = emptyList(), appsItem = null, appsItemProgress = null) }
        job = viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val entries = catalogRepo.load().entries
                val resolver = ReleaseResolver(http, android.os.Build.SUPPORTED_ABIS.toList())
                val installer = buildInstaller(ctx)
                targets.forEachIndexed { i, e ->
                    val base = i / targets.size.toFloat()
                    val entry = entries.firstOrNull { it.id == e.id } ?: return@forEachIndexed
                    fun note(t: String, err: Boolean = false) {
                        if (err) app.odinsetup.catalog.RecentErrors.add("Mise à jour · $t")
                        _ui.update { it.copy(appsLog = it.appsLog + LogLine(t, err)) }
                        remember(t, err)
                    }
                    try {
                        _ui.update { it.copy(appsItem = "${e.name} (${i + 1}/${targets.size}) : recherche", appsItemProgress = null, appsProgress = base) }
                        val rel = resolver.resolve(entry)
                        val (apk, pkg) = downloader.downloadMatching(
                            rel, "${entry.id}-${rel.version}.apk",
                            { f -> ApkDownloader.packageNameOf(ctx.packageManager, f) }, { p -> p != null && p in entry.packageCandidates },
                        ) { f ->
                            _ui.update { it.copy(appsItem = "${e.name} (${i + 1}/${targets.size}) : téléchargement", appsItemProgress = f, appsProgress = base + 0.6f * f / targets.size) }
                        }
                        if (apk == null || pkg == null) { note("${e.name} : APK refusé (paquet inattendu : $pkg)", true); return@forEachIndexed }
                        _ui.update { it.copy(appsItem = "${e.name} (${i + 1}/${targets.size}) : installation, ne touche à rien", appsItemProgress = null, appsProgress = base + 0.7f / targets.size) }
                        keepPrevious(pkg, e.installedVersion)
                        when (val r = installer.install(apk)) {
                            InstallResult.Success -> {
                                InstalledTags.mark(e.id, versionOf(e.packages), rel.version)
                                note("${e.name} ${rel.version} : à jour"); shizuku.exec("am force-stop $pkg")
                            }
                            InstallResult.Cancelled -> note("${e.name} : annulé", true)
                            is InstallResult.Failure -> note("${e.name} : ${r.message}", true)
                        }
                        apk.delete()
                    } catch (c: CancellationException) { throw c } catch (x: Exception) { note("${e.name} : ${x.message}", true) }
                }
                shizuku.exec("monkey -p app.odinsetup -c android.intent.category.LAUNCHER 1")
            } finally {
                _ui.update { it.copy(appsBusy = null, appsProgress = null, appsItem = null, appsItemProgress = null, appsSel = emptySet()) }
                loadEmulators()
                loadRollbacks()
                checkAppUpdates()
            }
        }
    }

    /**
     * Installe (ou met à jour) des applis du catalogue, une par une, avec la même progression que les mises à jour : version cherchée chez
     * l'auteur, APK téléchargé, paquet vérifié, installation. Sert à l'onglet Ports ; à la fin la bibliothèque est relue pour y ranger le port.
     */
    fun installApps(ids: Collection<String>) {
        if (job?.isActive == true || _ui.value.appsBusy != null || !requireReady()) return
        val targets = _ui.value.emulators.filter { it.id in ids }
        if (targets.isEmpty()) return
        manualCount = 0
        _ui.update { it.copy(appsBusy = "Installation", appsProgress = 0f, appsLog = emptyList(), appsItem = null, appsItemProgress = null) }
        job = viewModelScope.launch {
            var installed = 0
            try {
                val ctx = getApplication<Application>()
                val entries = catalogRepo.load().entries
                val resolver = ReleaseResolver(http, android.os.Build.SUPPORTED_ABIS.toList())
                val installer = buildInstaller(ctx)
                targets.forEachIndexed { i, e ->
                    val base = i / targets.size.toFloat()
                    val entry = entries.firstOrNull { it.id == e.id } ?: return@forEachIndexed
                    val label = e.name.substringBefore(" (")
                    fun note(t: String, err: Boolean = false) {
                        if (err) app.odinsetup.catalog.RecentErrors.add("Installation · $t")
                        _ui.update { it.copy(appsLog = it.appsLog + LogLine(t, err)) }
                        remember(t, err)
                    }
                    try {
                        _ui.update { it.copy(appsItem = "$label : recherche de la dernière version chez son auteur", appsItemProgress = null, appsProgress = base) }
                        val rel = resolver.resolve(entry)
                        val (apk, pkg) = downloader.downloadMatching(
                            rel, "${entry.id}-${rel.version}.apk",
                            { f -> ApkDownloader.packageNameOf(ctx.packageManager, f) }, { p -> p != null && entry.acceptsPackage(p, entries) },
                        ) { f -> _ui.update { it.copy(appsItem = "$label : téléchargement", appsItemProgress = f, appsProgress = base + 0.6f * f / targets.size) } }
                        if (apk == null || pkg == null) { note("$label : APK refusé (paquet inattendu : $pkg)", true); return@forEachIndexed }
                        _ui.update { it.copy(appsItem = "$label : installation, ne touche à rien", appsItemProgress = null, appsProgress = base + 0.7f / targets.size) }
                        keepPrevious(pkg, e.installedVersion)
                        when (val r = installer.install(apk)) {
                            InstallResult.Success -> {
                                installed++
                                InstalledTags.mark(e.id, versionOf(entry.packageCandidates), rel.version)
                                note("$label ${rel.version} : installé"); shizuku.exec("am force-stop $pkg")
                            }
                            InstallResult.Cancelled -> note("$label : installation annulée", true)
                            is InstallResult.Failure -> note("$label : ${r.message}", true)
                        }
                        apk.delete()
                    } catch (c: CancellationException) { throw c } catch (x: Exception) { note("$label : ${x.message}", true) }
                }
                shizuku.exec("monkey -p app.odinsetup -c android.intent.category.LAUNCHER 1")
            } finally {
                _ui.update { it.copy(appsBusy = null, appsProgress = null, appsItem = null, appsItemProgress = null) }
                loadEmulators()
                // Un port de plus : il prend sa place dans Jeux et sur l'accueil.
                if (installed > 0) rescanSoon()
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Atelier : diagnostic de lancement, à régler, profils de puissance, mode Salon, copie vers un autre appareil
    // ---------------------------------------------------------------------------------------------

    private val biosOf = mapOf("psx" to "PlayStation 1", "ps2" to "PlayStation 2", "dreamcast" to "Dreamcast", "saturn" to "Saturn", "segacd" to "Sega CD / Mega-CD", "gba" to "Game Boy Advance", "nds" to "Nintendo DS")

    /**
     * Construit l'explication d'un lancement raté : ce qui a été vérifié (fichier, BIOS, cœur, commande) et le bouton qui répare.
     * Rien pendant l'auto-test ou les captures, qui ont leur propre compte rendu.
     */
    private suspend fun diagnose(game: Game, kind: String, detail: String = "", core: String? = null, accepted: Boolean? = null) {
        val s = _ui.value
        if (s.selfTest.stage != 0 || s.demo != null) return
        val ready = s.shizuku == ShizukuShell.State.READY
        val exists: Boolean? = when {
            s.directFiles -> File(game.path).exists()
            ready && app.odinsetup.booster.Cmd.validPath(game.path) -> runCatching { shizuku.exec("[ -e ${app.odinsetup.booster.Cmd.quote(game.path)} ] && echo oui").output.contains("oui") }.getOrNull()
            else -> null
        }
        val rom = s.romChecks[game.path]
        val bios = biosOf[game.system]?.let { label -> s.biosStatus.firstOrNull { it.system == label } }
        val missingBios = bios != null && !bios.present && !bios.optional
        // Le fichier a disparu, ou le BIOS obligatoire manque : c'est la vraie cause, quelle que soit la façon dont le lancement a fini.
        val k = when { exists == false && kind != "shizuku" -> "fichier"; missingBios && (kind == "refus" || kind == "ferme") -> "bios"; else -> kind }
        val checks = listOf(
            DiagCheck("Fichier du jeu", when { exists == false -> "introuvable"; rom is app.odinsetup.library.RomCheck.Broken -> "trouvé, mais abîmé"; rom is app.odinsetup.library.RomCheck.Ok -> "trouvé et conforme"; exists == true -> "trouvé"; else -> "non vérifié" },
                when { exists == false || rom is app.odinsetup.library.RomCheck.Broken -> false; exists == true -> true; else -> null }),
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
        _ui.update { it.copy(launchDiag = LaunchDiag(game.title, sys, k, headline, text, checks, repair)) }
    }

    fun closeLaunchDiag() = _ui.update { it.copy(launchDiag = null) }

    /** Relève ce que la page « À régler » affiche : étapes à la main, BIOS, consoles sans émulateur, fréquence de l'écran. */
    fun refreshAtelier() {
        refreshShizuku()
        refreshManualSteps()
        if (_ui.value.biosStatus.isEmpty() && _ui.value.shizuku == ShizukuShell.State.READY) checkBios()
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val hz = runCatching {
                val d = (ctx.getSystemService(android.content.Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager).getDisplay(android.view.Display.DEFAULT_DISPLAY)
                val now = d.mode
                // Même définition que le mode actuel : on ne compare que la fréquence.
                val max = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxOfOrNull { it.refreshRate } ?: d.refreshRate
                Math.round(d.refreshRate) to Math.round(max)
            }.getOrNull()
            val installed: (String) -> Boolean = { versionOf(listOf(it)) != null }
            val none = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                _ui.value.library.filter { it.system != RomSystems.PORTS }.groupBy { it.system }.filter { (sys, games) ->
                    app.odinsetup.library.GameLauncher.commands(games.first(), installed).isEmpty() && app.odinsetup.library.GameLauncher.openOnlyFor(sys, installed) == null
                }.keys.map { RomSystems.label(it) }.sorted()
            }
            _ui.update { it.copy(noEmulator = none, screenHz = hz) }
            refreshSalon()
        }
    }

    /**
     * Profil de puissance : règle d'un coup la résolution des consoles 3D (PS2, GameCube, PSP, 3DS, Dreamcast, N64), puis réécrit les réglages
     * des émulateurs par le circuit habituel (avec sa copie de secours). « equilibre » reprend ce qui est conseillé pour l'appareil.
     */
    fun setPowerProfile(profile: String) {
        if (profile !in setOf("eco", "equilibre", "max")) return
        prefs.powerProfile = profile
        _ui.update { it.copy(powerProfile = profile) }
        setRetroUpscale(when (profile) { "eco" -> RetroUpscale.X2; "max" -> RetroUpscale.X4; else -> Reco.retroUpscale(_ui.value.active).first })
        remember("Profil ${when (profile) { "eco" -> "Éco"; "max" -> "Max"; else -> "Équilibré" }} choisi")
        reapplyConfigs()
    }

    fun setSalonMode(mode: String) { prefs.salonMode = mode; _ui.update { it.copy(salonMode = mode) }; refreshSalon() }

    /** Mode Salon actif ? En « auto » : un écran externe est branché (dock, HDMI) ou une manette externe est reliée. */
    fun refreshSalon() {
        val ctx = getApplication<Application>()
        val active = when (_ui.value.salonMode) {
            "on" -> true
            "off" -> false
            else -> runCatching {
                val screens = (ctx.getSystemService(android.content.Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager).getDisplays(android.hardware.display.DisplayManager.DISPLAY_CATEGORY_PRESENTATION).isNotEmpty()
                val pad = android.view.InputDevice.getDeviceIds().map { id -> android.view.InputDevice.getDevice(id) }.filterNotNull()
                    .any { it.isExternal && !it.isVirtual && (it.sources and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD }
                screens || pad
            }.getOrDefault(false)
        }
        if (active != _ui.value.salonActive) _ui.update { it.copy(salonActive = active) }
    }

    // ---- Copie vers un autre appareil ----

    private var lanServer: app.odinsetup.autosetup.LanServer? = null
    private var shareJob: Job? = null

    private fun wifiAddress(): java.net.InetAddress? = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<java.net.Inet4Address>().firstOrNull { it.isSiteLocalAddress }
    }.getOrNull()

    /** Réglages d'Odin Setup écrits dans le dossier Gaming, pour partir avec lui. Aucun mot de passe, aucune clé. */
    private fun transferBundle(): app.odinsetup.autosetup.TransferBundle {
        val s = _ui.value
        return app.odinsetup.autosetup.TransferBundle(
            theme = s.theme, powerProfile = s.powerProfile, salonMode = s.salonMode,
            emulators = s.emulators.filter { it.installedVersion != null }.map { it.id },
            favorites = s.favorites.toList(), finished = s.finished.toList(), collections = s.collections,
            playTotals = s.playTotals, playCounts = s.playCounts, playLast = s.playLast, playDays = s.playDays, followed = s.followed.map { it.key },
        ).mapPaths { app.odinsetup.autosetup.TransferBundle.portable(it, s.storageBase) }
    }

    /**
     * Partage le dossier Gaming sur le réseau local : l'autre appareil le récupère avec « Récupérer depuis le PC » en tapant l'adresse et le code
     * affichés ici. [withGames] : avec ou sans le dossier des jeux. S'arrête tout seul au bout de trente minutes.
     */
    fun shareStart(withGames: Boolean) {
        if (_ui.value.share != null) return
        if (!_ui.value.directFiles) { _ui.update { it.copy(shareMsg = "Active « Lecture directe des fichiers » dans Atelier › Réglages : l'appli en a besoin pour lire le dossier Gaming.") }; return }
        val ip = wifiAddress()
        if (ip == null) { _ui.update { it.copy(shareMsg = "Pas de réseau local : connecte cet appareil au même Wi-Fi que l'autre, puis réessaie.") }; return }
        _ui.update { it.copy(shareMsg = "Préparation…") }
        shareJob?.cancel()
        shareJob = viewModelScope.launch {
            val s = _ui.value
            val started = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val root = File(s.gamingRoot)
                    File(root, app.odinsetup.autosetup.TransferBundle.FILE).apply { parentFile?.mkdirs() }.writeText(app.odinsetup.autosetup.TransferBundle.encode(transferBundle()))
                    val roms = if (s.romsRoot.startsWith(s.gamingRoot + "/")) s.romsRoot.removePrefix(s.gamingRoot + "/") else null
                    val code = String.format(java.util.Locale.ROOT, "%06d", java.security.SecureRandom().nextInt(1_000_000))
                    val server = app.odinsetup.autosetup.LanServer(root, code, include = { withGames || roms == null || !(it == roms || it.startsWith("$roms/")) })
                    val port = runCatching { server.start(8765, ip) }.getOrElse { server.start(0, ip) }
                    val files = server.list()
                    lanServer = server
                    ShareUi("${ip.hostAddress}:$port", code, files.size, files.values.sum(), withGames)
                }
            }
            started.fold(
                { u -> _ui.update { it.copy(share = u, shareMsg = null) }; remember("Partage du dossier Gaming ouvert sur le réseau local") },
                { e -> _ui.update { it.copy(shareMsg = "Partage impossible : ${e.message ?: e.javaClass.simpleName}") } },
            )
            // Suivi de ce qui part, puis arrêt automatique.
            val until = System.currentTimeMillis() + 30 * 60_000L
            while (lanServer?.running == true && System.currentTimeMillis() < until) {
                delay(2000)
                val srv = lanServer ?: break
                _ui.update { u -> u.copy(share = u.share?.copy(sentFiles = srv.sentFiles.get(), sentBytes = srv.sentBytes.get())) }
            }
            shareStop(if (System.currentTimeMillis() >= until) "Partage arrêté au bout de trente minutes." else null)
        }
    }

    fun shareStop(msg: String? = "Partage arrêté.") {
        val sent = lanServer?.sentFiles?.get() ?: 0
        runCatching { lanServer?.stop() }
        lanServer = null
        if (_ui.value.share != null) _ui.update { it.copy(share = null, shareMsg = msg?.let { m -> "$m $sent fichier(s) envoyé(s)." }) }
    }

    /** Sur l'appareil qui reçoit : reprend les réglages d'Odin Setup arrivés avec le dossier Gaming (favoris, collections, temps de jeu, thème, profil). */
    fun importTransfer() {
        viewModelScope.launch {
            val s = _ui.value
            val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val path = "${s.gamingRoot}/${app.odinsetup.autosetup.TransferBundle.FILE}"
                if (s.directFiles) runCatching { File(path).readText() }.getOrNull()
                else runCatching { shizuku.exec("cat ${app.odinsetup.booster.Cmd.quote(path)} 2>/dev/null").output }.getOrNull()
            }
            val b = text?.let { app.odinsetup.autosetup.TransferBundle.decode(it) }?.mapPaths { app.odinsetup.autosetup.TransferBundle.local(it, s.storageBase) }
            if (b == null) { _ui.update { it.copy(shareMsg = "Aucun réglage à reprendre : le fichier ${app.odinsetup.autosetup.TransferBundle.FILE} n'est pas dans ton dossier Gaming.") }; return@launch }
            // On ajoute à ce qui existe déjà ici, on n'efface rien.
            val fav = prefs.favorites + b.favorites; val fin = prefs.finished + b.finished
            val cols = prefs.collections + b.collections.mapValues { (name, paths) -> (prefs.collections[name].orEmpty() + paths).distinct() }
            val totals = b.playTotals + prefs.playTotals.mapValues { (k, v) -> maxOf(v, b.playTotals[k] ?: 0L) }
            val counts = b.playCounts + prefs.playCounts.mapValues { (k, v) -> maxOf(v, b.playCounts[k] ?: 0L) }
            val last = b.playLast + prefs.playLast.mapValues { (k, v) -> maxOf(v, b.playLast[k] ?: 0L) }
            prefs.favorites = fav; prefs.finished = fin; prefs.collections = cols; prefs.playTotals = totals; prefs.playCounts = counts; prefs.playLast = last
            if (b.theme.isNotBlank()) prefs.theme = b.theme
            if (b.powerProfile.isNotBlank()) prefs.powerProfile = b.powerProfile
            if (b.salonMode.isNotBlank()) prefs.salonMode = b.salonMode
            val follow = (_ui.value.followed + b.followed.filter { k -> _ui.value.followed.none { it.key == k } }.map { Followed(it, "", "", 0L) })
            saveFollowed(follow)
            val known = _ui.value.emulators.map { it.id }.toSet()
            _ui.update {
                it.copy(
                    favorites = fav, finished = fin, collections = cols, playTotals = totals, playCounts = counts, playLast = last,
                    theme = prefs.theme, powerProfile = prefs.powerProfile, salonMode = prefs.salonMode,
                    selectedEmus = it.selectedEmus + b.emulators.filter { id -> id in known },
                    shareMsg = "Réglages repris : ${b.favorites.size} favori(s), ${b.collections.size} collection(s), ${b.emulators.size} émulateur(s) cochés dans Installation.",
                )
            }
            refreshSalon()
            remember("Réglages repris d'un autre appareil")
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Découvrir : thèmes, historique, retour en arrière, homebrew, patchs, dépôts suivis
    // ---------------------------------------------------------------------------------------------

    fun setTheme(name: String) { prefs.theme = name; _ui.update { it.copy(theme = name) } }

    private fun remember(text: String, error: Boolean = false) {
        val now = (listOf(HistoryLine(System.currentTimeMillis(), text.replace('\t', ' ').replace('\n', ' '), error)) + _ui.value.history).take(40)
        prefs.setLines("history", now.map { "${it.at}\t${if (it.error) 1 else 0}\t${it.text}" })
        _ui.update { it.copy(history = now) }
    }
    fun clearHistory() { prefs.setLines("history", emptyList()); _ui.update { it.copy(history = emptyList()) } }

    private fun saveMap(key: String, map: Map<String, String>) = prefs.setLines(key, map.map { it.key + "\t" + it.value })

    /** Dossier où l'appli garde, avant chaque mise à jour, la version installée (une seule par appli). */
    private val rollbackDir: String get() = "${_ui.value.storageBase}/OdinSetup/Retour"

    /** Copie l'APK installé avant de le remplacer : c'est lui qui servira au retour en arrière. Seulement pour une appli faite d'un seul fichier. */
    private suspend fun keepPrevious(pkg: String, version: String?) {
        if (!prefs.keepPrevious || version.isNullOrBlank() || !app.odinsetup.booster.Cmd.validPackage(pkg)) return
        val v = version.replace(Regex("[^A-Za-z0-9._-]"), "_").take(40)
        runCatching {
            val dir = app.odinsetup.booster.Cmd.quote(rollbackDir)
            shizuku.exec("p=\$(pm path $pkg | sed 's/^package://'); n=\$(echo \"\$p\" | grep -c .); if [ \"\$n\" = 1 ] && [ -f \"\$p\" ]; then mkdir -p $dir && rm -f $dir/${pkg}__*.apk && cp \"\$p\" $dir/${pkg}__$v.apk; fi")
        }
    }

    /** Relit les versions d'avant gardées sur l'appareil. */
    fun loadRollbacks() {
        viewModelScope.launch {
            val map = runCatching {
                shizuku.exec("ls ${app.odinsetup.booster.Cmd.quote(rollbackDir)} 2>/dev/null").output.lineSequence()
                    .mapNotNull { Regex("^(.+)__(.+)\\.apk$").find(it.trim())?.let { m -> m.groupValues[1] to m.groupValues[2] } }.toMap()
            }.getOrDefault(emptyMap())
            _ui.update { it.copy(rollbacks = map) }
        }
    }

    fun setKeepPrevious(v: Boolean) { prefs.keepPrevious = v; _ui.update { it.copy(keepPrevious = v) } }

    /** Efface les versions d'avant gardées (elles prennent de la place). */
    fun clearRollbacks() {
        if (!requireReady()) return
        viewModelScope.launch {
            runCatching { shizuku.exec("rm -f ${app.odinsetup.booster.Cmd.quote(rollbackDir)}/*__*.apk") }
            loadRollbacks()
        }
    }

    /** Version d'avant gardée pour cette appli, si elle diffère de celle installée. */
    fun previousOf(e: EmuChoice): String? = e.packages.firstNotNullOfOrNull { _ui.value.rollbacks[it] }?.takeIf { it != e.installedVersion?.replace(Regex("[^A-Za-z0-9._-]"), "_")?.take(40) }

    /**
     * Retour en arrière : réinstalle par-dessus la version gardée avant la dernière mise à jour, sans désinstaller, donc sans toucher aux données
     * de l'appli. Si Android refuse (certaines versions l'interdisent), rien n'est modifié et le message le dit.
     */
    fun rollback(e: EmuChoice) {
        if (job?.isActive == true || _ui.value.appsBusy != null || !requireReady()) return
        val pkg = e.packages.firstOrNull { it in _ui.value.rollbacks } ?: return
        val v = _ui.value.rollbacks.getValue(pkg)
        val label = e.name.substringBefore(" (")
        if (!app.odinsetup.booster.Cmd.validPackage(pkg)) return
        _ui.update { it.copy(appsBusy = "Retour en arrière", appsProgress = 0.3f, appsLog = emptyList(), appsItem = "$label : retour à la version $v, ne touche à rien", appsItemProgress = null) }
        job = viewModelScope.launch {
            try {
                val f = app.odinsetup.booster.Cmd.quote("$rollbackDir/${pkg}__$v.apk")
                shizuku.exec("am force-stop $pkg")
                val r = shizuku.exec("s=\$(stat -c %s $f) && cat $f | pm install -r -d -S \$s")
                val ok = r.output.contains("Success")
                val msg = when {
                    ok -> "$label : revenu à la version $v"
                    r.output.contains("DOWNGRADE") -> "$label : Android refuse de revenir en arrière sans désinstaller l'appli. Rien n'a été modifié."
                    else -> "$label : retour impossible (${r.output.trim().takeLast(160).ifBlank { "aucune réponse" }})"
                }
                if (ok) {
                    shizuku.exec("rm -f $f")
                    // La mise à jour qu'on vient de quitter n'est plus proposée d'office.
                    _ui.value.appsRemote[e.id]?.let { remote -> val held = _ui.value.held + (e.id to remote); saveMap("held", held); _ui.update { it.copy(held = held) } }
                }
                _ui.update { it.copy(appsLog = listOf(LogLine(msg, !ok))) }
                remember(msg, !ok)
            } finally {
                _ui.update { it.copy(appsBusy = null, appsProgress = null, appsItem = null, appsItemProgress = null) }
                loadEmulators()
                loadRollbacks()
            }
        }
    }

    /** Propose de nouveau la mise à jour mise de côté après un retour en arrière. */
    fun unhold(id: String) { val held = _ui.value.held - id; saveMap("held", held); _ui.update { it.copy(held = held) } }

    // ---- Homebrew ----

    /** Charge une page du catalogue homebrew. [more] : la page suivante, ajoutée à la liste. */
    fun hbSearch(platform: String = _ui.value.hb.platform, type: String = _ui.value.hb.type, query: String = _ui.value.hb.query, more: Boolean = false) {
        val cur = _ui.value.hb
        if (cur.loading) return
        val page = if (more) cur.page + 1 else 1
        _ui.update { it.copy(hb = cur.copy(platform = platform, type = type, query = query, loading = true, error = null, entries = if (more) cur.entries else emptyList())) }
        viewModelScope.launch {
            val res = runCatching {
                val r = http.get(app.odinsetup.catalog.HomebrewHub.searchUrl(platform, type, query, page), useToken = false)
                if (r.code !in 200..299) throw IllegalStateException("le site a répondu ${r.code}")
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { app.odinsetup.catalog.HomebrewHub.parsePage(r.body) }
            }
            _ui.update { s ->
                val h = s.hb
                res.fold(
                    { p -> s.copy(hb = h.copy(loading = false, entries = (if (more) h.entries else emptyList()) + p.entries.filter { n -> h.entries.none { it.slug == n.slug } || !more }, page = page, pages = p.pages, total = p.total)) },
                    { e -> s.copy(hb = h.copy(loading = false, error = "Catalogue injoignable : ${e.message ?: "pas de réponse"}. Vérifie la connexion puis réessaie.")) },
                )
            }
        }
    }

    /** Dossier de jeux d'une console : celui que la bibliothèque utilise déjà, sinon le dossier prévu par l'installation. */
    private fun romDir(system: String): String =
        _ui.value.library.firstOrNull { it.system == system }?.dir ?: "${_ui.value.romsRoot}/${_ui.value.destFolders[system] ?: system}"

    /** Télécharge un homebrew chez Homebrew Hub et le range dans le dossier de jeux de sa console. */
    fun hbInstall(h: app.odinsetup.catalog.Homebrew) {
        val system = h.system ?: return
        if (_ui.value.hb.installing != null || !requireReady()) return
        _ui.update { it.copy(hb = it.hb.copy(installing = h.slug, error = null)) }
        viewModelScope.launch {
            val tmp = File(getApplication<Application>().cacheDir, "hb_${System.currentTimeMillis()}.rom")
            try {
                val dest = "${romDir(system)}/${app.odinsetup.catalog.HomebrewHub.fileName(h)}"
                // Une cartouche de ces consoles ne dépasse pas 32 Mo.
                val code = http.fetchToFile(h.fileUrl, tmp, 33L * 1024 * 1024)
                val why = when {
                    code == -1 -> "fichier trop gros pour une cartouche"
                    code == -2 -> "le téléchargement s'est coupé, réessaie"
                    code == -3 -> "pas de réponse de Homebrew Hub, vérifie la connexion"
                    code != 200 -> "Homebrew Hub ne donne pas ce fichier (réponse $code)"
                    !app.odinsetup.booster.Cmd.validPath(dest) -> "nom de fichier refusé"
                    !shizuku.exec("mkdir -p ${app.odinsetup.booster.Cmd.quote(dest.substringBeforeLast('/'))}").ok -> "impossible de créer le dossier ${dest.substringBeforeLast('/')}"
                    else -> shizuku.exec("cat > ${app.odinsetup.booster.Cmd.quote(dest)}", stdin = tmp).let { r -> if (r.ok) null else "copie refusée dans ${dest.substringBeforeLast('/')} (${r.output.trim().take(120).ifEmpty { "code ${r.exitCode}" }})" }
                }
                if (why == null) {
                    val map = _ui.value.hbInstalled + (h.slug to dest)
                    saveMap("homebrew", map)
                    _ui.update { it.copy(hbInstalled = map) }
                    remember("Homebrew « ${h.title} » rangé dans ${app.odinsetup.autosetup.RomSystems.label(system)}")
                    rescanSoon()
                } else {
                    _ui.update { it.copy(hb = it.hb.copy(error = "« ${h.title} » : $why.")) }
                    remember("Homebrew « ${h.title} » : $why", true)
                }
            } catch (c: CancellationException) { throw c } catch (x: Exception) {
                _ui.update { it.copy(hb = it.hb.copy(error = "« ${h.title} » : ${x.message}")) }
            } finally {
                tmp.delete()
                _ui.update { it.copy(hb = it.hb.copy(installing = null)) }
            }
        }
    }

    /** Retire un homebrew installé par l'appli (son fichier seulement). */
    fun hbRemove(slug: String) {
        val path = _ui.value.hbInstalled[slug] ?: return
        if (!requireReady() || !app.odinsetup.booster.Cmd.validPath(path)) return
        viewModelScope.launch {
            runCatching { shizuku.exec("rm -f ${app.odinsetup.booster.Cmd.quote(path)}") }
            val map = _ui.value.hbInstalled - slug
            saveMap("homebrew", map)
            // Le jeu disparaît tout de suite de la liste ; la relecture confirme ensuite.
            _ui.update { it.copy(hbInstalled = map, library = it.library.filter { g -> g.path != path }) }
            rescanSoon()
        }
    }

    // ---- Patchs (traductions, corrections) ----

    val patchDir: String get() = "${_ui.value.storageBase}/OdinSetup/Patchs"

    /** Liste les patchs posés dans OdinSetup/Patchs et cherche le jeu de chacun : par son empreinte (BPS, UPS), sinon par son nom. */
    fun loadPatches() {
        if (_ui.value.patchBusy) return
        if (!_ui.value.directFiles) { _ui.update { it.copy(patches = emptyList(), patchMsg = "Active « Lecture directe des fichiers » dans Atelier › Réglages : l'appli en a besoin pour lire tes patchs et écrire la copie du jeu.") }; return }
        _ui.update { it.copy(patchBusy = true, patchMsg = null) }
        viewModelScope.launch {
            val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val dir = File(patchDir).also { it.mkdirs() }
                    val games = _ui.value.library.filter { it.system != app.odinsetup.autosetup.RomSystems.PORTS }
                    dir.listFiles().orEmpty().filter { it.isFile && it.extension.lowercase() in setOf("ips", "bps", "ups") && it.length() <= 64L * 1024 * 1024 }.sortedBy { it.name.lowercase() }.mapNotNull { f ->
                        val info = app.odinsetup.library.RomPatch.info(f.readBytes()) ?: return@mapNotNull null
                        // Jeu attendu : même taille puis même empreinte ; à défaut, le jeu dont le titre ressemble le plus au nom du patch.
                        val exact = if (info.sourceSize != null && info.sourceCrc != null)
                            games.asSequence().filter { g -> File(g.path).let { it.isFile && it.length() == info.sourceSize } }.take(60).firstOrNull { g -> crcOfFile(File(g.path)) == info.sourceCrc }
                        else null
                        val words = f.nameWithoutExtension.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.toSet()
                        val byName = if (exact != null || info.sourceSize != null) null else games.map { g -> g to g.title.lowercase().split(Regex("[^a-z0-9]+")).count { it in words } }.filter { it.second >= 2 }.maxByOrNull { it.second }?.first
                        PatchFile(f.absolutePath, f.name, info.format.name, info.sourceSize, info.sourceCrc, (exact ?: byName)?.path)
                    }
                }.getOrDefault(emptyList())
            }
            _ui.update { it.copy(patches = found, patchBusy = false) }
        }
    }

    /** Applique un patch à une copie du jeu : l'original ne bouge pas, la copie est rangée à côté avec le nom du patch entre crochets. */
    fun applyPatch(patch: PatchFile, gamePath: String) {
        if (_ui.value.patchBusy || !_ui.value.directFiles) return
        val game = _ui.value.library.firstOrNull { it.path == gamePath } ?: return
        _ui.update { it.copy(patchBusy = true, patchMsg = "Application de ${patch.name}…") }
        viewModelScope.launch {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val src = File(game.path)
                    if (!src.isFile || src.length() > app.odinsetup.library.RomPatch.MAX_SIZE) throw app.odinsetup.library.RomPatch.PatchException("ce jeu est trop gros ou illisible pour être patché ici")
                    val out = app.odinsetup.library.RomPatch.apply(src.readBytes(), File(patch.path).readBytes())
                    val tag = patch.name.substringBeforeLast('.').replace(Regex("[\\\\/:*?\"<>|\\[\\]\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(40).ifEmpty { "patch" }
                    val dest = File(src.parentFile, "${src.nameWithoutExtension} [$tag].${src.extension}")
                    if (dest.exists()) throw app.odinsetup.library.RomPatch.PatchException("la copie « ${dest.name} » existe déjà")
                    dest.writeBytes(out)
                    dest
                }
            }
            result.fold(
                { dest ->
                    val map = _ui.value.patched + (dest.absolutePath to patch.name)
                    saveMap("patched", map)
                    _ui.update { it.copy(patched = map, patchBusy = false, patchMsg = "Fait : « ${dest.name} » est rangé à côté de l'original, qui n'a pas bougé.") }
                    remember("Patch ${patch.name} appliqué à une copie de « ${game.title} »")
                    rescanSoon()
                },
                { e -> _ui.update { it.copy(patchBusy = false, patchMsg = "${patch.name} : ${e.message ?: "échec"}. Rien n'a été modifié.") } },
            )
        }
    }

    /** Retire une copie patchée (jamais l'original). */
    fun removePatched(path: String) {
        if (path !in _ui.value.patched || !_ui.value.directFiles) return
        viewModelScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { File(path).delete() } }
            val map = _ui.value.patched - path
            saveMap("patched", map)
            _ui.update { it.copy(patched = map, patchMsg = "Copie retirée.", library = it.library.filter { g -> g.path != path }) }
            rescanSoon()
        }
    }

    // ---- Dépôts suivis ----

    private fun saveFollowed(list: List<Followed>) {
        prefs.setLines("followed", list.map { "${it.key}\t${it.seen}\t${it.latest}\t${it.checkedAt}" })
        _ui.update { it.copy(followed = list) }
    }

    private suspend fun latestOf(ref: app.odinsetup.catalog.RepoRef): Result<String?> = runCatching {
        val r = http.get(ref.latestUrl)
        when {
            r.code == 404 -> null
            r.code == 403 || r.code == 429 -> throw IllegalStateException("limite de demandes atteinte, réessaie plus tard")
            r.code !in 200..299 -> throw IllegalStateException("réponse ${r.code}")
            else -> app.odinsetup.catalog.Repos.latestTag(r.body)
        }
    }

    /** Suit un dépôt (« auteur/depot » ou son adresse) : l'appli retient sa dernière version et signalera la suivante. */
    fun followRepo(input: String) {
        val ref = app.odinsetup.catalog.Repos.parse(input)
        if (ref == null) { _ui.update { it.copy(reposMsg = "Dépôt non reconnu. Écris « auteur/depot » ou colle son adresse GitHub ou Codeberg.") }; return }
        if (_ui.value.followed.any { it.key == ref.key }) { _ui.update { it.copy(reposMsg = "${ref.label} est déjà suivi.") }; return }
        if (_ui.value.reposBusy) return
        _ui.update { it.copy(reposBusy = true, reposMsg = null) }
        viewModelScope.launch {
            val res = latestOf(ref)
            val msg = res.fold(
                { tag ->
                    if (tag == null) "${ref.label} ne publie pas de versions : il n'y a rien à suivre. Tu peux toujours ouvrir sa page."
                    else {
                        saveFollowed(_ui.value.followed + Followed(ref.key, tag, tag, System.currentTimeMillis()))
                        // Un dépôt que tu ajoutes toi-même devient aussi une appli du catalogue : on peut l'installer d'ici ou le relier à une appli déjà là.
                        if (app.odinsetup.catalog.Repos.curated.none { it.ref.key == ref.key }) { CatalogExtras.addCustom(ref); loadEmulators() }
                        "${ref.label} suivi. Dernière version : $tag."
                    }
                },
                { e -> "${ref.label} : ${e.message ?: "pas de réponse"}." },
            )
            _ui.update { it.copy(reposBusy = false, reposMsg = msg) }
        }
    }

    /** Les dépôts que l'utilisateur avait ajoutés avant que l'appli sache les relier à une appli deviennent eux aussi des applis du catalogue. */
    private fun adoptOwnRepos() {
        val curated = app.odinsetup.catalog.Repos.curated.map { it.ref.key }.toSet()
        val known = CatalogExtras.customApps.map { it.id }.toSet()
        readFollowed(prefs).filter { it.key !in curated }.mapNotNull { app.odinsetup.catalog.Repos.parse(it.key) }
            .filter { CatalogExtras.customId(it) !in known }.forEach { CatalogExtras.addCustom(it) }
    }

    fun unfollowRepo(key: String) {
        saveFollowed(_ui.value.followed.filter { it.key != key })
        app.odinsetup.catalog.Repos.parse(key)?.let { ref ->
            if (CatalogExtras.customApps.any { it.id == CatalogExtras.customId(ref) }) { CatalogExtras.removeCustom(ref); viewModelScope.launch { loadEmulators() } }
        }
    }

    /** Liste les applis installées par l'utilisateur (hors système), pour choisir celle qu'on relie à un dépôt. */
    fun loadUserApps() {
        viewModelScope.launch {
            val list = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val pm = getApplication<Application>().packageManager
                runCatching {
                    @Suppress("DEPRECATION") pm.getInstalledApplications(0)
                        .filter { (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != "app.odinsetup" }
                        .map { pm.getApplicationLabel(it).toString() to it.packageName }.sortedBy { it.first.lowercase() }
                }.getOrDefault(emptyList())
            }
            _ui.update { it.copy(userApps = list) }
        }
    }

    /** Relie un dépôt ajouté par l'utilisateur à une appli déjà installée : l'appli connaît alors sa version et sait la mettre à jour depuis ce dépôt. */
    fun linkRepoApp(key: String, pkg: String?) {
        val ref = app.odinsetup.catalog.Repos.parse(key) ?: return
        val id = CatalogExtras.customId(ref)
        if (pkg == null) CatalogExtras.unlink(id) else CatalogExtras.link(id, pkg)
        viewModelScope.launch {
            loadEmulators()
            _ui.update { it.copy(reposMsg = if (pkg == null) "${ref.label} n'est plus relié à une appli." else "${ref.label} est relié à $pkg.") }
        }
    }

    /** L'utilisateur a vu la nouvelle version : elle n'est plus signalée. */
    fun markRepoSeen(key: String) = saveFollowed(_ui.value.followed.map { if (it.key == key) it.copy(seen = it.latest) else it })

    /** Regarde si les dépôts suivis ont sorti une version. Sans [force], pas plus d'une fois toutes les six heures. */
    fun checkRepos(force: Boolean = false) {
        val list = _ui.value.followed
        if (list.isEmpty() || _ui.value.reposBusy) return
        val now = System.currentTimeMillis()
        if (!force && list.all { now - it.checkedAt < 6 * 3600_000L }) return
        _ui.update { it.copy(reposBusy = true, reposMsg = null) }
        viewModelScope.launch {
            var failed = 0
            val out = list.map { f ->
                val ref = app.odinsetup.catalog.Repos.parse(f.key) ?: return@map f
                latestOf(ref).fold({ tag -> f.copy(latest = tag ?: f.latest, checkedAt = now) }, { failed++; f })
            }
            saveFollowed(out)
            val fresh = out.count { it.isNew }
            _ui.update { it.copy(reposBusy = false, reposMsg = when { failed > 0 -> "$failed dépôt(s) n'ont pas répondu."; fresh > 0 -> "$fresh nouvelle(s) version(s)."; else -> "Rien de nouveau." }) }
        }
    }

    /** Nom de la puce graphique, lu auprès du pilote (ex. « Adreno (TM) 750 ») ; null s'il est illisible. */
    private fun glRenderer(): String? = runCatching {
        val d = android.opengl.EGL14.eglGetDisplay(android.opengl.EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2); android.opengl.EGL14.eglInitialize(d, v, 0, v, 1)
        val cfgs = arrayOfNulls<android.opengl.EGLConfig>(1); val n = IntArray(1)
        android.opengl.EGL14.eglChooseConfig(
            d, intArrayOf(android.opengl.EGL14.EGL_RENDERABLE_TYPE, android.opengl.EGL14.EGL_OPENGL_ES2_BIT, android.opengl.EGL14.EGL_SURFACE_TYPE, android.opengl.EGL14.EGL_PBUFFER_BIT, android.opengl.EGL14.EGL_NONE),
            0, cfgs, 0, 1, n, 0,
        )
        val cfg = cfgs[0] ?: return@runCatching null
        val ctx = android.opengl.EGL14.eglCreateContext(d, cfg, android.opengl.EGL14.EGL_NO_CONTEXT, intArrayOf(android.opengl.EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, android.opengl.EGL14.EGL_NONE), 0)
        val surf = android.opengl.EGL14.eglCreatePbufferSurface(d, cfg, intArrayOf(android.opengl.EGL14.EGL_WIDTH, 1, android.opengl.EGL14.EGL_HEIGHT, 1, android.opengl.EGL14.EGL_NONE), 0)
        try {
            android.opengl.EGL14.eglMakeCurrent(d, surf, surf, ctx)
            android.opengl.GLES20.glGetString(android.opengl.GLES20.GL_RENDERER)
        } finally {
            android.opengl.EGL14.eglMakeCurrent(d, android.opengl.EGL14.EGL_NO_SURFACE, android.opengl.EGL14.EGL_NO_SURFACE, android.opengl.EGL14.EGL_NO_CONTEXT)
            android.opengl.EGL14.eglDestroySurface(d, surf); android.opengl.EGL14.eglDestroyContext(d, ctx)
        }
    }.getOrNull()

    /** Relève ce qui compte pour les jeux PC : puce graphique, mémoire, place libre, limite Android des processus enfants. */
    fun checkPc(note: String? = null) {
        if (_ui.value.pcChecking) return
        _ui.update { it.copy(pcChecking = true) }
        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val gpu = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { glRenderer() }.orEmpty()
                val adreno = Regex("Adreno\\D*(\\d{3,4})").find(gpu)?.groupValues?.get(1)?.toIntOrNull()
                val mem = android.app.ActivityManager.MemoryInfo().also { (ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(it) }
                // La mémoire annoncée par Android est un peu sous la taille vendue (16 Go donne environ 15,2) : on arrondit à la taille du commerce.
                val gib = mem.totalMem / (1024.0 * 1024.0 * 1024.0)
                val ram = listOf(2, 3, 4, 6, 8, 12, 16, 24, 32).firstOrNull { it >= gib - 0.3 } ?: gib.toInt()
                val free = runCatching { android.os.StatFs(_ui.value.storageBase.ifBlank { "/storage/emulated/0" }).availableBytes / (1024L * 1024L * 1024L) }.getOrDefault(0L)
                val sdk = android.os.Build.VERSION.SDK_INT
                val off: Boolean? = if (sdk < 31 || _ui.value.shizuku != ShizukuShell.State.READY) null
                else runCatching { shizuku.exec("settings get global settings_enable_monitor_phantom_procs").output.trim() }.getOrNull()?.let { it == "false" }
                _ui.update { it.copy(pcCheck = PcCheck(gpu, adreno, ram, free, off, sdk, note)) }
            } finally {
                _ui.update { it.copy(pcChecking = false) }
            }
        }
    }

    /**
     * Lève (ou remet) la limite Android des « processus enfants », le même réglage que « Désactiver les restrictions des processus enfants »
     * des options pour les développeurs. Android relit ce réglage tout de suite ; rien d'autre n'est modifié.
     */
    fun setChildLimit(lifted: Boolean) {
        if (!requireReady()) { checkPc("Shizuku n'est pas prêt : le réglage n'a pas été touché."); return }
        viewModelScope.launch {
            val r = runCatching { shizuku.exec("settings put global settings_enable_monitor_phantom_procs ${if (lifted) "false" else "true"}") }.getOrNull()
            val now = runCatching { shizuku.exec("settings get global settings_enable_monitor_phantom_procs").output.trim() }.getOrNull()
            val done = now == (if (lifted) "false" else "true")
            checkPc(
                if (done) (if (lifted) "Limite levée." else "Limite remise comme à l'origine.")
                else "Android a refusé le réglage : ${r?.output?.trim()?.take(140).orEmpty().ifBlank { "aucune réponse" }}",
            )
        }
    }

    /** Désinstalle les applis données avec une barre de progression. Jamais de ROMs touchées. */
    fun uninstallApps(ids: Collection<String>) {
        if (job?.isActive == true || _ui.value.appsBusy != null || !requireReady()) return
        val targets = installedApps.filter { it.id in ids }
        if (targets.isEmpty()) return
        _ui.update { it.copy(appsBusy = "Désinstallation", appsProgress = 0f, appsLog = emptyList(), appsItem = null, appsItemProgress = null) }
        job = viewModelScope.launch {
            try {
                var done = 0
                for (e in targets) {
                    _ui.update { it.copy(appsItem = "${e.name} (${done + 1}/${targets.size})", appsProgress = done / targets.size.toFloat()) }
                    for (pkg in e.packages.filter { Cmd.validPackage(it) && versionOf(listOf(it)) != null }) {
                        val r = shizuku.exec("pm uninstall $pkg")
                        val ok = (r.ok && r.output.contains("Success")) || uninstallWithConfirmation(pkg)
                        if (ok) journal.removePackage(pkg)
                        _ui.update { it.copy(appsLog = it.appsLog + LogLine((if (ok) "désinstallé : " else "toujours installé : ") + e.name, !ok)) }
                    }
                    done++
                    _ui.update { it.copy(appsProgress = done / targets.size.toFloat()) }
                }
            } finally {
                _ui.update { it.copy(appsBusy = null, appsProgress = null, appsItem = null, appsSel = emptySet()) }
                loadEmulators()
            }
        }
    }

    // --- Dossier Gaming : création et import des BIOS / clés / firmwares -------------------------
    fun createGamingTree() {
        if (_ui.value.importRunning || !requireReady()) return
        _ui.update { it.copy(importRunning = true, importLog = emptyList(), importProgress = null) }
        viewModelScope.launch {
            try {
                val base = _ui.value.gamingRoot
                val folders = runCatching { refreshDestFolders() }.getOrDefault(emptyMap())
                val roms = _ui.value.romsRoot
                val n = GamingImporter(shizuku, journal).createTree(base) +
                    GamingImporter(shizuku, journal).createConsoleFolders(roms, folders)
                _ui.update { it.copy(importLog = listOf(LogLine("$base et $roms prêts ($n dossier(s) créé(s), un par console). Copie tes BIOS, clés et firmwares dedans, puis touche « Importer ».", false))) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _ui.update { it.copy(importLog = listOf(LogLine("Erreur : ${e.message}", true))) }
            } finally { _ui.update { it.copy(importRunning = false) } }
        }
    }

    val lanHost: String get() = prefs.lanHost

    /** Télécharge Gaming depuis le PC (script Servir_Gaming.pyw), puis lance l'import. */
    fun fetchFromPc(host: String, code: String, grantPermissions: Boolean) {
        if (_ui.value.importRunning || job?.isActive == true || !requireReady()) return
        prefs.lanHost = host.trim()
        _ui.update { it.copy(importRunning = true, importLog = emptyList(), importProgress = 0f, importItem = null) }
        viewModelScope.launch {
            var copied = 0
            try {
                val ctx = getApplication<Application>()
                copied = LanFetcher(shizuku, File(ctx.cacheDir, "lan"), journal).fetch(
                    host, code, _ui.value.gamingRoot,
                    onProgress = { f, item -> _ui.update { it.copy(importProgress = f, importItem = item) } },
                ) { t, e -> _ui.update { it.copy(importLog = it.importLog + LogLine(t, e)) } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _ui.update { it.copy(importLog = it.importLog + LogLine("Erreur : ${e.message}", true)) }
            } finally {
                _ui.update { it.copy(importRunning = false, importProgress = null, importItem = null) }
            }
            // Les fichiers sont là : on les range dans les émulateurs sans attendre un second appui.
            if (copied > 0 || _ui.value.importLog.any { it.text.contains("déjà en place") }) importGaming(grantPermissions, keepLog = true)
        }
    }

    /** Restaure sa propre sauvegarde (.zip hébergée par l'utilisateur), puis lance l'import. Le mot de passe n'est jamais enregistré. */
    fun restoreFromUrl(url: String, user: String, password: String, grantPermissions: Boolean) {
        if (_ui.value.importRunning || job?.isActive == true || !requireReady()) return
        prefs.restoreUrl = url.trim()
        _ui.update { it.copy(importRunning = true, importLog = emptyList(), importProgress = 0f, importItem = null) }
        viewModelScope.launch {
            var ok = false
            try {
                val ctx = getApplication<Application>()
                ok = UrlRestorer(shizuku, File(ctx.cacheDir, "restore")).restore(
                    url, user, password, _ui.value.gamingRoot,
                    onProgress = { f, item -> _ui.update { it.copy(importProgress = f, importItem = item) } },
                ) { t, e -> _ui.update { it.copy(importLog = it.importLog + LogLine(t, e)) } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _ui.update { it.copy(importLog = it.importLog + LogLine("Erreur : ${e.message}", true)) }
            } finally {
                _ui.update { it.copy(importRunning = false, importProgress = null, importItem = null) }
            }
            if (ok) importGaming(grantPermissions, keepLog = true)
        }
    }

    val restoreUrl: String get() = prefs.restoreUrl

    fun importGaming(grantPermissions: Boolean, keepLog: Boolean = false) {
        if (_ui.value.importRunning || job?.isActive == true || !requireReady()) return
        _ui.update { it.copy(importRunning = true, importLog = if (keepLog) it.importLog else emptyList(), importProgress = 0f, importItem = null) }
        viewModelScope.launch {
            try {
                val s = _ui.value
                GamingImporter(shizuku, journal).import(
                    s.gamingRoot, s.biosRoot, { versionOf(listOf(it)) != null }, grantPermissions,
                    onProgress = { f, item -> _ui.update { it.copy(importProgress = f, importItem = item) } },
                ) { t, e -> _ui.update { it.copy(importLog = it.importLog + LogLine(t, e)) } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _ui.update { it.copy(importLog = it.importLog + LogLine("Erreur : ${e.message}", true)) }
            } finally {
                _ui.update { it.copy(importRunning = false, importProgress = null, importItem = null) }
                runCatching { File(getApplication<Application>().filesDir, "last_import.log").writeText(_ui.value.importLog.joinToString("\n") { (if (it.error) "[ERREUR] " else "") + it.text }) }
                reapplyConfigs() // les émulateurs pointent vers le dossier BIOS
            }
        }
    }

    // --- Premier lancement guidé ----------------------------------------------------------------------
    private var firstLaunchGate: CompletableDeferred<Unit>? = null

    fun firstLaunchContinue() { firstLaunchGate?.complete(Unit) }

    /** Ouvre RetroArch, Flycast et Eden quelques secondes (ils créent leur config seuls), puis PPSSPP et Azahar un par un (choix de dossier à faire), puis réapplique. */
    fun firstLaunchAll() {
        if (_ui.value.firstLaunchRunning || _ui.value.reapplyRunning || job?.isActive == true || !requireReady()) return
        _ui.update { it.copy(firstLaunchRunning = true, firstLaunchItem = null, firstLaunchWait = null) }
        viewModelScope.launch {
            try {
                val auto = listOf("RetroArch" to listOf("com.retroarch.aarch64", "com.retroarch"), "Flycast" to listOf("com.flycast.emulator"), "Eden" to listOf("dev.eden.eden_emulator"))
                val manual = listOf("PPSSPP" to listOf("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold"), "Azahar" to listOf("org.azahar_emu.azahar"))
                val back = "monkey -p app.odinsetup -c android.intent.category.LAUNCHER 1"
                for ((name, pk) in auto) {
                    val pkg = pk.firstOrNull { versionOf(listOf(it)) != null } ?: continue
                    _ui.update { it.copy(firstLaunchItem = "Ouverture de $name…") }
                    shizuku.exec("monkey -p $pkg -c android.intent.category.LAUNCHER 1")
                    delay(7000)
                    // Retour d'abord (l'émulateur enregistre ses fichiers en quittant l'écran), puis fermeture complète.
                    shizuku.exec(back)
                    delay(1500)
                    closeApp(pkg)
                }
                for ((name, pk) in manual) {
                    val pkg = pk.firstOrNull { versionOf(listOf(it)) != null } ?: continue
                    _ui.update { it.copy(firstLaunchItem = "$name est ouvert : choisis ses dossiers, puis ferme-le, le suivant s'ouvrira seul", firstLaunchWait = name) }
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
                    closeApp(pkg)
                    _ui.update { it.copy(firstLaunchWait = null) }
                    delay(800)
                }
                shizuku.exec(back)
            } finally {
                firstLaunchGate = null
                _ui.update { it.copy(firstLaunchRunning = false, firstLaunchItem = null, firstLaunchWait = null) }
            }
            reapplyConfigs()
        }
    }

    // --- Guide des étapes à faire à la main ---------------------------------------------------------
    fun refreshManualSteps() {
        if (_ui.value.manualBusy) return
        refreshShizuku()
        _ui.update { it.copy(manualBusy = true) }
        viewModelScope.launch {
            try {
                val s = _ui.value
                val ready = s.shizuku == ShizukuShell.State.READY
                val installed: (String) -> Boolean = { versionOf(listOf(it)) != null }
                val missing = if (!ready) emptyList() else runCatching {
                    val folders = organizer().existingFolders()
                    val profile = ProfileBuilder.build(s.choices, romsRoot = s.romsRoot, biosRoot = s.biosRoot, folderNames = folders)
                    ConfigInjector(shizuku, File(getApplication<Application>().cacheDir, "inject"), null)
                        .applyProfile(profile, installed, s.applyUnverified, dryRun = true)
                        .filter { it.message.contains(app.odinsetup.autosetup.ManualSteps.FIRST_RUN) }
                        .map { l -> l.target to profile.firstOrNull { it.name == l.target }?.packages?.firstOrNull(installed) }
                }.getOrDefault(emptyList())
                val ticked = prefs.manualDone
                val steps = app.odinsetup.autosetup.ManualSteps.build(
                    shizuku, ready, installed, missing, prefs.steamGridKey.isNotBlank(),
                    coresVerified = prefs.coresVerified, coresNoGame = prefs.coresNoGame,
                    xiaomi = s.info.manufacturer.contains("xiaomi", true) || android.os.Build.BRAND.orEmpty().lowercase().let { it == "poco" || it == "redmi" || it == "xiaomi" },
                ).map { if (it.done == null && it.id in ticked) it.copy(done = true) else it }
                _ui.update { it.copy(manualSteps = steps) }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
            } finally { _ui.update { it.copy(manualBusy = false) } }
        }
    }

    /**
     * Lance chaque cœur RetroArch seul, sans jeu, et lit son journal : chargé = vérifié, absent = à installer.
     * RetroArch passe un instant à l'écran ; l'appli revient ensuite d'elle-même.
     */
    private val busyWindow by lazy { BusyWindow(getApplication<Application>()) }

    /** Vrai quand une boîte d'Android (confirmation d'installation, autorisation) est au premier plan : le plein écran la cacherait. */
    private val promptOnTop = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Message affiché par-dessus tout pendant une opération longue : (titre, détail, avancement, plein écran ?). null : rien. */
    private fun busyOf(u: AppUi, prompt: Boolean, front: Boolean): BusyInfo? {
        val ask = if (prompt) "\nAndroid te demande une confirmation : valide-la." else ""
        return when {
            // Un choix attend dans l'appli (installation silencieuse refusée) : rien ne doit le cacher.
            u.installBlocked != null -> null
            u.coresTest != null -> BusyInfo("Test des cœurs RetroArch", "En cours : ${u.coresTest}\nNe touche à rien, l'appli revient toute seule.", u.coresFraction, true)
            u.selfUpdateRunning -> BusyInfo("Mise à jour d'Odin Setup", u.selfUpdateMsg.orEmpty() + ask, u.selfUpdateProgress, !prompt)
            // Installation complète : plein écran, sauf si Android affiche une boîte à valider (alors simple bandeau, pour ne pas la cacher).
            u.running && u.installBlocked == null -> BusyInfo("Installation · ${u.stepTitle}", u.currentItem.orEmpty() + ask, u.progress, !prompt)
            // Installer ou mettre à jour une appli n'ouvre rien d'autre : jamais de plein écran (il cachait la fenêtre de confirmation d'Android
            // et bloquait le téléphone). Dans l'appli, la barre du bas suffit ; ailleurs, un simple bandeau qui ne prend pas les touches.
            u.appsBusy != null -> if (front) null else BusyInfo(u.appsBusy, u.appsItem.orEmpty() + ask, u.appsProgress, false)
            // Auto-test qui lance un jeu par console, premier lancement guidé (partie automatique) : les émulateurs s'ouvrent derrière l'écran noir.
            u.selfTest.stage == 1 && u.selfTest.launching -> BusyInfo("Auto-test", u.selfTest.item.orEmpty(), u.selfTest.fraction, true)
            u.firstLaunchRunning && u.firstLaunchWait == null -> BusyInfo("Premier lancement des émulateurs", (u.firstLaunchItem ?: "Préparation…") + "\nNe touche à rien, l'appli revient toute seule.", null, true)
            u.reapplyRunning -> BusyInfo("Réappliquer les réglages", u.reapplyLog.lastOrNull()?.text.orEmpty() + ask, null, !prompt)
            else -> null
        }
    }
    private class BusyInfo(val title: String, val detail: String, val fraction: Float?, val full: Boolean)

    /** Vrai tant que l'appli est à l'écran (entre onResume et onPause). */
    private val inFront = kotlinx.coroutines.flow.MutableStateFlow(true)
    fun onAppPaused() { inFront.value = false }
    private val busyTick = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** L'utilisateur a touché « Arrêter » ou « Masquer » : l'écran d'attente ne revient pas avant la fin de l'opération. */
    private val busyDismissed = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Bouton de l'écran d'attente plein écran : arrête ce qui peut l'être, et libère l'écran dans tous les cas. */
    private fun stopBusy() {
        val u = _ui.value
        busyDismissed.value = true
        busyWindow.hide()
        when {
            u.selfTest.stage == 1 -> stopSelfTest()
            u.running || u.appsBusy != null || u.selfUpdateRunning -> { restrictedAnswer?.cancel(); job?.cancel(); viewModelScope.launch { stopPendingInstall() } }
        }
        viewModelScope.launch { runCatching { shizuku.exec("monkey -p app.odinsetup -c android.intent.category.LAUNCHER 1") } }
    }

    private fun watchBusy() {
        viewModelScope.launch {
            var shown = false
            var key = ""
            var changedAt = android.os.SystemClock.elapsedRealtime()
            kotlinx.coroutines.flow.combine(_ui, promptOnTop, inFront, busyTick, busyDismissed) { u, p, f, _, d -> busyOf(u, p, f) to d }.collect { (b, dismissed) ->
                if (b == null) { if (shown) { busyWindow.hide(); shown = false }; if (busyDismissed.value) busyDismissed.value = false; key = "" }
                else if (dismissed) { if (shown) { busyWindow.hide(); shown = false } }
                else {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val k = "${b.title}|${b.detail}|${b.fraction}"
                    if (k != key) { key = k; changedAt = now }
                    // Plus rien ne bouge depuis 90 s : le plein écran rend la main (simple bandeau), pour ne jamais enfermer le téléphone.
                    val stalled = b.full && now - changedAt > 90_000L
                    val u = _ui.value
                    val canStop = u.selfTest.stage == 1 || u.running || u.selfUpdateRunning
                    busyShow(b.title, b.detail + if (stalled) "\nÇa n'avance plus : l'écran est libéré, tu peux revenir dans Odin Setup." else "", b.fraction, b.full && !stalled, if (canStop) "Arrêter" else "Masquer cet écran")
                    shown = true
                }
            }
        }
        viewModelScope.launch { while (true) { delay(5000); if (busyWindow.shown) busyTick.value++ } }
        // Sonde : pendant une installation, repère la boîte de confirmation d'Android pour laisser l'écran libre.
        viewModelScope.launch {
            while (true) {
                delay(1500)
                val u = _ui.value
                val longOp = (u.running || u.appsBusy != null || u.reapplyRunning || u.selfUpdateRunning) && u.coresTest == null
                if (!longOp) { if (promptOnTop.value) promptOnTop.value = false; continue }
                val top = runCatching { shizuku.exec("dumpsys activity activities | grep -E 'topResumedActivity|ResumedActivity' | head -n 2").output }.getOrDefault("")
                val known = Regex("packageinstaller|PackageInstaller|permissioncontroller|InstallStaging|UninstallerActivity|InstallConfirm|securitycenter|AdbInstall|com\\.android\\.vending|PlayProtect|VerifyApps|lbe\\.security", RegexOption.IGNORE_CASE).containsMatchIn(top)
                // Installation ou mise à jour d'une appli : rien d'autre qu'Odin Setup n'a de raison d'être devant. Toute autre fenêtre est une demande d'Android.
                val topPkg = Regex("u\\d+ ([A-Za-z0-9_.]+)/").find(top)?.groupValues?.get(1)
                val foreign = (u.appsBusy != null || u.selfUpdateRunning) && topPkg != null && topPkg != "app.odinsetup" && !topPkg.contains("launcher", true) && !topPkg.contains("home", true)
                promptOnTop.value = known || foreign
            }
        }
    }

    private var grantTried = false

    // Démarré ici, après les propriétés dont il dépend : dans le premier bloc init, elles ne sont pas encore créées (plantage au lancement).
    init { watchBusy() }

    /** Autorise l'affichage par-dessus les autres applis (Shizuku le peut) puis montre le message plein écran. */
    private suspend fun busyShow(title: String, detail: String, fraction: Float?, full: Boolean, stopLabel: String) {
        val ctx = getApplication<Application>()
        if (!busyWindow.available && !grantTried) {
            grantTried = true
            shizuku.exec("appops set ${ctx.packageName} SYSTEM_ALERT_WINDOW allow")
        }
        busyWindow.show(title, detail, fraction, full, stopLabel) { stopBusy() }
    }

    fun testCores() {
        val ra = listOf("com.retroarch.aarch64", "com.retroarch").firstOrNull { versionOf(listOf(it)) != null } ?: return
        if (_ui.value.coresTest != null || !requireReady()) return
        _ui.update { it.copy(coresTest = "préparation…", coresFraction = 0f, coresReport = emptyList()) }
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val report = StringBuilder()
            try {
                val cores = app.odinsetup.autosetup.CoreCheck.coreFiles(shizuku.exec("ls /storage/emulated/0/RetroArch/cores 2>/dev/null").output)
                var games = _ui.value.library
                if (games.isEmpty()) games = app.odinsetup.library.LibraryScanner(shizuku, _ui.value.romsRoot).scan()
                val cfgDir = "/storage/emulated/0/Android/data/$ra/files"
                val ok = mutableSetOf<String>(); val noGame = mutableSetOf<String>()
                val lines = mutableListOf<String>()
                // Échauffement : le premier lancement de RetroArch (démarrage à froid) se bloque souvent plus de 15 s sur Xiaomi et faussait le premier cœur.
                _ui.update { it.copy(coresTest = "préparation de RetroArch…") }
                shizuku.exec("am force-stop $ra; monkey -p $ra -c android.intent.category.LAUNCHER 1")
                delay(9000)
                cores.forEachIndexed { i, core ->
                    val label = core.removeSuffix("_libretro_android.so")
                    _ui.update { it.copy(coresTest = "$label (${i + 1}/${cores.size})", coresFraction = i / cores.size.toFloat()) }
                    val game = games.firstOrNull { app.odinsetup.library.GameLauncher.cores[it.system] == label }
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
                        if (app.odinsetup.autosetup.CoreCheck.classify(l2) == true) {
                            ok += core; lines += "✓ $label : chargé (test sans jeu)"; report.appendLine("$core → chargé (fichier factice)")
                        } else {
                            noGame += core; lines += "– $label : aucun jeu de ce type dans ta bibliothèque, impossible à tester"; report.appendLine("$core → sans jeu")
                        }
                        _ui.update { it.copy(coresReport = lines.toList()) }
                        return@forEachIndexed
                    }
                    val cmd = app.odinsetup.library.GameLauncher.commands(game) { it == ra }.firstOrNull()
                    if (cmd == null) { lines += "✗ $label : lancement impossible"; _ui.update { it.copy(coresReport = lines.toList()) }; return@forEachIndexed }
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
                        if (inHistory || app.odinsetup.autosetup.CoreCheck.classify(log) != null) break
                    }
                    verdict = inHistory || app.odinsetup.autosetup.CoreCheck.classify(log) == true
                    if (verdict) break
                    }
                    if (verdict) ok += core
                    lines += if (verdict) "✓ $label : chargé (${game.title.take(28)})" else "✗ $label : pas chargé (à installer dans RetroArch)"
                    _ui.update { it.copy(coresReport = lines.toList()) }
                    report.appendLine("$core → ${if (verdict) "chargé" else "non chargé"} (jeu : ${game.system}${if (inHistory) ", historique" else ""})")
                    if (!verdict) report.appendLine(log.lines().takeLast(8).joinToString("\n") { "    " + it.take(170) })
                }
                closeApp(ra); shizuku.exec("rm -f /data/local/tmp/odinsetup-core-mark")
                // Seuls les cœurs testés comptent : un cœur supprimé du dossier sort de la liste.
                // Un cœur vérifié une fois reste vérifié (il est installé dans RetroArch) : RetroArch se bloque au hasard sur Xiaomi,
                // un échec isolé ne doit pas effacer un succès précédent. « Marquer à refaire » remet tout à zéro.
                prefs.coresVerified = ok + prefs.coresVerified.filter { it in cores }
                prefs.coresNoGame = noGame
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                report.appendLine("Erreur : ${e.message}")
            } finally {
                runCatching { File(ctx.filesDir, "last_core_test.log").writeText(report.toString()) }
                runCatching { shizuku.exec("monkey -p ${ctx.packageName} -c android.intent.category.LAUNCHER 1") }
                _ui.update { it.copy(coresTest = null, coresFraction = 1f) }
                refreshManualSteps()
            }
        }
    }

    /** Coche ou décoche une étape que l'appli ne sait pas vérifier elle-même. */
    fun toggleManualStep(id: String) {
        // Les cœurs sont vérifiés par l'appli : « à refaire » efface ce qu'elle a vérifié, sinon l'étape resterait verte.
        if (id == "retroarch-coeurs" && _ui.value.manualSteps.firstOrNull { it.id == id }?.done == true) {
            prefs.coresVerified = emptySet(); prefs.coresNoGame = emptySet()
            _ui.update { it.copy(coresReport = emptyList()) }
            refreshManualSteps(); return
        }
        val now = prefs.manualDone
        prefs.manualDone = if (id in now) now - id else now + id
        refreshManualSteps()
    }

    fun openApp(pkg: String) {
        if (!app.odinsetup.booster.Cmd.validPackage(pkg)) return
        viewModelScope.launch { runCatching { shizuku.exec("monkey -p $pkg -c android.intent.category.LAUNCHER 1") } }
    }

    // --- Ma Bibliothèque ---------------------------------------------------------------------------
    /** Applis natives installées (ports recompilés, Peanuts Native et ses variantes) présentées comme des jeux de la catégorie « Ports & Natif ». */
    /** Icône d'une appli installée, enregistrée en PNG dans l'appli : elle sert de jaquette aux jeux de « Ports & Natif ». null si elle est illisible. */
    private fun appIconFile(pkg: String): String? = runCatching {
        val ctx = getApplication<Application>()
        val f = File(File(ctx.filesDir, "port_icons").apply { mkdirs() }, "$pkg.png")
        if (f.exists() && f.length() > 0) return@runCatching f.absolutePath
        val icon = ctx.packageManager.getApplicationIcon(pkg)
        val size = 256
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, size, size)
        icon.draw(android.graphics.Canvas(bmp))
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        f.absolutePath
    }.getOrNull()

    private suspend fun portGames(): Pair<List<Game>, Map<String, String>> {
        val out = mutableListOf<Game>(); val pkgs = linkedMapOf<String, String>()
        fun add(label: String, pkg: String) {
            val path = "/ports/" + label.replace('/', '-') + ".app"
            if (pkgs.values.contains(pkg)) return
            out += Game(path, RomSystems.PORTS, "/ports"); pkgs[path] = pkg
        }
        val entries = runCatching { catalogRepo.load().entries.filter { it.installable && it.group == ConsoleGroup.PORTS } }.getOrDefault(emptyList())
        for (e in entries) {
            val pkg = e.packageCandidates.firstOrNull { versionOf(listOf(it)) != null } ?: continue
            add(e.name.substringBefore(" (").trim(), pkg)
        }
        // Peanuts Native et ses copies (une par jeu converti) : leurs noms de paquet commencent par dev.nxnative / dev.bananative.
        val extra = runCatching {
            shizuku.exec("pm list packages 2>/dev/null | grep -E 'package:dev\\.(nxnative|bananative)'").output.lines()
                .map { it.removePrefix("package:").trim() }.filter { app.odinsetup.booster.Cmd.validPackage(it) }
        }.getOrDefault(emptyList())
        for (p in extra) add("Peanuts Native" + (p.removePrefix("dev.nxnative.android").removePrefix("dev.bananative.android").trim('.').takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: ""), p)
        return out to pkgs
    }

    /**
     * Lit /storage/emulated/0/OdinSetup/Assets (logos .svg, textures .png/.jpg/.webp, ≤ 5 Mo) et les copie dans l'appli.
     * « <console>.svg » = logo du ruban ; « <console>_cartouche.png », « <console>_boitier.png », « <console>_disque.png » = textures de cartouche, de boîtier et de disque de cette console.
     */
    private suspend fun loadCustomAssets(): Map<String, String> {
        val dir = "${_ui.value.storageBase}/OdinSetup/Assets"
        if (!app.odinsetup.booster.Cmd.validPath(dir)) return emptyMap()
        val out = File(getApplication<Application>().filesDir, "custom_assets").apply { mkdirs() }
        // Ce qui a déjà été copié (fichier d'origine, taille, date) : seuls les fichiers nouveaux ou modifiés sont recopiés, le démarrage est bien plus rapide.
        val manifest = File(out, "manifest.tsv")
        val known = HashMap<String, Triple<Long, Long, String>>()
        runCatching { manifest.readLines().forEach { l -> val p = l.split('\t'); if (p.size == 4) known[p[0]] = Triple(p[1].toLong(), p[2].toLong(), p[3]) } }
        val keep = HashMap<String, Triple<Long, Long, String>>()
        val result = linkedMapOf<String, String>()
        suspend fun take(source: String, size: Long, mtime: Long, localName: String): String? {
            val f = File(out, localName)
            val old = known[source]
            if (old != null && old.first == size && old.second == mtime && old.third == localName && f.length() == size) { keep[source] = old; return f.absolutePath }
            if (!fileAccess.copyTo(source, f, 8_000_000)) return null
            keep[source] = Triple(size, mtime, localName)
            return f.absolutePath
        }
        val files = runCatching { fileAccess.list(dir) }.getOrDefault(emptyList())
        // Les .webp animés passent en dernier : ils remplacent un logo fixe de la même console.
        for ((n, size, mtime) in files.sortedBy { if (it.first.substringAfterLast('.', "").lowercase() == "webp") 1 else 0 }.take(200)) {
            val ext = n.substringAfterLast('.', "").lowercase()
            if (ext !in setOf("svg", "png", "jpg", "jpeg", "webp") || !Regex("[A-Za-z0-9 _.()%+-]+").matches(n) || size <= 0 || size > 8_000_000) continue
            val base = n.substringBeforeLast('.').lowercase()
            // Pack « Icons webP » : « gb 24fps_12 frames… » → « gb » ; alias de console (ps1 → psx, 3ds → n3ds…).
            val key0 = base.substringBefore(" 24fps").replace(' ', '_')
            val key = packAliases[key0] ?: key0
            runCatching { take("$dir/$n", size, mtime, "$key.$ext") }.getOrNull()?.let { result[key] = it }
        }
        // Overlays de supports (pack « retro-media-overlay », CC BY-NC-SA, à copier soi-même dans OdinSetup/Assets/overlays) : un par console.
        val overlays = runCatching { fileAccess.list("$dir/overlays") }.getOrDefault(emptyList()).associateBy { it.first }
        for ((system, ov) in OverlayTable.all) {
            val f = overlays[ov.file] ?: continue
            runCatching { take("$dir/overlays/${ov.file}", f.second, f.third, "overlay_$system.png") }.getOrNull()?.let { result["overlay:$system"] = it }
        }
        // Ménage : copies qui ne correspondent plus à rien dans OdinSetup/Assets.
        val used = keep.values.map { it.third }.toSet() + manifest.name
        out.listFiles()?.forEach { if (it.name !in used) it.delete() }
        runCatching { manifest.writeText(keep.entries.joinToString("\n") { (k, v) -> "$k\t${v.first}\t${v.second}\t${v.third}" }) }
        return result
    }

    /**
     * Musiques d'ambiance fournies par l'utilisateur : fichiers audio de OdinSetup/Musique (ou Gaming/Musique), nommés d'après la console
     * (« gba.mp3 », « ps1.ogg »…) ; « menu » pour l'écran des consoles. Rien n'est fourni avec l'appli.
     */
    private suspend fun loadMusic(): Map<String, String> {
        val s = _ui.value
        val out = linkedMapOf<String, String>()
        val local = File(getApplication<Application>().filesDir, "music").apply { mkdirs() }
        val used = HashSet<String>()
        for (dir in listOf("${s.storageBase}/OdinSetup/Musique", "${s.gamingRoot}/Musique", "${s.storageBase}/OdinSetup/Music")) {
            if (!app.odinsetup.booster.Cmd.validPath(dir)) continue
            for ((n, size, mtime) in runCatching { fileAccess.list(dir) }.getOrDefault(emptyList())) {
                val ext = n.substringAfterLast('.', "").lowercase()
                if (ext !in setOf("mp3", "ogg", "m4a", "opus", "flac", "wav", "aac") || size <= 0 || size > 60_000_000) continue
                val base = n.substringBeforeLast('.').lowercase().filter { it.isLetterOrDigit() }
                val key = when (base) {
                    "menu", "accueil", "consoles", "home" -> "menu"
                    "favoris", "favorites" -> "favoris"
                    "recents", "recent" -> "recents"
                    "ports", "natif" -> RomSystems.PORTS
                    else -> packAliases[base] ?: continue
                }
                if (key in out) continue
                val path = "$dir/$n"
                if (fileAccess.direct(path)) { out[key] = path; continue }
                // Pas d'accès direct : copie dans l'appli (une fois ; refaite seulement si le fichier change).
                val f = File(local, "$key-$size-$mtime.$ext")
                if (f.length() == size || runCatching { fileAccess.copyTo(path, f, 60_000_000) }.getOrDefault(false)) { out[key] = f.absolutePath; used += f.name }
            }
        }
        local.listFiles()?.forEach { if (it.name !in used) it.delete() }
        android.util.Log.i("OdinMedia", "musiques trouvées : ${out.keys.joinToString()}")
        return out
    }

    private val packAliases: Map<String, String> = mapOf(
        "nes" to "nes", "famicom" to "nes", "snes" to "snes", "sfc" to "snes", "superfamicom" to "snes", "n64" to "n64", "nintendo64" to "n64",
        "gc" to "gc", "gamecube" to "gc", "ngc" to "gc", "wii" to "wii", "wiiu" to "wiiu", "switch" to "switch", "gb" to "gb", "gameboy" to "gb",
        "gbc" to "gbc", "gameboycolor" to "gbc", "gba" to "gba", "gameboyadvance" to "gba", "nds" to "nds", "ds" to "nds", "3ds" to "n3ds", "n3ds" to "n3ds",
        "psx" to "psx", "ps1" to "psx", "playstation" to "psx", "ps2" to "ps2", "playstation2" to "ps2", "psp" to "psp", "vita" to "psvita", "psvita" to "psvita",
        "megadrive" to "megadrive", "genesis" to "megadrive", "dreamcast" to "dreamcast", "saturn" to "saturn", "arcade" to "arcade", "fbneo" to "arcade", "mame" to "arcade",
        "pcengine" to "pcengine", "tg16" to "pcengine", "turbografx16" to "pcengine", "mastersystem" to "mastersystem", "sms" to "mastersystem", "gamegear" to "gamegear",
        "32x" to "sega32x", "sega32x" to "sega32x", "segacd" to "segacd", "megacd" to "segacd", "ps3" to "ps3", "playstation3" to "ps3",
        "xbox" to "xbox", "xbox360" to "xbox360",
    )

    /**
     * Télécharge, sur demande, un .zip d'icônes de consoles (GitHub uniquement) et en extrait les logos .svg/.png dont le nom correspond à une console,
     * vers OdinSetup/Assets/<console>.<ext>. Rien n'est embarqué dans l'APK ; les fichiers déjà présents ne sont pas écrasés.
     */
    fun downloadIconPack(url: String) {
        val u = url.trim()
        val host = runCatching { java.net.URI(u).host.orEmpty().lowercase() }.getOrDefault("")
        if (!u.startsWith("https://") || host !in setOf("github.com", "codeload.github.com")) {
            _ui.update { it.copy(iconPackMsg = "Adresse refusée : un lien https://github.com/… vers une archive .zip est attendu.") }; return
        }
        if (_ui.value.iconPackBusy) return
        _ui.update { it.copy(iconPackBusy = true, iconPackMsg = "Téléchargement…") }
        viewModelScope.launch {
            val tmpDir = File(getApplication<Application>().cacheDir, "iconpack").apply { deleteRecursively(); mkdirs() }
            try {
                val zip = File(tmpDir, "pack.zip")
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    client.newCall(okhttp3.Request.Builder().url(u).header("User-Agent", Http.USER_AGENT).build()).execute().use { r ->
                        require(r.isSuccessful) { "HTTP ${r.code}" }
                        require(r.request.url.host in setOf("github.com", "codeload.github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")) { "redirection refusée" }
                        val body = r.body ?: error("réponse vide")
                        require(body.contentLength() <= 150_000_000L) { "archive trop grosse (> 150 Mo)" }
                        zip.outputStream().use { o -> body.byteStream().copyTo(o) }
                    }
                }
                _ui.update { it.copy(iconPackMsg = "Extraction des logos…") }
                val chosen = linkedMapOf<String, Pair<String, ByteArray>>()   // console → (extension, octets)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    java.util.zip.ZipInputStream(zip.inputStream().buffered()).use { zin ->
                        var e = zin.nextEntry
                        while (e != null) {
                            val parts = e.name.lowercase().split('/')
                            val file = parts.last(); val ext = file.substringAfterLast('.', "")
                            if (!e.isDirectory && ext in setOf("svg", "png")) {
                                val base = file.substringBeforeLast('.')
                                val name = (if (base in setOf("logo", "system", "console", "icon") && parts.size >= 2) parts[parts.size - 2] else base).filter { it.isLetterOrDigit() }
                                val key = packAliases[name]
                                if (key != null) {
                                    val bos = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192); var total = 0
                                    while (total <= 5_000_000) { val n = zin.read(buf); if (n <= 0) break; bos.write(buf, 0, n); total += n }
                                    val bytes = bos.toByteArray()
                                    val old = chosen[key]
                                    if (bytes.size <= 5_000_000 && (old == null || (ext == "svg" && old.first == "png"))) chosen[key] = ext to bytes
                                }
                            }
                            e = zin.nextEntry
                        }
                    }
                }
                val dir = "${_ui.value.storageBase}/OdinSetup/Assets"
                shizuku.exec("mkdir -p ${app.odinsetup.booster.Cmd.quote(dir)}")
                var written = 0; var kept = 0
                for ((key, v) in chosen) {
                    val dest = "$dir/$key.${v.first}"
                    if (!app.odinsetup.booster.Cmd.validPath(dest)) continue
                    if (shizuku.exec("[ -e ${app.odinsetup.booster.Cmd.quote(dest)} ] && echo Y").output.contains("Y")) { kept++; continue }
                    val f = File(tmpDir, "$key.${v.first}").apply { writeBytes(v.second) }
                    if (shizuku.exec("cat > ${app.odinsetup.booster.Cmd.quote(dest)}", stdin = f).ok) written++
                }
                val assets = loadCustomAssets()
                _ui.update { it.copy(customAssets = assets, iconPackMsg = if (chosen.isEmpty()) "Aucun logo de console reconnu dans cette archive." else "$written logo(s) installé(s), $kept déjà présent(s) laissé(s) en place. Ouvre « Ma Bibliothèque » pour les voir.") }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _ui.update { it.copy(iconPackMsg = "Échec : ${e.message}") }
            } finally { tmpDir.deleteRecursively(); _ui.update { it.copy(iconPackBusy = false) } }
        }
    }

    /** Nombre de lectures de la bibliothèque en cours (dossier de jeux, puis jaquettes et reconnaissance) : tant qu'il y en a une, on n'en lance pas d'autre. */
    private var scans = 0
    private val scanning get() = scans > 0

    private var rescanJob: Job? = null

    /**
     * Relit la bibliothèque après un changement de fichiers (patch, homebrew, port) : tout de suite si rien n'est en cours, sinon dès la fin
     * de la lecture ou de la recherche de jaquettes en cours. Sans cela, une relecture demandée au mauvais moment serait perdue.
     */
    private fun rescanSoon() {
        rescanJob?.cancel()
        rescanJob = viewModelScope.launch {
            var waited = 0
            while ((scanning || _ui.value.libraryBusy || _ui.value.coversBusy) && waited++ < 240) delay(500)
            scanLibrary()
        }
    }

    fun scanLibrary() {
        if (scanning || _ui.value.libraryBusy || _ui.value.coversBusy) return
        scans++
        viewModelScope.launch {
            try {
                // Dernière bibliothèque connue : affichée tout de suite, avant même la lecture du dossier de jeux (et même si Shizuku n'est pas prêt).
                if (_ui.value.library.isEmpty()) restoreSnapshot()
                refreshShizuku()
                if (_ui.value.shizuku != ShizukuShell.State.READY) {
                    _ui.update { it.copy(libraryMsg = "Shizuku n'est pas prêt : la bibliothèque en a besoin pour lire ton dossier de jeux" + (if (it.library.isEmpty()) "." else " et pour lancer un jeu.")) }
                    return@launch
                }
                scanNow()
            } finally { scans-- }
        }
    }

    private var filesGrantTried = false

    /**
     * Lecture directe des fichiers : l'appli se donne, par Shizuku, l'accès « tous les fichiers » d'Android. Elle lit alors elle-même jeux, images et
     * musiques, vite et sans limite de taille. Réglage « Lecture directe des fichiers » coupé : rien n'est demandé et tout passe par Shizuku.
     */
    private suspend fun ensureFileAccess() {
        fun granted() = runCatching { android.os.Environment.isExternalStorageManager() }.getOrDefault(false)
        val wanted = prefs.directFiles
        fileAccess.allowDirect = wanted
        if (wanted && !granted() && !filesGrantTried) {
            filesGrantTried = true
            val pkg = getApplication<Application>().packageName
            runCatching { shizuku.exec("appops set --uid $pkg MANAGE_EXTERNAL_STORAGE allow 2>/dev/null; appops set $pkg MANAGE_EXTERNAL_STORAGE allow 2>/dev/null") }
        }
        _ui.update { it.copy(directFiles = wanted && granted(), directFilesWanted = wanted) }
    }

    /**
     * Ferme une appli dont on n'a plus besoin, comme si on la balayait des applis récentes : sa carte est retirée, puis elle est arrêtée.
     * À appeler quand elle n'est plus à l'écran depuis un instant (elle a eu le temps d'enregistrer ses réglages).
     */
    private suspend fun closeApp(pkg: String) {
        if (!app.odinsetup.booster.Cmd.validPackage(pkg) || pkg == getApplication<Application>().packageName) return
        shizuku.exec(
            "for t in $(am stack list 2>/dev/null | grep -E 'taskId=[0-9]+: $pkg/' | sed -E 's/.*taskId=([0-9]+).*/\\1/'); do am stack remove \$t >/dev/null 2>&1; done; am force-stop $pkg",
        )
    }

    /** Émulateur du dernier jeu lancé depuis la bibliothèque, et quand. */
    private var lastGamePkg: String? = null
    private var lastGameAt = 0L

    fun setImmersive(v: Boolean) { if (_ui.value.immersive != v) _ui.update { it.copy(immersive = v) } }

    /** Réglage « Fermer l'émulateur au retour dans la bibliothèque ». */
    fun setCloseOnReturn(v: Boolean) { prefs.closeOnReturn = v; _ui.update { it.copy(closeOnReturn = v) } }

    /** L'appli revient à l'écran : si le réglage le demande, l'émulateur du jeu qu'on vient de quitter est fermé (il n'occupe plus la mémoire). */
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
        val pkg = s.getOrNull(1)?.takeIf { app.odinsetup.booster.Cmd.validPackage(it) } ?: return
        val since = s.getOrNull(2)?.toLongOrNull() ?: return
        // L'appareil a redémarré entre-temps : l'heure de fin n'est connue que par le journal d'Android.
        val rebooted = android.os.SystemClock.elapsedRealtime() < (s.getOrNull(3)?.toLongOrNull() ?: 0L)
        viewModelScope.launch {
            val wall = (now - since) / 1000
            // L'appli vient peut-être de redémarrer : Shizuku met un instant à se reconnecter.
            var waited = 0
            while (_ui.value.shizuku != ShizukuShell.State.READY && waited++ < 12) { delay(300); refreshShizuku() }
            // Le temps réellement passé à l'écran, d'après Android ; sinon la durée entre le lancement et le retour dans l'appli.
            val real = if (_ui.value.shizuku == ShizukuShell.State.READY)
                runCatching { app.odinsetup.library.PlayClock.seconds(shizuku.exec(app.odinsetup.library.PlayClock.command(pkg)).output, pkg, since, now) }.getOrNull() else null
            val sec = real ?: if (rebooted) 0L else wall
            // Moins de 20 s : un essai, pas une partie. Plus de 8 h d'affilée : l'appareil est resté en veille sur le jeu.
            if (sec in 20..8 * 3600) recordPlay(path, sec)
        }
    }

    private fun setOpenGames(change: (Map<String, String>) -> Map<String, String>) {
        val now = change(_ui.value.openGames)
        prefs.openGames = now
        _ui.update { it.copy(openGames = now) }
    }

    private fun setProblem(path: String, why: String?) {
        val now = if (why == null) prefs.problems - path else prefs.problems + (path to why)
        prefs.problems = now
        _ui.update { it.copy(problems = now) }
    }

    private fun recordPlay(path: String, sec: Long) {
        val totals = prefs.playTotals + (path to ((prefs.playTotals[path] ?: 0L) + sec))
        val day = java.time.LocalDate.now().toString()
        val all = prefs.playDays + (day to ((prefs.playDays[day] ?: 0L) + sec))
        val days = all.filterKeys { it in all.keys.sorted().takeLast(60) }
        val counts = prefs.playCounts + (path to ((prefs.playCounts[path] ?: 0L) + 1L))
        val lastMap = prefs.playLast + (path to System.currentTimeMillis() / 1000L)
        val kept = days.keys
        val log = (prefs.playLog + ((day to path) to ((prefs.playLog[day to path] ?: 0L) + sec))).filterKeys { it.first in kept }
        prefs.playTotals = totals; prefs.playDays = days; prefs.playCounts = counts; prefs.playLast = lastMap; prefs.playLog = log
        _ui.update { it.copy(playTotals = totals, playDays = days, playCounts = counts, playLast = lastMap, playLog = log) }
    }

    fun openFiche(game: Game) { _ui.update { it.copy(fiche = game.path) }; if (game.path !in _ui.value.gameInfos) loadGameInfos() }
    fun closeFiche() = _ui.update { it.copy(fiche = null) }
    /** « Jouer » depuis la fiche : la fiche se ferme, l'insertion se joue, puis le jeu démarre. */
    fun playWithInsert(game: Game) = _ui.update { it.copy(fiche = null, insertPath = game.path) }
    fun endInsert() = _ui.update { it.copy(insertPath = null) }
    fun openConsole(system: String) = _ui.update { it.copy(openSystem = system) }
    /** Ouvre ou ferme la fenêtre « Fichiers compressés ». Une fois lue, le bandeau se retire jusqu'à ce que le nombre de fichiers change. */
    fun showArchives(open: Boolean) {
        if (open) prefs.archivesSeen = _ui.value.skippedArchives.values.sumOf { it.values.sum() }
        _ui.update { it.copy(archivesOpen = open, archivesSeen = prefs.archivesSeen) }
    }
    fun consoleOpened() = _ui.update { it.copy(openSystem = null) }
    /** Ferme un jeu resté ouvert en arrière-plan. */
    fun closeOpenGame(pkg: String) {
        if (!app.odinsetup.booster.Cmd.validPackage(pkg)) return
        viewModelScope.launch { runCatching { closeApp(pkg) }; setOpenGames { it - pkg } }
    }
    fun toggleFinished(game: Game) {
        val now = prefs.finished.let { if (game.path in it) it - game.path else it + game.path }
        prefs.finished = now
        _ui.update { it.copy(finished = now) }
    }
    fun createCollection(name: String) {
        val n = name.replace('\t', ' ').replace('\n', ' ').trim().take(40)
        if (n.isEmpty() || n in prefs.collections) return
        val now = prefs.collections + (n to emptyList())
        prefs.collections = now
        _ui.update { it.copy(collections = now) }
    }
    fun deleteCollection(name: String) {
        val now = prefs.collections - name
        prefs.collections = now
        _ui.update { it.copy(collections = now) }
    }
    fun toggleInCollection(name: String, game: Game) {
        val cur = prefs.collections[name] ?: return
        val now = prefs.collections + (name to (if (game.path in cur) cur - game.path else cur + game.path))
        prefs.collections = now
        _ui.update { it.copy(collections = now) }
    }
    /** Nom de l'émulateur qui lancera ce jeu (le premier installé), ou null. */
    fun emulatorFor(game: Game): String? {
        val pkg = launchCommands(game).firstOrNull()?.let { app.odinsetup.library.GameLauncher.packageOf(it) } ?: return null
        return emulatorName(pkg)
    }
    private fun emulatorName(pkg: String) = _ui.value.emulators.firstOrNull { pkg == it.id || pkg in it.packages }?.name?.substringBefore(" (") ?: pkg

    /** Commandes de lancement d'un jeu, l'émulateur choisi pour ce jeu (s'il y en a un et qu'il est installé) passant en premier. */
    /** Résultat d'un lancement : la commande retenue et sa réponse. [lent] : le jeu a été prêté par l'appli (dossier jamais choisi dans l'émulateur). */
    private class Started(val ok: Boolean, val command: String, val output: String, val lent: Boolean = false)

    /**
     * Lance un jeu avec la première commande acceptée. Si l'émulateur n'a pas le droit de lire le dossier du jeu, l'appli lui prête ce fichier ;
     * s'il a ce droit sur un dossier plus haut, le lien passe par celui-là. Dans le doute, rien ne change : la commande part telle quelle.
     */
    private suspend fun startGame(game: Game, cmds: List<String>): Started {
        var list = cmds
        val first = cmds.firstOrNull()
        val pkg = first?.let { app.odinsetup.library.GameLauncher.packageOf(it) }
        val saf = app.odinsetup.library.GameLauncher.safUri(game)
        if (first != null && pkg != null && saf != null && saf in first) {
            val uid = runCatching { getApplication<Application>().packageManager.getApplicationInfo(pkg, 0).uid }.getOrNull()
            val access = uid?.let { app.odinsetup.library.FolderGrants.access(shizuku.exec(app.odinsetup.library.FolderGrants.COMMAND).output, it, game) }
            // Ni droit connu, ni prêt possible : on tente quand même de faire accorder la lecture par le shell, puis la commande simple.
            if (access?.state != app.odinsetup.library.FolderGrants.State.GRANTED) list = cmds.flatMap { c ->
                val end = " -d '$saf'"
                if (c.endsWith(end)) listOf(c.removeSuffix(end) + " --grant-read-uri-permission" + end, c) else listOf(c)
            }
            when (access?.state) {
                app.odinsetup.library.FolderGrants.State.NONE -> if (_ui.value.directFiles && app.odinsetup.library.FolderGrants.lendable(game)) {
                    val spec = app.odinsetup.library.LaunchIntent.parse(first)
                    val sent = spec != null && runCatching { GameLender.launch(getApplication(), spec, saf, game.path) }.isSuccess
                    if (sent) return Started(true, first, "jeu prêté par l'appli : aucun dossier n'est choisi dans l'émulateur pour cette console", lent = true)
                }
                app.odinsetup.library.FolderGrants.State.GRANTED -> access.tree?.let { t -> app.odinsetup.library.GameLauncher.safUri(game, t)?.let { better -> list = cmds.map { it.replace(saf, better) } } }
                else -> {}
            }
        }
        var used = ""; var out = ""
        val ok = list.any { c -> used = c; out = shizuku.exec(c).output; !app.odinsetup.library.GameLauncher.failed(out) }
        return Started(ok, used, out)
    }

    private fun launchCommands(game: Game): List<String> {
        val all = app.odinsetup.library.GameLauncher.commands(game) { versionOf(listOf(it)) != null }
        val wanted = _ui.value.gameEmu[game.path] ?: return all
        return all.sortedByDescending { app.odinsetup.library.GameLauncher.packageOf(it) == wanted }
    }

    /** Émulateurs installés capables de lancer ce jeu : (paquet, nom). Plus d'un : la fiche propose de choisir. */
    fun emulatorsFor(game: Game): List<Pair<String, String>> =
        app.odinsetup.library.GameLauncher.commands(game) { versionOf(listOf(it)) != null }
            .mapNotNull { app.odinsetup.library.GameLauncher.packageOf(it) }.distinct().map { it to emulatorName(it) }

    /** Choisit l'émulateur de ce jeu-là seulement ([pkg] null : retour au choix de la console). */
    fun setGameEmulator(game: Game, pkg: String?) {
        val map = if (pkg == null) _ui.value.gameEmu - game.path else _ui.value.gameEmu + (game.path to pkg)
        saveMap("game_emu", map)
        _ui.update { it.copy(gameEmu = map) }
    }
    /** Revient à un jeu resté ouvert en arrière-plan, sans le relancer : son émulateur repasse devant, là où il en était. */
    fun backToGame(pkg: String) {
        if (!app.odinsetup.booster.Cmd.validPackage(pkg)) return
        val path = _ui.value.openGames[pkg]
        viewModelScope.launch {
            runCatching { shizuku.exec("monkey -p $pkg -c android.intent.category.LAUNCHER 1") }
            lastGamePkg = pkg; lastGameAt = System.currentTimeMillis()
            if (path != null) startSession(path, pkg, lastGameAt)
        }
    }
    /** Jeux encore ouverts : on ne garde que ceux dont l'émulateur tourne toujours. */
    private suspend fun refreshOpenGames() {
        // Sans Shizuku on ne peut rien vérifier : la liste est gardée telle quelle plutôt que vidée à tort.
        if (_ui.value.shizuku != ShizukuShell.State.READY) return
        val alive = _ui.value.openGames.filterKeys { runCatching { shizuku.exec("pidof $it").output.trim().isNotEmpty() }.getOrDefault(true) }
        setOpenGames { alive }
    }

    fun onAppResumed() {
        inFront.value = true
        resumedAt = System.currentTimeMillis()
        refreshShizuku()
        closeSession(resumedAt)
        // Après la fermeture éventuelle de l'émulateur (réglage « fermer en revenant »), on regarde quels jeux tournent encore.
        if (_ui.value.openGames.isNotEmpty()) viewModelScope.launch { delay(4500); runCatching { refreshOpenGames() } }
        val pkg = lastGamePkg ?: return
        if (!prefs.closeOnReturn || System.currentTimeMillis() - lastGameAt < 15_000L || _ui.value.shizuku != ShizukuShell.State.READY) return
        lastGamePkg = null
        viewModelScope.launch {
            delay(2500)
            // Reparti dans le jeu entre-temps : on ne touche à rien.
            if (shizuku.exec("dumpsys activity activities 2>/dev/null | grep -E 'topResumedActivity|mResumedActivity' | head -n 2").output.contains(pkg)) { lastGamePkg = pkg; return@launch }
            closeApp(pkg)
        }
    }

    /** Réglage « Lecture directe des fichiers ». Coupé, l'appli n'utilise plus cet accès ; l'autorisation Android elle-même se retire dans les paramètres du système. */
    fun setDirectFiles(v: Boolean) {
        prefs.directFiles = v
        fileAccess.allowDirect = v
        if (v) filesGrantTried = false
        _ui.update { it.copy(directFilesWanted = v, directFiles = v && runCatching { android.os.Environment.isExternalStorageManager() }.getOrDefault(false)) }
        if (v && _ui.value.shizuku == ShizukuShell.State.READY) viewModelScope.launch { runCatching { ensureFileAccess() } }
    }

    private val snapshotFile get() = File(getApplication<Application>().filesDir, "library_snapshot.json")

    /** Garde la bibliothèque telle qu'elle est affichée (jeux, jaquettes, logos, musiques) pour la remontrer instantanément au prochain démarrage. */
    private suspend fun saveSnapshot() {
        val s = _ui.value
        if (s.library.isEmpty() && s.aside.isEmpty()) return
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val json = kotlinx.serialization.json.buildJsonObject {
                    put("root", kotlinx.serialization.json.JsonPrimitive(s.romsRoot))
                    put("games", kotlinx.serialization.json.JsonArray((s.library + s.aside).map { g ->
                        kotlinx.serialization.json.JsonObject(mapOf("p" to kotlinx.serialization.json.JsonPrimitive(g.path), "s" to kotlinx.serialization.json.JsonPrimitive(g.system), "d" to kotlinx.serialization.json.JsonPrimitive(g.dir)))
                    }))
                    for ((name, map) in listOf("covers" to s.covers, "coverUrls" to s.coverUrls, "ports" to s.portPackages, "portIcons" to s.portIcons, "assets" to s.customAssets, "music" to s.musicFiles))
                        put(name, kotlinx.serialization.json.JsonObject(map.mapValues { kotlinx.serialization.json.JsonPrimitive(it.value) }))
                }
                // Écriture en deux temps : un arrêt de l'appli au mauvais moment ne laisse pas un fichier à moitié écrit.
                val tmp = File(snapshotFile.parentFile, snapshotFile.name + ".tmp")
                tmp.writeText(json.toString())
                if (!tmp.renameTo(snapshotFile)) { snapshotFile.delete(); tmp.renameTo(snapshotFile) }
            }
        }
    }

    private suspend fun restoreSnapshot() {
        val root = _ui.value.romsRoot
        class Snapshot(val games: List<Game>, val maps: Map<String, Map<String, String>>, val images: Map<String, String>, val videos: Map<String, String>, val photos: Map<String, String>)
        val snap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                if (!snapshotFile.exists()) return@runCatching null
                val o = kotlinx.serialization.json.Json.parseToJsonElement(snapshotFile.readText()) as kotlinx.serialization.json.JsonObject
                // Dossier de jeux changé depuis : la copie ne vaut plus rien.
                if ((o["root"] as? kotlinx.serialization.json.JsonPrimitive)?.content != root) return@runCatching null
                fun str(e: kotlinx.serialization.json.JsonElement?) = (e as kotlinx.serialization.json.JsonPrimitive).content
                val games = (o["games"] as kotlinx.serialization.json.JsonArray).map { val g = it as kotlinx.serialization.json.JsonObject; Game(str(g["p"]), str(g["s"]), str(g["d"])) }
                if (games.isEmpty()) return@runCatching null
                val maps = listOf("covers", "coverUrls", "ports", "portIcons", "assets", "music").associateWith { k ->
                    val m = (o[k] as? kotlinx.serialization.json.JsonObject)?.mapValues { str(it.value) }.orEmpty()
                    // Fichiers de l'appareil (icônes, logos, musiques) : seuls ceux qui existent encore sont repris.
                    if (k == "portIcons" || k == "assets" || k == "music") m.filterValues { f -> File(f).exists() } else m
                }
                Snapshot(games, maps, supportDl.saved(games), supportDl.savedVideos(games), supportDl.consolePhotos())
            }.getOrNull()
        } ?: return
        // Entre-temps une vraie lecture a pu aboutir : elle a priorité.
        if (_ui.value.library.isNotEmpty() || _ui.value.romsRoot != root) return
        val (shown, hidden) = splitAside(snap.games)
        val views = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { scanConsoleViews() }
        _ui.update {
            it.copy(
                library = shown, aside = hidden, consoleViews = views, covers = snap.maps.getValue("covers"), coverUrls = snap.maps.getValue("coverUrls"),
                portPackages = snap.maps.getValue("ports"), portIcons = snap.maps.getValue("portIcons"),
                customAssets = it.customAssets.ifEmpty { snap.maps.getValue("assets") }, musicFiles = it.musicFiles.ifEmpty { snap.maps.getValue("music") },
                supportImages = it.supportImages + snap.images, videos = snap.videos, consolePhotos = snap.photos, consoleLogos = loadLogos(),
            )
        }
    }

    /** Lit le dossier de jeux, puis tout ce qui s'affiche avec (applis natives, logos, musiques, images déjà téléchargées, jaquettes). */
    private suspend fun scanNow() {
        _ui.update { it.copy(libraryBusy = true, libraryMsg = null) }
        supportIndex = null; supportMissing.clear(); supportChecked.clear()
        var games: List<Game> = emptyList()
        try {
            ensureFileAccess()
            val scanner = app.odinsetup.library.LibraryScanner(shizuku, _ui.value.romsRoot)
            games = scanner.scan()
            var skipped = scanner.skipped
            var unread = scanner.unread
            if (games.isEmpty() && _ui.value.romsRootOverride == null) {
                // Le dossier par défaut est vide : on essaie les emplacements habituels et on garde celui qui contient des jeux.
                val base = _ui.value.storageBase
                val best = listOf("$base/Roms", "$base/ROMs", "$base/roms", "$base/Games/Roms", "$base/Gaming/ROMs")
                    .distinct().filter { it != _ui.value.romsRoot }
                    .map { root -> val sc = app.odinsetup.library.LibraryScanner(shizuku, root); Triple(root, sc.scan(), sc) }
                    .maxByOrNull { it.second.size }
                if (best != null && best.second.isNotEmpty()) {
                    games = best.second
                    skipped = best.third.skipped
                    unread = best.third.unread
                    prefs.romsRootOverride = best.first
                    _ui.update { it.copy(romsRootOverride = best.first) }
                }
            }
            if (games.isEmpty() && _ui.value.library.any { it.system != app.odinsetup.autosetup.RomSystems.PORTS }) {
                // Plus aucun jeu alors qu'on en connaissait : si le dossier lui-même a disparu (carte SD retirée ou pas encore montée), on garde la dernière liste.
                val root = _ui.value.romsRoot
                val there = runCatching { shizuku.exec("[ -d ${app.odinsetup.booster.Cmd.quote(root)} ] && echo present").output.contains("present") }.getOrDefault(true)
                if (!there) {
                    _ui.update { it.copy(libraryMsg = "Dossier de jeux introuvable ($root) : carte SD retirée ? La dernière liste connue reste affichée.") }
                    return
                }
            }
            if (games.isNotEmpty()) prefs.startOnLibrary = true
            val (ports, portPkgs) = portGames()
            games = games + ports
            val shown = games
            val paths = shown.map { it.path }.toSet()
            // Icônes des applis natives, et images déjà sur l'appareil (supports, vidéos, photos de consoles) : affichées tout de suite, même hors ligne.
            val icons = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { portPkgs.mapNotNull { (path, pkg) -> appIconFile(pkg)?.let { path to it } }.toMap() }
            val (savedImages, savedVideos, photos) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                Triple(
                    runCatching { supportDl.purgeInvalid(); supportDl.saved(shown) }.getOrDefault(emptyMap()),
                    runCatching { supportDl.savedVideos(shown) }.getOrDefault(emptyMap()),
                    runCatching { supportDl.consolePhotos() }.getOrDefault(emptyMap()),
                )
            }
            // Plus rien à extraire : la prochaine archive trouvée sera annoncée, même si leur nombre retombe sur l'ancien.
            if (skipped.isEmpty() && prefs.archivesSeen != 0) prefs.archivesSeen = 0
            val seenArchives = prefs.archivesSeen
            val (visible, hidden) = splitAside(shown)
            val inTrash = trashBin.stored()
            _ui.update {
                it.copy(
                    library = visible, aside = hidden, unread = unread, trash = inTrash, libraryScanned = true, portPackages = portPkgs, portIcons = icons, skippedArchives = skipped, archivesSeen = seenArchives,
                    supportImages = it.supportImages.filterKeys { k -> k in paths } + savedImages, videos = savedVideos, consolePhotos = photos, consoleLogos = loadLogos(),
                    coverUrls = it.coverUrls + icons, canUndoRename = renamer.canUndo(), canRestoreRoms = quarantine.canUndo(),
                    libraryMsg = if (shown.isEmpty()) "Aucun jeu trouvé dans ${it.romsRoot}." else null,
                    // Les jeux sont affichés : on peut déjà les lancer pendant que logos, musiques et jaquettes arrivent.
                    libraryBusy = false,
                )
            }
            val assets = runCatching { loadCustomAssets() }.getOrDefault(emptyMap())
            val views = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { scanConsoleViews() }
            _ui.update { it.copy(customAssets = assets, consoleViews = views) }
            if (prefs.musicOn) { val music = runCatching { loadMusic() }.getOrDefault(emptyMap()); _ui.update { it.copy(musicFiles = music) } }
            saveSnapshot()
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            _ui.update { it.copy(libraryMsg = "Erreur : ${e.message}") }
        } finally { _ui.update { it.copy(libraryBusy = false) } }
        // Jaquettes et reconnaissance par le contenu : en tâche de fond, les jeux sont déjà affichés et jouables.
        if (games.isNotEmpty()) {
            try { loadCovers(games); saveSnapshot() } catch (e: CancellationException) { throw e } catch (e: Exception) { _ui.update { it.copy(libraryMsg = "Erreur : ${e.message}") } }
        }
    }

    private val coverRepo by lazy { CoverRepository(http, File(getApplication<Application>().filesDir, "covers")) }
    private val identifier by lazy { ContentIdentifier(shizuku, http, File(getApplication<Application>().filesDir, "covers"), fileAccess) }
    private val peanutsRepo by lazy { PeanutsCompatRepository(http, File(getApplication<Application>().filesDir, "covers")) }
    private val steamGrid by lazy { SteamGridCovers(http, { prefs.steamGridKey }, File(getApplication<Application>().filesDir, "covers/steamgriddb.tsv")) }
    private val renamer by lazy { RomRenamer(shizuku, File(getApplication<Application>().filesDir, "last_rename.log")) }

    /** Prépare le renommage des jeux d'après leur jaquette ; rien n'est fait avant confirmation. */
    private val quarantine by lazy { RomQuarantine(shizuku, File(getApplication<Application>().filesDir, "last_quarantine.log")) }
    private fun brokenGames(): List<app.odinsetup.library.Game> {
        val s = _ui.value
        return allGames().filter { s.romChecks[it.path] is app.odinsetup.library.RomCheck.Broken }
    }

    // ---- Supprimer, mettre de côté, signaler (depuis la liste ou la fiche d'un jeu) ----

    private val trashBin by lazy { RomQuarantine(shizuku, File(getApplication<Application>().filesDir, "trash.log"), RomQuarantine.TRASH) }

    /** Tous les jeux de l'appareil, ceux mis de côté compris. */
    private fun allGames(): List<Game> = _ui.value.let { it.library + it.aside }
    private fun splitAside(all: List<Game>): Pair<List<Game>, List<Game>> { val away = prefs.aside; return all.partition { it.path !in away } }

    /** Range des jeux hors de la vue (ou les remet). Un jeu mis de côté quitte aussi les favoris ; son fichier et son temps de jeu ne bougent pas. */
    fun setAside(games: List<Game>, away: Boolean) {
        val paths = games.map { it.path }.toSet()
        if (paths.isEmpty()) return
        prefs.aside = if (away) prefs.aside + paths else prefs.aside - paths
        if (away) prefs.favorites = prefs.favorites - paths
        val (visible, hidden) = splitAside(allGames().sortedWith(compareBy({ it.system == RomSystems.PORTS }, { it.system }, { it.title.lowercase() }, { it.disc ?: 0 })))
        _ui.update { it.copy(library = visible, aside = hidden, favorites = prefs.favorites, libraryMsg = null) }
        viewModelScope.launch { saveSnapshot() }
    }

    /** Met des jeux en favori, ou les en retire. */
    fun setFavorites(games: List<Game>, on: Boolean) {
        val paths = games.map { it.path }.toSet()
        prefs.favorites = if (on) prefs.favorites + paths else prefs.favorites - paths
        _ui.update { it.copy(favorites = prefs.favorites) }
    }

    /** « Ce jeu bugge » : noté par l'utilisateur, affiché dans « À vérifier ». */
    fun toggleProblem(game: Game) = setProblem(game.path, if (_ui.value.problems[game.path] == null) "signale" else null)

    fun askDelete(games: List<Game>) {
        // Les applis de « Ports & Natif » ne sont pas des fichiers : elles se désinstallent depuis « Mes applis ».
        val files = games.filter { it.system != RomSystems.PORTS }
        if (files.isEmpty()) { _ui.update { it.copy(libraryMsg = "Une appli de « Ports & Natif » se désinstalle dans Découvrir › Mes applis.") }; return }
        if (_ui.value.libraryBusy || !requireReady()) return
        val busy = _ui.value.openGames.values.any { p -> files.any { it.path == p } }
        _ui.update { it.copy(deleteAsk = DeleteAsk(files, open = busy)) }
        viewModelScope.launch {
            val tool = app.odinsetup.library.GameFiles(shizuku)
            val parts = runCatching { tool.of(files).values }.getOrDefault(emptyList())
            val size = runCatching { tool.size(parts) }.getOrNull()
            _ui.update { u -> u.deleteAsk?.takeIf { it.games == files }?.let { a -> u.copy(deleteAsk = a.copy(size = size, files = parts.sumOf { it.all.size })) } ?: u }
        }
    }
    fun cancelDelete() = _ui.update { it.copy(deleteAsk = null) }

    /** [forGood] faux : dans la corbeille, d'où tout peut revenir. Vrai : effacé, la place est libérée tout de suite. */
    fun confirmDelete(forGood: Boolean) {
        val games = _ui.value.deleteAsk?.games ?: return
        if (_ui.value.libraryBusy || !requireReady()) return
        _ui.update { it.copy(deleteAsk = null, libraryBusy = true) }
        viewModelScope.launch {
            val done = runCatching { if (forGood) quarantine.delete(games) else trashBin.isolate(games, _ui.value.romsRoot) }.getOrDefault(emptyList())
            val paths = done.map { it.path }.toSet()
            if (forGood) forget(paths)
            val left = games.size - done.size
            _ui.update {
                it.copy(
                    libraryBusy = false, library = it.library.filter { g -> g.path !in paths }, aside = it.aside.filter { g -> g.path !in paths }, trash = trashBin.stored(), trashSize = null,
                    libraryMsg = (if (forGood) "${done.size} jeu(x) supprimé(s)." else "${done.size} jeu(x) dans la corbeille : outils de la liste › Corbeille pour les remettre ou libérer la place.") +
                        if (left > 0) " $left n'ont pas pu l'être (fichier protégé ou déjà parti)." else "",
                )
            }
            rescanKeepingMessage()
        }
    }

    fun showTrash(open: Boolean) {
        _ui.update { it.copy(trashOpen = open, trash = trashBin.stored()) }
        if (open && _ui.value.trash.isNotEmpty()) viewModelScope.launch { val size = runCatching { trashBin.size() }.getOrNull(); _ui.update { it.copy(trashSize = size) } }
    }

    /** Remet des jeux de la corbeille à leur place ([only] null : tous). */
    fun restoreTrash(only: Set<String>? = null) {
        if (_ui.value.libraryBusy || !requireReady()) return
        _ui.update { it.copy(libraryBusy = true) }
        viewModelScope.launch {
            val n = runCatching { trashBin.restore(only) }.getOrDefault(0)
            _ui.update { it.copy(libraryBusy = false, trash = trashBin.stored(), trashSize = null, trashOpen = trashBin.canUndo(), libraryMsg = "$n jeu(x) remis à leur place.") }
            rescanKeepingMessage()
        }
    }

    fun emptyTrash() {
        if (_ui.value.libraryBusy || !requireReady()) return
        _ui.update { it.copy(libraryBusy = true) }
        viewModelScope.launch {
            val gone = runCatching { trashBin.empty(_ui.value.romsRoot) }.getOrDefault(emptyList())
            forget(gone)
            _ui.update { it.copy(libraryBusy = false, trash = trashBin.stored(), trashSize = null, trashOpen = trashBin.canUndo(), libraryMsg = "Corbeille vidée : ${gone.size} jeu(x) effacé(s).") }
        }
    }

    /** Un jeu effacé pour de bon sort des listes de l'utilisateur. Son temps de jeu reste compté : il fait partie de l'historique. */
    private fun forget(paths: Collection<String>) {
        val gone = paths.toSet()
        if (gone.isEmpty()) return
        prefs.favorites = prefs.favorites - gone; prefs.recents = prefs.recents.filter { it !in gone }; prefs.finished = prefs.finished - gone
        prefs.aside = prefs.aside - gone; prefs.problems = prefs.problems - gone
        prefs.collections = prefs.collections.mapValues { e -> e.value.filter { it !in gone } }
        val hb = _ui.value.hbInstalled.filterValues { it !in gone }; val pt = _ui.value.patched - gone; val emu = _ui.value.gameEmu - gone
        if (hb.size != _ui.value.hbInstalled.size) saveMap("homebrew", hb)
        if (pt.size != _ui.value.patched.size) saveMap("patched", pt)
        if (emu.size != _ui.value.gameEmu.size) saveMap("game_emu", emu)
        _ui.update {
            it.copy(favorites = prefs.favorites, recents = prefs.recents, finished = prefs.finished, collections = prefs.collections, problems = prefs.problems, hbInstalled = hb, patched = pt, gameEmu = emu)
        }
    }

    /** Range un fichier trouvé dans le dossier d'une autre console à sa vraie place (rien n'est écrasé). */
    fun moveUnread(f: app.odinsetup.library.UnreadFile) {
        val target = f.target ?: return
        val dest = "${romDir(target)}/${f.fileName}"
        val q = app.odinsetup.booster.Cmd::quote
        if (_ui.value.libraryBusy || !requireReady() || !app.odinsetup.booster.Cmd.validPath(dest) || !app.odinsetup.booster.Cmd.validPath(f.path)) return
        _ui.update { it.copy(libraryBusy = true) }
        viewModelScope.launch {
            val ok = runCatching { shizuku.exec("mkdir -p ${q(dest.substringBeforeLast('/'))} && ([ -e ${q(dest)} ] || mv -n ${q(f.path)} ${q(dest)}); [ -e ${q(f.path)} ] || echo OK").output.contains("OK") }.getOrDefault(false)
            _ui.update { it.copy(libraryBusy = false, libraryMsg = if (ok) "« ${f.fileName} » est rangé dans ${RomSystems.label(target)}." else "« ${f.fileName} » n'a pas pu être déplacé (un fichier du même nom existe déjà ?).") }
            rescanKeepingMessage()
        }
    }

    /** Un fichier illisible part à la corbeille, comme un jeu. */
    fun deleteUnread(f: app.odinsetup.library.UnreadFile) {
        val dir = f.path.removePrefix(_ui.value.romsRoot.trimEnd('/') + "/").substringBefore('/')
        askDelete(listOf(Game(f.path, f.system, "${_ui.value.romsRoot.trimEnd('/')}/$dir")))
    }
    fun clearLibraryMsg() = _ui.update { it.copy(libraryMsg = null) }
    fun askDeleteBroken(ask: Boolean) { _ui.update { it.copy(romDeleteConfirm = ask) } }
    fun isolateBroken() {
        if (_ui.value.libraryBusy || !requireReady()) return
        val games = brokenGames(); if (games.isEmpty()) return
        _ui.update { it.copy(libraryBusy = true, romReportOpen = false) }
        viewModelScope.launch {
            val n = runCatching { quarantine.isolate(games, _ui.value.romsRoot).size }.getOrDefault(0)
            _ui.update { it.copy(libraryBusy = false, canRestoreRoms = quarantine.canUndo(), libraryMsg = "$n ROM(s) abîmée(s) isolée(s) dans « ${RomQuarantine.FOLDER} » (dans ton dossier de jeux). « Remettre les ROMs isolées » les replace.") }
            rescanKeepingMessage()
        }
    }
    fun deleteBroken() {
        if (_ui.value.libraryBusy || !requireReady()) return
        val games = brokenGames(); if (games.isEmpty()) return
        _ui.update { it.copy(libraryBusy = true, romReportOpen = false, romDeleteConfirm = false) }
        viewModelScope.launch {
            val gone = runCatching { quarantine.delete(games) }.getOrDefault(emptyList())
            val n = gone.size
            forget(gone.map { it.path })
            _ui.update { it.copy(libraryBusy = false, libraryMsg = "$n ROM(s) abîmée(s) supprimée(s).") }
            rescanKeepingMessage()
        }
    }
    fun restoreIsolated() {
        if (_ui.value.libraryBusy || !requireReady()) return
        _ui.update { it.copy(libraryBusy = true) }
        viewModelScope.launch {
            val n = runCatching { quarantine.restore() }.getOrDefault(0)
            _ui.update { it.copy(libraryBusy = false, canRestoreRoms = false, libraryMsg = "$n ROM(s) remise(s) à leur place.") }
            rescanKeepingMessage()
        }
    }
    fun openRomReport(open: Boolean) { _ui.update { it.copy(romReportOpen = open) } }

    fun planRename() {
        if (_ui.value.libraryBusy || !requireReady()) return
        _ui.update { it.copy(libraryBusy = true, libraryMsg = null) }
        viewModelScope.launch {
            try {
                val s = _ui.value
                val siblings = renamer.siblings(s.library)
                val plan = app.odinsetup.library.RomRenamer.plan(s.library, s.covers, siblings, siblings.toSet(), renamer.sheets(siblings))
                _ui.update {
                    if (plan.games.isEmpty()) it.copy(libraryMsg = "Rien à renommer : les noms correspondent déjà aux jaquettes trouvées" +
                        (if (plan.skippedDiscs > 0) " (${plan.skippedDiscs} jeu(x) sur disque laissés tels quels : feuille illisible)." else "."))
                    else it.copy(renamePlan = plan)
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _ui.update { it.copy(libraryMsg = "Erreur : ${e.message}") }
            } finally { _ui.update { it.copy(libraryBusy = false) } }
        }
    }
    fun cancelRename() = _ui.update { it.copy(renamePlan = null) }
    fun confirmRename() {
        val plan = _ui.value.renamePlan ?: return
        _ui.update { it.copy(renamePlan = null, libraryBusy = true) }
        viewModelScope.launch {
            val n = runCatching { renamer.apply(plan, File(getApplication<Application>().cacheDir, "rename")) }.getOrDefault(0)
            _ui.update { it.copy(libraryBusy = false, libraryMsg = "$n jeu(x) renommé(s), ${plan.companions.size} sauvegarde(s) suivie(s). « Annuler le renommage » remet les anciens noms.") }
            rescanKeepingMessage(plan.games)
        }
    }
    fun undoRename() {
        if (_ui.value.libraryBusy || !requireReady()) return
        _ui.update { it.copy(libraryBusy = true) }
        viewModelScope.launch {
            // Les noms qu'on va remettre : images, favoris et récents feront le chemin inverse.
            val back = runCatching { renamer.lastMoves().map { app.odinsetup.library.Rename(it.to, it.from) } }.getOrDefault(emptyList())
            val n = runCatching { renamer.undo() }.getOrDefault(0)
            _ui.update { it.copy(libraryBusy = false, libraryMsg = "$n fichier(s) remis à leur ancien nom.") }
            rescanKeepingMessage(back)
        }
    }

    /**
     * Relit le dossier de jeux après une opération sur les fichiers (renommage, isolement) en gardant le message affiché.
     * [moves] : renommages demandés ; pour ceux qui ont réellement eu lieu, images téléchargées, vidéos, favoris et récents suivent le nouveau nom.
     */
    private suspend fun rescanKeepingMessage(moves: List<app.odinsetup.library.Rename> = emptyList()) {
        scans++
        try {
            val msg = _ui.value.libraryMsg
            val scanner = app.odinsetup.library.LibraryScanner(shizuku, _ui.value.romsRoot)
            val games = runCatching { scanner.scan() }.getOrNull() ?: return
            val paths = games.map { it.path }.toSet()
            val done = moves.filter { it.to in paths && it.from !in paths }
            if (done.isNotEmpty()) runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { supportDl.follow(done.associate { it.from to it.to }) }; followRenames(done) }
            val (ports, portPkgs) = runCatching { portGames() }.getOrDefault(emptyList<Game>() to emptyMap())
            val all = games + ports
            // Supports déjà téléchargés : affichés tout de suite, même hors ligne et sans attendre le reste.
            val (images, vids, photos) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                Triple(
                    runCatching { supportDl.purgeInvalid(); supportDl.saved(all) }.getOrDefault(emptyMap()),
                    runCatching { supportDl.savedVideos(all) }.getOrDefault(emptyMap()),
                    runCatching { supportDl.consolePhotos() }.getOrDefault(emptyMap()),
                )
            }
            val shown = all.map { it.path }.toSet()
            val (visible, hidden) = splitAside(all)
            _ui.update {
                it.copy(
                    library = visible, aside = hidden, unread = scanner.unread, skippedArchives = scanner.skipped, trash = trashBin.stored(), portPackages = portPkgs, canUndoRename = renamer.canUndo(), libraryMsg = msg,
                    supportImages = it.supportImages.filterKeys { k -> k in shown } + images, videos = vids, consolePhotos = photos, consoleLogos = loadLogos(),
                )
            }
            loadCovers(all)
            saveSnapshot()
        } finally { scans-- }
    }

    private suspend fun loadCovers(games: List<app.odinsetup.library.Game>) {
        _ui.update { it.copy(coversBusy = true) }
        try {
            val byName = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { coverRepo.match(games) }
            _ui.update { it.copy(covers = byName) }
            // Reconnaissance par le contenu du fichier : plus fiable que le nom, elle prend le dessus quand les deux diffèrent.
            val byContent = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    // Chaque reconnaissance est indépendante : si l'une échoue, l'autre sert quand même.
                    val ids = try {
                        identifier.identify(games, nameGuess = { byName[it.path] }) { d, t -> _ui.update { it.copy(identifyPercent = if (t == 0 || d >= t) null else d * 100 / t) } }
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyMap() }
                    // Jeux sur disque : numéro de série lu dans le fichier, puis nom officiel (listes Redump). Le nom du fichier ne compte pas.
                    val discs = try {
                        discIdentifier.identify(games) { d, t -> _ui.update { it.copy(identifyPercent = if (t == 0 || d >= t) null else d * 100 / t) } }
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                    discChecks = discs?.checks.orEmpty()
                    discSerials = discs?.serials.orEmpty()
                    coverRepo.resolve(games, ids + discs?.names.orEmpty())
                }
            }.getOrDefault(emptyMap())
            // Consoles sans liste officielle (Switch, 3DS, Wii U, PS3, Xbox) : quelques octets disent si le fichier est bien ce qu'il annonce.
            val quick = runCatching { app.odinsetup.library.FormatProbe.identify(games, fileAccess) }.getOrDefault(emptyMap())
            _ui.update { it.copy(identifyPercent = null, romChecks = identifier.checks + discChecks + quick) }
            val covers = byName + byContent
            _ui.update { it.copy(covers = covers, contentMatched = byContent.size) }
            // Jeux Switch : compatibilité avec la liste officielle de Peanuts Native (copie gardée si pas de réseau).
            runCatching {
                val list = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { peanutsRepo.load() }
                _ui.update { it.copy(peanutsBadges = PeanutsCompat.badges(games, list), peanutsListSize = list.size) }
            }
            // SteamGridDB en complément, seulement pour les jeux restés sans jaquette (Switch, noms inconnus de libretro).
            val missing = games.filter { it.path !in covers && it.system != RomSystems.PORTS }
            val urls = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { steamGrid.match(missing) }
            // Jeux de « Ports & Natif » : l'icône de l'appli sert de jaquette.
            // Jaquette de secours choisie par l'utilisateur (OdinSetup/Assets/jaquette_defaut.png) pour les jeux restés sans jaquette.
            val def = File("${_ui.value.storageBase}/OdinSetup/Assets/jaquette_defaut.png").takeIf { f -> runCatching { f.isFile && f.canRead() }.getOrDefault(false) }?.path
            val fallback = if (def == null) emptyMap() else games.filter { g -> g.path !in covers && g.path !in urls && g.system != RomSystems.PORTS }.associate { g -> g.path to def }
            _ui.update { it.copy(coverUrls = fallback + urls + it.portIcons) }
        } finally { _ui.update { it.copy(coversBusy = false) } }
    }

    /** Dernière jaquette qui n'a pas pu s'afficher : gardée pour le diagnostic (sans nom de jeu). */
    @Volatile private var coverErrors = 0
    @Volatile private var lastCoverError = ""
    // --- Images de supports scannées (disques, cartouches) : fournies par l'utilisateur (Skraper, ES-DE), lues hors ligne ---
    private var supportIndex: Map<String, List<String>>? = null
    private val supportLock = kotlinx.coroutines.sync.Mutex()
    private val supportMissing = HashSet<String>()
    /** Jeux déjà cherchés parmi les images téléchargées depuis la dernière lecture de la bibliothèque. */
    private val supportChecked = HashSet<String>()
    private val fileAccess by lazy { FileAccess(shizuku) }
    private val discIdentifier by lazy { DiscIdentifier(fileAccess, http, File(getApplication<Application>().filesDir, "covers")) }
    /** Résultats de la lecture des disques au dernier passage : verdicts et numéros de série (chemin du jeu → valeur). */
    @Volatile private var discChecks: Map<String, app.odinsetup.library.RomCheck> = emptyMap()
    @Volatile private var discSerials: Map<String, String> = emptyMap()

    fun setDlSupports(v: Boolean) { prefs.dlSupports = v; _ui.update { it.copy(dlSupports = v) } }
    fun setDlConsoles(v: Boolean) { prefs.dlConsoles = v; _ui.update { it.copy(dlConsoles = v) } }
    fun finishWelcome() { prefs.libraryWelcomed = true; _ui.update { it.copy(libraryWelcomed = true) } }
    fun setDlVideos(v: Boolean) { prefs.dlVideos = v; _ui.update { it.copy(dlVideos = v) } }
    fun setDlInfos(v: Boolean) { prefs.dlInfos = v; _ui.update { it.copy(dlInfos = v) } }
    fun setDlTitles(v: Boolean) { prefs.dlTitles = v; _ui.update { it.copy(dlTitles = v) } }
    /** Écran-titre du jeu, s'il a été téléchargé : c'est lui que l'écran de la console affiche pendant l'insertion. */
    fun titleShot(game: Game): String? = runCatching { supportDl.titleFile(game)?.absolutePath }.getOrNull()
    /** Relit les fiches des jeux gardées sur l'appareil (quelques lignes de texte par jeu). */
    fun loadGameInfos() {
        viewModelScope.launch {
            val games = _ui.value.library
            val map = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { supportDl.infos(games) }.getOrDefault(emptyMap()) }
            _ui.update { it.copy(gameInfos = map) }
        }
    }
    fun setPreviewMode(v: String) { prefs.previewMode = v; _ui.update { it.copy(previewMode = v) } }
    fun setMusicOn(v: Boolean) {
        prefs.musicOn = v; _ui.update { it.copy(musicOn = v) }
        if (v && _ui.value.musicFiles.isEmpty() && _ui.value.shizuku == ShizukuShell.State.READY) viewModelScope.launch { val music = runCatching { loadMusic() }.getOrDefault(emptyMap()); _ui.update { it.copy(musicFiles = music) } }
    }

    /** Ajoute le jeu aux favoris, ou l'en retire. */
    fun toggleFavorite(game: Game) {
        val now = prefs.favorites.let { if (game.path in it) it - game.path else it + game.path }
        prefs.favorites = now
        _ui.update { it.copy(favorites = now) }
    }

    private fun noteRecent(game: Game) {
        val now = (listOf(game.path) + prefs.recents.filter { it != game.path }).take(24)
        prefs.recents = now
        _ui.update { it.copy(recents = now) }
    }

    /** Après un renommage : favoris et récents suivent le nouveau nom du fichier. */
    private fun followRenames(moves: List<app.odinsetup.library.Rename>) {
        val map = moves.associate { it.from to it.to }
        if (map.isEmpty()) return
        val fav = prefs.favorites.map { map[it] ?: it }.toSet()
        val rec = prefs.recents.map { map[it] ?: it }
        val totals = prefs.playTotals.mapKeys { map[it.key] ?: it.key }
        val counts = prefs.playCounts.mapKeys { map[it.key] ?: it.key }
        val lastMap = prefs.playLast.mapKeys { map[it.key] ?: it.key }
        val fin = prefs.finished.map { map[it] ?: it }.toSet()
        val cols = prefs.collections.mapValues { e -> e.value.map { map[it] ?: it } }
        prefs.aside = prefs.aside.map { map[it] ?: it }.toSet()
        prefs.problems = prefs.problems.mapKeys { map[it.key] ?: it.key }
        prefs.playLog = prefs.playLog.mapKeys { (k, _) -> k.first to (map[k.second] ?: k.second) }
        _ui.update { it.copy(problems = prefs.problems, playLog = prefs.playLog) }
        prefs.playTotals = totals; prefs.playCounts = counts; prefs.playLast = lastMap; prefs.finished = fin; prefs.collections = cols
        _ui.update { it.copy(playTotals = totals, playCounts = counts, playLast = lastMap, finished = fin, collections = cols, gameInfos = it.gameInfos.mapKeys { e -> map[e.key] ?: e.key }) }
        prefs.favorites = fav; prefs.recents = rec
        _ui.update { it.copy(favorites = fav, recents = rec) }
    }
    private fun imagesDir() = File(getApplication<Application>().filesDir, "supports_ss")
    fun refreshImagesCache() {
        _ui.update { it.copy(libraryWelcomed = prefs.libraryWelcomed, dlSupports = prefs.dlSupports, dlConsoles = prefs.dlConsoles, dlVideos = prefs.dlVideos, dlInfos = prefs.dlInfos, dlTitles = prefs.dlTitles) }
        // Le dossier peut contenir des milliers de fichiers : la place utilisée est comptée hors du fil de l'écran.
        viewModelScope.launch {
            val ko = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { (imagesDir().listFiles()?.sumOf { it.length() } ?: 0L) / 1024 }
            _ui.update { it.copy(imagesCacheKo = ko) }
        }
    }
    /** Efface les supports et photos téléchargés puis les retélécharge tous. Les vidéos, plus lourdes, sont gardées. */
    fun redownloadAllImages() {
        if (_ui.value.ssBusy) return
        _ui.update { it.copy(ssBusy = true, ssMsg = "Suppression des images…") }
        viewModelScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { supportDl.clear(videos = false) } }
            supportMissing.clear(); supportChecked.clear()
            _ui.update { it.copy(supportImages = emptyMap(), consolePhotos = emptyMap(), consoleLogos = loadLogos(), ssBusy = false) }
            refreshImagesCache()
            downloadSupports()
        }
    }
    /** Efface les vidéos d'aperçu téléchargées (pour récupérer de la place). */
    fun deleteVideos() {
        if (_ui.value.ssBusy) return
        _ui.update { it.copy(videos = emptyMap()) }
        viewModelScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { imagesDir().listFiles()?.forEach { if (it.name.startsWith("v_") || it.name == "missing_video.txt") it.delete() } }
            }
            refreshImagesCache()
        }
    }

    val ssDevId get() = prefs.ssDevId
    val ssDevPass get() = prefs.ssDevPass
    val ssUser get() = prefs.ssUser
    val ssPass get() = prefs.ssPass
    fun setSsDevId(v: String) { prefs.ssDevId = v }
    fun setSsDevPass(v: String) { prefs.ssDevPass = v }
    fun setSsUser(v: String) { prefs.ssUser = v }
    fun setSsPass(v: String) { prefs.ssPass = v }
    private val supportDl by lazy { SupportDownloader(http, File(getApplication<Application>().filesDir, "supports_ss")) }

    private var ssJob: kotlinx.coroutines.Job? = null

    /** Arrête le téléchargement ScreenScraper en cours ; tout ce qui est déjà téléchargé est gardé, et il reprendra là où il en était. */
    fun stopDownload() {
        if (!_ui.value.ssBusy) return
        ssJob?.cancel()
        _ui.update { it.copy(ssMsg = "Téléchargement arrêté : ce qui est déjà sur l'appareil est gardé. « Récupérer ce qui manque » reprend la suite.") }
    }

    /** Télécharge depuis ScreenScraper ce qui manque : supports (vrais disques / cartouches), vidéos d'aperçu et photos de consoles, selon les réglages. */
    fun downloadSupports(retryMissing: Boolean = false) {
        if (_ui.value.ssBusy) return
        val login = ScreenScraperLogin(prefs.ssDevId, prefs.ssDevPass, prefs.ssUser, prefs.ssPass)
        if (!login.ready) { _ui.update { it.copy(ssMsg = "Renseigne d'abord l'identifiant et le mot de passe développeur ScreenScraper.") }; return }
        ssJob = viewModelScope.launch {
            _ui.update { it.copy(ssBusy = true, ssMsg = "Préparation…") }
            try {
                // Bouton pressé depuis Réglages sans avoir ouvert la bibliothèque : on la lit d'abord.
                if ((_ui.value.library.isEmpty() || !_ui.value.libraryScanned) && !scanning && !_ui.value.libraryBusy && !_ui.value.coversBusy) {
                    refreshShizuku()
                    if (_ui.value.shizuku == ShizukuShell.State.READY) {
                        _ui.update { it.copy(ssMsg = "Lecture de ta bibliothèque…") }
                        scans++
                        try { scanNow() } finally { scans-- }
                    }
                }
                // Noms officiels, empreintes et numéros de série servent à retrouver les jeux : on attend la fin de leur reconnaissance.
                _ui.update { it.copy(ssMsg = "Reconnaissance des jeux…") }
                kotlinx.coroutines.withTimeoutOrNull(600_000) { while (scanning || _ui.value.coversBusy || _ui.value.libraryBusy) delay(250) }
                val games = _ui.value.library
                if (games.isEmpty()) { _ui.update { it.copy(ssMsg = "Aucun jeu dans la bibliothèque : ouvre d'abord « Ma Bibliothèque » (Shizuku doit être prêt).") }; return@launch }
                // Lectures du disque (des milliers de petits fichiers) hors du fil de l'écran.
                class Ready(val bad: Int, val hashes: Map<String, Pair<Long, List<String>>>, val images: Map<String, String>, val videos: Map<String, String>, val kept: Map<String, String>)
                val shownNow = _ui.value.supportImages
                val ready = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if (retryMissing) supportDl.forgetMisses()
                    val bad = supportDl.purgeInvalid()
                    Ready(bad, runCatching { identifier.knownHashes() }.getOrDefault(emptyMap()), supportDl.saved(games), supportDl.savedVideos(games), shownNow.filterValues { f -> File(f).exists() })
                }
                val bad = ready.bad
                val hashes = ready.hashes
                _ui.update { it.copy(supportImages = it.supportImages.filterKeys { k -> k in ready.kept } + ready.images, videos = ready.videos) }
                val report = supportDl.run(
                    login, games, have = { it.path in _ui.value.supportImages },
                    onProgress = { n, t -> _ui.update { s -> s.copy(ssMsg = "Téléchargement : jeu $n sur $t") } },
                    onFile = { g, f -> _ui.update { s -> s.copy(supportImages = s.supportImages + (g.path to f.absolutePath)) } },
                    altName = { _ui.value.covers[it.path] }, hashOf = { hashes[it.path] }, serialOf = { discSerials[it.path] },
                    wantSupports = prefs.dlSupports, wantVideos = prefs.dlVideos,
                    onVideo = { g, f -> _ui.update { s -> s.copy(videos = s.videos + (g.path to f.absolutePath)) } },
                    wantInfos = prefs.dlInfos, onInfo = { g, i -> _ui.update { s -> s.copy(gameInfos = s.gameInfos + (g.path to i)) } },
                    wantTitles = prefs.dlTitles,
                )
                // Photos des consoles (une fois par console), seulement si ScreenScraper n'a pas demandé d'arrêter.
                val consoles = if (report.stopped == null && prefs.dlConsoles) {
                    _ui.update { it.copy(ssMsg = "Téléchargement des photos de consoles…") }
                    runCatching { supportDl.downloadConsoles(login, games.map { it.system }.toSet()) }.getOrDefault("consoles : erreur")
                } else null
                _ui.update { it.copy(consolePhotos = supportDl.consolePhotos(), consoleLogos = loadLogos()) }
                val msg = buildString {
                    if (report.total == 0 && report.stopped == null && (prefs.dlSupports || prefs.dlVideos || prefs.dlInfos || prefs.dlTitles)) append("Jeux : rien de nouveau à télécharger, tout ce qui existe est déjà sur l'appareil.")
                    else {
                        if (prefs.dlSupports) append("${report.downloaded} support(s) téléchargé(s), ${report.notFound} jeu(x) sans support chez ScreenScraper.")
                        if (prefs.dlVideos) append(" ${report.videos} vidéo(s) téléchargée(s), ${report.videosMissing} jeu(x) sans vidéo.")
                        if (prefs.dlInfos && report.infos > 0) append(" ${report.infos} fiche(s) de jeu gardée(s).")
                        if (report.titles > 0) append(" ${report.titles} écran(s)-titre(s).")
                    }
                    if (report.missBySystem.isNotEmpty()) append(" Sans support par console : " + report.missBySystem.entries.joinToString(", ") { "${it.key} ${it.value}" } + ".")
                    consoles?.let { append(" Photos de $it.") }
                    if (bad > 0) append(" $bad fichier(s) invalide(s) supprimé(s) et redemandé(s).")
                    report.stopped?.let { append(" Arrêt : $it (${report.done}/${report.total} traités).") }
                    if (isBlank()) append("Rien à télécharger : coche au moins un type d'image.")
                }.trim()
                _ui.update { it.copy(ssMsg = msg) }
                noteFrontEnd("ScreenScraper : $msg")
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _ui.update { it.copy(ssMsg = "Erreur : ${e.message}") }
            } finally {
                _ui.update { it.copy(ssBusy = false) }
                refreshImagesCache()
            }
        }
    }

    fun setSupportsDir(v: String) { prefs.supportsDir = v; _ui.update { it.copy(supportsDir = v) } }

    /** Index « nom de ROM → images de supports » : seuls les dossiers dont un segment parle de support / physicalmedia / cartouche / disque comptent (pas les jaquettes ni les captures). */
    private suspend fun buildSupportIndex(): Map<String, List<String>> {
        val base = _ui.value.storageBase
        val roots = listOf("$base/${prefs.supportsDir.trim('/')}", "$base/ES-DE/downloaded_media").filter { app.odinsetup.booster.Cmd.validPath(it) }
        val out = HashMap<String, MutableList<String>>()
        for (r in roots) {
            val lines = runCatching { app.odinsetup.library.ShellLines.of(shizuku, "find ${app.odinsetup.booster.Cmd.quote(r)} -type f \\( -iname '*.png' -o -iname '*.webp' -o -iname '*.jpg' \\) 2>/dev/null", 30000) }.getOrDefault(emptyList())
            for (l in lines.asSequence().map { it.trim() }.filter { it.startsWith("/") }.take(30000)) {
                val parts = l.lowercase().split('/')
                val dirs = parts.dropLast(1)
                if (dirs.none { it.contains("support") || it.contains("physical") || it == "cart" || it == "cartridge" || it == "cartridges" || it == "disc" || it == "discs" }) continue
                out.getOrPut(parts.last().substringBeforeLast('.')) { mutableListOf() }.add(l)
            }
        }
        return out
    }

    /** Cherche (ou re-cherche) les images de supports et dit combien ont été trouvées. */
    fun refreshSupports() {
        viewModelScope.launch {
            supportLock.withLock {
                supportMissing.clear(); supportChecked.clear(); supportIndex = null
                // Les images téléchargées depuis ScreenScraper restent affichées ; seules celles du dossier de l'utilisateur sont recherchées à nouveau.
                val downloaded = runCatching { supportDl.saved(_ui.value.library) }.getOrDefault(emptyMap())
                _ui.update { it.copy(supportImages = downloaded, supportsMsg = "Recherche des images…") }
                if (_ui.value.shizuku != ShizukuShell.State.READY) { _ui.update { it.copy(supportsMsg = "Shizuku n'est pas prêt.") }; return@withLock }
                val idx = buildSupportIndex(); supportIndex = idx
                _ui.update { it.copy(supportsMsg = "${idx.values.sumOf { v -> v.size }} image(s) de support trouvée(s) dans « ${prefs.supportsDir} » et ES-DE/downloaded_media.") }
            }
        }
    }

    /** Copie dans l'appli les images de supports des jeux demandés (à la demande, quelques-uns à la fois). */
    fun loadSupports(games: List<app.odinsetup.library.Game>) {
        if (games.isEmpty()) return
        // Images téléchargées depuis ScreenScraper : dans les fichiers de l'appli, pas besoin de Shizuku ni du dossier Supports.
        // Chaque jeu n'est cherché sur le disque qu'une fois par lecture de la bibliothèque : cette fonction est appelée à chaque défilement.
        val have = _ui.value.supportImages
        val fresh = games.filter { it.path !in have && supportChecked.add(it.path) }
        if (fresh.isNotEmpty()) {
            val saved = supportDl.saved(fresh)
            if (saved.isNotEmpty()) _ui.update { it.copy(supportImages = it.supportImages + saved) }
        }
        if (games.all { it.path in _ui.value.supportImages || it.path in supportMissing }) return
        if (_ui.value.shizuku != ShizukuShell.State.READY) return
        viewModelScope.launch {
            supportLock.withLock {
                val idx = supportIndex ?: buildSupportIndex().also { supportIndex = it }
                if (idx.isEmpty()) return@withLock
                val dir = File(getApplication<Application>().filesDir, "supports").apply { mkdirs() }
                for (g in games) {
                    if (g.path in _ui.value.supportImages || g.path in supportMissing) continue
                    val saved = supportDl.fileFor(g)
                    if (saved != null) { _ui.update { it.copy(supportImages = it.supportImages + (g.path to saved.absolutePath)) }; continue }
                    val stem = g.path.substringAfterLast('/').substringBeforeLast('.').lowercase()
                    val cands = idx[stem].orEmpty()
                    val folder = g.dir.substringAfterLast('/').lowercase()
                    val pick = cands.firstOrNull { "/$folder/" in it.lowercase() } ?: cands.firstOrNull()
                    if (pick == null) { supportMissing.add(g.path); continue }
                    val f = File(dir, "${pick.hashCode().toString(16)}.${pick.substringAfterLast('.', "png").lowercase()}")
                    if (!f.exists()) {
                        // Copie directe si l'appli lit le stockage, sinon par morceaux à travers Shizuku (les grosses images passent aussi).
                        val copied = runCatching { fileAccess.copyTo(pick, f, 8_000_000) }.getOrDefault(false)
                        if (!copied) { supportMissing.add(g.path); continue }
                    }
                    _ui.update { it.copy(supportImages = it.supportImages + (g.path to f.absolutePath)) }
                }
            }
        }
    }

    /** Petit journal du mode console (consoles ouvertes, gestes de lancement) : pas de noms de jeux, repris par le diagnostic. */
    fun noteFrontEnd(line: String) {
        runCatching {
            val f = File(getApplication<Application>().filesDir, "frontend.log")
            val old = if (f.exists()) f.readLines().takeLast(40) else emptyList()
            f.writeText((old + "${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.FRANCE).format(java.util.Date())} $line").joinToString("\n"))
        }
    }

    fun coverFailed(error: String) { coverErrors++; lastCoverError = error.take(160) }

    /** Ouvre le jeu dans son émulateur ; si le lancement direct échoue, ouvre au moins l'émulateur. */
    /** Répond à « un autre jeu est encore ouvert dans cet émulateur » : y retourner, ou le fermer pour lancer le nouveau. */
    fun answerSwitch(close: Boolean) {
        val a = _ui.value.switchAsk ?: return
        _ui.update { it.copy(switchAsk = null) }
        if (close) launchGame(a.game, closeOther = true) else backToGame(a.pkg)
    }
    fun dismissSwitch() = _ui.update { it.copy(switchAsk = null) }

    fun launchGame(game: app.odinsetup.library.Game, closeOther: Boolean = false) {
        // Pendant un renommage ou un isolement, les fichiers bougent : on attend. Pendant une simple relecture de la bibliothèque, on peut jouer.
        if (_ui.value.libraryBusy && !scanning) return
        refreshShizuku()
        if (_ui.value.shizuku != ShizukuShell.State.READY) {
            _ui.update { it.copy(libraryMsg = "Shizuku n'est pas prêt : impossible de lancer « ${game.title} ». Démarre Shizuku (Réglages), puis réessaie.") }
            viewModelScope.launch { diagnose(game, "shizuku") }
            return
        }
        noteRecent(game)
        viewModelScope.launch {
          try {
            if (game.system == RomSystems.PORTS) {
                val pkg = _ui.value.portPackages[game.path]
                if (pkg == null || !app.odinsetup.booster.Cmd.validPackage(pkg)) return@launch
                val r = shizuku.exec("monkey -p $pkg -c android.intent.category.LAUNCHER 1")
                if (r.output.contains("No activities found", ignoreCase = true) || r.output.contains("Error", ignoreCase = true))
                    _ui.update { it.copy(libraryMsg = "Impossible d'ouvrir « ${game.title} » : ${r.output.trim().take(120)}") }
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
            val pb = _ui.value.peanutsBadges[game.path]
            if (game.system == "switch" && (pb is app.odinsetup.library.PeanutsBadge.Native || pb is app.odinsetup.library.PeanutsBadge.NeedsUpdate)) {
                val peanuts = _ui.value.portPackages.values.firstOrNull { it.startsWith("dev.nxnative") || it.startsWith("dev.bananative") }
                if (peanuts != null && app.odinsetup.booster.Cmd.validPackage(peanuts)) {
                    shizuku.exec("monkey -p $peanuts -c android.intent.category.LAUNCHER 1")
                    _ui.update { it.copy(libraryMsg = "Peanuts Native ouvert : choisis « ${game.title} » dedans.") }
                    return@launch
                }
            }
            val installed: (String) -> Boolean = { versionOf(listOf(it)) != null }
            val cmds = launchCommands(game)
            val openOnly = app.odinsetup.library.GameLauncher.openOnlyFor(game.system) { versionOf(listOf(it)) != null }
            // L'émulateur tourne encore. Le relancer par-dessus lui-même le fait planter (RetroArch) : si c'est ce jeu-là on y retourne ;
            // si c'en est un autre, on demande avant de le fermer (une partie non sauvegardée serait perdue).
            val running = cmds.mapNotNull { app.odinsetup.library.GameLauncher.packageOf(it) }.distinct()
                .filter { app.odinsetup.booster.Cmd.validPackage(it) && shizuku.exec("pidof $it").output.trim().isNotEmpty() }
            if (running.isNotEmpty() && _ui.value.selfTest.stage != 1 && _ui.value.demo == null) {
                val same = running.firstOrNull { _ui.value.openGames[it] == game.path }
                if (same != null) { backToGame(same); return@launch }
                val other = running.firstNotNullOfOrNull { p -> _ui.value.openGames[p]?.let { path -> allGames().firstOrNull { it.path == path }?.let { p to it } } }
                if (other != null && !closeOther) {
                    _ui.update { it.copy(switchAsk = SwitchAsk(other.first, other.second.title, game)) }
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
                    val pkg = app.odinsetup.library.GameLauncher.packageOf(used)
                    if (ok && pkg != null && app.odinsetup.booster.Cmd.validPackage(pkg)) {
                        lastGamePkg = pkg; lastGameAt = System.currentTimeMillis()
                        delay(6000)
                        val alive = shizuku.exec("pidof $pkg").output.trim()
                        last += "\nprocessus après 6 s : ${alive.ifBlank { "arrêté" }}\n" + emulatorLog(pkg).takeLast(7000)
                        // Jeu prêté mais jamais ouvert : cet émulateur n'accepte que les jeux de ses propres dossiers.
                        if (started.lent && alive.isNotBlank()) {
                            val read = GameLender.lastRead?.let { it.first == game.path && it.second >= begun } == true
                            last += "\njeu prêté par l'appli : ${if (read) "ouvert par l'émulateur" else "pas encore ouvert"}"
                            if (!read) say("Si « ${game.title} » ne démarre pas : choisis une fois le dossier « ${game.dir.substringAfterLast('/')} » dans ${emulatorName(pkg)}.")
                        }
                        // Le jeu tourne et l'utilisateur n'est pas revenu entre-temps : le temps de jeu commence à compter.
                        if (alive.isNotBlank() && !coreRefused(last) && resumedAt < lastGameAt) {
                            startSession(game.path, pkg, lastGameAt)
                            setOpenGames { it + (pkg to game.path) }
                        }
                    }
                    runCatching { File(getApplication<Application>().filesDir, "last_launch.log").writeText(
                        // Pas de nom de jeu dans le diagnostic : le fichier est remplacé par « jeu.ext ».
                        ("${game.system} · ${cmds.joinToString("\n")}\n→ ${last.take(7000)}")
                            .replace(game.baseName, "jeu").replace(java.net.URLEncoder.encode(game.baseName, "UTF-8").replace("+", "%20"), "jeu"),
                    ) }
                    val core = Regex("cores/([A-Za-z0-9_]+_libretro_android\\.so)").find(used)?.groupValues?.get(1)
                    // Fermé tout seul : seulement si l'utilisateur n'est pas revenu lui-même dans l'appli pendant ces six secondes.
                    val died = ok && pkg != null && last.contains("processus après 6 s : arrêté") && resumedAt < lastGameAt
                    // Émulateurs dont le lancement direct est récent (PS3, Xbox, Wii U) : commande refusée, on ouvre au moins l'émulateur.
                    val opened = !ok && openOnly != null && game.system in app.odinsetup.library.GameLauncher.young
                    if (opened) shizuku.exec("monkey -p $openOnly -c android.intent.category.LAUNCHER 1")
                    when {
                        opened -> {}
                        ok && coreRefused(last) -> diagnose(game, "coeur", core = core, accepted = true)
                        !ok -> diagnose(game, "refus", detail = last.lines().firstOrNull { it.contains("Error") }.orEmpty().take(160), core = core, accepted = false)
                        died -> diagnose(game, "ferme", core = core, accepted = true)
                    }
                    if (ok && coreRefused(last)) "RetroArch n'a pas le cœur de ${game.systemLabel} (${core ?: "cœur"}). Dans RetroArch : Charger un cœur → Installer ou restaurer un cœur → dossier RetroArch/cores → touche ce fichier. À faire une fois par cœur : Android réserve ce dossier à RetroArch."
                    else if (ok) null else if (opened) "${game.systemLabel} : l'émulateur n'a pas pris le jeu directement, il est ouvert : choisis « ${game.title} » dedans."
                    else "Lancement de « ${game.title} » refusé par l'émulateur : ${last.lines().firstOrNull { it.contains("Error") }.orEmpty().take(120)}"
                }
            }
            _ui.update { it.copy(libraryMsg = msg) }
          } catch (e: CancellationException) { throw e } catch (e: Exception) {
            _ui.update { it.copy(libraryMsg = "Lancement de « ${game.title} » impossible : ${e.message ?: e.javaClass.simpleName}") }
          }
        }
    }

    // --- Réappliquer les configs (après le premier lancement des émulateurs) -----------------------
    fun reapplyConfigs() {
        if (_ui.value.reapplyRunning || job?.isActive == true || !requireReady()) return
        _ui.update { it.copy(reapplyRunning = true, reapplyLog = emptyList()) }
        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val folders = refreshDestFolders()
                val s = _ui.value
                val profile = ProfileBuilder.build(s.choices, romsRoot = s.romsRoot, biosRoot = s.biosRoot, folderNames = folders)
                val injector = ConfigInjector(shizuku, File(ctx.cacheDir, "inject"), journal)
                // Les fichiers créés par le shell appartiennent à « shell » : l'émulateur ne peut ni les lire ni les réécrire
                // (Dolphin oubliait son dossier de jeux à chaque fermeture). On les lui ouvre avant tout.
                val stillClosed = profile.flatMap { it.packages }.distinct().filter { versionOf(listOf(it)) != null }
                    .associateWith { app.odinsetup.autosetup.SharedAccess.repair(shizuku, it) }.filterValues { it > 0 }
                // Un émulateur resté ouvert réécrit sa config en se fermant et efface nos réglages : on ferme d'abord
                // seulement ceux dont la config va changer (un essai à blanc le dit). Les autres restent tranquilles :
                // fermer de force Dolphin faisait disparaître sa liste de jeux.
                val preview = injector.applyProfile(profile, { versionOf(listOf(it)) != null }, s.applyUnverified, dryRun = true)
                val toChange = preview.filter { it.message.startsWith("(test)") }.map { it.target }.toSet()
                profile.filter { it.name in toChange }.flatMap { it.packages }.distinct().filter { versionOf(listOf(it)) != null }
                    .forEach { shizuku.exec("am force-stop $it") }
                val lines = injector
                    .applyProfile(profile, { versionOf(listOf(it)) != null }, s.applyUnverified, dryRun = false)
                    .filter { !it.message.startsWith("non installé") }
                val extra = mutableListOf<LogLine>()
                // RetroArch ne charge un cœur que depuis son dossier interne, où l'appli n'a pas le droit d'écrire. On dépose donc
                // les cœurs téléchargés là où son menu « Installer ou restaurer un cœur » les propose (dossier de téléchargements).
                val raPkg = listOf("com.retroarch.aarch64", "com.retroarch").firstOrNull { versionOf(listOf(it)) != null }
                if (raPkg != null) {
                    val q = app.odinsetup.booster.Cmd::quote
                    val src = "/storage/emulated/0/RetroArch/cores"
                    val cfg = shizuku.exec("cat ${q("/sdcard/Android/data/$raPkg/files/retroarch.cfg")} 2>/dev/null").output
                    val dl = Regex("(?m)^core_assets_directory\\s*=\\s*\"([^\"]*)\"").find(cfg)?.groupValues?.get(1)
                        ?.takeIf { it.startsWith("/storage/") && app.odinsetup.booster.Cmd.validPath(it) } ?: "/storage/emulated/0/RetroArch/downloads"
                    val n = shizuku.exec("ls ${q(src)}/*_libretro_android.so 2>/dev/null | wc -l").output.trim().toIntOrNull() ?: 0
                    if (n > 0) {
                        shizuku.exec("mkdir -p ${q(dl)} && cp -n ${q(src)}/*_libretro_android.so ${q(dl)}/ 2>/dev/null")
                        extra += LogLine("RetroArch : $n cœur(s) prêts dans $dl. À faire une fois dans RetroArch : Charger un cœur → Installer ou restaurer un cœur → choisir chaque fichier. (Ou « Télécharger un cœur ».) Sans ça, les jeux rétro restent sur écran noir.", false)
                    }
                }
                for ((p, n) in stillClosed) extra += LogLine("$p : $n fichier(s) créés par Odin Setup restent illisibles pour l'émulateur (droits non modifiables).", true)
                if (versionOf(listOf("org.dolphinemu.dolphinemu")) != null) {
                    // Dossiers de jeux GameCube / Wii écrits directement dans Dolphin.ini (essai : Dolphin a l'accès « tous les
                    // fichiers » via l'import). On ne touche jamais à un choix fait dans Dolphin : lien content://, ou fichier
                    // réécrit par Dolphin (propriétaire différent de « shell ») qui a déjà des dossiers.
                    val ini = "/sdcard/Android/data/org.dolphinemu.dolphinemu/files/Config/Dolphin.ini"
                    val q = app.odinsetup.booster.Cmd.quote(ini)
                    val text = shizuku.exec("cat $q 2>/dev/null").output
                    val owner = shizuku.exec("stat -c %U $q 2>/dev/null").output.trim()
                    val current = Regex("(?m)^ISOPath\\d+\\s*=").findAll(text).count()
                    val theirs = "content://" in text || (current > 0 && owner != "shell")
                    if (text.isNotBlank() && !theirs && app.odinsetup.autosetup.SharedAccess.usable(shizuku, ini)) {
                        suspend fun firstDir(vararg n: String) = n.map { "${s.romsRoot}/$it" }.firstOrNull {
                            shizuku.exec("[ -d ${app.odinsetup.booster.Cmd.quote(it)} ] && echo Y").output.contains("Y")
                        }
                        val dirs = listOfNotNull(firstDir("gamecube", "gc"), firstDir("wii"))
                        val lines = app.odinsetup.autosetup.IniEditor.parse(text).toMutableList()
                        lines.removeAll { Regex("^ISOPath\\d*\\s*=").containsMatchIn(it.trim()) }
                        var changed = current != dirs.size || dirs.isEmpty() && current > 0
                        if (dirs.isNotEmpty()) {
                            app.odinsetup.autosetup.IniEditor.set(lines, "General", "ISOPaths", dirs.size.toString(), " = ")
                            dirs.forEachIndexed { i, d -> app.odinsetup.autosetup.IniEditor.set(lines, "General", "ISOPath$i", d, " = ") }
                            changed = changed || dirs.indices.any { i -> !text.contains("ISOPath$i = ${dirs[i]}") }
                        }
                        if (changed) {
                            shizuku.exec("am force-stop org.dolphinemu.dolphinemu")
                            shizuku.exec("[ -f ${app.odinsetup.booster.Cmd.quote("$ini.avant-auto")} ] || cp $q ${app.odinsetup.booster.Cmd.quote("$ini.avant-auto")}")
                            val tmp = File(ctx.cacheDir, "dolphin.ini.tmp").also { it.writeText(lines.joinToString("\n")) }
                            val ok = shizuku.exec("cat > $q", stdin = tmp).ok
                            app.odinsetup.autosetup.SharedAccess.open(shizuku, ini)
                            extra += LogLine(if (ok) "Dolphin : dossiers de jeux réglés (${dirs.joinToString { it.substringAfterLast('/') }}). Ouvre Dolphin : tes jeux doivent y être." else "Dolphin : écriture des dossiers de jeux refusée", !ok)
                        }
                    }
                    extra += LogLine("Dolphin : si tes jeux n'apparaissent pas, choisis le dossier une fois avec le bouton « + » ; l'appli ne touchera plus à ce choix.", false)
                }
                val other = "${s.gamingRoot}/Roms"
                if (other != s.romsRoot) {
                    val n = shizuku.exec("find ${app.odinsetup.booster.Cmd.quote(other)} -mindepth 2 -type f 2>/dev/null | wc -l").output.trim().toIntOrNull() ?: 0
                    if (n > 0) extra += LogLine("Attention : $n fichier(s) dans $other, alors que les émulateurs regardent ${s.romsRoot}. Déplace-les dans ${s.romsRoot}, ou choisis $other comme dossier de jeux.", true)
                }
                val log = lines.map { l -> LogLine("${l.target} : ${l.message}", !l.ok) }.ifEmpty { listOf(LogLine("Aucun émulateur à configurer.", false)) } + extra
                runCatching { File(ctx.filesDir, "last_reapply.log").writeText(log.joinToString("\n") { it.text }) }
                _ui.update { it.copy(reapplyLog = log) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(reapplyLog = listOf(LogLine("Erreur : ${e.message}", true))) }
            } finally {
                _ui.update { it.copy(reapplyRunning = false) }
            }
        }
    }

    /** Met à jour Odin Setup lui-même depuis la dernière release du dépôt, installée par Shizuku (pas de fichier à ouvrir à la main). */
    fun selfUpdate() {
        if (_ui.value.selfUpdateRunning || job?.isActive == true || !requireReady()) return
        _ui.update { it.copy(selfUpdateRunning = true, selfUpdateProgress = null, selfUpdateMsg = "Recherche de la dernière version…") }
        viewModelScope.launch {
            val msg: String = try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val ctx = getApplication<Application>()
                    val token = prefs.githubToken
                    if (token.isBlank()) return@withContext "Colle d'abord ton jeton GitHub dans Réglages (le dépôt est privé)."
                    fun req(url: String, accept: String) = okhttp3.Request.Builder().url(url)
                        .header("Authorization", "Bearer $token").header("Accept", accept).header("User-Agent", Http.USER_AGENT).build()
                    val api = "https://api.github.com/repos/${DiagnosticUploader.REPO}"
                    val rel = client.newCall(req("$api/releases/latest", "application/vnd.github+json")).execute().use { r ->
                        if (!r.isSuccessful) return@withContext "GitHub a répondu ${r.code} : le jeton doit avoir le droit « Contents : lecture » sur le dépôt."
                        kotlinx.serialization.json.Json.parseToJsonElement(r.body?.string().orEmpty())
                    }
                    val o = rel as kotlinx.serialization.json.JsonObject
                    val tag = (o["tag_name"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
                    val latest = tag.removePrefix("build-").toLongOrNull() ?: return@withContext "Release inattendue : $tag"
                    @Suppress("DEPRECATION")
                    val mine = ctx.packageManager.getPackageInfo(ctx.packageName, 0).let { androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(it) }
                    val notes = (o["body"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty().trim().take(1500)
                    if (latest <= mine) return@withContext "Déjà à jour (0.1.$mine).\n$notes"
                    val asset = (o["assets"] as? kotlinx.serialization.json.JsonArray)?.map { it as kotlinx.serialization.json.JsonObject }
                        ?.firstOrNull { (it["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.endsWith(".apk") == true }
                        ?: return@withContext "Aucun APK dans la release $tag."
                    val id = (asset["id"] as kotlinx.serialization.json.JsonPrimitive).content
                    val apk = File(ctx.cacheDir, "self-update.apk")
                    client.newCall(req("$api/releases/assets/$id", "application/octet-stream")).execute().use { r ->
                        if (!r.isSuccessful) return@withContext "Téléchargement refusé (${r.code})."
                        val body = r.body ?: return@withContext "Réponse vide."
                        val total = body.contentLength().coerceAtLeast(1L)
                        var got = 0L
                        apk.outputStream().use { out -> body.byteStream().use { inp ->
                            val buf = ByteArray(128 * 1024)
                            while (true) { val n = inp.read(buf); if (n < 0) break; out.write(buf, 0, n); got += n
                                _ui.update { it.copy(selfUpdateProgress = (got / total.toFloat()).coerceIn(0f, 1f), selfUpdateMsg = "Téléchargement de 0.1.$latest…") } }
                        } }
                    }
                    if (ApkDownloader.packageNameOf(ctx.packageManager, apk) != ctx.packageName) { apk.delete(); return@withContext "Fichier refusé : ce n'est pas Odin Setup." }
                    val tmp = "/data/local/tmp/odinsetup-update.apk"
                    if (!shizuku.exec("cat > $tmp", stdin = apk).ok) return@withContext "Copie refusée par le système."
                    apk.delete()
                    _ui.update { it.copy(selfUpdateMsg = "Installation de 0.1.$latest : l'appli va se fermer et se rouvrir seule.", selfUpdateProgress = null) }
                    // Script détaché dans son propre groupe (setsid) : l'installation tue notre processus, la suite doit survivre.
                    // Il note ce qui se passe (lu par le diagnostic) et relance l'appli plusieurs fois, par deux moyens.
                    val pkg = ctx.packageName
                    val log = "/data/local/tmp/odinsetup-update.log"
                    val script = "/data/local/tmp/odinsetup-update.sh"
                    val body = """
                        exec >$log 2>&1
                        date; echo "installation"
                        sleep 1
                        pm install -r $tmp; echo "pm install -> $?"
                        rm -f $tmp
                        comp=${'$'}(cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $pkg | tail -n 1)
                        case "${'$'}comp" in */*) ;; *) comp="$pkg/$pkg.app.MainActivity" ;; esac
                        echo "activité : ${'$'}comp"
                        for i in 1 2 3 4 5 6; do
                          sleep 2
                          am start -n "${'$'}comp"; echo "am start -> ${'$'}?"
                          sleep 3
                          if dumpsys activity activities | grep -E "ResumedActivity|topResumedActivity" | grep -q "$pkg"; then echo "relancée (essai ${'$'}i)"; exit 0; fi
                          monkey -p $pkg -c android.intent.category.LAUNCHER 1; echo "monkey -> ${'$'}?"
                        done
                        echo "relance impossible"
                    """.trimIndent()
                    shizuku.exec("cat > $script", stdin = body.toByteArray().let { b -> File(ctx.cacheDir, "upd.sh").also { it.writeBytes(b) } })
                    File(ctx.cacheDir, "upd.sh").delete()
                    shizuku.exec("chmod 755 $script; setsid nohup sh $script >/dev/null 2>&1 &")
                    "Installation de 0.1.$latest lancée : l'appli va se fermer et se rouvrir seule. Si rien ne se passe, active « Installer via USB » dans les options développeur.\n$notes"
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { "Mise à jour impossible : ${e.message}" }
            _ui.update { it.copy(selfUpdateRunning = false, selfUpdateProgress = null, selfUpdateMsg = msg) }
        }
    }

    fun checkBios() {
        if (_ui.value.biosChecking || !requireReady()) return
        _ui.update { it.copy(biosChecking = true) }
        viewModelScope.launch {
            val root = _ui.value.biosRoot
            // Les BIOS sont rangés par émulateur (Gaming/Flycast/bios…) : on regarde tout Gaming, pas seulement BIOS.
            val base = root.trimEnd('/').substringBeforeLast('/', root).takeIf { it.length > "/storage/emulated/0".length && Cmd.validPath(it) } ?: root
            val names = if (Cmd.validPath(root))
                shizuku.exec("find ${Cmd.quote(base)} -maxdepth 4 -type f -not -ipath '*/roms/*' 2>/dev/null | sed 's|.*/||'").output.lines() else emptyList()
            _ui.update { it.copy(biosChecking = false, biosStatus = BiosCheck.status(names)) }
        }
    }

    /** Dépose le dernier diagnostic dans une issue du dépôt privé. */
    fun sendDiagnostic(note: String) {
        val report = _ui.value.diagReport ?: return
        if (_ui.value.diagSending) return
        _ui.update { it.copy(diagSending = true, diagSent = null) }
        viewModelScope.launch {
            val s = _ui.value
            val title = "Diagnostic ${s.info.marketName.ifBlank { s.info.model }} · ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.FRANCE).format(java.util.Date())}"
            val r = DiagnosticUploader(client, prefs.githubToken).send(title, note, report)
            val msg = when (r) {
                is DiagnosticUploader.Result.Sent -> "Envoyé : diagnostic n° ${r.number}. Dis simplement « fait » à Claude."
                is DiagnosticUploader.Result.Failed -> r.message
            }
            _ui.update { it.copy(diagSending = false, diagSent = msg) }
        }
    }

    /**
     * Ce que l'émulateur a dit en démarrant : d'abord ses propres messages (RetroArch écrit sous son nom), puis les plantages et fermetures
     * qui le concernent. Les messages du système qui citent seulement son nom (Xiaomi en écrit des dizaines) noyaient tout : ils sont écartés.
     */
    /** RetroArch a refusé de démarrer faute de cœur dans son dossier interne. */
    private fun coreRefused(log: String): Boolean = log.contains("is not a file, core name or directory") || log.contains("path is not set. Cannot continue")

    private suspend fun emulatorLog(pkg: String): String {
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

    // --- Auto-test ------------------------------------------------------------------------------
    /** Détail des lancements ratés du dernier auto-test (messages de l'émulateur, sans nom de jeu). */
    private var selfLaunchDetails = ""
    /** Captures du dernier auto-test : légende et image JPEG en base64. */
    private var selfCaptures: List<Pair<String, String>> = emptyList()

    /** Réduit une capture pour qu'elle tienne dans un message GitHub (moins de 58 000 caractères en base64). */
    private fun encodeCapture(f: File): String? = runCatching {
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
            val bos = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, bos)
            val b64 = android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP)
            if (b64.length <= 58_000 || side <= 360) return b64
            if (q > 35) q -= 10 else side -= 120
        }
        @Suppress("UNREACHABLE_CODE") null
    }.getOrNull()
    private var selfTestJob: Job? = null

    private fun selfAdd(name: String, mark: TestMark, detail: String) {
        _ui.update { it.copy(selfTest = it.selfTest.copy(lines = it.selfTest.lines + TestLine(name, mark, detail))) }
        // Écrit au fur et à mesure : si l'appli est fermée en plein test, le diagnostic garde ce qui a été fait.
        saveSelfTest()
    }

    /**
     * Auto-test : l'appli vérifie elle-même, sur l'appareil, ce qui se teste d'habitude à la main. Lecture seule, sauf [launchGames] qui ouvre
     * un jeu par console quelques secondes. Aucune ligne ne contient de nom de jeu.
     */
    fun runSelfTest(launchGames: Boolean, captures: Boolean = false) {
        if (_ui.value.selfTest.running) return
        selfLaunchDetails = ""
        selfCaptures = emptyList()
        _ui.update { it.copy(selfTest = SelfTestUi(stage = 1, item = "Préparation", fraction = 0f)) }
        selfTestJob = viewModelScope.launch {
            val ctx = getApplication<Application>()
            val total = 10
            suspend fun part(i: Int, title: String, block: suspend () -> Unit) {
                _ui.update { it.copy(selfTest = it.selfTest.copy(item = title, fraction = i / total.toFloat())) }
                try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { selfAdd(title, TestMark.KO, "erreur ${e.javaClass.simpleName} ${e.message.orEmpty().take(80)}") }
            }
            try {
                var ready = false
                part(0, "Shizuku") {
                    refreshShizuku()
                    ready = _ui.value.shizuku == ShizukuShell.State.READY
                    if (ready) {
                        val uid = shizuku.exec("id -u").output.trim()
                        selfAdd("Shizuku", if (uid.isNotEmpty()) TestMark.OK else TestMark.KO, if (uid.isNotEmpty()) "prêt, commandes exécutées (uid $uid)" else "prêt mais la commande de test ne répond pas")
                    } else selfAdd("Shizuku", TestMark.KO, "pas prêt (${_ui.value.shizuku}) : la suite est limitée. Démarre-le dans Réglages.")
                }
                val granted = runCatching { android.os.Environment.isExternalStorageManager() }.getOrDefault(false)
                part(1, "Accès aux fichiers") {
                    when {
                        !prefs.directFiles -> selfAdd("Lecture directe des fichiers", TestMark.INFO, "coupée dans Réglages : tout passe par Shizuku")
                        granted -> selfAdd("Lecture directe des fichiers", TestMark.OK, "active")
                        else -> selfAdd("Lecture directe des fichiers", TestMark.WARN, "demandée mais pas accordée par Android (elle s'active à l'ouverture de la bibliothèque, Shizuku prêt)")
                    }
                }
                part(2, "Lecture de la bibliothèque") {
                    if (!ready) { selfAdd("Bibliothèque", TestMark.WARN, "non testée : Shizuku n'est pas prêt"); return@part }
                    if (!_ui.value.libraryScanned && !scanning && !_ui.value.libraryBusy && !_ui.value.coversBusy) {
                        scans++
                        try { scanNow() } finally { scans-- }
                    }
                    var waited = 0
                    while ((scanning || _ui.value.libraryBusy) && waited++ < 120) delay(1000)
                    val root = _ui.value.romsRoot
                    val roms = allGames().filter { it.system != RomSystems.PORTS }
                    if (roms.isEmpty()) { selfAdd("Bibliothèque", TestMark.KO, "aucun jeu trouvé dans $root"); return@part }
                    selfAdd("Bibliothèque", TestMark.OK, "${roms.size} jeu(x) sur ${roms.map { it.system }.distinct().size} console(s), ${_ui.value.library.size - roms.size} appli(s) dans Ports & Natif")
                    val t0 = System.currentTimeMillis()
                    val viaShell = app.odinsetup.library.LibraryScanner(shizuku, root).scan().size
                    val ms = System.currentTimeMillis() - t0
                    selfAdd("Lecture par Shizuku", if (viaShell == roms.size) TestMark.OK else TestMark.WARN, "$viaShell jeu(x) en $ms ms" + if (viaShell == roms.size) "" else " (la bibliothèque affichée en compte ${roms.size})")
                    if (granted && prefs.directFiles) {
                        val seen = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { roms.count { runCatching { File(it.path).exists() }.getOrDefault(false) } }
                        selfAdd("Lecture directe", if (seen == roms.size) TestMark.OK else TestMark.WARN, "$seen fichier(s) lisible(s) sur ${roms.size}")
                    }
                }
                val installed: (String) -> Boolean = { versionOf(listOf(it)) != null }
                // De préférence un jeu qui est un fichier (avec extension) : un jeu Switch en dossier ne se lance pas de la même façon.
                // Un jeu qu'on sait abîmé ou à problème n'est pris qu'en dernier : il ferait accuser l'émulateur à tort.
                val firstBySystem = _ui.value.library.filter { it.system != RomSystems.PORTS }.groupBy { it.system }.mapValues { e ->
                    val sane = e.value.filter { g -> _ui.value.issueOf(g.path) == null }.ifEmpty { e.value }
                    sane.firstOrNull { g -> g.fileName.substringAfterLast('.', "").length in 2..4 } ?: sane.first()
                }.toSortedMap()
                val launchable = LinkedHashMap<String, List<String>>()
                part(3, "Émulateurs") {
                    if (firstBySystem.isEmpty()) { selfAdd("Émulateurs", TestMark.INFO, "aucune console à vérifier"); return@part }
                    val missing = ArrayList<String>(); val openOnly = ArrayList<String>()
                    for ((sys, game) in firstBySystem) {
                        val cmds = app.odinsetup.library.GameLauncher.commands(game, installed)
                        val only = app.odinsetup.library.GameLauncher.openOnlyFor(sys, installed)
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
                part(4, "Lancement d'un jeu par console") {
                    if (!launchGames) { selfAdd("Lancement des jeux", TestMark.INFO, "non demandé (case non cochée)"); return@part }
                    if (!ready || launchable.isEmpty()) { selfAdd("Lancement des jeux", TestMark.WARN, "non testé : " + if (!ready) "Shizuku n'est pas prêt" else "aucun émulateur prêt"); return@part }
                    val good = ArrayList<String>(); val bad = ArrayList<String>()
                    val details = StringBuilder()
                    var n = 0
                    shizuku.exec("logcat -c 2>/dev/null")
                    _ui.update { it.copy(selfTest = it.selfTest.copy(launching = true)) }
                    try {
                    // Chaque émulateur installé qui sait lancer un jeu de cette console est essayé, pas seulement le premier.
                    val tries = launchable.flatMap { (sys, cmds) ->
                        val byPkg = cmds.groupBy { app.odinsetup.library.GameLauncher.packageOf(it).orEmpty() }
                        byPkg.entries.map { (pkg, list) -> Triple(sys, RomSystems.label(sys) + if (byPkg.size > 1) " avec ${emulatorName(pkg)}" else "", list) }
                    }
                    for ((sys, what, cmds) in tries) {
                        n++
                        val label = "Lancement : $what ($n/${tries.size})\nNe touche à rien, l'appli revient toute seule."
                        _ui.update { it.copy(selfTest = it.selfTest.copy(item = label)) }
                        // Deux essais : sur certains appareils (Xiaomi), un émulateur se bloque parfois au premier démarrage sans raison.
                        var shown = false
                        var why = ""
                        for (attempt in 1..2) {
                            var used = ""
                            var out = ""
                            shizuku.exec("logcat -c 2>/dev/null")
                            val started = firstBySystem[sys]?.let { startGame(it, cmds) }
                            val accepted = started?.ok == true; used = started?.command.orEmpty(); out = started?.output.orEmpty()
                            val pkg = app.odinsetup.library.GameLauncher.packageOf(used)?.takeIf { app.odinsetup.booster.Cmd.validPackage(it) }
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
                            val noCore = pkg.contains("retroarch") && coreRefused(shizuku.exec("logcat -d -t 4000 -s RetroArch:V 2>/dev/null | grep -E 'Cannot continue|is not a file, core name' | tail -n 3").output)
                            if (noCore) shown = false
                            if (!shown && attempt == 2) {
                                val g = firstBySystem[sys]
                                var ev = emulatorLog(pkg).takeLast(3500)
                                if (g != null) ev = ev.replace(g.baseName, "jeu").replace(java.net.URLEncoder.encode(g.baseName, "UTF-8").replace("+", "%20"), "jeu")
                                details.append("— ").append(what).append(" —\n").append(ev).append("\n")
                            }
                            if (!shown) {
                                val top = Regex("u0 ([A-Za-z0-9_.]+)/").find(focus)?.groupValues?.get(1)
                                why = if (noCore) "cœur pas installé dans RetroArch (Charger un cœur → Installer ou restaurer un cœur)" else if (!alive) "s'est fermé tout seul (jeu ou cœur refusé)" else "ouvert mais pas à l'écran (au premier plan : ${top ?: "inconnu"})"
                            }
                            // Retour par l'intention « icône de l'appli » (elle ramène l'écran existant) : l'émulateur quitte l'écran, enregistre
                            // ses fichiers, puis il est fermé pour de bon. Rien ne reste ouvert en arrière-plan.
                            shizuku.exec("monkey -p ${ctx.packageName} -c android.intent.category.LAUNCHER 1")
                            delay(1500)
                            closeApp(pkg)
                            if (shown) break
                            delay(800)
                        }
                        if (shown) good += what else bad += "$what : $why"
                    }
                    } finally { _ui.update { it.copy(selfTest = it.selfTest.copy(launching = false)) } }
                    selfLaunchDetails = details.toString()
                    selfAdd("Écran de progression par-dessus les émulateurs", if (busyWindow.available) TestMark.OK else TestMark.WARN,
                        if (busyWindow.available) "autorisé" else "refusé par Android : autorise « Afficher par-dessus les autres applis » pour Odin Setup")
                    if (good.isNotEmpty()) selfAdd("Lancement des jeux", TestMark.OK, "l'émulateur s'ouvre sur le jeu pour : ${good.joinToString()}")
                    if (bad.isNotEmpty()) selfAdd("Lancement des jeux", TestMark.KO, "échec après 2 essais · ${bad.joinToString(" · ")}")
                }
                part(5, "ScreenScraper") {
                    val login = ScreenScraperLogin(prefs.ssDevId, prefs.ssDevPass, prefs.ssUser, prefs.ssPass)
                    if (!login.ready) { selfAdd("ScreenScraper", TestMark.WARN, "identifiants développeur non renseignés (Réglages > Images, vidéos et musique)"); return@part }
                    val r = try { http.get(app.odinsetup.library.ScreenScraper.systemsUrl(login), useToken = false) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                    val stop = r?.let { app.odinsetup.library.ScreenScraper.stopReason(it.code) }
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
                part(6, "Images, vidéos et musiques") {
                    val s = _ui.value
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val images = (s.supportImages.values + s.consolePhotos.values).distinct().take(400)
                        val badImages = images.count { p ->
                            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            runCatching { android.graphics.BitmapFactory.decodeFile(p, o) }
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
                            val ok = runCatching { m.setDataSource(p); (m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) > 0L }.getOrDefault(false)
                            runCatching { m.release() }
                            !ok
                        }
                        when {
                            videos.isEmpty() -> selfAdd("Vidéos", TestMark.INFO, "aucune vidéo d'aperçu sur l'appareil (téléchargement ${if (s.dlVideos) "activé" else "coupé"})")
                            badVideos == 0 -> selfAdd("Vidéos", TestMark.OK, "${videos.size} vidéo(s) lisible(s), aperçu « ${s.previewMode} »")
                            else -> selfAdd("Vidéos", TestMark.KO, "$badVideos illisible(s) sur ${videos.size}")
                        }
                        val badMusic = s.musicFiles.filter { (_, p) ->
                            val mp = android.media.MediaPlayer()
                            val ok = runCatching { mp.setDataSource(p); mp.prepare(); mp.duration > 0 }.getOrDefault(false)
                            runCatching { mp.release() }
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
                part(7, "Analyse des ROMs") {
                    var waited = 0
                    while (_ui.value.coversBusy && waited++ < 240) {
                        _ui.update { it.copy(selfTest = it.selfTest.copy(item = "Reconnaissance des jeux en cours…" + (it.identifyPercent?.let { p -> " $p %" } ?: ""))) }
                        delay(1000)
                    }
                    val s = _ui.value
                    if (s.coversBusy) selfAdd("Analyse des ROMs", TestMark.WARN, "la reconnaissance n'est pas finie après 4 minutes")
                    val ok = s.romChecks.values.count { it is app.odinsetup.library.RomCheck.Ok }
                    val unknown = s.romChecks.values.count { it is app.odinsetup.library.RomCheck.Unknown }
                    val broken = s.romChecks.values.count { it is app.odinsetup.library.RomCheck.Broken }
                    if (s.romChecks.isEmpty()) selfAdd("Analyse des ROMs", TestMark.INFO, "aucun jeu analysé pour l'instant (ouvre la bibliothèque et laisse finir la reconnaissance)")
                    else selfAdd("Analyse des ROMs", if (broken > 0) TestMark.WARN else TestMark.OK, "$ok conforme(s), $unknown inconnue(s), $broken abîmée(s)" + if (broken > 0) " : voir « Analyser les ROMs »" else "")
                    selfAdd("Cartouches", TestMark.INFO, identifier.summary)
                    selfAdd("Disques", TestMark.INFO, discIdentifier.summary)
                    val roms = s.library.size
                    if (roms > 0) selfAdd("Jaquettes", TestMark.INFO, "${s.library.count { g -> s.covers[g.path] != null || s.coverUrls[g.path] != null }} sur $roms · supports ${s.supportImages.size} sur $roms")
                }
                part(8, "Écran, fluidité, manettes") {
                    val display = runCatching { (ctx.getSystemService(android.content.Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager).getDisplay(android.view.Display.DEFAULT_DISPLAY) }.getOrNull()
                    if (display != null) {
                        val max = display.supportedModes.maxOfOrNull { it.refreshRate } ?: display.refreshRate
                        val hz = display.refreshRate
                        selfAdd("Écran", if (hz + 1f >= max) TestMark.OK else TestMark.WARN, "${hz.toInt()} Hz en ce moment, ${max.toInt()} Hz au maximum" + if (hz + 1f >= max) "" else " (l'appli demande ${max.toInt()} Hz : vérifie la fréquence dans les réglages d'affichage du téléphone)")
                    }
                    if (ready) {
                        val g = shizuku.exec("dumpsys gfxinfo ${ctx.packageName} 2>/dev/null | grep -E 'Total frames rendered|Janky frames|90th percentile|95th percentile'").output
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
                    _ui.update { it.copy(selfTest = it.selfTest.copy(padFound = pads.isNotEmpty())) }
                }
                part(9, "Captures d'écran") {
                    if (!captures) { selfAdd("Captures", TestMark.INFO, "non demandées (case non cochée)"); return@part }
                    if (!ready) { selfAdd("Captures", TestMark.WARN, "impossibles : Shizuku n'est pas prêt"); return@part }
                    val present = _ui.value.library.map { it.system }.distinct()
                    fun pick(order: List<String>, media: String) = order.firstOrNull { it in present } ?: present.firstOrNull { app.odinsetup.library.LibrarySystems.media(it) == media }
                    val cart = pick(listOf("gba", "snes", "gb", "gbc", "nes", "megadrive", "n64", "nds"), "cart")
                    val disc = pick(listOf("gc", "psx", "saturn", "dreamcast", "ps2", "wii"), "disc")
                    val dir = "/storage/emulated/0/OdinSetup/.captures"
                    val shots = ArrayList<Pair<String, String>>()
                    suspend fun shot(label: String) { val f = "$dir/c${shots.size}.png"; shizuku.exec("screencap -p $f"); shots += label to f }
                    val oldView = _ui.value.frontView
                    var seq = 0
                    fun show(system: String?, view: String, insert: Boolean = false, board: Int = -1) { val d = Demo(system, insert, ++seq, board); _ui.update { it.copy(frontView = view, demo = d) } }
                    shizuku.exec("rm -rf $dir; mkdir -p $dir")
                    _ui.update { it.copy(selfTest = it.selfTest.copy(capturing = true)) }
                    try {
                        show(null, oldView); delay(2000); shot("ruban des consoles")
                        // Photos des consoles, six par image : elles servent à placer le couvercle ou la fente de chacune pour l'insertion.
                        val boards = (_ui.value.consolePhotos.size + 5) / 6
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
                        val photos = _ui.value.consolePhotos.keys
                        val views = scanConsoleViews()
                        for (sys in _ui.value.library.map { it.system }.distinct().sorted()) {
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
                        _ui.update { it.copy(frontView = oldView, demo = null, selfTest = it.selfTest.copy(capturing = false)) }
                    }
                    val out = ArrayList<Pair<String, String>>()
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        for ((label, f) in shots) {
                            val local = File(ctx.cacheDir, "capture.png")
                            if (fileAccess.copyTo(f, local, 60_000_000L)) encodeCapture(local)?.let { out += label to it }
                            local.delete()
                        }
                    }
                    shizuku.exec("rm -rf $dir")
                    selfCaptures = out
                    selfAdd("Captures", if (out.isNotEmpty()) TestMark.OK else TestMark.WARN,
                        if (out.isNotEmpty()) "${out.size} image(s) jointe(s) à l'envoi (publiques sur GitHub)" else "aucune image n'a pu être prise")
                }
                _ui.update { it.copy(selfTest = it.selfTest.copy(stage = 2, item = null, fraction = null)) }
            } catch (e: CancellationException) {
                selfAdd("Auto-test", TestMark.WARN, "arrêté avant la fin")
                _ui.update { it.copy(selfTest = it.selfTest.copy(stage = 4, item = null, fraction = null, showResult = true)) }
                saveSelfTest()
            }
        }
    }

    fun stopSelfTest() { selfTestJob?.cancel() }

    /** Fin du test de manette : [pressed] = boutons reçus. */
    fun selfTestPad(pressed: Set<androidx.compose.ui.input.key.Key>) {
        if (_ui.value.selfTest.stage != 2) return
        val missing = PadTest.required.filter { it.first !in pressed }.map { it.second }
        val extra = PadTest.optional.filter { it.first in pressed }.map { it.second }
        when {
            pressed.isEmpty() -> selfAdd("Boutons de la manette", if (_ui.value.selfTest.padFound) TestMark.WARN else TestMark.INFO, if (_ui.value.selfTest.padFound) "aucun bouton reçu (test passé)" else "pas de manette branchée, non testé")
            missing.isEmpty() -> selfAdd("Boutons de la manette", TestMark.OK, "tous reçus" + if (extra.isNotEmpty()) " (+ ${extra.joinToString()})" else "")
            else -> selfAdd("Boutons de la manette", TestMark.KO, "non reçus : ${missing.joinToString()}")
        }
        _ui.update { it.copy(selfTest = it.selfTest.copy(stage = 3)) }
    }

    /** Fin des questions « ça te va ? ». null : « je ne sais pas ». */
    fun selfTestAnswers(answers: List<Boolean?>) {
        if (_ui.value.selfTest.stage != 3) return
        selfTestQuestions.forEachIndexed { i, q ->
            val a = answers.getOrNull(i)
            selfAdd("Ton avis", when (a) { true -> TestMark.OK; false -> TestMark.KO; null -> TestMark.INFO }, q + " " + when (a) { true -> "Oui"; false -> "Non"; null -> "Je ne sais pas" })
        }
        _ui.update { it.copy(selfTest = it.selfTest.copy(stage = 4, showResult = true)) }
        saveSelfTest()
    }

    fun closeSelfTestResult() = _ui.update { it.copy(selfTest = it.selfTest.copy(showResult = false)) }

    private fun selfTestReport(): String {
        val s = _ui.value
        val ctx = getApplication<Application>()
        val me = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
        return "Auto-test · Odin Setup v$me · ${s.info.manufacturer} ${s.info.model} (${s.info.marketName.ifBlank { "-" }})\n" +
            "${s.selfTest.lines.count { it.mark == TestMark.OK }} réussi(s), ${s.selfTest.warnings} à regarder, ${s.selfTest.failures} échec(s)\n" +
            s.selfTest.lines.joinToString("\n") { it.text } +
            (if (selfLaunchDetails.isBlank()) "" else "\n\nDétail des lancements ratés :\n$selfLaunchDetails")
    }

    private fun saveSelfTest() { runCatching { File(getApplication<Application>().filesDir, "last_selftest.log").writeText(selfTestReport()) } }

    fun sendSelfTest(note: String) {
        val st = _ui.value.selfTest
        if (st.stage != 4 || st.sending) return
        _ui.update { it.copy(selfTest = it.selfTest.copy(sending = true, sent = null)) }
        viewModelScope.launch {
            val s = _ui.value
            val title = "Auto-test ${s.info.marketName.ifBlank { s.info.model }} · ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.FRANCE).format(java.util.Date())}"
            val msg = when (val r = DiagnosticUploader(client, prefs.githubToken).send(title, note, selfTestReport(), selfCaptures)) {
                is DiagnosticUploader.Result.Sent -> "Envoyé : diagnostic n° ${r.number}. Dis simplement « fait » à Claude."
                is DiagnosticUploader.Result.Failed -> r.message
            }
            _ui.update { it.copy(selfTest = it.selfTest.copy(sending = false, sent = msg)) }
        }
    }

    // --- Diagnostic -----------------------------------------------------------------------------
    fun runDiagnostic() {
        if (_ui.value.diagRunning || job?.isActive == true || !requireReady()) return
        _ui.update { it.copy(diagRunning = true, diagProgress = 0f, diagItem = null, diagReport = null) }
        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val s = _ui.value
                val entries = catalogRepo.load().entries.filter { it.installable }
                val apps = entries.map { DiagApp(it.name, it.packageCandidates) }
                    .filter { a -> a.packages.any { versionOf(listOf(it)) != null } }
                val me = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
                val header = buildString {
                    appendLine("Odin Setup v$me · ${java.util.Date()}")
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
                    appendLine(runCatching { File(ctx.filesDir, "last_import.log").readText().lines().takeLast(60).joinToString("\n") }.getOrDefault("(aucun import enregistré)"))
                    val reapply = File(ctx.filesDir, "last_reapply.log")
                    appendLine("--- Dernier « Réappliquer les réglages » (" + (if (reapply.exists())
                        "du " + java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.FRANCE).format(java.util.Date(reapply.lastModified())) else "jamais lancé") + ") ---")
                    if (reapply.exists()) appendLine(runCatching { reapply.readText() }.getOrDefault(""))
                    appendLine("--- Jaquettes : ${s.covers.size} rapprochée(s) sur ${s.library.size} jeu(x), ${s.coverUrls.size} via SteamGridDB (clé ${if (prefs.steamGridKey.isBlank()) "absente" else "présente"}" +
                        (if (steamGrid.lastError.isNotBlank()) ", ${steamGrid.lastError}" else "") + "), $coverErrors image(s) en échec" +
                        (if (lastCoverError.isNotBlank()) " · dernière erreur : $lastCoverError" else "") + " ---")
                    appendLine("--- Reconnaissance par contenu : ${identifier.summary} ---")
                    appendLine("--- Disques : ${discIdentifier.summary} ---")
                    appendLine("--- Analyse des ROMs : ${s.romChecks.values.count { it is app.odinsetup.library.RomCheck.Ok }} conforme(s), " +
                        "${s.romChecks.values.count { it is app.odinsetup.library.RomCheck.Unknown }} inconnue(s), ${s.romChecks.values.count { it is app.odinsetup.library.RomCheck.Broken }} abîmée(s) ---")
                    appendLine("--- Peanuts Native : ${s.peanutsListSize} jeu(x) dans la liste officielle, ${s.peanutsBadges.size} jeu(x) Switch évalué(s) (" +
                        "${s.peanutsBadges.values.count { it is app.odinsetup.library.PeanutsBadge.Native }} natif, ${s.peanutsBadges.values.count { it is app.odinsetup.library.PeanutsBadge.NeedsUpdate }} MàJ à vérifier) ---")
                    val selfTest = File(ctx.filesDir, "last_selftest.log")
                    if (selfTest.exists()) {
                        appendLine("--- Dernier auto-test (" + java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.FRANCE).format(java.util.Date(selfTest.lastModified())) + ") ---")
                        appendLine(runCatching { selfTest.readText().take(6000) }.getOrDefault(""))
                    }
                    val coreTest = File(ctx.filesDir, "last_core_test.log")
                    if (coreTest.exists()) {
                        appendLine("--- Dernier test des cœurs RetroArch ---")
                        appendLine(runCatching { coreTest.readText().take(5000) }.getOrDefault(""))
                    }
                    val upd = shizuku.exec("cat /data/local/tmp/odinsetup-update.log 2>/dev/null").output.trim()
                    if (upd.isNotEmpty()) { appendLine("--- Dernière mise à jour de l'appli ---"); appendLine(upd.take(2000)) }
                    appendLine("--- Mode console (front-end 2.5D) ---")
                    appendLine("Mode : " + (if (prefs.frontEnd) "console" else "liste"))
                    val parSysteme = s.library.groupBy { it.system }
                    appendLine("Consoles affichées : ${parSysteme.size} · jeux : ${s.library.size}")
                    parSysteme.entries.sortedBy { it.key }.forEach { (k, v) ->
                        appendLine("  $k : ${v.size} jeu(x), support ${app.odinsetup.library.LibrarySystems.media(k)}, jaquettes ${v.count { g -> s.covers[g.path] != null || s.coverUrls[g.path] != null }}/${v.size}")
                    }
                    val (ssSupports, ssVideos, ssBytes) = supportDl.usage()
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
                    appendLine("Listes : ${s.ports.size} port(s), ${s.mods.size} source(s) de mods, ${s.emulators.size} appli(s) au catalogue" + (s.catalogAt?.let { ", relu le " + java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.FRANCE).format(java.util.Date(it)) } ?: ", copie livrée avec l'appli"))
                    val ssCons = File(ctx.filesDir, "supports_ss/consoles.txt")
                    if (ssCons.exists()) { appendLine("Photos de consoles (dernier téléchargement) :"); appendLine(runCatching { ssCons.readText().take(2500) }.getOrDefault("")) }
                    appendLine("Photos de consoles affichées : ${s.consolePhotos.keys.sorted().joinToString(",").ifEmpty { "aucune" }}")
                    val ssTrace = File(ctx.filesDir, "supports_ss/trace.txt")
                    if (ssTrace.exists()) { appendLine("Jeux sans support au dernier passage (étapes, sans nom de jeu) :"); appendLine(runCatching { ssTrace.readText().take(3000) }.getOrDefault("")) }
                    val fe = File(ctx.filesDir, "frontend.log")
                    if (fe.exists()) { appendLine("Dernières actions :"); appendLine(runCatching { fe.readText().takeLast(1500) }.getOrDefault("")) }
                    val launch = File(ctx.filesDir, "last_launch.log")
                    if (launch.exists()) {
                        appendLine("--- Dernier lancement depuis Ma Bibliothèque ---")
                        appendLine(runCatching { launch.readText() }.getOrDefault(""))
                    }
                    val otherRoms = "${s.gamingRoot}/Roms"
                    if (otherRoms != s.romsRoot) {
                        appendLine("--- Autre dossier de jeux : $otherRoms (fichiers par sous-dossier) ---")
                        appendLine(shizuku.exec("cd ${app.odinsetup.booster.Cmd.quote(otherRoms)} 2>/dev/null && for d in */; do echo \"\$d \$(find \"\$d\" -type f | wc -l)\"; done").output.ifBlank { "(absent ou vide)" })
                    }
                    appendLine("--- Erreurs récentes (Émulateurs / Mes applis) ---")
                    appendLine(app.odinsetup.catalog.RecentErrors.snapshot().joinToString("\n").ifBlank { "(aucune depuis l'ouverture de l'appli)" })
                    val setupLog = File(ctx.filesDir, "last_setup.log")
                    val logDate = if (s.log.isNotEmpty()) "session en cours" else if (setupLog.exists())
                        "du " + java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.FRANCE).format(java.util.Date(setupLog.lastModified())) else "aucun"
                    appendLine("--- Dernier journal d'installation ($logDate" + (if (s.dryRun) ", mode test activé" else "") + ") ---")
                    if (s.log.isNotEmpty()) s.log.takeLast(120).forEach { appendLine((if (it.error) "[ERREUR] " else "") + it.text) }
                    else appendLine(runCatching { File(ctx.filesDir, "last_setup.log").readText().lines().takeLast(120).joinToString("\n") }.getOrDefault("(aucun journal enregistré)"))
                }
                val profile = ProfileBuilder.build(s.choices, romsRoot = s.romsRoot, biosRoot = s.biosRoot, folderNames = s.destFolders)
                val report = DiagnosticsCollector(shizuku).run(header, apps, profile, s.romsRoot, s.biosRoot, footer) { f, item ->
                    _ui.update { it.copy(diagProgress = f, diagItem = item) }
                }
                _ui.update { it.copy(diagReport = report) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(diagReport = "Diagnostic impossible : ${e.message}") }
            } finally {
                _ui.update { it.copy(diagRunning = false, diagProgress = null, diagItem = null) }
            }
        }
    }

    // --- ROMs ---------------------------------------------------------------------------------
    private fun organizer(s: AppUi = _ui.value) = RomOrganizer(shizuku, s.romsRoot, s.biosRoot, journal)

    fun scanRoms() {
        if (!requireReady() || _ui.value.romBusy != null) return
        val s = _ui.value
        _ui.update { it.copy(romBusy = "Recherche…", romPlan = null, romReport = emptyList()) }
        viewModelScope.launch {
            try {
                refreshDestFolders()
                val plan = organizer(s).plan(s.scanRoots) { msg, f -> _ui.update { it.copy(romBusy = msg, romBusyFraction = f) } }
                val choices = plan.items.filter { !it.isBios && it.companionOf == null }.associate { it.path to it.system }
                _ui.update { it.copy(romPlan = plan, romChoices = choices) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(romReport = listOf(LogLine("Analyse impossible : ${e.message}", true))) }
            } finally {
                _ui.update { it.copy(romBusy = null, romBusyFraction = null) }
            }
        }
    }

    fun setRomChoice(path: String, system: String?) = _ui.update { it.copy(romChoices = it.romChoices + (path to system)) }

    fun pendingMoves(): List<PlannedMove> {
        val s = _ui.value
        val plan = s.romPlan ?: return emptyList()
        return organizer(s).moves(plan, s.romChoices, s.destFolders)
    }

    fun confirmRomMove() {
        val s = _ui.value
        if (s.romPlan == null || !requireReady() || s.romBusy != null) return
        val moves = pendingMoves()
        viewModelScope.launch {
            try {
                journal.addRomRoot(s.romsRoot)
                val rep = organizer(s).execute(moves, confirmed = true) { i, n -> _ui.update { it.copy(romBusy = "Déplacement $i / $n…", romBusyFraction = if (n == 0) 1f else i / n.toFloat()) } }
                _ui.update { it.copy(romPlan = null, romReport = rep.map { r -> LogLine(r, r.startsWith("échec")) }) }
            } finally {
                _ui.update { it.copy(romBusy = null, romBusyFraction = null) }
            }
        }
    }

    fun dismissRomPlan() = _ui.update { it.copy(romPlan = null, romReport = listOf(LogLine("Tri des ROMs : rien déplacé.", false))) }

    fun undoRomMove() {
        if (!requireReady()) return
        viewModelScope.launch {
            val rep = organizer().undo()
            _ui.update { it.copy(romReport = rep.map { r -> LogLine(r, r.startsWith("échec")) }.ifEmpty { listOf(LogLine("Rien à annuler.", false)) }) }
        }
    }
}

private fun readMap(prefs: Prefs, key: String): Map<String, String> =
    prefs.lines(key).mapNotNull { l -> val i = l.indexOf('\t'); if (i <= 0) null else l.substring(0, i) to l.substring(i + 1) }.toMap()

private fun readHistory(prefs: Prefs): List<HistoryLine> = prefs.lines("history").mapNotNull { l ->
    val f = l.split('\t', limit = 3)
    if (f.size < 3) null else f[0].toLongOrNull()?.let { HistoryLine(it, f[2], f[1] == "1") }
}

private fun readFollowed(prefs: Prefs): List<Followed> = prefs.lines("followed").mapNotNull { l ->
    val f = l.split('\t')
    if (f.size < 4) null else Followed(f[0], f[1], f[2], f[3].toLongOrNull() ?: 0L)
}

/** Empreinte CRC32 d'un fichier, lue par morceaux. */
private fun crcOfFile(f: File): Long = runCatching {
    val crc = java.util.zip.CRC32()
    f.inputStream().use { input -> val buf = ByteArray(1 shl 16); while (true) { val n = input.read(buf); if (n < 0) break; crc.update(buf, 0, n) } }
    crc.value
}.getOrDefault(-1L)
