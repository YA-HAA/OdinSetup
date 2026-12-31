package app.odinsetup.catalog

import app.odinsetup.library.Game
import app.odinsetup.library.ScreenScraper
import app.odinsetup.library.ScreenScraperLogin
import app.odinsetup.library.SupportDownloader
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SupportDownloaderTests {
    private val login = ScreenScraperLogin("dev", "pw")
    private val png = ByteArray(400).also { it[0] = 0x89.toByte(); it[1] = 0x50; it[2] = 0x4E; it[3] = 0x47 }
    private val mp4 = ByteArray(400).also { it[4] = 0x66; it[5] = 0x74; it[6] = 0x79; it[7] = 0x70 }
    private fun game(name: String, system: String) = Game("/storage/emulated/0/Roms/$system/$name", system, "/storage/emulated/0/Roms/$system")
    private fun media(type: String, id: String, region: String = "eu") = """{"type":"$type","region":"$region","url":"https://www.screenscraper.fr/media.php?m=$id","format":"png"}"""
    private fun jeu(id: Int, vararg medias: String) = """{"response":{"jeu":{"id":"$id","medias":[${medias.joinToString(",")}]}}}"""

    @Test fun supportIsFoundByContentThenKept(): Unit = runTest {
        val dir = tempDir("ss1")
        val asked = mutableListOf<String>()
        val http = fakeHttp(asked) { url ->
            when {
                "jeuInfos.php" in url && "md5=" in url -> 200 to jeu(42, media("box-2D", "box"), media("support-2D", "us", "us"), media("support-2D", "eu")).toByteArray()
                "media.php?m=eu" in url -> 200 to png
                else -> 404 to "Erreur".toByteArray()
            }
        }
        val g = game("Pokemon - Version Bleue (France).gb", "gb")
        val dl = SupportDownloader(http, dir)
        val files = mutableListOf<File>()
        val r = dl.run(login, listOf(g), have = { false }, onProgress = { _, _ -> }, onFile = { _, f -> files += f },
            hashOf = { 1048576L to listOf("ABCDEF0123456789ABCDEF0123456789") })
        assertEquals(1, r.downloaded); assertEquals(0, r.notFound); assertNull(r.stopped)
        assertEquals(1, files.size)
        assertTrue(files[0].readBytes().contentEquals(png))
        assertEquals(files[0].absolutePath, dl.saved(listOf(g))[g.path])
        assertEquals(2, asked.size)
        assertTrue(asked[0].contains("md5=abcdef0123456789abcdef0123456789") && asked[0].contains("romtaille=1048576"))
        assertTrue(asked[1].contains("devid=dev"))
        // Déjà sur l'appareil : plus aucune demande.
        val again = dl.run(login, listOf(g), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> })
        assertEquals(0, again.total)
        assertEquals(2, asked.size)
        assertEquals(0, dl.purgeInvalid())
        dir.deleteRecursively()
    }

    @Test fun nameThenOfficialNameThenTitleSearch(): Unit = runTest {
        val dir = tempDir("ss2")
        val asked = mutableListOf<String>()
        val http = fakeHttp(asked) { url ->
            when {
                "jeuRecherche.php" in url -> 200 to """{"response":{"jeux":[{"id":"7","noms":[{"text":"Pico Park"}],"medias":[${media("support-2D", "pico")}]},{"id":"8","noms":[{"text":"Autre jeu"}],"medias":[${media("support-2D", "x")}]}]}}""".toByteArray()
                "media.php?m=pico" in url -> 200 to png
                else -> 404 to "Erreur : Rom/Iso/Dossier non trouvée !".toByteArray()
            }
        }
        val g = game("PICO PARK [0100000000010000][v0].nsp", "switch")
        val dl = SupportDownloader(http, dir)
        val r = dl.run(login, listOf(g), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> }, altName = { "Pico Park (World)" })
        assertEquals(1, r.downloaded)
        assertEquals(4, asked.size)   // nom, nom officiel, titre, image
        assertTrue(asked[0].contains("romnom=PICO+PARK"))
        assertTrue(asked[1].contains("romnom=Pico+Park+%28World%29.nsp"))
        assertTrue(asked[2].contains("recherche=Pico+Park"))
        dir.deleteRecursively()
    }

    @Test fun arcadeTakesTheMarqueeAndMissingGamesAreRemembered(): Unit = runTest {
        val dir = tempDir("ss3")
        val asked = mutableListOf<String>()
        val http = fakeHttp(asked) { url ->
            when {
                "gameid=99" in url -> 200 to jeu(99, media("box-2D", "b")).toByteArray()
                "jeuInfos.php" in url && "romnom=sf2.zip" in url -> 200 to jeu(5, media("ss", "s"), media("marquee", "mq", "wor")).toByteArray()
                "jeuInfos.php" in url && "romnom=sans.zip" in url -> 200 to jeu(99, media("box-2D", "b")).toByteArray()
                "jeuRecherche.php" in url -> 200 to """{"response":{"jeux":[{}]}}""".toByteArray()
                "media.php?m=mq" in url -> 200 to png
                else -> 404 to ByteArray(0)
            }
        }
        val sf2 = game("sf2.zip", "arcade"); val none = game("sans.zip", "arcade")
        val dl = SupportDownloader(http, dir)
        val r = dl.run(login, listOf(sf2, none), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> })
        assertEquals(1, r.downloaded); assertEquals(1, r.notFound); assertEquals(mapOf("arcade" to 1), r.missBySystem)
        assertNotNull(dl.fileFor(sf2)); assertNull(dl.fileFor(none))
        assertTrue(File(dir, "trace.txt").readText().contains("jeu trouvé"))
        // Le jeu sans support n'est pas redemandé ; « réessayer » le redemande en repartant de zéro (son numéro ScreenScraper est oublié, pas celui du jeu trouvé).
        val before = asked.size
        assertEquals(0, dl.run(login, listOf(sf2, none), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> }).total)
        assertEquals(before, asked.size)
        assertTrue(File(dir, "ids.tsv").readText().contains("\t99"))
        dl.forgetMisses()
        assertFalse(File(dir, "ids.tsv").readText().contains("\t99"))
        assertTrue(File(dir, "ids.tsv").readText().contains("\t5"))
        val retry = dl.run(login, listOf(sf2, none), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> })
        assertEquals(1, retry.total)
        assertTrue(asked[before].contains("romnom=sans.zip") && !asked[before].contains("gameid="))
        dir.deleteRecursively()
    }

    @Test fun videosAndSerialNumbers(): Unit = runTest {
        val dir = tempDir("ss4")
        val asked = mutableListOf<String>()
        val http = fakeHttp(asked) { url ->
            when {
                "serialnum=SLUS-00594" in url -> 200 to jeu(3, media("support-2D", "disc", "us"), """{"type":"video-normalized","url":"https://www.screenscraper.fr/media.php?m=vid","format":"mp4"}""").toByteArray()
                "media.php?m=disc" in url -> 200 to png
                "media.php?m=vid" in url -> 200 to mp4
                else -> 404 to ByteArray(0)
            }
        }
        val g = game("mgs.chd", "psx")
        val dl = SupportDownloader(http, dir)
        val videos = mutableListOf<File>()
        val r = dl.run(login, listOf(g), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> }, serialOf = { "SLUS-00594" }, wantVideos = true, onVideo = { _, f -> videos += f })
        assertEquals(1, r.downloaded); assertEquals(1, r.videos)
        assertEquals(1, videos.size)
        assertEquals(3, asked.size)   // numéro de série, image, vidéo
        assertEquals(videos[0].absolutePath, dl.savedVideos(listOf(g))[g.path])
        assertEquals(1, dl.saved(listOf(g)).size)
        assertEquals(0, dl.purgeInvalid())
        val (supports, vids, bytes) = dl.usage()
        assertEquals(1, supports); assertEquals(1, vids); assertTrue(bytes >= 800)
        // « Tout retélécharger » garde les vidéos sauf demande contraire.
        dl.clear(videos = false)
        assertTrue(dl.saved(listOf(g)).isEmpty()); assertEquals(1, dl.savedVideos(listOf(g)).size)
        dl.clear(videos = true)
        assertTrue(dl.savedVideos(listOf(g)).isEmpty())
        dir.deleteRecursively()
    }

    @Test fun knownGameIsAskedOnceAndFilesFollowARename(): Unit = runTest {
        val dir = tempDir("ss6")
        val asked = mutableListOf<String>()
        val video = """{"type":"video-normalized","url":"https://www.screenscraper.fr/media.php?m=vid","format":"mp4"}"""
        val http = fakeHttp(asked) { url ->
            when {
                "gameid=12" in url -> 200 to jeu(12, media("support-2D", "cart"), video).toByteArray()
                "gameid=13" in url -> 200 to jeu(13, media("support-2D", "cart2")).toByteArray()
                "romnom=a.gba" in url -> 200 to jeu(12, media("support-2D", "cart")).toByteArray()
                "romnom=b.gba" in url -> 200 to jeu(13, media("support-2D", "cart2")).toByteArray()
                "media.php?m=cart" in url -> 200 to png
                "media.php?m=vid" in url -> 200 to mp4
                else -> 404 to ByteArray(0)
            }
        }
        val a = game("a.gba", "gba"); val b = game("b.gba", "gba")
        val dl = SupportDownloader(http, dir)
        assertEquals(2, dl.run(login, listOf(a, b), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> }).downloaded)
        // Plus tard on veut aussi les vidéos : le jeu est déjà connu, une seule demande par jeu (son numéro), même quand il n'a pas de vidéo.
        val before = asked.size
        val r = dl.run(login, listOf(a, b), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> }, wantVideos = true)
        assertEquals(1, r.videos); assertEquals(1, r.videosMissing); assertEquals(0, r.downloaded)
        assertEquals(listOf("gameid=12", "media.php?m=vid", "gameid=13"), asked.drop(before).map { u -> listOf("gameid=12", "gameid=13", "media.php?m=vid").first { it in u } })
        // Le jeu est renommé : son image et sa vidéo suivent, rien n'est redemandé.
        val renamed = game("Jeu A (Europe).gba", "gba")
        dl.follow(mapOf(a.path to renamed.path))
        assertNotNull(dl.fileFor(renamed)); assertNull(dl.fileFor(a))
        assertEquals(1, dl.savedVideos(listOf(renamed)).size)
        assertEquals(2, dl.saved(listOf(renamed, b)).size)
        val count = asked.size
        assertEquals(0, dl.run(login, listOf(renamed, b), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> }, wantVideos = true).total)
        assertEquals(count, asked.size)
        dir.deleteRecursively()
    }

    @Test fun discGamesNotedMissingAreRetriedOnceWithTheirSerial(): Unit = runTest {
        val dir = tempDir("ss7")
        val asked = mutableListOf<String>()
        val http = fakeHttp(asked) { url ->
            when {
                "serialnum=SLES-12345" in url -> 200 to jeu(8, media("support-2D", "d")).toByteArray()
                "media.php?m=d" in url -> 200 to png
                "jeuRecherche.php" in url -> 200 to """{"response":{"jeux":[{}]}}""".toByteArray()
                else -> 404 to "Erreur".toByteArray()
            }
        }
        val g = game("mon jeu.chd", "ps2")
        val dl = SupportDownloader(http, dir)
        assertEquals(1, dl.run(login, listOf(g), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> }).notFound)
        // Sans numéro de série, le jeu noté « sans support » n'est pas redemandé…
        assertEquals(0, dl.run(login, listOf(g), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> }).total)
        // … dès que son numéro est connu, il l'est une fois, et trouvé.
        val r = dl.run(login, listOf(g), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> }, serialOf = { "SLES-12345" })
        assertEquals(1, r.downloaded)
        assertNotNull(dl.fileFor(g))
        dir.deleteRecursively()
    }

    @Test fun quotaStopsEverything(): Unit = runTest {
        val dir = tempDir("ss5")
        val asked = mutableListOf<String>()
        val http = fakeHttp(asked) { 430 to "quota".toByteArray() }
        val dl = SupportDownloader(http, dir)
        val r = dl.run(login, listOf(game("a.gb", "gb"), game("b.gb", "gb")), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> })
        assertNotNull(r.stopped); assertEquals(0, r.done); assertEquals(1, asked.size)
        // Rien n'est noté comme « sans support » : on reprendra demain.
        assertFalse(File(dir, "missing.txt").readText().isNotBlank())
        assertTrue(ScreenScraper.isVideo(mp4)); assertFalse(ScreenScraper.isVideo(png))
        dir.deleteRecursively()
    }

    @Test fun gameInfoIsKeptWithTheSupportThenNeverAskedAgain(): Unit = runTest {
        val dir = tempDir("ssinfo")
        val asked = mutableListOf<String>()
        val body = """{"response":{"jeu":{"id":"7","joueurs":{"text":"1-4"},"note":{"text":"17"},"editeur":{"id":"1","text":"Studio Test"},
            "synopsis":[{"langue":"en","text":"A race."},{"langue":"fr","text":"Une course.\nSur deux lignes."}],
            "dates":[{"region":"us","text":"2004-03-01"},{"region":"jp","text":"2003-11-07"}],
            "genres":[{"id":"1","principale":"0","noms":[{"langue":"fr","text":"Action"}]},{"id":"2","principale":"1","noms":[{"langue":"en","text":"Racing"},{"langue":"fr","text":"Course"}]}],
            "medias":[${media("support-2D", "eu")}]}}}"""
        val http = fakeHttp(asked) { url ->
            when { "jeuInfos.php" in url -> 200 to body.toByteArray(); "media.php?m=eu" in url -> 200 to png; else -> 404 to "Erreur".toByteArray() }
        }
        val g = game("Course Test (Europe).iso", "gc")
        val dl = SupportDownloader(http, dir)
        val got = mutableListOf<app.odinsetup.library.GameInfo>()
        val r = dl.run(login, listOf(g), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> }, wantInfos = true, onInfo = { _, i -> got += i })
        assertEquals(1, r.downloaded); assertEquals(1, r.infos); assertEquals(1, got.size)
        val info = dl.infos(listOf(g))[g.path]
        assertNotNull(info)
        assertEquals("2003", info!!.year); assertEquals("Course", info.genre); assertEquals(4, info.maxPlayers); assertEquals(17.0, info.score!!, 0.001)
        assertEquals("Studio Test", info.publisher); assertEquals("Une course.\nSur deux lignes.", info.synopsis)
        // Deuxième passage : tout est là, plus aucune demande.
        asked.clear()
        val r2 = dl.run(login, listOf(g), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> }, wantInfos = true)
        assertEquals(0, r2.total); assertTrue(asked.isEmpty())
        // Les images effacées, la fiche reste.
        dl.clear(videos = true)
        assertEquals("2003", dl.infos(listOf(g))[g.path]?.year)
        // Un jeu renommé garde sa fiche.
        val g2 = game("Course Test 2 (Europe).iso", "gc")
        dl.follow(mapOf(g.path to g2.path))
        assertEquals("Course", dl.infos(listOf(g2))[g2.path]?.genre); assertNull(dl.infos(listOf(g))[g.path])
    }

    @Test fun gameWithEverythingButItsInfoCostsOneRequest(): Unit = runTest {
        val dir = tempDir("ssinfo2")
        val asked = mutableListOf<String>()
        val http = fakeHttp(asked) { url ->
            when {
                "jeuInfos.php" in url -> 200 to """{"response":{"jeu":{"id":"9","note":{"text":"12"},"medias":[${media("support-2D", "eu")}]}}}""".toByteArray()
                "media.php?m=eu" in url -> 200 to png
                else -> 404 to "Erreur".toByteArray()
            }
        }
        val g = game("Jeu Seul (Europe).sfc", "snes")
        val dl = SupportDownloader(http, dir)
        // Premier passage sans les fiches (comme avant cette version) : le support arrive, le numéro du jeu est gardé.
        dl.run(login, listOf(g), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> })
        assertTrue(dl.infos(listOf(g)).isEmpty())
        asked.clear()
        // Avec les fiches : une seule demande, par le numéro connu, et aucune image retéléchargée.
        val r = dl.run(login, listOf(g), have = { false }, onProgress = { _, _ -> }, onFile = { _, _ -> }, wantInfos = true)
        assertEquals(1, r.infos); assertEquals(0, r.downloaded)
        assertEquals(1, asked.size); assertTrue("gameid=9" in asked[0] || "jeuid=9" in asked[0] || "id=9" in asked[0])
        assertEquals("12", dl.infos(listOf(g))[g.path]?.note)
    }
}
