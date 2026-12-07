package app.odinsetup.library

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import java.io.File

/**
 * Actions sur les ROMs abîmées : les isoler dans « _ROMs abimees » (annulable, rien n'est perdu) ou les supprimer pour de bon.
 * Le dossier d'isolement commence par « _ » : la bibliothèque ne le lit pas.
 */
class RomQuarantine(private val shell: PrivilegedShell, private val logFile: File) {
    companion object { const val FOLDER = "_ROMs abimees" }

    fun canUndo() = logFile.exists() && logFile.length() > 0

    /** Déplace chaque fichier dans <racine des jeux>/_ROMs abimees/<console>/ ; renvoie le nombre de fichiers isolés. */
    suspend fun isolate(games: List<Game>, romsRoot: String): Int {
        val log = mutableListOf<String>()
        for (g in games) {
            val dest = "${romsRoot.trimEnd('/')}/$FOLDER/${g.system}/${g.fileName}"
            if (!Cmd.validPath(g.path) || !Cmd.validPath(dest)) continue
            val ok = shell.exec("mkdir -p ${Cmd.quote(dest.substringBeforeLast('/'))} && ([ -e ${Cmd.quote(dest)} ] || mv -n ${Cmd.quote(g.path)} ${Cmd.quote(dest)}); [ -e ${Cmd.quote(g.path)} ] || echo OK").output.contains("OK")
            if (ok) log += "$dest\t${g.path}"
        }
        runCatching { logFile.writeText((runCatching { logFile.readLines() }.getOrDefault(emptyList()) + log).joinToString("\n")) }
        return log.size
    }

    /** Remet les fichiers isolés à leur place d'origine. */
    suspend fun restore(): Int {
        var n = 0
        for (l in runCatching { logFile.readLines() }.getOrDefault(emptyList()).reversed()) {
            val p = l.split('\t'); if (p.size != 2 || !Cmd.validPath(p[0]) || !Cmd.validPath(p[1])) continue
            if (shell.exec("[ -e ${Cmd.quote(p[1])} ] || mv -n ${Cmd.quote(p[0])} ${Cmd.quote(p[1])}; [ -e ${Cmd.quote(p[0])} ] || echo OK").output.contains("OK")) n++
        }
        runCatching { logFile.delete() }
        return n
    }

    /** Suppression définitive. Renvoie le nombre de fichiers supprimés. */
    suspend fun delete(games: List<Game>): Int {
        var n = 0
        for (g in games) {
            if (!Cmd.validPath(g.path)) continue
            if (shell.exec("rm -f ${Cmd.quote(g.path)}; [ -e ${Cmd.quote(g.path)} ] || echo OK").output.contains("OK")) n++
        }
        return n
    }
}
