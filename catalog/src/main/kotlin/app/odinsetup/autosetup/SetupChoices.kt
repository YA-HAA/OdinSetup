package app.odinsetup.autosetup

enum class AspectChoice(val label: String) { ORIGINAL_4_3("Original (4:3 fidèle)"), STRETCH_16_9("Étiré (plein écran 16:9)") }
enum class ConfirmButton(val label: String) { SOUTH("Sud (style Xbox, recommandé Android)"), EAST("Est (style Nintendo)") }
enum class ShaderChoice(val label: String, val presetPath: String?) {
    NONE("Aucun", null),
    LCD_GRID("LCD Grid GBA", "handheld/lcd-grid-v2.slangp"),
    CRT_GEOM("CRT-Geom", "crt/crt-geom.slangp"),
    XBRZ("xBRZ", "xbrz/xbrz-freescale.slangp"),
}
enum class UpscaleLevel { HIGH, LOW }
enum class MenuTheme(val label: String, val driver: String) { OZONE("Ozone (colonnes modernes)", "ozone"), XMB("XMB (barre horizontale PSP/PS3)", "xmb") }

data class SetupChoices(
    val aspect: AspectChoice = AspectChoice.ORIGINAL_4_3,
    val confirm: ConfirmButton = ConfirmButton.SOUTH,
    val shader: ShaderChoice = ShaderChoice.NONE,
    val upscale: UpscaleLevel = UpscaleLevel.HIGH,
    /** true = laisser les boutons tactiles des émulateurs (téléphone sans manette). */
    val touchOverlays: Boolean = false,
    val menuTheme: MenuTheme = MenuTheme.OZONE,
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
    ): List<ConfigTarget> = buildRaw(c, base).map { t ->
        t.copy(edits = t.edits.map { it.copy(value = remap(it.value, romsRoot, biosRoot, folderNames)) })
    }

    private fun buildRaw(c: SetupChoices, base: List<ConfigTarget>): List<ConfigTarget> =
        base.map { t ->
            val id = t.name.substringBefore(' ')
            var edits = t.edits.map { e ->
                val v = if (c.upscale == UpscaleLevel.LOW) lowOverrides["$id|${e.key}"] else null
                if (v != null) e.copy(value = v) else e
            }
            when (id) {
                "RetroArch" -> {
                    edits = edits.filter { it.key != "input_overlay_enable" && it.key != "menu_driver" } + retroArchExtras(c)
                }
                "NetherSX2" -> edits = edits + Edit(
                    "EmuCore/GS", "AspectRatio",
                    if (c.aspect == AspectChoice.STRETCH_16_9) "Stretch" else "4:3", verified = false,
                )
                "Dolphin" -> if (t.name.contains("vidéo")) edits = edits + Edit(
                    "Settings", "AspectRatio", if (c.aspect == AspectChoice.STRETCH_16_9) "3" else "2", verified = false,
                )
            }
            t.copy(edits = edits)
        }

    private fun retroArchExtras(c: SetupChoices): List<Edit> = buildList {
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
