package fr.gestionnaire.fichiers.core

import fr.gestionnaire.fichiers.model.CategoryKey
import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.FileEntry
import java.util.Collections
import java.util.EnumMap
import java.util.PriorityQueue

/**
 * Agrégats pré-calculés une fois pour un [fr.gestionnaire.fichiers.model.ScanIndex].
 *
 * Le scanner construit un nouvel index après chaque écriture : ces listes et tables sont
 * donc immuables et relues sans refiltrage ni allocation (compteurs et listes par catégorie,
 * répartition par type, top des plus gros fichiers, noms normalisés pour la recherche),
 * pour les deux modes d'affichage des fichiers cachés.
 */
internal class IndexStats private constructor(
    /** Entrées non cachées, dans l'ordre de l'index. */
    val visibleEntries: List<FileEntry>,
    /** Fichiers non cachés, dans l'ordre de l'index. */
    val visibleFiles: List<FileEntry>,
    /** Noms normalisés alignés sur `index.entries`. */
    val normalizedNames: Array<String>,
    /** Noms normalisés alignés sur [visibleEntries]. */
    val visibleNormalizedNames: Array<String>,
    private val categoriesAll: Map<CategoryKey, List<FileEntry>>,
    private val categoriesVisible: Map<CategoryKey, List<FileEntry>>,
    private val countsAll: Map<CategoryKey, Int>,
    private val countsVisible: Map<CategoryKey, Int>,
    private val breakdownAll: Map<FileCategory, Long>,
    private val breakdownVisible: Map<FileCategory, Long>,
    private val topAll: List<FileEntry>,
    private val topVisible: List<FileEntry>,
) {

    fun categoryEntries(key: CategoryKey, includeHidden: Boolean): List<FileEntry> =
        (if (includeHidden) categoriesAll else categoriesVisible).getValue(key)

    fun categoryCounts(includeHidden: Boolean): Map<CategoryKey, Int> =
        if (includeHidden) countsAll else countsVisible

    fun breakdown(includeHidden: Boolean): Map<FileCategory, Long> =
        if (includeHidden) breakdownAll else breakdownVisible

    fun topFiles(includeHidden: Boolean): List<FileEntry> =
        if (includeHidden) topAll else topVisible

    companion object {
        /** Nombre de plus gros fichiers pré-calculés (limite par défaut des requêtes). */
        const val TOP_LIMIT = 15

        private val CATEGORY_KEYS = CategoryKey.values()
        private val FILE_CATEGORIES = FileCategory.values()
        private val KEYS_BY_CATEGORY: Array<Array<CategoryKey>> = Array(FILE_CATEGORIES.size) { ordinal ->
            CATEGORY_KEYS.filter { it.fileCategory?.ordinal == ordinal }.toTypedArray()
        }

        fun build(entries: List<FileEntry>, files: List<FileEntry>): IndexStats {
            val namesAll = Array(entries.size) { TextMatch.normalizeFast(entries[it].name) }
            val visibleEntries = ArrayList<FileEntry>(entries.size)
            val visibleNames = ArrayList<String>(entries.size)
            for (i in entries.indices) {
                val entry = entries[i]
                if (!entry.hidden) {
                    visibleEntries.add(entry)
                    visibleNames.add(namesAll[i])
                }
            }
            val visibleFiles = ArrayList<FileEntry>(files.size)
            for (file in files) if (!file.hidden) visibleFiles.add(file)

            val categoriesAll = categoryLists(files)
            val categoriesVisible = categoryLists(visibleFiles)
            return IndexStats(
                visibleEntries = Collections.unmodifiableList(visibleEntries),
                visibleFiles = Collections.unmodifiableList(visibleFiles),
                normalizedNames = namesAll,
                visibleNormalizedNames = visibleNames.toTypedArray(),
                categoriesAll = unmodifiableCategories(categoriesAll),
                categoriesVisible = unmodifiableCategories(categoriesVisible),
                countsAll = countsOf(categoriesAll),
                countsVisible = countsOf(categoriesVisible),
                breakdownAll = breakdownOf(files),
                breakdownVisible = breakdownOf(visibleFiles),
                topAll = topFiles(files, TOP_LIMIT),
                topVisible = topFiles(visibleFiles, TOP_LIMIT),
            )
        }

        private fun categoryLists(files: List<FileEntry>): Map<CategoryKey, MutableList<FileEntry>> {
            val lists = EnumMap<CategoryKey, MutableList<FileEntry>>(CategoryKey::class.java)
            for (key in CATEGORY_KEYS) lists[key] = ArrayList()
            for (file in files) {
                for (key in KEYS_BY_CATEGORY[file.category.ordinal]) lists.getValue(key).add(file)
                if (FileTypes.isInDownloadsDir(file.path)) lists.getValue(CategoryKey.DOWNLOADS).add(file)
            }
            return lists
        }

        private fun unmodifiableCategories(
            source: Map<CategoryKey, MutableList<FileEntry>>,
        ): Map<CategoryKey, List<FileEntry>> {
            val result = EnumMap<CategoryKey, List<FileEntry>>(CategoryKey::class.java)
            for ((key, list) in source) result[key] = Collections.unmodifiableList(list)
            return Collections.unmodifiableMap(result)
        }

        private fun countsOf(categories: Map<CategoryKey, List<FileEntry>>): Map<CategoryKey, Int> {
            val result = EnumMap<CategoryKey, Int>(CategoryKey::class.java)
            for (key in CATEGORY_KEYS) result[key] = categories.getValue(key).size
            return Collections.unmodifiableMap(result)
        }

        private fun breakdownOf(files: List<FileEntry>): Map<FileCategory, Long> {
            val sums = LongArray(FILE_CATEGORIES.size)
            for (file in files) sums[file.category.ordinal] += file.size
            val result = LinkedHashMap<FileCategory, Long>(FILE_CATEGORIES.size)
            for (category in FILE_CATEGORIES) result[category] = sums[category.ordinal]
            return Collections.unmodifiableMap(result)
        }

        /**
         * Top [limit] des fichiers de taille strictement positive : taille décroissante puis
         * ordre d'origine (même stabilité que `sortedByDescending(...).take(limit)`).
         * Tas de taille fixe : O(n log limit), sans trier tout l'index.
         */
        private fun topFiles(files: List<FileEntry>, limit: Int): List<FileEntry> {
            if (limit <= 0) return emptyList()
            val worstFirst = Comparator<RankedFile> { a, b ->
                val bySize = a.entry.size.compareTo(b.entry.size)
                if (bySize != 0) bySize else b.index.compareTo(a.index)
            }
            val heap = PriorityQueue<RankedFile>(limit + 1, worstFirst)
            for (i in files.indices) {
                val entry = files[i]
                if (entry.size <= 0L) continue
                val candidate = RankedFile(i, entry)
                if (heap.size < limit) {
                    heap.add(candidate)
                } else {
                    val worst = heap.peek()
                    if (worst != null && worstFirst.compare(candidate, worst) > 0) {
                        heap.poll()
                        heap.add(candidate)
                    }
                }
            }
            val ranked = ArrayList<RankedFile>(heap.size)
            while (heap.isNotEmpty()) {
                val item = heap.poll() ?: break
                ranked.add(item)
            }
            ranked.sortWith(
                Comparator<RankedFile> { a, b ->
                    val bySize = b.entry.size.compareTo(a.entry.size)
                    if (bySize != 0) bySize else a.index.compareTo(b.index)
                },
            )
            val result = ArrayList<FileEntry>(ranked.size)
            for (item in ranked) result.add(item.entry)
            return Collections.unmodifiableList(result)
        }

        private class RankedFile(val index: Int, val entry: FileEntry)
    }
}
