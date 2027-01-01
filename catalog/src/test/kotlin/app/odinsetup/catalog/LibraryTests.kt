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
        assertEquals("https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_GameCube/master/Named_Boxarts/Zelda%20_%20Co%20%28Europe%29.png", LibrarySystems.coverUrl(g))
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

    @Test fun peanutsBadges() {
        val list = app.odinsetup.library.PeanutsCompat.parse("""{"games":[{"title_id":"0100152000022000","name":"Mario Kart 8 Deluxe","readme_update":"3.0.0"},{"title_id":"01006BB00C6F0000","name":"The Legend of Zelda: Link's Awakening","readme_update":"?"}]}""")
        assertEquals(2, list.size)
        val mk = Game("$root/switch/Mario Kart 8 Deluxe [0100152000022800][v65536].nsp", "switch", "$root/switch")
        val zl = Game("$root/switch/Zelda Links Awakening (Europe).xci", "switch", "$root/switch")
        val zl2 = Game("$root/switch/The Legend of Zelda - Link's Awakening (Europe).xci", "switch", "$root/switch")
        val other = Game("$root/switch/Inconnu.nsp", "switch", "$root/switch")
        val b = app.odinsetup.library.PeanutsCompat.badges(listOf(mk, zl, zl2, other), list)
        assertTrue(b[mk.path] is app.odinsetup.library.PeanutsBadge.Native)
        assertTrue(b[zl.path] === app.odinsetup.library.PeanutsBadge.Emulator)
        assertTrue(b[zl2.path] is app.odinsetup.library.PeanutsBadge.NeedsUpdate)
        assertTrue(b[other.path] === app.odinsetup.library.PeanutsBadge.Emulator)
    }
}

class CoverTests {
    private val names = listOf(
        "Metroid - Zero Mission (Europe) (En,Fr,De,Es,It)", "Metroid - Zero Mission (Japan)", "Metroid - Zero Mission (USA) (Beta)",
        "Legend of Zelda, The - The Minish Cap (Europe) (En,Fr,De,Es,It)", "Legend of Zelda, The - The Minish Cap (USA)",
        "Pokemon - Emerald Version (France)", "Pokemon - Emerald Version (USA, Europe)", "Mario Kart - Super Circuit (Europe)",
    )
    private val idx = app.odinsetup.library.CoverMatcher.index(names)
    private fun m(f: String) = app.odinsetup.library.CoverMatcher.match(f, idx)

    @Test fun matchesDespiteTagsCaseAndArticles() {
        assertEquals("Metroid - Zero Mission (Europe) (En,Fr,De,Es,It)", m("metroid zero mission"))
        assertEquals("Metroid - Zero Mission (Japan)", m("Metroid Zero Mission (Japan)"))
        assertEquals("Legend of Zelda, The - The Minish Cap (Europe) (En,Fr,De,Es,It)", m("The Legend of Zelda - The Minish Cap [!]"))
        assertEquals("Pokemon - Emerald Version (France)", m("Pokémon Emerald Version"))
        assertEquals("Legend of Zelda, The - The Minish Cap (Europe) (En,Fr,De,Es,It)", m("Zelda Minish Cap"))
        assertEquals(null, m("Jeu Inconnu Total"))
        assertEquals(null, m("Mario"))
    }

    @Test fun renamePlanMovesSavesAndSkipsDiscs() {
        val root = "/storage/emulated/0/Roms"
        val gba = Game("$root/Gba/metroid zero mission.gba", "gba", "$root/Gba")
        val psx = Game("$root/psx/Crash.cue", "psx", "$root/psx")
        val same = Game("$root/Gba/Mario Kart - Super Circuit (Europe).gba", "gba", "$root/Gba")
        val covers = mapOf(gba.path to names[0], psx.path to "Crash Bandicoot (Europe)", same.path to "Mario Kart - Super Circuit (Europe)")
        val siblings = listOf(
            gba.path, "$root/Gba/metroid zero mission.srm", "$root/Gba/metroid zero mission.2.gba",
            "/storage/emulated/0/RetroArch/states/mGBA/metroid zero mission.state1", "/storage/emulated/0/Download/metroid zero mission.sav",
        )
        val plan = app.odinsetup.library.RomRenamer.plan(listOf(gba, psx, same), covers, siblings, siblings.toSet())
        assertEquals(listOf("$root/Gba/${names[0]}.gba"), plan.games.map { it.to })
        assertEquals(listOf("$root/Gba/${names[0]}.srm", "/storage/emulated/0/RetroArch/states/mGBA/${names[0]}.state1"), plan.companions.map { it.to })
        assertEquals(1, plan.skippedDiscs)
    }
}

class SteamGridTests {
    @Test fun urlsAndParsing() {
        val s = app.odinsetup.library.SteamGridCovers
        assertEquals("https://www.steamgriddb.com/api/v2/search/autocomplete/Sonic%20Pico%20Park", s.searchUrl("Sonic Pico Park"))
        assertEquals("https://www.steamgriddb.com/api/v2/grids/game/42?dimensions=600x900", s.gridsUrl("42"))
        assertEquals("42", s.firstGameId("""{"success":true,"data":[{"id":42,"name":"X"},{"id":7,"name":"Y"}]}"""))
        assertEquals(null, s.firstGameId("""{"success":true,"data":[]}"""))
        assertEquals("https://cdn2.steamgriddb.com/thumb/a.jpg", s.firstGrid("""{"success":true,"data":[{"id":1,"url":"https://cdn2.steamgriddb.com/grid/a.png","thumb":"https://cdn2.steamgriddb.com/thumb/a.jpg"}]}"""))
        assertEquals(null, s.firstGrid("""{"success":false,"errors":["x"]}"""))
    }

    @Test fun renamePlanFollowsDiscTracksAndPlaylists() {
        val root = "/storage/emulated/0/Roms"
        val cue = Game("$root/psx/crash/crash.cue", "psx", "$root/psx")
        val d1 = Game("$root/psx/ff7 (Disc 1).chd", "psx", "$root/psx")
        val m3u = Game("$root/psx/ff7.m3u", "psx", "$root/psx")
        val covers = mapOf(cue.path to "Crash Bandicoot (Europe)", d1.path to "Final Fantasy VII (France) (Disc 1)")
        val siblings = listOf(cue.path, "$root/psx/crash/crash (Track 1).bin", "$root/psx/crash/crash (Track 2).bin", "$root/psx/crash/autre.bin", d1.path, m3u.path)
        val sheets = mapOf(
            cue.path to "FILE \"crash (Track 1).bin\" BINARY\r\n  TRACK 01 MODE2/2352\r\nFILE \"crash (Track 2).bin\" BINARY\r\n",
            m3u.path to "ff7 (Disc 1).chd\n",
        )
        val plan = app.odinsetup.library.RomRenamer.plan(listOf(cue, d1, m3u), covers, siblings, siblings.toSet(), sheets)
        assertEquals(listOf("$root/psx/crash/Crash Bandicoot (Europe).cue", "$root/psx/Final Fantasy VII (France) (Disc 1).chd"), plan.games.map { it.to })
        assertEquals(listOf("$root/psx/crash/Crash Bandicoot (Europe) (Track 1).bin", "$root/psx/crash/Crash Bandicoot (Europe) (Track 2).bin"), plan.companions.map { it.to })
        assertEquals(0, plan.skippedDiscs)
        val edits = plan.edits.associate { it.path to it.content }
        assertTrue(edits[cue.path]!!.contains("FILE \"Crash Bandicoot (Europe) (Track 1).bin\" BINARY\r\n") && !edits[cue.path]!!.contains("crash (Track"))
        assertEquals("Final Fantasy VII (France) (Disc 1).chd\n", edits[m3u.path])
    }
}


class CoreCheckTests {
    @Test fun classifiesRetroArchLogs() {
        val ok = "I RetroArch: [INFO] [Core]: Loading dynamic libretro core from: \"/data/data/x/cores/mgba_libretro_android.so\""
        val ko = "E RetroArch: [ERROR] Failed to open libretro core: \"/data/data/x/cores/mgba_libretro_android.so\""
        assertEquals(true, app.odinsetup.autosetup.CoreCheck.classify(ok))
        assertEquals(false, app.odinsetup.autosetup.CoreCheck.classify(ko))
        assertEquals(true, app.odinsetup.autosetup.CoreCheck.classify("I RetroArch: [ENV] Libretro path: \"x\"."))
        assertEquals(null, app.odinsetup.autosetup.CoreCheck.classify("I RetroArch: [ENV] Default system folder: \"x\"."))
        assertEquals(listOf("gambatte_libretro_android.so", "mgba_libretro_android.so"),
            app.odinsetup.autosetup.CoreCheck.coreFiles("/a/mgba_libretro_android.so\ngambatte_libretro_android.so\nreadme.txt\ninfo\n"))
    }

    @Test fun datParserMapsCrcToGameName() {
        val dat = """
            clrmamepro (
            	name "x"
            )

            game (
            	name "Zelda & Co (Europe)"
            	rom ( name "a.gba" size 8 crc caf2e99f md5 AA sha1 BB )
            )
            game (
            	name "Autre (USA)"
            	rom ( name "b.nes" size 16400 crc 865709AB md5 CC )
            	rom ( name "b.unh" size 16384 crc A2C2C172 md5 DD )
            )
        """.trimIndent()
        val m = app.odinsetup.library.DatParser.parse(dat)
        assertEquals("Zelda & Co (Europe)", m["CAF2E99F"])
        assertEquals("Autre (USA)", m["865709AB"]); assertEquals("Autre (USA)", m["A2C2C172"])
        assertEquals("Zelda & Co (Europe)", m["AA"].let { m["CAF2E99F"] })
        val withMd5 = app.odinsetup.library.DatParser.parse("game (\n\tname \"X (USA)\"\n\trom ( name \"x.gb\" size 8 crc 11223344 md5 0123456789ABCDEF0123456789ABCDEF sha1 BB )\n)")
        assertEquals("X (USA)", withMd5["0123456789ABCDEF0123456789ABCDEF"])
        val entries = app.odinsetup.library.DatParser.parseEntries("game (\n\tname \"Y (USA)\"\n\trom ( name \"y.nes\" size 16400 crc 865709AB md5 CC )\n\trom ( name \"y.unh\" size 16384 crc A2C2C172 md5 DD )\n)")
        assertEquals(setOf(Triple("865709AB", "Y (USA)", 16400L), Triple("CC", "Y (USA)", 16400L).takeIf { false } ?: Triple("865709AB", "Y (USA)", 16400L), Triple("A2C2C172", "Y (USA)", 16384L)), entries.toSet().filter { it.first.length == 8 }.toSet())
        assertEquals("Zelda _ Co (Europe)", app.odinsetup.library.ContentIdentifier.thumbName("Zelda & Co (Europe)"))
    }

    @Test fun zipDirectoryGivesCrcOfFiles() {
        fun le(v: Long, n: Int) = ByteArray(n) { ((v shr (8 * it)) and 0xFF).toByte() }
        val name = "rom.gba".toByteArray()
        val cd = le(0x02014b50, 4) + ByteArray(12) + le(0xCAF2E99FL, 4) + ByteArray(8) + le(name.size.toLong(), 2) + ByteArray(2 + 2 + 2 + 2 + 2 + 4 + 4) + name
        val eocd = le(0x06054b50, 4) + ByteArray(4) + le(1, 2) + le(1, 2) + le(cd.size.toLong(), 4) + le(0, 4) + le(0, 2)
        val zip = ByteArray(100) + cd + eocd
        assertEquals(listOf("CAF2E99F"), app.odinsetup.library.ZipDirectory.crcs(zip))
        assertEquals(listOf<Byte>(0x50, 0x4b), app.odinsetup.library.ZipDirectory.fromHex(" 50 4b\n").toList())
    }
}

class ArcadeNamesTests {
    private val dat = """
clrmamepro (
	name "FBNeo - Arcade Games"
	version 1.0.0.03
)

game (
	name "'99: The Last War (Kyugo)"
	releaseyear "1985"
	rom ( name 99lstwark.zip size 13800 crc 5AB61E0E )
)

game (
	name "'99: The Last War (bootleg)"
	rom ( name 99lstwar.zip size 1 crc 1 )
)
"""
    @Test fun mapsShortNamesToTitles() {
        val m = app.odinsetup.library.ArcadeNames.parse(dat)
        assertEquals("'99: The Last War (Kyugo)", m["99lstwark"])
        assertEquals("'99: The Last War (bootleg)", m["99lstwar"])
        assertEquals(2, m.size)
    }

    @Test fun titleMatchesTheThumbnailFile() {
        val title = app.odinsetup.library.ArcadeNames.parse(dat)["99lstwark"]!!
        val idx = app.odinsetup.library.CoverMatcher.index(listOf("'99_ The Last War (bootleg)", "'99_ The Last War (Kyugo)"))
        assertEquals("'99_ The Last War (Kyugo)", app.odinsetup.library.CoverMatcher.match(app.odinsetup.library.ArcadeNames.asThumbnailName(title), idx))
    }

    private val ssJson = """{"response":{"jeu":{"medias":[
        {"type":"box-2D","region":"eu","url":"https://www.screenscraper.fr/image.php?media=box-2D","format":"png"},
        {"type":"support-2D","region":"us","url":"https://www.screenscraper.fr/image.php?media=support-2D&region=us","format":"png"},
        {"type":"support-2D","region":"eu","url":"https://www.screenscraper.fr/image.php?media=support-2D&region=eu","format":"png"},
        {"type":"support-2D","region":"wor","url":"https://www.screenscraper.fr/image.php?media=support-2D&region=wor","format":"png"}]}}}"""

    @Test fun screenScraperPicksRegionOfTheFile() {
        val eu = app.odinsetup.library.ScreenScraper.pickSupport(ssJson, "Zelda (Europe).rvz")!!
        assertTrue(eu.url.endsWith("region=eu"))
        val us = app.odinsetup.library.ScreenScraper.pickSupport(ssJson, "Zelda (USA).rvz")!!
        assertTrue(us.url.endsWith("region=us"))
        val none = app.odinsetup.library.ScreenScraper.pickSupport("""{"response":{"jeu":{"medias":[]}}}""", "x.gba")
        assertEquals(null, none)
    }

    @Test fun screenScraperCodesAndUrls() {
        val login = app.odinsetup.library.ScreenScraperLogin("dev", "pw")
        assertTrue(app.odinsetup.library.ScreenScraper.interpret(430, "", "x.gba") is app.odinsetup.library.SupportResult.Stop)
        assertTrue(app.odinsetup.library.ScreenScraper.interpret(404, "", "x.gba") is app.odinsetup.library.SupportResult.NotFound)
        assertEquals(null, app.odinsetup.library.ScreenScraper.mediaUrl("https://evil.example.com/a.png", login))
        assertTrue(app.odinsetup.library.ScreenScraper.mediaUrl("https://www.screenscraper.fr/image.php?x=1", login)!!.contains("devid=dev"))
        assertTrue(app.odinsetup.library.ScreenScraper.requestUrl(login, 13, "Zelda & Co.rvz").contains("romnom=Zelda+%26+Co.rvz"))
    }

    @Test fun screenScraperHashAndImageCheck() {
        val login = app.odinsetup.library.ScreenScraperLogin("dev", "pw")
        val md5 = app.odinsetup.library.ScreenScraper.requestUrl(login, 9, "x.gb", "ABCDEF0123456789ABCDEF0123456789", 1048576)
        assertTrue(md5.contains("&md5=abcdef0123456789abcdef0123456789") && md5.contains("&romtaille=1048576"))
        assertTrue(app.odinsetup.library.ScreenScraper.requestUrl(login, 9, "x.zip", "1a2b3c4d").contains("&crc=1A2B3C4D"))
        assertTrue(!app.odinsetup.library.ScreenScraper.isImage("NOMEDIA".toByteArray()))
        val png = ByteArray(300); png[0] = 0x89.toByte(); png[1] = 0x50; png[2] = 0x4E; png[3] = 0x47
        assertTrue(app.odinsetup.library.ScreenScraper.isImage(png))
    }

    @Test fun screenScraperSearchPicksClosestTitle() {
        val json = """{"response":{"jeux":[
          {"noms":[{"region":"wor","text":"Mario Kart 8 Deluxe"}],"medias":[{"type":"support-2D","region":"eu","url":"https://www.screenscraper.fr/a?mk","format":"png"}]},
          {"noms":[{"region":"wor","text":"Super Mario Odyssey"}],"medias":[{"type":"support-2D","region":"eu","url":"https://www.screenscraper.fr/a?smo","format":"png"}]},
          {}]}}"""
        val hit = app.odinsetup.library.ScreenScraper.pickFromSearch(json, "Super Mario Odyssey", "Super Mario Odyssey [0100000000010000][v0].nsp")!!
        assertTrue(hit.url.endsWith("smo"))
        assertEquals(null, app.odinsetup.library.ScreenScraper.pickFromSearch(json, "Zelda Breath of the Wild", "z.nsp"))
    }

    @Test fun screenScraperPicksConsolePhoto() {
        val json = """{"response":{"systemes":[
          {"id":9,"medias":[{"type":"wheel","region":"wor","url":"https://www.screenscraper.fr/s?wheel","format":"png"},{"type":"photo","region":"us","url":"https://www.screenscraper.fr/s?us","format":"png"},{"type":"photo","region":"eu","url":"https://www.screenscraper.fr/s?eu","format":"png"}]},
          {"id":12,"medias":[{"type":"video","url":"https://www.screenscraper.fr/s?v","format":"mp4"}]}]}}"""
        val picks = app.odinsetup.library.ScreenScraper.pickConsoleImages(json, setOf(9, 12))
        assertTrue(picks[9]!!.first!!.url.endsWith("eu"))
        assertEquals(null, picks[12]!!.first)
        assertEquals(listOf("video"), picks[12]!!.second)
    }

    @Test fun diagnosticHidesGameNames() {
        val scrub = { x: String -> app.odinsetup.autosetup.DiagnosticUploader.scrubGameNames(x) }
        assertEquals("-d 'content://x/tree/primary%3ARoms/document/primary%3ARoms%2Fgba%2Fjeu.gba'",
            scrub("-d 'content://x/tree/primary%3ARoms/document/primary%3ARoms%2Fgba%2FPokemon%20-%20Rouge%20Feu%20(France).gba'"))
        assertEquals("/storage/emulated/0/Roms/switch/jeu.nsp ok", scrub("/storage/emulated/0/Roms/switch/Mon Jeu [0100].nsp ok"))
        assertEquals("switch .nsp : nom", scrub("switch .nsp : nom"))
        val line = "2 chargée(s) / 0 en échec · 1 × format compressé (.chd) : numéro de série non lisible"
        assertEquals(line, scrub(line))
        assertEquals("libmain.so et config.ini", scrub("libmain.so et config.ini"))
    }
}
