package fr.gestionnaire.fichiers.core

/**
 * Remappage des chemins (favoris, récents, navigation) après un renommage ou un déplacement.
 * Le chemin exact et tous ses descendants sont concernés ; un simple préfixe commun
 * (« /a/b » vs « /a/bc ») ne l'est pas.
 */
object PathRemap {

    fun remapPath(path: String, oldPath: String, newPath: String): String {
        if (path == oldPath) return newPath
        val prefix = oldPath.trimEnd('/') + "/"
        return if (path.startsWith(prefix)) {
            newPath.trimEnd('/') + "/" + path.substring(prefix.length)
        } else {
            path
        }
    }

    fun remapPaths(paths: List<String>, oldPath: String, newPath: String): List<String> =
        paths.map { remapPath(it, oldPath, newPath) }
}
