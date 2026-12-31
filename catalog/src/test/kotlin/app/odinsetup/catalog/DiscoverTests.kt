package app.odinsetup.catalog

import app.odinsetup.library.RomPatch
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DiscoverTests {
    private fun refused(block: () -> Unit) {
        try { block(); fail("aurait dû être refusé") } catch (e: RomPatch.PatchException) { /* attendu */ }
    }

    // ---- Patchs ----
    private fun num(out: ByteArrayOutputStream, value: Long) {
        var d = value
        while (true) {
            val x = (d and 0x7F).toInt(); d = d shr 7
            if (d == 0L) { out.write(0x80 or x); break }
            out.write(x); d--
        }
    }
    private fun le(out: ByteArrayOutputStream, v: Long) { repeat(4) { out.write(((v shr (8 * it)) and 0xFF).toInt()) } }
    private fun seal(out: ByteArrayOutputStream, source: ByteArray, target: ByteArray): ByteArray {
        le(out, RomPatch.crc32(source)); le(out, RomPatch.crc32(target)); le(out, RomPatch.crc32(out.toByteArray()))
        return out.toByteArray()
    }

    private fun bpsPatch(source: ByteArray, target: ByteArray): ByteArray {
        val o = ByteArrayOutputStream(); o.write("BPS1".toByteArray())
        num(o, source.size.toLong()); num(o, target.size.toLong()); num(o, 0)
        num(o, ((4L - 1) shl 2) or 0)                       // 4 octets repris tels quels du jeu d'origine
        num(o, ((2L - 1) shl 2) or 1); o.write("xy".toByteArray()) // 2 octets nouveaux
        num(o, ((2L - 1) shl 2) or 2); num(o, 4L shl 1)        // 2 octets copiés depuis la position 4 du jeu d'origine
        num(o, ((4L - 1) shl 2) or 3); num(o, 6L shl 1)        // 4 octets recopiés depuis le résultat lui-même (motif répété)
        return seal(o, source, target)
    }

    @Test fun bpsAppliesEveryActionAndChecksTheGame() {
        val source = "ABCDEFGH".toByteArray(); val target = "ABCDxyEFEFEF".toByteArray()
        val patch = bpsPatch(source, target)
        val info = RomPatch.info(patch)
        assertEquals(RomPatch.Format.BPS, info?.format); assertEquals(8L, info?.sourceSize ?: -1L); assertEquals(RomPatch.crc32(source), info?.sourceCrc ?: -1L)
        assertArrayEquals(target, RomPatch.apply(source, patch))
        // Une autre version du jeu : refusé, rien n'est produit.
        refused { RomPatch.apply("ABCDEFGX".toByteArray(), patch) }
        // Patch abîmé : refusé aussi.
        refused { RomPatch.apply(source, patch.copyOf().also { it[10] = (it[10] + 1).toByte() }) }
    }

    @Test fun upsAppliesAndChecksTheGame() {
        val source = "HELLO WORLD".toByteArray(); val target = "HELLO THERE!".toByteArray()
        val o = ByteArrayOutputStream(); o.write("UPS1".toByteArray()); num(o, source.size.toLong()); num(o, target.size.toLong())
        var i = 0; var last = 0; val n = maxOf(source.size, target.size)
        fun at(a: ByteArray, k: Int) = if (k < a.size) a[k].toInt() and 0xFF else 0
        while (i < n) {
            if (at(source, i) == at(target, i)) { i++; continue }
            num(o, (i - last).toLong())
            while (i < n && at(source, i) != at(target, i)) { o.write(at(source, i) xor at(target, i)); i++ }
            o.write(0); i++; last = i
        }
        val patch = seal(o, source, target)
        assertEquals(RomPatch.Format.UPS, RomPatch.info(patch)?.format)
        assertArrayEquals(target, RomPatch.apply(source, patch))
        refused { RomPatch.apply("HELLO WORLE".toByteArray(), patch) }
    }

    @Test fun ipsWritesRunsGrowsAndTruncates() {
        val source = ByteArray(16)
        val o = ByteArrayOutputStream(); o.write("PATCH".toByteArray())
        o.write(byteArrayOf(0, 0, 2, 0, 3)); o.write("abc".toByteArray())          // 3 octets à la position 2
        o.write(byteArrayOf(0, 0, 10, 0, 0, 0, 4, 'z'.code.toByte()))             // 4 fois « z » à la position 10
        o.write(byteArrayOf(0, 0, 18, 0, 2)); o.write("!!".toByteArray())          // au-delà de la fin : le jeu grandit
        o.write("EOF".toByteArray())
        val out = RomPatch.apply(source, o.toByteArray())
        assertEquals(20, out.size)
        assertEquals("abc", String(out, 2, 3)); assertEquals("zzzz", String(out, 10, 4)); assertEquals("!!", String(out, 18, 2)); assertEquals(0, out[0].toInt())
        assertArrayEquals(ByteArray(16), source) // l'original n'a pas bougé
        // Trois octets après la fin : taille finale imposée.
        val cut = RomPatch.apply(source, o.toByteArray() + byteArrayOf(0, 0, 8))
        assertEquals(8, cut.size)
        assertEquals(RomPatch.Format.IPS, RomPatch.info(o.toByteArray())?.format)
        assertNull(RomPatch.info("pas un patch".toByteArray()))
        refused { RomPatch.apply(source, "PATCH".toByteArray() + byteArrayOf(0, 0, 2, 0, 9, 1)) }
    }

    // ---- Homebrew Hub ----
    private val manifest = """{"developer":"Sanqui","files":[{"default":true,"filename":"2048.gb","playable":true}],"license":"Zlib","platform":"GB",
        "repository":"https://github.com/Sanqui/2048-gb","screenshots":["1.png","2.png"],"slug":"2048gb","tags":["Open Source","Puzzle"],"title":"2048gb","typetag":"game"}"""

    @Test fun homebrewEntryIsReadBareOrWrapped() {
        val json = kotlinx.serialization.json.Json
        val h = HomebrewHub.parseEntry(json.parseToJsonElement(manifest))
        assertNotNull(h)
        h!!
        assertEquals("2048gb", h.slug); assertEquals("Sanqui", h.developer); assertEquals("gb", h.system); assertEquals("Zlib", h.license); assertEquals("2048.gb", h.file)
        assertEquals("https://hh3.gbdev.io/static/database-gb/entries/2048gb/2048.gb", h.fileUrl)
        assertEquals("https://hh3.gbdev.io/static/database-gb/entries/2048gb/1.png", h.screenshotUrl)
        assertEquals("2048gb (Homebrew).gb", HomebrewHub.fileName(h))
        val wrapped = HomebrewHub.parseEntry(json.parseToJsonElement("""{"basepath":"database-gb","data":$manifest}"""))
        assertEquals(h, wrapped)
        val page = HomebrewHub.parsePage("""{"results":37,"page_total":4,"page_current":2,"page_elements":10,"entries":[$manifest,{"data":$manifest}]}""")
        assertEquals(2, page.entries.size); assertEquals(37, page.total); assertEquals(2, page.page); assertEquals(4, page.pages)
    }

    @Test fun homebrewRefusesHacksOfCommercialGamesAndOddFiles() {
        val json = kotlinx.serialization.json.Json
        fun entry(extra: String) = HomebrewHub.parseEntry(json.parseToJsonElement("""{"slug":"x","title":"X : le / jeu ?","platform":"GBA",$extra}"""))
        assertNull(entry(""""typetag":"hackrom","files":[{"filename":"x.gba","playable":true}]"""))
        assertNull(entry(""""typetag":"game","files":[{"filename":"../x.gba","playable":true}]"""))
        assertNull(entry(""""typetag":"game","files":[{"filename":"x.zip","playable":false}]"""))
        val ok = entry(""""typetag":"game","developer":[{"name":"Ana"},{"name":"Bo"}],"files":[{"filename":"notes.txt"},{"filename":"x.gba","playable":true}]""")
        assertNotNull(ok)
        ok!!
        assertEquals("Ana, Bo", ok.developer); assertEquals("x.gba", ok.file); assertEquals("gba", ok.system)
        assertEquals("X le jeu (Homebrew).gba", HomebrewHub.fileName(ok))
        assertNull(HomebrewHub.parseEntry(json.parseToJsonElement("""{"slug":"y","platform":"SNES","files":[{"filename":"y.sfc"}]}""")))
        // Fichier rangé dans un sous-dossier, dossier donné par le site, licence sous « gameLicense », console NES.
        val sub = HomebrewHub.parseEntry(json.parseToJsonElement("""{"slug":"a_b","platform":"NES","basepath":"database-nes","gameLicense":"MIT","screenshots":["../x.png","files/shot 1.png"],"files":[{"filename":"files/mon jeu.nes","default":true}]}"""))!!
        assertEquals("nes", sub.system); assertEquals("MIT", sub.license)
        assertEquals("https://hh3.gbdev.io/static/database-nes/entries/a_b/files/mon%20jeu.nes", sub.fileUrl)
        assertEquals("https://hh3.gbdev.io/static/database-nes/entries/a_b/files/shot%201.png", sub.screenshotUrl)
        assertEquals("a_b (Homebrew).nes", HomebrewHub.fileName(sub))
        // Sans dossier annoncé : celui de la console.
        assertTrue("/static/database-gba/entries/x/x.gba" in ok.fileUrl)
        assertNull(ok.screenshotUrl)
        val url = HomebrewHub.searchUrl("GBC", "hackrom", "super jeu", 3)
        assertTrue("type=game" in url && "platform=GBC" in url && "page=3" in url && "title=super%20jeu" in url && "hackrom" !in url)
    }

    // ---- Dépôts à suivre ----
    @Test fun reposAreReadFromShortNamesAndAddresses() {
        assertEquals(RepoRef("github.com", "kalasyan", "recompa"), Repos.parse("kalasyan/recompa"))
        assertEquals(RepoRef("github.com", "Droid-Deck", "DroidDeck"), Repos.parse(" https://github.com/Droid-Deck/DroidDeck/releases/tag/v1 "))
        assertEquals(RepoRef("codeberg.org", "BBoi34", "Obtainium-Recomp-Decomp"), Repos.parse("codeberg.org/BBoi34/Obtainium-Recomp-Decomp.git"))
        assertNull(Repos.parse("recompa")); assertNull(Repos.parse("https://gitlab.com/a/b")); assertNull(Repos.parse("a b/c")); assertNull(Repos.parse("a/..;rm"))
        assertEquals("https://api.github.com/repos/kalasyan/recompa/releases/latest", Repos.parse("kalasyan/recompa")!!.latestUrl)
        assertEquals("https://codeberg.org/api/v1/repos/BBoi34/x/releases/latest", Repos.parse("codeberg.org/BBoi34/x")!!.latestUrl)
        assertEquals("v2.0.1", Repos.latestTag("""{"tag_name":"v2.0.1","name":"Version 2"}""")); assertNull(Repos.latestTag("""{"message":"Not Found"}"""))
        assertEquals(Repos.curated.size, Repos.curated.map { it.ref.key }.toSet().size)
    }
}
