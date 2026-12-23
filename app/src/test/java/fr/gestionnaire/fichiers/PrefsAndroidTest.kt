package fr.gestionnaire.fichiers

import android.content.Context
import android.os.Looper
import fr.gestionnaire.fichiers.core.Prefs
import fr.gestionnaire.fichiers.core.RecentItem
import fr.gestionnaire.fichiers.core.SORT_DEFAULTS_VERSION
import fr.gestionnaire.fichiers.core.parseFavorites
import fr.gestionnaire.fichiers.model.SortMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Préférences Android réelles (SharedPreferences) : persistance, migration et remappage. */
@RunWith(RobolectricTestRunner::class)
class PrefsAndroidTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        raw().edit().clear().commit()
    }

    private fun raw() = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun writeRaw(key: String, value: Any?) {
        val editor = raw().edit()
        when (value) {
            null -> editor.remove(key)
            is String -> editor.putString(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            else -> error("type inattendu")
        }
        editor.commit()
    }

    @Test
    fun defaultsOnFreshInstall() {
        assertFalse(Prefs.showHidden(context))
        assertFalse(Prefs.gridView(context))
        assertEquals(SortMode.DATE, Prefs.sortMode(context))
        assertFalse(Prefs.sortAscending(context))
        assertTrue(Prefs.favorites(context).isEmpty())
        assertTrue(Prefs.recents(context).isEmpty())
        // Une installation neuve est immédiatement marquée à la version courante.
        assertEquals(SORT_DEFAULTS_VERSION, raw().getInt("sort_version", -1))
    }

    @Test
    fun displayFlagsPersistInSharedPreferences() {
        Prefs.setShowHidden(context, true)
        Prefs.setGridView(context, true)
        assertTrue(Prefs.showHidden(context))
        assertTrue(Prefs.gridView(context))
        assertTrue(raw().getBoolean("show_hidden", false))
        assertTrue(raw().getBoolean("grid_view", false))

        Prefs.setShowHidden(context, false)
        Prefs.setGridView(context, false)
        assertFalse(Prefs.showHidden(context))
        assertFalse(Prefs.gridView(context))
    }

    @Test
    fun legacySortIsMigratedOnceToDateDescendingAndWrittenBack() {
        writeRaw("sort_mode", "NAME")
        writeRaw("sort_asc", true)
        writeRaw("sort_version", 1)

        assertEquals(SortMode.DATE, Prefs.sortMode(context))
        assertFalse(Prefs.sortAscending(context))
        assertEquals("DATE", raw().getString("sort_mode", null))
        assertFalse(raw().getBoolean("sort_asc", true))
        assertEquals(SORT_DEFAULTS_VERSION, raw().getInt("sort_version", -1))

        // Un choix explicite effectué après migration n'est plus écrasé.
        Prefs.setSort(context, SortMode.SIZE, true)
        assertEquals(SortMode.SIZE, Prefs.sortMode(context))
        assertTrue(Prefs.sortAscending(context))
        assertEquals("SIZE", raw().getString("sort_mode", null))
        assertTrue(raw().getBoolean("sort_asc", false))
        assertEquals(SORT_DEFAULTS_VERSION, raw().getInt("sort_version", -1))
    }

    @Test
    fun corruptSortValuesFallBackToDateWithoutCrash() {
        writeRaw("sort_mode", "MODE_INCONNU")
        writeRaw("sort_asc", true)
        writeRaw("sort_version", SORT_DEFAULTS_VERSION)
        assertEquals(SortMode.DATE, Prefs.sortMode(context))
        // Le sens choisi par l'utilisateur est conservé quand le mode est illisible.
        assertTrue(Prefs.sortAscending(context))

        // Version courante : la valeur invalide n'est pas réécrite, mais le tri reste sûr.
        assertEquals("MODE_INCONNU", raw().getString("sort_mode", null))
        assertTrue(raw().getBoolean("sort_asc", false))
    }

    @Test
    fun favoritesAddRemoveWithoutDuplicatesAndPersist() {
        Prefs.addFavorites(context, listOf("/stockage/a", "/stockage/b", "/stockage/a"))
        assertEquals(listOf("/stockage/a", "/stockage/b"), Prefs.favorites(context))

        Prefs.addFavorites(context, listOf("/stockage/b", "/stockage/c"))
        assertEquals(listOf("/stockage/a", "/stockage/b", "/stockage/c"), Prefs.favorites(context))

        val left = Prefs.removeFavorites(context, listOf("/stockage/a", "/stockage/absent"))
        assertEquals(listOf("/stockage/b", "/stockage/c"), left)
        assertEquals(left, Prefs.favorites(context))

        // Une valeur corrompue est lue comme une liste vide, puis remplacée proprement.
        writeRaw("favorites", "pas du json")
        assertTrue(Prefs.favorites(context).isEmpty())
        Prefs.addFavorites(context, listOf("/stockage/d"))
        assertEquals(listOf("/stockage/d"), Prefs.favorites(context))
    }

    @Test
    fun recentsAreCappedAtThirtyAndMoveToFront() {
        for (i in 0 until 35) Prefs.addRecent(context, "/stockage/f$i.txt", now = 1_000L + i)

        val recents = Prefs.recents(context)
        assertEquals(Prefs.MAX_RECENTS, recents.size)
        assertEquals("/stockage/f34.txt", recents.first().path)
        assertEquals(1_034L, recents.first().openedAt)
        assertEquals("/stockage/f5.txt", recents.last().path)

        val moved = Prefs.addRecent(context, "/stockage/f20.txt", now = 9_999L)
        assertEquals(Prefs.MAX_RECENTS, moved.size)
        assertEquals(RecentItem("/stockage/f20.txt", 9_999L), moved.first())
        assertEquals("/stockage/f20.txt", Prefs.recents(context).first().path)
        assertEquals("/stockage/f20.txt", Prefs.recents(context).map { it.path }.distinct().single { it == "/stockage/f20.txt" })
        assertEquals(30, Prefs.recents(context).size)
        assertEquals("/stockage/f5.txt", Prefs.recents(context).last().path)
    }

    @Test
    fun clearRecentsLeavesFavoritesAndSortIntact() {
        Prefs.addFavorites(context, listOf("/stockage/a"))
        Prefs.addRecent(context, "/stockage/a", now = 10L)
        Prefs.setSort(context, SortMode.NAME, false)

        Prefs.clearRecents(context)

        assertTrue(Prefs.recents(context).isEmpty())
        assertEquals(listOf("/stockage/a"), Prefs.favorites(context))
        assertEquals(SortMode.NAME, Prefs.sortMode(context))
        assertFalse(Prefs.sortAscending(context))
    }

    @Test
    fun replacePathRewritesFavoritesAndRecentsWithDescendants() {
        Prefs.addFavorites(context, listOf("/stockage/Docs", "/stockage/Docs/sous", "/stockage/Docs2", "/stockage/Photos"))
        Prefs.addRecent(context, "/stockage/Docs", now = 1L)
        Prefs.addRecent(context, "/stockage/Docs2", now = 2L)
        Prefs.addRecent(context, "/stockage/Docs/sous/a.txt", now = 3L)
        Prefs.addRecent(context, "/stockage/Docs/b.txt", now = 4L)

        Prefs.replacePath(context, "/stockage/Docs", "/stockage/Archives")

        assertEquals(
            listOf("/stockage/Archives", "/stockage/Archives/sous", "/stockage/Docs2", "/stockage/Photos"),
            Prefs.favorites(context),
        )
        val recents = Prefs.recents(context)
        assertEquals(4, recents.size)
        assertEquals(
            listOf("/stockage/Archives/b.txt", "/stockage/Archives/sous/a.txt", "/stockage/Docs2", "/stockage/Archives"),
            recents.map { it.path },
        )
        // Les dates d'ouverture sont conservées, dans l'ordre d'origine.
        assertEquals(listOf(4L, 3L, 2L, 1L), recents.map { it.openedAt })

        // Un remappage sans correspondance ne modifie rien.
        Prefs.replacePath(context, "/stockage/Ailleurs", "/stockage/X")
        assertEquals(recents, Prefs.recents(context))
        assertEquals(
            listOf("/stockage/Archives", "/stockage/Archives/sous", "/stockage/Docs2", "/stockage/Photos"),
            Prefs.favorites(context),
        )
    }

    @Test
    fun cacheReflectsEveryPrefsMutationImmediatelyAndInSharedPreferences() {
        // Initialise le cache sur les valeurs par défaut.
        assertFalse(Prefs.showHidden(context))
        assertFalse(Prefs.gridView(context))
        assertEquals(SortMode.DATE, Prefs.sortMode(context))
        assertFalse(Prefs.sortAscending(context))
        assertTrue(Prefs.favorites(context).isEmpty())
        assertTrue(Prefs.recents(context).isEmpty())

        Prefs.setShowHidden(context, true)
        assertTrue(Prefs.showHidden(context))
        assertTrue(raw().getBoolean("show_hidden", false))
        Prefs.setGridView(context, true)
        assertTrue(Prefs.gridView(context))
        assertTrue(raw().getBoolean("grid_view", false))
        Prefs.setShowHidden(context, false)
        Prefs.setGridView(context, false)
        assertFalse(Prefs.showHidden(context))
        assertFalse(Prefs.gridView(context))

        Prefs.setSort(context, SortMode.SIZE, true)
        val sort = Prefs.sortResolved(context)
        assertEquals(SortMode.SIZE, sort.mode)
        assertTrue(sort.ascending)
        assertEquals(SORT_DEFAULTS_VERSION, sort.version)
        assertFalse(sort.migrated)
        assertEquals(SortMode.SIZE, Prefs.sortMode(context))
        assertTrue(Prefs.sortAscending(context))
        assertEquals("SIZE", raw().getString("sort_mode", null))
        assertTrue(raw().getBoolean("sort_asc", false))

        val added = Prefs.addFavorites(context, listOf("/stockage/a", "/stockage/b"))
        assertEquals(added, Prefs.favorites(context))
        assertEquals(listOf("/stockage/a", "/stockage/b"), Prefs.favorites(context))
        val left = Prefs.removeFavorites(context, listOf("/stockage/a", "/stockage/absent"))
        assertEquals(listOf("/stockage/b"), left)
        assertEquals(listOf("/stockage/b"), Prefs.favorites(context))

        val recents = Prefs.addRecent(context, "/stockage/b", now = 42L)
        assertEquals(recents, Prefs.recents(context))
        assertEquals(listOf(RecentItem("/stockage/b", 42L)), Prefs.recents(context))

        Prefs.replacePath(context, "/stockage/b", "/stockage/c")
        assertEquals(listOf("/stockage/c"), Prefs.favorites(context))
        assertEquals(listOf(RecentItem("/stockage/c", 42L)), Prefs.recents(context))

        Prefs.clearRecents(context)
        assertTrue(Prefs.recents(context).isEmpty())
        assertEquals(listOf("/stockage/c"), Prefs.favorites(context))
        // Le cache reste aligné sur la persistance réelle.
        assertEquals(listOf("/stockage/c"), parseFavorites(raw().getString("favorites", null)))
        assertFalse(raw().contains("recents"))
    }

    @Test
    fun rawSharedPreferencesWritesAndClearKeepCacheConsistent() {
        // Peuple d'abord le cache via Prefs.
        Prefs.setShowHidden(context, true)
        Prefs.setGridView(context, true)
        Prefs.setSort(context, SortMode.NAME, false)
        Prefs.addFavorites(context, listOf("/stockage/avant"))
        Prefs.addRecent(context, "/stockage/avant", now = 5L)
        assertTrue(Prefs.showHidden(context))
        assertTrue(Prefs.gridView(context))

        // Modification directe des SharedPreferences (sans passer par Prefs).
        writeRaw("show_hidden", false)
        writeRaw("grid_view", false)
        writeRaw("sort_mode", "SIZE")
        writeRaw("sort_asc", true)
        writeRaw("sort_version", SORT_DEFAULTS_VERSION)
        writeRaw("favorites", "[\"/stockage/x\",\"/stockage/y\"]")
        writeRaw("recents", "[{\"p\":\"/stockage/x\",\"t\":7}]")
        idleMain()

        assertFalse(Prefs.showHidden(context))
        assertFalse(Prefs.gridView(context))
        val sort = Prefs.sortResolved(context)
        assertEquals(SortMode.SIZE, sort.mode)
        assertTrue(sort.ascending)
        assertEquals(listOf("/stockage/x", "/stockage/y"), Prefs.favorites(context))
        assertEquals(listOf(RecentItem("/stockage/x", 7L)), Prefs.recents(context))

        // Valeur corrompue : le cache se vide comme le ferait une lecture disque.
        writeRaw("favorites", "pas du json")
        idleMain()
        assertTrue(Prefs.favorites(context).isEmpty())

        // Suppression d'une clé isolée.
        writeRaw("show_hidden", null)
        idleMain()
        assertFalse(Prefs.showHidden(context))

        // Effacement complet (commit) : tous les caches reviennent aux valeurs par défaut.
        raw().edit().clear().commit()
        idleMain()
        assertFalse(Prefs.showHidden(context))
        assertFalse(Prefs.gridView(context))
        val reset = Prefs.sortResolved(context)
        assertEquals(SortMode.DATE, reset.mode)
        assertFalse(reset.ascending)
        assertTrue(Prefs.favorites(context).isEmpty())
        assertTrue(Prefs.recents(context).isEmpty())
        // La migration des valeurs par défaut a été réécrite après l'effacement.
        assertEquals(SORT_DEFAULTS_VERSION, raw().getInt("sort_version", -1))

        // Une écriture Prefs postérieure reste cohérente avec le cache et le disque.
        Prefs.addFavorites(context, listOf("/stockage/apres"))
        assertEquals(listOf("/stockage/apres"), Prefs.favorites(context))
        assertEquals(listOf("/stockage/apres"), parseFavorites(raw().getString("favorites", null)))
    }

    private fun idleMain() {
        shadowOf(Looper.getMainLooper()).idle()
    }
}
