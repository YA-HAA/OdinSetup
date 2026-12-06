package app.odinsetup.autosetup

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell

/**
 * Un fichier créé par le shell Shizuku dans Android/data/<paquet> appartient à « shell » (droits rw-rw----) :
 * l'émulateur ne peut alors ni le lire ni le réécrire, et perd ses réglages (ex. dossier de jeux de Dolphin)
 * à chaque fermeture. On ouvre donc ces fichiers et dossiers à l'appli.
 * Les dossiers gardent le bit setgid (2777) : sans lui, les fichiers que l'émulateur recrée perdent le groupe
 * ext_data_rw et deviennent illisibles pour le shell (« écriture refusée » au Réappliquer suivant).
 */
object SharedAccess {
    private const val D = "/sdcard/Android/data"

    /** Ouvre un fichier (et son dossier) qu'on vient d'écrire. Sans effet hors d'Android/data. */
    suspend fun open(shell: PrivilegedShell, path: String) {
        if (!path.startsWith("$D/") && !path.startsWith("/storage/emulated/0/Android/data/")) return
        shell.exec("chmod 666 ${Cmd.quote(path)} 2>/dev/null")
        shell.exec("chmod 2777 ${Cmd.quote(path.substringBeforeLast('/'))} 2>/dev/null")
    }

    /** Ouvre tout ce qui appartient à « shell » dans les données de [pkg]. Renvoie le nombre d'éléments encore fermés à l'appli. */
    suspend fun repair(shell: PrivilegedShell, pkg: String): Int {
        if (!Cmd.validPackage(pkg)) return 0
        val dir = "$D/$pkg"
        shell.exec("find $dir -user shell -type d -exec chmod 2777 {} + 2>/dev/null")
        shell.exec("find $dir -user shell -type f -exec chmod 666 {} + 2>/dev/null")
        return closed(shell, pkg)
    }

    /** Vrai si le shell peut lire et écrire [path]. */
    suspend fun usable(shell: PrivilegedShell, path: String) =
        !shell.exec("{ [ -r ${Cmd.quote(path)} ] && [ -w ${Cmd.quote(path)} ]; } || echo FERME").output.contains("FERME")

    /** Nombre de fichiers/dossiers de [pkg] appartenant à « shell » que l'appli ne peut pas écrire. */
    suspend fun closed(shell: PrivilegedShell, pkg: String): Int {
        if (!Cmd.validPackage(pkg)) return 0
        return shell.exec("find $D/$pkg -user shell ! -perm -002 2>/dev/null | wc -l").output.trim().toIntOrNull() ?: 0
    }
}
