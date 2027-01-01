package app.odinsetup.catalog

import app.odinsetup.library.GameLauncher
import app.odinsetup.autosetup.AspectChoice
import app.odinsetup.autosetup.ConfigInjector
import app.odinsetup.autosetup.ConfigProfiles
import app.odinsetup.autosetup.ConfirmButton
import app.odinsetup.autosetup.IniEditor
import app.odinsetup.autosetup.MenuTheme
import app.odinsetup.autosetup.ProfileBuilder
import app.odinsetup.autosetup.RetroArchCoreInstaller
import app.odinsetup.autosetup.SetupChoices
import app.odinsetup.autosetup.ShaderChoice
import app.odinsetup.autosetup.TurnipFetcher
import app.odinsetup.autosetup.UpscaleLevel
import app.odinsetup.booster.DebloatCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnginesTests {
    private fun edits(c: SetupChoices, name: String) = ProfileBuilder.build(c).first { it.name.startsWith(name) }.edits

    @Test fun lowUpscaleOverridesValues() {
        val e = edits(SetupChoices(upscale = UpscaleLevel.LOW), "NetherSX2")
        assertEquals("2", e.first { it.key == "upscale_multiplier" }.value)
        val hi = edits(SetupChoices(upscale = UpscaleLevel.HIGH), "NetherSX2")
        assertEquals("3", hi.first { it.key == "upscale_multiplier" }.value)
        // Profil « Max » : un cran au-dessus, et seulement sur les réglages de résolution.
        val max = edits(SetupChoices(upscale = UpscaleLevel.MAX), "NetherSX2")
        assertEquals("4", max.first { it.key == "upscale_multiplier" }.value)
        assertEquals(hi.filter { it.key != "upscale_multiplier" }, max.filter { it.key != "upscale_multiplier" })
        assertEquals("4", edits(SetupChoices(upscale = UpscaleLevel.MAX), "Dolphin").first { it.key == "InternalResolution" }.value)
    }

    @Test fun retroArchChoicesAreApplied() {
        val e = edits(SetupChoices(AspectChoice.STRETCH_16_9, ConfirmButton.EAST, ShaderChoice.CRT_GEOM, touchOverlays = true, menuTheme = MenuTheme.XMB), "RetroArch")
        assertEquals("\"xmb\"", e.single { it.key == "menu_driver" }.value)
        assertEquals("\"true\"", e.single { it.key == "input_overlay_enable" }.value)
        assertEquals("\"1\"", e.single { it.key == "aspect_ratio_index" }.value)
        assertTrue(e.single { it.key == "video_shader" }.value.endsWith("crt/crt-geom.slangp\""))
    }

    @Test fun pathsFollowChosenFolders() {
        val p = ProfileBuilder.build(SetupChoices(), romsRoot = "/storage/emulated/0/Roms", biosRoot = "/storage/ABCD-1234/BIOS", folderNames = mapOf("dreamcast" to "Dreamcast"))
        val fly = p.first { it.name.startsWith("Flycast") }.edits
        assertEquals("/storage/emulated/0/Roms/Dreamcast", fly.first { it.key == "Dreamcast.ContentPath" }.value)
        assertTrue(p.first { it.name == "Dolphin : général" }.edits.none { it.key.startsWith("ISOPath") })
        val ra = p.first { it.name == "RetroArch" }.edits
        assertEquals("\"/storage/ABCD-1234/BIOS\"", ra.first { it.key == "system_directory" }.value)
        assertEquals("\"/storage/emulated/0/Roms\"", ra.first { it.key == "rgui_browser_directory" }.value)
    }

    @Test fun userFolderNamesAreRecognised() {
        assertEquals("gb", app.odinsetup.autosetup.RomOrganizer.folderKey("Gb"))
        assertEquals("nds", app.odinsetup.autosetup.RomOrganizer.folderKey("Nds"))
        assertEquals("n3ds", app.odinsetup.autosetup.RomOrganizer.folderKey("3ds"))
        assertEquals("n64", app.odinsetup.autosetup.RomOrganizer.folderKey("N64"))
        assertEquals("gbc", app.odinsetup.autosetup.RomOrganizer.folderKey("Gbc"))
    }

    @Test fun n64UpscaleWritesCoreOptions() {
        val t = ProfileBuilder.build(SetupChoices(retroUpscale = app.odinsetup.autosetup.RetroUpscale.FHD)).first { it.name.contains("N64") }
        assertEquals("\"1440x1080\"", t.edits.first { it.key == "mupen64plus-43screensize" }.value)
        assertTrue(t.createAt!!.endsWith("Mupen64Plus-Next/Mupen64Plus-Next.opt"))
    }

    @Test fun progressWeightsAddUp() {
        assertEquals(1f, app.odinsetup.autosetup.FullAutoSetupManager.WEIGHTS.sum(), 0.001f)
        assertEquals(1f, app.odinsetup.autosetup.FullAutoSetupManager.overall(6, 1f), 0.001f)
        assertEquals(0.03f, app.odinsetup.autosetup.FullAutoSetupManager.overall(2, 0f), 0.001f)
    }

    @Test fun edenEditsCarryDefaultPairs() {
        val eden = ConfigProfiles.odin2Portal.first { it.name.startsWith("Eden") }
        assertTrue(eden.edits.filter { it.section == "Renderer" }.all { it.qtDefaultPair })
    }

    @Test fun qtDefaultPairIsWritten() {
        val lines = IniEditor.parse("[Renderer]\nbackend\\default=true\nbackend=0")
        IniEditor.set(lines, "Renderer", "backend", "1", "=")
        IniEditor.set(lines, "Renderer", "backend\\default", "false", "=")
        assertEquals(listOf("[Renderer]", "backend\\default=false", "backend=1"), lines)
    }

    @Test fun zipSlipNamesAreRejected() {
        assertNull(RetroArchCoreInstaller.safeEntryName("../evil.so"))
        assertNull(RetroArchCoreInstaller.safeEntryName("/abs/evil.so"))
        assertNull(RetroArchCoreInstaller.safeEntryName("a/../../b"))
        assertEquals("snes9x_libretro_android.so", RetroArchCoreInstaller.safeEntryName("snes9x_libretro_android.so"))
    }

    @Test fun coreUrlsUseTheLibretroBuildbot() {
        assertEquals(
            "https://buildbot.libretro.com/nightly/android/latest/arm64-v8a/mgba_libretro_android.so.zip",
            RetroArchCoreInstaller.coreUrl("mgba"),
        )
        assertEquals(11, RetroArchCoreInstaller.cores.size)
        assertTrue(GameLauncher.cores.values.all { it in RetroArchCoreInstaller.cores })
        assertTrue("picodrive" in RetroArchCoreInstaller.cores)
    }

    @Test fun turnipReleasesParsing() {
        val json = """[{"tag_name":"v1","draft":false,"assets":[
            {"name":"turnip_a740.zip","browser_download_url":"https://x/a.zip","size":100},
            {"name":"notes.txt","browser_download_url":"https://x/n.txt","size":1}]},
            {"tag_name":"v0","draft":true,"assets":[{"name":"d.zip","browser_download_url":"https://x/d.zip","size":1}]}]"""
        val c = TurnipFetcher.parseReleases(json, Regex("740"))
        assertEquals(1, c.size)
        assertEquals("turnip_a740.zip", c[0].name)
        assertTrue(TurnipFetcher.parseReleases("{}", Regex(".*")).isEmpty())
    }

    @Test fun driversAreRankedByGpu() {
        val c = listOf("Qualcomm_840_adpkg.zip", "turnip_a8xx.zip", "Turnip_v26.0.0_R8.zip", "Turnip_v26.0.0_R8_Gmem.zip")
            .map { TurnipFetcher.Candidate(it, "https://x/$it", 1, "r") }
        assertEquals(listOf("Turnip_v26.0.0_R8.zip", "Turnip_v26.0.0_R8_Gmem.zip", "Qualcomm_840_adpkg.zip"), TurnipFetcher.rank(c, 740).map { it.name })
        assertEquals("turnip_a8xx.zip", TurnipFetcher.rank(c, 840).first().name)
        assertEquals(c, TurnipFetcher.rank(c, null))
    }

    @Test fun widescreenSetsRealSixteenNine() {
        val p = ProfileBuilder.build(SetupChoices(widescreen3d = true))
        assertEquals("true", p.first { it.name.startsWith("DuckStation") }.edits.first { it.key == "WidescreenHack" }.value)
        assertEquals("16:9", p.first { it.name.startsWith("NetherSX2") }.edits.first { it.key == "AspectRatio" }.value)
        val off = ProfileBuilder.build(SetupChoices(widescreen3d = false))
        assertEquals("false", off.first { it.name.startsWith("NetherSX2") }.edits.first { it.key == "EnableWideScreenPatches" }.value)
    }

    @Test fun turnipContentsParsing() {
        val json = """[{"name":"a.zip","type":"file","download_url":"https://raw/a.zip","size":5},{"name":"dir","type":"dir","download_url":null}]"""
        assertEquals(1, TurnipFetcher.parseContents(json, Regex(".*")).size)
    }

    @Test fun debloatNeverTouchesVendorPackages() {
        assertTrue(DebloatCatalog.isProtected("com.ayn.launcher"))
        assertTrue(DebloatCatalog.isProtected("com.qualcomm.qti.x"))
        assertFalse(DebloatCatalog.items.any { DebloatCatalog.isProtected(it.pkg) })
        assertNotNull(DebloatCatalog.items.firstOrNull())
    }

    @Test fun fullestFolderWinsForSameConsole() {
        val m = app.odinsetup.autosetup.RomOrganizer.pickFolders(listOf("0|/r/gc/", "1|/r/gamecube/", "3|/r/Gb/"))
        assertEquals("gamecube", m["gc"]); assertEquals("Gb", m["gb"])
    }

    @Test fun newConsolesAreRecognizedWithoutStealingTheOldOnes() {
        val pick = app.odinsetup.autosetup.RomOrganizer::pickFolders
        val m = pick(listOf(
            "2|/r/xbox360/", "2|/r/xbox/", "2|/r/ps3/", "2|/r/sega32x/", "2|/r/segacd/",
            "2|/r/psx/", "2|/r/ps2/", "2|/r/megadrive/", "2|/r/saturn/",
        ))
        assertEquals("xbox360", m["xbox360"]); assertEquals("xbox", m["xbox"]); assertEquals("ps3", m["ps3"])
        assertEquals("sega32x", m["sega32x"]); assertEquals("segacd", m["segacd"])
        // Les consoles d'avant gardent leur dossier.
        assertEquals("psx", m["psx"]); assertEquals("ps2", m["ps2"]); assertEquals("megadrive", m["megadrive"]); assertEquals("saturn", m["saturn"])
        // Noms écrits autrement : avec espace, tiret, ou le nom long.
        assertEquals("Xbox 360", pick(listOf("1|/r/Xbox 360/"))["xbox360"])
        assertEquals("Mega-CD", pick(listOf("1|/r/Mega-CD/"))["segacd"])
        assertEquals("Megadrive 32X", pick(listOf("1|/r/Megadrive 32X/"))["sega32x"])
        assertEquals("PlayStation 3", pick(listOf("1|/r/PlayStation 3/"))["ps3"])
        assertEquals("PlayStation", pick(listOf("1|/r/PlayStation/"))["psx"])
        // Toutes ont un nom, des extensions et une forme de support ; le 32X et le Mega-CD se lancent par RetroArch.
        val keys = app.odinsetup.autosetup.RomSystems.all.map { it.key }
        for (k in listOf("sega32x", "segacd", "ps3", "xbox", "xbox360")) {
            assertTrue(k in keys); assertTrue(app.odinsetup.library.LibrarySystems.extensions.containsKey(k))
        }
        assertEquals("picodrive", app.odinsetup.library.GameLauncher.cores["sega32x"])
        assertEquals("genesis_plus_gx", app.odinsetup.library.GameLauncher.cores["segacd"])
        assertEquals("cart", app.odinsetup.library.LibrarySystems.media("sega32x")); assertEquals("disc", app.odinsetup.library.LibrarySystems.media("xbox360"))
        // PS3, Xbox, Xbox 360 : on ouvre le premier émulateur installé, rien si aucun ne l'est.
        assertEquals("net.rpcsx", app.odinsetup.library.GameLauncher.openOnlyFor("ps3") { it == "net.rpcsx" })
        assertEquals(null, app.odinsetup.library.GameLauncher.openOnlyFor("xbox") { false })
        assertEquals("info.cemu.cemu", app.odinsetup.library.GameLauncher.openOnlyFor("wiiu") { true })
    }

    @Test fun userChosenGameFolderIsKept() {
        val t = ConfigProfiles.odin2Portal.first { it.name.startsWith("Flycast") }
        assertTrue(app.odinsetup.autosetup.ConfigDiscovery.userChosePaths("[config]\nDreamcast.ContentPath = /a;content://x/tree/primary%3ARoms", t))
        assertTrue(!app.odinsetup.autosetup.ConfigDiscovery.userChosePaths("[config]\nDreamcast.ContentPath = /storage/emulated/0/Roms/dreamcast", t))
    }

    @Test fun aRepoAddedByTheUserBecomesAnInstallableApp() {
        val ref = Repos.parse("https://github.com/Alice/Mon-Appli")!!
        val id = CatalogExtras.customId(ref)
        val pack = """{"apps":[{"id":"org.exemple.emu","name":"Emu","url":"https://github.com/exemple/emu"}]}"""
        try {
            CatalogExtras.addCustom(ref)
            val entry = CatalogRepository.parse(pack).first { it.id == id }
            assertEquals(ConsoleGroup.PERSO, entry.group)
            assertEquals("https://github.com/Alice/Mon-Appli", entry.app.url)
            assertTrue(entry.installable)
            // Pas encore de paquet connu : il sera appris à l'installation, ou choisi à la main.
            assertTrue(CatalogExtras.isLearnable(id))
            assertEquals(listOf(id), entry.packageCandidates)
            CatalogExtras.link(id, "com.alice.monappli")
            assertEquals(listOf("com.alice.monappli"), CatalogRepository.parse(pack).first { it.id == id }.packageCandidates)
            // Un dépôt déjà au catalogue n'est pas ajouté une seconde fois.
            CatalogExtras.addCustom(Repos.parse("exemple/emu")!!)
            assertEquals(1, CatalogRepository.parse(pack).count { it.app.url.lowercase() == "https://github.com/exemple/emu" })
        } finally {
            CatalogExtras.removeCustom(ref); CatalogExtras.removeCustom(Repos.parse("exemple/emu")!!)
        }
        assertTrue(CatalogRepository.parse(pack).none { it.id == id })
        assertEquals(null, CatalogExtras.learned[id])
    }
}
