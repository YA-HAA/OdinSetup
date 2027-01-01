package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.autosetup.AspectChoice
import app.odinsetup.autosetup.ConfirmButton
import app.odinsetup.autosetup.MenuTheme
import app.odinsetup.autosetup.RetroUpscale
import app.odinsetup.autosetup.ShaderChoice
import app.odinsetup.catalog.ConsoleGroup
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Réglages simples : une valeur gardée, une valeur affichée. */
class SettingsFeature(vm: AppViewModel) : Feature(vm) {
    fun setControlMode(m: ControlMode) { prefs.controlMode = m; state.update { it.copy(controlMode = m) } }

    fun setAspect(v: AspectChoice) { prefs.aspect = v; state.update { it.copy(aspect = v) } }

    fun setConfirm(v: ConfirmButton) { prefs.confirm = v; state.update { it.copy(confirm = v) } }

    fun setShader(v: ShaderChoice) { prefs.shader = v; state.update { it.copy(shader = v) } }

    fun setRetroUpscale(v: RetroUpscale) = state.update { it.copy(retroUpscale = v) }

    fun setIntegerScale(v: Boolean) = state.update { it.copy(integerScale = v) }

    fun setWidescreen3d(v: Boolean) = state.update { it.copy(widescreen3d = v) }

    fun setSmoothStretch(v: Boolean) = state.update { it.copy(smoothStretch = v) }

    fun toggleTodo(key: String) = state.update { it.copy(todoDone = if (key in it.todoDone) it.todoDone - key else it.todoDone + key) }

    fun scanAllStorage() = state.update { s -> s.copy(scanRoots = s.volumes.map { it.base }.ifEmpty { listOf("/storage/emulated/0") }) }

    /** Choisit l'émulateur d'une console (un seul par console dans la vue « consoles »). */
    fun pickEmuForGroup(group: ConsoleGroup, id: String?) = state.update { s ->
        val others = s.emulators.filter { it.group == group }.map { it.id }.toSet()
        s.copy(selectedEmus = (s.selectedEmus - others) + listOfNotNull(id))
    }

    fun setFrontView(v: String) { prefs.frontView = v; state.update { it.copy(frontView = v) } }

    fun setFrontBg(v: String) { prefs.frontBg = v; state.update { it.copy(frontBg = v) } }

    fun setGlassStyle(v: Boolean) { prefs.glassStyle = v; state.update { it.copy(glassStyle = v) } }

    fun setMenuTheme(v: MenuTheme) { prefs.menuTheme = v; state.update { it.copy(menuTheme = v) } }

    fun setDryRun(v: Boolean) = state.update { it.copy(dryRun = v) }

    fun setAllowDebloat(v: Boolean) { prefs.allowDebloat = v; state.update { it.copy(allowDebloat = v) } }

    fun setApplyUnverified(v: Boolean) { prefs.applyUnverified = v; state.update { it.copy(applyUnverified = v) } }

    fun setSharedCoresDir(v: Boolean) { prefs.sharedCoresDir = v; state.update { it.copy(sharedCoresDir = v) } }

    fun pickProfile(id: String) {
        prefs.manualProfileId = id
        state.update { s ->
            val p = s.profiles.firstOrNull { it.id == id }
            s.copy(manualProfileId = id, allowDebloat = prefs.allowDebloat ?: (p?.allowDebloatDefault ?: false), useTurnip = p?.useTurnip ?: true)
        }
    }

    fun clearManualProfile() {
        prefs.manualProfileId = null
        state.update { s -> s.copy(manualProfileId = null, allowDebloat = prefs.allowDebloat ?: (s.detected?.allowDebloatDefault ?: false)) }
    }

    val githubToken get() = prefs.githubToken

    fun setGithubToken(v: String) { prefs.githubToken = v }

    val steamGridKey get() = prefs.steamGridKey

    fun setSteamGridKey(v: String) { prefs.steamGridKey = v; state.update { it.copy(libraryScanned = false) } }

    val profilesUrl get() = prefs.profilesUrl

    fun setProfilesUrl(v: String) { prefs.profilesUrl = v }

    val turnipRepo get() = prefs.turnipRepo

    fun setTurnipRepo(v: String) { prefs.turnipRepo = v }

    val turnipRegex get() = prefs.turnipRegex

    fun setTurnipRegex(v: String) { prefs.turnipRegex = v }

    fun refreshProfiles() = scope.launch {
        val url = prefs.profilesUrl
        if (url.isBlank()) { say("Aucune URL de profils configurée (Réglages)."); return@launch }
        profileRepo.refresh(http, url)
            .onSuccess { n ->
                val profiles = profileRepo.load()
                state.update { it.copy(profiles = profiles, detected = DeviceProfileDetector.detect(profiles, it.info), message = "$n profil(s) chargé(s).") }
            }
            .onFailure { e -> say("Profils non actualisés : ${e.message}") }
    }

    /** Ouvre une catégorie des réglages (null : retour au menu). */
    fun openSettings(cat: String?) = state.update { it.copy(settingsCat = cat) }

    fun setTheme(name: String) { prefs.theme = name; state.update { it.copy(theme = name) } }

    fun setImmersive(v: Boolean) { if (state.value.immersive != v) state.update { it.copy(immersive = v) } }
}
