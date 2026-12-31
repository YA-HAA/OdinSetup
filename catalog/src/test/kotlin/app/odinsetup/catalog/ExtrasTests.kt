package app.odinsetup.catalog

import app.odinsetup.autosetup.BiosCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtrasTests {
    private fun entry(app: ObtainiumApp) = CatalogEntry(app, SourceSettings.parse(app.additionalSettings), ConsoleMap.groupOf(app))

    @Test fun extrasAreGroupedAsPortsAndInstallable() {
        val e = CatalogExtras.apps.map(::entry)
        assertTrue(e.all { it.installable && it.group == ConsoleGroup.PORTS })
        assertEquals("android", e.first { it.id == CatalogExtras.FULLDEX }.settings.apkFilterRegEx)
    }

    @Test fun unknownPackageIsLearnedOnceThenEnforced() {
        CatalogExtras.learned.clear()
        val soh = entry(CatalogExtras.apps.first { it.id == CatalogExtras.SOH })
        val recompa = entry(CatalogExtras.apps.first { it.id == CatalogExtras.RECOMPA })
        assertFalse(soh.acceptsPackage(null))
        assertFalse(soh.acceptsPackage("app.odinsetup"))
        assertFalse(soh.acceptsPackage(CatalogExtras.RECOMPA, listOf(soh, recompa)))
        assertTrue(soh.acceptsPackage("com.dishii.soh", listOf(soh, recompa)))
        assertTrue(soh.acceptsPackage("com.dishii.soh"))
        assertFalse(soh.acceptsPackage("com.autre.appli"))
        assertFalse(recompa.acceptsPackage("com.autre.appli"))
        assertTrue(recompa.acceptsPackage(CatalogExtras.RECOMPA))
        CatalogExtras.learned.clear()
    }

    @Test fun biosCheckByNames() {
        val s = BiosCheck.status(listOf("SCPH1001.BIN", "ps2-0230a-20080220.bin", "dc_boot.bin", "sega_101.bin", "syscard3.pce")).associateBy { it.system }
        assertTrue(s.getValue("PlayStation 1").present)
        assertTrue(s.getValue("PlayStation 2").present)
        assertFalse(s.getValue("Dreamcast").present) // dc_flash.bin manque
        assertTrue(s.getValue("Saturn").present)
        assertTrue(s.getValue("PC Engine CD").present)
        assertFalse(s.getValue("Sega CD / Mega-CD").present)
    }

    @Test fun portsRecognizeTheUsersOwnGameFile() {
        val gen1 = PortCatalog.byId.getValue("extra.pokemongen1")
        assertTrue(PortCatalog.matches(gen1, "gb", "Pokemon Rouge (France).gb"))
        assertTrue(PortCatalog.matches(gen1, "gb", "Pokémon - Version Bleue (France).gb"))
        assertFalse(PortCatalog.matches(gen1, "gbc", "Pokemon Rouge (France).gb"))
        val soh = PortCatalog.byId.getValue(CatalogExtras.SOH)
        assertTrue(PortCatalog.matches(soh, "n64", "Legend of Zelda, The - Ocarina of Time (Europe) (En,Fr,De).z64"))
        assertFalse(PortCatalog.matches(soh, "n64", "Legend of Zelda, The - Majora's Mask (Europe).z64"))
        // Jeu PC : pas de dossier de ROMs à fouiller.
        assertFalse(PortCatalog.matches(PortCatalog.byId.getValue("extra.devilutionx"), "", "diabdat.mpq"))
        // Un identifiant et un dépôt par port, tous rangés dans Ports et appris à la première installation.
        assertEquals(PortCatalog.all.size, PortCatalog.all.map { it.id }.toSet().size)
        assertEquals(PortCatalog.all.size, PortCatalog.all.map { it.repo.lowercase() }.toSet().size)
        assertTrue(PortCatalog.all.all { it.id in CatalogExtras.learnable && it.repo.count { c -> c == '/' } == 1 })
    }
}
