package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.core.RecentItem
import fr.gestionnaire.fichiers.core.ResolvedSort
import fr.gestionnaire.fichiers.core.SORT_DEFAULTS_VERSION
import fr.gestionnaire.fichiers.core.StoredSort
import fr.gestionnaire.fichiers.core.encodeFavorites
import fr.gestionnaire.fichiers.core.encodeRecents
import fr.gestionnaire.fichiers.core.mergeRecent
import fr.gestionnaire.fichiers.core.parseFavorites
import fr.gestionnaire.fichiers.core.parseRecents
import fr.gestionnaire.fichiers.core.remapRecents
import fr.gestionnaire.fichiers.core.resolveSort
import fr.gestionnaire.fichiers.model.SortMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Logique pure des préférences : migration du tri, JSON favoris/récents, fusion et remappage. */
class PrefsLogicTest {

    // --- Tri -----------------------------------------------------------------

    @Test
    fun version0MigratesToDateDescending() {
        for (mode in listOf(null, "NAME", "SIZE", "DATE")) {
            val resolved = resolveSort(StoredSort(mode = mode, ascending = true, version = 0))
            assertEquals(SortMode.DATE, resolved.mode)
            assertFalse(resolved.ascending)
            assertEquals(SORT_DEFAULTS_VERSION, resolved.version)
            assertTrue(resolved.migrated)
        }
    }

    @Test
    fun version1MigratesEvenWithExplicitChoice() {
        val resolved = resolveSort(StoredSort(mode = "SIZE", ascending = true, version = 1))
        assertEquals(ResolvedSort(SortMode.DATE, false, SORT_DEFAULTS_VERSION, migrated = true), resolved)
    }

    @Test
    fun version2KeepsUserChoice() {
        val name = resolveSort(StoredSort(mode = "NAME", ascending = true, version = 2))
        assertEquals(ResolvedSort(SortMode.NAME, true, 2, migrated = false), name)

        val size = resolveSort(StoredSort(mode = "SIZE", ascending = false, version = 2))
        assertEquals(ResolvedSort(SortMode.SIZE, false, 2, migrated = false), size)

        val date = resolveSort(StoredSort(mode = "DATE", ascending = true, version = 2))
        assertEquals(ResolvedSort(SortMode.DATE, true, 2, migrated = false), date)
    }

    @Test
    fun version2InvalidModeFallsBackToDateWithoutLosingDirection() {
        val resolved = resolveSort(StoredSort(mode = "INCONNU", ascending = true, version = 2))
        assertEquals(SortMode.DATE, resolved.mode)
        assertTrue(resolved.ascending)
        assertFalse(resolved.migrated)

        val missing = resolveSort(StoredSort(mode = null, ascending = true, version = 2))
        assertEquals(SortMode.DATE, missing.mode)
        assertTrue(missing.ascending)
        assertFalse(missing.migrated)
    }

    @Test
    fun futureVersionIsLeftUntouched() {
        val resolved = resolveSort(StoredSort(mode = "NAME", ascending = true, version = 3))
        assertEquals(SortMode.NAME, resolved.mode)
        assertTrue(resolved.ascending)
        assertEquals(3, resolved.version)
        assertFalse(resolved.migrated)
    }

    // --- Favoris -------------------------------------------------------------

    @Test
    fun favoritesJsonRoundTrip() {
        val list = listOf("/stockage/emulated/0/Documents", "/stockage/été/文档", "/a:b/c")
        val raw = encodeFavorites(list)
        assertEquals(list, parseFavorites(raw))
    }

    @Test
    fun favoritesSkipBlankEntriesAndHandleNull() {
        assertEquals(emptyList<String>(), parseFavorites(null))
        assertEquals(emptyList<String>(), parseFavorites(encodeFavorites(emptyList())))
        assertEquals(listOf("/a", "/b"), parseFavorites("""["/a", "", null, "/b"]"""))
        assertEquals(emptyList<String>(), parseFavorites(encodeFavorites(listOf(""))))
    }

    @Test
    fun corruptFavoritesGiveEmptyList() {
        for (raw in listOf("", "pas du json", "{", "{\"a\":1}", "null")) {
            assertEquals("« $raw » devrait donner une liste vide", emptyList<String>(), parseFavorites(raw))
        }
    }

    // --- Récents -------------------------------------------------------------

    @Test
    fun recentsJsonRoundTrip() {
        val items = listOf(RecentItem("/a/f.txt", 1_700_000_000_000L), RecentItem("/stockage/été/文档", 42L))
        assertEquals(items, parseRecents(encodeRecents(items)))
    }

    @Test
    fun recentsSkipMissingPathAndInvalidEntries() {
        assertEquals(emptyList<RecentItem>(), parseRecents(null))
        assertEquals(emptyList<RecentItem>(), parseRecents("corrompu"))
        val raw = """[{"p":"/a","t":5},{"x":1},"chaine",{"p":""},{"p":"/b"},{"p":"/c","t":"pas un nombre"},null]"""
        val parsed = parseRecents(raw)
        assertEquals(listOf("/a", "/b", "/c"), parsed.map { it.path })
        assertEquals(5L, parsed[0].openedAt)
        assertEquals(0L, parsed[1].openedAt)
    }

    @Test
    fun recentsEncodingKeepsPathAndDate() {
        val encoded = encodeRecents(listOf(RecentItem("/a", 7L)))
        assertEquals(listOf(RecentItem("/a", 7L)), parseRecents(encoded))
        assertEquals(emptyList<RecentItem>(), parseRecents(encodeRecents(emptyList())))
    }

    @Test
    fun mergeRecentMovesToFrontWithoutDuplicate() {
        val existing = listOf(RecentItem("/a", 1L), RecentItem("/b", 2L), RecentItem("/c", 3L))
        val merged = mergeRecent(existing, "/b", 10L, max = 30)
        assertEquals(listOf(RecentItem("/b", 10L), RecentItem("/a", 1L), RecentItem("/c", 3L)), merged)
    }

    @Test
    fun mergeRecentRespectsCap() {
        val existing = listOf(RecentItem("/a", 1L), RecentItem("/b", 2L), RecentItem("/c", 3L))
        assertEquals(
            listOf(RecentItem("/b", 10L), RecentItem("/a", 1L)),
            mergeRecent(existing, "/b", 10L, max = 2),
        )
        assertEquals(
            listOf(RecentItem("/nouveau", 10L)),
            mergeRecent(existing, "/nouveau", 10L, max = 1),
        )
        assertEquals(
            listOf(RecentItem("/d", 4L), RecentItem("/a", 1L), RecentItem("/b", 2L)),
            mergeRecent(existing, "/d", 4L, max = 3),
        )
    }

    @Test
    fun remapRecentsKeepsTimestampsAndUntouchedPaths() {
        val items = listOf(
            RecentItem("/a/b", 1L),
            RecentItem("/a/b/c", 2L),
            RecentItem("/a/bc", 3L),
        )
        assertEquals(
            listOf(RecentItem("/z", 1L), RecentItem("/z/c", 2L), RecentItem("/a/bc", 3L)),
            remapRecents(items, "/a/b", "/z"),
        )
    }

    @Test
    fun remapRecentsWithoutMatchReturnsSameItems() {
        val items = listOf(RecentItem("/x", 1L), RecentItem("/y", 2L))
        assertEquals(items, remapRecents(items, "/a", "/b"))
    }

    @Test
    fun remapRecentsDeduplicatesRemappedPathKeepingMostRecent() {
        val items = listOf(
            RecentItem("/a/ancien.txt", 5L),
            RecentItem("/b/nouveau.txt", 9L),
            RecentItem("/b/autre.txt", 2L),
        )
        assertEquals(
            listOf(RecentItem("/b/nouveau.txt", 9L), RecentItem("/b/autre.txt", 2L)),
            remapRecents(items, "/a/ancien.txt", "/b/nouveau.txt"),
        )

        // Si l'entrée remappée est la plus récente, c'est elle qui est conservée.
        val newer = listOf(
            RecentItem("/a/ancien.txt", 12L),
            RecentItem("/b/nouveau.txt", 4L),
        )
        assertEquals(
            listOf(RecentItem("/b/nouveau.txt", 12L)),
            remapRecents(newer, "/a/ancien.txt", "/b/nouveau.txt"),
        )
    }
}
