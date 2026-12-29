package app.odinsetup.autosetup

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell

/** Une appli à examiner : son nom affiché et ses noms de paquet possibles. */
data class DiagApp(val name: String, val packages: List<String>)

/**
 * Rapport de diagnostic à copier-coller : appareil, émulateurs installés, où ils rangent leurs fichiers,
 * si nos réglages y sont toujours, dossiers de ROMs (comptes seulement, pas de noms de jeux), journal.
 * Lecture seule : rien n'est modifié. Les lignes de config qui ressemblent à un secret sont masquées.
 */
class DiagnosticsCollector(private val shell: PrivilegedShell) {

    companion object {
        private val secret = Regex("(?i)(token|password|passwd|secret|auth|account|e-?mail|username|api_?key|prod\\.keys|title\\.keys)")
        fun redact(lines: List<String>): List<String> = lines.map { if (secret.containsMatchIn(it)) it.substringBefore('=') + "= (masqué)" else it }
        private const val D = "/sdcard/Android/data"
        private const val M = "/sdcard/Android/media"
        private val retroKeys = "video_driver|menu_driver|input_overlay_enable|aspect_ratio_index|video_scale_integer|video_smooth|video_shader|system_directory|rgui_browser_directory|libretro_directory|libretro_info_path|log_verbosity|menu_swap_ok_cancel_buttons"
    }

    private suspend fun sh(cmd: String) = shell.exec(cmd).output.trimEnd()
    private suspend fun lines(cmd: String, max: Int = 80): List<String> = sh(cmd).lines().filter { it.isNotBlank() }.take(max)

    /**
     * @param header texte déjà prêt sur l'appareil, Shizuku, choix de l'assistant (fourni par l'appli)
     * @param footer journal de la dernière installation, journal des changements
     */
    suspend fun run(
        header: String,
        apps: List<DiagApp>,
        profile: List<ConfigTarget>,
        romsRoot: String,
        biosRoot: String,
        footer: String,
        onProgress: (Float, String) -> Unit,
    ): String {
        val out = StringBuilder()
        fun h(t: String) { out.appendLine(); out.appendLine("=== $t ===") }
        out.appendLine("DIAGNOSTIC ODIN SETUP")
        out.appendLine(header)

        val total = apps.size + 4
        var step = 0
        fun tick(item: String) { step++; onProgress(step / total.toFloat(), item) }

        onProgress(0f, "Système")
        h("SYSTÈME")
        out.appendLine("Android " + sh("getprop ro.build.version.release") + " (SDK " + sh("getprop ro.build.version.sdk") + ")")
        out.appendLine("Build : " + sh("getprop ro.build.version.incremental"))
        val os = sh("getprop ro.mi.os.version.name")
        if (os.isNotBlank()) out.appendLine("HyperOS : $os " + sh("getprop ro.mi.os.version.incremental"))
        out.appendLine("MIUI : " + sh("getprop ro.miui.ui.version.name").ifBlank { "-" })
        out.appendLine("Vérif. Play Protect des installs adb : " + sh("settings get global verifier_verify_adb_installs"))
        out.appendLine("Installs adb (persist) : " + sh("getprop persist.security.adbinstall").ifBlank { "-" })
        out.appendLine("GPU : " + sh("getprop ro.hardware.vulkan").ifBlank { "-" } + " / egl " + sh("getprop ro.hardware.egl").ifBlank { "-" })
        out.appendLine("Stockage : " + lines("df -h /storage/emulated/0 | tail -n 1").joinToString())
        out.appendLine("Volumes : " + lines("ls /storage").joinToString(" "))
        tick("Système")

        h("RACINE DU STOCKAGE (dossiers seulement)")
        out.appendLine(lines("find /storage/emulated/0 -maxdepth 1 -mindepth 1 -type d | sed 's|/storage/emulated/0/||' | sort", 80).joinToString(", "))

        h("DOSSIERS DE JEUX (nombres uniquement)")
        for (root in listOf(romsRoot)) {
            if (!Cmd.validPath(root)) continue
            val rows = lines("for d in ${Cmd.quote(root)}/*/; do echo \"\$(basename \"\$d\") : \$(ls -1 \"\$d\" 2>/dev/null | wc -l) élément(s) · types : \$(ls -1 \"\$d\" 2>/dev/null | sed -E 's/^[^.]*\$/SANSEXT/; s/.*\\.//; /^[A-Za-z0-9]{1,8}\$/!s/.*/autre/; s/SANSEXT/sans-extension/' | sort | uniq -c | tr -s ' ' | tr '\\n' ',')\"; done", 60)
            out.appendLine("$root :")
            if (rows.isEmpty() || rows.all { it.startsWith("*") }) out.appendLine("  (vide ou absent)") else rows.forEach { out.appendLine("  $it") }
        }
        for (root in listOf(romsRoot)) {
            if (!Cmd.validPath(root)) continue
            out.appendLine("Contenu des dossiers switch / wiiu (3 niveaux, noms et tailles) :")
            lines("find ${Cmd.quote(root)}/switch ${Cmd.quote(root)}/wiiu -mindepth 1 -maxdepth 3 -printf '%y %s o : %P\\n' 2>/dev/null | head -n 80", 80)
                .ifEmpty { listOf("(vide ou absent)") }.forEach { out.appendLine("  $it") }
        }
        if (Cmd.validPath(biosRoot)) {
            out.appendLine("BIOS ($biosRoot) :")
            lines("ls -1 ${Cmd.quote(biosRoot)} 2>/dev/null", 60).ifEmpty { listOf("(vide ou absent)") }.forEach { out.appendLine("  $it") }
        }
        val gaming = biosRoot.substringBeforeLast('/')
        if (Cmd.validPath(gaming) && gaming.length > 1) {
            out.appendLine("Dossier Gaming (arborescence hors Roms/BIOS, noms et tailles) :")
            lines("find ${Cmd.quote(gaming)} -mindepth 1 -maxdepth 4 -not -path ${Cmd.quote("$gaming/Roms/*")} -not -path ${Cmd.quote("$gaming/BIOS/*")} -printf '%P (%s o)\\n' 2>/dev/null | sort", 120)
                .ifEmpty { listOf("(vide ou absent)") }.forEach { out.appendLine("  $it") }
        }
        tick("Dossiers de jeux")

        h("RETROARCH")
        val ra = "/storage/emulated/0/RetroArch"
        out.appendLine("Cœurs : " + lines("ls -1 $ra/cores 2>/dev/null", 40).joinToString(", ").ifBlank { "aucun dans $ra/cores" })
        for (cfg in listOf("$ra/config/retroarch.cfg", "$ra/retroarch.cfg", "$D/com.retroarch.aarch64/files/retroarch.cfg", "$D/com.retroarch/files/retroarch.cfg")) {
            if (sh("[ -f ${Cmd.quote(cfg)} ] && echo Y") == "Y") {
                out.appendLine("retroarch.cfg : $cfg")
                redact(lines("grep -E '^($retroKeys)' ${Cmd.quote(cfg)}", 40)).forEach { out.appendLine("  $it") }
            }
        }
        out.appendLine("Pilotes Turnip : " + lines("ls -1 /storage/emulated/0/Drivers_Turnip 2>/dev/null", 20).joinToString(", ").ifBlank { "aucun" })
        tick("RetroArch")

        for (app in apps) {
            onProgress(step / total.toFloat(), app.name)
            h(app.name.uppercase())
            val pkgs = app.packages.filter(Cmd::validPackage)
            val installed = pkgs.firstOrNull { sh("pm path $it").startsWith("package:") }
            if (installed == null) { out.appendLine("non installé"); tick(app.name); continue }
            out.appendLine("Paquet : $installed")
            lines("dumpsys package $installed | grep -E 'versionName|versionCode|targetSdk' | head -n 3", 3).forEach { out.appendLine("  ${it.trim()}") }
            for (base in listOf(D, M)) {
                val tree = lines("find $base/$installed -maxdepth 4 2>/dev/null | head -n 60", 60)
                if (tree.isEmpty()) out.appendLine("$base/$installed : vide, absent ou inaccessible")
                else { out.appendLine("$base/$installed :"); tree.forEach { out.appendLine("  " + it.removePrefix("$base/$installed")) } }
            }
            for (t in profile.filter { tt -> tt.packages.any { it in pkgs } }) {
                out.appendLine("Config « ${t.name} » :")
                val known = t.candidates.firstOrNull { sh("[ -f ${Cmd.quote(it)} ] && echo Y") == "Y" }
                val path = known ?: ConfigInjector(shell, java.io.File(System.getProperty("java.io.tmpdir") ?: "/tmp")).discover(t)
                if (path == null) {
                    out.appendLine("  introuvable. Chemins attendus : " + t.candidates.joinToString(" | "))
                    continue
                }
                out.appendLine("  fichier : $path" + if (known == null) "  (détecté automatiquement)" else "")
                val text = sh("cat ${Cmd.quote(path)}")
                val keepPaths = ConfigDiscovery.userChosePaths(text, t)
                text.lineSequence().filter { "content://" in it || it.trimStart().startsWith("ISOPath") }.take(12)
                    .forEach { out.appendLine("  dossier de jeux : ${it.trim().take(200)}") }
                for (e in t.edits) {
                    val now = ConfigDiscovery.valueOf(text, e.section, e.key)
                    val mark = when {
                        e.userPath && keepPaths -> "conservé (dossier choisi dans l'émulateur)"
                        now == null -> "absent"
                        now == e.value -> "ok"
                        now.trim('"').equals(e.value.trim('"'), ignoreCase = true) && e.value.trim('"').startsWith("/") -> "ok (seule la casse du chemin diffère)"
                        else -> "différent"
                    }
                    out.appendLine("  ${e.section?.let { "[$it] " } ?: ""}${e.key} : voulu=${e.value} actuel=${now ?: "-"} → $mark" + if (!e.verified) " (clé non recoupée)" else "")
                }
                out.appendLine("  début du fichier :")
                redact(text.lines().take(25)).forEach { out.appendLine("    $it") }
            }
            val tops = ConfigDiscovery.searchRoots(ConfigTarget(app.name, pkgs, profile.filter { tt -> tt.packages.any { it in pkgs } }.flatMap { it.candidates }, null, emptyList()), emptyList())
            for (top in tops) {
                val tree = lines("find ${Cmd.quote(top)} -maxdepth 3 2>/dev/null | head -n 40", 40)
                if (tree.isNotEmpty()) { out.appendLine("$top :"); tree.forEach { out.appendLine("  " + it.removePrefix(top)) } }
            }
            out.appendLine("Fichiers créés par Odin Setup que l'appli ne peut pas écrire : ${SharedAccess.closed(shell, installed)}")
            if (installed == "org.dolphinemu.dolphinemu") {
                out.appendLine("Dolphin : droits des fichiers de config :")
                lines("ls -l $D/$installed/files/Config 2>&1", 12).forEach { out.appendLine("  $it") }
                out.appendLine("Dolphin : ancienne sauvegarde Dolphin.ini.bak :")
                redact(lines("cat $D/$installed/files/Config/Dolphin.ini.bak 2>&1", 20)).forEach { out.appendLine("  $it") }
                out.appendLine("Dolphin : fin du journal (25 lignes) :")
                lines("tail -n 25 $D/$installed/files/Logs/dolphin.log 2>&1", 25).forEach { out.appendLine("  " + it.take(200)) }
            }
            tick(app.name)
        }

        // Eden : clés et firmware (noms et tailles seulement, jamais les valeurs)
        val edenPkg = "dev.eden.eden_emulator"
        if (sh("ls -d $D/$edenPkg 2>/dev/null").isNotBlank()) {
            h("EDEN : CLÉS ET FIRMWARE")
            val keys = "$D/$edenPkg/files/keys"
            for (f in lines("ls -l ${Cmd.quote(keys)} 2>&1")) out.appendLine("  $f")
            val prod = "$keys/prod.keys"
            out.appendLine("prod.keys : " + sh("wc -c < ${Cmd.quote(prod)} 2>&1") + " octets, " + sh("wc -l < ${Cmd.quote(prod)} 2>&1") + " lignes, fins de ligne CRLF : " + sh("tr -cd '\\r' < ${Cmd.quote(prod)} | wc -c"))
            out.appendLine("master_key présentes : " + sh("grep -o '^master_key_[0-9a-fA-F]*' ${Cmd.quote(prod)} 2>/dev/null | sed 's/master_key_//' | tr '\\n' ' '").ifBlank { "aucune" })
            out.appendLine("noms de clés : header_key " + sh("grep -c '^header_key' ${Cmd.quote(prod)} 2>/dev/null") +
                " · titlekek " + sh("grep -c '^titlekek_' ${Cmd.quote(prod)} 2>/dev/null") +
                " · key_area_key " + sh("grep -c '^key_area_key_' ${Cmd.quote(prod)} 2>/dev/null") +
                " · aes_kek_generation_source " + sh("grep -c '^aes_kek_generation_source' ${Cmd.quote(prod)} 2>/dev/null"))
            val titleKeys = listOf("title.keys", "title.keys_autogenerated").firstOrNull { sh("[ -f ${Cmd.quote("$keys/$it")} ] && echo Y") == "Y" }
            out.appendLine(if (titleKeys == null) "title.keys : absent (facultatif)" else "$titleKeys : " + sh("wc -c < ${Cmd.quote("$keys/$titleKeys")} 2>&1") + " octets")
            val reg = "$D/$edenPkg/files/nand/system/Contents/registered"
            out.appendLine("firmware (registered) : " + sh("ls ${Cmd.quote(reg)} 2>/dev/null | wc -l") + " fichiers, " + sh("ls ${Cmd.quote(reg)} 2>/dev/null | grep -c '\\.cnmt\\.nca'") + " .cnmt.nca")
            val elog = Cmd.quote("$D/$edenPkg/files/log/eden_log.txt")
            out.appendLine("journal d'Eden : " + sh("wc -c < $elog 2>&1") + " octets · dernières lignes :")
            for (l in lines("tail -n 30 $elog 2>/dev/null | cut -c1-200 | sed -E 's/[0-9a-fA-F]{32,}/(hex masqué)/g'", 30)) out.appendLine("  $l")
            val old = Cmd.quote("$D/$edenPkg/files/log/eden_log.txt.old.txt")
            out.appendLine("ancien journal : " + sh("wc -c < $old 2>&1") + " octets · lignes sur les clés :")
            for (l in lines("grep -iE 'key|firmware|derive|decrypt' $old 2>/dev/null | tail -10 | cut -c1-200 | sed -E 's/[0-9a-fA-F]{32,}/(hex masqué)/g'", 10)) out.appendLine("  $l")
        }

        h("JOURNAL")
        out.appendLine(footer)
        onProgress(1f, "Terminé")
        return out.toString()
    }
}
