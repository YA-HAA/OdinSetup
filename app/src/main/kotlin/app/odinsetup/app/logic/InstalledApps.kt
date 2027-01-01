package app.odinsetup.app.logic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

/**
 * Applis installées et leur version, lues d'un coup puis gardées en mémoire. Android est réinterrogé seulement quand une appli arrive,
 * change ou part : sans cela, chaque fiche de jeu lui posait une question par émulateur connu, sur le fil d'affichage.
 */
class InstalledApps(private val context: Context) {
    @Volatile private var versions: Map<String, String>? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = forget()
    }

    fun start() {
        val changes = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REPLACED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, changes, ContextCompat.RECEIVER_EXPORTED)
    }

    fun stop() { runCatching { context.unregisterReceiver(receiver) } }

    fun forget() { versions = null }

    /** Version installée, ou null si l'appli n'est pas là. */
    fun version(pkg: String): String? = all()[pkg]
    fun startingWith(vararg prefixes: String): List<String> = all().keys.filter { p -> prefixes.any { p.startsWith(it) } }.sorted()
    operator fun contains(pkg: String): Boolean = pkg in all()

    /** Réponse d'Android à l'instant même, sans passer par la mémoire : pour vérifier qu'une installation vient d'aboutir. */
    fun versionNow(pkg: String): String? =
        runCatching { context.packageManager.getPackageInfo(pkg, 0).versionName ?: "?" }.getOrNull()

    private fun all(): Map<String, String> = versions ?: read().also { versions = it }

    private fun read(): Map<String, String> =
        runCatching { context.packageManager.getInstalledPackages(0).associate { it.packageName to (it.versionName ?: "?") } }.getOrDefault(emptyMap())
}
