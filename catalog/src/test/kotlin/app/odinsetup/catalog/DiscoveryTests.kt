package app.odinsetup.catalog

import app.odinsetup.autosetup.ConfigDiscovery
import app.odinsetup.autosetup.ConfigInjector
import app.odinsetup.autosetup.ConfigTarget
import app.odinsetup.autosetup.Edit
import app.odinsetup.autosetup.DiagnosticsCollector
import app.odinsetup.booster.PrivilegedShell
import app.odinsetup.booster.ShellResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

private class ScriptShell(val answers: List<Pair<String, String>>) : PrivilegedShell {
    val log = mutableListOf<String>()
    override suspend fun exec(command: String, stdin: File?): ShellResult {
        log += command
        return ShellResult(0, answers.firstOrNull { command.startsWith(it.first) }?.second ?: "")
    }
}

class DiscoveryTests {
    private val target = ConfigTarget(
        "PPSSPP (PSP)", listOf("org.ppsspp.ppsspp"),
        listOf("/sdcard/PSP/SYSTEM/ppsspp.ini", "/sdcard/Android/data/org.ppsspp.ppsspp/files/PSP/SYSTEM/ppsspp.ini"), null,
        listOf(Edit("Graphics", "InternalResolution", "3")),
    )

    @Test fun searchRootsIncludeAppDirsAndTopLevelFolders() {
        val r = ConfigDiscovery.searchRoots(target, target.packages)
        assertTrue("/sdcard/Android/data/org.ppsspp.ppsspp" in r)
        assertTrue("/sdcard/Android/media/org.ppsspp.ppsspp" in r)
        assertTrue("/sdcard/PSP" in r)
        assertTrue(r.none { it == "/sdcard/Android" })
    }

    @Test fun pickNewestFirstKeepsOrderAmongKnownTails() {
        val found = listOf(
            "/storage/emulated/0/Gaming/Psp/PSP/SYSTEM/ppsspp.ini",
            "/storage/emulated/0/Game/PSP/SYSTEM/ppsspp.ini",
        )
        assertEquals(found[0], ConfigDiscovery.pick(found, target, newestFirst = true))
        assertEquals(found[1], ConfigDiscovery.pick(found, target))
    }

    @Test fun pickPrefersKnownTailThenShallowest() {
        val found = listOf(
            "/sdcard/Android/data/org.ppsspp.ppsspp/files/other/ppsspp.ini",
            "/sdcard/Android/data/org.ppsspp.ppsspp/files/PSP/SYSTEM/ppsspp.ini",
            "/sdcard/Android/data/org.ppsspp.ppsspp/cache/ppsspp.ini",
            "/sdcard/PSP/SYSTEM/ppsspp.ini.bak",
        )
        assertEquals("/sdcard/Android/data/org.ppsspp.ppsspp/files/PSP/SYSTEM/ppsspp.ini", ConfigDiscovery.pick(found, target))
        assertNull(ConfigDiscovery.pick(listOf("", "find: erreur"), target))
    }

    @Test fun valueOfReadsTheRightSection() {
        val t = "[A]\nInternalResolution = 1\n[Graphics]\nInternalResolution = 3\n"
        assertEquals("3", ConfigDiscovery.valueOf(t, "Graphics", "InternalResolution"))
        assertNull(ConfigDiscovery.valueOf(t, "B", "InternalResolution"))
    }

    @Test fun injectorUsesDiscoveredPathWhenKnownOnesAreMissing() = runBlocking {
        val newPath = "/sdcard/Android/data/org.ppsspp.ppsspp/files/nouveau/ppsspp.ini"
        val shell = ScriptShell(listOf(
            "find " to "$newPath\n",
            "[ -f '$newPath'" to "Y\n",
            "cat '$newPath'" to "[Graphics]\nInternalResolution = 1\n",
        ))
        val lines = ConfigInjector(shell, File(System.getProperty("java.io.tmpdir"))).applyProfile(
            listOf(target), { true }, applyUnverified = true, dryRun = true,
        )
        assertEquals(1, lines.size)
        assertTrue(lines[0].message, lines[0].message.contains("détecté automatiquement"))
        assertTrue(lines[0].message.contains(newPath))
    }

    @Test fun diagnosticHidesSecrets() {
        val out = DiagnosticsCollector.redact(listOf("Renderer=1", "token=abc123", "Password = x"))
        assertEquals("Renderer=1", out[0])
        assertTrue(out[1].contains("masqué") && !out[1].contains("abc123"))
        assertTrue(!out[2].contains("= x"))
    }
}
