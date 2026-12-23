package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.core.EntryPresenceCache
import fr.gestionnaire.fichiers.core.EntryTexts
import fr.gestionnaire.fichiers.core.RecentItem
import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.FileEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executor

/**
 * Cache des entrées validées (favoris / récents) : chargement unique par version des
 * listes et par jeton d'invalidation, aucune lecture disque sur le thread appelant,
 * résultat périmé filtré pendant la revalidation, notification après publication.
 */
class EntryPresenceCacheTest {

    private class ManualExecutor : Executor {
        private val tasks = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            tasks.addLast(command)
        }

        val pending: Int get() = tasks.size

        fun runAll() {
            while (tasks.isNotEmpty()) tasks.removeFirst().run()
        }
    }

    private inner class Harness {
        val executor = ManualExecutor()
        var token = 0L
        val existingFavorites = linkedSetOf<String>()
        val existingRecents = linkedSetOf<String>()
        val posted = ArrayDeque<Runnable>()
        var notifications = 0
        var favoritesLoads = 0
        var recentsLoads = 0
        var lastFavoritesRequest: List<String>? = null
        var lastRecentsRequest: List<RecentItem>? = null
        var failFavorites = false
        var failRecents = false

        val cache = EntryPresenceCache(
            io = executor,
            post = { posted.addLast(it) },
            invalidationToken = { token },
            loadFavorites = { paths ->
                favoritesLoads++
                lastFavoritesRequest = paths
                if (failFavorites) throw IllegalStateException("échec de lecture des favoris")
                paths.filter { it in existingFavorites }.map { entry(it) }
            },
            loadRecents = { items ->
                recentsLoads++
                lastRecentsRequest = items
                if (failRecents) throw IllegalStateException("échec de lecture des récents")
                items.map { it.path }.filter { it in existingRecents }.map { entry(it) }
            },
        ).also { it.listener = { notifications++ } }

        fun runPosted() {
            while (posted.isNotEmpty()) posted.removeFirst().run()
        }
    }

    private fun abs(relative: String): String = File(relative).absolutePath

    private fun entry(path: String): FileEntry {
        val name = File(path).name
        return FileEntry(
            path = path,
            name = name,
            size = 1L,
            lastModified = 2L,
            isDir = false,
            category = FileCategory.OTHER,
            hidden = name.startsWith("."),
        )
    }

    @Test
    fun favoritesAreLoadedOncePerVersionAndTokenAndHitCacheAfterwards() {
        val h = Harness()
        val a = abs("stockage/a")
        val b = abs("stockage/b")
        h.existingFavorites += setOf(a, b)
        val paths = listOf(a, b)

        val first = h.cache.favorites(paths)
        assertFalse(first.ready)
        assertTrue(first.entries.isEmpty())
        assertTrue(first.existing.isEmpty())
        assertEquals(1, h.executor.pending)
        assertEquals("Le chargement ne doit pas être exécuté sur le thread appelant", 0, h.favoritesLoads)

        // Appels répétés pendant le vol : une seule tâche planifiée.
        assertFalse(h.cache.favorites(paths).ready)
        assertEquals(1, h.executor.pending)
        assertEquals(0, h.favoritesLoads)

        h.executor.runAll()
        assertEquals(1, h.favoritesLoads)
        assertEquals(paths, h.lastFavoritesRequest)
        assertEquals(1, h.posted.size)
        assertEquals("Le listener n'est pas appelé avant le post", 0, h.notifications)

        h.runPosted()
        assertEquals(1, h.notifications)
        val ready = h.cache.favorites(paths)
        assertTrue(ready.ready)
        assertEquals(paths, ready.entries.map { it.path })
        assertEquals(setOf(a, b), ready.existing)

        // Résultat en cache : aucun nouvel appel disque, aucune nouvelle notification.
        repeat(5) {
            val hit = h.cache.favorites(paths)
            assertTrue(hit.ready)
            assertEquals(paths, hit.entries.map { it.path })
        }
        assertEquals(1, h.favoritesLoads)
        assertTrue(h.posted.isEmpty())
        assertEquals(1, h.notifications)

        // Invalidation de l'index : le résultat périmé reste servi (filtré) puis est remplacé.
        h.existingFavorites.remove(b)
        h.token = 1L
        val stale = h.cache.favorites(paths)
        assertFalse(stale.ready)
        assertEquals(paths, stale.entries.map { it.path })
        assertEquals(setOf(a, b), stale.existing)
        assertEquals(1, h.executor.pending)
        assertEquals(1, h.favoritesLoads)

        h.executor.runAll()
        assertEquals(2, h.favoritesLoads)
        assertEquals(1, h.posted.size)
        h.runPosted()
        assertEquals(2, h.notifications)
        val refreshed = h.cache.favorites(paths)
        assertTrue(refreshed.ready)
        assertEquals(listOf(a), refreshed.entries.map { it.path })
        assertEquals(setOf(a), refreshed.existing)
    }

    @Test
    fun changedFavoritesListFiltersStaleResultOnNewSourcePaths() {
        val h = Harness()
        val a = abs("stockage/a")
        val b = abs("stockage/b")
        val c = abs("stockage/c")
        h.existingFavorites += setOf(a, b, c)

        h.cache.favorites(listOf(a, b))
        h.executor.runAll()
        h.runPosted()
        assertEquals(1, h.favoritesLoads)
        assertEquals(1, h.notifications)

        // Même jeton mais liste source modifiée : b reste, a disparaît du résultat périmé.
        val pending = h.cache.favorites(listOf(b, c))
        assertFalse(pending.ready)
        assertEquals(listOf(b), pending.entries.map { it.path })
        assertEquals(setOf(b), pending.existing)
        assertEquals(1, h.executor.pending)
        assertTrue(h.posted.isEmpty())

        h.executor.runAll()
        assertEquals(2, h.favoritesLoads)
        assertEquals(listOf(b, c), h.lastFavoritesRequest)
        h.runPosted()
        assertEquals(2, h.notifications)
        val ready = h.cache.favorites(listOf(b, c))
        assertTrue(ready.ready)
        assertEquals(listOf(b, c), ready.entries.map { it.path })
        assertEquals(setOf(b, c), ready.existing)

        // Liste entièrement nouvelle : rien de l'ancien résultat n'est réutilisé.
        val disjoint = h.cache.favorites(listOf(a))
        assertFalse(disjoint.ready)
        assertTrue(disjoint.entries.isEmpty())
        assertTrue(disjoint.existing.isEmpty())
        assertEquals(1, h.executor.pending)
        h.executor.runAll()
        h.runPosted()
        assertEquals(3, h.favoritesLoads)
        val finalView = h.cache.favorites(listOf(a))
        assertTrue(finalView.ready)
        assertEquals(listOf(a), finalView.entries.map { it.path })
    }

    @Test
    fun recentsAreLoadedOncePerVersionAndTokenAndHitCacheAfterwards() {
        val h = Harness()
        val a = abs("recents/a.txt")
        val b = abs("recents/b.jpg")
        val c = abs("recents/c.txt")
        h.existingRecents += setOf(a, b, c)
        val items = listOf(RecentItem(a, 3L), RecentItem(b, 2L))

        val first = h.cache.recents(items)
        assertFalse(first.ready)
        assertTrue(first.entries.isEmpty())
        assertEquals(1, h.executor.pending)
        assertEquals(0, h.recentsLoads)
        assertFalse(h.cache.recents(items).ready)
        assertEquals(1, h.executor.pending)

        h.executor.runAll()
        assertEquals(1, h.recentsLoads)
        assertEquals(items, h.lastRecentsRequest)
        assertEquals(1, h.posted.size)
        h.runPosted()
        assertEquals(1, h.notifications)
        val ready = h.cache.recents(items)
        assertTrue(ready.ready)
        assertEquals(listOf(a, b), ready.entries.map { it.path })

        repeat(4) { assertTrue(h.cache.recents(items).ready) }
        assertEquals(1, h.recentsLoads)
        assertTrue(h.posted.isEmpty())

        // Invalidation : résultat périmé filtré sur les chemins actuels, puis remplacé.
        h.existingRecents.remove(a)
        h.token = 1L
        val stale = h.cache.recents(items)
        assertFalse(stale.ready)
        assertEquals(listOf(a, b), stale.entries.map { it.path })
        assertEquals(1, h.executor.pending)
        h.executor.runAll()
        assertEquals(2, h.recentsLoads)
        h.runPosted()
        assertEquals(2, h.notifications)
        val refreshed = h.cache.recents(items)
        assertTrue(refreshed.ready)
        assertEquals(listOf(b), refreshed.entries.map { it.path })

        // Nouvelle liste de récents : filtrage du périmé sur les seuls chemins demandés.
        val changed = listOf(RecentItem(b, 9L), RecentItem(c, 10L))
        val pending = h.cache.recents(changed)
        assertFalse(pending.ready)
        assertEquals(listOf(b), pending.entries.map { it.path })
        assertEquals(1, h.executor.pending)
        h.executor.runAll()
        h.runPosted()
        assertEquals(3, h.recentsLoads)
        assertEquals(3, h.notifications)
        val updated = h.cache.recents(changed)
        assertTrue(updated.ready)
        assertEquals(listOf(b, c), updated.entries.map { it.path })

        // Liste vide : prête et vide sans lecture disque ni notification.
        val empty = h.cache.recents(emptyList())
        assertTrue(empty.ready)
        assertTrue(empty.entries.isEmpty())
        assertEquals(3, h.recentsLoads)
        assertTrue(h.posted.isEmpty())
    }

    @Test
    fun emptySourcesAreReadyWithoutDiskLoad() {
        val h = Harness()

        val favorites = h.cache.favorites(emptyList())
        assertTrue(favorites.ready)
        assertTrue(favorites.entries.isEmpty())
        assertTrue(favorites.existing.isEmpty())

        val recents = h.cache.recents(emptyList())
        assertTrue(recents.ready)
        assertTrue(recents.entries.isEmpty())

        assertEquals(0, h.executor.pending)
        assertEquals(0, h.favoritesLoads)
        assertEquals(0, h.recentsLoads)
        assertTrue(h.posted.isEmpty())
        assertEquals(0, h.notifications)
    }

    @Test
    fun resultFromOutdatedTokenIsDiscardedAndRetried() {
        val h = Harness()
        val a = abs("stockage/a")
        val b = abs("recents/a.txt")
        h.existingFavorites += a
        h.existingRecents += b

        val favPaths = listOf(a)
        assertFalse(h.cache.favorites(favPaths).ready)
        assertEquals(1, h.executor.pending)
        // Invalidation pendant que la tâche est en attente : son résultat devient périmé.
        h.token = 1L
        h.executor.runAll()
        assertEquals(1, h.favoritesLoads)
        assertTrue("Un résultat de jeton périmé ne doit pas être publié", h.posted.isEmpty())
        assertEquals(0, h.notifications)

        val retry = h.cache.favorites(favPaths)
        assertFalse(retry.ready)
        assertEquals(1, h.executor.pending)
        h.executor.runAll()
        assertEquals(2, h.favoritesLoads)
        assertEquals(1, h.posted.size)
        h.runPosted()
        assertEquals(1, h.notifications)
        assertTrue(h.cache.favorites(favPaths).ready)

        val recentItems = listOf(RecentItem(b, 1L))
        assertFalse(h.cache.recents(recentItems).ready)
        assertEquals(1, h.executor.pending)
        h.token = 2L
        h.executor.runAll()
        assertEquals(1, h.recentsLoads)
        assertTrue(h.posted.isEmpty())
        assertEquals(1, h.notifications)

        assertFalse(h.cache.recents(recentItems).ready)
        assertEquals(1, h.executor.pending)
        h.executor.runAll()
        assertEquals(2, h.recentsLoads)
        assertEquals(1, h.posted.size)
        h.runPosted()
        assertEquals(2, h.notifications)
        assertTrue(h.cache.recents(recentItems).ready)
    }

    @Test
    fun loaderFailureStillProducesReadyEmptyResultAndNotifies() {
        val h = Harness()
        val a = abs("stockage/a")
        h.failFavorites = true
        h.failRecents = true

        h.cache.favorites(listOf(a))
        h.executor.runAll()
        assertEquals(1, h.posted.size)
        h.runPosted()
        assertEquals(1, h.notifications)
        val favorites = h.cache.favorites(listOf(a))
        assertTrue(favorites.ready)
        assertTrue(favorites.entries.isEmpty())
        assertTrue(favorites.existing.isEmpty())

        val item = listOf(RecentItem(a, 1L))
        h.cache.recents(item)
        h.executor.runAll()
        assertEquals(1, h.posted.size)
        h.runPosted()
        assertEquals(2, h.notifications)
        val recents = h.cache.recents(item)
        assertTrue(recents.ready)
        assertTrue(recents.entries.isEmpty())
    }

    @Test
    fun favoritesSubtitleCountsExistingFavoritesFromCacheWithoutExtraLoads() {
        val h = Harness()
        val a = abs("stockage/a")
        val b = abs("stockage/b")
        val c = abs("stockage/c")
        h.existingFavorites += setOf(a, c)
        val paths = listOf(a, b, c)

        // Validation initiale hors thread.
        assertFalse(h.cache.favorites(paths).ready)
        h.executor.runAll()
        h.runPosted()
        assertEquals(1, h.favoritesLoads)
        assertEquals(1, h.notifications)

        var existsChecks = 0
        fun subtitle(): String {
            val view = h.cache.favorites(paths)
            assertTrue(view.ready)
            val existing = view.existing
            return EntryTexts.favoritesSubtitle(paths) { path ->
                existsChecks++
                path in existing
            }
        }

        assertEquals("2 éléments", subtitle())
        assertEquals(paths.size, existsChecks)
        val afterFirst = existsChecks

        // Rendus suivants : seuls les tests d'appartenance en mémoire sont refaits.
        repeat(3) { assertEquals("2 éléments", subtitle()) }
        assertEquals(afterFirst + 3 * paths.size, existsChecks)
        assertEquals("Aucun chargement disque supplémentaire", 1, h.favoritesLoads)
        assertEquals(0, h.executor.pending)
        assertEquals(1, h.notifications)

        // Après invalidation, le nouveau résultat remplace l'ensemble des favoris existants.
        h.existingFavorites.remove(a)
        h.existingFavorites.add(b)
        h.token = 1L
        assertFalse(h.cache.favorites(paths).ready)
        h.executor.runAll()
        h.runPosted()
        assertEquals(2, h.favoritesLoads)
        assertEquals(2, h.notifications)
        assertEquals("2 éléments", subtitle())
    }
}
