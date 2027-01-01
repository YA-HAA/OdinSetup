package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.autosetup.BiosCheck
import app.odinsetup.autosetup.GamingImporter
import app.odinsetup.autosetup.LanFetcher
import app.odinsetup.autosetup.UrlRestorer
import app.odinsetup.booster.Cmd
import app.odinsetup.util.attempt
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Dossier Gaming : création, import, restauration, présence des BIOS. */
class GamingFeature(vm: AppViewModel) : Feature(vm) {
    fun createGamingTree() {
        if (state.value.importRunning || !requireReady()) return
        state.update { it.copy(importRunning = true, importLog = emptyList(), importProgress = null) }
        scope.launch {
            try {
                val base = state.value.gamingRoot
                val folders = attempt { vm.setup.refreshDestFolders() }.getOrDefault(emptyMap())
                val roms = state.value.romsRoot
                val n = GamingImporter(shizuku, journal).createTree(base) +
                    GamingImporter(shizuku, journal).createConsoleFolders(roms, folders)
                state.update { it.copy(importLog = listOf(LogLine("$base et $roms prêts ($n dossier(s) créé(s), un par console). Copie tes BIOS, clés et firmwares dedans, puis touche « Importer ».", false))) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                state.update { it.copy(importLog = listOf(LogLine("Erreur : ${e.message}", true))) }
            } finally { state.update { it.copy(importRunning = false) } }
        }
    }

    val lanHost: String get() = prefs.lanHost

    /** Télécharge Gaming depuis le PC (script Servir_Gaming.pyw), puis lance l'import. */
    fun fetchFromPc(host: String, code: String, grantPermissions: Boolean) {
        if (state.value.importRunning || job?.isActive == true || !requireReady()) return
        prefs.lanHost = host.trim()
        state.update { it.copy(importRunning = true, importLog = emptyList(), importProgress = 0f, importItem = null) }
        scope.launch {
            var copied = 0
            try {
                val ctx = context
                copied = LanFetcher(shizuku, File(ctx.cacheDir, "lan"), journal).fetch(
                    host, code, state.value.gamingRoot,
                    onProgress = { f, item -> state.update { it.copy(importProgress = f, importItem = item) } },
                ) { t, e -> state.update { it.copy(importLog = it.importLog + LogLine(t, e)) } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                state.update { it.copy(importLog = it.importLog + LogLine("Erreur : ${e.message}", true)) }
            } finally {
                state.update { it.copy(importRunning = false, importProgress = null, importItem = null) }
            }
            // Les fichiers sont là : on les range dans les émulateurs sans attendre un second appui.
            if (copied > 0 || state.value.importLog.any { it.text.contains("déjà en place") }) importGaming(grantPermissions, keepLog = true)
        }
    }

    /** Restaure sa propre sauvegarde (.zip hébergée par l'utilisateur), puis lance l'import. Le mot de passe n'est jamais enregistré. */
    fun restoreFromUrl(url: String, user: String, password: String, grantPermissions: Boolean) {
        if (state.value.importRunning || job?.isActive == true || !requireReady()) return
        prefs.restoreUrl = url.trim()
        state.update { it.copy(importRunning = true, importLog = emptyList(), importProgress = 0f, importItem = null) }
        scope.launch {
            var ok = false
            try {
                val ctx = context
                ok = UrlRestorer(shizuku, File(ctx.cacheDir, "restore")).restore(
                    url, user, password, state.value.gamingRoot,
                    onProgress = { f, item -> state.update { it.copy(importProgress = f, importItem = item) } },
                ) { t, e -> state.update { it.copy(importLog = it.importLog + LogLine(t, e)) } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                state.update { it.copy(importLog = it.importLog + LogLine("Erreur : ${e.message}", true)) }
            } finally {
                state.update { it.copy(importRunning = false, importProgress = null, importItem = null) }
            }
            if (ok) importGaming(grantPermissions, keepLog = true)
        }
    }

    val restoreUrl: String get() = prefs.restoreUrl

    fun importGaming(grantPermissions: Boolean, keepLog: Boolean = false) {
        if (state.value.importRunning || job?.isActive == true || !requireReady()) return
        state.update { it.copy(importRunning = true, importLog = if (keepLog) it.importLog else emptyList(), importProgress = 0f, importItem = null) }
        scope.launch {
            try {
                val s = state.value
                GamingImporter(shizuku, journal).import(
                    s.gamingRoot, s.biosRoot, { versionOf(listOf(it)) != null }, grantPermissions,
                    onProgress = { f, item -> state.update { it.copy(importProgress = f, importItem = item) } },
                ) { t, e -> state.update { it.copy(importLog = it.importLog + LogLine(t, e)) } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                state.update { it.copy(importLog = it.importLog + LogLine("Erreur : ${e.message}", true)) }
            } finally {
                state.update { it.copy(importRunning = false, importProgress = null, importItem = null) }
                attempt { File(context.filesDir, "last_import.log").writeText(state.value.importLog.joinToString("\n") { (if (it.error) "[ERREUR] " else "") + it.text }) }
                vm.setup.reapplyConfigs() // les émulateurs pointent vers le dossier BIOS
            }
        }
    }

    fun checkBios() {
        if (state.value.biosChecking || !requireReady()) return
        state.update { it.copy(biosChecking = true) }
        scope.launch {
            val root = state.value.biosRoot
            // Les BIOS sont rangés par émulateur (Gaming/Flycast/bios…) : on regarde tout Gaming, pas seulement BIOS.
            val base = root.trimEnd('/').substringBeforeLast('/', root).takeIf { it.length > "/storage/emulated/0".length && Cmd.validPath(it) } ?: root
            val names = if (Cmd.validPath(root))
                shizuku.exec("find ${Cmd.quote(base)} -maxdepth 4 -type f -not -ipath '*/roms/*' 2>/dev/null | sed 's|.*/||'").output.lines() else emptyList()
            state.update { it.copy(biosChecking = false, biosStatus = BiosCheck.status(names)) }
        }
    }
}
