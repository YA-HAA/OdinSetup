package app.odinsetup.catalog

import app.odinsetup.library.DiscFormats
import app.odinsetup.library.DiscIdentifier
import app.odinsetup.library.FileAccess
import app.odinsetup.library.Game
import app.odinsetup.library.RomCheck
import app.odinsetup.library.SerialDb
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DiscTests {
    private fun be32(b: ByteArray, o: Int, v: Long) { b[o] = (v shr 24).toByte(); b[o + 1] = (v shr 16).toByte(); b[o + 2] = (v shr 8).toByte(); b[o + 3] = v.toByte() }
    private fun be64(b: ByteArray, o: Int, v: Long) { be32(b, o, v shr 32); be32(b, o + 4, v and 0xFFFFFFFFL) }
    private fun le32(b: ByteArray, o: Int, v: Long) { b[o] = v.toByte(); b[o + 1] = (v shr 8).toByte(); b[o + 2] = (v shr 16).toByte(); b[o + 3] = (v shr 24).toByte() }
    private fun put(b: ByteArray, o: Int, s: String) { val x = s.toByteArray(Charsets.ISO_8859_1); System.arraycopy(x, 0, b, o, x.size) }
    private fun gcHeader(id: String, disc: Int = 0, version: Int = 0, wii: Boolean = false): ByteArray {
        val h = ByteArray(0x80); put(h, 0, id); h[6] = disc.toByte(); h[7] = version.toByte()
        if (wii) be32(h, 0x18, 0x5D1C9EA3L) else be32(h, 0x1C, 0xC2339F3DL)
        return h
    }

    /** Fiche d'un fichier dans un répertoire ISO 9660. */
    private fun isoRecord(name: String, lba: Int, size: Int): ByteArray {
        val len = (33 + name.length + 1) / 2 * 2
        val r = ByteArray(len); r[0] = len.toByte(); le32(r, 2, lba.toLong()); be32(r, 6, lba.toLong()); le32(r, 10, size.toLong()); be32(r, 14, size.toLong())
        r[32] = name.length.toByte(); put(r, 33, name)
        return r
    }

    /** Petite image ISO 9660 : descripteur au secteur 16, répertoire racine au secteur 20, puis le contenu donné (secteur → texte). */
    private fun iso(files: List<Triple<String, Int, String>>, sectors: Int = 40): ByteArray {
        val b = ByteArray(sectors * 2048)
        val pvd = 16 * 2048; b[pvd] = 1; put(b, pvd + 1, "CD001"); le32(b, pvd + 0x50, sectors.toLong())
        System.arraycopy(isoRecord("\u0000", 20, 2048), 0, b, pvd + 156, 34)
        var p = 20 * 2048
        for (r in listOf(isoRecord("\u0000", 20, 2048), isoRecord("\u0001", 20, 2048)) + files.map { isoRecord(it.first, it.second, it.third.length) }) { System.arraycopy(r, 0, b, p, r.size); p += r.size }
        for ((_, lba, text) in files) put(b, lba * 2048, text)
        // Du contenu peu compressible plus loin, pour qu'un bloc au moins soit rangé tel quel.
        val rnd = java.util.Random(7); val noise = ByteArray(2048); rnd.nextBytes(noise); System.arraycopy(noise, 0, b, 30 * 2048, 2048)
        return b
    }

    /** Compresse une image ISO au format .cso (CISO v1) : un bloc par secteur, table des positions décalées de [align] bits. */
    private fun cso(iso: ByteArray, align: Int): ByteArray {
        val blocks = iso.size / 2048
        val out = java.io.ByteArrayOutputStream()
        val head = ByteArray(24); put(head, 0, "CISO"); le32(head, 4, 24); le32(head, 8, iso.size.toLong()); le32(head, 16, 2048); head[20] = 1; head[21] = align.toByte()
        val index = ByteArray((blocks + 1) * 4)
        val body = java.io.ByteArrayOutputStream()
        val base = 24 + index.size
        fun pad() { while ((base + body.size()) % (1 shl align) != 0) body.write(0) }
        for (i in 0 until blocks) {
            pad()
            val d = java.util.zip.Deflater(9, true); d.setInput(iso, i * 2048, 2048); d.finish()
            val buf = ByteArray(4096); val n = d.deflate(buf); d.end()
            val plain = n >= 2048
            le32(index, i * 4, ((base + body.size()).toLong() shr align) or (if (plain) 0x80000000L else 0L))
            if (plain) body.write(iso, i * 2048, 2048) else body.write(buf, 0, n)
        }
        pad()
        le32(index, blocks * 4, (base + body.size()).toLong() shr align)
        out.write(head); out.write(index); out.write(body.toByteArray())
        return out.toByteArray()
    }

    @Test fun compressedImagesAreReadThroughTheirBlocks() {
        val psp = iso(listOf(Triple("PSP_GAME", 21, ""), Triple("UMD_DATA.BIN", 22, "ULUS-10041|0000000000000001|0001|G")))
        assertEquals(20L to 2048L, DiscFormats.isoRoot(psp, 16 * 2048))
        val entries = DiscFormats.isoEntries(psp.copyOfRange(20 * 2048, 21 * 2048))
        assertEquals(listOf("\u0000", "\u0001", "PSP_GAME", "UMD_DATA.BIN"), entries.map { it.name })
        assertEquals(22L, entries.last().lba)
        for (align in listOf(0, 2)) {
            val c = cso(psp, align)
            val info = DiscFormats.cso(c)!!
            assertEquals(40L, info.blocks); assertEquals(align, info.align)
            // Chaque secteur relu à travers la compression est identique à l'original, qu'il soit compressé ou rangé tel quel.
            var stored = 0
            for (lba in listOf(16, 20, 22, 30)) {
                val (from, n, packed) = DiscFormats.csoBlock(c.copyOfRange(24 + lba * 4, 24 + lba * 4 + 8), align)!!
                val data = c.copyOfRange(from.toInt(), from.toInt() + n)
                val sector = if (packed) DiscFormats.inflateRaw(data, 2048)!! else data.copyOf(2048).also { stored++ }
                assertTrue("secteur $lba", sector.contentEquals(psp.copyOfRange(lba * 2048, (lba + 1) * 2048)))
            }
            assertEquals(1, stored)
        }
        assertNull(DiscFormats.cso(ByteArray(24)))
        assertEquals("SLUS-00594", DiscFormats.sfoSerial("DISC_ID\u0000SLUS00594\u0000"))
        assertEquals("NPUH-10001", DiscFormats.sfoSerial("\u0000NPUH10001\u0000"))
        assertNull(DiscFormats.sfoSerial("PARAMSFO12345"))
        assertTrue(DiscFormats.isPbp(byteArrayOf(0, 0x50, 0x42, 0x50, 0, 0, 1, 0)))
    }

    @Test fun serialsAndSheetsAreParsed() {
        assertEquals("SLUS-00594", DiscFormats.psSerial("BOOT = cdrom:\\SLUS_005.94;1"))
        assertEquals("ULUS-10041", DiscFormats.psSerial("ULUS-10041|0001"))
        assertEquals("SCES-50916", DiscFormats.psSerial("xSCES_509.16;1"))
        assertNull(DiscFormats.psSerial("ABCD_123.45"))
        assertEquals(listOf("Jeu (Track 1).bin", "piste2.bin"), DiscFormats.cueFiles("FILE \"Jeu (Track 1).bin\" BINARY\n  TRACK 01 MODE2/2352\nfile piste2.bin BINARY\n"))
        assertEquals(listOf(1 to "track01.bin", 2 to "track02.raw", 3 to "track 03.bin"), DiscFormats.gdiTracks("3\n1 0 4 2352 track01.bin 0\n2 756 0 2352 track02.raw 0\n3 45000 4 2352 \"track 03.bin\" 0\n"))
        assertEquals(listOf("Jeu (Disc 1).chd", "Jeu (Disc 2).chd"), DiscFormats.m3uFiles("\uFEFF# liste\nJeu (Disc 1).chd\r\n\nJeu (Disc 2).chd\n"))
        assertEquals("/a/b/sub/t.bin", DiscFormats.sibling("/a/b/x.cue", "sub\\t.bin"))
        assertNull(DiscFormats.sibling("/a/b/x.cue", "../t.bin"))
        assertNull(DiscFormats.sibling("/a/b/x.cue", "/etc/passwd"))
    }

    @Test fun headersAreRecognized() {
        val n = DiscFormats.nintendo(gcHeader("GK4JNM", disc = 1, version = 2))!!
        assertEquals("GK4JNM", n.id); assertEquals(2, n.disc); assertEquals(2, n.version); assertTrue(!n.wii)
        assertTrue(DiscFormats.nintendo(gcHeader("RSPE01", wii = true))!!.wii)
        assertNull(DiscFormats.nintendo(ByteArray(0x80) { 7 }))
        val rvz = ByteArray(0xD8); put(rvz, 0, "RVZ"); rvz[3] = 1; be64(rvz, 0x2C, 5_000_000_000L)
        assertEquals(5_000_000_000L, DiscFormats.wiaDeclaredSize(rvz))
        assertNull(DiscFormats.wiaDeclaredSize(ByteArray(0xD8)))
        val wbfs = ByteArray(16); put(wbfs, 0, "WBFS"); wbfs[8] = 9
        assertEquals(512, DiscFormats.wbfsDiscOffset(wbfs))
        val chd = ByteArray(64); put(chd, 0, "MComprHD"); be32(chd, 12, 5); be64(chd, 40, 1500); be64(chd, 48, 124)
        assertEquals(false, DiscFormats.chdTruncated(chd, 2000))
        assertEquals(true, DiscFormats.chdTruncated(chd, 1000))
        assertNull(DiscFormats.chdTruncated(ByteArray(64), 1000))
        val pvd = ByteArray(0x58); pvd[0] = 1; put(pvd, 1, "CD001"); le32(pvd, 0x50, 400)
        assertEquals(400L, DiscFormats.isoBlocks(pvd, 0))
        val saturn = ByteArray(0x80); put(saturn, 16, "SEGA SEGASATURN SEGA ENTERPRISES"); put(saturn, 16 + 0x20, "T-15906H  V1.000"); put(saturn, 16 + 0x38, "CD-2/3  ")
        val s = DiscFormats.sega(saturn)!!
        assertTrue(s.saturn); assertEquals("T-15906H", s.product); assertEquals(2, s.disc)
        val dc = ByteArray(0x80); put(dc, 0, "SEGA SEGAKATANA SEGA ENTERPRISES"); put(dc, 0x20, "1234 GD-ROM1/1  "); put(dc, 0x40, "MK-51000  V1.005")
        val d = DiscFormats.sega(dc)!!
        assertTrue(!d.saturn); assertEquals("MK-51000", d.product); assertNull(d.disc)
    }

    private fun dat(vararg games: Pair<String, String>) = buildString {
        append("clrmamepro (\n\tname \"Liste\"\n\tdescription \"Liste\"\n)\n\n")
        for ((name, serial) in games) {
            append("game (\n\tname \"$name\"\n\tregion \"USA\"\n\tserial \"$serial\"\n")
            append("\trom ( name \"$name.bin\" size 1 crc 00000000 md5 00 sha1 00 serial \"$serial\" )\n)\n")
        }
    }

    @Test fun redumpListsGiveNames() {
        val gc = SerialDb.parse("gc", dat("007 - Agent Under Fire (USA)" to "DL-DOL-GW7E-USA", "007 - Agent Under Fire (USA) (Rev 1)" to "DL-DOL-GW7E-USA", "Baten (Japan) (Disc 1)" to "DL-DOL-GK4J-0-JPN", "Baten (Japan) (Disc 2)" to "DL-DOL-GK4J-1-JPN"))
            .groupBy({ it.first }, { it.second })
        assertEquals("007 - Agent Under Fire (USA)", SerialDb.lookup("gc", gc, "GW7E69", 1, 0))
        assertEquals("007 - Agent Under Fire (USA) (Rev 1)", SerialDb.lookup("gc", gc, "GW7E69", 1, 1))
        assertEquals("Baten (Japan) (Disc 2)", SerialDb.lookup("gc", gc, "GK4JNM", 2, 0))
        assertNull(SerialDb.lookup("gc", gc, "ZZZZ01"))
        assertEquals("RYEE", SerialDb.datKey("wii", "RVL-RYEE-USA-B0"))
        assertEquals("SLES-55345", SerialDb.datKey("ps2", "SLES-55345/ANZ"))
        assertNull(SerialDb.datKey("psx", "LSP-200110"))
        val saturn = SerialDb.parse("saturn", dat("Nights (USA)" to "81020", "Amok (Europe)" to "MK81064-50", "3D Baseball (USA)" to "T-15906H")).groupBy({ it.first }, { it.second })
        assertEquals("Nights (USA)", SerialDb.lookup("saturn", saturn, "MK-81020"))
        assertEquals("Amok (Europe)", SerialDb.lookup("saturn", saturn, "MK-81064"))
        assertEquals("3D Baseball (USA)", SerialDb.lookup("saturn", saturn, "T-15906H"))
        assertNull(SerialDb.lookup("saturn", saturn, "T-99"))
    }

    private fun identifyAll(direct: Boolean): Unit = runBlocking {
        val root = tempDir("disc test")
        val games = ArrayList<Game>()
        fun file(rel: String, bytes: ByteArray): String { val f = File(root, rel); f.parentFile?.mkdirs(); f.writeBytes(bytes); return f.path }
        fun game(path: String, system: String) { games += Game(path, system, path.substringBeforeLast('/')) }
        game(file("gc/mal nomme.iso", gcHeader("GW7E69", version = 1) + ByteArray(2000)), "gc")
        fun rvz(declared: Long): ByteArray { val b = ByteArray(0x200); put(b, 0, "RVZ"); b[3] = 1; be64(b, 0x2C, declared); System.arraycopy(gcHeader("GW7E69"), 0, b, 0x58, 0x80); return b }
        game(file("gc/entier.rvz", rvz(0x200)), "gc")
        game(file("gc/tronque.rvz", rvz(900_000_000)), "gc")
        game(file("gc/vide.iso", ByteArray(0)), "gc")
        game(file("gc/autre chose.iso", ByteArray(4096) { 7 }), "gc")
        run {
            val block = gcHeader("GW7E69") + ByteArray(0x4000 - 0x80)
            val deflater = java.util.zip.Deflater(); deflater.setInput(block); deflater.finish()
            val buf = ByteArray(0x5000); val n = deflater.deflate(buf); deflater.end()
            val b = ByteArray(32 + 3 * 12 + n); le32(b, 0, 0xB10BC001L); le32(b, 24, 0x4000); le32(b, 28, 3)
            System.arraycopy(buf, 0, b, 32 + 3 * 12, n)
            game(file("gc/dolphin.gcz", b), "gc")
        }
        run {
            val b = ByteArray(60 * 2352); val pvd = 16 * 2352 + 24; b[pvd] = 1; put(b, pvd + 1, "CD001"); le32(b, pvd + 0x50, 60)
            put(b, 22 * 2352 + 200, "\u0000\u000dSLUS_005.94;1\u0000")
            file("psx/Jeu/Jeu.bin", b)
            File(root, "psx/Jeu/Jeu.cue").writeText("FILE \"Jeu.bin\" BINARY\n  TRACK 01 MODE2/2352\n")
            game(File(root, "psx/Jeu/Jeu.cue").path, "psx")
            File(root, "psx/Manque").mkdirs()
            File(root, "psx/Manque/Manque.cue").writeText("FILE \"Manque (Track 1).bin\" BINARY\n  TRACK 01 MODE2/2352\n")
            game(File(root, "psx/Manque/Manque.cue").path, "psx")
        }
        fun ps2(blocks: Long, real: Int): ByteArray { val b = ByteArray(real); b[0x8000] = 1; put(b, 0x8001, "CD001"); le32(b, 0x8050, blocks); put(b, 300 * 2048, "\u0000SLUS_202.65;1\u0000"); return b }
        game(file("ps2/entier.iso", ps2(400, 400 * 2048)), "ps2")
        game(file("ps2/tronque.iso", ps2(4000, 700 * 2048)), "ps2")
        run {
            val t3 = ByteArray(4096); put(t3, 16, "SEGA SEGAKATANA SEGA ENTERPRISES"); put(t3, 16 + 0x20, "1234 GD-ROM1/1  "); put(t3, 16 + 0x40, "HDR-0080  V1.001")
            file("dreamcast/Jeu/track01.bin", ByteArray(100)); file("dreamcast/Jeu/track03.bin", t3)
            File(root, "dreamcast/Jeu/Jeu.gdi").writeText("2\n1 0 4 2352 track01.bin 0\n3 45000 4 2352 track03.bin 0\n")
            game(File(root, "dreamcast/Jeu/Jeu.gdi").path, "dreamcast")
        }
        // Images compressées : PSP (.cso, numéro dans UMD_DATA.BIN), PS2 (.cso, numéro dans le nom du programme), .cso tronqué, .pbp.
        val pspCso = cso(iso(listOf(Triple("PSP_GAME", 21, ""), Triple("UMD_DATA.BIN", 22, "ULUS-10041|0000000000000001|0001|G"))), 0)
        game(file("psp/nom quelconque.cso", pspCso), "psp")
        game(file("psp/coupe.cso", pspCso.copyOf(pspCso.size - 60)), "psp")
        game(file("ps2/compresse.cso", cso(iso(listOf(Triple("SYSTEM.CNF;1", 22, "BOOT2 = cdrom0:"), Triple("SLUS_202.65;1", 23, "ELF"))), 2)), "ps2")
        run {
            val b = ByteArray(4096); b[1] = 0x50; b[2] = 0x42; b[3] = 0x50; le32(b, 8, 0x28)
            put(b, 0x28, "\u0000PSF"); put(b, 0x100, "DISC_ID\u0000DISC_VERSION\u0000TITLE\u0000"); put(b, 0x180, "SLUS00594\u0000")
            game(file("psx/converti.pbp", b), "psx")
            val psn = b.copyOf(); put(psn, 0x180, "NPUJ00123\u0000")
            game(file("psx/achete.pbp", psn), "psx")
        }
        val requests = mutableListOf<String>()
        val http = fakeHttp(requests) { url ->
            val text = when {
                "GameCube" in url -> dat("007 - Agent Under Fire (USA)" to "DL-DOL-GW7E-USA", "007 - Agent Under Fire (USA) (Rev 1)" to "DL-DOL-GW7E-USA")
                "PlayStation%20Portable" in url -> dat("Grand Theft Auto - Liberty City Stories (USA)" to "ULUS-10041")
                "PlayStation%202" in url -> dat("007 - Agent Under Fire (USA)" to "SLUS-20265")
                "PlayStation" in url -> dat("Metal Gear Solid (USA) (Disc 1)" to "SLUS-00594")
                "Dreamcast" in url -> dat("18 Wheeler (Japan)" to "HDR-0080")
                else -> ""
            }
            (if (text.isEmpty()) 404 else 200) to text.toByteArray()
        }
        val cache = tempDir("disc-cache")
        val shell = LocalShell()
        val id = DiscIdentifier(FileAccess(if (direct) NoShell else shell, allowDirect = direct), http, cache)
        val r = id.identify(games)
        fun p(rel: String) = File(root, rel).path
        assertEquals("GW7E69", r.serials[p("gc/mal nomme.iso")])
        assertEquals("007 - Agent Under Fire (USA) (Rev 1)", r.names[p("gc/mal nomme.iso")])
        assertEquals(RomCheck.Ok, r.checks[p("gc/mal nomme.iso")])
        assertEquals("007 - Agent Under Fire (USA)", r.names[p("gc/entier.rvz")])
        assertTrue(r.checks[p("gc/tronque.rvz")] is RomCheck.Broken)
        assertEquals(RomCheck.Broken("fichier vide"), r.checks[p("gc/vide.iso")])
        assertTrue(r.checks[p("gc/autre chose.iso")] is RomCheck.Unknown)
        assertEquals("GW7E69", r.serials[p("gc/dolphin.gcz")])
        assertEquals("SLUS-00594", r.serials[p("psx/Jeu/Jeu.cue")])
        assertEquals("Metal Gear Solid (USA) (Disc 1)", r.names[p("psx/Jeu/Jeu.cue")])
        assertTrue((r.checks[p("psx/Manque/Manque.cue")] as RomCheck.Broken).reason.contains("Manque (Track 1).bin"))
        assertEquals("SLUS-20265", r.serials[p("ps2/entier.iso")])
        assertEquals(RomCheck.Ok, r.checks[p("ps2/entier.iso")])
        assertTrue(r.checks[p("ps2/tronque.iso")] is RomCheck.Broken)
        assertEquals("HDR-0080", r.serials[p("dreamcast/Jeu/Jeu.gdi")])
        assertEquals("18 Wheeler (Japan)", r.names[p("dreamcast/Jeu/Jeu.gdi")])
        assertEquals("ULUS-10041", r.serials[p("psp/nom quelconque.cso")])
        assertEquals("Grand Theft Auto - Liberty City Stories (USA)", r.names[p("psp/nom quelconque.cso")])
        assertEquals(RomCheck.Ok, r.checks[p("psp/nom quelconque.cso")])
        assertEquals("ULUS-10041", r.serials[p("psp/coupe.cso")])
        assertTrue(r.checks[p("psp/coupe.cso")] is RomCheck.Broken)
        assertEquals("SLUS-20265", r.serials[p("ps2/compresse.cso")])
        assertEquals("007 - Agent Under Fire (USA)", r.names[p("ps2/compresse.cso")])
        assertEquals("Metal Gear Solid (USA) (Disc 1)", r.names[p("psx/converti.pbp")])
        // Jeu acheté en ligne : son numéro n'est pas dans la liste des disques, ce n'est pas pour autant un fichier suspect.
        assertEquals("NPUJ-00123", r.serials[p("psx/achete.pbp")])
        assertNull(r.checks[p("psx/achete.pbp")])
        // Second passage : tout vient de ce qui a été gardé, sans relire les fichiers ni retélécharger les listes.
        val asked = requests.size
        val again = DiscIdentifier(FileAccess(if (direct) NoShell else shell, allowDirect = direct), http, cache)
        val r2 = again.identify(games)
        assertEquals(r.names, r2.names); assertEquals(r.checks, r2.checks); assertEquals(r.serials, r2.serials)
        assertEquals(asked, requests.size)
        assertTrue(again.summary.contains("${games.size} repris du cache"))
        root.deleteRecursively(); cache.deleteRecursively()
    }

    @Test fun discsAreIdentifiedByDirectReads() = identifyAll(direct = true)
    @Test fun discsAreIdentifiedThroughTheShell() = identifyAll(direct = false)
}
