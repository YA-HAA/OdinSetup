package app.odinsetup.catalog

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.concurrent.ConcurrentHashMap

sealed interface InstallResult {
    data object Success : InstallResult
    data object Cancelled : InstallResult
    data class Failure(val message: String) : InstallResult
}

/** Reçoit le résultat de la session (déclaré dans le manifeste, non exporté). */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = SessionInstaller.onResult(context, intent)
}

/**
 * Installation par PackageInstaller (méthode moderne, remplace ACTION_INSTALL_PACKAGE).
 * Android demande une confirmation à l'utilisateur pour chaque application. Une installation
 * silencieuse demande Shizuku, non implémentée ici.
 */
class SessionInstaller(context: Context) {
    private val ctx = context.applicationContext

    suspend fun install(apk: File): InstallResult {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        val done = CompletableDeferred<InstallResult>()
        pending[sessionId] = done
        try {
            withContext(Dispatchers.IO) {
                installer.openSession(sessionId).use { session ->
                    apk.inputStream().use { input ->
                        session.openWrite("base.apk", 0, apk.length()).use { out ->
                            input.copyTo(out)
                            session.fsync(out)
                        }
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val pi = PendingIntent.getBroadcast(
                        ctx, sessionId, Intent(ctx, InstallResultReceiver::class.java), flags,
                    )
                    session.commit(pi.intentSender)
                }
            }
            return withTimeout(15 * 60 * 1000L) { done.await() }
        } catch (e: TimeoutCancellationException) {
            runCatching { installer.abandonSession(sessionId) }
            return InstallResult.Failure("Délai dépassé pendant l'installation")
        } catch (e: CancellationException) {
            runCatching { installer.abandonSession(sessionId) }
            throw e
        } catch (e: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            return InstallResult.Failure(e.message ?: e.javaClass.simpleName)
        } finally {
            pending.remove(sessionId)
        }
    }

    companion object {
        private val pending = ConcurrentHashMap<Int, CompletableDeferred<InstallResult>>()

        internal fun onResult(context: Context, intent: Intent) {
            val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
            val deferred = pending[id] ?: return
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    } else {
                        intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    }
                    confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                PackageInstaller.STATUS_SUCCESS -> deferred.complete(InstallResult.Success)
                PackageInstaller.STATUS_FAILURE_ABORTED -> deferred.complete(InstallResult.Cancelled)
                else -> deferred.complete(
                    InstallResult.Failure(
                        intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Échec de l'installation ($status)"
                    )
                )
            }
        }
    }
}
