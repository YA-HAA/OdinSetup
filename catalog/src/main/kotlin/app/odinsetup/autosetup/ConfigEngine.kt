package app.odinsetup.autosetup

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import java.io.File

// ---------------------------------------------------------------------------------------------
// Édition de fichiers .ini / .cfg / .opt (port Kotlin de la logique du script .bat)
// ---------------------------------------------------------------------------------------------

object IniEditor {
    enum class Result { SAME, CHANGED, ADDED }

    /**
     * Modifie [key] dans [section] (null = fichier sans sections, ex. retroarch.cfg).
     * Ajoute la clé (et la section) si elle manque. Ne touche à aucune autre ligne.
     */
    fun set(lines: MutableList<String>, section: String?, key: String, value: String, sep: String = " = "): Result {
        var start = -1
        var end = lines.size
        if (section != null) {
            var found = false
            for (i in lines.indices) {
                val t = lines[i].trim()
                if (t.startsWith("[") && t.endsWith("]")) {
                    if (found) { end = i; break }
                    if (t.substring(1, t.length - 1) == section) { found = true; start = i }
                }
            }
            if (!found) {
                if (lines.isNotEmpty() && lines.last().isNotBlank()) lines.add("")
                lines.add("[$section]")
                lines.add(key + sep + value)
                return Result.ADDED
            }
        }
        val rx = Regex("^(\\s*" + Regex.escape(key) + "\\s*=\\s*)(.*)$")
        for (i in (start + 1) until end) {
            val m = rx.find(lines[i]) ?: continue
            if (m.groupValues[2].trim() == value) return Result.SAME
            lines[i] = m.groupValues[1] + value
            return Result.CHANGED
        }
        var ins = end
        while (ins > start + 1 && lines[ins - 1].isBlank()) ins--
        lines.add(ins, key + sep + value)
        return Result.ADDED
    }

    fun parse(text: String): MutableList<String> = text.split(Regex("\r?\n")).toMutableList()
}

// ---------------------------------------------------------------------------------------------
// Profils : une cible = un fichier de config d'un émulateur
// ---------------------------------------------------------------------------------------------

/**
 * @param verified true seulement si la clé est recoupée (script de départ + documentation de l'émulateur).
 *   Les clés non vérifiées sont écrites aussi par défaut (choix de l'utilisateur), mais signalées dans le journal.
 * @param qtDefaultPair pour les configs Qt (yuzu/Eden) : ajoute aussi `<clé>\default=false`, sinon la valeur est ignorée.
 */
data class Edit(
    val section: String?,
    val key: String,
    val value: String,
    val verified: Boolean = true,
    val qtDefaultPair: Boolean = false,
    /** Dossier de jeux : jamais réécrit si l'utilisateur en a choisi un dans l'émulateur (chemin content://). */
    val userPath: Boolean = false,
)

data class ConfigTarget(
    val name: String,
    val packages: List<String>,
    /** Chemins candidats ; le premier existant est utilisé. */
    val candidates: List<String>,
    /** Où créer le fichier s'il n'existe pas encore (null = ne jamais créer). */
    val createAt: String?,
    val edits: List<Edit>,
    val sep: String = " = ",
    /** Le dossier de données est choisi par l'utilisateur (PPSSPP, Azahar) : on cherche aussi dans le stockage partagé. */
    val wideSearch: Boolean = false,
)

object ConfigProfiles {
    private const val D = "/sdcard/Android/data"
    const val ROMS = "/storage/emulated/0/ROMs"
    const val BIOS = "/storage/emulated/0/BIOS"
    const val RETROARCH_DIR = "/storage/emulated/0/RetroArch"

    private val retroArchCfgCandidates = listOf(
        "$RETROARCH_DIR/config/retroarch.cfg",
        "$RETROARCH_DIR/retroarch.cfg",
        "$D/com.retroarch.aarch64/files/retroarch.cfg",
        "$D/com.retroarch/files/retroarch.cfg",
    )

    /** Étape optionnelle et EXPÉRIMENTALE : pointer RetroArch vers les cœurs du stockage partagé. */
    val retroArchPublicCores = ConfigTarget(
        "RetroArch : dossier de cœurs partagé (expérimental)", listOf("com.retroarch.aarch64", "com.retroarch"),
        retroArchCfgCandidates, null,
        listOf(
            Edit(null, "libretro_directory", "\"$RETROARCH_DIR/cores\"", verified = false),
            Edit(null, "libretro_info_path", "\"$RETROARCH_DIR/info\"", verified = false),
            Edit(null, "assets_directory", "\"$RETROARCH_DIR/assets\"", verified = false),
        ),
    )

    val odin2Portal: List<ConfigTarget> = listOf(
        ConfigTarget(
            "NetherSX2 (PS2)", listOf("xyz.aethersx2.android"),
            listOf("$D/xyz.aethersx2.android/files/inis/PCSX2.ini"), "$D/xyz.aethersx2.android/files/inis/PCSX2.ini",
            listOf(
                Edit("EmuCore/GS", "upscale_multiplier", "3"),
                Edit("EmuCore/GS", "Renderer", "14"),
                Edit("EmuCore", "EnableWideScreenPatches", "true"),
                Edit("EmuCore", "EnableNoInterlacingPatches", "true"),
                Edit("Folders", "Bios", BIOS, verified = false),
                Edit("GameList", "RecursivePaths", "$ROMS/ps2", verified = false, userPath = true),
            ),
        ),
        ConfigTarget(
            "Dolphin : vidéo (GC/Wii)", listOf("org.dolphinemu.dolphinemu"),
            listOf("$D/org.dolphinemu.dolphinemu/files/Config/GFX.ini"), "$D/org.dolphinemu.dolphinemu/files/Config/GFX.ini",
            listOf(
                Edit("Settings", "InternalResolution", "3"),
                Edit("Settings", "BackendMultithreading", "True"),
                Edit("Settings", "WaitForShadersBeforeStarting", "True", verified = false),
            ),
        ),
        ConfigTarget(
            "Dolphin : général", listOf("org.dolphinemu.dolphinemu"),
            listOf("$D/org.dolphinemu.dolphinemu/files/Config/Dolphin.ini"), "$D/org.dolphinemu.dolphinemu/files/Config/Dolphin.ini",
            listOf(
                Edit("Core", "GFXBackend", "Vulkan"),
                // Pas de dossier de jeux ici : Dolphin Android ne lit que les dossiers choisis avec son bouton « + »
                // (un chemin écrit à la main n'affiche aucun jeu). On ne touche donc jamais à ISOPaths.
                // Langue des jeux GameCube : 0 anglais, 1 allemand, 2 français (la langue Wii est dans SYSCONF, non modifiable ici).
                Edit("Core", "SelectedLanguage", "2"),
            ),
        ),
        ConfigTarget(
            "DuckStation (PS1)", listOf("com.github.stenzek.duckstation"),
            listOf("$D/com.github.stenzek.duckstation/files/settings.ini"), "$D/com.github.stenzek.duckstation/files/settings.ini",
            listOf(
                Edit("GPU", "ResolutionScale", "5"),
                Edit("GPU", "Renderer", "Vulkan"),
                Edit("GPU", "PGXPEnable", "true"),
                Edit("GPU", "PGXPTextureCorrection", "true", verified = false),
                Edit("BIOS", "SearchDirectory", BIOS, verified = false),
                Edit("GameList", "RecursivePaths", "$ROMS/psx", verified = false, userPath = true),
                Edit("Main", "SetupWizardIncomplete", "false", verified = false),
            ),
        ),
        ConfigTarget(
            "PPSSPP (PSP)", listOf("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold"),
            listOf("/sdcard/PSP/SYSTEM/ppsspp.ini", "$D/org.ppsspp.ppsspp/files/PSP/SYSTEM/ppsspp.ini"), null,
            listOf(
                Edit("Graphics", "InternalResolution", "4"),
                Edit("Graphics", "GraphicsBackend", "3 (VULKAN)"),
                Edit("Graphics", "SplineBezierQuality", "2", verified = false),
                Edit("Graphics", "AnisotropyLevel", "4", verified = false),
            ),
            wideSearch = true,
        ),
        ConfigTarget(
            "Azahar (3DS)", listOf("org.azahar_emu.azahar"),
            listOf("/sdcard/Azahar/config/config.ini", "$D/org.azahar_emu.azahar/files/config/config.ini"), null,
            listOf(
                Edit("Renderer", "graphics_api", "2"),
                Edit("Renderer", "resolution_factor", "4"),
                Edit("Renderer", "use_shader_jit", "true", verified = false),
                Edit("Renderer", "async_shader_compilation", "true", verified = false),
            ),
            sep = "=",
            wideSearch = true,
        ),
        ConfigTarget(
            "Flycast (Dreamcast)", listOf("com.flycast.emulator"),
            listOf("$D/com.flycast.emulator/files/emu.cfg", "$D/com.flycast.emulator/files/data/emu.cfg"), null,
            listOf(
                // Dreamcast.ContentPath est documenté dans le wiki Flycast ; les trois autres clés ne sont pas recoupées.
                Edit("config", "Dreamcast.ContentPath", "$ROMS/dreamcast", userPath = true),
                Edit("config", "pvr.rend", "4", verified = false),
                Edit("config", "rend.Resolution", "1080", verified = false),
                Edit("config", "rend.WideScreen", "yes", verified = false),
                // Wiki Flycast : 0 japonais, 1 anglais, 2 allemand, 3 français.
                Edit("config", "Dreamcast.Language", "3"),
            ),
        ),
        ConfigTarget(
            "RetroArch", listOf("com.retroarch.aarch64", "com.retroarch"),
            retroArchCfgCandidates, null,
            listOf(
                Edit(null, "video_driver", "\"vulkan\""),
                // Fiches des cœurs (info.zip, téléchargé avec eux) : sans elles RetroArch ne sait pas qu'il doit décompresser un .zip
                // avant de le donner au cœur, et le jeu reste sur écran noir. De simples fichiers texte : lisibles depuis le stockage.
                Edit(null, "libretro_info_path", "\"$RETROARCH_DIR/info\""),
                // Journal dans logcat : c'est ce que le diagnostic relève après un lancement depuis Ma Bibliothèque.
                Edit(null, "log_verbosity", "\"true\""),
                Edit(null, "menu_driver", "\"ozone\""),
                Edit(null, "video_hard_sync", "\"true\""),
                Edit(null, "input_overlay_enable", "\"false\""),
                Edit(null, "savestate_auto_save", "\"true\""),
                Edit(null, "savestate_auto_load", "\"true\""),
                Edit(null, "system_directory", "\"$BIOS\""),
                Edit(null, "rgui_browser_directory", "\"$ROMS\"", verified = false),
                Edit(null, "video_fullscreen", "\"true\"", verified = false),
                // RETRO_LANGUAGE_FRENCH = 2 : menus en français, et langue transmise aux cœurs qui la suivent.
                Edit(null, "user_language", "\"2\""),
            ),
        ),
        ConfigTarget(
            "Eden (Switch)", listOf("dev.eden.eden_emulator"),
            listOf("$D/dev.eden.eden_emulator/files/config/config.ini", "$D/dev.eden.eden_emulator/files/config/qt-config.ini"), null,
            listOf(
                // Valeurs documentées dans default_ini de yuzu : backend 0=OpenGL 1=Vulkan ; resolution_setup 2 = 1x.
                Edit("Renderer", "backend", "1", verified = false, qtDefaultPair = true),
                Edit("Renderer", "resolution_setup", "2", verified = false, qtDefaultPair = true),
                Edit("Renderer", "use_asynchronous_shaders", "true", verified = false, qtDefaultPair = true),
                Edit("Renderer", "use_fast_gpu_time", "true", verified = false, qtDefaultPair = true),
                // Index yuzu : langue 2 = français, région 2 = Europe.
                Edit("System", "language_index", "2", verified = false, qtDefaultPair = true),
                Edit("System", "region_index", "2", verified = false, qtDefaultPair = true),
            ),
            sep = "=",
        ),
    )
}

// ---------------------------------------------------------------------------------------------
// Injection
// ---------------------------------------------------------------------------------------------

/**
 * Retrouve le fichier de config d'un émulateur quand son chemin habituel a changé (nouvelle version, autre dossier).
 * On cherche le même nom de fichier dans les dossiers propres à l'émulateur, puis on garde le plus plausible.
 */
object ConfigDiscovery {
    private const val SDCARD = "/sdcard"

    fun fileNames(t: ConfigTarget): List<String> =
        (t.candidates + listOfNotNull(t.createAt)).map { it.substringAfterLast('/') }.filter { Cmd.validValue(it) }.distinct()

    /** Vrai si l'utilisateur a choisi un dossier de jeux dans l'émulateur (sélecteur Android → chemin content://). */
    fun userChosePaths(text: String, t: ConfigTarget): Boolean {
        val prefixes = t.edits.filter { it.userPath }.map { it.key.trimEnd { c -> c.isDigit() } }.distinct()
        if (prefixes.isEmpty()) return false
        return text.lineSequence().any { l -> "content://" in l && prefixes.any { l.trimStart().startsWith(it) } }
    }

    /** Dossiers où chercher : données et média de l'appli, plus les dossiers racine que ses chemins habituels utilisent (PSP, Azahar…). */
    fun searchRoots(t: ConfigTarget, pkgs: List<String>): List<String> {
        val roots = linkedSetOf<String>()
        for (p in pkgs.filter(Cmd::validPackage)) { roots += "$SDCARD/Android/data/$p"; roots += "$SDCARD/Android/media/$p" }
        for (c in t.candidates + listOfNotNull(t.createAt)) {
            val rest = c.removePrefix("/storage/emulated/0").removePrefix(SDCARD).trimStart('/')
            val top = rest.substringBefore('/')
            if (rest.contains('/') && top.isNotEmpty() && top != "Android" && Cmd.validValue(top)) roots += "$SDCARD/$top"
        }
        return roots.filter(Cmd::validPath)
    }

    /** Parmi les fichiers trouvés, préfère celui dont la fin de chemin ressemble à un chemin connu, puis le moins profond. */
    fun pick(found: List<String>, t: ConfigTarget, newestFirst: Boolean = false): String? {
        val good = found.map { it.trim() }.filter { it.startsWith("/") && !it.endsWith(".bak") && !it.contains("/cache/") && Cmd.validPath(it) }
        if (good.isEmpty()) return null
        val tails = (t.candidates + listOfNotNull(t.createAt)).map { it.split('/').takeLast(2).joinToString("/") }
        if (newestFirst) { // la liste arrive triée du plus récent au plus ancien : le fichier réellement utilisé est celui que l'émulateur a écrit en dernier
            return good.withIndex().minWithOrNull(compareBy({ (_, g) -> if (tails.any { g.endsWith(it) }) 0 else 1 }, { it.index }))?.value
        }
        return good.minWithOrNull(compareBy({ g -> if (tails.any { g.endsWith(it) }) 0 else 1 }, { it.count { c -> c == '/' } }, { it.length }))
    }

    /** Valeur actuelle d'une clé dans un texte ini (null = absente). */
    fun valueOf(text: String, section: String?, key: String): String? {
        var cur: String? = null
        val rx = Regex("^\\s*" + Regex.escape(key) + "\\s*=\\s*(.*)$")
        for (line in text.lines()) {
            val t = line.trim()
            if (t.startsWith("[") && t.endsWith("]")) { cur = t.substring(1, t.length - 1); continue }
            if (section == null || cur == section) rx.find(line)?.let { return it.groupValues[1].trim() }
        }
        return null
    }
}

data class InjectLine(val target: String, val ok: Boolean, val message: String)

class ConfigInjector(private val shell: PrivilegedShell, private val workDir: File, private val journal: SetupJournal? = null) {

    private suspend fun exists(path: String) = shell.exec("[ -f ${Cmd.quote(path)} ] && echo Y").output.contains("Y")
    private suspend fun readRemote(path: String) = shell.exec("cat ${Cmd.quote(path)}").output

    /** Cherche le fichier de config de [t] dans les dossiers de l'émulateur ; null si introuvable. */
    suspend fun discover(t: ConfigTarget): String? {
        val roots = ConfigDiscovery.searchRoots(t, t.packages)
        val names = ConfigDiscovery.fileNames(t)
        if (roots.isEmpty() || names.isEmpty()) return null
        val nameExpr = names.joinToString(" -o ") { "-name '$it'" } // noms déjà validés (lettres, chiffres, . _ -)
        val r = shell.exec("find ${roots.joinToString(" ") { Cmd.quote(it) }} -maxdepth 7 -type f \\( $nameExpr \\) 2>/dev/null")
        val inApp = ConfigDiscovery.pick(r.output.lines(), t)
        if (inApp != null || !t.wideSearch) return inApp
        // Dossier choisi par l'utilisateur : on regarde dans le stockage partagé (sans Android/), 5 niveaux au plus.
        val wide = shell.exec("find /storage/emulated/0 -maxdepth 5 -path /storage/emulated/0/Android -prune -o -type f \\( $nameExpr \\) -printf '%T@ %p\\n' 2>/dev/null | sort -rn | cut -d' ' -f2-")
        return ConfigDiscovery.pick(wide.output.lines(), t, newestFirst = true)
    }

    private suspend fun writeRemote(path: String, text: String): Boolean {
        val tmp = File(workDir, "inject.tmp").also { it.parentFile?.mkdirs(); it.writeText(text) }
        val dir = path.substringBeforeLast('/')
        shell.exec("mkdir -p ${Cmd.quote(dir)}")
        val ok = shell.exec("cat > ${Cmd.quote(path)}", stdin = tmp).ok
        if (ok) SharedAccess.open(shell, path)
        return ok
    }

    /**
     * @param isInstalled  l'émulateur doit être installé, sinon on ne touche à rien.
     * @param applyUnverified  applique aussi les clés non recoupées.
     * @param dryRun  ne modifie rien, ne fait que décrire.
     */
    suspend fun applyProfile(
        profile: List<ConfigTarget>,
        isInstalled: (String) -> Boolean,
        applyUnverified: Boolean,
        dryRun: Boolean,
        launchOnce: suspend (String) -> Unit = {},
    ): List<InjectLine> {
        val out = mutableListOf<InjectLine>()
        for (t in profile) {
            val pkg = t.packages.firstOrNull(isInstalled)
            if (pkg == null) { out += InjectLine(t.name, true, "non installé, ignoré"); continue }

            var found: String? = t.candidates.firstOrNull { exists(it) }
            var auto = false
            if (found == null) { found = discover(t); auto = found != null }
            // On ne lance l'appli que si on ne sait pas créer sa config nous-mêmes (sinon tous les émulateurs s'ouvriraient).
            if (found == null && !dryRun && t.createAt == null) {
                launchOnce(pkg) // démarre brièvement l'appli pour qu'elle crée ses dossiers
                found = t.candidates.firstOrNull { exists(it) } ?: discover(t)
                auto = found != null && found !in t.candidates
            }
            val target: String
            val text: String
            if (found != null) {
                if (!SharedAccess.usable(shell, found)) {
                    out += InjectLine(t.name, false, "fichier de config illisible pour l'instant : ouvre l'émulateur, change un réglage, ferme-le, puis refais « Réappliquer »")
                    continue
                }
                target = found; text = readRemote(found)
            } else {
                val create = t.createAt
                if (create == null) {
                    out += InjectLine(t.name, true, "config pas encore créée par l'émulateur : ouvre-le une fois, choisis ses dossiers, puis appuie sur « Réappliquer les réglages »")
                    continue
                }
                target = create; text = ""
            }

            val lines = IniEditor.parse(text)
            val applied = mutableListOf<String>()
            val unverifiedApplied = mutableListOf<String>()
            val skipped = mutableListOf<String>()
            var changed = false
            val keepPaths = ConfigDiscovery.userChosePaths(text, t)
            for (e in t.edits) {
                if (e.userPath && keepPaths) continue
                if (!e.verified && !applyUnverified) { skipped += e.key; continue }
                val r = IniEditor.set(lines, e.section, e.key, e.value, t.sep)
                // Config Qt : si la valeur est déjà la bonne, on laisse `\default` tranquille. Quand elle vaut la valeur par
                // défaut, l'émulateur remet `\default=true` à chaque fermeture : y retoucher affichait « modifié » pour rien.
                if (e.qtDefaultPair && r != IniEditor.Result.SAME) IniEditor.set(lines, e.section, e.key + "\\default", "false", t.sep)
                if (r != IniEditor.Result.SAME) {
                    changed = true; applied += e.key
                    if (!e.verified) unverifiedApplied += e.key
                }
            }
            val note = buildString {
                if (auto) append("chemin détecté automatiquement : $target · ")
                append(if (applied.isEmpty()) "déjà à jour" else "modifié : ${applied.joinToString()}")
                if (unverifiedApplied.isNotEmpty()) append(" · clés non recoupées appliquées : ${unverifiedApplied.joinToString()}")
                if (skipped.isNotEmpty()) append(" · non appliqué : ${skipped.joinToString()}")
                if (keepPaths) append(" · dossier de jeux choisi dans l'émulateur conservé")
            }
            if (!changed || dryRun) { out += InjectLine(t.name, true, (if (dryRun && changed) "(test) " else "") + note); continue }

            // Sauvegarde .bak, une seule fois : on ne remplace jamais l'original par une version déjà modifiée.
            val bak = "$target.bak"
            if (text.isNotEmpty() && !exists(bak) && !shell.exec("cp ${Cmd.quote(target)} ${Cmd.quote(bak)}").ok) {
                out += InjectLine(t.name, false, "sauvegarde .bak impossible, fichier non modifié"); continue
            }
            if (text.isEmpty()) shell.mkdirsJournaled(target.substringBeforeLast('/'), journal)
            val ok = writeRemote(target, lines.joinToString("\n"))
            if (ok && text.isEmpty()) journal?.addFile(target)
            out += InjectLine(t.name, ok, if (ok) note else "écriture refusée")
        }
        return out
    }

    /** Remet chaque fichier modifié à son état d'origine à partir du .bak (le .bak est conservé). */
    suspend fun restoreBackups(profile: List<ConfigTarget>): List<InjectLine> {
        val out = mutableListOf<InjectLine>()
        for (t in profile) {
            var any = false
            for (c in t.candidates) {
                val bak = "$c.bak"
                if (!exists(bak)) continue
                any = true
                val r = shell.exec("cp ${Cmd.quote(bak)} ${Cmd.quote(c)}")
                out += InjectLine(t.name, r.ok, if (r.ok) "restauré depuis $bak" else "restauration refusée")
            }
            if (!any) out += InjectLine(t.name, true, "aucune sauvegarde .bak")
        }
        return out
    }
}
