package app.odinsetup.catalog

/** Groupes d'affichage. Le pack Obtainium n'a que Emulator/Utilities/Frontend… : le classement par console est le nôtre. */
enum class ConsoleGroup(val label: String, /** Consoles de la bibliothèque que ce groupe fait tourner. */ val systems: List<String> = emptyList()) {
    PS1("PlayStation 1", listOf("psx")),
    PS2("PlayStation 2", listOf("ps2")),
    PS3("PlayStation 3", listOf("ps3")),
    PSP("PSP", listOf("psp")),
    VITA("PS Vita", listOf("psvita")),
    GC_WII("GameCube / Wii", listOf("gc", "wii")),
    WIIU("Wii U", listOf("wiiu")),
    DS("Nintendo DS", listOf("nds")),
    N3DS("Nintendo 3DS", listOf("n3ds")),
    N64("Nintendo 64", listOf("n64")),
    SWITCH("Switch", listOf("switch")),
    DREAMCAST("Dreamcast", listOf("dreamcast")),
    XBOX("Xbox / Xbox 360", listOf("xbox", "xbox360")),
    MULTI("Multi-systèmes", listOf("gb", "gbc", "gba", "nes", "snes", "megadrive", "mastersystem", "gamegear", "saturn", "pcengine", "arcade", "sega32x", "segacd")),
    PC("PC / Winlator"),
    OTHER_EMU("Autres émulateurs"),
    FRONTEND("Frontends"),
    STREAMING("Streaming"),
    PORTS("Ports natifs & Pokémon"),
    TOOLS("Outils & ports"),
    PERSO("Mes dépôts GitHub"),
}

object ConsoleMap {
    /** Classement explicite par nom de paquet (clé "id" du pack). Seuls les cas certains sont listés. */
    val byPackage: Map<String, ConsoleGroup> = mapOf(
        // PlayStation
        "com.github.stenzek.duckstation" to ConsoleGroup.PS1,
        "com.nanodata.armsx" to ConsoleGroup.PS1,           // ARMSX1
        // PC
        "com.droiddeck.launcher" to ConsoleGroup.PC,
        "app.gamenative" to ConsoleGroup.PC,
        "gamehub.lite" to ConsoleGroup.PC,
        "xyz.aethersx2.android" to ConsoleGroup.PS2,       // NetherSX2
        "xyz.aethersx2.tturnip" to ConsoleGroup.PS2,       // NetherSX2-Turnip
        "com.armsx2" to ConsoleGroup.PS2,
        "com.armsx2.nightly" to ConsoleGroup.PS2,
        "com.virtualapplications.play" to ConsoleGroup.PS2, // Play!
        "aenu.aps3e" to ConsoleGroup.PS3,
        "net.rpcsx" to ConsoleGroup.PS3,
        "com.armsx3" to ConsoleGroup.PS3,
        "org.ppsspp.ppsspp" to ConsoleGroup.PSP,
        "org.vita3k.emulator" to ConsoleGroup.VITA,
        // Nintendo
        "org.dolphinemu.dolphinemu" to ConsoleGroup.GC_WII,
        "org.dolphinemu.mmjr" to ConsoleGroup.GC_WII,
        "com.joeyos.dolphinemu" to ConsoleGroup.GC_WII,     // DolphinCS
        "info.cemu.cemu" to ConsoleGroup.WIIU,
        "info.cemu.cemu.watermelonu" to ConsoleGroup.WIIU,
        "me.magnum.melonds" to ConsoleGroup.DS,
        "me.magnum.melonds.nightly" to ConsoleGroup.DS,
        "me.magnum.melondualds" to ConsoleGroup.DS,
        "org.azahar_emu.azahar" to ConsoleGroup.N3DS,
        "org.citra.emu" to ConsoleGroup.N3DS,
        "io.github.rfandango.azahar" to ConsoleGroup.N3DS,
        "com.seedlessds.app" to ConsoleGroup.DS,
        "io.github.gopher64.gopher64" to ConsoleGroup.N64,
        "com.joeysretro.joey64" to ConsoleGroup.N64,
        "dev.eden.eden_emulator" to ConsoleGroup.SWITCH,
        "dev.eden.eden_nightly" to ConsoleGroup.SWITCH,
        "dev.igawa6.edenduo" to ConsoleGroup.SWITCH,
        "dev.lemon.lemon_emulator" to ConsoleGroup.SWITCH,
        "org.citron.citron_emu" to ConsoleGroup.SWITCH,
        // Autres
        "com.flycast.emulator" to ConsoleGroup.DREAMCAST,
        "com.izzy2lost.x1box" to ConsoleGroup.XBOX,
        "com.rfandango.haku_x" to ConsoleGroup.XBOX,
        "xendroid.compose" to ConsoleGroup.XBOX,
        "emu.x360mobile.com" to ConsoleGroup.XBOX,
        "487343354" to ConsoleGroup.MULTI,                 // RetroArch (AArch64)
        "org.scummvm.scummvm" to ConsoleGroup.MULTI,
        "com.pokedaisy.app" to ConsoleGroup.MULTI,         // GB / GBC / GBA / DS
    )

    fun groupOf(app: ObtainiumApp): ConsoleGroup =
        byPackage[app.id] ?: when {
            "Perso" in app.categories -> ConsoleGroup.PERSO
            "Ports" in app.categories -> ConsoleGroup.PORTS
            "PC Emulation" in app.categories -> ConsoleGroup.PC
            "Frontend" in app.categories -> ConsoleGroup.FRONTEND
            "Streaming" in app.categories -> ConsoleGroup.STREAMING
            "Emulator" in app.categories -> ConsoleGroup.OTHER_EMU
            else -> ConsoleGroup.TOOLS
        }

    /**
     * Preset « Pack Complet Odin 2 Portal » : un émulateur recommandé par système principal,
     * plus RetroArch et OdinTools. Choix éditorial, modifiable : ce n'est pas une donnée du pack.
     */
    val odinPortalPreset: List<String> = listOf(
        "xyz.aethersx2.android",           // PS2
        "org.dolphinemu.dolphinemu",       // GC / Wii
        "org.azahar_emu.azahar",           // 3DS
        "org.ppsspp.ppsspp",               // PSP
        "com.nanodata.armsx",              // PS1 (DuckStation n'est plus distribué hors du Play Store)
        "com.flycast.emulator",            // Dreamcast
        "org.vita3k.emulator",             // Vita
        "dev.eden.eden_emulator",          // Switch
        "me.magnum.melonds",               // DS
        "info.cemu.cemu",                  // Wii U
        "487343354",                       // RetroArch
        "de.langerhans.odintools",         // OdinTools (réglages spécifiques Odin)
    )
}
