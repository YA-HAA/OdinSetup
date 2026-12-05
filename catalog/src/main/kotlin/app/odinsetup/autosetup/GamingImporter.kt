package app.odinsetup.autosetup

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell

/**
 * Dossier « Gaming » : un seul dossier à copier sur l'appareil, avec les BIOS, clés et firmwares de l'utilisateur
 * rangés par émulateur. L'import copie chaque fichier là où l'émulateur l'attend, sans jamais écraser.
 * L'appli ne fournit aucun de ces fichiers : ils viennent des consoles de l'utilisateur.
 */
class GamingImporter(private val shell: PrivilegedShell, private val journal: SetupJournal? = null) {

    companion object {
        private const val D = "/sdcard/Android/data"

        /** Sous-dossiers créés dans Gaming (prêts à remplir). */
        val TREE = listOf(
            "Roms", "BIOS",
            "Duckstation/bios", "NetherSX2/bios", "aPS3e/firmware", "Vita3K/update",
            "Eden/prod", "Eden/firmware", "Cemu/keys", "Flycast/bios", "retroarch/bios", "melonDS/bios",
        )

        /** Permissions accordées pour éviter les demandes au premier lancement (refus ignorés). */
        val COMMON_PERMS = listOf(
            "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.POST_NOTIFICATIONS",
        )
        val AZAHAR_PERMS = listOf("android.permission.RECORD_AUDIO", "android.permission.CAMERA", "android.permission.ACCESS_LOCAL_NETWORK", "android.permission.NEARBY_WIFI_DEVICES")
    }

    private suspend fun isDir(p: String) = shell.exec("[ -d ${Cmd.quote(p)} ] && echo Y").output.contains("Y")
    private suspend fun isFile(p: String) = shell.exec("[ -f ${Cmd.quote(p)} ] && echo Y").output.contains("Y")

    suspend fun createTree(base: String): Int {
        var n = 0
        for (sub in TREE) {
            val p = "$base/$sub"
            if (!Cmd.validPath(p)) continue
            if (!isDir(p)) n++
            shell.mkdirsJournaled(p, journal)
        }
        return n
    }

    /** Un dossier par console dans le dossier de jeux (nom existant respecté : « Gb », « 3ds »…). */
    suspend fun createConsoleFolders(romsRoot: String, existing: Map<String, String> = emptyMap()): Int {
        var n = 0
        for (sys in RomSystems.all) {
            val p = "$romsRoot/${existing[sys.key] ?: sys.key}"
            if (!Cmd.validPath(p)) continue
            if (!isDir(p)) n++
            shell.mkdirsJournaled(p, journal)
        }
        return n
    }

    /** Dossier d'un émulateur dans Gaming, sans tenir compte des majuscules. */
    private suspend fun emuDir(base: String, name: String): String? =
        shell.exec("find ${Cmd.quote(base)} -mindepth 1 -maxdepth 1 -type d -iname '$name' 2>/dev/null").output
            .lineSequence().map { it.trim() }.firstOrNull { it.startsWith("/") && Cmd.validPath(it) }

    private suspend fun filesIn(dir: String, iname: String = "*"): List<String> =
        shell.exec("find ${Cmd.quote(dir)} -type f -iname '$iname' 2>/dev/null").output
            .lineSequence().map { it.trim() }.filter { it.startsWith("/") && Cmd.validPath(it) }.toList()

    /** Copie sans écraser ; note le fichier dans le journal s'il vient d'être créé. */
    private suspend fun copyInto(src: String, destDir: String, log: suspend (String, Boolean) -> Unit, label: String) {
        val dest = "$destDir/${src.substringAfterLast('/')}"
        if (!Cmd.validPath(dest)) return
        if (isFile(dest)) { log("$label : ${src.substringAfterLast('/')} déjà en place", false); return }
        shell.exec("mkdir -p ${Cmd.quote(destDir)}")
        val ok = shell.exec("cp ${Cmd.quote(src)} ${Cmd.quote(dest)}").ok && isFile(dest)
        if (ok) journal?.addFile(dest)
        log("$label : ${src.substringAfterLast('/')} " + if (ok) "copié" else "copie refusée vers $destDir", !ok)
    }

    /**
     * @param isInstalled paquet installé ?
     * @param biosRoot dossier BIOS commun (RetroArch, NetherSX2, DuckStation y pointent)
     */
    suspend fun import(
        base: String,
        biosRoot: String,
        isInstalled: (String) -> Boolean,
        grantPermissions: Boolean,
        onProgress: (Float, String) -> Unit,
        log: suspend (String, Boolean) -> Unit,
    ) {
        if (!Cmd.validPath(base) || !isDir(base)) { log("Dossier introuvable : $base. Crée-le d'abord (bouton « Créer les dossiers ») et copie tes fichiers dedans.", true); return }
        val steps = 9f
        var i = 0
        fun tick(t: String) { i++; onProgress(i / steps, t) }
        onProgress(0f, "Lecture de $base")

        // BIOS communs : PS1, PS2, RetroArch (à plat), dossier BIOS de Gaming
        for (name in listOf("Duckstation", "NetherSX2", "retroarch", "melonDS", "BIOS")) {
            val d = emuDir(base, name) ?: continue
            if (d.equals(biosRoot, ignoreCase = true)) continue
            for (f in filesIn(d)) copyInto(f, biosRoot, log, "BIOS ($name)")
        }
        tick("BIOS communs")

        // DuckStation : aussi dans son propre dossier bios
        val duck = "com.github.stenzek.duckstation"
        emuDir(base, "Duckstation")?.let { d -> if (isInstalled(duck)) for (f in filesIn(d)) copyInto(f, "$D/$duck/files/bios", log, "DuckStation") }
        tick("DuckStation")

        // Flycast : dc_boot.bin / dc_flash.bin dans files/data
        val fly = "com.flycast.emulator"
        emuDir(base, "Flycast")?.let { d -> if (isInstalled(fly)) for (f in filesIn(d, "dc_*.bin")) copyInto(f, "$D/$fly/files/data", log, "Flycast") }
        tick("Flycast")

        // Eden : clés + firmware (les .nca du zip vont dans nand/system/Contents/registered)
        val eden = "dev.eden.eden_emulator"
        emuDir(base, "Eden")?.let { d ->
            if (!isInstalled(eden)) return@let
            for (f in filesIn(d, "*.keys")) copyInto(f, "$D/$eden/files/keys", log, "Eden")
            onProgress(i / steps, "Eden : firmware (peut prendre une minute)")
            val reg = "$D/$eden/files/nand/system/Contents/registered"
            val already = shell.exec("ls ${Cmd.quote(reg)} 2>/dev/null | wc -l").output.trim().toIntOrNull() ?: 0
            val zip = filesIn(d, "*.zip").firstOrNull()
            when {
                zip == null -> log("Eden : aucun firmware .zip dans $d", false)
                already > 0 -> log("Eden : firmware déjà présent ($already fichiers)", false)
                else -> {
                    shell.exec("mkdir -p ${Cmd.quote(reg)}")
                    val r = shell.exec("unzip -o -j -q ${Cmd.quote(zip)} -d ${Cmd.quote(reg)} 2>&1")
                    val n = shell.exec("ls ${Cmd.quote(reg)} 2>/dev/null | wc -l").output.trim().toIntOrNull() ?: 0
                    if (n > 0) { journal?.addTree(reg); log("Eden : firmware décompressé ($n fichiers)", false) }
                    else log("Eden : firmware non décompressé (${r.output.trim().take(120)}). Installe-le depuis Eden : Paramètres → Installer le firmware.", true)
                }
            }
        }
        tick("Eden")

        // Cemu : keys.txt à la racine de ses fichiers
        val cemu = "info.cemu.cemu"
        emuDir(base, "Cemu")?.let { d -> if (isInstalled(cemu)) for (f in filesIn(d, "keys.txt")) copyInto(f, "$D/$cemu/files", log, "Cemu") }
        tick("Cemu")

        // Vita3K et aPS3e : l'installation du firmware se fait dans l'émulateur
        emuDir(base, "Vita3K")?.let { d ->
            val f = filesIn(d, "*.PUP")
            if (f.isNotEmpty()) log("Vita3K : à installer depuis l'émulateur (Install Firmware) : " + f.joinToString { it.substringAfterLast('/') } + " dans $d", false)
        }
        emuDir(base, "aPS3e")?.let { d ->
            val f = filesIn(d, "*.PUP")
            if (f.isNotEmpty()) log("aPS3e : à installer depuis l'émulateur (Installer le firmware) : " + f.joinToString { it.substringAfterLast('/') } + " dans $d", false)
        }
        tick("Vita3K / aPS3e")

        if (grantPermissions) {
            val pkgs = listOf(
                duck, "xyz.aethersx2.android", "aenu.aps3e", "org.ppsspp.ppsspp", "org.vita3k.emulator", "org.dolphinemu.dolphinemu",
                cemu, "me.magnum.melonds", "org.azahar_emu.azahar", eden, fly, "com.retroarch.aarch64",
            ).filter { Cmd.validPackage(it) && isInstalled(it) }
            for (p in pkgs) {
                for (perm in COMMON_PERMS) shell.exec("pm grant $p $perm 2>/dev/null")
                shell.exec("appops set $p MANAGE_EXTERNAL_STORAGE allow 2>/dev/null")
            }
            if (isInstalled("org.azahar_emu.azahar")) for (perm in AZAHAR_PERMS) shell.exec("pm grant org.azahar_emu.azahar $perm 2>/dev/null")
            log("Accès aux fichiers et notifications accordés à ${pkgs.size} émulateur(s) ; micro et caméra pour Azahar.", false)
        }
        tick("Permissions")
        tick("Terminé")
        onProgress(1f, "Terminé")
    }
}
