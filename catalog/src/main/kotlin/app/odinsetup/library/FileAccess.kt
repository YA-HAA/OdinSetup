package app.odinsetup.library

import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

/**
 * Sortie longue d'une commande du shell. Android ne laisse passer qu'environ 1 Mo d'un processus à l'autre :
 * si la sortie ne passe pas d'un coup (très grosse bibliothèque), elle est écrite dans un fichier temporaire et lue par pages.
 */
object ShellLines {
    private const val PAGE = 600
    private const val TMP = "/data/local/tmp/odinsetup-lines.txt"

    suspend fun of(shell: PrivilegedShell, command: String, limit: Int, tmp: String = TMP): List<String> {
        val whole = try { shell.exec("$command | head -n $limit").output } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        if (whole != null) return whole.lines()
        val out = ArrayList<String>()
        val file = Cmd.quote(tmp)
        try {
            shell.exec("$command | head -n $limit > $file 2>/dev/null")
            var start = 1
            var page = PAGE
            while (out.size < limit) {
                val text = try { shell.exec("sed -n '$start,${start + page - 1}p' $file 2>/dev/null").output } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                // Page encore trop grosse (noms très longs) : on la coupe en deux et on recommence au même endroit.
                if (text == null) { if (page <= 1) break; page /= 2; continue }
                val lines = text.lines().filter { it.isNotEmpty() }
                out += lines
                if (lines.size < page) break
                start += page
            }
        } finally {
            try { shell.exec("rm -f $file") } catch (e: CancellationException) { throw e } catch (e: Exception) {}
        }
        return out
    }
}

/**
 * Lecture des fichiers du stockage. En direct quand l'appli a l'accès à tous les fichiers (Shizuku le lui donne une fois) :
 * c'est immédiat et sans limite de taille. Sinon par le shell Shizuku, par petits morceaux.
 * [allowDirect] = false force le passage par le shell (réglage de l'utilisateur, tests).
 */
class FileAccess(private val shell: PrivilegedShell, @Volatile var allowDirect: Boolean = true) {
    companion object {
        /** Taille d'un morceau copié par le shell : 128 Kio, soit ~175 000 caractères une fois en base64 (sous la limite d'Android). */
        const val CHUNK = 131072
        /** Caractères gardés pour chercher un numéro de série dans un fichier binaire ; tout le reste sert de séparateur. */
        const val TOKEN_CHARS = "A-Z0-9_.;-"
    }

    /** Vrai si l'appli peut lire ce fichier elle-même. */
    fun direct(path: String): Boolean = allowDirect && try { File(path).let { it.isFile && it.canRead() } } catch (e: Exception) { false }

    private fun directDir(path: String): Boolean = allowDirect && try { File(path).let { it.isDirectory && it.canRead() && it.list() != null } } catch (e: Exception) { false }

    /** chemin → (taille, date de modification en secondes) des fichiers qui existent. */
    suspend fun stat(paths: List<String>): Map<String, Pair<Long, Long>> = withContext(Dispatchers.IO) {
        val out = HashMap<String, Pair<Long, Long>>()
        val viaShell = ArrayList<String>()
        for (p in paths) {
            if (!Cmd.validPath(p)) continue
            if (direct(p)) { val f = File(p); out[p] = f.length() to f.lastModified() / 1000 } else viaShell += p
        }
        for (chunk in viaShell.chunked(60)) {
            val script = chunk.mapIndexed { i, p -> "echo @@$i; stat -c '%s %Y' ${Cmd.quote(p)} 2>/dev/null" }.joinToString("; ")
            val text = shell.exec(script).output
            val marks = Regex("(?m)^@@(\\d+)\\s*$")
            val parts = text.split(marks)
            marks.findAll(text).forEachIndexed { k, m ->
                val t = parts.getOrElse(k + 1) { "" }.trim().split(' ')
                val path = chunk.getOrNull(m.groupValues[1].toInt())
                if (path != null && t.size == 2) { val s = t[0].toLongOrNull(); val d = t[1].toLongOrNull(); if (s != null && d != null) out[path] = s to d }
            }
        }
        out
    }

    /** [len] octets à partir de [offset] ; null si le fichier est illisible ou trop court. */
    suspend fun read(path: String, offset: Long, len: Int): ByteArray? = withContext(Dispatchers.IO) {
        if (len <= 0 || offset < 0 || !Cmd.validPath(path)) return@withContext null
        if (direct(path)) {
            try {
                return@withContext RandomAccessFile(path, "r").use { f ->
                    if (f.length() < offset + len) null else { f.seek(offset); ByteArray(len).also { f.readFully(it) } }
                }
            } catch (e: Exception) { /* on retente par le shell */ }
        }
        val end = offset + len
        val q = Cmd.quote(path)
        val hex = shell.exec("s=\$(stat -c %s $q 2>/dev/null); [ \"\${s:-0}\" -ge $end ] && head -c $end $q 2>/dev/null | tail -c $len | od -An -v -tx1").output
        ZipDirectory.fromHex(hex).takeIf { it.size == len }
    }

    /**
     * Morceaux de texte (lettres majuscules, chiffres et « _ . ; - ») trouvés dans les [bytes] premiers octets du fichier
     * et qui correspondent à [pattern] : sert à repérer un numéro de série dans une image de disque sans la lire en entier.
     * [grepPattern] est le même motif pour `grep -E`, sans apostrophe.
     */
    suspend fun tokens(path: String, bytes: Int, pattern: Regex, grepPattern: String, max: Int = 4): List<String> = withContext(Dispatchers.IO) {
        if (!Cmd.validPath(path) || '\'' in grepPattern) return@withContext emptyList()
        if (direct(path)) {
            try {
                val f = File(path)
                val n = minOf(bytes.toLong(), f.length()).toInt()
                val buf = ByteArray(n)
                f.inputStream().use { input -> var got = 0; while (got < n) { val k = input.read(buf, got, n - got); if (k <= 0) break; got += k } }
                val text = String(buf, Charsets.ISO_8859_1)
                return@withContext pattern.findAll(text).map { it.value }.distinct().take(max).toList()
            } catch (e: Exception) { /* on retente par le shell */ }
        }
        val q = Cmd.quote(path)
        shell.exec("head -c $bytes $q 2>/dev/null | tr -c '$TOKEN_CHARS' '\\n' | grep -m $max -E '$grepPattern'").output
            .lines().map { it.trim() }.filter { pattern.containsMatchIn(it) }.take(max)
    }

    /** Début d'un petit fichier texte (feuille de disque .cue / .gdi / .m3u). */
    suspend fun text(path: String, max: Int = 65536): String? = withContext(Dispatchers.IO) {
        if (!Cmd.validPath(path)) return@withContext null
        if (direct(path)) {
            try {
                return@withContext File(path).inputStream().use { input -> val buf = ByteArray(max); var got = 0; while (got < max) { val k = input.read(buf, got, max - got); if (k <= 0) break; got += k }; String(buf, 0, got, Charsets.UTF_8) }
            } catch (e: Exception) { /* on retente par le shell */ }
        }
        shell.exec("head -c $max ${Cmd.quote(path)} 2>/dev/null").output.takeIf { it.isNotBlank() }
    }

    /** Parmi [paths], ceux qui n'existent pas. */
    suspend fun missing(paths: List<String>): List<String> = withContext(Dispatchers.IO) {
        val out = ArrayList<String>()
        val viaShell = ArrayList<String>()
        val readable = HashMap<String, Boolean>()
        for (p in paths.distinct()) {
            if (!Cmd.validPath(p)) { out += p; continue }
            if (readable.getOrPut(p.substringBeforeLast('/')) { directDir(p.substringBeforeLast('/')) }) { if (!File(p).exists()) out += p } else viaShell += p
        }
        for (chunk in viaShell.chunked(40)) {
            val script = chunk.mapIndexed { i, p -> "[ -e ${Cmd.quote(p)} ] || echo @@$i" }.joinToString("; ")
            Regex("(?m)^@@(\\d+)\\s*$").findAll(shell.exec(script).output).forEach { m -> chunk.getOrNull(m.groupValues[1].toInt())?.let { out += it } }
        }
        out
    }

    /** Copie un fichier du stockage vers [dest] (fichier de l'appli). Faux s'il est introuvable, plus gros que [maxBytes], ou si la copie est incomplète. */
    suspend fun copyTo(path: String, dest: File, maxBytes: Long): Boolean = withContext(Dispatchers.IO) {
        if (!Cmd.validPath(path)) return@withContext false
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, dest.name + ".part")
        if (direct(path)) {
            try {
                val src = File(path)
                if (src.length() in 1..maxBytes) {
                    src.inputStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                    if (tmp.length() == src.length()) { dest.delete(); if (tmp.renameTo(dest)) return@withContext true }
                }
            } catch (e: Exception) { /* on retente par le shell */ }
            tmp.delete()
        }
        val q = Cmd.quote(path)
        val size = shell.exec("stat -c %s $q 2>/dev/null").output.trim().toLongOrNull() ?: return@withContext false
        if (size <= 0 || size > maxBytes) return@withContext false
        val decoder = java.util.Base64.getMimeDecoder()
        var written = 0L
        val ok = try {
            tmp.outputStream().use { o ->
                var block = 0L
                while (written < size) {
                    val b64 = shell.exec("dd if=$q bs=$CHUNK skip=$block count=1 2>/dev/null | base64 -w0").output.trim()
                    val bytes = decoder.decode(b64)
                    if (bytes.isEmpty()) break
                    o.write(bytes); written += bytes.size; block++
                }
            }
            written == size
        } catch (e: CancellationException) { tmp.delete(); throw e } catch (e: Exception) { false }
        if (ok) { dest.delete(); tmp.renameTo(dest) } else tmp.delete()
        ok && dest.exists()
    }

    /** Fichiers d'un dossier : (nom, taille, date). Vide si le dossier n'existe pas. */
    suspend fun list(dir: String): List<Triple<String, Long, Long>> = withContext(Dispatchers.IO) {
        if (!Cmd.validPath(dir)) return@withContext emptyList()
        if (directDir(dir)) {
            try {
                return@withContext File(dir).listFiles().orEmpty().filter { it.isFile }.map { Triple(it.name, it.length(), it.lastModified() / 1000) }
            } catch (e: Exception) { /* on retente par le shell */ }
        }
        // « taille date nom » : le nom vient en dernier, il peut contenir des espaces.
        val rx = Regex("^(\\d+) (\\d+) (.+)$")
        ShellLines.of(shell, "(cd ${Cmd.quote(dir)} 2>/dev/null && for f in *; do [ -f \"\$f\" ] && stat -c '%s %Y %n' \"\$f\"; done) 2>/dev/null", 2000)
            .mapNotNull { l -> rx.find(l.trim())?.let { Triple(it.groupValues[3], it.groupValues[1].toLong(), it.groupValues[2].toLong()) } }
    }
}
