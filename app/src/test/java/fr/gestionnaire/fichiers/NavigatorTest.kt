package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.model.CategoryKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Comportement de la pile de navigation pure (écran courant, historique, retours, remappage). */
class NavigatorTest {

    @Test
    fun startsOnHomeWithEmptyHistory() {
        val nav = Navigator()
        assertEquals(Dest.Tab(TAB_HOME), nav.current)
        assertFalse(nav.canGoBack)
        assertTrue(nav.stackSnapshot().isEmpty())
        assertEquals(emptyList<String>(), nav.saveStack())
    }

    @Test
    fun backOnHomeWithoutHistoryAsksToFinish() {
        val nav = Navigator()
        assertEquals(BackOutcome.FINISH, nav.back())
        assertEquals(Dest.Tab(TAB_HOME), nav.current)
        assertEquals(BackOutcome.FINISH, nav.back())
    }

    @Test
    fun navigatePushesPreviousScreenAndBackPopsIt() {
        val nav = Navigator()
        val browser = Dest.Browser("/stockage/emulated/0/Documents")
        val category = Dest.Category(CategoryKey.IMAGES)
        val analysis = Dest.Analysis

        nav.navigate(browser)
        assertEquals(browser, nav.current)
        assertTrue(nav.canGoBack)
        assertEquals(listOf<Dest>(Dest.Tab(TAB_HOME)), nav.stackSnapshot())

        nav.navigate(category)
        nav.navigate(analysis)
        assertEquals(listOf(Dest.Tab(TAB_HOME), browser, category), nav.stackSnapshot())
        assertEquals(listOf("t:0", encodeDest(browser), encodeDest(category)), nav.saveStack())

        assertEquals(BackOutcome.POP, nav.back())
        assertEquals(category, nav.current)
        assertEquals(BackOutcome.POP, nav.back())
        assertEquals(browser, nav.current)
        assertEquals(BackOutcome.POP, nav.back())
        assertEquals(Dest.Tab(TAB_HOME), nav.current)
        assertFalse(nav.canGoBack)
        assertEquals(BackOutcome.FINISH, nav.back())
    }

    @Test
    fun backFromAnyNonHomeScreenWithoutHistoryReturnsHome() {
        val screens = listOf(
            Dest.Tab(TAB_FAVORITES),
            Dest.Tab(TAB_STORAGE),
            Dest.Tab(TAB_TRASH),
            Dest.Browser("/stockage/emulated/0"),
            Dest.Category(CategoryKey.DOCUMENTS),
            Dest.Search(null, "facture"),
            Dest.ZipViewer("/stockage/emulated/0/a.zip"),
            Dest.Recents,
            Dest.Analysis,
            Dest.Duplicates,
            Dest.Settings,
        )
        for (screen in screens) {
            val nav = Navigator(screen)
            assertFalse(nav.canGoBack)
            assertEquals("retour depuis $screen", BackOutcome.HOME, nav.back())
            assertEquals(Dest.Tab(TAB_HOME), nav.current)
            assertFalse(nav.canGoBack)
            assertEquals(BackOutcome.FINISH, nav.back())
        }
    }

    @Test
    fun switchTabClearsHistory() {
        val nav = Navigator()
        nav.navigate(Dest.Browser("/stockage/emulated/0/Download"))
        nav.navigate(Dest.Analysis)

        nav.switchTab(TAB_TRASH)
        assertEquals(Dest.Tab(TAB_TRASH), nav.current)
        assertFalse(nav.canGoBack)
        assertEquals(emptyList<String>(), nav.saveStack())

        // Depuis un onglet non-Accueil sans historique, Retour revient à l'Accueil.
        assertEquals(BackOutcome.HOME, nav.back())
        assertEquals(Dest.Tab(TAB_HOME), nav.current)
        assertEquals(BackOutcome.FINISH, nav.back())
    }

    @Test
    fun replaceChangesCurrentScreenWithoutTouchingHistory() {
        val nav = Navigator()
        nav.navigate(Dest.Search(null, "a"))
        nav.navigate(Dest.Search(null, "ab"))

        val before = nav.stackSnapshot()
        nav.replace(Dest.Search(null, "abc"))
        assertEquals(Dest.Search(null, "abc"), nav.current)
        assertEquals(before, nav.stackSnapshot())

        assertEquals(BackOutcome.POP, nav.back())
        assertEquals(Dest.Search(null, "a"), nav.current)
        assertEquals(BackOutcome.POP, nav.back())
        assertEquals(Dest.Tab(TAB_HOME), nav.current)
    }

    @Test
    fun restoreAppliesSavedScreenAndHistory() {
        val nav = Navigator()
        val stack = listOf("t:0", "b:/stockage/emulated/0", "c:${CategoryKey.AUDIO.name}", "s:-:facture", "r")
        nav.restore("d", stack)

        assertEquals(Dest.Duplicates, nav.current)
        assertEquals(
            listOf(
                Dest.Tab(TAB_HOME),
                Dest.Browser("/stockage/emulated/0"),
                Dest.Category(CategoryKey.AUDIO),
                Dest.Search(null, "facture"),
                Dest.Recents,
            ),
            nav.stackSnapshot(),
        )
        // L'ancienne pile « s:-:facture » reste relue ; elle est réécrite au format courant « s2: ».
        assertEquals(
            listOf("t:0", "b:/stockage/emulated/0", "c:${CategoryKey.AUDIO.name}", "s2::facture", "r"),
            nav.saveStack(),
        )
    }

    @Test
    fun restoreIgnoresInvalidSavedValues() {
        val nav = Navigator(Dest.Settings)
        nav.navigate(Dest.Analysis)
        val before = nav.current
        val beforeStack = nav.stackSnapshot()

        // Valeurs nulles : rien n'est modifié.
        nav.restore(null, null)
        assertEquals(before, nav.current)
        assertEquals(beforeStack, nav.stackSnapshot())

        // Écran et entrées invalides : seules les entrées valides sont conservées.
        nav.restore("inconnu", listOf("b:/ok", "???", "c:PAS_UNE_CLE", "s:", "t:99"))
        assertEquals(before, nav.current)
        assertEquals(listOf(Dest.Browser("/ok"), Dest.Tab(TAB_TRASH)), nav.stackSnapshot())

        // Une pile fournie remplace entièrement l'ancienne, même vide.
        nav.restore("t:2", emptyList())
        assertEquals(Dest.Tab(TAB_STORAGE), nav.current)
        assertFalse(nav.canGoBack)
    }

    @Test
    fun remapPathsRewritesCurrentScreenAndHistory() {
        val nav = Navigator(Dest.Browser("/data/Docs/sous"))
        nav.navigate(Dest.Search("/data/Docs", "rapport"))
        nav.navigate(Dest.ZipViewer("/data/Docs/archive.zip"))
        nav.navigate(Dest.Category(CategoryKey.DOCUMENTS))

        nav.remapPaths("/data/Docs", "/data/Archives")

        assertEquals(Dest.Category(CategoryKey.DOCUMENTS), nav.current)
        assertEquals(
            listOf(
                Dest.Browser("/data/Archives/sous"),
                Dest.Search("/data/Archives", "rapport"),
                Dest.ZipViewer("/data/Archives/archive.zip"),
            ),
            nav.stackSnapshot(),
        )
    }

    @Test
    fun remapPathsUpdatesCurrentBrowserAndLeavesOtherDestinationsAlone() {
        val nav = Navigator(Dest.Browser("/data/Docs/sous"))
        nav.navigate(Dest.Recents)
        nav.replace(Dest.Browser("/data/Docs"))
        nav.remapPaths("/data/Docs", "/data/Docs2")

        assertEquals(Dest.Browser("/data/Docs2"), nav.current)
        assertEquals(listOf<Dest>(Dest.Browser("/data/Docs2/sous")), nav.stackSnapshot())

        // Un écran non porteur de chemin n'est pas modifié.
        nav.replace(Dest.Duplicates)
        nav.remapPaths("/data/Docs", "/data/Ailleurs")
        assertEquals(Dest.Duplicates, nav.current)
        assertEquals(listOf<Dest>(Dest.Browser("/data/Docs2/sous")), nav.stackSnapshot())
    }

    @Test
    fun remapSearchWithoutScopeKeepsNullScope() {
        val nav = Navigator(Dest.Search(null, "facture"))
        nav.remapPaths("/a", "/b")
        assertEquals(Dest.Search(null, "facture"), nav.current)
    }

    @Test
    fun restoredTabIndexIsClampedByCodec() {
        val nav = Navigator()
        nav.restore("t:99", listOf("t:-3", "t:2"))
        assertEquals(Dest.Tab(TAB_TRASH), nav.current)
        assertEquals(listOf(Dest.Tab(TAB_HOME), Dest.Tab(TAB_STORAGE)), nav.stackSnapshot())
    }
}
