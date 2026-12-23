package fr.gestionnaire.fichiers.core

import fr.gestionnaire.fichiers.model.CategoryKey
import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.ScanIndex

/**
 * Requêtes sur l'index du stockage. Les agrégats (catégories, répartition, top 15, noms
 * normalisés) sont pré-calculés une fois dans [IndexStats] à la construction du [ScanIndex] :
 * chaque requête ne fait plus qu'une lecture ou un filtrage ciblé, sans multi-passes.
 */
object IndexQueries {

    fun visible(index: ScanIndex, includeHidden: Boolean): List<FileEntry> =
        if (includeHidden) index.entries else index.stats.visibleEntries

    fun visibleFiles(index: ScanIndex, includeHidden: Boolean): List<FileEntry> =
        if (includeHidden) index.files else index.stats.visibleFiles

    fun categoryEntries(index: ScanIndex, key: CategoryKey, includeHidden: Boolean): List<FileEntry> =
        index.stats.categoryEntries(key, includeHidden)

    fun categoryCounts(index: ScanIndex, includeHidden: Boolean): Map<CategoryKey, Int> =
        index.stats.categoryCounts(includeHidden)

    fun breakdown(index: ScanIndex, includeHidden: Boolean): Map<FileCategory, Long> =
        index.stats.breakdown(includeHidden)

    fun largestFiles(index: ScanIndex, includeHidden: Boolean, limit: Int = 15): List<FileEntry> {
        if (limit > IndexStats.TOP_LIMIT) {
            // Au-delà du top pré-calculé (cas rare), on conserve l'algorithme exact de référence.
            return visibleFiles(index, includeHidden)
                .filter { it.size > 0 }
                .sortedByDescending { it.size }
                .take(limit)
        }
        val top = index.stats.topFiles(includeHidden)
        return if (limit == IndexStats.TOP_LIMIT) top else top.take(limit)
    }

    fun search(index: ScanIndex, query: String, scopeDir: String?, includeHidden: Boolean): List<FileEntry> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val normalizedQuery = TextMatch.normalizeFast(q)
        if (normalizedQuery.isEmpty()) return emptyList()
        val scopePrefix = scopeDir?.trimEnd('/')?.plus("/")
        val entries = if (includeHidden) index.entries else index.stats.visibleEntries
        val names = if (includeHidden) index.stats.normalizedNames else index.stats.visibleNormalizedNames
        val result = ArrayList<FileEntry>()
        for (i in entries.indices) {
            val entry = entries[i]
            if (scopePrefix != null && !entry.path.startsWith(scopePrefix)) continue
            if (names[i].contains(normalizedQuery)) result.add(entry)
        }
        return result
    }
}
