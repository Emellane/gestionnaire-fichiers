package fr.gestionnaire.fichiers.core

import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.SortMode
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

/**
 * Construction des entrées à partir du système de fichiers local
 * (dossier courant, éléments récents). Sans dépendance Android.
 */
object LocalEntries {

    /** Raison pour laquelle un dossier existant n'a aucun élément visible. */
    enum class EmptyDir { UNREADABLE, HIDDEN_ONLY, EMPTY }

    /** Résultat du listing d'un dossier pour le navigateur. */
    sealed class DirListing {
        /** Dossier absent ou qui n'est pas un dossier. */
        object Missing : DirListing()

        /** Dossier présent : [entries] visibles et triées, [empty] renseigné si la liste est vide. */
        data class Present(val entries: List<FileEntry>, val empty: EmptyDir?) : DirListing()
    }

    fun entryOf(file: File): FileEntry {
        val isDir = runCatching { file.isDirectory }.getOrDefault(false)
        val name = file.name
        return FileEntry(
            path = file.absolutePath,
            name = name,
            size = if (isDir) 0L else runCatching { file.length() }.getOrDefault(0L),
            lastModified = runCatching { file.lastModified() }.getOrDefault(0L),
            isDir = isDir,
            category = if (isDir) FileCategory.OTHER else FileTypes.categoryFor(name, false),
            hidden = name.startsWith("."),
        )
    }

    fun visibleChildren(dir: File, showHidden: Boolean): List<FileEntry> =
        entriesOf(runCatching { dir.listFiles() }.getOrNull(), showHidden)

    private fun entriesOf(children: Array<File>?, showHidden: Boolean): List<FileEntry> {
        if (children == null) return emptyList()
        val out = ArrayList<FileEntry>(children.size)
        for (f in children) {
            val name = f.name
            if (!showHidden && name.startsWith(".")) continue
            val isDir = runCatching { f.isDirectory }.getOrDefault(false)
            out.add(
                FileEntry(
                    path = f.absolutePath,
                    name = name,
                    size = if (isDir) 0L else runCatching { f.length() }.getOrDefault(0L),
                    lastModified = runCatching { f.lastModified() }.getOrDefault(0L),
                    isDir = isDir,
                    category = if (isDir) FileCategory.OTHER else FileTypes.categoryFor(name, false),
                    hidden = name.startsWith("."),
                ),
            )
        }
        return out
    }

    /**
     * Liste un dossier pour le navigateur : dossier absent, ou entrées visibles triées avec la
     * raison de l'état vide. Lecture disque et tri : à appeler hors du thread UI.
     */
    fun browserListing(dir: File, showHidden: Boolean, mode: SortMode, ascending: Boolean): DirListing {
        if (!dir.isDirectory) return DirListing.Missing
        val raw = runCatching { dir.listFiles() }.getOrNull()
        val children = entriesOf(raw, showHidden)
        if (children.isEmpty()) {
            val anyHidden = !showHidden && raw?.any { it.name.startsWith(".") } == true
            val empty = when {
                // listFiles() peut échouer (null) même quand canRead() répond vrai : dossier illisible.
                raw == null || !dir.canRead() -> EmptyDir.UNREADABLE
                anyHidden -> EmptyDir.HIDDEN_ONLY
                else -> EmptyDir.EMPTY
            }
            return DirListing.Present(emptyList(), empty)
        }
        return DirListing.Present(EntrySort.sorted(children, mode, ascending) { it }, null)
    }

    /** Attributs d'une entrée en suivant les liens symboliques, ou null si elle est absente/illisible. */
    private fun attributesOf(file: File): BasicFileAttributes? = try {
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
    } catch (_: Exception) {
        null
    }

    /**
     * Favoris encore présents sur le stockage, dans l'ordre fourni (fichiers et dossiers).
     * Une seule lecture d'attributs par favori, prévue pour tourner hors du thread principal.
     */
    fun existingFavorites(favorites: Collection<String>): List<FileEntry> {
        val out = ArrayList<FileEntry>(favorites.size)
        for (path in favorites) {
            val file = File(path)
            val attrs = attributesOf(file) ?: continue
            val name = file.name
            val isDir = attrs.isDirectory
            out.add(
                FileEntry(
                    path = file.absolutePath,
                    name = name,
                    size = if (isDir) 0L else attrs.size(),
                    lastModified = attrs.lastModifiedTime().toMillis(),
                    isDir = isDir,
                    category = if (isDir) FileCategory.OTHER else FileTypes.categoryFor(name, false),
                    hidden = name.startsWith("."),
                ),
            )
        }
        return out
    }

    /** Fichiers récents encore présents sur le stockage, sans doublon de chemin, dans l'ordre fourni. */
    fun recentEntries(recents: List<RecentItem>): List<FileEntry> {
        val out = ArrayList<FileEntry>()
        val seen = HashSet<String>()
        for (item in recents) {
            if (!seen.add(item.path)) continue
            val file = File(item.path)
            val attrs = attributesOf(file) ?: continue
            if (!attrs.isRegularFile) continue
            val name = file.name
            out.add(
                FileEntry(
                    path = file.absolutePath,
                    name = name,
                    size = attrs.size(),
                    lastModified = attrs.lastModifiedTime().toMillis(),
                    isDir = false,
                    category = FileTypes.categoryFor(name, false),
                    hidden = name.startsWith("."),
                ),
            )
        }
        return out
    }
}
