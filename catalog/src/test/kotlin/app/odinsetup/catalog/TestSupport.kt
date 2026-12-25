package app.odinsetup.catalog

import app.odinsetup.booster.PrivilegedShell
import app.odinsetup.booster.ShellResult
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File

/** Client HTTP de test : [handler] reçoit l'adresse demandée et renvoie (code, contenu). Aucun accès au réseau. */
internal fun fakeHttp(log: MutableList<String> = mutableListOf(), handler: (String) -> Pair<Int, ByteArray>): Http {
    val client = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url.toString()
        log += url
        val (code, body) = handler(url)
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("test")
            .body(body.toResponseBody("application/octet-stream".toMediaType())).build()
    }.build()
    return Http(client)
}

/** Vrai shell de la machine de test (sh) : sert à vérifier les commandes envoyées à Shizuku. [maxOutput] imite la limite d'Android. */
internal class LocalShell(private val maxOutput: Int = Int.MAX_VALUE) : PrivilegedShell {
    var count = 0
    override suspend fun exec(command: String, stdin: File?): ShellResult {
        count++
        val p = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        p.outputStream.close()
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        if (out.length > maxOutput) throw RuntimeException("sortie trop grosse")
        return ShellResult(code, out)
    }
}

/** Shell qui ne doit jamais être appelé. */
internal object NoShell : PrivilegedShell {
    override suspend fun exec(command: String, stdin: File?): ShellResult = throw IllegalStateException("shell inattendu : $command")
}

internal fun tempDir(name: String): File = File(System.getProperty("java.io.tmpdir"), "odinsetup-$name-${System.nanoTime()}").apply { mkdirs() }
