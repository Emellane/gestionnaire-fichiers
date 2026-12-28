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
 *
 * [build] ne fait qu'une passe sur les entrées et une sur les fichiers : chaque fichier est
 * classé, totalisé et comparé pour les deux modes (cachés inclus ou non) au même endroit.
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
            // Passe unique sur les entrées : noms normalisés et sous-ensemble visible aligné.
            val normalizedNames = Array(entries.size) { "" }
            val visibleEntries = ArrayList<FileEntry>(entries.size)
            val visibleNames = ArrayList<String>(entries.size)
            for (i in entries.indices) {
                val entry = entries[i]
                val normalized = TextMatch.normalizeFast(entry.name)
                normalizedNames[i] = normalized
                if (!entry.hidden) {
                    visibleEntries.add(entry)
                    visibleNames.add(normalized)
                }
            }

            // Passe unique sur les fichiers : catégories, répartition et top 15 pour les deux modes.
            val categoriesAll = emptyCategoryLists()
            val categoriesVisible = emptyCategoryLists()
            val countsAll = IntArray(CATEGORY_KEYS.size)
            val countsVisible = IntArray(CATEGORY_KEYS.size)
            val breakdownAll = LongArray(FILE_CATEGORIES.size)
            val breakdownVisible = LongArray(FILE_CATEGORIES.size)
            val topAll = TopCollector(TOP_LIMIT)
            val topVisible = TopCollector(TOP_LIMIT)
            val visibleFiles = ArrayList<FileEntry>(files.size)
            for (i in files.indices) {
                val file = files[i]
                val keys = KEYS_BY_CATEGORY[file.category.ordinal]
                val inDownloads = FileTypes.isInDownloadsDir(file.path)
                val categoryIndex = file.category.ordinal

                for (key in keys) {
                    categoriesAll.getValue(key).add(file)
                    countsAll[key.ordinal]++
                }
                if (inDownloads) {
                    categoriesAll.getValue(CategoryKey.DOWNLOADS).add(file)
                    countsAll[CategoryKey.DOWNLOADS.ordinal]++
                }
                breakdownAll[categoryIndex] += file.size
                topAll.add(i, file)

                if (!file.hidden) {
                    visibleFiles.add(file)
                    for (key in keys) {
                        categoriesVisible.getValue(key).add(file)
                        countsVisible[key.ordinal]++
                    }
                    if (inDownloads) {
                        categoriesVisible.getValue(CategoryKey.DOWNLOADS).add(file)
                        countsVisible[CategoryKey.DOWNLOADS.ordinal]++
                    }
                    breakdownVisible[categoryIndex] += file.size
                    topVisible.add(i, file)
                }
            }

            return IndexStats(
                visibleEntries = Collections.unmodifiableList(visibleEntries),
                visibleFiles = Collections.unmodifiableList(visibleFiles),
                normalizedNames = normalizedNames,
                visibleNormalizedNames = visibleNames.toTypedArray(),
                categoriesAll = unmodifiableCategories(categoriesAll),
                categoriesVisible = unmodifiableCategories(categoriesVisible),
                countsAll = unmodifiableCounts(countsAll),
                countsVisible = unmodifiableCounts(countsVisible),
                breakdownAll = unmodifiableBreakdown(breakdownAll),
                breakdownVisible = unmodifiableBreakdown(breakdownVisible),
                topAll = topAll.finish(),
                topVisible = topVisible.finish(),
            )
        }

        private fun emptyCategoryLists(): EnumMap<CategoryKey, MutableList<FileEntry>> {
            val lists = EnumMap<CategoryKey, MutableList<FileEntry>>(CategoryKey::class.java)
            for (key in CATEGORY_KEYS) lists[key] = ArrayList()
            return lists
        }

        private fun unmodifiableCategories(
            source: Map<CategoryKey, MutableList<FileEntry>>,
        ): Map<CategoryKey, List<FileEntry>> {
            val result = EnumMap<CategoryKey, List<FileEntry>>(CategoryKey::class.java)
            for ((key, list) in source) result[key] = Collections.unmodifiableList(list)
            return Collections.unmodifiableMap(result)
        }

        private fun unmodifiableCounts(counts: IntArray): Map<CategoryKey, Int> {
            val result = EnumMap<CategoryKey, Int>(CategoryKey::class.java)
            for (key in CATEGORY_KEYS) result[key] = counts[key.ordinal]
            return Collections.unmodifiableMap(result)
        }

        private fun unmodifiableBreakdown(sums: LongArray): Map<FileCategory, Long> {
            val result = LinkedHashMap<FileCategory, Long>(FILE_CATEGORIES.size)
            for (category in FILE_CATEGORIES) result[category] = sums[category.ordinal]
            return Collections.unmodifiableMap(result)
        }

        /**
         * Top [limit] des fichiers de taille strictement positive : taille décroissante puis
         * ordre d'origine (même stabilité que `sortedByDescending(...).take(limit)`).
         * Tas de taille fixe : O(log limit) par fichier retenu, sans trier tout l'index ni
         * allouer d'objet pour les candidats écartés.
         */
        private class TopCollector(private val limit: Int) {
            private val worstFirst = Comparator<RankedFile> { a, b ->
                val bySize = a.entry.size.compareTo(b.entry.size)
                if (bySize != 0) bySize else b.index.compareTo(a.index)
            }
            private val heap = PriorityQueue<RankedFile>(limit + 1, worstFirst)

            fun add(index: Int, entry: FileEntry) {
                if (entry.size <= 0L) return
                if (heap.size < limit) {
                    heap.add(RankedFile(index, entry))
                    return
                }
                val worst = heap.peek() ?: return
                val bySize = entry.size.compareTo(worst.entry.size)
                val better = if (bySize != 0) bySize > 0 else index < worst.index
                if (better) {
                    heap.poll()
                    heap.add(RankedFile(index, entry))
                }
            }

            fun finish(): List<FileEntry> {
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
        }

        private class RankedFile(val index: Int, val entry: FileEntry)
    }
}
