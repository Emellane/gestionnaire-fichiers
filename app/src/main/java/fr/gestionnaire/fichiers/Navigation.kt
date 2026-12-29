package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.core.PathRemap
import fr.gestionnaire.fichiers.model.CategoryKey

internal const val TAB_HOME = 0
internal const val TAB_FAVORITES = 1
internal const val TAB_STORAGE = 2
internal const val TAB_TRASH = 3

/** Écran courant : onglet principal, dossier, catégorie, recherche, visionneuse ZIP ou écran utile. */
internal sealed class Dest {
    data class Tab(val index: Int) : Dest()
    data class Browser(val dir: String) : Dest()
    data class Category(val key: CategoryKey) : Dest()
    data class Search(val scopeDir: String?, val query: String) : Dest()
    data class ZipViewer(val zipPath: String) : Dest()
    object Recents : Dest()
    object Analysis : Dest()
    object Duplicates : Dest()
    object Settings : Dest()
}

/** Échappe les caractères séparateurs (« % » et « : ») des champs de recherche encodés. */
private fun encodeSearchField(value: String): String = buildString(value.length) {
    for (c in value) {
        when (c) {
            '%' -> append("%25")
            ':' -> append("%3A")
            else -> append(c)
        }
    }
}

/** Décode un champ de recherche échappé par [encodeSearchField]. */
private fun decodeSearchField(value: String): String {
    if ('%' !in value) return value
    val out = StringBuilder(value.length)
    var i = 0
    while (i < value.length) {
        val c = value[i]
        if (c == '%' && i + 2 < value.length) {
            when (value.substring(i + 1, i + 3).uppercase()) {
                "25" -> {
                    out.append('%')
                    i += 3
                    continue
                }
                "3A" -> {
                    out.append(':')
                    i += 3
                    continue
                }
            }
        }
        out.append(c)
        i++
    }
    return out.toString()
}

/** Sérialisation compacte d'un écran (sauvegarde d'état, historique). */
internal fun encodeDest(d: Dest): String = when (d) {
    is Dest.Tab -> "t:${d.index}"
    is Dest.Browser -> "b:${d.dir}"
    is Dest.Category -> "c:${d.key.name}"
    // Format « s2 » : les champs sont échappés pour préserver « : » et « % » dans le dossier ou la requête.
    is Dest.Search -> "s2:${encodeSearchField(d.scopeDir ?: "")}:${encodeSearchField(d.query)}"
    is Dest.ZipViewer -> "z:${d.zipPath}"
    Dest.Recents -> "r"
    Dest.Analysis -> "a"
    Dest.Duplicates -> "d"
    Dest.Settings -> "p"
}

/** Décode un écran sérialisé ; toute valeur inconnue ou tronquée donne null. */
internal fun decodeDest(raw: String): Dest? = try {
    when {
        raw == "r" -> Dest.Recents
        raw == "a" -> Dest.Analysis
        raw == "d" -> Dest.Duplicates
        raw == "p" -> Dest.Settings
        raw.startsWith("t:") -> raw.substring(2).toIntOrNull()?.let { Dest.Tab(it.coerceIn(0, TAB_TRASH)) }
        raw.startsWith("b:") -> raw.substring(2).takeIf { it.isNotEmpty() }?.let { Dest.Browser(it) }
        raw.startsWith("c:") -> runCatching { Dest.Category(CategoryKey.valueOf(raw.substring(2))) }.getOrNull()
        raw.startsWith("s2:") -> {
            val parts = raw.substring(3).split(":", limit = 2)
            if (parts.size == 2) {
                Dest.Search(decodeSearchField(parts[0]).takeIf { it.isNotEmpty() }, decodeSearchField(parts[1]))
            } else {
                null
            }
        }
        // Ancien format « s:<dossier ou ->:<requête> » (états sauvegardés par les versions précédentes).
        raw.startsWith("s:") -> {
            val parts = raw.substring(2).split(":", limit = 2)
            if (parts.size == 2) Dest.Search(if (parts[0] == "-") null else parts[0], parts[1]) else null
        }
        raw.startsWith("z:") -> raw.substring(2).takeIf { it.isNotEmpty() }?.let { Dest.ZipViewer(it) }
        else -> null
    }
} catch (_: Exception) {
    null
}

/** Applique un renommage/déplacement aux chemins portés par un écran. */
internal fun remapDest(d: Dest, oldPath: String, newPath: String): Dest = when (d) {
    is Dest.Browser -> Dest.Browser(PathRemap.remapPath(d.dir, oldPath, newPath))
    is Dest.ZipViewer -> Dest.ZipViewer(PathRemap.remapPath(d.zipPath, oldPath, newPath))
    is Dest.Search -> Dest.Search(d.scopeDir?.let { PathRemap.remapPath(it, oldPath, newPath) }, d.query)
    else -> d
}

/** Issue d'un appui sur Retour quand aucune sélection multiple n'est active. */
internal enum class BackOutcome { POP, HOME, FINISH }

/**
 * Pile de navigation de l'application (écran courant + historique), sans dépendance Android.
 * Le retour dépile l'historique, sinon revient à l'onglet Accueil, sinon demande la fermeture.
 */
internal class Navigator(initial: Dest = Dest.Tab(TAB_HOME)) {

    var current: Dest = initial
        private set

    private val stack = ArrayDeque<Dest>()

    val canGoBack: Boolean get() = stack.isNotEmpty()

    /** Empile l'écran courant puis affiche [next]. */
    fun navigate(next: Dest) {
        stack.addLast(current)
        current = next
    }

    /** Remplace l'écran courant sans toucher à l'historique (ex. requête de recherche). */
    fun replace(next: Dest) {
        current = next
    }

    /** Va sur l'onglet [index] et vide l'historique. */
    fun switchTab(index: Int) {
        stack.clear()
        current = Dest.Tab(index)
    }

    /** Appui sur Retour : met à jour l'écran courant et indique la suite à donner. */
    fun back(): BackOutcome {
        if (stack.isNotEmpty()) {
            current = stack.removeLast()
            return BackOutcome.POP
        }
        val d = current
        if (d is Dest.Tab && d.index == TAB_HOME) return BackOutcome.FINISH
        current = Dest.Tab(TAB_HOME)
        return BackOutcome.HOME
    }

    /** Restaure l'écran et l'historique sauvegardés ; les entrées invalides sont ignorées. */
    fun restore(destRaw: String?, stackRaw: List<String>?) {
        if (destRaw != null) decodeDest(destRaw)?.let { current = it }
        if (stackRaw != null) {
            stack.clear()
            for (raw in stackRaw) decodeDest(raw)?.let { stack.addLast(it) }
        }
    }

    /** Historique encodé, du plus ancien au plus récent. */
    fun saveStack(): List<String> = stack.map { encodeDest(it) }

    /** Réécrit l'écran courant et l'historique après un renommage/déplacement. */
    fun remapPaths(oldPath: String, newPath: String) {
        current = remapDest(current, oldPath, newPath)
        if (stack.isEmpty()) return
        val items = stack.map { remapDest(it, oldPath, newPath) }
        stack.clear()
        for (item in items) stack.addLast(item)
    }

    /** Copie de l'historique (diagnostic et tests). */
    internal fun stackSnapshot(): List<Dest> = stack.toList()
}
