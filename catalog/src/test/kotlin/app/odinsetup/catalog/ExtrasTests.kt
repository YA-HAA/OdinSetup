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
}
