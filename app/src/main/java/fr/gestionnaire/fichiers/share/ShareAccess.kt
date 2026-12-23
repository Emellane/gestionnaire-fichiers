package fr.gestionnaire.fichiers.share

import java.io.File

/**
 * Règles pures d'autorisation du fournisseur de partage (testables sur JVM).
 * Seuls les fichiers des volumes de stockage, de la corbeille privée et du dossier
 * externe propre à l'application sont accessibles en lecture.
 */
internal object ShareAccess {

    fun canonicalOf(file: File): String =
        runCatching { file.canonicalPath }.getOrDefault(file.absolutePath).trimEnd(File.separatorChar)

    fun allowedRoots(volumePaths: List<String>, trashDataDir: File, externalFilesDir: File?): List<String> {
        val roots = ArrayList<String>()
        for (path in volumePaths) roots.add(canonicalOf(File(path)))
        roots.add(canonicalOf(trashDataDir))
        externalFilesDir?.let { roots.add(canonicalOf(it)) }
        return roots
    }

    fun isPathAllowed(path: String, roots: List<String>): Boolean =
        roots.any { root -> root.isNotEmpty() && (path == root || path.startsWith(root + File.separator)) }
}
