package app.odinsetup.app

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * Fenêtre noire plein écran affichée PAR-DESSUS les autres applis (« Afficher par-dessus les autres applis »),
 * pour que le message et le pourcentage restent visibles même quand RetroArch passe au premier plan.
 * Sans cette autorisation, [available] est faux et seul l'écran noir interne à l'appli est utilisé.
 */
class BusyWindow(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private var titleV: TextView? = null
    private var pctV: TextView? = null
    private var bar: ProgressBar? = null
    private var detailV: TextView? = null

    val available: Boolean get() = Settings.canDrawOverlays(ctx)

    private var fullMode = true

    /**
     * [fraction] null : barre sans pourcentage. [full] : écran noir complet qui absorbe les touches (test, mise à jour de l'appli) ;
     * sinon simple bandeau en haut, non touchable, pour ne pas cacher les boîtes de confirmation d'installation.
     */
    fun show(title: String, detail: String, fraction: Float?, full: Boolean = true) {
        if (!available) return
        main.post {
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (root != null && fullMode != full) {
                runCatching { wm.removeView(root) }
                root = null
            }
            if (root == null) {
                fullMode = full
                fun text(size: Float, color: Int) = TextView(ctx).apply { textSize = size; setTextColor(color); gravity = Gravity.CENTER }
                titleV = text(26f, Color.WHITE)
                pctV = text(64f, Color.WHITE)
                bar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
                detailV = text(18f, 0xFFCCCCCC.toInt())
                root = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL; gravity = if (full) Gravity.CENTER else Gravity.TOP
                    if (full) { setBackgroundColor(Color.BLACK); setPadding(64, 64, 64, 64) } else { setBackgroundColor(0xEE000000.toInt()); setPadding(32, 56, 32, 24) }
                    addView(titleV); addView(pctV); addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (full) 32 else 8; bottomMargin = if (full) 32 else 8 }); addView(detailV)
                    // Plein écran : absorbe les touches, rien ne doit toucher RetroArch pendant le test.
                    isClickable = full
                }
                if (!full) { titleV?.textSize = 16f; pctV?.textSize = 22f; detailV?.textSize = 13f }
                val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    (if (full) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
                val lp = WindowManager.LayoutParams(
                    -1, if (full) -1 else -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags,
                    if (full) PixelFormat.OPAQUE else PixelFormat.TRANSLUCENT,
                ).apply { gravity = Gravity.TOP }
                runCatching { wm.addView(root, lp) }.onFailure { root = null; return@post }
            }
            titleV?.text = title
            detailV?.text = detail
            if (fraction == null) { pctV?.visibility = View.GONE; bar?.isIndeterminate = true }
            else {
                pctV?.visibility = View.VISIBLE; bar?.isIndeterminate = false
                val p = (fraction * 100).toInt().coerceIn(0, 100)
                pctV?.text = "$p %"; bar?.progress = p * 10
            }
        }
    }

    fun hide() {
        main.post {
            val v = root ?: return@post
            runCatching { (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v) }
            root = null; titleV = null; pctV = null; bar = null; detailV = null
        }
    }
}
