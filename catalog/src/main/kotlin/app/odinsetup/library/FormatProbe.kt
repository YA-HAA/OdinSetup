package app.odinsetup.library

import app.odinsetup.autosetup.RomOrganizer
import app.odinsetup.booster.Cmd
import kotlinx.coroutines.CancellationException

/**
 * Contrôle rapide des jeux qu'aucune liste officielle ne couvre (Switch, 3DS, Wii U, PS3, Xbox) : quelques octets lus au début du fichier
 * disent s'il est bien ce que son extension annonce. Un téléchargement raté ou un fichier renommé à la main se voit tout de suite.
 */
object FormatProbe {
    val systems = setOf("switch", "n3ds", "wiiu", "ps3", "xbox", "xbox360")

    private fun tag(b: ByteArray?, o: Int, s: String): Boolean = b != null && b.size >= o + s.length && s.indices.all { b[o + it].toInt() == s[it].code }

    /** [read] donne les octets demandés, ou null si le fichier est trop court. Renvoie null quand il n'y a rien à signaler. */
    suspend fun check(system: String, ext: String, size: Long, read: suspend (Long, Int) -> ByteArray?): RomCheck? {
        if (size == 0L) return RomCheck.Broken("fichier vide")
        val not = RomCheck.Broken("le contenu n'est pas celui d'un .$ext : téléchargement raté ou fichier renommé")
        return when (ext) {
            "nsp" -> if (tag(read(0, 4), 0, "PFS0")) null else not
            // Une copie complète garde sa zone de clés devant l'en-tête.
            "xci" -> if (tag(read(0x100, 4), 0, "HEAD") || tag(read(0x1100, 4), 0, "HEAD")) null else not
            "3dsx" -> if (tag(read(0, 4), 0, "3DSX")) null else not
            "3ds", "cci" -> {
                val head = read(0x100, 0x30)
                if (!tag(head, 0, "NCSD")) return not
                val part = DiscFormats.u32le(head!!, 0x20) * 0x200
                locked(read(part + 0x100, 4), read(part + 0x18F, 1))
            }
            "cxi" -> if (tag(read(0x100, 4), 0, "NCCH")) locked(read(0x100, 4), read(0x18F, 1)) else not
            "wux" -> if (tag(read(0, 4), 0, "WUX0")) null else not
            "xex" -> if (tag(read(0, 4), 0, "XEX")) null else not
            "iso", "xiso" -> when (system) {
                "xbox" -> {
                    val media = "MICROSOFT*XBOX*MEDIA"
                    when {
                        tag(read(0x10000, media.length), 0, media) -> null
                        tag(read(0x18310000, media.length), 0, media) -> RomCheck.Unknown("image complète du disque : l'émulateur Xbox demande une image au format XISO")
                        else -> RomCheck.Unknown("format Xbox non reconnu : l'émulateur demande une image au format XISO")
                    }
                }
                "ps3" -> if (tag(read(0x8001, 5), 0, "CD001")) null else not
                else -> null
            }
            else -> null
        }
    }

    /** Un jeu 3DS porte un drapeau « pas de chiffrement » quand il a été décrypté. */
    private fun locked(magic: ByteArray?, flags: ByteArray?): RomCheck? =
        if (tag(magic, 0, "NCCH") && flags != null && (flags[0].toInt() and 0x04) == 0) RomCheck.Unknown("jeu 3DS chiffré : Azahar ne lit que les copies décryptées") else null

    suspend fun identify(games: List<Game>, files: FileAccess): Map<String, RomCheck> {
        val todo = games.filter { it.system in systems && RomOrganizer.ext(it.path).isNotEmpty() && Cmd.validPath(it.path) }.take(800)
        if (todo.isEmpty()) return emptyMap()
        val stats = files.stat(todo.map { it.path })
        val out = HashMap<String, RomCheck>()
        for (g in todo) {
            val size = stats[g.path]?.first ?: continue
            try { check(g.system, RomOrganizer.ext(g.path), size) { o, n -> files.read(g.path, o, n) }?.let { out[g.path] = it } }
            catch (e: CancellationException) { throw e } catch (e: Exception) { /* fichier non lu : pas de verdict */ }
        }
        return out
    }
}
