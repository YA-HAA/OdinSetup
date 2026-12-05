package app.odinsetup.autosetup

import app.odinsetup.booster.Booster
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Journal de tout ce que l'appli a créé ou installé, pour pouvoir tout annuler.
 * Seul ce qui est noté ici est retiré : jamais un fichier qui existait avant, jamais une ROM.
 */
@Serializable
data class JournalData(
    /** Applis installées par Odin Setup (absentes avant). */
    val installedPackages: MutableSet<String> = linkedSetOf(),
    /** Fichiers créés (cœurs, pilotes, configs créées de zéro). */
    val createdFiles: MutableSet<String> = linkedSetOf(),
    /** Dossiers créés par l'appli : retirés seulement s'ils sont vides. */
    val createdDirs: MutableSet<String> = linkedSetOf(),
    /** Dossiers créés et remplis par l'appli elle-même (info, shaders RetroArch) : retirés entièrement. */
    val createdTrees: MutableSet<String> = linkedSetOf(),
    /** Dossiers de destination des ROMs (pour retrouver le journal des déplacements). */
    val romRoots: MutableSet<String> = linkedSetOf(),
)

class SetupJournal(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    @Volatile private var data: JournalData = load()

    private fun load(): JournalData =
        file.takeIf { it.exists() }?.let { runCatching { json.decodeFromString(JournalData.serializer(), it.readText()) }.getOrNull() } ?: JournalData()

    @Synchronized private fun save() {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp"); tmp.writeText(json.encodeToString(JournalData.serializer(), data)); tmp.renameTo(file)
    }

    @Synchronized fun snapshot(): JournalData = data.copy(
        installedPackages = LinkedHashSet(data.installedPackages), createdFiles = LinkedHashSet(data.createdFiles),
        createdDirs = LinkedHashSet(data.createdDirs), createdTrees = LinkedHashSet(data.createdTrees), romRoots = LinkedHashSet(data.romRoots),
    )

    @Synchronized fun addPackage(p: String) { if (data.installedPackages.add(p)) save() }
    @Synchronized fun removePackage(p: String) { if (data.installedPackages.remove(p)) save() }
    @Synchronized fun addFile(p: String) { if (data.createdFiles.add(p)) save() }
    @Synchronized fun addDir(p: String) { if (data.createdDirs.add(p)) save() }
    @Synchronized fun addTree(p: String) { if (data.createdTrees.add(p)) save() }
    @Synchronized fun addRomRoot(p: String) { if (data.romRoots.add(p)) save() }
    @Synchronized fun clear() { data = JournalData(); file.delete() }
    @Synchronized fun replace(d: JournalData) { data = d; save() }

    val isEmpty: Boolean get() = data.let { it.installedPackages.isEmpty() && it.createdFiles.isEmpty() && it.createdDirs.isEmpty() && it.createdTrees.isEmpty() }
}

/** mkdir -p qui note dans le journal chaque dossier qui n'existait pas encore. */
suspend fun PrivilegedShell.mkdirsJournaled(path: String, journal: SetupJournal?) {
    if (journal != null) {
        // du plus haut au plus profond : /storage/emulated/0/ROMs puis /storage/emulated/0/ROMs/gba
        val parts = path.trimEnd('/').split('/').filter { it.isNotEmpty() }
        var cur = ""
        for (seg in parts) {
            cur += "/$seg"
            if (cur.count { it == '/' } <= 3) continue // jamais /storage, /storage/emulated, /storage/emulated/0
            if (!exec("[ -d ${Cmd.quote(cur)} ] && echo Y").output.contains("Y")) journal.addDir(cur)
        }
    }
    exec("mkdir -p ${Cmd.quote(path)}")
}

data class ResetOptions(
    val restoreSystem: Boolean = true,
    val restoreConfigs: Boolean = true,
    val uninstallApps: Boolean = true,
    val removeFiles: Boolean = true,
    val putRomsBack: Boolean = true,
)

/**
 * « Tout annuler » : remet l'appareil comme avant Odin Setup, sans jamais supprimer une ROM.
 * Ordre : ROMs remises en place → configs restaurées (.bak) → applis désinstallées → fichiers créés retirés
 * → dossiers vides retirés → réglages Android d'origine.
 */
class ResetManager(
    private val shell: PrivilegedShell,
    private val journal: SetupJournal,
    private val booster: Booster,
    private val injector: ConfigInjector,
    private val romOrganizers: List<RomOrganizer>,
    private val profile: List<ConfigTarget>,
    /** Désinstallation de secours avec confirmation Android (si `pm uninstall` est refusé). */
    private val uninstallWithConfirmation: suspend (String) -> Boolean,
) {
    suspend fun run(o: ResetOptions, onProgress: (Float, String?) -> Unit = { _, _ -> }, log: suspend (String, Boolean) -> Unit) {
        val j = journal.snapshot()
        val remaining = journal.snapshot()
        val pkgs = if (o.uninstallApps) j.installedPackages.filter(Cmd::validPackage) else emptyList()
        val units = (if (o.putRomsBack) 1 else 0) + (if (o.restoreConfigs) 1 else 0) + pkgs.size + (if (o.removeFiles) 1 else 0) + (if (o.restoreSystem) 1 else 0)
        var done = 0
        fun tick(item: String?) { done++; onProgress(if (units == 0) 1f else done / units.toFloat(), item) }
        onProgress(0f, null)

        if (o.putRomsBack) {
            log("▶ ROMs remises à leur emplacement d'origine", false)
            var n = 0
            for (org in romOrganizers) org.undo().forEach { r -> n++; log(r, r.startsWith("échec")) }
            if (n == 0) log("Aucun déplacement de ROM à annuler.", false)
            remaining.romRoots.clear()
            tick("ROMs remises en place")
        }
        if (o.restoreConfigs) {
            log("▶ Configurations d'origine (.bak)", false)
            injector.restoreBackups(profile).filter { !it.message.startsWith("aucune") }.forEach { log("${it.target} : ${it.message}", !it.ok) }
            tick("Configurations restaurées")
        }
        if (o.uninstallApps) {
            log("▶ Désinstallation des applis installées par Odin Setup (${j.installedPackages.size})", false)
            for (p in pkgs) {
                onProgress(done / units.toFloat(), "Désinstallation de $p")
                val r = shell.exec("pm uninstall $p")
                val ok = r.ok && r.output.contains("Success") || uninstallWithConfirmation(p)
                if (ok) remaining.installedPackages.remove(p)
                log((if (ok) "désinstallé : " else "toujours installé : ") + p, !ok)
                tick("$p traité")
            }
        }
        if (o.removeFiles) {
            log("▶ Fichiers et dossiers créés par Odin Setup", false)
            for (f in j.createdFiles.filter(Cmd::validPath)) {
                shell.exec("rm -f ${Cmd.quote(f)}"); remaining.createdFiles.remove(f)
            }
            for (t in j.createdTrees.filter(Cmd::validPath).filter { it.count { c -> c == '/' } >= 4 }) {
                shell.exec("rm -rf ${Cmd.quote(t)}"); remaining.createdTrees.remove(t)
            }
            if (j.createdFiles.isNotEmpty() || j.createdTrees.isNotEmpty()) log("${j.createdFiles.size} fichier(s) et ${j.createdTrees.size} dossier(s) d'assets retirés.", false)
            // dossiers : du plus profond au moins profond, rmdir échoue s'il reste quelque chose (ex. tes ROMs)
            for (d in j.createdDirs.filter(Cmd::validPath).sortedByDescending { it.count { c -> c == '/' } }) {
                val r = shell.exec("rmdir ${Cmd.quote(d)} 2>&1")
                if (r.ok) { remaining.createdDirs.remove(d); log("dossier retiré : $d", false) }
                else if (shell.exec("[ -d ${Cmd.quote(d)} ] && echo Y").output.contains("Y")) { remaining.createdDirs.remove(d); log("gardé (contient d'autres fichiers, on ne le suit plus) : $d", false) }
                else remaining.createdDirs.remove(d)
            }
            tick("Fichiers retirés")
        }
        if (o.restoreSystem) {
            log("▶ Réglages Android d'origine", false)
            booster.restore().forEach { log((if (it.ok) "OK  " else "ÉCHEC  ") + it.label, !it.ok) }
            tick("Réglages Android restaurés")
        }
        journal.replace(remaining)
        log(if (journal.isEmpty) "Terminé : l'appareil est revenu à son état d'avant Odin Setup." else "Terminé, avec des éléments restants (voir ci-dessus). Tu peux relancer « Tout annuler ».", !journal.isEmpty)
    }
}
