package app.odinsetup.catalog

import app.odinsetup.library.FileAccess
import app.odinsetup.library.LibraryScanner
import app.odinsetup.library.ShellLines
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FileAccessTests {
    private val data = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val serial = Regex("(?<![A-Z0-9])((?:SL|SC)[A-Z]{2})[_-]([0-9]{3})\\.?([0-9]{2})(?![0-9])")

    private fun fixture(): File {
        val dir = tempDir("fa test (1)")
        File(dir, "gros fichier 'x'.bin").writeBytes(data)
        val iso = ByteArray(100_000)
        val marker = "\u0000\u000dSLUS_005.94;1\u0000\u0001BOOT = cdrom:\\SLUS_005.94;1\r\n".toByteArray(Charsets.ISO_8859_1)
        System.arraycopy(marker, 0, iso, 50_000, marker.size)
        File(dir, "jeu.iso").writeBytes(iso)
        File(dir, "feuille.cue").writeText("FILE \"jeu.iso\" BINARY\n  TRACK 01 MODE2/2352\n")
        return dir
    }

    /** Les deux chemins (lecture directe, commandes du shell) doivent donner exactement les mêmes réponses. */
    private fun checkAll(direct: Boolean): Unit = runBlocking {
        val dir = fixture()
        val big = File(dir, "gros fichier 'x'.bin").path
        val shell = LocalShell()
        // Un fichier absent n'est pas lisible en direct : la question part alors au shell, dans les deux cas.
        val fa = FileAccess(shell, allowDirect = direct)
        val st = fa.stat(listOf(big, dir.path + "/jeu.iso", dir.path + "/absent.bin"))
        assertEquals(2, st.size)
        assertEquals(300_000L, st[big]?.first)
        assertEquals(File(big).lastModified() / 1000, st[big]?.second)
        assertTrue(fa.read(big, 1000, 128)!!.contentEquals(data.copyOfRange(1000, 1128)))
        assertTrue(fa.read(big, 300_000 - 16, 16)!!.contentEquals(data.copyOfRange(300_000 - 16, 300_000)))
        assertNull(fa.read(big, 299_990, 128))
        val tokens = fa.tokens(dir.path + "/jeu.iso", 3_000_000, serial, "^[A-Z]{4}[_-][0-9]{3}[.]?[0-9]{2}")
        assertTrue(tokens.isNotEmpty() && serial.containsMatchIn(tokens[0]))
        assertTrue(fa.text(dir.path + "/feuille.cue")!!.contains("FILE \"jeu.iso\""))
        assertEquals(setOf(dir.path + "/absent 1.bin", dir.path + "/sous/absent2.bin"), fa.missing(listOf(big, dir.path + "/absent 1.bin", dir.path + "/sous/absent2.bin")).toSet())
        val dest = File(tempDir("fa-out"), "copie.bin")
        assertTrue(fa.copyTo(big, dest, 5_000_000))
        assertTrue(dest.readBytes().contentEquals(data))
        assertFalse(fa.copyTo(big, File(dest.parentFile, "trop.bin"), 1000))
        assertFalse(File(dest.parentFile, "trop.bin").exists())
        assertEquals(listOf("feuille.cue", "gros fichier 'x'.bin", "jeu.iso"), fa.list(dir.path).map { it.first }.sorted())
        assertEquals(300_000L, fa.list(dir.path).first { it.first.startsWith("gros") }.second)
        assertTrue(fa.list(dir.path + "/nulle part").isEmpty())
        dir.deleteRecursively()
    }

    @Test fun directReads() = checkAll(direct = true)
    @Test fun shellReads() = checkAll(direct = false)

    @Test fun longOutputIsReadByPages(): Unit = runBlocking {
        val dir = tempDir("fa-many")
        File(dir, "gba").mkdirs()
        repeat(1500) { File(dir, "gba/jeu numero $it (Europe).gba").writeText("") }
        val cmd = "find '${dir.path}' -mindepth 2 -type f 2>/dev/null"
        val tmp = File(tempDir("fa-tmp"), "lines.txt").path
        val whole = ShellLines.of(LocalShell(), cmd, 20000, tmp).filter { it.isNotEmpty() }
        assertEquals(1500, whole.size)
        // Sortie trop grosse pour passer d'un coup : même résultat, lu par pages, et le fichier temporaire est effacé.
        val paged = ShellLines.of(LocalShell(maxOutput = 30_000), cmd, 20000, tmp)
        assertEquals(whole.toSet(), paged.toSet())
        assertEquals(1500, paged.size)
        assertFalse(File(tmp).exists())
        assertEquals(700, ShellLines.of(LocalShell(maxOutput = 30_000), cmd, 700, tmp).size)
        dir.deleteRecursively()
    }

    @Test fun listingGivesGamesAndExtractedSwitchFolders() {
        val root = "/storage/emulated/0/Roms"
        val games = LibraryScanner.fromListing(listOf(
            "$root/gba/Metroid.gba", "$root/switch/Jeu A [0100000000010000][v0].nsp", "$root/switch/Jeu B/exefs/main", "$root/switch/Jeu B/romfs.bin",
            "$root/switch/Jeu C.xci", "$root/gba/sous/Autre.gba", "", "$root/notes.txt",
        ), root)
        assertEquals(listOf("Autre.gba", "Metroid.gba", "Jeu A [0100000000010000][v0].nsp", "Jeu B", "Jeu C.xci"), games.map { it.fileName })
        assertEquals("switch", games.first { it.fileName == "Jeu B" }.system)
        assertEquals("$root/switch", games.first { it.fileName == "Jeu B" }.dir)
    }

    @Test fun unreadArchivesAreCountedPerConsole() {
        val root = "/storage/emulated/0/Roms"
        val skipped = app.odinsetup.library.LibrarySystems.skippedArchives(listOf(
            "$root/gba/Jeu A.zip", "$root/gba/Jeu B.rar", "$root/snes/Jeu C.7z",
            "$root/ps2/Jeu D.zip", "$root/ps2/Jeu E.rar", "$root/ps2/Jeu F.RAR", "$root/ps2/Jeu G.iso",
            "$root/switch/Jeu H.7z", "$root/inconnu/Jeu I.zip", "$root/ps2/.cache.zip", "/ailleurs/ps2/Jeu J.zip",
        ), root)
        // Game Boy Advance et Super Nintendo lisent zip et 7z : seul le .rar est à extraire.
        assertEquals(mapOf("rar" to 1), skipped["gba"])
        assertEquals(null, skipped["snes"])
        // PS2 : aucune archive n'est lue, la casse de l'extension ne compte pas, les fichiers cachés sont ignorés.
        assertEquals(mapOf("zip" to 1, "rar" to 2), skipped["ps2"])
        assertEquals(mapOf("7z" to 1), skipped["switch"])
        assertEquals(setOf("gba", "ps2", "switch"), skipped.keys)
        assertTrue(app.odinsetup.library.LibrarySystems.readsArchives("megadrive"))
        assertTrue(!app.odinsetup.library.LibrarySystems.readsArchives("dreamcast"))
    }
}
