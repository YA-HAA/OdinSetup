package app.odinsetup.autosetup

enum class AspectChoice(val label: String) { ORIGINAL_4_3("Original (4:3 fidèle)"), STRETCH_16_9("Étiré (plein écran 16:9)") }
enum class ConfirmButton(val label: String) { SOUTH("Sud (style Xbox, recommandé Android)"), EAST("Est (style Nintendo)") }
enum class ShaderChoice(val label: String, val presetPath: String?) {
    NONE("Aucun", null),
    LCD_GRID("LCD Grid GBA", "handheld/lcd-grid-v2.slangp"),
    CRT_GEOM("CRT-Geom", "crt/crt-geom.slangp"),
    XBRZ("xBRZ", "xbrz/xbrz-freescale.slangp"),
}
/** Résolution interne des consoles 3D : HIGH est le réglage d'origine (PS2 et GameCube en 3×), LOW l'allège (2×), MAX le pousse (4×). */
enum class UpscaleLevel { HIGH, LOW, MAX }

/**
 * Résolution interne des consoles 3D émulées par RetroArch (N64). Les consoles 2D n'ont rien à upscaler :
 * pour elles, voir [ShaderChoice] et la mise à l'échelle entière.
 */
enum class RetroUpscale(val label: String, val n64_43: String?, val n64_169: String?) {
    NATIVE("Natif (le plus fluide)", null, null),
    X2("2x (960p)", "1280x960", "1280x720"),
    FHD("1080p", "1440x1080", "1920x1080"),
    X4("4x (1440p, très gourmand)", "2560x1920", "2560x1440"),
}
enum class MenuTheme(val label: String, val driver: String) { GLUI("Mobile (tactile, comme sur téléphone)", "glui"), OZONE("Ozone (colonnes modernes)", "ozone"), XMB("XMB (barre horizontale PSP/PS3)", "xmb") }

data class SetupChoices(
    val aspect: AspectChoice = AspectChoice.ORIGINAL_4_3,
    val confirm: ConfirmButton = ConfirmButton.SOUTH,
    val shader: ShaderChoice = ShaderChoice.NONE,
    val upscale: UpscaleLevel = UpscaleLevel.HIGH,
    /** true = laisser les boutons tactiles des émulateurs (téléphone sans manette). */
    val touchOverlays: Boolean = false,
    val menuTheme: MenuTheme = MenuTheme.OZONE,
    val retroUpscale: RetroUpscale = RetroUpscale.FHD,
    /** Pixels nets : agrandissement en multiples entiers (petites bandes noires possibles). */
    val integerScale: Boolean = false,
    /**
     * Vrai 16:9 pour les jeux 3D (PS1, PS2, GameCube/Wii, Dreamcast) : l'émulateur calcule une image plus large
     * au lieu d'étirer l'image 4:3. Les objets gardent leurs proportions. Quelques jeux affichent des défauts sur les bords.
     */
    val widescreen3d: Boolean = true,
    /** Image 2D étirée : lissage léger pour éviter des pixels de tailles irrégulières. */
    val smoothStretch: Boolean = true,
)

/** Applique les choix de l'utilisateur et du profil matériel au profil de base. */
object ProfileBuilder {
    private val lowOverrides = mapOf(
        "NetherSX2|upscale_multiplier" to "2",
        "Dolphin|InternalResolution" to "2",
        "DuckStation|ResolutionScale" to "2",
        "PPSSPP|InternalResolution" to "2",
        "Azahar|resolution_factor" to "2",
        "Flycast|rend.Resolution" to "720",
    )

    /** Profil « Max » : un cran au-dessus du réglage d'origine, pour un appareil puissant branché sur secteur. */
    private val maxOverrides = mapOf(
        "NetherSX2|upscale_multiplier" to "4",
        "Dolphin|InternalResolution" to "4",
        "PPSSPP|InternalResolution" to "5",
        "Azahar|resolution_factor" to "5",
        "Flycast|rend.Resolution" to "1440",
    )

    /**
     * Remplace les chemins par défaut par ceux choisis : [romsRoot] (ex. /storage/emulated/0/Roms ou la microSD),
     * [biosRoot], et le vrai nom des sous-dossiers existants ([folderNames] : « gb » → « Gb »).
     */
    fun remap(value: String, romsRoot: String, biosRoot: String, folderNames: Map<String, String> = emptyMap()): String {
        var v = value
        for ((key, name) in folderNames) {
            v = v.replace(Regex(Regex.escape("${ConfigProfiles.ROMS}/$key") + "(?=[\"/]|$)"), Regex.escapeReplacement("$romsRoot/$name"))
        }
        return v.replace(ConfigProfiles.ROMS, romsRoot).replace(ConfigProfiles.BIOS, biosRoot)
    }

    fun build(
        c: SetupChoices,
        base: List<ConfigTarget> = ConfigProfiles.odin2Portal,
        romsRoot: String = ConfigProfiles.ROMS,
        biosRoot: String = ConfigProfiles.BIOS,
        folderNames: Map<String, String> = emptyMap(),
    ): List<ConfigTarget> = (buildRaw(c, base) + retroCoreTargets(c)).map { t ->
        t.copy(edits = t.edits.map { it.copy(value = remap(it.value, romsRoot, biosRoot, folderNames)) })
    }

    private fun buildRaw(c: SetupChoices, base: List<ConfigTarget>): List<ConfigTarget> =
        base.map { t ->
            val id = t.name.substringBefore(' ')
            var edits = t.edits.map { e ->
                val v = when (c.upscale) { UpscaleLevel.LOW -> lowOverrides["$id|${e.key}"]; UpscaleLevel.MAX -> maxOverrides["$id|${e.key}"]; UpscaleLevel.HIGH -> null }
                if (v != null) e.copy(value = v) else e
            }
            when (id) {
                "RetroArch" -> {
                    edits = edits.filter { it.key != "input_overlay_enable" && it.key != "menu_driver" } + retroArchExtras(c)
                }
                "NetherSX2" -> {
                    edits = edits.filter { it.key != "EnableWideScreenPatches" } +
                        Edit("EmuCore", "EnableWideScreenPatches", c.widescreen3d.toString()) +
                        Edit(
                            "EmuCore/GS", "AspectRatio",
                            when { c.widescreen3d -> "16:9"; c.aspect == AspectChoice.STRETCH_16_9 -> "Stretch"; else -> "4:3" },
                            verified = false,
                        )
                }
                "Dolphin" -> if (t.name.contains("vidéo")) {
                    // AspectRatio : 1 = 16:9 forcé, 2 = 4:3 forcé, 3 = étiré
                    edits = edits + Edit(
                        "Settings", "AspectRatio",
                        when { c.widescreen3d -> "1"; c.aspect == AspectChoice.STRETCH_16_9 -> "3"; else -> "2" }, verified = false,
                    ) + Edit("Settings", "wideScreenHack", if (c.widescreen3d) "True" else "False", verified = false)
                }
                "DuckStation" -> edits = edits +
                    Edit("GPU", "WidescreenHack", c.widescreen3d.toString(), verified = false) +
                    Edit("Display", "AspectRatio", when { c.widescreen3d -> "16:9"; c.aspect == AspectChoice.STRETCH_16_9 -> "Stretch To Fill"; else -> "4:3" }, verified = false)
                "Flycast" -> edits = edits.filter { it.key != "rend.WideScreen" } +
                    Edit("config", "rend.WideScreen", if (c.widescreen3d) "yes" else "no", verified = false)
            }
            t.copy(edits = edits)
        }

    private val raConfigDirs = listOf(
        "${ConfigProfiles.RETROARCH_DIR}/config",
        "/sdcard/Android/data/com.retroarch.aarch64/files/config",
        "/sdcard/Android/data/com.retroarch/files/config",
    )

    /** Fichiers d'options par cœur (.opt), créés s'ils n'existent pas encore. */
    fun retroCoreTargets(c: SetupChoices): List<ConfigTarget> {
        val n43 = c.retroUpscale.n64_43 ?: "640x480"
        val n169 = c.retroUpscale.n64_169 ?: "960x540"
        return listOf(
            ConfigTarget(
                "RetroArch : N64 (Mupen64Plus-Next)", listOf("com.retroarch.aarch64", "com.retroarch"),
                raConfigDirs.map { "$it/Mupen64Plus-Next/Mupen64Plus-Next.opt" },
                "${ConfigProfiles.RETROARCH_DIR}/config/Mupen64Plus-Next/Mupen64Plus-Next.opt",
                listOf(
                    Edit(null, "mupen64plus-43screensize", "\"$n43\""),
                    Edit(null, "mupen64plus-169screensize", "\"$n169\""),
                ),
            ),
        )
    }

    private fun retroArchExtras(c: SetupChoices): List<Edit> = buildList {
        add(Edit(null, "video_scale_integer", "\"${c.integerScale}\"", verified = false))
        add(Edit(null, "video_smooth", "\"${c.aspect == AspectChoice.STRETCH_16_9 && c.smoothStretch && !c.integerScale}\"", verified = false))
        add(Edit(null, "menu_driver", "\"${c.menuTheme.driver}\""))
        add(Edit(null, "input_overlay_enable", "\"${c.touchOverlays}\""))
        add(Edit(null, "aspect_ratio_index", if (c.aspect == AspectChoice.STRETCH_16_9) "\"1\"" else "\"0\"", verified = false))
        add(Edit(null, "menu_swap_ok_cancel_buttons", "\"${c.confirm == ConfirmButton.EAST}\"", verified = false))
        val preset = c.shader.presetPath
        add(Edit(null, "video_shader_enable", "\"${preset != null}\"", verified = false))
        if (preset != null) {
            add(Edit(null, "video_shader", "\"${ConfigProfiles.RETROARCH_DIR}/shaders/shaders_slang/$preset\"", verified = false))
        }
    }
}
