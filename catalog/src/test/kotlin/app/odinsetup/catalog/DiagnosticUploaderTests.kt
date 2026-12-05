package app.odinsetup.catalog

import app.odinsetup.autosetup.DiagnosticUploader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticUploaderTests {
    @Test fun chunksStayUnderLimitAndKeepEverything() {
        val text = (1..500).joinToString("\n") { "ligne $it " + "x".repeat(it % 40) }
        val parts = DiagnosticUploader.chunks(text, 1000)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.length <= 1000 })
        assertEquals(text, parts.joinToString("").trimEnd('\n'))
    }

    @Test fun veryLongLineIsSplit() {
        val parts = DiagnosticUploader.chunks("a".repeat(2500), 1000)
        assertEquals(3, parts.size)
        assertEquals(2500, parts.sumOf { it.trimEnd('\n').length })
    }
}
