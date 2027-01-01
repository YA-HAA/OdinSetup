package app.odinsetup.library

import app.odinsetup.autosetup.RomOrganizer
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import java.io.File

/** Tout ce qui forme un jeu sur l'appareil : le fichier affiché ([main]) et ce qui va avec ([extra] : pistes, disques cités). [folder] : [main] est un dossier entier. */
data class GameParts(val main: String, val extra: List<String> = emptyList(), val folder: Boolean = false) {
    val all: List<String> get() = listOf(main) + extra
}

/** Retrouve les fichiers d'un jeu : sans cela, supprimer un .cue ou un .m3u laisserait ses pistes (des centaines de Mo) derrière lui. */
class GameFiles(private val shell: PrivilegedShell) {
    companion object {
        private val sheets = setOf("cue", "gdi", "m3u")

        /** Fichiers cités par une feuille de disque, à côté d'elle. */
        fun cited(sheetPath: String, text: String): List<String> = when (RomOrganizer.ext(sheetPath)) {
            "cue" -> DiscFormats.cueFiles(text)
            "gdi" -> DiscFormats.gdiTracks(text).map { it.second }
            "m3u" -> DiscFormats.m3uFiles(text)
            else -> emptyList()
        }.mapNotNull { DiscFormats.sibling(sheetPath, it) }.distinct()

        /**
         * Dossier entier d'un jeu installé « en vrac » : .rpx rangé dans « code » (Wii U), default.xex (Xbox 360). Toujours un sous-dossier
         * du dossier de la console, jamais celui-ci ; null pour un jeu en un seul fichier.
         */
        fun wholeFolder(g: Game): String? {
            val dir = g.path.substringBeforeLast('/')
            val folder = when {
                g.system == "wiiu" && RomOrganizer.ext(g.path) == "rpx" && dir.substringAfterLast('/').equals("code", true) -> dir.substringBeforeLast('/')
                g.system == "xbox360" && g.fileName.equals("default.xex", true) -> dir
                else -> return null
            }
            return folder.takeIf { it.startsWith(g.dir.trimEnd('/') + "/") && it.length > g.dir.trimEnd('/').length + 1 && Cmd.validPath(it) }
        }
    }

    private suspend fun text(path: String) = shell.exec("head -c 65536 ${Cmd.quote(path)} 2>/dev/null").output

    /** Fichiers de chaque jeu. Un fichier cité aussi par une feuille qui reste (deux .cue pour les mêmes pistes) est laissé en place. */
    suspend fun of(games: List<Game>): Map<Game, GameParts> {
        val out = LinkedHashMap<Game, GameParts>()
        val seen = HashMap<String, List<String>>()
        suspend fun cites(sheet: String): List<String> = seen.getOrPut(sheet) { cited(sheet, text(sheet)) }
        for (g in games) {
            if (!Cmd.validPath(g.path) || !g.path.startsWith(g.dir.trimEnd('/') + "/")) continue
            val folder = wholeFolder(g)
            when {
                folder != null -> out[g] = GameParts(folder, folder = true)
                // Jeu Switch « dossier extrait » : le chemin du jeu est un dossier, sans extension connue.
                g.system == "switch" && shell.exec("[ -d ${Cmd.quote(g.path)} ] && echo DOSSIER").output.contains("DOSSIER") -> out[g] = GameParts(g.path, folder = true)
                RomOrganizer.ext(g.path) in sheets -> {
                    val first = cites(g.path)
                    out[g] = GameParts(g.path, (first + first.filter { RomOrganizer.ext(it) in sheets }.flatMap { cites(it) }).distinct() - g.path)
                }
                else -> out[g] = GameParts(g.path)
            }
        }
        val leaving = out.values.flatMap { it.all }.toSet()
        val dirs = out.values.filter { it.extra.isNotEmpty() }.flatMap { p -> p.all.map { it.substringBeforeLast('/') } }.distinct()
        if (dirs.isEmpty()) return out
        val kept = HashSet<String>()
        for (chunk in dirs.chunked(20)) {
            val list = shell.exec("find ${chunk.joinToString(" ") { Cmd.quote(it) }} -maxdepth 1 -type f 2>/dev/null").output.lines().map { it.trim() }
            for (sheet in list) if (RomOrganizer.ext(sheet) in sheets && sheet !in leaving && Cmd.validPath(sheet)) kept += cites(sheet)
        }
        return if (kept.isEmpty()) out else out.mapValuesTo(LinkedHashMap()) { (_, p) -> p.copy(extra = p.extra.filter { it !in kept }) }
    }

    /** Place occupée, en octets. */
    suspend fun size(parts: Collection<GameParts>): Long {
        var ko = 0L
        for (chunk in parts.flatMap { it.all }.filter(Cmd::validPath).chunked(60))
            ko += shell.exec("du -sk ${chunk.joinToString(" ") { Cmd.quote(it) }} 2>/dev/null").output.lines().sumOf { it.trim().substringBefore('\t').substringBefore(' ').toLongOrNull() ?: 0L }
        return ko * 1024
    }
}

/** Un jeu déplacé dans un dossier de l'appli : [id] où est son fichier principal, [game] d'où il vient, [files] où est chaque fichier → d'où il vient. */
data class StoredGame(val id: String, val game: String, val files: List<Pair<String, String>>)

/**
 * Jeux déplacés hors de la bibliothèque, dans un dossier qui commence par « _ » (la bibliothèque ne le lit pas) : les ROMs abîmées
 * (« _ROMs abimees ») et la corbeille (« _Corbeille »). Rien n'est perdu : chaque fichier peut revenir à sa place.
 */
class RomQuarantine(private val shell: PrivilegedShell, private val logFile: File, private val folder: String = FOLDER) {
    companion object {
        const val FOLDER = "_ROMs abimees"
        const val TRASH = "_Corbeille"
    }

    private val files = GameFiles(shell)

    fun canUndo() = logFile.exists() && logFile.length() > 0

    /**
     * Journal, une ligne par fichier : où il est, d'où il vient, puis l'identifiant et le chemin du jeu dont il fait partie (absents des
     * anciennes versions : chaque fichier est alors un jeu à lui seul). Le même jeu supprimé deux fois donne deux entrées distinctes.
     */
    fun stored(): List<StoredGame> = runCatching { logFile.readLines() }.getOrDefault(emptyList()).map { it.split('\t') }
        .filter { it.size >= 2 && Cmd.validPath(it[0]) && Cmd.validPath(it[1]) }.groupBy { it.getOrElse(2) { _ -> it[0] } }
        .map { (id, rows) -> StoredGame(id, rows.first().let { it.getOrElse(3) { _ -> it[1] } }, rows.map { it[0] to it[1] }) }

    private fun write(list: List<StoredGame>) {
        runCatching {
            if (list.isEmpty()) logFile.delete()
            else logFile.writeText(list.joinToString("\n") { s -> s.files.joinToString("\n") { "${it.first}\t${it.second}\t${s.id}\t${s.game}" } })
        }
    }

    private suspend fun move(from: String, to: String): Boolean =
        shell.exec("mkdir -p ${Cmd.quote(to.substringBeforeLast('/'))} && ([ -e ${Cmd.quote(to)} ] || mv -n ${Cmd.quote(from)} ${Cmd.quote(to)}); [ -e ${Cmd.quote(from)} ] || echo OK").output.contains("OK")

    /** Déplace chaque jeu, avec toutes ses pistes, dans <racine des jeux>/<dossier>/<même rangement> ; renvoie les jeux déplacés. */
    suspend fun isolate(games: List<Game>, romsRoot: String): List<Game> {
        val root = romsRoot.trimEnd('/')
        val before = stored()
        val used = before.flatMap { s -> s.files.map { it.first } }.toMutableSet()
        val added = ArrayList<StoredGame>()
        val done = ArrayList<Game>()
        for ((g, parts) in files.of(games)) {
            val moved = ArrayList<Pair<String, String>>()
            for ((i, f) in parts.all.withIndex()) {
                if (!f.startsWith("$root/") || !Cmd.validPath(f)) { if (i == 0) break else continue }
                // Un jeu du même nom est déjà là : le nouveau reçoit un numéro (son vrai nom est gardé dans le journal).
                val base = "$root/$folder/${f.removePrefix("$root/")}"
                val dest = (listOf(base) + (2..50).map { "$base~$it" }).firstOrNull { it !in used && Cmd.validPath(it) } ?: break
                if (move(f, dest)) { moved += dest to f; used += dest } else if (i == 0) break
            }
            if (moved.isEmpty()) continue
            added += StoredGame(moved.first().first, g.path, moved)
            done += g
            dropEmptyFolder(g)
        }
        write(before + added)
        return done
    }

    /** Remet des jeux à leur place d'origine (ceux dont l'identifiant est dans [only], tous s'il est null). Renvoie leur nombre ; ceux qui n'ont pas pu revenir restent dans le journal. */
    suspend fun restore(only: Set<String>? = null): Int {
        var n = 0
        val left = ArrayList<StoredGame>()
        for (s in stored()) {
            if (only != null && s.id !in only) { left += s; continue }
            val stuck = s.files.filter { (now, origin) ->
                !shell.exec("mkdir -p ${Cmd.quote(origin.substringBeforeLast('/'))}; [ -e ${Cmd.quote(origin)} ] || mv -n ${Cmd.quote(now)} ${Cmd.quote(origin)}; [ -e ${Cmd.quote(now)} ] || echo OK").output.contains("OK")
            }
            if (stuck.isEmpty()) n++ else left += s.copy(files = stuck)
        }
        write(left)
        return n
    }

    /** Vide le dossier : seuls les fichiers que l'appli y a mis sont effacés. Renvoie les jeux effacés. */
    suspend fun empty(romsRoot: String): List<String> {
        val inside = "${romsRoot.trimEnd('/')}/$folder/"
        val gone = ArrayList<String>()
        val left = ArrayList<StoredGame>()
        for (s in stored()) {
            val stuck = s.files.filter { (now, _) -> !now.startsWith(inside) || !erase(now) }
            if (stuck.isEmpty()) gone += s.game else left += s.copy(files = stuck)
        }
        write(left)
        // Les sous-dossiers restés vides (rmdir ne touche jamais à un dossier qui contient quelque chose).
        shell.exec("find ${Cmd.quote(inside.trimEnd('/'))} -depth -type d -exec rmdir {} \\; 2>/dev/null")
        return gone
    }

    /** Place occupée par ce qui a été mis de côté, en octets. */
    suspend fun size(): Long = files.size(stored().map { s -> GameParts(s.files.first().first, s.files.drop(1).map { it.first }) })

    private suspend fun erase(path: String): Boolean =
        Cmd.validPath(path) && shell.exec("rm -rf ${Cmd.quote(path)}; [ -e ${Cmd.quote(path)} ] || echo OK").output.contains("OK")

    /** Suppression définitive des jeux, pistes comprises. Renvoie les jeux supprimés. */
    suspend fun delete(games: List<Game>): List<Game> {
        val done = ArrayList<Game>()
        for ((g, parts) in files.of(games)) {
            val root = g.dir.trimEnd('/') + "/"
            // Un jeu en fichier s'efface sans « -r » : seul un vrai dossier de jeu, sous celui de sa console, est effacé en entier.
            val ok = if (parts.folder) parts.main.startsWith(root) && parts.main.length > root.length && erase(parts.main)
                else shell.exec("rm -f ${Cmd.quote(parts.main)}; [ -e ${Cmd.quote(parts.main)} ] || echo OK").output.contains("OK")
            if (!ok) continue
            for (f in parts.extra) if (f.startsWith(root) && Cmd.validPath(f)) shell.exec("rm -f ${Cmd.quote(f)}")
            dropEmptyFolder(g)
            done += g
        }
        return done
    }

    /** Le sous-dossier du jeu, s'il en avait un et qu'il est maintenant vide. */
    private suspend fun dropEmptyFolder(g: Game) {
        val dir = g.path.substringBeforeLast('/')
        if (dir.startsWith(g.dir.trimEnd('/') + "/")) shell.exec("rmdir ${Cmd.quote(dir)} 2>/dev/null")
    }
}
