package app.odinsetup.library

/**
 * Un émulateur ne peut lire un jeu reçu par lien que si son dossier a été choisi une fois dedans : Android refuse au shell (donc à Shizuku) le
 * droit d'accorder cette lecture à sa place. Ce fichier sait dire si l'émulateur a ce droit, et relit une commande « am start » pour que l'appli
 * puisse, sinon, ouvrir l'émulateur elle-même avec un lien vers ce jeu-là, qu'elle a le droit de prêter.
 */
object FolderGrants {
    /** Une ligne par émulateur (« UID … holds: ») puis ses dossiers ; « (nothing) » si aucun accord n'existe sur l'appareil. */
    const val COMMAND = "dumpsys activity permissions 2>/dev/null | grep -E 'UID -?[0-9]+ holds|externalstorage.documents/tree/|\\(nothing\\)'"

    enum class State { UNKNOWN, NONE, GRANTED }
    /** [tree] : dossier accordé qui contient le jeu (« primary:Roms/psp »), à mettre dans le lien ; null si l'état n'est pas [State.GRANTED]. */
    data class Access(val state: State, val tree: String? = null)

    private val owner = Regex("UID (-?\\d+) holds")
    // « …/tree/primary%3ARoms%2Fpsp [user 0][prefix] » : un accord sur un dossier entier. Un accord sur un seul fichier a « /document/ » derrière.
    private val tree = Regex("externalstorage\\.documents/tree/([^/\\s\\[}]+)(?=[\\s\\[}]|$)")

    fun access(dump: String, uid: Int, game: Game): Access {
        if ("holds" !in dump && "(nothing)" !in dump) return Access(State.UNKNOWN)
        val doc = GameLauncher.docId(game.path) ?: return Access(State.UNKNOWN)
        val mine = mutableSetOf<String>()
        var current = -2
        for (l in dump.lineSequence()) {
            owner.find(l)?.let { current = it.groupValues[1].toIntOrNull() ?: -2 }
            if (current == uid) tree.find(l)?.let { m -> runCatching { java.net.URLDecoder.decode(m.groupValues[1].replace("+", "%2B"), "UTF-8") }.getOrNull()?.let(mine::add) }
        }
        val own = GameLauncher.docId(game.dir)
        val best = mine.filter { t -> doc.startsWith(t.trimEnd('/') + "/") || t.endsWith(":") && doc.startsWith(t) }.maxByOrNull { it.length }
        return when {
            own != null && own in mine -> Access(State.GRANTED, own)
            best != null -> Access(State.GRANTED, best)
            else -> Access(State.NONE)
        }
    }

    /** Fichiers qui en citent d'autres à côté d'eux : prêter le seul fichier ne suffirait pas à lancer le jeu. */
    private val withNeighbours = setOf("cue", "gdi", "m3u", "ccd", "mds", "toc", "rpx", "xex", "elf", "wud")
    fun lendable(game: Game): Boolean = game.path.substringAfterLast('.', "").lowercase() !in withNeighbours
}

/** Ce que contient une commande « am start » de [GameLauncher], pour la rejouer depuis l'appli. */
data class LaunchIntent(
    val pkg: String, val cls: String, val action: String?, val categories: List<String>, val data: String?,
    val strings: Map<String, String>, val booleans: Map<String, Boolean>, val clear: Boolean,
) {
    companion object {
        /** Découpe comme le shell : entre apostrophes, tout est gardé tel quel ; '\'' est une apostrophe. */
        internal fun words(command: String): List<String> {
            val out = mutableListOf<String>(); val w = StringBuilder(); var inQuotes = false; var any = false
            var i = 0
            while (i < command.length) {
                val c = command[i]
                when {
                    c == '\'' -> { inQuotes = !inQuotes; any = true }
                    !inQuotes && c == '\\' && i + 1 < command.length -> { w.append(command[++i]); any = true }
                    !inQuotes && c == ' ' -> { if (any) { out += w.toString(); w.clear(); any = false } }
                    else -> { w.append(c); any = true }
                }
                i++
            }
            if (any) out += w.toString()
            return out
        }

        fun parse(command: String): LaunchIntent? {
            val w = words(command)
            if (w.size < 4 || w[0] != "am" || w[1] != "start") return null
            var component: String? = null; var action: String? = null; var data: String? = null; var clear = false
            val categories = mutableListOf<String>(); val strings = linkedMapOf<String, String>(); val booleans = linkedMapOf<String, Boolean>()
            var i = 2
            while (i < w.size) {
                fun next() = w.getOrNull(++i)
                when (w[i]) {
                    "-n" -> component = next()
                    "-a" -> action = next()
                    "-c" -> next()?.let(categories::add)
                    "-d" -> data = next()
                    "-e", "--es" -> { val k = next(); val v = next(); if (k != null && v != null) strings[k] = v }
                    "--ez" -> { val k = next(); val v = next(); if (k != null && v != null) booleans[k] = v == "true" }
                    "--activity-clear-task", "--activity-clear-top" -> clear = true
                    "--grant-read-uri-permission" -> {}
                    else -> return null   // une option que l'appli ne saurait pas rejouer : on garde la commande
                }
                i++
            }
            val (pkg, cls) = component?.split('/', limit = 2)?.takeIf { it.size == 2 } ?: return null
            return LaunchIntent(pkg, if (cls.startsWith(".")) pkg + cls else cls, action, categories, data, strings, booleans, clear)
        }
    }
}
