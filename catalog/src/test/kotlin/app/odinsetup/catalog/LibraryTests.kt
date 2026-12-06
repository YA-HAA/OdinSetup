package app.odinsetup.catalog

import app.odinsetup.library.Game
import app.odinsetup.library.GameLauncher
import app.odinsetup.library.LibrarySystems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTests {
    private val root = "/storage/emulated/0/Roms"

    @Test fun pickKeepsGamesAndDropsCompanions() {
        val games = LibrarySystems.pick(listOf(
            "$root/gamecube/Zelda (Europe).rvz", "$root/Gba/Metroid.gba", "$root/Gba/notes.txt",
            "$root/psx/Crash/Crash.cue", "$root/psx/Crash/Crash (Track 1).bin", "$root/inconnu/x.gba", "$root/Gba/.cache.gba",
        ), root)
        assertEquals(listOf("Metroid.gba", "Zelda (Europe).rvz", "Crash.cue"), games.map { it.fileName })
        assertEquals("gc", games[1].system)
        assertEquals("Zelda", games[1].title)
        assertEquals("$root/gamecube", games[1].dir)
    }

    @Test fun coverAndSafUri() {
        val g = Game("$root/gamecube/Zelda & Co (Europe).rvz", "gc", "$root/gamecube")
        assertEquals("https://thumbnails.libretro.com/Nintendo%20-%20GameCube/Named_Boxarts/Zelda%20_%20Co%20%28Europe%29.png", LibrarySystems.coverUrl(g))
        assertEquals(
            "content://com.android.externalstorage.documents/tree/primary%3ARoms%2Fgamecube/document/primary%3ARoms%2Fgamecube%2FZelda%20%26%20Co%20%28Europe%29.rvz",
            GameLauncher.safUri(g),
        )
        assertEquals("1234-ABCD:Roms/gba/a.gba", GameLauncher.docId("/storage/1234-ABCD/Roms/gba/a.gba"))
    }

    @Test fun commandsOnlyForInstalledEmulators() {
        val gba = Game("$root/Gba/L'aventure.gba", "gba", "$root/Gba")
        val cmds = GameLauncher.commands(gba) { it == "com.retroarch.aarch64" }
        assertEquals(1, cmds.size)
        assertTrue(cmds[0].contains("mgba_libretro_android.so") && cmds[0].contains("'/storage/emulated/0/Roms/Gba/L'\\''aventure.gba'"))
        assertTrue(GameLauncher.commands(gba) { false }.isEmpty())
        assertTrue(GameLauncher.failed("Error type 3\nError: Activity class {x} does not exist."))
        assertTrue(!GameLauncher.failed("Starting: Intent { cmp=x/y }"))
    }
}
