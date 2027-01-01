package app.odinsetup.catalog

import app.odinsetup.library.FormatProbe
import app.odinsetup.library.Game
import app.odinsetup.library.GameFiles
import app.odinsetup.library.FolderGrants
import app.odinsetup.library.GameLauncher
import app.odinsetup.library.LaunchIntent
import app.odinsetup.library.LibrarySystems
import app.odinsetup.library.PlayClock
import app.odinsetup.library.RomCheck
import app.odinsetup.library.RomQuarantine
import app.odinsetup.library.UnreadKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Faire le tri : supprimer, corbeille, fichiers non lus, jeux en plusieurs disques, temps de jeu, lancement des émulateurs de rechange. */
class SortingTests {
    private fun put(f: File, text: String = "x") { f.parentFile?.mkdirs(); f.writeText(text) }

    private fun cueGame(root: File, name: String): Game {
        put(File(root, "psx/$name.cue"), "FILE \"$name (Track 1).bin\" BINARY\n  TRACK 01 MODE2/2352\nFILE \"$name (Track 2).bin\" BINARY\n  TRACK 02 AUDIO\n")
        put(File(root, "psx/$name (Track 1).bin"), "a".repeat(3000)); put(File(root, "psx/$name (Track 2).bin"), "b".repeat(3000))
        return Game("${root.path}/psx/$name.cue", "psx", "${root.path}/psx")
    }

    @Test fun trashTakesEveryTrackAndGivesThemBack() = runBlocking {
        val root = tempDir("tri (l'essai)"); val log = File(tempDir("tri-log"), "trash.log")
        val bin = RomQuarantine(LocalShell(), log, RomQuarantine.TRASH)
        val g = cueGame(root, "L'Odyssée d'Abe")
        put(File(root, "psx/Autre.chd"))
        assertEquals(listOf(g), bin.isolate(listOf(g), root.path))
        assertEquals(listOf("Autre.chd"), File(root, "psx").list()!!.toList())
        assertEquals(3, File(root, "_Corbeille/psx").list()!!.size)
        assertEquals(3, bin.stored().single().files.size)
        // Le même jeu remis par l'utilisateur, puis supprimé une deuxième fois : rien n'est écrasé dans la corbeille.
        cueGame(root, "L'Odyssée d'Abe")
        assertEquals(1, bin.isolate(listOf(g), root.path).size)
        assertEquals(6, File(root, "_Corbeille/psx").list()!!.size)
        assertEquals(2, bin.stored().size)
        assertEquals(1, bin.restore(setOf(bin.stored().last().id)))
        assertEquals(4, File(root, "psx").list()!!.size)
        // L'autre exemplaire ne remplace pas celui qui est revenu : il reste dans la corbeille.
        assertEquals(0, bin.restore()); assertEquals(1, bin.stored().size)
        root.deleteRecursively(); Unit
    }

    @Test fun emptyingTheTrashErasesOnlyWhatTheAppPutThere() = runBlocking {
        val root = tempDir("tri-vide"); val log = File(tempDir("tri-vide-log"), "trash.log")
        val bin = RomQuarantine(LocalShell(), log, RomQuarantine.TRASH)
        val g = cueGame(root, "Jeu")
        bin.isolate(listOf(g), root.path)
        put(File(root, "_Corbeille/à moi.txt"))
        assertEquals(listOf(g.path), bin.empty(root.path))
        assertEquals(listOf("à moi.txt"), File(root, "_Corbeille").list()!!.toList())
        assertFalse(bin.canUndo())
        root.deleteRecursively(); Unit
    }

    @Test fun deletingASheetKeepsTracksSharedWithAnotherSheet() = runBlocking {
        val root = tempDir("tri-partage"); val q = RomQuarantine(LocalShell(), File(tempDir("tri-partage-log"), "q.log"))
        val g = cueGame(root, "Jeu")
        put(File(root, "psx/Jeu (corrigé).cue"), "FILE \"Jeu (Track 1).bin\" BINARY\n")
        assertEquals(1, q.delete(listOf(g)).size)
        assertEquals(listOf("Jeu (Track 1).bin", "Jeu (corrigé).cue"), File(root, "psx").list()!!.sorted())
        root.deleteRecursively(); Unit
    }

    @Test fun aPlaylistGoesWithItsDiscsAndAFolderGameGoesWhole() = runBlocking {
        val root = tempDir("tri-disques"); val files = GameFiles(LocalShell())
        for (n in 1..2) put(File(root, "psx/Saga (Disc $n).chd"))
        put(File(root, "psx/Saga.m3u"), "Saga (Disc 1).chd\nSaga (Disc 2).chd\n../gb/evasion.gb\n")
        put(File(root, "wiiu/Course/code/jeu.rpx")); put(File(root, "wiiu/Course/content/a.bin"))
        val m3u = Game("${root.path}/psx/Saga.m3u", "psx", "${root.path}/psx")
        val rpx = Game("${root.path}/wiiu/Course/code/jeu.rpx", "wiiu", "${root.path}/wiiu")
        val parts = files.of(listOf(m3u, rpx))
        // Un chemin qui sort du dossier (« .. ») n'est jamais suivi.
        assertEquals(listOf("Saga.m3u", "Saga (Disc 1).chd", "Saga (Disc 2).chd"), parts.getValue(m3u).all.map { it.substringAfterLast('/') })
        assertTrue(parts.getValue(rpx).folder); assertEquals("${root.path}/wiiu/Course", parts.getValue(rpx).main)
        // Un .rpx posé directement dans le dossier de la console n'emporte jamais ce dossier.
        assertNull(GameFiles.wholeFolder(Game("${root.path}/wiiu/code/jeu.rpx", "wiiu", "${root.path}/wiiu/code")))
        assertEquals(1, RomQuarantine(LocalShell(), File(tempDir("tri-d-log"), "q.log")).delete(listOf(rpx)).size)
        assertFalse(File(root, "wiiu/Course").exists()); assertTrue(File(root, "wiiu").isDirectory)
        root.deleteRecursively(); Unit
    }

    @Test fun aPlaylistReplacesItsDiscsInTheLibrary() {
        val r = "/storage/emulated/0/Roms"
        val games = LibrarySystems.pick(listOf("$r/psx/Saga (France).m3u", "$r/psx/Saga (France) (Disc 1).chd", "$r/psx/Saga (France) (Disc 2).chd", "$r/psx/Seul (Disc 1).chd", "$r/psx/Seul (Disc 2).chd"), r)
        assertEquals(listOf("Saga (France).m3u", "Seul (Disc 1).chd", "Seul (Disc 2).chd"), games.map { it.fileName })
        assertEquals(listOf(null, 1, 2), games.map { it.disc })
    }

    @Test fun unreadFilesSayWhatToDo() {
        val r = "/storage/emulated/0/Roms"
        val list = LibrarySystems.unreadFiles(
            listOf("$r/ps2/a.rar", "$r/switch/b.nsz", "$r/snes/c.gba", "$r/3ds/d.cia", "$r/gba/ok.gba", "$r/gba/ok.zip", "$r/snes/README.md", "$r/snes/.cache.gba", "$r/switch/jeu/exefs/main.nsz", "$r/psx/e.bin", "$r/gb/photo.jpg"), r,
        ).associateBy { it.fileName }
        assertEquals(setOf("a.rar", "b.nsz", "c.gba", "d.cia"), list.keys)
        assertEquals(UnreadKind.ARCHIVE, list.getValue("a.rar").kind)
        assertEquals(UnreadKind.FOLDER to "gba", list.getValue("c.gba").let { it.kind to it.target })
        assertEquals(UnreadKind.FORMAT, list.getValue("d.cia").kind)
    }

    @Test fun wrongContentIsSpotted() = runBlocking {
        suspend fun probe(system: String, ext: String, data: ByteArray) = FormatProbe.check(system, ext, data.size.toLong()) { o, n -> if (o + n > data.size) null else data.copyOfRange(o.toInt(), o.toInt() + n) }
        fun at(size: Int, vararg p: Pair<Int, String>) = ByteArray(size).also { b -> p.forEach { (o, t) -> t.toByteArray(Charsets.ISO_8859_1).copyInto(b, o) } }
        assertNull(probe("switch", "nsp", at(64, 0 to "PFS0")))
        assertTrue(probe("switch", "nsp", at(64, 0 to "<htm")) is RomCheck.Broken)
        assertNull(probe("switch", "xci", at(0x2000, 0x1100 to "HEAD")))
        assertTrue(probe("switch", "nsp", ByteArray(0)) is RomCheck.Broken)
        val cci = at(0x5000, 0x100 to "NCSD", 0x4100 to "NCCH").also { it[0x120] = 0x20 }
        assertTrue(probe("n3ds", "3ds", cci) is RomCheck.Unknown)
        assertNull(probe("n3ds", "3ds", cci.also { it[0x418F] = 0x04 }))
        Unit
    }

    @Test fun playTimeIsTheTimeOnScreen() {
        fun ev(t: String, type: String, pkg: String = "com.retroarch.aarch64") = "    time=\"2027-01-01 $t\" type=$type package=$pkg class=x instanceId=1 taskRootPackage=$pkg flags=0x0"
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        fun ms(t: String) = fmt.parse("2027-01-01 $t")!!.time
        val text = listOf(
            ev("09:00:00", "ACTIVITY_RESUMED"), ev("09:30:00", "ACTIVITY_PAUSED"),
            ev("10:00:00", "ACTIVITY_RESUMED"), ev("10:20:00", "ACTIVITY_PAUSED"), ev("10:20:01", "ACTIVITY_STOPPED"),
            ev("10:25:00", "ACTIVITY_RESUMED", "com.autre"), ev("11:00:00", "ACTIVITY_RESUMED"), ev("11:10:00", "ACTIVITY_PAUSED"),
        ).joinToString("\n")
        // Parti à 11 h 10, revenu dans l'appli à 15 h : 30 minutes de jeu, pas 5 heures.
        assertEquals(1800L, PlayClock.seconds(text, "com.retroarch.aarch64", ms("09:59:59"), ms("15:00:00")))
        assertNull(PlayClock.seconds(text, "com.retroarch.aarch64", ms("12:00:00"), ms("15:00:00")))
    }

    /** Relevé réel (RetroArch 1.22.2, Android 14) : l'écran d'accueil de l'émulateur finit après le début de l'écran de jeu. */
    @Test fun playTimeSurvivesAnEmulatorWithTwoScreens() {
        fun at(t: String) = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).parse("2027-01-01 $t")!!.time
        fun l(t: String, type: String, cls: String, id: Int) = "    time=\"2027-01-01 $t\" type=$type package=com.retroarch class=com.retroarch.browser.$cls instanceId=$id taskRootPackage=com.retroarch taskRootClass=com.retroarch.browser.$cls flags=0x0"
        val text = listOf(
            l("01:24:51", "ACTIVITY_RESUMED", "mainmenu.MainMenuActivity", 216964347), l("01:24:52", "ACTIVITY_PAUSED", "mainmenu.MainMenuActivity", 216964347),
            l("01:24:52", "ACTIVITY_RESUMED", "retroactivity.RetroActivityFuture", 67231095), l("01:24:53", "ACTIVITY_STOPPED", "mainmenu.MainMenuActivity", 216964347),
            "    time=\"2027-01-01 01:25:03\" type=STANDBY_BUCKET_CHANGED package=com.retroarch standbyBucket=10 reason=u-mf flags=0x0 ",
            l("01:55:16", "ACTIVITY_STOPPED", "retroactivity.RetroActivityFuture", 67231095),
        ).joinToString("\n")
        assertEquals(1825L, PlayClock.seconds(text, "com.retroarch", at("01:24:50"), at("03:00:00")))
        // Encore à l'écran : le compte va jusqu'à maintenant.
        assertEquals(70L, PlayClock.seconds(text.lines().take(4).joinToString("\n"), "com.retroarch", at("01:24:50"), at("01:26:01")))
    }

    @Test fun everyInstalledEmulatorCanLaunch() {
        val r = "/storage/emulated/0/Roms"
        fun pkgs(system: String, file: String, vararg on: String) =
            GameLauncher.commands(Game("$r/$system/$file", system, "$r/$system")) { it in on }.mapNotNull { GameLauncher.packageOf(it) }.distinct()
        assertEquals(listOf("com.nanodata.armsx", "com.retroarch.aarch64"), pkgs("psx", "a.chd", "com.nanodata.armsx", "com.retroarch.aarch64"))
        assertEquals(listOf("com.armsx2"), pkgs("ps2", "a.iso", "com.armsx2"))
        assertEquals(listOf("info.cemu.cemu.watermelonu"), pkgs("wiiu", "a.wua", "info.cemu.cemu.watermelonu"))
        assertEquals(listOf("org.citron.citron_emu"), pkgs("switch", "a.nsp", "org.citron.citron_emu"))
        val nightly = GameLauncher.commands(Game("$r/nds/a.nds", "nds", "$r/nds")) { it == "me.magnum.melonds.nightly" }.single()
        assertTrue("-a me.magnum.melonds.nightly.LAUNCH_ROM" in nightly)
        assertTrue(GameLauncher.commands(Game("$r/ps3/a.iso", "ps3", "$r/ps3")) { it == "aenu.aps3e" }.single().contains("-e iso_uri 'content://"))
        assertEquals(listOf("dev.eden.eden_emulator.nightly"), pkgs("switch", "a.nsp", "dev.eden.eden_emulator.nightly"))
        assertEquals(listOf("com.seedlessds.app"), pkgs("nds", "a.nds", "com.seedlessds.app"))
        assertEquals(listOf("org.dolphinemu.mmjr"), pkgs("wii", "a.wbfs", "org.dolphinemu.mmjr"))
        assertEquals(emptyList<String>(), pkgs("ps3", "a.iso", "net.rpcsx"))
        assertNotNull(GameLauncher.openOnlyFor("ps3") { it == "net.rpcsx" })
    }

    /** Droits de lecture tels qu'Android les liste (`dumpsys activity permissions`) : chaque émulateur n'a que les siens. */
    @Test fun grantedFoldersAreRecognised() {
        val r = "/storage/emulated/0/Roms"
        val game = Game("$r/psp/Jeu d'essai.iso", "psp", "$r/psp")
        fun uri(t: String) = "content://com.android.externalstorage.documents/tree/$t"
        val dump = listOf(
            "  * UID 10201 holds:", "    UriPermission{a1b2 ${uri("primary%3ARoms%2Fpsp")} [user 0][prefix]}",
            "  * UID 10202 holds:", "    UriPermission{a1b3 ${uri("primary%3ARoms")} [user 0][prefix]}",
            "  * UID 10203 holds:", "    UriPermission{a1b4 ${uri("primary%3APSP")} [user 0][prefix]}", "    UriPermission{a1b5 ${uri("primary%3ARoms%2Fpsp/document/primary%3ARoms%2Fpsp%2Fautre.iso")} [user 0]}",
        ).joinToString("\n")
        fun a(uid: Int, d: String = dump) = FolderGrants.access(d, uid, game)
        assertEquals(FolderGrants.Access(FolderGrants.State.GRANTED, "primary:Roms/psp"), a(10201))
        assertEquals("dossier plus haut", FolderGrants.Access(FolderGrants.State.GRANTED, "primary:Roms"), a(10202))
        assertEquals("un seul autre fichier ne compte pas", FolderGrants.State.NONE, a(10203).state)
        assertEquals(FolderGrants.State.NONE, a(10999).state)
        assertEquals(FolderGrants.State.NONE, a(10201, "  (nothing)").state)
        assertEquals("réponse vide : on ne conclut rien", FolderGrants.State.UNKNOWN, a(10201, "").state)
        assertTrue(GameLauncher.safUri(game, "primary:Roms")!!.contains("/tree/primary%3ARoms/document/primary%3ARoms%2Fpsp%2F"))
        assertFalse(FolderGrants.lendable(Game("$r/psx/a.cue", "psx", "$r/psx")))
        assertTrue(FolderGrants.lendable(game))
    }

    /** L'appli doit pouvoir rejouer elle-même chaque commande qui contient un lien de jeu. */
    @Test fun everyLaunchCommandCanBeReplayed() {
        val r = "/storage/emulated/0/Roms"
        for ((sys, file) in listOf("gc" to "L'île (Fr).iso", "psx" to "a.chd", "ps2" to "a.iso", "ps3" to "a.iso", "xbox" to "a.iso", "xbox360" to "a.iso", "wiiu" to "a.wua", "psp" to "a.iso", "n3ds" to "a.3ds", "nds" to "a.nds", "dreamcast" to "a.chd", "switch" to "a.nsp", "n64" to "a.z64")) {
            val g = Game("$r/$sys/$file", sys, "$r/$sys"); val saf = GameLauncher.safUri(g)!!
            val all = GameLauncher.commands(g) { true }.filter { saf in it }
            assertTrue(sys, all.isNotEmpty())
            for (c in all) {
                val i = checkNotNull(LaunchIntent.parse(c)) { c }
                assertEquals(GameLauncher.packageOf(c), i.pkg)
                assertTrue("$c : le lien se perd", i.data == saf || saf in i.strings.values)
                assertFalse(i.cls.startsWith("."))
            }
        }
        val duck = LaunchIntent.parse("am start -n a.b/.C --activity-clear-task --ez resumeState false -e bootPath 'x '\\''y'\\'''")!!
        assertEquals("a.b.C", duck.cls); assertEquals(mapOf("resumeState" to false), duck.booleans); assertEquals("x 'y'", duck.strings["bootPath"]); assertTrue(duck.clear)
        assertNull(LaunchIntent.parse("am start -n a.b/.C --inconnu 3"))
    }

    @Test fun gitLabReleasesAreRead() {
        val json = """[{"tag_name":"v2.1","name":"2.1","description":"Notes [DroidDeck-arm64.apk](/uploads/abc/DroidDeck-arm64.apk)","assets":{"links":[{"name":"APK","url":"https://gitlab.com/x/y/-/package_files/1/download/app-v2.1.apk"}]}}]"""
        val rel = GitLabReleases.parse(json, "https://gitlab.com/x/y").single()
        assertEquals("v2.1", rel.tagName)
        assertEquals(listOf("app-v2.1.apk", "DroidDeck-arm64.apk"), rel.assets.map { it.name })
        assertEquals("https://gitlab.com/x/y/uploads/abc/DroidDeck-arm64.apk", rel.assets[1].url)
    }

    @Test fun theEmbeddedCatalogueHasNoDuplicatesAndKeepsOurEntries() {
        val entries = CatalogRepository.parse(File("src/main/assets/emulators_catalog_snapshot.json").readText())
        assertEquals(entries.size, entries.map { it.id }.toSet().size)
        assertTrue(entries.any { it.id == CatalogExtras.PEANUTS })
        assertTrue(ConsoleMap.odinPortalPreset.all { id -> entries.any { it.id == id } })
    }
}
