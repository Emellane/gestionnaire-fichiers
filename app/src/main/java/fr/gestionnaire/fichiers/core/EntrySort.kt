package fr.gestionnaire.fichiers.core

import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.SortMode
import java.text.CollationKey
import java.text.Collator
import java.util.Locale

/** Comparateurs de tri : les dossiers restent toujours avant les fichiers. */
object EntrySort {

    fun comparator(mode: SortMode, ascending: Boolean): Comparator<FileEntry> {
        val collator = newCollator()
        return Comparator { a, b ->
            if (a.isDir != b.isDir) return@Comparator if (a.isDir) -1 else 1
            var result = when (mode) {
                SortMode.NAME -> collator.compare(a.name, b.name)
                SortMode.DATE -> a.lastModified.compareTo(b.lastModified)
                SortMode.SIZE -> a.size.compareTo(b.size)
                SortMode.TYPE -> {
                    val typeCompare = collator.compare(a.extension, b.extension)
                    if (typeCompare != 0) typeCompare else collator.compare(a.name, b.name)
                }
            }
            if (!ascending) result = -result
            if (result == 0) result = collator.compare(a.name, b.name)
            if (result == 0) result = a.path.compareTo(b.path)
            result
        }
    }

    fun <T> sorted(items: Collection<T>, mode: SortMode, ascending: Boolean, selector: (T) -> FileEntry): List<T> {
        if (items.isEmpty()) return emptyList()
        if (items.size == 1) return items.toList()
        val collator = newCollator()
        val keyed = ArrayList<SortKeyed<T>>(items.size)
        for (item in items) {
            val entry = selector(item)
            val key = SortKeyed(item, entry)
            if (mode == SortMode.NAME) {
                key.nameKey = collator.getCollationKey(entry.name)
            } else if (mode == SortMode.TYPE) {
                key.nameKey = collator.getCollationKey(entry.name)
                key.extensionKey = collator.getCollationKey(entry.extension)
            }
            keyed.add(key)
        }
        val cmp = Comparator<SortKeyed<T>> { a, b ->
            val ea = a.entry
            val eb = b.entry
            if (ea.isDir != eb.isDir) return@Comparator if (ea.isDir) -1 else 1
            var result = when (mode) {
                SortMode.NAME -> nameKey(a, collator).compareTo(nameKey(b, collator))
                SortMode.DATE -> ea.lastModified.compareTo(eb.lastModified)
                SortMode.SIZE -> ea.size.compareTo(eb.size)
                SortMode.TYPE -> {
                    val typeCompare = extensionKey(a, collator).compareTo(extensionKey(b, collator))
                    if (typeCompare != 0) typeCompare else nameKey(a, collator).compareTo(nameKey(b, collator))
                }
            }
            if (!ascending) result = -result
            if (result == 0) result = nameKey(a, collator).compareTo(nameKey(b, collator))
            if (result == 0) result = ea.path.compareTo(eb.path)
            result
        }
        keyed.sortWith(cmp)
        val out = ArrayList<T>(keyed.size)
        for (key in keyed) out.add(key.item)
        return out
    }

    private class SortKeyed<T>(val item: T, val entry: FileEntry) {
        var nameKey: CollationKey? = null
        var extensionKey: CollationKey? = null
    }

    private fun newCollator(): Collator =
        Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }

    private fun nameKey(key: SortKeyed<*>, collator: Collator): CollationKey {
        val cached = key.nameKey
        if (cached != null) return cached
        return collator.getCollationKey(key.entry.name).also { key.nameKey = it }
    }

    private fun extensionKey(key: SortKeyed<*>, collator: Collator): CollationKey {
        val cached = key.extensionKey
        if (cached != null) return cached
        return collator.getCollationKey(key.entry.extension).also { key.extensionKey = it }
    }
}
