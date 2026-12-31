package app.odinsetup.autosetup

import kotlinx.serialization.json.Json
import java.io.BufferedOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Sert le dossier « Gaming » de cet appareil à un autre appareil du même réseau local, avec le même protocole que le script
 * Servir_Gaming.pyw du PC : l'autre appareil le récupère avec « Récupérer depuis le PC » ([LanFetcher]).
 * Sécurité : seuls les appareils du réseau local sont écoutés, le code à 6 chiffres est exigé à chaque demande, cinq codes faux
 * bloquent l'appelant une minute, et seuls les fichiers annoncés dans la liste sont remis (aucun chemin libre).
 * Ce sont les fichiers de l'utilisateur, envoyés d'un de ses appareils à l'autre ; rien ne sort du réseau local.
 */
class LanServer(
    private val root: File,
    /** Code à 6 chiffres affiché sur l'appareil qui partage. */
    val code: String,
    /** Chemins relatifs à inclure (par exemple tout sauf les jeux). */
    private val include: (String) -> Boolean = { true },
    private val name: String = "Gaming",
    private val maxFiles: Int = 50_000,
) {
    private var socket: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(4) { r -> Thread(r, "odin-partage").apply { isDaemon = true } }
    private val failures = ConcurrentHashMap<String, MutableList<Long>>()
    @Volatile private var listed: Map<String, Long> = emptyMap()

    /** Octets et fichiers déjà envoyés. */
    val sentBytes = AtomicLong(0)
    val sentFiles = AtomicLong(0)
    val port: Int get() = socket?.localPort ?: -1
    val running: Boolean get() = socket?.isClosed == false

    /** Fichiers partagés (chemin relatif → taille), relus à chaque demande de liste. */
    fun list(): Map<String, Long> {
        val out = LinkedHashMap<String, Long>()
        val base = root.absoluteFile
        if (base.isDirectory) base.walkTopDown().onEnter { !it.name.startsWith(".") }.filter { it.isFile && !it.name.startsWith(".") }.forEach { f ->
            if (out.size >= maxFiles) return@forEach
            val rel = f.absolutePath.removePrefix(base.absolutePath).trimStart(File.separatorChar).replace(File.separatorChar, '/')
            if (LanFetcher.safeRelative(rel) && include(rel)) out[rel] = f.length()
        }
        listed = out
        return out
    }

    /** Démarre l'écoute. [bind] : adresse locale à écouter (null : toutes), [port] : 0 pour un port libre. */
    fun start(port: Int = 8765, bind: InetAddress? = null): Int {
        stop()
        val s = ServerSocket(port, 16, bind)
        socket = s
        list()
        Thread({
            while (!s.isClosed) {
                val c = try { s.accept() } catch (_: Exception) { break }
                pool.execute { runCatching { c.use { handle(it) } } }
            }
        }, "odin-partage-accueil").apply { isDaemon = true }.start()
        return s.localPort
    }

    fun stop() { runCatching { socket?.close() }; socket = null }

    private fun local(a: InetAddress) = a.isSiteLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress

    private fun blocked(who: String): Boolean {
        val now = System.currentTimeMillis()
        val l = failures[who] ?: return false
        synchronized(l) { l.removeAll { now - it > 60_000 }; return l.size >= 5 }
    }

    private fun handle(c: Socket) {
        c.soTimeout = 30_000
        val who = c.inetAddress.hostAddress.orEmpty()
        val out = BufferedOutputStream(c.getOutputStream())
        fun reply(status: String, type: String, body: ByteArray) {
            out.write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); out.write(body); out.flush()
        }
        fun text(status: String, msg: String) = reply(status, "text/plain; charset=utf-8", msg.toByteArray())
        if (!local(c.inetAddress)) { text("403 Forbidden", "réseau local seulement"); return }
        // Ligne de demande, puis en-têtes jusqu'à la ligne vide (ils ne servent pas).
        val input = c.getInputStream()
        val head = StringBuilder()
        while (head.length < 8192) {
            val b = input.read(); if (b < 0) break
            head.append(b.toChar())
            if (head.endsWith("\r\n\r\n")) break
        }
        val parts = head.lineSequence().firstOrNull().orEmpty().split(' ')
        if (parts.size < 2 || parts[0] != "GET") { text("405 Method Not Allowed", "GET seulement"); return }
        val path = parts[1].substringBefore('?')
        val query = parts[1].substringAfter('?', "").split('&').filter { it.contains('=') }
            .associate { it.substringBefore('=') to runCatching { URLDecoder.decode(it.substringAfter('='), "UTF-8") }.getOrDefault("") }
        if (blocked(who)) { text("429 Too Many Requests", "trop d'essais, attends une minute"); return }
        if (query["code"] != code) {
            failures.getOrPut(who) { mutableListOf() }.let { synchronized(it) { it.add(System.currentTimeMillis()) } }
            text("403 Forbidden", "code refusé"); return
        }
        when (path) {
            "/manifest" -> {
                val files = list().map { LanFile(it.key, it.value) }
                reply("200 OK", "application/json; charset=utf-8", Json.encodeToString(LanManifest.serializer(), LanManifest(name, files)).toByteArray())
            }
            "/file" -> {
                val p = query["p"].orEmpty()
                val size = listed[p]
                val f = File(root, p)
                // Seul un fichier de la liste est remis, et seulement s'il est bien dans le dossier partagé.
                if (size == null || !LanFetcher.safeRelative(p) || !f.isFile || !f.canonicalPath.startsWith(root.canonicalPath + File.separator)) { text("404 Not Found", "fichier absent de la liste"); return }
                val len = f.length()
                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: $len\r\nConnection: close\r\n\r\n".toByteArray())
                f.inputStream().use { i ->
                    val buf = ByteArray(256 * 1024)
                    while (true) { val n = i.read(buf); if (n < 0) break; out.write(buf, 0, n); sentBytes.addAndGet(n.toLong()) }
                }
                out.flush(); sentFiles.incrementAndGet()
            }
            else -> text("404 Not Found", "adresse inconnue")
        }
    }
}
