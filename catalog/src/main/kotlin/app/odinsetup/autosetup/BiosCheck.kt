package app.odinsetup.autosetup

data class BiosStatus(val system: String, val present: Boolean, val found: String?, val expected: String, val optional: Boolean = false)

/** Vérification par noms de fichiers habituels (sans tenir compte des majuscules). Ne juge pas le contenu. */
object BiosCheck {
    private class Rule(val system: String, val expected: String, val optional: Boolean = false, val match: (Set<String>) -> String?)

    private fun any(vararg rx: String): (Set<String>) -> String? = { names -> rx.firstNotNullOfOrNull { r -> names.firstOrNull { Regex(r).matches(it) } } }
    private fun all(vararg n: String): (Set<String>) -> String? = { names -> if (n.all { it in names }) n.joinToString(" + ") else null }

    private val rules = listOf(
        Rule("PlayStation 1", "scph1001.bin, scph5501.bin, scph5502.bin…", match = any("""scph-?\d{3,4}\.bin""", """ps-?\d\d[a-z]\.bin""", "psxonpsp660\\.bin")),
        Rule("PlayStation 2", "ps2-0230a-20080220.bin ou scph-xxxxx.bin", match = any("""ps2-.*\.bin""", """scph-?\d{5}.*\.bin""")),
        Rule("Dreamcast", "dc_boot.bin + dc_flash.bin", match = all("dc_boot.bin", "dc_flash.bin")),
        Rule("Saturn", "sega_101.bin, mpr-17933.bin ou saturn_bios.bin", match = any("sega_10[01]a?\\.bin", "mpr-17933\\.bin", "saturn_bios\\.bin")),
        Rule("Sega CD / Mega-CD", "bios_CD_E.bin, bios_CD_U.bin ou bios_CD_J.bin", match = any("""bios_cd_[euj]\.bin""")),
        Rule("PC Engine CD", "syscard3.pce", match = any("syscard3\\.pce")),
        Rule("Game Boy Advance", "gba_bios.bin", optional = true, match = any("gba_bios\\.bin")),
        Rule("Nintendo DS", "bios7.bin + bios9.bin + firmware.bin", optional = true, match = all("bios7.bin", "bios9.bin", "firmware.bin")),
    )

    fun status(fileNames: List<String>): List<BiosStatus> {
        val names = fileNames.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        return rules.map { r -> val f = r.match(names); BiosStatus(r.system, f != null, f, r.expected, r.optional) }
    }
}
