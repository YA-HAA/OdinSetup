package app.odinsetup.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val ARM = listOf("arm64-v8a")

class CatalogParseTest {
    private val json = javaClass.classLoader!!.getResource("emulation-pack.json")!!.readText()

    @Test fun parsesWholeRealPack() {
        val entries = CatalogRepository.parse(json)
        assertTrue(entries.size >= 80)
        // additionalSettings est un JSON dans le JSON : il doit être décodé
        val azahar = entries.first { it.id == "org.azahar_emu.azahar" }
        assertEquals("vanilla", azahar.settings.apkFilterRegEx)
    }

    @Test fun everyRegexOfThePackCompiles() {
        for (e in CatalogRepository.parse(json)) {
            val s = e.settings
            listOf(s.apkFilterRegEx, s.customLinkFilterRegex, s.versionExtractionRegEx, s.filterReleaseTitlesByRegEx)
                .filter { it.isNotBlank() }.forEach { Regex(it) }
        }
    }

    @Test fun trackOnlyEntriesAreNotInstallable() {
        val entries = CatalogRepository.parse(json)
        assertTrue(entries.filter { "Track Only" in it.app.categories }.none { it.installable })
    }

    @Test fun presetAndMapIdsExistInPack() {
        val ids = CatalogRepository.parse(json).map { it.id }.toSet()
        assertTrue(ConsoleMap.odinPortalPreset.all { it in ids })
        // DuckStation a quitté le pack (plus distribué hors du Play Store) ; son classement reste utile à qui l'a déjà installé.
        assertEquals(setOf("com.github.stenzek.duckstation"), ConsoleMap.byPackage.keys - ids)
    }

    @Test fun retroArchHasPackageAliases() {
        val ra = CatalogRepository.parse(json).first { it.id == "487343354" }
        assertTrue("com.retroarch.aarch64" in ra.packageCandidates)
    }
}

class ApkSelectorTest {
    private fun a(n: String) = Asset(n, "https://x/$n")

    @Test fun prefersArm64OverX86AndArmv7() {
        val r = ApkSelector.select(
            listOf(a("app-x86_64.apk"), a("app-armeabi-v7a.apk"), a("app-arm64-v8a.apk")),
            SourceSettings(), 0, ARM,
        )
        assertEquals("app-arm64-v8a.apk", r?.name)
    }

    @Test fun usesUniversalWhenNoArchMatches() {
        val r = ApkSelector.select(listOf(a("app-x86.apk"), a("app-universal.apk")), SourceSettings(), 0, ARM)
        assertEquals("app-universal.apk", r?.name)
    }

    @Test fun appliesApkFilterRegexAndIgnoresNonApk() {
        val s = SourceSettings(apkFilterRegEx = "vanilla")
        val r = ApkSelector.select(listOf(a("azahar-play.apk"), a("azahar-vanilla.apk"), a("notes.zip")), s, 0, ARM)
        assertEquals("azahar-vanilla.apk", r?.name)
    }

    @Test fun invertFilterExcludesMatches() {
        val s = SourceSettings(apkFilterRegEx = "debug", invertApkFilter = true)
        assertEquals("b.apk", ApkSelector.select(listOf(a("a-debug.apk"), a("b.apk")), s, 0, ARM)?.name)
    }

    @Test fun prefersReleaseOverDebug() {
        val r = ApkSelector.select(listOf(a("x-debug.apk"), a("x-release.apk")), SourceSettings(), 0, ARM)
        assertEquals("x-release.apk", r?.name)
    }

    @Test fun nullWhenNothingFits() {
        assertNull(ApkSelector.select(listOf(a("readme.txt")), SourceSettings(), 0, ARM))
    }
}

class VersionsTest {
    @Test fun ppssppGroupTemplate() {
        val s = SourceSettings(
            versionExtractionRegEx = """\/(?:(?:([0-9]+)_([0-9]+)\/ppsspp\.)|(?:([0-9]+)_([0-9]+)_([0-9]+)\/ppsspp(\.)))apk$""",
            matchGroupToUse = "\$1\$3.\$2\$4\$6\$5",
        )
        // groupes 3..6 absents pour "1_18" : ils doivent donner une chaîne vide, pas une exception
        assertEquals("1.18", Versions.extract("https://x/1_18/ppsspp.apk", s))
    }

    @Test fun emptyRegexMeansNoExtraction() = assertNull(Versions.extract("v1.2", SourceSettings()))

    @Test fun compareAndState() {
        assertEquals(UpdateState.UP_TO_DATE, Versions.state("1.2.3", "v1.2.3"))
        assertEquals(UpdateState.UPDATE_AVAILABLE, Versions.state("1.2.3", "1.10.0"))
        assertEquals(UpdateState.UP_TO_DATE, Versions.state("2.0", "1.9"))
        assertEquals(UpdateState.DIFFERENT_UNKNOWN_ORDER, Versions.state("abc", "def"))
        assertEquals(UpdateState.UP_TO_DATE, Versions.state("2.0.1 GH", "2.0.1"))
        assertEquals(UpdateState.UP_TO_DATE, Versions.state("1.22.2_GIT", "1.22.2"))
        assertEquals(UpdateState.UP_TO_DATE, Versions.state("0.5.2", "CEMU Android v0.5.2: Graphic Packs Custom Root Fix"))
        assertEquals(UpdateState.DIFFERENT_UNKNOWN_ORDER, Versions.state("0.2.1", "4527"))
    }
}

class LinksTest {
    @Test fun naturalOrderPicksHighestVersion() {
        val links = listOf("https://x/r/1.9.0/a.apk", "https://x/r/1.10.0/a.apk", "https://x/r/1.2.0/a.apk").map { Link(it, "") }
        val pick = Links.pick(links, "", false, false, false, false, requireApk = true)
        assertEquals("https://x/r/1.10.0/a.apk", pick?.url)
    }

    @Test fun extractsRelativeAndBareLinks() {
        val html = """<a href="/dl/app-arm64.apk">x</a> text https://y.org/z/app2.apk"""
        val urls = Links.extract(html, "https://site.org/page").map { it.url }
        assertTrue("https://site.org/dl/app-arm64.apk" in urls)
        assertTrue("https://y.org/z/app2.apk" in urls)
    }

    @Test fun refusesPlainHttp() {
        assertTrue(Links.extract("""<a href="http://evil.org/a.apk">x</a>""", "https://site.org/").isEmpty())
    }
}
