package app.odinsetup.autosetup

import app.odinsetup.booster.PrivilegedShell

/**
 * Une étape qu'Android ne laisse pas faire à l'appli. [done] : true/false quand l'appli sait le vérifier,
 * null quand seul l'utilisateur peut le dire (case à cocher). [pkg] : appli à ouvrir pour la faire.
 */
data class ManualStep(
    val id: String, val title: String, val how: String, val pkg: String? = null, val done: Boolean? = null, val optional: Boolean = false,
    /** Avancement à l'intérieur de l'étape (ex. « 4/9 » cœurs vérifiés). */
    val sub: String? = null,
    /** Bouton de vérification propre à l'étape (« tester-coeurs »). */
    val action: String? = null,
)

/**
 * Lit le journal d'un RetroArch lancé avec un seul cœur et un petit fichier factice : « Libretro path » n'est écrit que par un cœur
 * réellement chargé (c'est lui qui interroge RetroArch). Sans cette ligne, le cœur n'est pas installé dans RetroArch.
 */
object CoreCheck {
    private val loaded = Regex("\\[ENV\\] Libretro path|Loading dynamic libretro core|Version of libretro API|Loaded libretro core", RegexOption.IGNORE_CASE)
    private val missing = Regex("Failed to open libretro core|dlopen failed|cannot open shared object|library .* not found|Could not find libretro core", RegexOption.IGNORE_CASE)
    /** true = chargé, false = absent (erreur explicite), null = rien de décisif dans le journal (compté comme non vérifié). */
    fun classify(log: String): Boolean? = when {
        missing.containsMatchIn(log) -> false
        loaded.containsMatchIn(log) -> true
        else -> null
    }
    fun coreFiles(listing: String): List<String> =
        listing.lines().map { it.trim().substringAfterLast('/') }.filter { Regex("^[a-z0-9_]+_libretro_android\\.so$").matches(it) }.distinct().sorted()
}

object ManualSteps {
    private const val D = "/sdcard/Android/data"
    const val FIRST_RUN = "config pas encore créée"

    /** Vrai si un des fichiers contient un dossier choisi dans l'émulateur (lien content://) sur une ligne correspondant à [key]. */
    private suspend fun hasPickedFolder(shell: PrivilegedShell, key: String, vararg files: String): Boolean =
        files.any { f -> (shell.exec("grep -c -E '^$key.*content://' '$f' 2>/dev/null").output.trim().toIntOrNull() ?: 0) > 0 }

    /**
     * [missingConfigs] : (nom, paquet) des émulateurs dont la config n'existe pas encore (essai à blanc de Réappliquer).
     */
    suspend fun build(
        shell: PrivilegedShell, shizukuReady: Boolean, installed: (String) -> Boolean,
        missingConfigs: List<Pair<String, String?>>, steamGridKey: Boolean, xiaomi: Boolean,
        coresVerified: Set<String> = emptySet(), coresNoGame: Set<String> = emptySet(),
    ): List<ManualStep> = buildList {
        add(ManualStep(
            "shizuku", "Démarrer Shizuku",
            "À refaire après chaque redémarrage de l'appareil : ouvre Shizuku et lance-le (débogage sans fil). Sans lui, Odin Setup ne peut rien régler.",
            "moe.shizuku.privileged.api", done = shizukuReady,
        ))
        if (!shizukuReady) return@buildList
        if (xiaomi) add(ManualStep(
            "xiaomi-usb", "Xiaomi : autoriser l'installation silencieuse",
            "Paramètres → Paramètres supplémentaires → Options pour les développeurs : active « Installer via USB » et « Débogage USB (paramètres de sécurité) ». Sinon chaque installation demande une confirmation.",
            // « Installer via USB » est lisible : l'appli coche l'étape toute seule quand l'option est active.
            done = shell.exec("getprop persist.security.adbinstall").output.trim() == "1",
            optional = true,
        ))
        for ((name, pkg) in missingConfigs) add(ManualStep(
            "premier-lancement:$name", "Ouvrir $name une première fois",
            "L'émulateur ne crée ses fichiers qu'au premier lancement. Ouvre-le jusqu'à son menu principal, ferme-le, puis touche « Réappliquer les réglages ».",
            pkg, done = false,
        ))
        val ra = listOf("com.retroarch.aarch64", "com.retroarch").firstOrNull(installed)
        if (ra != null) {
            val cores = CoreCheck.coreFiles(shell.exec("ls /storage/emulated/0/RetroArch/cores 2>/dev/null").output)
            val testable = cores.filter { it !in coresNoGame }
            val ok = testable.count { it in coresVerified }
            add(ManualStep(
                "retroarch-coeurs", "RetroArch : installer les cœurs",
                "Dans RetroArch : Charger un cœur → Installer ou restaurer un cœur → touche chaque fichier de la liste, un par un (Android réserve ce dossier à RetroArch). " +
                    "Puis touche « Tester les cœurs » : l'appli lance un vrai jeu de ta bibliothèque avec chaque cœur (environ 7 s par cœur, RetroArch s'affiche) et note ceux qui se chargent. " +
                    "Sans eux : écran noir pour GB, GBC, GBA, NES, SNES, N64, Mega Drive, Saturn, PC Engine, arcade.",
                ra,
                done = if (testable.isNotEmpty() && ok == testable.size) true else null,
                sub = if (cores.isEmpty()) "aucun cœur à installer : touche « Réappliquer les réglages »"
                else "$ok/${testable.size} cœurs vérifiés" + (if (coresNoGame.isNotEmpty()) " · ${coresNoGame.size} sans jeu pour tester" else ""),
                action = if (cores.isEmpty()) null else "tester-coeurs",
            ))
        }
        if (installed("org.dolphinemu.dolphinemu")) add(ManualStep(
            "dolphin-dossier", "Dolphin : choisir le dossier de jeux",
            "Dans Dolphin, touche le bouton « + » et choisis ton dossier GameCube (puis Wii si tu en as un). Odin Setup ne touche plus à ce choix ensuite.",
            "org.dolphinemu.dolphinemu",
            done = hasPickedFolder(shell, "ISOPath", "$D/org.dolphinemu.dolphinemu/files/Config/Dolphin.ini"),
        ))
        if (installed("com.flycast.emulator")) add(ManualStep(
            "flycast-dossier", "Flycast : choisir le dossier de jeux",
            "Dans Flycast, ouvre les préférences et ajoute ton dossier de jeux Dreamcast. Nécessaire pour lancer un jeu depuis Ma Bibliothèque.",
            "com.flycast.emulator",
            done = hasPickedFolder(shell, "Dreamcast.ContentPath", "$D/com.flycast.emulator/files/emu.cfg", "$D/com.flycast.emulator/files/data/emu.cfg"),
        ))
        add(ManualStep(
            "autres-dossiers", "Autres émulateurs : dossier de jeux",
            "Si un jeu PS1, PS2, PSP, 3DS, DS ou Switch ne démarre pas depuis Ma Bibliothèque, ouvre son émulateur et ajoute son dossier de jeux dans sa liste : Android exige que tu le choisisses toi-même.",
            optional = true,
        ))
        add(ManualStep(
            "steamgriddb", "Jaquettes Switch : clé SteamGridDB",
            "Gratuit : connecte-toi sur steamgriddb.com, Preferences → API, copie la clé et colle-la plus bas dans « Clé API SteamGridDB ».",
            done = steamGridKey, optional = true,
        ))
    }
}
