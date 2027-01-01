package app.odinsetup.library

import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Temps de jeu réel : le temps où l'émulateur était vraiment à l'écran, lu dans le journal d'utilisation d'Android (`dumpsys usagestats`, par
 * Shizuku). Quitter le jeu et revenir dans l'appli trois heures plus tard ne compte donc plus comme trois heures de jeu.
 */
object PlayClock {
    private val line = Regex("time=\"([0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2})\"\\s+type=([A-Z_]+)\\s+package=([A-Za-z0-9_.]+)(?:\\s+class=(\\S+))?(?:\\s+instanceId=(\\d+))?")
    private val starts = setOf("ACTIVITY_RESUMED", "MOVE_TO_FOREGROUND")
    private val stops = setOf("ACTIVITY_PAUSED", "ACTIVITY_STOPPED", "ACTIVITY_DESTROYED", "MOVE_TO_BACKGROUND")

    /** Commande à passer au shell : seulement les lignes de cette appli, dans l'ordre. [pkg] doit déjà avoir été validé. */
    fun command(pkg: String): String = "dumpsys usagestats 2>/dev/null | grep -F 'package=$pkg ' | grep -E 'type=(ACTIVITY_|MOVE_TO_)' | tail -n 400"

    /**
     * Secondes passées à l'écran par [pkg] entre [since] et [now] (millisecondes). null si le journal ne dit rien de cette appli dans
     * l'intervalle : l'appelant garde alors son propre calcul.
     */
    fun seconds(text: String, pkg: String, since: Long, now: Long): Long? {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        // Un écran se reconnaît à son numéro (à défaut, à son nom) : un émulateur en enchaîne plusieurs, et Android signale la fin du premier
        // une seconde après le début du suivant. Le compte ne s'arrête que lorsque plus aucun n'est affiché.
        val events = line.findAll(text).filter { it.groupValues[3] == pkg }.mapNotNull { m ->
            val screen = m.groupValues[5].ifEmpty { m.groupValues[4] }
            try { fmt.parse(m.groupValues[1])?.time?.let { Triple(it, m.groupValues[2], screen) } } catch (e: ParseException) { null }
        }.distinct().sortedBy { it.first }.toList()
        // Le journal arrondit à la seconde : le démarrage peut sembler un rien plus tôt que le lancement.
        val inside = events.filter { it.first in since - 2000..now + 2000 }
        if (inside.none { it.second in starts }) return null
        var total = 0L
        var from = 0L
        val shown = mutableSetOf<String>()
        for ((at, type, screen) in inside) {
            if (type in starts) { if (shown.isEmpty()) from = at; shown += screen }
            else if (type in stops && shown.remove(screen) && shown.isEmpty()) total += (at - from).coerceAtLeast(0)
        }
        if (shown.isNotEmpty()) total += (now - from).coerceAtLeast(0)
        return total / 1000
    }
}
