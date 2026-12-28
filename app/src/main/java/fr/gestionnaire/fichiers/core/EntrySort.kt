package fr.gestionnaire.fichiers.core

import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.SortMode
import java.util.IdentityHashMap

/**
 * Comparateurs de tri : les dossiers restent toujours avant les fichiers.
 * Les noms et extensions sont comparés par clé repliée (casse, accents et ligatures
 * neutralisés, sans Collator), calculée une fois par élément.
 */
object EntrySort {

    fun comparator(mode: SortMode, ascending: Boolean): Comparator<FileEntry> {
        val cache = IdentityHashMap<FileEntry, SortEntry>()
        return Comparator { a, b ->
            compare(keyOf(cache, a), keyOf(cache, b), mode, ascending)
        }
    }

    fun <T> sorted(items: Collection<T>, mode: SortMode, ascending: Boolean, selector: (T) -> FileEntry): List<T> {
        if (items.isEmpty()) return emptyList()
        if (items.size == 1) return items.toList()
        val keyed = ArrayList<SortKeyed<T>>(items.size)
        for (item in items) {
            val entry = selector(item)
            val key = SortKeyed(item, entry)
            if (mode == SortMode.NAME) {
                key.nameKey = fold(entry.name)
            } else if (mode == SortMode.TYPE) {
                key.nameKey = fold(entry.name)
                key.extensionKey = fold(entry.extension)
            }
            keyed.add(key)
        }
        keyed.sortWith { a, b -> compare(a, b, mode, ascending) }
        val out = ArrayList<T>(keyed.size)
        for (key in keyed) out.add(key.item)
        return out
    }

    private fun keyOf(cache: IdentityHashMap<FileEntry, SortEntry>, entry: FileEntry): SortEntry {
        var key = cache[entry]
        if (key == null) {
            key = SortEntry(entry)
            cache[entry] = key
        }
        return key
    }

    private fun compare(a: SortEntry, b: SortEntry, mode: SortMode, ascending: Boolean): Int {
        val ea = a.entry
        val eb = b.entry
        if (ea.isDir != eb.isDir) return if (ea.isDir) -1 else 1
        var result = when (mode) {
            SortMode.NAME -> a.name().compareTo(b.name())
            SortMode.DATE -> ea.lastModified.compareTo(eb.lastModified)
            SortMode.SIZE -> ea.size.compareTo(eb.size)
            SortMode.TYPE -> {
                val typeCompare = a.extension().compareTo(b.extension())
                if (typeCompare != 0) typeCompare else a.name().compareTo(b.name())
            }
        }
        if (!ascending) result = -result
        if (result == 0) result = a.name().compareTo(b.name())
        if (result == 0) result = ea.path.compareTo(eb.path)
        return result
    }

    private fun fold(text: String): String = TextMatch.normalizeFast(text)

    private open class SortEntry(val entry: FileEntry) {
        var nameKey: String? = null
        var extensionKey: String? = null

        fun name(): String = nameKey ?: fold(entry.name).also { nameKey = it }

        fun extension(): String = extensionKey ?: fold(entry.extension).also { extensionKey = it }
    }

    private class SortKeyed<T>(val item: T, entry: FileEntry) : SortEntry(entry)
}
