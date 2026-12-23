package fr.gestionnaire.fichiers.core

/** Outils purs sur les noms de fichiers. */
object Names {

    /** Valide un nom saisi par l'utilisateur (pas de séparateur ni de traversée de dossier). */
    fun isValidName(name: String): Boolean {
        if (name.isBlank()) return false
        if (name == "." || name == "..") return false
        if (name.contains('/') || name.contains('\\') || name.contains('\u0000')) return false
        if (name.length > 255) return false
        return true
    }

    /**
     * Retourne [desired] s'il est libre, sinon « base (1).ext », « base (2).ext », etc.
     * Pour un dossier, [isDirectory] = true : le point n'est pas traité comme une extension.
     */
    fun uniqueName(desired: String, isDirectory: Boolean = false, exists: (String) -> Boolean): String {
        if (!exists(desired)) return desired
        val dot = desired.lastIndexOf('.')
        val split = !isDirectory && dot > 0 && dot < desired.length - 1
        val base = if (split) desired.substring(0, dot) else desired
        val ext = if (split) desired.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = "$base ($index)$ext"
            if (!exists(candidate)) return candidate
            index++
        }
    }

    /** Nom de dossier proposé pour extraire une archive (sans l'extension .zip). */
    fun archiveFolderName(archiveName: String): String {
        val dot = archiveName.lastIndexOf('.')
        val base = if (dot > 0) archiveName.substring(0, dot) else archiveName
        return base.ifBlank { "archive" }
    }

    /** Nom de fichier proposé pour compresser (sans extension). */
    fun archiveBaseName(firstName: String, count: Int): String {
        if (count > 1) return "Archives"
        val dot = firstName.lastIndexOf('.')
        val base = if (dot > 0) firstName.substring(0, dot) else firstName
        return "${base.ifBlank { "archive" }}"
    }

    /** Chemin relatif d'un enfant par rapport à une racine (sans slash initial). */
    fun relativePath(rootPath: String, childPath: String): String {
        val prefix = if (rootPath.endsWith("/")) rootPath else "$rootPath/"
        return if (childPath.startsWith(prefix)) childPath.substring(prefix.length) else childPath.trimStart('/')
    }
}
