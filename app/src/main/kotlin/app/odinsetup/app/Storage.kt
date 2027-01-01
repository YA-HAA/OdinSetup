package app.odinsetup.app

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract

/** Un emplacement de stockage proposé pour ROMs / BIOS : mémoire interne ou carte microSD. */
data class StorageChoice(val label: String, val base: String, val freeBytes: Long, val removable: Boolean) {
    companion object {
        fun list(ctx: Context): List<StorageChoice> {
            val sm = ctx.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            return sm.storageVolumes.mapNotNull { v ->
                if (v.state != Environment.MEDIA_MOUNTED) return@mapNotNull null
                val dir = (if (Build.VERSION.SDK_INT >= 30) v.directory?.path else null)
                    ?: if (v.isPrimary) "/storage/emulated/0" else v.uuid?.let { "/storage/$it" }
                    ?: return@mapNotNull null
                val free = runCatching { StatFs(dir).availableBytes }.getOrDefault(-1L)
                val name = if (v.isPrimary) "Mémoire interne" else (v.getDescription(ctx) ?: "Carte microSD")
                StorageChoice(name, dir, free, v.isRemovable)
            }.ifEmpty { listOf(StorageChoice("Mémoire interne", "/storage/emulated/0", -1, false)) }
        }

        fun human(bytes: Long): String = when {
            bytes < 0 -> "espace inconnu"
            bytes >= 1L shl 30 -> String.format(java.util.Locale.FRENCH, "%.1f Go libres", bytes / (1L shl 30).toDouble())
            else -> String.format(java.util.Locale.FRENCH, "%d Mo libres", bytes / (1L shl 20))
        }

        /** content://…/tree/primary%3ADocuments%2FROMs → /storage/emulated/0/Documents/ROMs (et XXXX-XXXX:… → /storage/XXXX-XXXX/…). */
        fun treeUriToPath(uri: Uri): String? {
            val id = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
            val vol = id.substringBefore(':')
            val rel = id.substringAfter(':', "").trim('/')
            val base = when {
                vol.equals("primary", true) -> "/storage/emulated/0"
                Regex("^[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}$").matches(vol) -> "/storage/$vol"
                else -> return null
            }
            return if (rel.isEmpty()) base else "$base/$rel"
        }
    }
}

object WizardSteps {
    const val DEVICE = 0
    const val EMULATORS = 1
    const val STORAGE = 2
    const val GAME = 3
    const val SYSTEM = 4
    const val SUMMARY = 5
    const val RUN = 6
    const val ROMS = 7
    const val DONE = 8
    const val LAST = DONE
    val titles = listOf("Appareil", "Émulateurs", "Stockage", "Jeu", "Système", "Récapitulatif", "Installation", "Mes ROMs", "Terminé")
}
