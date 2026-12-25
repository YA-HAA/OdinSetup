package app.odinsetup.catalog

import app.odinsetup.library.ContentIdentifier
import app.odinsetup.library.FileAccess
import app.odinsetup.library.Game
import app.odinsetup.library.RomCheck
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ContentIdTests {
    private fun md5(b: ByteArray) = java.security.MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02X".format(it) }
    private fun dat(vararg games: Pair<String, String>) = games.joinToString("\n") { (name, hash) ->
        "game (\n\tname \"$name\"\n\trom ( name \"x.bin\" size 1 ${if (hash.length == 8) "crc" else "md5"} $hash )\n)"
    } + "\n"

    /** Lecture directe (l'appli calcule les empreintes) et shell (md5sum, od) doivent reconnaître exactement les mêmes jeux. */
    private fun identifyAll(direct: Boolean): Unit = runBlocking {
        val root = tempDir("contenu (test)")
        fun file(rel: String, bytes: ByteArray): String { val f = File(root, rel); f.parentFile?.mkdirs(); f.writeBytes(bytes); return f.path }
        val gb = ByteArray(40_000) { (it * 7 % 253).toByte() }
        val snesRom = ByteArray(2048) { (it % 199).toByte() }
        val gba = ByteArray(5000) { (it % 97).toByte() }
        val zip = java.io.ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { z -> z.putNextEntry(ZipEntry("n'importe quoi.gba")); z.write(gba); z.closeEntry() } }.toByteArray()
        val crc = "%08X".format(CRC32().also { it.update(gba) }.value)
        val z64 = byteArrayOf(0x80.toByte(), 0x37, 0x12, 0x40) + ByteArray(70_000) { (it * 13 % 241).toByte() }
        val v64 = z64.copyOf().also { ContentIdentifier.n64Swap(it, it.size, "v64") }
        val n64 = z64.copyOf().also { ContentIdentifier.n64Swap(it, it.size, "n64") }
        assertEquals("v64", ContentIdentifier.n64Order(v64)); assertEquals("n64", ContentIdentifier.n64Order(n64)); assertEquals("z64", ContentIdentifier.n64Order(z64))
        assertEquals(null, ContentIdentifier.n64Order(byteArrayOf(1, 2, 3, 4)))
        val games = listOf(
            Game(file("gb/mal nomme 'x'.gb", gb), "gb", root.path + "/gb"),
            // Copie SNES avec 512 octets d'en-tête de copieur devant la ROM : ils ne comptent pas.
            Game(file("snes/copie.sfc", ByteArray(512) { 1 } + snesRom), "snes", root.path + "/snes"),
            Game(file("gba/archive.zip", zip), "gba", root.path + "/gba"),
            Game(file("gb/inconnu.gb", ByteArray(3000) { 9 }), "gb", root.path + "/gb"),
            Game(file("gb/vide.gb", ByteArray(0)), "gb", root.path + "/gb"),
            // Nintendo 64 : même jeu dans les trois ordres d'octets, dont un fichier .z64 qui est en réalité un .v64.
            Game(file("n64/normal.z64", z64), "n64", root.path + "/n64"),
            Game(file("n64/echange.v64", v64), "n64", root.path + "/n64"),
            Game(file("n64/inverse.n64", n64), "n64", root.path + "/n64"),
            Game(file("n64/menteur.z64", v64), "n64", root.path + "/n64"),
        )
        val requests = mutableListOf<String>()
        val http = fakeHttp(requests) { url ->
            val text = when {
                "Nintendo%2064" in url -> dat("Jeu N64 (USA)" to md5(z64))
                "Game%20Boy%20Advance" in url -> dat("Jeu GBA (Europe)" to crc)
                "Super%20Nintendo" in url -> dat("Jeu SNES (USA)" to md5(snesRom))
                "Game%20Boy.dat" in url -> dat("Jeu GB (France)" to md5(gb))
                else -> ""
            }
            (if (text.isEmpty()) 404 else 200) to text.toByteArray()
        }
        val cache = tempDir("contenu-cache")
        val shell = LocalShell()
        val id = ContentIdentifier(if (direct) NoShell else shell, http, cache, FileAccess(if (direct) NoShell else shell, allowDirect = direct))
        val names = id.identify(games)
        assertEquals("Jeu GB (France)", names[games[0].path])
        assertEquals("Jeu SNES (USA)", names[games[1].path])
        assertEquals("Jeu GBA (Europe)", names[games[2].path])
        assertEquals(RomCheck.Ok, id.checks[games[0].path])
        assertTrue(id.checks[games[3].path] is RomCheck.Unknown)
        assertEquals(RomCheck.Broken("fichier vide"), id.checks[games[4].path])
        assertEquals("Jeu N64 (USA)", names[games[5].path])
        if (direct) {
            // L'appli remet les octets dans l'ordre : les quatre fichiers sont le même jeu, quelle que soit leur extension.
            for (i in 6..8) assertEquals("Jeu N64 (USA)", names[games[i].path])
            assertEquals(7, names.size)
            assertTrue(id.summary, id.summary.contains("dont 9 en lecture directe"))
        } else {
            // Par le shell, les .n64 / .v64 sont laissés de côté (aucun verdict) ; le .z64 mal étiqueté reste inconnu.
            assertEquals(4, names.size)
            assertEquals(null, id.checks[games[6].path]); assertEquals(null, id.checks[games[7].path])
            assertTrue(id.checks[games[8].path] is RomCheck.Unknown)
            assertTrue(id.summary, id.summary.contains("dont 0 en lecture directe"))
        }
        assertEquals(md5(gb), id.knownHashes()[games[0].path]?.second?.first())
        assertEquals(40_000L, id.knownHashes()[games[0].path]?.first)
        // Second passage : résultats gardés, aucune liste retéléchargée.
        val asked = requests.size
        val again = ContentIdentifier(if (direct) NoShell else shell, http, cache, FileAccess(if (direct) NoShell else shell, allowDirect = direct))
        assertEquals(names, again.identify(games))
        assertEquals(asked, requests.size)
        if (!direct) {
            // La lecture directe arrive plus tard (réglage activé) : le .z64 mal étiqueté, resté « inconnu », est réexaminé une fois et reconnu,
            // et les .n64 / .v64 jusque-là laissés de côté le sont aussi.
            val later = ContentIdentifier(shell, http, cache, FileAccess(shell, allowDirect = true))
            val all = later.identify(games)
            for (i in 5..8) assertEquals("Jeu N64 (USA)", all[games[i].path])
            assertEquals(RomCheck.Ok, later.checks[games[8].path])
            assertTrue(later.summary, later.summary.contains("4 analysée(s) (dont 3 en lecture directe)") || later.summary.contains("3 analysée(s) (dont 3 en lecture directe)"))
        }
        root.deleteRecursively(); cache.deleteRecursively()
    }

    @Test fun cartridgesAreIdentifiedByDirectReads() = identifyAll(direct = true)
    @Test fun cartridgesAreIdentifiedThroughTheShell() = identifyAll(direct = false)
}
