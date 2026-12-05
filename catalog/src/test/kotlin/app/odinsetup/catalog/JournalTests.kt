package app.odinsetup.catalog

import app.odinsetup.autosetup.SetupJournal
import app.odinsetup.autosetup.mkdirsJournaled
import app.odinsetup.booster.PrivilegedShell
import app.odinsetup.booster.ShellResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class JournalTests {
    private class DirShell(val existing: Set<String>) : PrivilegedShell {
        override suspend fun exec(command: String, stdin: File?): ShellResult {
            val m = Regex("""^\[ -d '([^']+)' ]""").find(command)
            return if (m != null) ShellResult(0, if (m.groupValues[1] in existing) "Y" else "") else ShellResult(0, "")
        }
    }

    @Test fun onlyNewDirsAreJournaledAndPersisted() = runBlocking {
        val f = File.createTempFile("journal", ".json").apply { delete() }
        val j = SetupJournal(f)
        DirShell(setOf("/storage/emulated/0/Roms")).mkdirsJournaled("/storage/emulated/0/Roms/gba", j)
        j.addPackage("org.ppsspp.ppsspp")
        val again = SetupJournal(f).snapshot()
        assertEquals(setOf("/storage/emulated/0/Roms/gba"), again.createdDirs)
        assertEquals(setOf("org.ppsspp.ppsspp"), again.installedPackages)
        j.clear()
        assertTrue(SetupJournal(f).isEmpty)
    }
}
