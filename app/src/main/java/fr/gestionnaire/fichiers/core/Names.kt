package fr.gestionnaire.fichiers.core

/** Outils purs sur les noms de fichiers. */
object Names {

    /** Taille maximale d'un nom de fichier sur les systèmes de fichiers Android/Linux (UTF-8). */
    const val MAX_NAME_BYTES = 255

    /**
     * Valide un nom saisi par l'utilisateur : pas de séparateur ni de traversée de dossier,
     * et longueur encodée en UTF-8 dans la limite du système de fichiers (255 octets).
     */
    fun isValidName(name: String): Boolean {
        if (name.isBlank()) return false
        if (name == "." || name == "..") return false
        if (name.contains('/') || name.contains('\\') || name.contains('\u0000')) return false
        val bytes = utf8Length(name)
        return bytes in 1..MAX_NAME_BYTES
    }

    /**
     * Retourne [desired] s'il est libre, sinon « base (1).ext », « base (2).ext », etc.
     * Pour un dossier, [isDirectory] = true : le point n'est pas traité comme une extension.
     * Le résultat tient toujours dans [MAX_NAME_BYTES] octets UTF-8 : la base est tronquée
     * (extension et suffixe préservés, sans couper de paire de substitution).
     */
    fun uniqueName(desired: String, isDirectory: Boolean = false, exists: (String) -> Boolean): String {
        val dot = desired.lastIndexOf('.')
        val split = !isDirectory && dot > 0 && dot < desired.length - 1
        val rawBase = if (split) desired.substring(0, dot) else desired
        val ext = if (split) desired.substring(dot) else ""
        var index = 0
        while (true) {
            val suffix = if (index == 0) "" else " ($index)"
            val suffixBytes = utf8Length(suffix)
            val effectiveExt = if (utf8Length(ext) <= MAX_NAME_BYTES - suffixBytes) {
                ext
            } else {
                truncateUtf8(ext, MAX_NAME_BYTES - suffixBytes)
            }
            val baseBudget = (MAX_NAME_BYTES - suffixBytes - utf8Length(effectiveExt)).coerceAtLeast(0)
            val candidate = truncateUtf8(rawBase, baseBudget) + suffix + effectiveExt
            if (!exists(candidate)) return candidate
            index++
        }
    }

    /** Longueur en octets UTF-8, ou -1 si [text] contient une demi-paire de substitution isolée. */
    private fun utf8Length(text: String): Int {
        var bytes = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c.code < 0x80 -> {
                    bytes += 1
                    i++
                }
                c.code < 0x800 -> {
                    bytes += 2
                    i++
                }
                Character.isHighSurrogate(c) && i + 1 < text.length && Character.isLowSurrogate(text[i + 1]) -> {
                    bytes += 4
                    i += 2
                }
                else -> return -1
            }
        }
        return bytes
    }

    /** Tronque [text] pour que son encodage UTF-8 tienne dans [maxBytes], sans couper de paire. */
    private fun truncateUtf8(text: String, maxBytes: Int): String {
        if (maxBytes <= 0) return ""
        if (utf8Length(text) in 0..maxBytes) return text
        val out = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val width: Int
            val pair = Character.isHighSurrogate(c) && i + 1 < text.length && Character.isLowSurrogate(text[i + 1])
            width = when {
                c.code < 0x80 -> 1
                c.code < 0x800 -> 2
                pair -> 4
                else -> 3
            }
            if (bytes + width > maxBytes) break
            out.append(c)
            if (pair) {
                out.append(text[i + 1])
                i++
            }
            bytes += width
            i++
        }
        return out.toString()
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
