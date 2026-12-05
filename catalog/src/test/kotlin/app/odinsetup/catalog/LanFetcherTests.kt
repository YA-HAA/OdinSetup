package app.odinsetup.catalog

import app.odinsetup.autosetup.LanFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanFetcherTests {
    @Test fun onlyPrivateAddressesAreAccepted() {
        assertEquals("http://192.168.1.23:8765", LanFetcher.baseUrl("192.168.1.23"))
        assertEquals("http://10.0.0.5:9000", LanFetcher.baseUrl(" http://10.0.0.5:9000/ "))
        assertEquals("http://172.16.4.2:8765", LanFetcher.baseUrl("172.16.4.2:8765"))
        assertNull(LanFetcher.baseUrl("8.8.8.8:8765"))
        assertNull(LanFetcher.baseUrl("example.com"))
        assertNull(LanFetcher.baseUrl("172.32.0.1"))
        assertNull(LanFetcher.baseUrl("192.168.1.300"))
        assertNull(LanFetcher.baseUrl("192.168.1.2:99999"))
    }

    @Test fun relativePathsAreFiltered() {
        assertTrue(LanFetcher.safeRelative("Eden/prod/prod.keys"))
        assertFalse(LanFetcher.safeRelative("../etc/passwd"))
        assertFalse(LanFetcher.safeRelative("/abs/path"))
        assertFalse(LanFetcher.safeRelative("a\\b"))
        assertFalse(LanFetcher.safeRelative("a//b"))
        assertFalse(LanFetcher.safeRelative("a/./b"))
        assertFalse(LanFetcher.safeRelative(""))
    }

    @Test fun manifestIsParsed() {
        val m = LanFetcher.parseManifest("""{"name":"Gaming","files":[{"p":"Duck/scph.bin","s":5},{"p":"Eden/prod/prod.keys","s":4}],"extra":1}""")
        assertEquals(2, m.files.size)
        assertEquals(4L, m.files[1].s)
    }
}
