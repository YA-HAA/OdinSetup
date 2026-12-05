package app.odinsetup.booster

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// Shell privilégié (Shizuku). L'exécuteur n'accepte que des commandes construites ici.
// ---------------------------------------------------------------------------------------------

data class ShellResult(val exitCode: Int, val output: String) {
    val ok: Boolean get() = exitCode == 0
}

interface PrivilegedShell {
    /** Exécute [command] dans le shell Shizuku (uid 2000). [stdin] est envoyé sur l'entrée standard. */
    suspend fun exec(command: String, stdin: File? = null): ShellResult
}

object Cmd {
    private val pkg = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    private val safeValue = Regex("^[A-Za-z0-9._-]+$")


    /** Les noms de paquet viennent d'un JSON téléchargé : on les valide avant tout usage en shell. */
    fun validPackage(p: String) = pkg.matches(p)
    fun validValue(v: String) = safeValue.matches(v)

    /**
     * Chemin absolu sans saut de ligne, caractère nul ni segment « .. ». Les noms de ROM réels contiennent
     * parenthèses, crochets, apostrophes, « & »… : ils sont acceptés et protégés par [quote].
     */
    fun validPath(p: String) = p.startsWith("/") && p.none { it == '\n' || it == '\r' || it == '\u0000' } &&
        p.split('/').none { it == ".." }

    /** Guillemets simples pour sh : une apostrophe devient '\'' . */
    fun quote(path: String): String {
        require(validPath(path)) { "Chemin refusé : $path" }
        return "'" + path.replace("'", "'\\''") + "'"
    }
}

enum class SettingKey(val namespace: String, val key: String) {
    MIN_REFRESH("system", "min_refresh_rate"),
    PEAK_REFRESH("system", "peak_refresh_rate"),
    WINDOW_ANIM("global", "window_animation_scale"),
    TRANSITION_ANIM("global", "transition_animation_scale"),
    ANIMATOR("global", "animator_duration_scale"),
}

// ---------------------------------------------------------------------------------------------
// Sauvegarde des valeurs d'origine
// ---------------------------------------------------------------------------------------------

@Serializable
data class BoosterBackup(
    /** Valeur d'origine par réglage ; null = le réglage n'existait pas (on le supprime à la restauration). */
    val settings: MutableMap<String, String?> = mutableMapOf(),
    var dozeWasEnabled: Boolean? = null,
    val addedWhitelist: MutableList<String> = mutableListOf(),
    val disabledPackages: MutableList<String> = mutableListOf(),
    var fixedPerformanceTouched: Boolean = false,
)

interface BackupStore {
    fun load(): BoosterBackup?
    fun save(b: BoosterBackup)
    fun clear()
}

class FileBackupStore(private val file: File) : BackupStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    override fun load(): BoosterBackup? =
        file.takeIf { it.exists() }?.let { runCatching { json.decodeFromString(BoosterBackup.serializer(), it.readText()) }.getOrNull() }

    override fun save(b: BoosterBackup) { file.writeText(json.encodeToString(BoosterBackup.serializer(), b)) }
    override fun clear() { file.delete() }
}

data class StepResult(val label: String, val ok: Boolean, val detail: String = "")

/** Ce que l'utilisateur a coché dans l'assistant. */
data class BoostOptions(
    val refresh: Boolean = true,
    val animations: Boolean = true,
    val performance: Boolean = true,
    val doze: Boolean = true,
    val whitelist: Boolean = true,
)

// ---------------------------------------------------------------------------------------------
// Debloat : liste fermée de paquets connus. Rien d'autre ne peut être gelé.
// ---------------------------------------------------------------------------------------------

data class DebloatItem(val pkg: String, val label: String, val warning: String = "")

object DebloatCatalog {
    val items = listOf(
        DebloatItem("com.google.android.apps.wellbeing", "Bien-être numérique"),
        DebloatItem("com.google.android.googlequicksearchbox", "Application Google / Assistant",
            "Désactive la recherche Google, le widget et « Ok Google »."),
        DebloatItem("com.google.android.projection.gearhead", "Android Auto"),
        DebloatItem("com.android.printspooler", "Spouleur d'impression"),
        DebloatItem("com.android.bips", "Service d'impression par défaut"),
    )
    val allowed: Set<String> = items.map { it.pkg }.toSet()

    /** Paquets du constructeur (AYN) et du SoC (Qualcomm) : jamais gelés, même si la liste ci-dessus changeait un jour. */
    fun isProtected(pkg: String) = pkg.startsWith("com.ayn.") || pkg.startsWith("com.qualcomm.") || pkg.startsWith("vendor.qti.")
}

// ---------------------------------------------------------------------------------------------
// Booster
// ---------------------------------------------------------------------------------------------

class Booster(
    private val shell: PrivilegedShell,
    private val store: BackupStore,
    private val refreshHz: Float = 120f,
) {
    private fun hz() = String.format(Locale.US, "%.1f", refreshHz)

    /**
     * Applique les réglages. La sauvegarde est écrite AVANT toute modification et jamais écrasée
     * par un second appel (sinon on sauvegarderait des valeurs déjà modifiées).
     */
    suspend fun applyBoost(emulatorPackages: Collection<String>, opts: BoostOptions = BoostOptions()): List<StepResult> {
        val steps = mutableListOf<StepResult>()
        val b = store.load() ?: BoosterBackup()

        if (b.settings.isEmpty()) {
            for (k in SettingKey.entries) {
                val r = shell.exec("settings get ${k.namespace} ${k.key}")
                b.settings[k.name] = r.output.trim().takeIf { r.ok && it.isNotEmpty() && it != "null" }
            }
        }
        if (b.dozeWasEnabled == null) {
            val r = shell.exec("dumpsys deviceidle enabled")
            b.dozeWasEnabled = r.output.trim().lines().lastOrNull()?.trim() != "0"
        }
        store.save(b)

        suspend fun run(label: String, cmd: String) {
            val r = shell.exec(cmd)
            val failed = !r.ok || r.output.contains("Unknown command", true) || r.output.startsWith("Error", true)
            steps += StepResult(label, !failed, r.output.trim())
        }

        if (opts.refresh) {
            run("Écran ${hz()} Hz (min)", "settings put system min_refresh_rate ${hz()}")
            run("Écran ${hz()} Hz (max)", "settings put system peak_refresh_rate ${hz()}")
        }
        if (opts.animations) {
            run("Animation fenêtres 0", "settings put global window_animation_scale 0.0")
            run("Animation transitions 0", "settings put global transition_animation_scale 0.0")
            run("Animation durée 0", "settings put global animator_duration_scale 0.0")
        }
        if (opts.performance) {
            b.fixedPerformanceTouched = true
            store.save(b)
            run("Mode performance fixe", "cmd power set-fixed-performance-mode-enabled true")
        }
        if (opts.doze) run("Doze désactivé", "dumpsys deviceidle disable")
        if (!opts.whitelist) return steps

        val current = shell.exec("dumpsys deviceidle whitelist").output
        for (pkg in emulatorPackages.distinct().filter(Cmd::validPackage)) {
            if (isWhitelisted(current, pkg)) { steps += StepResult("Whitelist batterie $pkg", true, "déjà présent"); continue }
            val r = shell.exec("dumpsys deviceidle whitelist +$pkg")
            if (r.ok) { b.addedWhitelist += pkg; store.save(b) }
            steps += StepResult("Whitelist batterie $pkg", r.ok, r.output.trim())
        }
        return steps
    }

    /** Remet les valeurs d'origine. La sauvegarde n'est supprimée que si tout a réussi. */
    suspend fun restore(): List<StepResult> {
        val b = store.load() ?: return listOf(StepResult("Restauration", true, "Rien à restaurer."))
        val steps = mutableListOf<StepResult>()
        suspend fun run(label: String, cmd: String) {
            val r = shell.exec(cmd)
            steps += StepResult(label, r.ok, r.output.trim())
        }
        for ((name, original) in b.settings) {
            val k = SettingKey.entries.firstOrNull { it.name == name } ?: continue
            if (original == null) run("Supprime ${k.key}", "settings delete ${k.namespace} ${k.key}")
            else if (Cmd.validValue(original)) run("Remet ${k.key} = $original", "settings put ${k.namespace} ${k.key} $original")
            else steps += StepResult("Remet ${k.key}", false, "valeur d'origine inattendue, ignorée")
        }
        if (b.fixedPerformanceTouched) run("Performance fixe off", "cmd power set-fixed-performance-mode-enabled false")
        if (b.dozeWasEnabled != false) run("Doze réactivé", "dumpsys deviceidle enable")
        for (pkg in b.addedWhitelist.filter(Cmd::validPackage)) run("Retire de la whitelist $pkg", "dumpsys deviceidle whitelist -$pkg")
        for (pkg in b.disabledPackages.filter(Cmd::validPackage)) run("Réactive $pkg", "pm enable --user 0 $pkg")
        if (steps.all { it.ok }) store.clear()
        return steps
    }

    suspend fun disable(pkg: String): StepResult {
        if (pkg !in DebloatCatalog.allowed || DebloatCatalog.isProtected(pkg) || !Cmd.validPackage(pkg)) return StepResult("Gel $pkg", false, "Paquet hors de la liste autorisée.")
        val r = shell.exec("pm disable-user --user 0 $pkg")
        if (r.ok) {
            val b = store.load() ?: BoosterBackup()
            if (pkg !in b.disabledPackages) b.disabledPackages += pkg
            store.save(b)
        }
        return StepResult("Gel $pkg", r.ok, r.output.trim())
    }

    suspend fun enable(pkg: String): StepResult {
        if (!Cmd.validPackage(pkg)) return StepResult("Réactivation $pkg", false, "Nom de paquet invalide.")
        val r = shell.exec("pm enable --user 0 $pkg")
        if (r.ok) store.load()?.let { it.disabledPackages.remove(pkg); store.save(it) }
        return StepResult("Réactivation $pkg", r.ok, r.output.trim())
    }

    /** « Nettoyer la RAM maintenant » : ferme les processus d'arrière-plan. */
    suspend fun killBackground(): StepResult {
        val r = shell.exec("am kill-all")
        return StepResult("Nettoyage RAM", r.ok, r.output.trim())
    }

    companion object {
        /** Lignes du type "user,com.pkg,10123" ou "system-excidle,com.pkg,1000". */
        fun isWhitelisted(dump: String, pkg: String): Boolean =
            dump.lineSequence().any { it.split(',').getOrNull(1)?.trim() == pkg }
    }
}
