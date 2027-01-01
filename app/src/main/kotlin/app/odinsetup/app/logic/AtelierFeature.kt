package app.odinsetup.app.logic

import android.os.Build
import app.odinsetup.app.*
import app.odinsetup.autosetup.RetroUpscale
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.library.GameLauncher
import app.odinsetup.util.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** À régler, profils de puissance, mode Salon, vérification pour les jeux PC. */
class AtelierFeature(vm: AppViewModel) : Feature(vm) {
    /** Relève ce que la page « À régler » affiche : étapes à la main, BIOS, consoles sans émulateur, fréquence de l'écran. */
    fun refreshAtelier() {
        refreshShizuku()
        vm.firstLaunch.refreshManualSteps()
        if (state.value.biosStatus.isEmpty() && state.value.shizuku == ShizukuShell.State.READY) vm.gaming.checkBios()
        scope.launch {
            val ctx = context
            val hz = attempt {
                val d = (ctx.getSystemService(android.content.Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager).getDisplay(android.view.Display.DEFAULT_DISPLAY)
                val now = d.mode
                // Même définition que le mode actuel : on ne compare que la fréquence.
                val max = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxOfOrNull { it.refreshRate } ?: d.refreshRate
                Math.round(d.refreshRate) to Math.round(max)
            }.getOrNull()
            val installed: (String) -> Boolean = { versionOf(listOf(it)) != null }
            val none = withContext(Dispatchers.Default) {
                state.value.library.filter { it.system != RomSystems.PORTS }.groupBy { it.system }.filter { (sys, games) ->
                    GameLauncher.commands(games.first(), installed).isEmpty() && GameLauncher.openOnlyFor(sys, installed) == null
                }.keys.map { RomSystems.label(it) }.sorted()
            }
            state.update { it.copy(noEmulator = none, screenHz = hz) }
            refreshSalon()
        }
    }

    /**
     * Profil de puissance : règle d'un coup la résolution des consoles 3D (PS2, GameCube, PSP, 3DS, Dreamcast, N64), puis réécrit les réglages
     * des émulateurs par le circuit habituel (avec sa copie de secours). « equilibre » reprend ce qui est conseillé pour l'appareil.
     */
    fun setPowerProfile(profile: String) {
        if (profile !in setOf("eco", "equilibre", "max")) return
        prefs.powerProfile = profile
        state.update { it.copy(powerProfile = profile) }
        vm.settings.setRetroUpscale(when (profile) { "eco" -> RetroUpscale.X2; "max" -> RetroUpscale.X4; else -> Reco.retroUpscale(state.value.active).first })
        remember("Profil ${when (profile) { "eco" -> "Éco"; "max" -> "Max"; else -> "Équilibré" }} choisi")
        vm.setup.reapplyConfigs()
    }

    fun setSalonMode(mode: String) { prefs.salonMode = mode; state.update { it.copy(salonMode = mode) }; refreshSalon() }

    /** Mode Salon actif ? En « auto » : un écran externe est branché (dock, HDMI) ou une manette externe est reliée. */
    fun refreshSalon() {
        val ctx = context
        val active = when (state.value.salonMode) {
            "on" -> true
            "off" -> false
            else -> attempt {
                val screens = (ctx.getSystemService(android.content.Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager).getDisplays(android.hardware.display.DisplayManager.DISPLAY_CATEGORY_PRESENTATION).isNotEmpty()
                val pad = android.view.InputDevice.getDeviceIds().map { id -> android.view.InputDevice.getDevice(id) }.filterNotNull()
                    .any { it.isExternal && !it.isVirtual && (it.sources and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD }
                screens || pad
            }.getOrDefault(false)
        }
        if (active != state.value.salonActive) state.update { it.copy(salonActive = active) }
    }

    /** Nom de la puce graphique, lu auprès du pilote (ex. « Adreno (TM) 750 ») ; null s'il est illisible. */
    private fun glRenderer(): String? = attempt {
        val d = android.opengl.EGL14.eglGetDisplay(android.opengl.EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2); android.opengl.EGL14.eglInitialize(d, v, 0, v, 1)
        val cfgs = arrayOfNulls<android.opengl.EGLConfig>(1); val n = IntArray(1)
        android.opengl.EGL14.eglChooseConfig(
            d, intArrayOf(android.opengl.EGL14.EGL_RENDERABLE_TYPE, android.opengl.EGL14.EGL_OPENGL_ES2_BIT, android.opengl.EGL14.EGL_SURFACE_TYPE, android.opengl.EGL14.EGL_PBUFFER_BIT, android.opengl.EGL14.EGL_NONE),
            0, cfgs, 0, 1, n, 0,
        )
        val cfg = cfgs[0] ?: return@attempt null
        val ctx = android.opengl.EGL14.eglCreateContext(d, cfg, android.opengl.EGL14.EGL_NO_CONTEXT, intArrayOf(android.opengl.EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, android.opengl.EGL14.EGL_NONE), 0)
        val surf = android.opengl.EGL14.eglCreatePbufferSurface(d, cfg, intArrayOf(android.opengl.EGL14.EGL_WIDTH, 1, android.opengl.EGL14.EGL_HEIGHT, 1, android.opengl.EGL14.EGL_NONE), 0)
        try {
            android.opengl.EGL14.eglMakeCurrent(d, surf, surf, ctx)
            android.opengl.GLES20.glGetString(android.opengl.GLES20.GL_RENDERER)
        } finally {
            android.opengl.EGL14.eglMakeCurrent(d, android.opengl.EGL14.EGL_NO_SURFACE, android.opengl.EGL14.EGL_NO_SURFACE, android.opengl.EGL14.EGL_NO_CONTEXT)
            android.opengl.EGL14.eglDestroySurface(d, surf); android.opengl.EGL14.eglDestroyContext(d, ctx)
        }
    }.getOrNull()

    /** Relève ce qui compte pour les jeux PC : puce graphique, mémoire, place libre, limite Android des processus enfants. */
    fun checkPc(note: String? = null) {
        if (state.value.pcChecking) return
        state.update { it.copy(pcChecking = true) }
        scope.launch(Dispatchers.IO) {
            try {
                val ctx = context
                val gpu = withContext(Dispatchers.Default) { glRenderer() }.orEmpty()
                val adreno = Regex("Adreno\\D*(\\d{3,4})").find(gpu)?.groupValues?.get(1)?.toIntOrNull()
                val mem = android.app.ActivityManager.MemoryInfo().also { (ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(it) }
                // La mémoire annoncée par Android est un peu sous la taille vendue (16 Go donne environ 15,2) : on arrondit à la taille du commerce.
                val gib = mem.totalMem / (1024.0 * 1024.0 * 1024.0)
                val ram = listOf(2, 3, 4, 6, 8, 12, 16, 24, 32).firstOrNull { it >= gib - 0.3 } ?: gib.toInt()
                val free = attempt { android.os.StatFs(state.value.storageBase.ifBlank { "/storage/emulated/0" }).availableBytes / (1024L * 1024L * 1024L) }.getOrDefault(0L)
                val sdk = android.os.Build.VERSION.SDK_INT
                val off: Boolean? = if (sdk < 31 || state.value.shizuku != ShizukuShell.State.READY) null
                else attempt { shizuku.exec("settings get global settings_enable_monitor_phantom_procs").output.trim() }.getOrNull()?.let { it == "false" }
                state.update { it.copy(pcCheck = PcCheck(gpu, adreno, ram, free, off, sdk, note)) }
            } finally {
                state.update { it.copy(pcChecking = false) }
            }
        }
    }

    /**
     * Lève (ou remet) la limite Android des « processus enfants », le même réglage que « Désactiver les restrictions des processus enfants »
     * des options pour les développeurs. Android relit ce réglage tout de suite ; rien d'autre n'est modifié.
     */
    fun setChildLimit(lifted: Boolean) {
        if (!requireReady()) { checkPc("Shizuku n'est pas prêt : le réglage n'a pas été touché."); return }
        scope.launch {
            val r = attempt { shizuku.exec("settings put global settings_enable_monitor_phantom_procs ${if (lifted) "false" else "true"}") }.getOrNull()
            val now = attempt { shizuku.exec("settings get global settings_enable_monitor_phantom_procs").output.trim() }.getOrNull()
            val done = now == (if (lifted) "false" else "true")
            checkPc(
                if (done) (if (lifted) "Limite levée." else "Limite remise comme à l'origine.")
                else "Android a refusé le réglage : ${r?.output?.trim()?.take(140).orEmpty().ifBlank { "aucune réponse" }}",
            )
        }
    }
}
