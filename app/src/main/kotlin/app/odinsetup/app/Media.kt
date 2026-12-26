package app.odinsetup.app

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/** Vrai tant que l'appli est à l'écran (entre « reprise » et « pause ») : sert à couper musique et vidéo dès qu'un jeu passe devant. */
@Composable
internal fun rememberResumed(): State<Boolean> {
    @Suppress("DEPRECATION")
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val state = remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) state.value = true
            else if (event == Lifecycle.Event.ON_PAUSE) state.value = false
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return state
}

/** Ce qui s'est passé côté son et vidéo depuis l'ouverture de l'appli : repris dans le diagnostic (aucun nom de fichier). */
internal object MediaLog {
    @Volatile var musicStarts = 0
    @Volatile var videoStarts = 0
    @Volatile var lastMusicError = ""
    @Volatile var lastVideoError = ""
    fun summary() = "musique démarrée $musicStarts fois" + (if (lastMusicError.isNotEmpty()) " (dernière erreur : $lastMusicError)" else "") +
        " · vidéo démarrée $videoStarts fois" + (if (lastVideoError.isNotEmpty()) " (dernière erreur : $lastVideoError)" else "")
}

/**
 * Musique d'ambiance en boucle (un fichier audio fourni par l'utilisateur). Tout est protégé : un fichier illisible
 * ne fait que rester silencieux.
 */
internal class AmbientMusic {
    private var player: MediaPlayer? = null
    private var current: String? = null
    private var prepared = false
    private var started = false
    private var wanted = false

    /** Joue [path] en boucle ; si c'est déjà la piste en cours, reprend simplement la lecture. */
    fun play(path: String) {
        wanted = true
        if (current == path && player != null) {
            if (prepared) runCatching { player?.start(); started = true }
            return
        }
        release()
        wanted = true
        runCatching {
            val mp = MediaPlayer()
            player = mp
            current = path
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            mp.setDataSource(path)
            mp.isLooping = true
            mp.setVolume(0.45f, 0.45f)
            mp.setOnPreparedListener { p ->
                if (p !== player) return@setOnPreparedListener
                prepared = true
                MediaLog.musicStarts++
                if (wanted) runCatching { p.start(); started = true }
                android.util.Log.i("OdinMedia", "musique prête : ${path.substringAfterLast('/')}, lecture ${if (started) "lancée" else "en attente"}")
            }
            mp.setOnErrorListener { _, what, extra -> MediaLog.lastMusicError = "lecteur $what/$extra"; android.util.Log.w("OdinMedia", "musique : erreur du lecteur $what/$extra"); release(); true }
            mp.prepareAsync()
        }.onFailure { MediaLog.lastMusicError = it.javaClass.simpleName; android.util.Log.w("OdinMedia", "musique : ${it.javaClass.simpleName} ${it.message}"); release() }
    }

    fun pause() {
        wanted = false
        if (started) runCatching { player?.pause() }
    }

    fun release() {
        val p = player
        player = null; current = null; prepared = false; started = false; wanted = false
        runCatching { p?.release() }
    }
}

/** Lecteur d'une vidéo d'aperçu sur une surface : boucle, son réglable, recadrage pour remplir la vue sans déformer. */
private class VideoSurface(private val path: String) : TextureView.SurfaceTextureListener {
    var view: TextureView? = null
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var prepared = false
    private var started = false
    private var active = true
    private var volume = 0f

    fun setSound(on: Boolean) { volume = if (on) 0.8f else 0f; runCatching { player?.setVolume(volume, volume) } }

    fun setActive(on: Boolean) {
        active = on
        val p = player ?: return
        if (!prepared) return
        runCatching { if (on) { p.start(); started = true } else if (started) p.pause() }
    }

    /** L'image de la vidéo est étirée sur toute la vue : on la ré-agrandit pour garder ses proportions et remplir l'écran (les bords dépassent). */
    private fun fit() {
        val v = view ?: return
        val p = player ?: return
        runCatching {
            val vw = p.videoWidth.toFloat(); val vh = p.videoHeight.toFloat()
            val w = v.width.toFloat(); val h = v.height.toFloat()
            if (vw <= 0f || vh <= 0f || w <= 0f || h <= 0f) return
            val scale = maxOf(w / vw, h / vh)
            v.setTransform(Matrix().apply { setScale(vw * scale / w, vh * scale / h, w / 2f, h / 2f) })
        }
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        release()
        runCatching {
            val s = Surface(texture)
            surface = s
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            mp.setDataSource(path)
            mp.setSurface(s)
            mp.isLooping = true
            mp.setVolume(volume, volume)
            mp.setOnPreparedListener { p ->
                if (p !== player) return@setOnPreparedListener
                prepared = true
                MediaLog.videoStarts++
                fit()
                if (active) runCatching { p.start(); started = true }
            }
            mp.setOnVideoSizeChangedListener { _, _, _ -> fit() }
            mp.setOnErrorListener { _, what, extra -> MediaLog.lastVideoError = "lecteur $what/$extra"; true }
            mp.prepareAsync()
        }.onFailure { MediaLog.lastVideoError = it.javaClass.simpleName; release() }
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) { fit() }
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { release(); return true }
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}

    fun release() {
        val p = player
        val s = surface
        player = null; surface = null; prepared = false; started = false
        runCatching { p?.release() }
        runCatching { s?.release() }
    }
}

/**
 * Vidéo d'aperçu d'un jeu (fichier téléchargé depuis ScreenScraper), en boucle. Elle s'arrête dès que l'appli quitte l'écran.
 * Une vidéo illisible laisse simplement le fond habituel.
 */
@Composable
internal fun VideoPreview(path: String, sound: Boolean, modifier: Modifier = Modifier) {
    val resumed by rememberResumed()
    key(path) {
        val holder = remember { VideoSurface(path) }
        DisposableEffect(Unit) { onDispose { holder.release(); holder.view = null } }
        LaunchedEffect(sound) { holder.setSound(sound) }
        LaunchedEffect(resumed) { holder.setActive(resumed) }
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    isFocusable = false; isFocusableInTouchMode = false; isClickable = false
                    holder.view = this
                    surfaceTextureListener = holder
                }
            },
            modifier = modifier,
        )
    }
}
