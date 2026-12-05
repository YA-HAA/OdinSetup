package app.odinsetup.catalog

import app.odinsetup.autosetup.UrlRestorer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlRestorerTests {
    @Test fun httpsAlwaysAndHttpOnlyOnLan() {
        assertNotNull(UrlRestorer.checkUrl("https://cloud.exemple.fr/remote.php/dav/files/moi/Gaming.zip"))
        assertNotNull(UrlRestorer.checkUrl("http://192.168.1.20:8080/Gaming.zip"))
        assertNotNull(UrlRestorer.checkUrl("http://nas.local/Gaming.zip"))
        assertNull(UrlRestorer.checkUrl("http://exemple.com/Gaming.zip"))
        assertNull(UrlRestorer.checkUrl("ftp://exemple.com/Gaming.zip"))
        assertNull(UrlRestorer.checkUrl("pas une adresse"))
    }

    @Test fun archiveEntriesAreFiltered() {
        assertTrue(UrlRestorer.safeEntry("Eden/prod/prod.keys"))
        assertTrue(UrlRestorer.safeEntry("Eden/prod/"))
        assertFalse(UrlRestorer.safeEntry("../etc/passwd"))
        assertFalse(UrlRestorer.safeEntry("/abs"))
        assertFalse(UrlRestorer.safeEntry("a\\b"))
        assertFalse(UrlRestorer.safeEntry("a//b"))
    }
}
