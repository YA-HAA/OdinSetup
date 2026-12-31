package app.odinsetup.catalog

import app.odinsetup.autosetup.LanFetcher
import app.odinsetup.autosetup.LanServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

class LanServerTests {
    private fun get(url: String): Pair<Int, ByteArray> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5000; c.readTimeout = 5000
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
        c.disconnect()
        return code to body
    }

    private fun tree(): File {
        val root = File(System.getProperty("java.io.tmpdir"), "odin-partage-${System.nanoTime()}").apply { mkdirs() }
        File(root, "BIOS").mkdirs(); File(root, "Roms/gb").mkdirs(); File(root, "OdinSetup").mkdirs()
        File(root, "BIOS/bios test.bin").writeBytes(ByteArray(3000) { (it % 251).toByte() })
        File(root, "Roms/gb/jeu.gb").writeBytes(ByteArray(500) { 7 })
        File(root, "OdinSetup/reglages.json").writeText("{}")
        File(root, ".cache").writeText("privé")
        return root
    }

    @Test fun serverSpeaksTheSameProtocolAsThePcScript() {
        val root = tree()
        val server = LanServer(root, "123456")
        val port = server.start(0, InetAddress.getLoopbackAddress())
        try {
            val base = "http://127.0.0.1:$port"
            // La liste : au format que l'autre appareil sait déjà lire, sans fichier caché.
            val (code, body) = get("$base/manifest?code=123456")
            assertEquals(200, code)
            val manifest = LanFetcher.parseManifest(String(body))
            assertEquals(setOf("BIOS/bios test.bin", "Roms/gb/jeu.gb", "OdinSetup/reglages.json"), manifest.files.map { it.p }.toSet())
            assertEquals(3000L, manifest.files.first { it.p.startsWith("BIOS") }.s)
            assertTrue(manifest.files.all { LanFetcher.safeRelative(it.p) })
            // Un fichier : contenu exact, nom avec espace compris.
            val (c2, bytes) = get("$base/file?code=123456&p=BIOS/bios%20test.bin")
            assertEquals(200, c2); assertArrayEquals(File(root, "BIOS/bios test.bin").readBytes(), bytes)
            // Le compteur est mis à jour juste après l'envoi, sur un autre fil : on lui laisse un instant.
            var waited = 0
            while (server.sentFiles.get() < 1L && waited++ < 100) Thread.sleep(20)
            assertEquals(1L, server.sentFiles.get()); assertEquals(3000L, server.sentBytes.get())
            // Hors de la liste, ou hors du dossier : refusé.
            assertEquals(404, get("$base/file?code=123456&p=.cache").first)
            assertEquals(404, get("$base/file?code=123456&p=../secret").first)
            assertEquals(404, get("$base/file?code=123456&p=BIOS/../../etc/passwd").first)
            assertEquals(404, get("$base/autre?code=123456").first)
        } finally { server.stop(); root.deleteRecursively() }
        assertFalse(server.running)
    }

    @Test fun wrongCodeIsRefusedThenTheCallerIsBlocked() {
        val root = tree()
        val server = LanServer(root, "654321", include = { !it.startsWith("Roms/") })
        val port = server.start(0, InetAddress.getLoopbackAddress())
        try {
            val base = "http://127.0.0.1:$port"
            // Le filtre retire les jeux de la liste, et un fichier filtré n'est pas remis même si on connaît son nom.
            val manifest = LanFetcher.parseManifest(String(get("$base/manifest?code=654321").second))
            assertEquals(setOf("BIOS/bios test.bin", "OdinSetup/reglages.json"), manifest.files.map { it.p }.toSet())
            assertEquals(404, get("$base/file?code=654321&p=Roms/gb/jeu.gb").first)
            repeat(5) { assertEquals(403, get("$base/manifest?code=000000").first) }
            assertEquals(403, get("$base/manifest").first.let { if (it == 429) 403 else it })
            // Cinq codes faux : même le bon code attend une minute.
            assertEquals(429, get("$base/manifest?code=654321").first)
        } finally { server.stop(); root.deleteRecursively() }
    }

    @Test fun settingsTravelWithPortablePaths() {
        val here = "/storage/emulated/0"; val there = "/storage/emulated/10"
        val b = app.odinsetup.autosetup.TransferBundle(
            theme = "Néon", powerProfile = "max", emulators = listOf("org.dolphinemu.dolphinemu"),
            favorites = listOf("$here/Gaming/Roms/gb/jeu.gb", "/storage/ABCD-1234/Roms/gba/autre.gba"),
            collections = mapOf("Essai" to listOf("$here/Gaming/Roms/gb/jeu.gb")), playTotals = mapOf("$here/Gaming/Roms/gb/jeu.gb" to 900L),
        )
        val text = app.odinsetup.autosetup.TransferBundle.encode(b.mapPaths { app.odinsetup.autosetup.TransferBundle.portable(it, here) })
        // Rien qui ressemble à un secret dans le fichier, et plus aucun chemin propre au premier appareil.
        assertFalse(text.contains("password", true) || text.contains("token", true) || text.contains(here + "/Gaming"))
        val back = app.odinsetup.autosetup.TransferBundle.decode(text)!!.mapPaths { app.odinsetup.autosetup.TransferBundle.local(it, there) }
        assertEquals(listOf("$there/Gaming/Roms/gb/jeu.gb", "/storage/ABCD-1234/Roms/gba/autre.gba"), back.favorites)
        assertEquals(mapOf("$there/Gaming/Roms/gb/jeu.gb" to 900L), back.playTotals)
        assertEquals("Néon", back.theme); assertEquals(listOf("org.dolphinemu.dolphinemu"), back.emulators)
        assertEquals(null, app.odinsetup.autosetup.TransferBundle.decode("pas du json"))
        assertEquals(null, app.odinsetup.autosetup.TransferBundle.decode("{\"version\":9}"))
    }
}
