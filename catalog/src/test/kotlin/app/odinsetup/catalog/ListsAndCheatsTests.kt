package app.odinsetup.catalog

import app.odinsetup.library.CheatBook
import app.odinsetup.library.CheatRepository
import app.odinsetup.library.CoverMatcher
import app.odinsetup.library.Game
import app.odinsetup.library.GameLauncher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Listes tenues dans le dépôt (ports, sources de mods), descriptions du catalogue et codes de triche. */
class ListsAndCheatsTests {
    private val ports = OnlineLists.parsePorts(OnlineLists.bundled(OnlineLists.PORTS))
    private val mods = OnlineLists.parseMods(OnlineLists.bundled(OnlineLists.MODS))

    @After fun putBack() { PortCatalog.use(ports); ModCatalog.use(mods) }

    @Test fun bundledListsAreCompleteAndValid() {
        // Rien n'est écarté par la vérification : une faute de frappe dans un fichier se verrait ici.
        assertEquals(Regex("\"id\"").findAll(OnlineLists.bundled(OnlineLists.PORTS)).count(), ports.size)
        assertEquals(Regex("\"id\"").findAll(OnlineLists.bundled(OnlineLists.MODS)).count(), mods.size)
        assertTrue(ports.size >= 25)
        assertEquals("chaque rayon a au moins une adresse", ModCatalog.kinds.keys, mods.map { it.kind }.toSet())
        val known = app.odinsetup.autosetup.RomSystems.all.map { it.key }.toSet()
        assertEquals(emptySet<String>(), mods.flatMap { it.systems }.toSet() - known)
        assertEquals(emptySet<String>(), ports.map { it.system }.filter { it.isNotEmpty() }.toSet() - known)
    }

    @Test fun badEntriesFromTheNetworkAreIgnored() {
        val list = OnlineLists.parsePorts(
            """{"ports":[{"id":"extra.ok","name":"A","game":"B","repo":"moi/jeu"},{"id":"com.android.settings","name":"A","game":"B","repo":"moi/jeu"},
               {"id":"extra.x1","name":"A","game":"B","repo":"https://ailleurs.example/x"},{"id":"extra.ok","name":"Double","game":"B","repo":"moi/autre"}]}""",
        )
        assertEquals(listOf("extra.ok"), list.map { it.id })
        assertEquals("A", list[0].name)
        assertTrue(OnlineLists.parseMods("""{"sources":[{"id":"ab","name":"N","about":"","kind":"jeux","url":"http://pas.sur"},{"id":"cd","name":"N","about":"","kind":"inconnu","url":"https://x.y"}]}""").isEmpty())
    }

    @Test fun listIsReadOnlineOnceADay() = runTest {
        val dir = tempDir("listes")
        val log = mutableListOf<String>()
        val http = fakeHttp(log) { url ->
            if (url.endsWith("ports.json")) 200 to """{"ports":[{"id":"extra.neuf","name":"Neuf","game":"Jeu","repo":"moi/neuf","added":"2027-01-01"}]}""".toByteArray() else 404 to ByteArray(0)
        }
        val repo = ListsRepository(dir, http)
        assertTrue(repo.refresh())
        assertEquals(listOf("extra.neuf"), PortCatalog.all.map { it.id })
        assertTrue("le nouveau port s'installe comme les autres", CatalogExtras.apps.any { it.id == "extra.neuf" } && CatalogExtras.isLearnable("extra.neuf"))
        assertEquals("la liste des mods, qui n'a pas répondu, ne change pas", mods.size, ModCatalog.all.size)
        log.clear(); repo.refresh()
        assertTrue("relue trop tôt", log.none { it.endsWith("ports.json") })
        // L'appli vient d'être mise à jour : sa propre liste est plus fraîche que la copie gardée.
        PortCatalog.use(ports); repo.load(System.currentTimeMillis() + 60_000)
        assertEquals(ports.size, PortCatalog.all.size)
        repo.load(0)
        assertEquals(1, PortCatalog.all.size)
    }

    @Test fun newLabelLastsAMonth() {
        val d = LocalDate.parse("2027-01-15")
        assertTrue(OnlineLists.isNew("2027-01-01", d)); assertFalse(OnlineLists.isNew("2026-12-01", d)); assertFalse(OnlineLists.isNew("", d)); assertFalse(OnlineLists.isNew("2027-02-01", d))
    }

    @Test fun sourcesForMyConsolesComeFirst() {
        val list = ModCatalog.pick(null, setOf("ps2"))
        val first = list.takeWhile { "ps2" in it.systems || it.systems.isEmpty() }
        assertTrue(first.isNotEmpty() && list.drop(first.size).none { "ps2" in it.systems })
        assertTrue(ModCatalog.pick("triche", emptySet()).all { it.kind == "triche" })
    }

    @Test fun everyInstallableAppIsDescribed() {
        val entries = CatalogRepository.parse(checkNotNull(javaClass.getResourceAsStream("/emulation-pack.json")).bufferedReader().readText()).filter { it.installable && it.group != ConsoleGroup.PORTS }
        assertEquals(emptyList<String>(), entries.filter { AppNotes.of(it.app).isBlank() }.map { it.id })
    }

    // --- Codes de triche ---

    private val sample = "cheats = 3\r\n\r\ncheat0_desc = \"Vies infinies\"\r\ncheat0_code = \"7E0DBF63\"\r\ncheat0_enable = false\r\n\r\ncheat1_desc = \"Saut, haut\"\r\ncheat1_code = \"01FF63C1+0100\"\r\ncheat1_enable = true\r\ncheat2_desc = \"Sans ligne\"\r\ncheat2_code = \"00\""

    @Test fun cheatFileIsReadAndRewritten() {
        val list = CheatBook.parse(sample)
        assertEquals(listOf("Vies infinies", "Saut, haut", "Sans ligne"), list.map { it.name })
        assertEquals(listOf(false, true, false), list.map { it.on })
        val out = CheatBook.withEnabled(sample, setOf(0, 2))
        assertEquals(listOf(true, false, true), CheatBook.parse(out).map { it.on })
        assertTrue("les codes eux-mêmes sont intacts", "cheat1_code = \"01FF63C1+0100\"" in out && "cheat0_code = \"7E0DBF63\"" in out)
        assertFalse(CheatBook.parse(CheatBook.withEnabled(out, emptySet())).any { it.on })
    }

    @Test fun everyRetroArchConsoleHasACheatFolder() {
        for ((sys, core) in GameLauncher.cores) {
            assertNotNull("$core sans dossier", CheatBook.coreFolder[core])
            assertNotNull("$sys sans dossier dans la base", CheatBook.folder(sys))
        }
        assertEquals("/storage/emulated/0/RetroArch/cheats/Gambatte/Tetris (World).cht", CheatBook.pathFor(Game("/roms/gb/Tetris (World).gb", "gb", "/roms/gb")))
        assertNull(CheatBook.pathFor(Game("/roms/ps2/a.iso", "ps2", "/roms/ps2")))
    }

    @Test fun regionIsTakenIntoAccount() {
        val names = listOf("Super Mario World (USA)", "Super Mario World (USA) (Game Genie)", "Super Mario World (Europe) (Action Replay)", "Super Metroid (Japan, USA)", "Blast Corps (U) (V1.0)")
        val index = CoverMatcher.index(names)
        assertEquals("Super Mario World (Europe) (Action Replay)", CheatBook.candidates("Super Mario World (Europe)", index).first())
        assertEquals(3, CheatBook.candidates("Super Mario World (USA)", index).size)
        assertTrue(CheatBook.otherRegion("Blast Corps (Europe)", "Blast Corps (U) (V1.0)"))
        assertFalse(CheatBook.otherRegion("Blast Corps (USA)", "Blast Corps (U) (V1.0)"))
        assertFalse("région inconnue : pas d'alerte", CheatBook.otherRegion("Blast Corps", "Blast Corps (U) (V1.0)"))
        assertEquals("USA · Game Genie", CheatBook.label("Super Mario World (USA) (Game Genie)"))
        assertTrue(CheatBook.candidates("Jeu Inconnu", index).isEmpty())
    }

    @Test fun cheatListComesFromTheLibretroTree() = runTest {
        val log = mutableListOf<String>()
        val http = fakeHttp(log) { url ->
            when {
                url.endsWith("trees/master:cht") -> 200 to """{"tree":[{"path":"Nintendo - Game Boy","sha":"abc"},{"path":"Sega - 32X","sha":"def"}]}""".toByteArray()
                url.endsWith("trees/abc") -> 200 to """{"tree":[{"path":"Tetris (World) (GameShark).cht","sha":"1"},{"path":"lisezmoi.txt","sha":"2"}]}""".toByteArray()
                url.endsWith("Nintendo%20-%20Game%20Boy/Tetris%20%28World%29%20%28GameShark%29.cht") -> 200 to sample.toByteArray()
                else -> 404 to ByteArray(0)
            }
        }
        val dir = tempDir("listes")
        val repo = CheatRepository(http, dir)
        val index = checkNotNull(repo.index("gb"))
        val name = CheatBook.candidates("Tetris (World)", index).single()
        assertEquals("Tetris (World) (GameShark)", name)
        assertEquals(3, CheatBook.parse(checkNotNull(repo.read("gb", name))).size)
        assertNull(repo.read("gb", "Absent"))
        // Deuxième ouverture de l'appli : la liste gardée suffit.
        log.clear(); assertNotNull(CheatRepository(http, dir).index("gb")); assertTrue(log.isEmpty())
    }
}
