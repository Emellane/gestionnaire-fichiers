package fr.gestionnaire.fichiers.share

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import fr.gestionnaire.fichiers.core.FileTypes
import fr.gestionnaire.fichiers.core.StorageRoots
import fr.gestionnaire.fichiers.core.TrashStore
import java.io.File
import java.io.FileNotFoundException
import java.util.Base64

/**
 * Fournisseur interne en lecture seule pour « Ouvrir avec » et « Partager ».
 *
 * URI : content://<applicationId>.files/f/<chemin absolu encodé en base64 URL-safe>.
 * Seuls les fichiers situés dans les volumes de stockage et la corbeille privée du
 * gestionnaire sont accessibles. Aucun accès en écriture, aucune donnée réseau.
 */
class FileShareProvider : ContentProvider() {

    companion object {
        const val AUTHORITY_SUFFIX = ".files"
        private const val SEGMENT = "f"

        fun authority(context: Context): String = context.applicationContext.packageName + AUTHORITY_SUFFIX

        fun uriFor(context: Context, file: File): Uri {
            val encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(file.absolutePath.toByteArray(Charsets.UTF_8))
            return Uri.Builder()
                .scheme("content")
                .authority(authority(context))
                .appendPath(SEGMENT)
                .appendPath(encoded)
                .build()
        }

        fun fileFromUri(context: Context, uri: Uri): File? {
            if (uri.authority != authority(context)) return null
            val segments = uri.pathSegments
            if (segments.size != 2 || segments[0] != SEGMENT) return null
            return try {
                val decoded = Base64.getUrlDecoder().decode(segments[1])
                val path = String(decoded, Charsets.UTF_8)
                if (path.isEmpty()) null else File(path)
            } catch (_: Exception) {
                null
            }
        }
    }

    override fun onCreate(): Boolean = true

    private fun allowedRoots(ctx: Context): List<String> = ShareAccess.allowedRoots(
        volumePaths = StorageRoots.load(ctx).map { it.path },
        trashDataDir = TrashStore.dataDir(ctx),
        externalFilesDir = ctx.getExternalFilesDir(null),
    )

    private fun canonicalOf(file: File): String = ShareAccess.canonicalOf(file)

    private fun resolve(uri: Uri): File {
        val ctx = context ?: throw FileNotFoundException("Contexte indisponible")
        val file = fileFromUri(ctx, uri) ?: throw FileNotFoundException("URI inconnu")
        val canonical = runCatching { file.canonicalFile }.getOrElse { throw FileNotFoundException("Chemin invalide") }
        val path = canonical.path
        val allowed = ShareAccess.isPathAllowed(path, allowedRoots(ctx))
        if (!allowed) throw SecurityException("Chemin non autorisé")
        if (!canonical.exists() || canonical.isDirectory) throw FileNotFoundException("Fichier introuvable")
        return canonical
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r" && mode != "rt") throw SecurityException("Lecture seule")
        val file = resolve(uri)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val ctx = context ?: return null
        val file = try {
            resolve(uri)
        } catch (_: Exception) {
            return null
        }
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(columns)
        val row = Array<Any?>(columns.size) { index ->
            when (columns[index]) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun getType(uri: Uri): String? {
        val ctx = context ?: return null
        val file = try {
            resolve(uri)
        } catch (_: Exception) {
            return null
        }
        return FileTypes.mimeFor(file.name)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
