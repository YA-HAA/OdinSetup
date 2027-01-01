package app.odinsetup.booster

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.File
import kotlin.system.exitProcess

/** Service lancé par Shizuku dans le processus shell (uid 2000). Non testé sur Odin : à valider sur la console. */
class ShellUserService : IShellService.Stub() {
    override fun destroy() { exitProcess(0) }

    override fun run(command: String, stdin: ParcelFileDescriptor?): String {
        val p = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        if (stdin != null) {
            ParcelFileDescriptor.AutoCloseInputStream(stdin).use { input -> p.outputStream.use { input.copyTo(it) } }
        } else {
            p.outputStream.close()
        }
        val out = p.inputStream.bufferedReader().readText()
        return "${p.waitFor()}\n$out"
    }
}

class ShizukuShell(private val context: Context) : PrivilegedShell {

    enum class State { NOT_RUNNING, NO_PERMISSION, READY }

    /**
     * Mode test du CI : un fichier « test_mode » dans le dossier privé de l'appli (que seul un appareil déverrouillé permet de créer) remplace Shizuku
     * par un shell local, sous l'identité de l'appli elle-même. Aucun droit en plus ; absent chez l'utilisateur, il ne change rien.
     */
    private val testMode by lazy { File(context.filesDir, "test_mode").exists() }

    fun state(): State = when {
        testMode -> State.READY
        !Shizuku.pingBinder() -> State.NOT_RUNNING
        Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> State.NO_PERMISSION
        else -> State.READY
    }

    fun requestPermission(requestCode: Int = 4242) = Shizuku.requestPermission(requestCode)

    @Volatile private var service: IShellService? = null

    /** Une seule connexion à la fois : deux commandes lancées ensemble au démarrage ouvraient chacune la leur. */
    private val connecting = kotlinx.coroutines.sync.Mutex()

    private suspend fun service(): IShellService = connecting.withLock {
        service?.let { if (it.asBinder().pingBinder()) return@withLock it }
        val ready = CompletableDeferred<IShellService>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) { ready.complete(IShellService.Stub.asInterface(binder)) }
            override fun onServiceDisconnected(name: ComponentName) { service = null }
        }
        val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, ShellUserService::class.java.name))
            .processNameSuffix("shell").daemon(false).debuggable(false).version(1)
        Shizuku.bindUserService(args, conn)
        // Un délai dépassé doit se voir comme un échec : lancé tel quel, il passait pour une annulation et l'opération s'arrêtait sans rien dire.
        withTimeoutOrNull(15_000) { ready.await() }?.also { service = it } ?: throw java.io.IOException("Shizuku ne répond pas (15 s)")
    }

    /** Les appels au shell tournent à part : ils ne peuvent pas être interrompus, mais celui qui attend, si. */
    private val background = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    /**
     * Lance la commande et attend sa réponse. Si l'appelant est annulé ou dépasse son délai, il reprend la main tout de suite ;
     * la commande finit seule en arrière-plan (à l'appelant d'arrêter le processus s'il le faut).
     */
    override suspend fun exec(command: String, stdin: File?): ShellResult = background.async { execBlocking(command, stdin) }.await()

    private suspend fun execBlocking(command: String, stdin: File?): ShellResult = withContext(Dispatchers.IO) {
        if (testMode) {
            val p = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).also { if (stdin != null) it.redirectInput(stdin) }.start()
            if (stdin == null) p.outputStream.close()
            val out = p.inputStream.bufferedReader().readText()
            return@withContext ShellResult(p.waitFor(), out)
        }
        val pfd = stdin?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        try {
            val raw = service().run(command, pfd)
            val nl = raw.indexOf('\n')
            ShellResult(raw.substringBefore('\n').toIntOrNull() ?: -1, if (nl >= 0) raw.substring(nl + 1) else "")
        } finally {
            pfd?.close()
        }
    }
}
