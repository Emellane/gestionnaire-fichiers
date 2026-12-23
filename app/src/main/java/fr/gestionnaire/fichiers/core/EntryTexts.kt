package fr.gestionnaire.fichiers.core

import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.SortMode
import fr.gestionnaire.fichiers.model.StorageRoot
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Textes de présentation des entrées et des volumes (libellés, sous-titres, compteurs).
 * Fonctions pures, sans dépendance Android, partagées par les écrans et testables en JVM.
 */
object EntryTexts {

    private val COUNT_FORMAT = ThreadLocal.withInitial {
        NumberFormat.getIntegerInstance(Locale.FRENCH)
    }

    fun formatCount(n: Int): String = COUNT_FORMAT.get()!!.format(n.toLong())

    fun percent(part: Long, total: Long): Int {
        if (total <= 0L) return 0
        return ((part.toDouble() * 100.0 / total.toDouble()).roundToInt()).coerceIn(0, 100)
    }

    fun locationOf(path: String, roots: List<StorageRoot>): String {
        val root = StorageRoots.rootFor(roots, path)
        if (root != null) return Formatters.locationLabel(path, root.path, root.label)
        val parent = path.substringBeforeLast('/', "")
        return if (parent.isEmpty()) path else parent
    }

    fun dirTitle(path: String, roots: List<StorageRoot>): String {
        val clean = path.trimEnd('/')
        val root = StorageRoots.rootFor(roots, clean)
        if (root != null && root.path.trimEnd('/') == clean) return root.label
        return clean.substringAfterLast('/').ifEmpty { clean.ifEmpty { "/" } }
    }

    fun zipFileName(path: String): String = path.trimEnd('/').substringAfterLast('/').ifEmpty { path }

    fun scopeName(scopeDir: String, roots: List<StorageRoot>): String {
        val clean = scopeDir.trimEnd('/')
        val root = StorageRoots.rootFor(roots, clean)
        if (root != null && root.path.trimEnd('/') == clean) return root.label
        return clean.substringAfterLast('/').ifEmpty { clean }
    }

    fun favoritesSubtitle(favorites: Collection<String>, exists: (String) -> Boolean): String {
        val existing = favorites.count(exists)
        return when (existing) {
            0 -> "Aucun favori"
            1 -> "1 élément"
            else -> "${formatCount(existing)} éléments"
        }
    }

    fun browserRow(entry: FileEntry): String {
        val date = Formatters.formatDateTime(entry.lastModified)
        return if (entry.isDir) "Dossier · $date" else "${Formatters.formatSize(entry.size)} · $date"
    }

    fun locatedSubtitle(entry: FileEntry, roots: List<StorageRoot>): String {
        val loc = locationOf(entry.path, roots)
        val date = Formatters.formatDateTime(entry.lastModified)
        return if (entry.isDir) "Dossier · $loc · $date" else "${Formatters.formatSize(entry.size)} · $date · $loc"
    }

    fun compactSubtitle(entry: FileEntry): String =
        if (entry.isDir) "Dossier" else Formatters.formatSize(entry.size)

    fun sortLabel(mode: SortMode): String = when (mode) {
        SortMode.NAME -> "Nom"
        SortMode.DATE -> "Date de modification"
        SortMode.SIZE -> "Taille"
        SortMode.TYPE -> "Type"
    }
}
