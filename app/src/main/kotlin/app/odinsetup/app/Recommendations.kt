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
        "com.github.stenzek.duckstation" to "Le plus précis pour la PS1, upscale propre.",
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

    fun isRecommendedEmu(id: String, profile: DeviceProfile?): Boolean =
        id in emulators && (id != "de.langerhans.odintools" || profile?.id == "ayn_odin2_portal")

    /** Console portable : tout. Téléphone : pas de performance fixe ni de Doze off (chauffe et batterie). */
    fun boost(profile: DeviceProfile?): BoostOptions {
        val handheld = profile?.id == "ayn_odin2_portal"
        return BoostOptions(refresh = true, animations = true, performance = handheld, doze = handheld, whitelist = true)
    }

    fun debloat(profile: DeviceProfile?) = profile?.allowDebloatDefault == true

    val aspect = AspectChoice.ORIGINAL_4_3 to "Image fidèle, sans déformation."
    val confirm = ConfirmButton.SOUTH to "Standard Android : la plupart des émulateurs l'utilisent déjà."
    val shader = ShaderChoice.NONE to "Aucun coût en performance ; à changer ensuite selon tes goûts."
    val theme = MenuTheme.OZONE to "Lisible à la manette comme au tactile."

    /** 1080p sur Snapdragon haut de gamme (écran 1080p), 2x ailleurs. */
    fun retroUpscale(profile: DeviceProfile?): Pair<RetroUpscale, String> =
        if (profile?.upscale == "low") RetroUpscale.X2 to "Bon compromis pour ce GPU."
        else RetroUpscale.FHD to "Correspond à l'écran 1080p, fluide sur Snapdragon 8 Gen 2 et plus."

    /** À faire dans chaque émulateur après l'installation (ce que l'appli ne peut pas faire à ta place). */
    val afterInstall: Map<String, String> = mapOf(
        "xyz.aethersx2.android" to "NetherSX2 : copie le BIOS PS2 (fichier scph…) dans le dossier BIOS, puis indique-le au premier lancement.",
        "com.github.stenzek.duckstation" to "DuckStation : copie le BIOS PS1 (scph5501.bin…) dans le dossier BIOS.",
        "org.dolphinemu.dolphinemu" to "Dolphin : Paramètres → Graphismes → Pilote GPU, choisis un pilote Turnip si tu en as téléchargé.",
        "dev.eden.eden_emulator" to "Eden : installe tes clés (prod.keys) et le firmware de ta Switch, puis choisis le pilote GPU.",
        "org.azahar_emu.azahar" to "Azahar : ajoute ton dossier 3DS dans la liste des jeux au premier lancement.",
        "org.vita3k.emulator" to "Vita3K : installe le firmware PS Vita depuis le menu de l'émulateur.",
        "info.cemu.cemu" to "Cemu : ajoute tes clés Wii U (keys.txt) et ton dossier de jeux.",
        "487343354" to "RetroArch : au premier lancement, autorise l'accès aux fichiers ; les cœurs sont dans Charger un cœur.",
        "me.magnum.melonds" to "melonDS : indique le dossier de jeux au premier lancement (BIOS DS facultatifs).",
        "org.ppsspp.ppsspp" to "PPSSPP : choisis ton dossier PSP au premier lancement.",
        "com.flycast.emulator" to "Flycast : copie dc_boot.bin et dc_flash.bin dans BIOS pour les jeux qui en ont besoin.",
    )
}
