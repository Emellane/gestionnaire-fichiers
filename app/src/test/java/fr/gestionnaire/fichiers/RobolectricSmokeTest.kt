package fr.gestionnaire.fichiers

import android.content.Context
import fr.gestionnaire.fichiers.core.Prefs
import fr.gestionnaire.fichiers.model.SortMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Amorçage Robolectric + préférences Android réelles. */
@RunWith(RobolectricTestRunner::class)
class RobolectricSmokeTest {

    @Test
    fun applicationContextProvidesSharedPreferences() {
        val context: Context = RuntimeEnvironment.getApplication()
        assertEquals(SortMode.DATE, Prefs.sortMode(context))
        assertFalse(Prefs.sortAscending(context))
        Prefs.setSort(context, SortMode.NAME, true)
        assertEquals(SortMode.NAME, Prefs.sortMode(context))
        assertTrue(Prefs.sortAscending(context))
    }
}
