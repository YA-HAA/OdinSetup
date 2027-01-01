package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.util.attempt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Écran d'attente par-dessus les autres applis pendant une opération longue. */
class BusyFeature(vm: AppViewModel) : Feature(vm) {
    internal val busyWindow by lazy { BusyWindow(context) }

    /** Vrai quand une boîte d'Android (confirmation d'installation, autorisation) est au premier plan : le plein écran la cacherait. */
    private val promptOnTop = MutableStateFlow(false)

    /** Message affiché par-dessus tout pendant une opération longue : (titre, détail, avancement, plein écran ?). null : rien. */
    private fun busyOf(u: AppUi, prompt: Boolean, front: Boolean): BusyInfo? {
        val ask = if (prompt) "\nAndroid te demande une confirmation : valide-la." else ""
        return when {
            // Un choix attend dans l'appli (installation silencieuse refusée) : rien ne doit le cacher.
            u.installBlocked != null -> null
            u.coresTest != null -> BusyInfo("Test des cœurs RetroArch", "En cours : ${u.coresTest}\nNe touche à rien, l'appli revient toute seule.", u.coresFraction, true)
            u.selfUpdateRunning -> BusyInfo("Mise à jour d'Odin Setup", u.selfUpdateMsg.orEmpty() + ask, u.selfUpdateProgress, !prompt)
            // Installation complète : plein écran, sauf si Android affiche une boîte à valider (alors simple bandeau, pour ne pas la cacher).
            u.running && u.installBlocked == null -> BusyInfo("Installation · ${u.stepTitle}", u.currentItem.orEmpty() + ask, u.progress, !prompt)
            // Installer ou mettre à jour une appli n'ouvre rien d'autre : jamais de plein écran (il cachait la fenêtre de confirmation d'Android
            // et bloquait le téléphone). Dans l'appli, la barre du bas suffit ; ailleurs, un simple bandeau qui ne prend pas les touches.
            u.appsBusy != null -> if (front) null else BusyInfo(u.appsBusy, u.appsItem.orEmpty() + ask, u.appsProgress, false)
            // Auto-test qui lance un jeu par console, premier lancement guidé (partie automatique) : les émulateurs s'ouvrent derrière l'écran noir.
            u.selfTest.stage == 1 && u.selfTest.launching -> BusyInfo("Auto-test", u.selfTest.item.orEmpty(), u.selfTest.fraction, true)
            u.firstLaunchRunning && u.firstLaunchWait == null -> BusyInfo("Premier lancement des émulateurs", (u.firstLaunchItem ?: "Préparation…") + "\nNe touche à rien, l'appli revient toute seule.", null, true)
            u.reapplyRunning -> BusyInfo("Réappliquer les réglages", u.reapplyLog.lastOrNull()?.text.orEmpty() + ask, null, !prompt)
            else -> null
        }
    }

    private class BusyInfo(val title: String, val detail: String, val fraction: Float?, val full: Boolean)

    /** Vrai tant que l'appli est à l'écran (entre onResume et onPause). */
    internal val inFront = MutableStateFlow(true)

    fun onAppPaused() { inFront.value = false }

    private val busyTick = MutableStateFlow(0)

    /** L'utilisateur a touché « Arrêter » ou « Masquer » : l'écran d'attente ne revient pas avant la fin de l'opération. */
    private val busyDismissed = MutableStateFlow(false)

    /** Bouton de l'écran d'attente plein écran : arrête ce qui peut l'être, et libère l'écran dans tous les cas. */
    private fun stopBusy() {
        val u = state.value
        busyDismissed.value = true
        busyWindow.hide()
        when {
            u.selfTest.stage == 1 -> vm.selfTest.stopSelfTest()
            u.running || u.appsBusy != null || u.selfUpdateRunning -> { vm.apps.restrictedAnswer?.cancel(); job?.cancel(); scope.launch { vm.apps.stopPendingInstall() } }
        }
        core.comeBack()
    }

    fun start() {
        scope.launch {
            var shown = false
            var key = ""
            var changedAt = android.os.SystemClock.elapsedRealtime()
            combine(state, promptOnTop, inFront, busyTick, busyDismissed) { u, p, f, _, d -> busyOf(u, p, f) to d }.collect { (b, dismissed) ->
                if (b == null) { if (shown) { busyWindow.hide(); shown = false }; if (busyDismissed.value) busyDismissed.value = false; key = "" }
                else if (dismissed) { if (shown) { busyWindow.hide(); shown = false } }
                else {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val k = "${b.title}|${b.detail}|${b.fraction}"
                    if (k != key) { key = k; changedAt = now }
                    // Plus rien ne bouge depuis 90 s : le plein écran rend la main (simple bandeau), pour ne jamais enfermer le téléphone.
                    val stalled = b.full && now - changedAt > 90_000L
                    val u = state.value
                    val canStop = u.selfTest.stage == 1 || u.running || u.selfUpdateRunning
                    busyShow(b.title, b.detail + if (stalled) "\nÇa n'avance plus : l'écran est libéré, tu peux revenir dans Odin Setup." else "", b.fraction, b.full && !stalled, if (canStop) "Arrêter" else "Masquer cet écran")
                    shown = true
                }
            }
        }
        // Ces deux veilles ne vivent que pendant une opération longue : le reste du temps, l'appli ne réveille ni le processeur ni Shizuku.
        scope.launch {
            state.map { it.longOperation }.distinctUntilChanged().collectLatest { on ->
                if (on) while (true) { delay(5000); if (busyWindow.shown) busyTick.value++ }
            }
        }
        scope.launch {
            state.map { it.awaitsAndroid }.distinctUntilChanged().collectLatest { on ->
                if (!on) { promptOnTop.value = false; return@collectLatest }
                while (true) { delay(1500); promptOnTop.value = androidAsks() }
            }
        }
    }

    /** Une boîte de confirmation d'Android est-elle au premier plan ? Il faut alors lui laisser l'écran. */
    private suspend fun androidAsks(): Boolean {
        val top = attempt { shizuku.exec("dumpsys activity activities | grep -E 'topResumedActivity|ResumedActivity' | head -n 2").output }.getOrDefault("")
        if (PROMPTS.containsMatchIn(top)) return true
        // Installation ou mise à jour d'une appli : rien d'autre qu'Odin Setup n'a de raison d'être devant. Toute autre fenêtre est une demande d'Android.
        val u = state.value
        val pkg = Regex("u\\d+ ([A-Za-z0-9_.]+)/").find(top)?.groupValues?.get(1) ?: return false
        return (u.appsBusy != null || u.selfUpdateRunning) && pkg != context.packageName && !pkg.contains("launcher", true) && !pkg.contains("home", true)
    }

    private var grantTried = false

    /** Autorise l'affichage par-dessus les autres applis (Shizuku le peut) puis montre le message plein écran. */
    private suspend fun busyShow(title: String, detail: String, fraction: Float?, full: Boolean, stopLabel: String) {
        val ctx = context
        if (!busyWindow.available && !grantTried) {
            grantTried = true
            shizuku.exec("appops set ${ctx.packageName} SYSTEM_ALERT_WINDOW allow")
        }
        busyWindow.show(title, detail, fraction, full, stopLabel) { stopBusy() }
    }

    private companion object {
        val PROMPTS = Regex("packageinstaller|permissioncontroller|InstallStaging|UninstallerActivity|InstallConfirm|securitycenter|AdbInstall|com\\.android\\.vending|PlayProtect|VerifyApps|lbe\\.security", RegexOption.IGNORE_CASE)
    }
}
