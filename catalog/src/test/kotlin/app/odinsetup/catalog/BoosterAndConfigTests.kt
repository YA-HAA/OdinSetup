package app.odinsetup.catalog

import app.odinsetup.autosetup.IniEditor
import app.odinsetup.autosetup.RomOrganizer
import app.odinsetup.booster.BackupStore
import app.odinsetup.booster.Booster
import app.odinsetup.booster.BoosterBackup
import app.odinsetup.booster.Cmd
import app.odinsetup.booster.PrivilegedShell
import app.odinsetup.booster.ShellResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

private class FakeShell(val answers: Map<String, String> = emptyMap()) : PrivilegedShell {
    val log = mutableListOf<String>()
    override suspend fun exec(command: String, stdin: File?): ShellResult {
        log += command
        return ShellResult(0, answers.entries.firstOrNull { command.startsWith(it.key) }?.value ?: "")
    }
}

private class MemStore : BackupStore {
    var b: BoosterBackup? = null
    override fun load() = b
    override fun save(b: BoosterBackup) { this.b = b }
    override fun clear() { b = null }
}

class BoosterTest {
    @Test fun rejectsInjectionInPackageNames() {
        assertTrue(Cmd.validPackage("org.ppsspp.ppsspp"))
        assertFalse(Cmd.validPackage("a.b; rm -rf /sdcard"))
        assertFalse(Cmd.validPackage("a b.c"))
        assertFalse(Cmd.validPath("/sdcard/../data"))
    }

    @Test fun backupIsWrittenOnceAndNeverOverwritten() = runBlocking {
        val shell = FakeShell(mapOf("settings get system min_refresh_rate" to "60.0\n"))
        val store = MemStore()
        val booster = Booster(shell, store)
        booster.applyBoost(emptyList())
        val first = store.b!!.settings["MIN_REFRESH"]
        assertEquals("60.0", first)
        // une 2e application ne doit pas capturer les valeurs déjà modifiées
        val shell2 = FakeShell(mapOf("settings get system min_refresh_rate" to "120.0\n"))
        Booster(shell2, store).applyBoost(emptyList())
        assertEquals("60.0", store.b!!.settings["MIN_REFRESH"])
    }

    @Test fun missingSettingIsDeletedOnRestore() = runBlocking {
        val shell = FakeShell(mapOf("settings get system peak_refresh_rate" to "null\n"))
        val store = MemStore()
        Booster(shell, store).applyBoost(emptyList())
        assertNull(store.b!!.settings["PEAK_REFRESH"])
        val s2 = FakeShell()
        Booster(s2, store).restore()
        assertTrue(s2.log.any { it == "settings delete system peak_refresh_rate" })
        assertNull(store.b) // tout a réussi : sauvegarde supprimée
    }

    @Test fun debloatOnlyAcceptsKnownPackages() = runBlocking {
        val shell = FakeShell()
        val r = Booster(shell, MemStore()).disable("com.google.android.gms")
        assertFalse(r.ok)
        assertTrue(shell.log.isEmpty())
    }

    @Test fun whitelistParsing() {
        val dump = "system-excidle,com.a.b,1000\nuser,com.x.y,10123"
        assertTrue(Booster.isWhitelisted(dump, "com.x.y"))
        assertFalse(Booster.isWhitelisted(dump, "com.x"))
    }
}

class IniEditorTest {
    @Test fun changesExistingKeyOnlyInItsSection() {
        val l = IniEditor.parse("[A]\nRenderer = 1\n[B]\nRenderer = 9\n")
        assertEquals(IniEditor.Result.CHANGED, IniEditor.set(l, "B", "Renderer", "14"))
        assertEquals("Renderer = 1", l[1])
        assertEquals("Renderer = 14", l[3])
    }

    @Test fun addsMissingKeyAndSection() {
        val l = IniEditor.parse("[A]\nx = 1")
        assertEquals(IniEditor.Result.ADDED, IniEditor.set(l, "A", "y", "2"))
        assertEquals(IniEditor.Result.ADDED, IniEditor.set(l, "New", "k", "v"))
        assertTrue(l.contains("[New]") && l.contains("k = v"))
    }

    @Test fun sameValueIsNoop() {
        val l = IniEditor.parse("[A]\nx = 1")
        assertEquals(IniEditor.Result.SAME, IniEditor.set(l, "A", "x", "1"))
    }

    @Test fun sectionlessFileForRetroArch() {
        val l = IniEditor.parse("video_driver = \"gl\"\nmenu_driver = \"rgui\"")
        assertEquals(IniEditor.Result.CHANGED, IniEditor.set(l, null, "video_driver", "\"vulkan\""))
        assertEquals("video_driver = \"vulkan\"", l[0])
    }
}

class RomOrganizerTest {
    @Test fun ambiguousExtensionsAreNeverClassified() {
        assertNull(RomOrganizer.classify("/x/game.iso"))
        assertNull(RomOrganizer.classify("/x/game.bin"))
        assertEquals("gba", RomOrganizer.classify("/x/Pokemon.GBA"))
    }

    @Test fun biosDetection() {
        assertTrue(RomOrganizer.isBios("/x/scph5501.bin"))
        assertFalse(RomOrganizer.isBios("/x/game.bin"))
    }

    @Test fun folderHints() {
        assertEquals("gba", RomOrganizer.folderHint("/storage/emulated/0/Documents/GBA roms/Pokemon.zip"))
        assertEquals("snes", RomOrganizer.folderHint("/storage/emulated/0/Documents/Super Nintendo/Mario.zip"))
        assertEquals("psx", RomOrganizer.folderHint("/sd/jeux/PS1/FF7.chd"))
        assertNull(RomOrganizer.folderHint("/storage/emulated/0/Documents/Mario.zip"))
        assertNull(RomOrganizer.folderHint("/storage/emulated/0/Download/x.zip"))
    }

    @Test fun zipHeaderIsRead() {
        val name = "Pokemon - Emerald (France).gba".toByteArray()
        val head = ByteArray(30 + name.size)
        head[0] = 0x50; head[1] = 0x4b; head[2] = 0x03; head[3] = 0x04
        head[26] = name.size.toByte()
        name.copyInto(head, 30)
        assertEquals("Pokemon - Emerald (France).gba", RomOrganizer.firstZipEntry(head))
        assertEquals("gba", RomOrganizer.classifyZipContent(RomOrganizer.firstZipEntry(head)).first)
        assertEquals("arcade", RomOrganizer.classifyZipContent("sf2_30a.11e").first)
        assertNull(RomOrganizer.firstZipEntry(ByteArray(40)))
    }

    @Test fun quotingHandlesRealRomNames() {
        assertEquals("'/a/Don'\\''t (USA) [!].gba'", Cmd.quote("/a/Don't (USA) [!].gba"))
        assertTrue(Cmd.validPath("/storage/1234-ABCD/ROMs/Zelda & Link (E).zip"))
    }

    @Test fun movesFollowChoicesAndCompanions() {
        val o = RomOrganizer(FakeShell(), "/r", "/b")
        val plan = app.odinsetup.autosetup.RomPlan(listOf(
            app.odinsetup.autosetup.RomCandidate("/d/a.gba", "gba", ""),
            app.odinsetup.autosetup.RomCandidate("/d/ff7.cue", null, ""),
            app.odinsetup.autosetup.RomCandidate("/d/ff7 (Track 1).bin", null, "", companionOf = "/d/ff7.cue"),
            app.odinsetup.autosetup.RomCandidate("/d/x.zip", null, ""),
            app.odinsetup.autosetup.RomCandidate("/d/scph1001.bin", null, "", isBios = true),
        ), "/r", "/b")
        val m = o.moves(plan, mapOf("/d/a.gba" to "gba", "/d/ff7.cue" to "psx", "/d/x.zip" to null))
        assertEquals(
            listOf("/r/gba/a.gba", "/r/psx/ff7.cue", "/r/psx/ff7 (Track 1).bin", "/b/scph1001.bin"),
            m.map { it.to },
        )
    }

    @Test fun executeRefusesWithoutConfirmation() = runBlocking {
        val o = RomOrganizer(FakeShell())
        val failed = runCatching { o.execute(emptyList(), confirmed = false) }
        assertTrue(failed.isFailure)
    }
}
