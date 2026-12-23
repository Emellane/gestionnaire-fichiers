package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.model.CategoryKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Caractérisation du codec d'écran (encodeDest / decodeDest). */
class DestCodecTest {

    private fun roundTrip(d: Dest) {
        assertEquals(d, decodeDest(encodeDest(d)))
    }

    @Test
    fun roundTripsEveryDestination() {
        roundTrip(Dest.Recents)
        roundTrip(Dest.Analysis)
        roundTrip(Dest.Duplicates)
        roundTrip(Dest.Settings)
        for (tab in 0..3) roundTrip(Dest.Tab(tab))
        roundTrip(Dest.Browser("/stockage/emulated/0/Download"))
        roundTrip(Dest.Browser("/stockage/été/文档"))
        for (key in CategoryKey.values()) roundTrip(Dest.Category(key))
        roundTrip(Dest.Search(null, "facture"))
        roundTrip(Dest.Search("/stockage/emulated/0/Documents", "facture 2026"))
        roundTrip(Dest.ZipViewer("/stockage/emulated/0/archive.zip"))
        roundTrip(Dest.ZipViewer("/stockage/été/archive été.zip"))
    }

    @Test
    fun tabIndexIsClampedOnDecode() {
        assertEquals(Dest.Tab(3), decodeDest("t:99"))
        assertEquals(Dest.Tab(0), decodeDest("t:-4"))
        assertEquals(Dest.Tab(2), decodeDest("t:2"))
        assertNull(decodeDest("t:"))
        assertNull(decodeDest("t:abc"))
        assertNull(decodeDest("t:2x"))
    }

    @Test
    fun blankPathsAreRejected() {
        assertNull(decodeDest("b:"))
        assertNull(decodeDest("z:"))
        assertEquals(Dest.Browser("/z:"), decodeDest("b:/z:"))
        assertEquals(Dest.ZipViewer("a:b"), decodeDest("z:a:b"))
    }

    @Test
    fun categoriesRoundTripAndUnknownIsRejected() {
        for (key in CategoryKey.values()) {
            assertEquals(Dest.Category(key), decodeDest("c:${key.name}"))
        }
        assertNull(decodeDest("c:INCONNU"))
        assertNull(decodeDest("c:"))
        assertNull(decodeDest("c:images"))
    }

    @Test
    fun searchKeepsScopeAndColonsInQuery() {
        roundTrip(Dest.Search(null, ""))
        roundTrip(Dest.Search("/a", "x:y"))

        assertEquals(Dest.Search(null, "facture"), decodeDest("s:-:facture"))
        assertEquals(Dest.Search(null, ""), decodeDest("s:-:"))
        assertEquals(Dest.Search("a", "b"), decodeDest("s:a:b"))
        assertEquals(Dest.Search(null, "x:y"), decodeDest("s:-:x:y"))

        assertNull(decodeDest("s:"))
        assertNull(decodeDest("s:-"))
        assertNull(decodeDest("s"))
    }

    @Test
    fun singleLetterDestinations() {
        assertEquals(Dest.Recents, decodeDest("r"))
        assertEquals(Dest.Analysis, decodeDest("a"))
        assertEquals(Dest.Duplicates, decodeDest("d"))
        assertEquals(Dest.Settings, decodeDest("p"))
        // Un préfixe inconnu ou un texte plus long n'est pas accepté.
        assertNull(decodeDest("r2"))
        assertNull(decodeDest("rp"))
        assertNull(decodeDest("R"))
    }

    @Test
    fun unknownTruncatedOrEmptyInputGivesNull() {
        for (raw in listOf("", " ", "x", "q:1", "tab:1", ":t:1", "t", "b", "c", "z")) {
            assertNull("« $raw » devrait être rejeté", decodeDest(raw))
        }
    }
}
