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
    fun searchKeepsColonsAndPercentsInScopeDirAndQuery() {
        roundTrip(Dest.Search("/stockage/a:b", "facture"))
        roundTrip(Dest.Search("/stockage/a:b/c:d", "facture:2026:01"))
        roundTrip(Dest.Search("/stockage/100%", "50%:ok"))
        roundTrip(Dest.Search("/stockage/%3A", "%25:%3A"))
        // Un dossier de portée vide est normalisé en null (recherche globale), comme dans l'application.
        assertEquals(Dest.Search(null, ""), decodeDest(encodeDest(Dest.Search("", ""))))
        roundTrip(Dest.Search(null, ""))

        // Le nouveau format échappe le séparateur dans le dossier de portée et la requête.
        assertEquals("s2:/a%3Ab:x%3Ay%2525", encodeDest(Dest.Search("/a:b", "x:y%25")))
        assertEquals(Dest.Search("/a:b", "x:y%25"), decodeDest("s2:/a%3Ab:x%3Ay%2525"))
        assertEquals(Dest.Search("/stockage/été/文档", "a:b"), decodeDest(encodeDest(Dest.Search("/stockage/été/文档", "a:b"))))
        assertEquals(Dest.Search(null, ""), decodeDest("s2::"))
        assertEquals(Dest.Search("-", ""), decodeDest("s2:-:"))
        // Un pourcentage non produit par l'encodage est conservé tel quel.
        assertEquals(Dest.Search("/a", "%41"), decodeDest("s2:/a:%41"))
        assertNull(decodeDest("s2:"))
        assertNull(decodeDest("s2:/a"))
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
