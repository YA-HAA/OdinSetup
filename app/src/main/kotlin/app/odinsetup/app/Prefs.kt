package app.odinsetup.app

import android.content.Context
import app.odinsetup.autosetup.AspectChoice
import app.odinsetup.autosetup.ConfirmButton
import app.odinsetup.autosetup.MenuTheme
import app.odinsetup.autosetup.ShaderChoice
import app.odinsetup.autosetup.TurnipFetcher

/** Partage le fichier « odinsetup » avec le catalogue (clé github_token). */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("odinsetup", 0)

    private inline fun <reified E : Enum<E>> enum(key: String, def: E): E =
        p.getString(key, null)?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: def

    var controlMode: ControlMode
        get() = enum("control_mode", ControlMode.AUTO)
        set(v) { p.edit().putString("control_mode", v.name).apply() }
    var aspect: AspectChoice
        get() = enum("aspect", AspectChoice.ORIGINAL_4_3)
        set(v) { p.edit().putString("aspect", v.name).apply() }
    var confirm: ConfirmButton
        get() = enum("confirm", ConfirmButton.SOUTH)
        set(v) { p.edit().putString("confirm", v.name).apply() }
    var shader: ShaderChoice
        get() = enum("shader", ShaderChoice.NONE)
        set(v) { p.edit().putString("shader", v.name).apply() }
    /** Vrai sans manette intégrée (téléphone) : le menu RetroArch tactile y est plus pratique que le menu « console ». */
    val isPhone: Boolean = runCatching {
        android.view.InputDevice.getDeviceIds().none { id ->
            val d = android.view.InputDevice.getDevice(id) ?: return@none false
            val pad = d.sources and android.view.InputDevice.SOURCE_GAMEPAD == android.view.InputDevice.SOURCE_GAMEPAD
            // Faux « gamepads » des surcouches constructeur (ex. « uinput-xiaomi » de HyperOS, lecteur d'empreinte).
            val n = d.name.orEmpty().lowercase()
            val fake = n.startsWith("uinput") || "virtual" in n || "fingerprint" in n || "gpio" in n
            pad && !fake && !d.isVirtual && !d.isExternal
        }
    }.getOrDefault(false)

    init {
        Reco.phone = isPhone
        // Une fois : l'ancien réglage par défaut (Ozone) devient le menu mobile sur téléphone. Un choix fait ensuite est gardé.
        if (!p.getBoolean("menu_theme_auto_v2", false)) {
            p.edit().apply { if (isPhone) putString("menu_theme", MenuTheme.GLUI.name) }.putBoolean("menu_theme_auto_v2", true).apply()
        }
    }

    /** Style de « Ma Bibliothèque » : supports réels (cartouches/disques) ou verre. */
    var glassStyle: Boolean
        get() = p.getBoolean("front_glass", false)
        set(v) { p.edit().putBoolean("front_glass", v).apply() }
    /** Vue de l'étagère : « carousel », « grid » ou « list ». */
    var frontView: String
        get() = p.getString("front_view", "carousel") ?: "carousel"
        set(v) { p.edit().putString("front_view", v).apply() }
    /** Fond d'ambiance : « none », « buttons », « logo » ou « mix ». */
    var frontBg: String
        get() = p.getString("front_bg", "mix") ?: "mix"
        set(v) { p.edit().putString("front_bg", v).apply() }
    /** Dossier (relatif au stockage) des images de supports scannées (Skraper, ES-DE…). */
    var supportsDir: String
        get() = p.getString("supports_dir", "OdinSetup/Supports") ?: "OdinSetup/Supports"
        set(v) { p.edit().putString("supports_dir", v).apply() }
    var menuTheme: MenuTheme
        get() = enum("menu_theme", if (isPhone) MenuTheme.GLUI else MenuTheme.OZONE)
        set(v) { p.edit().putString("menu_theme", v.name).apply() }
    var romsRootOverride: String?
        get() = p.getString("roms_root", null)
        set(v) { p.edit().apply { if (v == null) remove("roms_root") else putString("roms_root", v) }.apply() }
    var storageBase: String?
        get() = p.getString("storage_base", null)
        set(v) { p.edit().apply { if (v == null) remove("storage_base") else putString("storage_base", v) }.apply() }
    fun learnedPackages(): Map<String, String> = p.all.filterKeys { it.startsWith("pkg_") }.mapKeys { it.key.removePrefix("pkg_") }.mapValues { it.value.toString() }
    fun saveLearnedPackage(id: String, pkg: String) { p.edit().putString("pkg_$id", pkg).apply() }
    var restoreUrl: String
        get() = p.getString("restore_url", "") ?: ""
        set(v) { p.edit().putString("restore_url", v).apply() }
    var lanHost: String
        get() = p.getString("lan_host", "") ?: ""
        set(v) { p.edit().putString("lan_host", v).apply() }
    var manualProfileId: String?
        get() = p.getString("profile_id", null)
        set(v) { p.edit().putString("profile_id", v).apply() }
    /** null = suit la valeur par défaut du profil. */
    var allowDebloat: Boolean?
        get() = if (p.contains("allow_debloat")) p.getBoolean("allow_debloat", false) else null
        set(v) { p.edit().apply { if (v == null) remove("allow_debloat") else putBoolean("allow_debloat", v) }.apply() }
    var applyUnverified: Boolean
        get() = p.getBoolean("apply_unverified", true)
        set(v) { p.edit().putBoolean("apply_unverified", v).apply() }
    var sharedCoresDir: Boolean
        get() = p.getBoolean("shared_cores_dir", false)
        set(v) { p.edit().putBoolean("shared_cores_dir", v).apply() }
    /** Vrai dès que la bibliothèque a trouvé des jeux : l'appli s'ouvre alors dessus. */
    var startOnLibrary: Boolean
        get() = p.getBoolean("start_on_library", false)
        set(v) { p.edit().putBoolean("start_on_library", v).apply() }
    /** Clé API SteamGridDB de l'utilisateur (jaquettes des jeux sans jaquette libretro). */
    var steamGridKey: String
        get() = p.getString("steamgrid_key", "").orEmpty()
        set(v) { p.edit().putString("steamgrid_key", v.trim()).apply() }
    /** Écran d'accueil de la bibliothèque déjà vu (nombre de jeux trouvés, choix des images). */
    var libraryWelcomed: Boolean
        get() = p.getBoolean("library_welcomed", false)
        set(v) { p.edit().putBoolean("library_welcomed", v).apply() }
    /** Types d'images à télécharger depuis ScreenScraper. */
    var dlSupports: Boolean
        get() = p.getBoolean("dl_supports", true)
        set(v) { p.edit().putBoolean("dl_supports", v).apply() }
    var dlConsoles: Boolean
        get() = p.getBoolean("dl_consoles", true)
        set(v) { p.edit().putBoolean("dl_consoles", v).apply() }
    /** Profil de puissance choisi (« eco », « equilibre », « max ») ; vide : celui de l'appareil. */
    var powerProfile: String
        get() = p.getString("power_profile", "").orEmpty()
        set(v) { p.edit().putString("power_profile", v).apply() }
    /** Mode Salon : « auto » (écran ou manette branché), « on », « off ». */
    var salonMode: String
        get() = p.getString("salon_mode", "auto").orEmpty()
        set(v) { p.edit().putString("salon_mode", v).apply() }
    /** Couleurs de l'interface (nom du thème). */
    var theme: String
        get() = p.getString("theme", "Ambre").orEmpty()
        set(v) { p.edit().putString("theme", v).apply() }
    /** Garder, avant chaque mise à jour d'une appli, la version installée pour pouvoir y revenir. */
    var keepPrevious: Boolean
        get() = p.getBoolean("keep_previous", true)
        set(v) { p.edit().putBoolean("keep_previous", v).apply() }
    /** Texte libre sur plusieurs lignes : dépôts suivis, historique, homebrew installés, copies patchées, mises à jour ignorées. */
    fun lines(key: String): List<String> = p.getString(key, "").orEmpty().lineSequence().filter { it.isNotBlank() }.toList()
    fun setLines(key: String, v: List<String>) { p.edit().putString(key, v.joinToString("\n")).apply() }
    /** Garder aussi la fiche de chaque jeu (année, genre, joueurs, note, résumé). */
    var dlInfos: Boolean
        get() = p.getBoolean("dl_infos", true)
        set(v) { p.edit().putBoolean("dl_infos", v).apply() }
    var dlTitles: Boolean
        get() = p.getBoolean("dl_titles", true)
        set(v) { p.edit().putBoolean("dl_titles", v).apply() }
    /** Télécharger aussi les vidéos d'aperçu des jeux depuis ScreenScraper. */
    var dlVideos: Boolean
        get() = p.getBoolean("dl_videos", false)
        set(v) { p.edit().putBoolean("dl_videos", v).apply() }
    /** Vidéos d'aperçu dans la bibliothèque : « off » (aucune), « mute » (sans le son) ou « sound » (avec le son). */
    var previewMode: String
        get() = p.getString("preview_mode", "mute") ?: "mute"
        set(v) { p.edit().putString("preview_mode", v).apply() }
    /** Musique d'ambiance par console (fichiers fournis par l'utilisateur dans OdinSetup/Musique). */
    var musicOn: Boolean
        get() = p.getBoolean("music_on", true)
        set(v) { p.edit().putBoolean("music_on", v).apply() }
    /** Lecture directe des fichiers du stockage (accès « tous les fichiers » accordé par Shizuku) ; coupée, tout passe par Shizuku. */
    var directFiles: Boolean
        get() = p.getBoolean("direct_files", true)
        set(v) { p.edit().putBoolean("direct_files", v).apply() }
    /** Fermer l'émulateur du jeu quitté quand on revient dans l'appli. Coupé par défaut : une partie non sauvegardée dans le jeu serait perdue. */
    var closeOnReturn: Boolean
        get() = p.getBoolean("close_on_return", false)
        set(v) { p.edit().putBoolean("close_on_return", v).apply() }
    /** Jeux favoris (chemins). */
    var favorites: Set<String>
        get() = p.getStringSet("favorites", emptySet()).orEmpty().toSet()
        set(v) { p.edit().putStringSet("favorites", v).apply() }
    private fun readCounts(key: String): Map<String, Long> = p.getString(key, "").orEmpty().lineSequence()
        .mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { (k, v) -> v.toLongOrNull()?.let { k to it } } }.toMap()
    private fun writeCounts(key: String, v: Map<String, Long>) = p.edit().putString(key, v.entries.joinToString("\n") { it.key + "\t" + it.value }).apply()
    /** Temps de jeu par jeu : chemin → secondes. */
    var playTotals: Map<String, Long>
        get() = readCounts("play_totals")
        set(v) = writeCounts("play_totals", v)
    /** Temps de jeu par jour : date (AAAA-MM-JJ) → secondes. */
    var playDays: Map<String, Long>
        get() = readCounts("play_days")
        set(v) = writeCounts("play_days", v)
    /** Nombre de parties par jeu, et date de la dernière (secondes depuis 1970). */
    var playCounts: Map<String, Long>
        get() = readCounts("play_counts")
        set(v) = writeCounts("play_counts", v)
    var playLast: Map<String, Long>
        get() = readCounts("play_last")
        set(v) = writeCounts("play_last", v)
    /** Jeux marqués « terminé » (chemins). */
    var finished: Set<String>
        get() = p.getStringSet("finished", emptySet()).orEmpty().toSet()
        set(v) { p.edit().putStringSet("finished", v).apply() }
    /** Collections de l'utilisateur : une par ligne, le nom puis les chemins des jeux, séparés par des tabulations. */
    var collections: Map<String, List<String>>
        get() = p.getString("collections", "").orEmpty().lineSequence().filter { it.isNotBlank() }.associate { l -> l.split('\t').let { it[0] to it.drop(1) } }
        set(v) { p.edit().putString("collections", v.entries.joinToString("\n") { (listOf(it.key) + it.value).joinToString("\t") }).apply() }
    /** Derniers jeux lancés, du plus récent au plus ancien (chemins, un par ligne). */
    var recents: List<String>
        get() = p.getString("recents", "").orEmpty().split('\n').filter { it.isNotEmpty() }
        set(v) { p.edit().putString("recents", v.joinToString("\n")).apply() }
    /** Identifiants ScreenScraper : développeur (devid / devpassword) et compte de l'utilisateur (facultatif, plus de quota). */
    var ssDevId: String
        get() = p.getString("ss_dev_id", "").orEmpty()
        set(v) { p.edit().putString("ss_dev_id", v.trim()).apply() }
    var ssDevPass: String
        get() = p.getString("ss_dev_pass", "").orEmpty()
        set(v) { p.edit().putString("ss_dev_pass", v.trim()).apply() }
    var ssUser: String
        get() = p.getString("ss_user", "").orEmpty()
        set(v) { p.edit().putString("ss_user", v.trim()).apply() }
    var ssPass: String
        get() = p.getString("ss_pass", "").orEmpty()
        set(v) { p.edit().putString("ss_pass", v.trim()).apply() }
    /** Étapes manuelles que l'utilisateur a cochées lui-même (celles que l'appli ne sait pas vérifier). */
    var manualDone: Set<String>
        get() = p.getStringSet("manual_done", emptySet()).orEmpty().toSet()
        set(v) { p.edit().putStringSet("manual_done", v).apply() }
    /** Cœurs RetroArch dont le test de chargement a réussi. */
    var coresVerified: Set<String>
        get() = p.getStringSet("cores_verified", emptySet()).orEmpty().toSet()
        set(v) { p.edit().putStringSet("cores_verified", v).apply() }
    var coresNoGame: Set<String>
        get() = p.getStringSet("cores_nogame", emptySet()).orEmpty().toSet()
        set(v) { p.edit().putStringSet("cores_nogame", v).apply() }
    /** Tri de la liste des jeux : « nom », « temps » ou « dernier ». */
    var listSort: String
        get() = p.getString("list_sort", "nom").orEmpty().ifEmpty { "nom" }
        set(v) { p.edit().putString("list_sort", v).apply() }
    /** Jeux mis de côté (chemins) : ils restent sur l'appareil mais ne s'affichent plus nulle part, sauf dans « Mis de côté ». */
    /** Dernière recherche de nouvelles versions (millisecondes). */
    var appsCheckedAt: Long
        get() = p.getLong("apps_checked_at", 0L); set(v) { p.edit().putLong("apps_checked_at", v).apply() }

    var aside: Set<String>
        get() = p.getStringSet("aside", emptySet()).orEmpty().toSet()
        set(v) { p.edit().putStringSet("aside", v).apply() }
    /** Jeux à problème : chemin → raison (« coeur », « refus », « ferme », ou « signale » quand c'est l'utilisateur qui l'a noté). */
    var problems: Map<String, String>
        get() = p.getString("problems", "").orEmpty().lineSequence().mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        set(v) { p.edit().putString("problems", v.entries.joinToString("\n") { it.key + "\t" + it.value }).apply() }
    /**
     * Partie en cours : chemin du jeu, paquet de l'émulateur, heure de lancement et durée depuis l'allumage à ce moment-là. Gardée sur l'appareil :
     * Android ferme souvent l'appli pendant qu'on joue, et le temps de jeu était alors perdu.
     */
    var session: List<String>
        get() = lines("play_session")
        set(v) = setLines("play_session", v)
    /** Jeux encore ouverts en arrière-plan (paquet → chemin du jeu), pour la même raison. */
    var openGames: Map<String, String>
        get() = lines("open_games").mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        set(v) = setLines("open_games", v.entries.map { it.key + "\t" + it.value })
    /** Temps de jeu par jour et par jeu, sur 60 jours : « date<TAB>chemin » → secondes. */
    var playLog: Map<Pair<String, String>, Long>
        get() = lines("play_log").mapNotNull { l -> l.split('\t').takeIf { it.size == 3 }?.let { p -> p[2].toLongOrNull()?.let { (p[0] to p[1]) to it } } }.toMap()
        set(v) = setLines("play_log", v.entries.map { it.key.first + "\t" + it.key.second + "\t" + it.value })
    /** Valeur du réglage Android des notifications surgissantes à remettre après les captures ; null : rien à remettre. */
    var headsUpToRestore: String?
        get() = p.getString("heads_up_restore", null)
        set(v) { p.edit().putString("heads_up_restore", v).commit() }
    /** Nombre de fichiers compressés déjà annoncés : le bandeau ne revient que si ce nombre change. */
    var archivesSeen: Int
        get() = p.getInt("archives_seen", 0)
        set(v) { p.edit().putInt("archives_seen", v).apply() }
    /** Ma Bibliothèque en mode console (étagère 2.5D) plutôt qu'en liste. */
    var frontEnd: Boolean
        get() = p.getBoolean("front_end", true)
        set(v) { p.edit().putBoolean("front_end", v).apply() }
    var githubToken: String
        get() = p.getString("github_token", "").orEmpty()
        set(v) { p.edit().putString("github_token", v.trim()).apply() }
    var profilesUrl: String
        get() = p.getString("profiles_url", "").orEmpty()
        set(v) { p.edit().putString("profiles_url", v.trim()).apply() }
    var turnipRepo: String
        get() = p.getString("turnip_repo", TurnipFetcher.DEFAULT_REPO) ?: TurnipFetcher.DEFAULT_REPO
        set(v) { p.edit().putString("turnip_repo", v.trim()).apply() }
    var turnipRegex: String
        get() = p.getString("turnip_regex", ".*") ?: ".*"
        set(v) { p.edit().putString("turnip_regex", v).apply() }
}
