package app.odinsetup.library

import java.util.zip.CRC32

/**
 * Patchs de jeux (traductions, corrections, améliorations) aux formats IPS, BPS et UPS.
 * Le patch est appliqué en mémoire sur une copie : le fichier d'origine n'est jamais modifié.
 */
object RomPatch {
    class PatchException(message: String) : Exception(message)

    enum class Format { IPS, BPS, UPS }

    /** Ce qu'un patch dit de lui-même. BPS et UPS donnent la taille et l'empreinte (CRC32) du jeu d'origine attendu ; IPS ne dit rien. */
    data class Info(val format: Format, val sourceSize: Long? = null, val sourceCrc: Long? = null, val targetSize: Long? = null)

    /** Taille maximale acceptée, pour le jeu comme pour le résultat : au-delà, ce n'est plus une cartouche. */
    const val MAX_SIZE = 128L * 1024 * 1024

    fun crc32(data: ByteArray, length: Int = data.size): Long = CRC32().also { it.update(data, 0, length) }.value

    private fun starts(patch: ByteArray, magic: String) = patch.size >= magic.length && magic.indices.all { patch[it] == magic[it].code.toByte() }

    private class Reader(val data: ByteArray, var pos: Int, val end: Int) {
        fun byte(): Int { if (pos >= end) throw PatchException("patch tronqué"); return data[pos++].toInt() and 0xFF }
        /** Nombre à longueur variable, commun à BPS et UPS. */
        fun number(): Long {
            var value = 0L; var shift = 1L
            while (true) {
                val x = byte()
                value += (x and 0x7F) * shift
                if (x and 0x80 != 0) break
                shift = shift shl 7
                value += shift
                if (shift > (1L shl 56)) throw PatchException("patch illisible")
            }
            return value
        }
    }

    private fun le32(d: ByteArray, at: Int): Long =
        (d[at].toLong() and 0xFF) or ((d[at + 1].toLong() and 0xFF) shl 8) or ((d[at + 2].toLong() and 0xFF) shl 16) or ((d[at + 3].toLong() and 0xFF) shl 24)

    /** Format et attentes du patch ; null si ce n'est pas un patch reconnu. */
    fun info(patch: ByteArray): Info? = runCatching {
        when {
            starts(patch, "PATCH") -> Info(Format.IPS)
            starts(patch, "BPS1") && patch.size >= 4 + 3 + 12 -> {
                val r = Reader(patch, 4, patch.size - 12)
                Info(Format.BPS, r.number(), le32(patch, patch.size - 12), r.number())
            }
            starts(patch, "UPS1") && patch.size >= 4 + 2 + 12 -> {
                val r = Reader(patch, 4, patch.size - 12)
                Info(Format.UPS, r.number(), le32(patch, patch.size - 12), r.number())
            }
            else -> null
        }
    }.getOrNull()

    /** Applique [patch] à [source] et renvoie le jeu modifié. Lève [PatchException] si le patch ne correspond pas à ce jeu ou s'il est abîmé. */
    fun apply(source: ByteArray, patch: ByteArray): ByteArray = when (info(patch)?.format) {
        Format.IPS -> ips(source, patch)
        Format.BPS -> bps(source, patch)
        Format.UPS -> ups(source, patch)
        null -> throw PatchException("ce fichier n'est pas un patch IPS, BPS ou UPS")
    }

    private fun ips(source: ByteArray, patch: ByteArray): ByteArray {
        var out = source.copyOf()
        var size = source.size
        var p = 5
        fun need(n: Int) { if (p + n > patch.size) throw PatchException("patch IPS tronqué") }
        fun grow(end: Int) {
            if (end > MAX_SIZE) throw PatchException("le patch écrit au-delà de la taille autorisée")
            if (end > out.size) out = out.copyOf(maxOf(end, out.size * 2).coerceAtMost(MAX_SIZE.toInt()))
            if (end > size) size = end
        }
        var ended = false
        while (p < patch.size) {
            need(3)
            if (patch[p] == 'E'.code.toByte() && patch[p + 1] == 'O'.code.toByte() && patch[p + 2] == 'F'.code.toByte()) { p += 3; ended = true; break }
            val offset = ((patch[p].toInt() and 0xFF) shl 16) or ((patch[p + 1].toInt() and 0xFF) shl 8) or (patch[p + 2].toInt() and 0xFF)
            p += 3; need(2)
            val len = ((patch[p].toInt() and 0xFF) shl 8) or (patch[p + 1].toInt() and 0xFF)
            p += 2
            if (len == 0) {
                // Suite d'octets identiques : nombre de répétitions, puis l'octet.
                need(3)
                val count = ((patch[p].toInt() and 0xFF) shl 8) or (patch[p + 1].toInt() and 0xFF)
                val value = patch[p + 2]
                p += 3
                grow(offset + count)
                java.util.Arrays.fill(out, offset, offset + count, value)
            } else {
                need(len)
                grow(offset + len)
                System.arraycopy(patch, p, out, offset, len)
                p += len
            }
        }
        if (!ended) throw PatchException("patch IPS incomplet (pas de marque de fin)")
        // Extension courante : trois octets après la fin donnent la taille finale du jeu (pour le raccourcir).
        if (patch.size - p == 3) {
            val cut = ((patch[p].toInt() and 0xFF) shl 16) or ((patch[p + 1].toInt() and 0xFF) shl 8) or (patch[p + 2].toInt() and 0xFF)
            if (cut in 1 until size) size = cut
        }
        return out.copyOf(size)
    }

    private fun bps(source: ByteArray, patch: ByteArray): ByteArray {
        val end = patch.size - 12
        if (crc32(patch, patch.size - 4) != le32(patch, patch.size - 4)) throw PatchException("le patch est abîmé (son empreinte ne correspond pas)")
        val r = Reader(patch, 4, end)
        val sourceSize = r.number(); val targetSize = r.number(); val meta = r.number()
        if (targetSize > MAX_SIZE || meta < 0 || meta > end - r.pos) throw PatchException("patch illisible")
        if (sourceSize != source.size.toLong() || crc32(source) != le32(patch, end)) throw PatchException("ce patch est fait pour une autre version du jeu")
        r.pos += meta.toInt()
        val out = ByteArray(targetSize.toInt())
        var o = 0; var srcRel = 0L; var outRel = 0L
        while (r.pos < end) {
            val data = r.number()
            val len = ((data shr 2) + 1).toInt()
            if (len < 0 || o + len > out.size) throw PatchException("patch illisible")
            when ((data and 3).toInt()) {
                0 -> { if (o + len > source.size) throw PatchException("patch illisible"); System.arraycopy(source, o, out, o, len); o += len }
                1 -> { if (r.pos + len > end) throw PatchException("patch tronqué"); System.arraycopy(patch, r.pos, out, o, len); r.pos += len; o += len }
                2 -> {
                    val d = r.number(); srcRel += (if (d and 1 == 1L) -1 else 1) * (d shr 1)
                    if (srcRel < 0 || srcRel + len > source.size) throw PatchException("patch illisible")
                    System.arraycopy(source, srcRel.toInt(), out, o, len); srcRel += len; o += len
                }
                else -> {
                    val d = r.number(); outRel += (if (d and 1 == 1L) -1 else 1) * (d shr 1)
                    if (outRel < 0 || outRel >= o) throw PatchException("patch illisible")
                    // Octet par octet : la zone copiée peut chevaucher celle qu'on écrit (motif répété).
                    repeat(len) { out[o++] = out[(outRel++).toInt()] }
                }
            }
        }
        if (o != out.size || crc32(out) != le32(patch, end + 4)) throw PatchException("le résultat ne correspond pas à ce que le patch annonce")
        return out
    }

    private fun ups(source: ByteArray, patch: ByteArray): ByteArray {
        val end = patch.size - 12
        if (crc32(patch, patch.size - 4) != le32(patch, patch.size - 4)) throw PatchException("le patch est abîmé (son empreinte ne correspond pas)")
        val r = Reader(patch, 4, end)
        val inSize = r.number(); val outSize = r.number()
        if (outSize > MAX_SIZE) throw PatchException("patch illisible")
        if (inSize != source.size.toLong() || crc32(source) != le32(patch, end)) throw PatchException("ce patch est fait pour une autre version du jeu")
        val out = source.copyOf(outSize.toInt())
        var o = 0L
        while (r.pos < end) {
            o += r.number()
            while (true) {
                val x = r.byte()
                if (x == 0) break
                if (o < out.size) out[o.toInt()] = ((if (o < source.size) source[o.toInt()].toInt() else 0) xor x).toByte()
                o++
            }
            o++
        }
        if (crc32(out) != le32(patch, end + 4)) throw PatchException("le résultat ne correspond pas à ce que le patch annonce")
        return out
    }
}
