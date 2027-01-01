package app.odinsetup.app

import app.odinsetup.autosetup.AspectChoice
import app.odinsetup.autosetup.ConfirmButton
import app.odinsetup.autosetup.MenuTheme
import app.odinsetup.autosetup.RetroUpscale
import app.odinsetup.autosetup.ShaderChoice
import app.odinsetup.booster.BoostOptions

/** Recommandations affichées à chaque étape de l'installateur (« ★ Recommandé »). */
object Reco {
    /** Émulateur conseillé par console, et pourquoi. Les autres de la même console sont des alternatives. */
    val emulators: Map<String, String> = linkedMapOf(
        "com.nanodata.armsx" to "PlayStation 1, maintenu (DuckStation n'est plus distribué hors du Play Store).",
        "xyz.aethersx2.android" to "Le plus compatible pour la PS2 sur Snapdragon.",
        "org.ppsspp.ppsspp" to "La référence PSP, très léger.",
        "org.vita3k.emulator" to "Le seul émulateur PS Vita sur Android.",
        "org.dolphinemu.dolphinemu" to "GameCube et Wii, version officielle.",
        "info.cemu.cemu" to "Wii U.",
        "me.magnum.melonds" to "Nintendo DS, gère l'écran unique et le tactile.",
        "org.azahar_emu.azahar" to "Successeur de Citra pour la 3DS.",
        "dev.eden.eden_emulator" to "Switch, fork de yuzu maintenu.",
        "com.flycast.emulator" to "Dreamcast, Naomi et Atomiswave.",
        "487343354" to "Toutes les consoles rétro (NES → N64, Game Boy, Mega Drive…) via des cœurs.",
        "de.langerhans.odintools" to "Réglages propres à l'Odin (ventilateur, profils de performance).",
    )

    /** Consoles trop lourdes pour un GPU moyen : non présélectionnées sur le profil « low ». */
    private val heavy = setOf("dev.eden.eden_emulator", "info.cemu.cemu", "org.vita3k.emulator")

    fun isRecommendedEmu(id: String, profile: DeviceProfile?): Boolean =
        id in emulators && (id != "de.langerhans.odintools" || profile?.id == "ayn_odin2_portal") &&
            !(profile?.upscale == "low" && id in heavy)

    /** « Intéressant » : bons choix pour d'autres consoles ou usages, proposés mais jamais cochés d'office. */
    val optional: Map<String, String> = linkedMapOf(
        "aenu.aps3e" to "PS3 : le plus avancé sur Android, mais seulement pour les jeux légers.",
        "com.izzy2lost.x1box" to "Xbox originale (Halo, Fable…).",
        "xendroid.compose" to "Xbox 360 : expérimental, peu de jeux jouables.",
        "extra.peanutsnative" to "Jeux Switch recompilés en natif, sans émulation. Expérimental : liste de jeux limitée, Android 13+, Snapdragon, 12 Go de RAM. Tes propres clés, firmware et jeux.",
        "com.droiddeck.launcher" to "Ta bibliothèque Steam en local, interface type Steam Deck (Proton). Très gourmand en stockage.",
        "app.gamenative" to "Jeux PC (Steam, GOG) via une couche de compatibilité.",
        "org.scummvm.scummvm" to "Jeux d'aventure point & click (Monkey Island, Broken Sword…).",
        "it.ottaviomiele.chd" to "Convertit tes .iso/.bin en .chd : beaucoup moins de place, mêmes jeux.",
        "com.github.catfriend1.syncthingfork" to "Synchronise tes sauvegardes entre plusieurs appareils.",
        "com.limelight" to "Joue aux jeux de ton PC en streaming sur la console.",
    )

    /** Génération Adreno d'après la puce (pour choisir le pilote Turnip). */
    fun adreno(soc: String, board: String): Int? = when (soc.uppercase()) {
        "SM8450", "SM8475" -> 730
        "SM8550" -> 740
        "SM8650" -> 750
        "SM8750" -> 830
        "SM8850" -> 840
        else -> when (board.lowercase()) { "taro" -> 730; "kalama" -> 740; "pineapple" -> 750; "sun" -> 830; else -> null }
    }

    /** Console portable : tout. Téléphone : pas de performance fixe ni de Doze off (chauffe et batterie). */
    fun boost(profile: DeviceProfile?): BoostOptions {
        val handheld = profile?.id == "ayn_odin2_portal"
        return BoostOptions(refresh = true, animations = true, performance = handheld, doze = handheld, whitelist = true)
    }

    fun debloat(profile: DeviceProfile?) = profile?.allowDebloatDefault == true

    val aspect = AspectChoice.ORIGINAL_4_3 to "Image fidèle, sans déformation."
    val confirm = ConfirmButton.SOUTH to "Standard Android : la plupart des émulateurs l'utilisent déjà."
    val shader = ShaderChoice.NONE to "Aucun coût en performance ; à changer ensuite selon tes goûts."
    /** Réglé au démarrage : téléphone (pas de manette intégrée) ou console. */
    @Volatile var phone = false
    val theme get() = if (phone) MenuTheme.GLUI to "Menu tactile, comme RetroArch sur téléphone." else MenuTheme.OZONE to "Lisible à la manette comme au tactile."

    /** 1080p sur Snapdragon haut de gamme (écran 1080p), 2x ailleurs. */
    fun retroUpscale(profile: DeviceProfile?): Pair<RetroUpscale, String> =
        if (profile?.upscale == "low") RetroUpscale.X2 to "Bon compromis pour ce GPU."
        else RetroUpscale.FHD to "Correspond à l'écran 1080p, fluide sur Snapdragon 8 Gen 2 et plus."

    /** Réglé automatiquement par l'installateur, par émulateur (affiché en ✓). */
    fun autoDone(id: String, roms: String, bios: String): List<String> = when (id) {
        "xyz.aethersx2.android" -> listOf("Vulkan + upscale", "Dossier des jeux : $roms/ps2", "Dossier BIOS : $bios", "Patchs écran large")
        "com.github.stenzek.duckstation" -> listOf("Vulkan + upscale + PGXP", "Dossier des jeux : $roms/psx", "Dossier BIOS : $bios")
        "org.dolphinemu.dolphinemu" -> listOf("Vulkan + upscale", "Dossiers des jeux : $roms/gc et $roms/wii")
        "org.ppsspp.ppsspp" -> listOf("Vulkan + upscale")
        "org.azahar_emu.azahar" -> listOf("Vulkan + upscale")
        "com.flycast.emulator" -> listOf("Dossier des jeux : $roms/dreamcast", "Écran large")
        "dev.eden.eden_emulator" -> listOf("Vulkan", "Dossier des jeux : $roms/switch")
        "487343354" -> listOf("Vulkan, thème, ratio, shader", "Dossier BIOS : $bios", "Cœurs téléchargés", "Résolution N64")
        else -> emptyList()
    }

    /** À faire dans chaque émulateur après l'installation (ce que l'appli ne peut pas faire à ta place). */
    val afterInstall: Map<String, String> = mapOf(
        "xyz.aethersx2.android" to "NetherSX2 : copie le BIOS PS2 (fichier scph…) dans le dossier BIOS, puis indique-le au premier lancement.",
        "com.github.stenzek.duckstation" to "DuckStation : copie le BIOS PS1 (scph5501.bin…) dans le dossier BIOS.",
        "com.nanodata.armsx" to "ARMSX1 : au premier lancement, choisis ton dossier BIOS (scph5501.bin…) et ton dossier PS1.",
        "org.dolphinemu.dolphinemu" to "Dolphin : Paramètres → Graphismes → Pilote GPU, choisis un pilote Turnip si tu en as téléchargé.",
        "dev.eden.eden_emulator" to "Eden : installe tes clés (prod.keys) et le firmware de ta Switch, puis choisis le pilote GPU.",
        "org.azahar_emu.azahar" to "Azahar : ajoute ton dossier 3DS dans la liste des jeux au premier lancement.",
        "org.vita3k.emulator" to "Vita3K : installe le firmware PS Vita depuis le menu de l'émulateur.",
        "info.cemu.cemu" to "Cemu : ajoute tes clés Wii U (keys.txt) et ton dossier de jeux.",
        "487343354" to "RetroArch : autorise l'accès aux fichiers, puis Charger un cœur → Installer ou restaurer un cœur → dossier RetroArch/cores (un cœur à la fois : RetroArch ne les lit pas depuis le stockage partagé).",
        "me.magnum.melonds" to "melonDS : indique le dossier de jeux au premier lancement (BIOS DS facultatifs).",
        "org.ppsspp.ppsspp" to "PPSSPP : choisis ton dossier PSP au premier lancement.",
        "com.flycast.emulator" to "Flycast : copie dc_boot.bin et dc_flash.bin dans BIOS pour les jeux qui en ont besoin.",
    )
}
