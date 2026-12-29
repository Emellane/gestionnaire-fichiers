package fr.gestionnaire.fichiers.core

/**
 * Remappage des chemins (favoris, récents, navigation) après un renommage ou un déplacement.
 * Le chemin exact et tous ses descendants sont concernés ; un simple préfixe commun
 * (« /a/b » vs « /a/bc ») ne l'est pas.
 */
object PathRemap {

    fun remapPath(path: String, oldPath: String, newPath: String): String {
        if (path == oldPath) return newPath
        // Android utilise toujours « / » ; les tests JVM sous Windows manipulent des chemins « \ ».
        val sep = separatorOf(oldPath)
        val prefix = oldPath.trimEnd(sep) + sep
        return if (path.startsWith(prefix)) {
            newPath.trimEnd(sep) + sep + path.substring(prefix.length)
        } else {
            path
        }
    }

    private fun separatorOf(path: String): Char = when {
        '/' in path -> '/'
        '\\' in path -> '\\'
        else -> '/'
    }

    fun remapPaths(paths: List<String>, oldPath: String, newPath: String): List<String> =
        paths.map { remapPath(it, oldPath, newPath) }
}
