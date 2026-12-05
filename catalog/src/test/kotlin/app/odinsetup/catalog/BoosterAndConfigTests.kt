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

    @Test fun executeRefusesWithoutConfirmation() = runBlocking {
        val o = RomOrganizer(FakeShell())
        val failed = runCatching { o.execute(app.odinsetup.autosetup.RomPlan(emptyList(), emptyList(), emptyList()), confirmed = false) }
        assertTrue(failed.isFailure)
    }
}
