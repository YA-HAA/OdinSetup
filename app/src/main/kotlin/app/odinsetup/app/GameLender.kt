package app.odinsetup.app

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import app.odinsetup.library.LaunchIntent
import java.io.File
import java.io.FileNotFoundException

/**
 * Prête un jeu, et lui seul, à l'émulateur qu'on lance : il le lit même si son dossier n'a jamais été choisi dans l'émulateur. Le fournisseur
 * n'est pas ouvert aux autres applis ; seule celle qui reçoit le lien peut lire ce fichier, en lecture seule, le temps de la partie.
 */
class GameLender : ContentProvider() {
    override fun onCreate() = true

    private fun file(uri: Uri): File {
        val f = File("/" + uri.pathSegments.joinToString("/"))
        // Seulement un fichier du stockage partagé, sans remontée de dossier.
        if (!f.path.startsWith("/storage/") || uri.pathSegments.any { it == ".." } || !f.isFile) throw FileNotFoundException("jeu introuvable")
        return f
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = file(uri)
        if ('w' in mode) throw FileNotFoundException("lecture seule")
        lastRead = f.path to System.currentTimeMillis()
        android.util.Log.i("OdinJeux", "jeu ouvert par ${callingPackage ?: "l'émulateur"}")
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** Nom, taille et type, comme le sélecteur de documents d'Android : certains émulateurs les demandent avant d'ouvrir. */
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = file(uri)
        val cols = projection ?: arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS)
        return MatrixCursor(cols, 1).apply {
            addRow(cols.map { c ->
                when (c) {
                    Document.COLUMN_DOCUMENT_ID -> f.name
                    Document.COLUMN_DISPLAY_NAME -> f.name
                    Document.COLUMN_SIZE -> f.length()
                    Document.COLUMN_MIME_TYPE -> MIME
                    Document.COLUMN_LAST_MODIFIED -> f.lastModified()
                    Document.COLUMN_FLAGS -> 0
                    else -> null
                }
            })
        }
    }

    override fun getType(uri: Uri): String = MIME
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private const val MIME = "application/octet-stream"
        /** Dernier jeu prêté qu'un émulateur a réellement ouvert : (chemin, heure). */
        @Volatile var lastRead: Pair<String, Long>? = null
            private set

        fun uriFor(ctx: Context, path: String): Uri =
            Uri.Builder().scheme("content").authority("${ctx.packageName}.jeux").apply { path.split('/').filter { it.isNotEmpty() }.forEach { appendPath(it) } }.build()

        /** Ouvre l'émulateur décrit par [spec] en remplaçant le lien [saf] du jeu par un lien prêté par l'appli. */
        fun launch(ctx: Context, spec: LaunchIntent, saf: String, path: String) {
            val uri = uriFor(ctx, path)
            val intent = Intent(spec.action).setClassName(spec.pkg, spec.cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (spec.clear) intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            spec.categories.forEach(intent::addCategory)
            if (spec.data == saf) intent.data = uri else spec.data?.let { intent.data = Uri.parse(it) }
            spec.strings.forEach { (k, v) -> intent.putExtra(k, if (v == saf) uri.toString() else v) }
            spec.booleans.forEach { (k, v) -> intent.putExtra(k, v) }
            // L'accord de lecture vaut pour les liens de l'intention : un lien passé en extra doit donc y figurer aussi.
            intent.clipData = ClipData.newRawUri("jeu", uri)
            ctx.startActivity(intent)
        }
    }
}
