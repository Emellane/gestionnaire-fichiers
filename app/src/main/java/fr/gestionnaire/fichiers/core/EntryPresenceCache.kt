package fr.gestionnaire.fichiers.core

import fr.gestionnaire.fichiers.model.FileEntry
import java.io.File
import java.util.concurrent.Executor

/**
 * Cache mémoire des entrées validées sur le stockage pour les favoris et les récents.
 *
 * Les lectures d'attributs disque sont faites sur [io], une seule fois par version des
 * listes source et par jeton d'invalidation (incrémenté à chaque invalidation de l'index).
 * Les rendus UI lisent ensuite le résultat en mémoire sans aucun accès disque ; [listener]
 * est appelé via [post] quand un résultat devient disponible afin de rafraîchir l'écran.
 */
class EntryPresenceCache(
    private val io: Executor,
    private val post: (Runnable) -> Unit,
    private val invalidationToken: () -> Long = { 0L },
    private val loadFavorites: (List<String>) -> List<FileEntry> = { LocalEntries.existingFavorites(it) },
    private val loadRecents: (List<RecentItem>) -> List<FileEntry> = { LocalEntries.recentEntries(it) },
) {

    /** Favoris validés : [entries] dans l'ordre de la liste source, [existing] pour le sous-titre. */
    data class Favorites(
        val entries: List<FileEntry>,
        val existing: Set<String>,
        val ready: Boolean,
    )

    /** Fichiers récents encore présents : [entries] dans l'ordre des récents. */
    data class Recents(
        val entries: List<FileEntry>,
        val ready: Boolean,
    )

    private data class FavoritesKey(val token: Long, val paths: List<String>)
    private data class RecentsKey(val token: Long, val items: List<RecentItem>)
    private class FavoritesResult(val key: FavoritesKey, val entries: List<FileEntry>, val existing: Set<String>)
    private class RecentsResult(val key: RecentsKey, val entries: List<FileEntry>)

    private val lock = Any()
    private var favoritesResult: FavoritesResult? = null
    private var favoritesInFlight: FavoritesKey? = null
    private var recentsResult: RecentsResult? = null
    private var recentsInFlight: RecentsKey? = null

    /** Appelé sur le thread de [post] après qu'un résultat est disponible. */
    @Volatile
    var listener: (() -> Unit)? = null

    /**
     * Favoris validés pour [paths]. Renvoie immédiatement le résultat en cache s'il est à
     * jour, sinon le dernier résultat connu (filtré sur les chemins encore favoris) avec
     * [Favorites.ready] = false et déclenche la validation en arrière-plan.
     */
    fun favorites(paths: List<String>): Favorites {
        if (paths.isEmpty()) {
            synchronized(lock) { favoritesInFlight = null }
            return Favorites(emptyList(), emptySet(), ready = true)
        }
        val key = FavoritesKey(invalidationToken(), paths.toList())
        var schedule = false
        var stale: FavoritesResult? = null
        synchronized(lock) {
            val current = favoritesResult
            if (current != null && current.key == key) {
                return Favorites(current.entries, current.existing, ready = true)
            }
            stale = current
            if (favoritesInFlight != key) {
                favoritesInFlight = key
                schedule = true
            }
        }
        if (schedule) {
            io.execute {
                val entries = try {
                    loadFavorites(key.paths)
                } catch (_: Exception) {
                    emptyList()
                }
                val existing = HashSet<String>(entries.size * 2)
                for (entry in entries) existing.add(entry.path)
                var updated = false
                synchronized(lock) {
                    if (favoritesInFlight == key) {
                        favoritesInFlight = null
                        if (invalidationToken() == key.token) {
                            favoritesResult = FavoritesResult(key, entries, existing)
                            updated = true
                        }
                    }
                }
                if (updated) dispatch()
            }
        }
        val ready = synchronized(lock) { favoritesResult?.takeIf { it.key == key } }
        if (ready != null) return Favorites(ready.entries, ready.existing, ready = true)
        val source = HashSet<String>(paths.size * 2)
        for (path in paths) source.add(File(path).absolutePath)
        val staleEntries = stale?.entries?.filter { it.path in source } ?: emptyList()
        val staleExisting = HashSet<String>(staleEntries.size * 2)
        for (entry in staleEntries) staleExisting.add(entry.path)
        return Favorites(staleEntries, staleExisting, ready = false)
    }

    /**
     * Fichiers récents validés pour [items]. Même principe que [favorites] : cache immédiat,
     * ancien résultat filtré pendant une revalidation, aucune lecture disque sur le thread appelant.
     */
    fun recents(items: List<RecentItem>): Recents {
        if (items.isEmpty()) {
            synchronized(lock) { recentsInFlight = null }
            return Recents(emptyList(), ready = true)
        }
        val key = RecentsKey(invalidationToken(), items.toList())
        var schedule = false
        var stale: RecentsResult? = null
        synchronized(lock) {
            val current = recentsResult
            if (current != null && current.key == key) {
                return Recents(current.entries, ready = true)
            }
            stale = current
            if (recentsInFlight != key) {
                recentsInFlight = key
                schedule = true
            }
        }
        if (schedule) {
            io.execute {
                val entries = try {
                    loadRecents(key.items)
                } catch (_: Exception) {
                    emptyList()
                }
                var updated = false
                synchronized(lock) {
                    if (recentsInFlight == key) {
                        recentsInFlight = null
                        if (invalidationToken() == key.token) {
                            recentsResult = RecentsResult(key, entries)
                            updated = true
                        }
                    }
                }
                if (updated) dispatch()
            }
        }
        val ready = synchronized(lock) { recentsResult?.takeIf { it.key == key } }
        if (ready != null) return Recents(ready.entries, ready = true)
        val source = HashSet<String>(items.size * 2)
        for (item in items) source.add(File(item.path).absolutePath)
        val staleEntries = stale?.entries?.filter { it.path in source } ?: emptyList()
        return Recents(staleEntries, ready = false)
    }

    private fun dispatch() {
        post(Runnable { listener?.invoke() })
    }
}
