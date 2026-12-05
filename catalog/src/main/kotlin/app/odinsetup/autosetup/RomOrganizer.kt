package app.odinsetup.autosetup

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell

data class PlannedMove(val from: String, val to: String)
data class RomPlan(val moves: List<PlannedMove>, val ambiguous: List<String>, val biosMoves: List<PlannedMove>)

/**
 * Plan de tri des ROMs et BIOS. Ne déplace rien tant que [execute] n'est pas appelé avec confirmation.
 * Jamais de suppression, jamais d'écrasement (mv -n). Chaque déplacement est journalisé pour [undo].
 */
class RomOrganizer(
    private val shell: PrivilegedShell,
    private val romsRoot: String = "/storage/emulated/0/ROMs",
    private val biosRoot: String = "/storage/emulated/0/BIOS",
    private val logPath: String = "/storage/emulated/0/ROMs/.odinsetup_moves.log",
) {
    companion object {
        /** Extensions sans ambiguïté. .iso / .bin / .cue / .chd / .img sont volontairement absentes. */
        val byExtension: Map<String, String> = mapOf(
            "gba" to "gba", "gbc" to "gbc", "gb" to "gb", "nes" to "nes",
            "sfc" to "snes", "smc" to "snes", "nds" to "nds",
            "3ds" to "3ds", "cci" to "3ds", "cxi" to "3ds",
            "nsp" to "switch", "xci" to "switch",
            "gcm" to "gc", "gcz" to "gc", "rvz" to "gc", "wbfs" to "wii",
            "cso" to "psp", "pbp" to "psp", "gdi" to "dreamcast", "cdi" to "dreamcast",
            "z64" to "n64", "n64" to "n64", "v64" to "n64",
            "md" to "megadrive", "gen" to "megadrive", "sms" to "mastersystem", "gg" to "gamegear",
        )
        private val biosName = Regex("^(scph\\d+|ps2-\\d+.*|dc_boot|dc_flash|gba_bios|bios\\d*)\\.(bin|rom)$", RegexOption.IGNORE_CASE)

        fun classify(path: String): String? {
            val ext = path.substringAfterLast('.', "").lowercase()
            return byExtension[ext]
        }

        fun isBios(path: String) = biosName.matches(path.substringAfterLast('/'))
    }

    /** [roots] : dossiers à parcourir (ex. /storage/emulated/0/Download, carte SD). */
    suspend fun plan(roots: List<String>): RomPlan {
        val moves = mutableListOf<PlannedMove>()
        val bios = mutableListOf<PlannedMove>()
        val ambiguous = mutableListOf<String>()
        for (root in roots.filter(Cmd::validPath)) {
            val listing = shell.exec("find ${Cmd.quote(root)} -type f 2>/dev/null").output
            for (p in listing.lineSequence().map { it.trim() }.filter { it.startsWith("/") }) {
                if (p.startsWith("$romsRoot/") || p.startsWith("$biosRoot/")) continue // déjà rangé
                when {
                    isBios(p) -> bios += PlannedMove(p, "$biosRoot/${p.substringAfterLast('/')}")
                    classify(p) != null -> moves += PlannedMove(p, "$romsRoot/${classify(p)}/${p.substringAfterLast('/')}")
                    p.substringAfterLast('.', "").lowercase() in setOf("iso", "bin", "cue", "chd", "img") -> ambiguous += p
                }
            }
        }
        return RomPlan(moves, ambiguous, bios)
    }

    /** Déplace uniquement ce qui est dans le plan, sans écraser. À n'appeler qu'après confirmation de l'utilisateur. */
    suspend fun execute(plan: RomPlan, confirmed: Boolean): List<String> {
        require(confirmed) { "Déplacement non confirmé par l'utilisateur." }
        val report = mutableListOf<String>()
        for (m in plan.moves + plan.biosMoves) {
            if (!Cmd.validPath(m.from) || !Cmd.validPath(m.to)) { report += "ignoré (chemin non sûr) : ${m.from}"; continue }
            shell.exec("mkdir -p ${Cmd.quote(m.to.substringBeforeLast('/'))}")
            val r = shell.exec("mv -n ${Cmd.quote(m.from)} ${Cmd.quote(m.to)} && echo '${m.from}\t${m.to}' >> ${Cmd.quote(logPath)}")
            report += if (r.ok) "déplacé : ${m.from} -> ${m.to}" else "échec : ${m.from}"
        }
        return report
    }

    /** Annule les déplacements journalisés (remet chaque fichier à son emplacement d'origine s'il est libre). */
    suspend fun undo(): List<String> {
        val log = shell.exec("cat ${Cmd.quote(logPath)}").output
        val report = mutableListOf<String>()
        for (line in log.lineSequence().filter { it.contains('\t') }.toList().reversed()) {
            val (from, to) = line.split('\t', limit = 2)
            if (!Cmd.validPath(from) || !Cmd.validPath(to)) continue
            shell.exec("mkdir -p ${Cmd.quote(from.substringBeforeLast('/'))}")
            val r = shell.exec("mv -n ${Cmd.quote(to)} ${Cmd.quote(from)}")
            report += if (r.ok) "remis : $from" else "échec : $from"
        }
        return report
    }
}
