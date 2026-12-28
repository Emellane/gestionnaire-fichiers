package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.ui.EntryAdapter
import fr.gestionnaire.fichiers.ui.EntryRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Adaptateur de liste : cohérence du mode sélection quand les lignes sont remplacées. */
@RunWith(RobolectricTestRunner::class)
class EntryAdapterTest {

    private fun row(name: String) =
        EntryRow.browser(FileEntry("/x/$name", name, 1L, 1L, false))

    @Test
    fun submitWithoutKeepingSelectionExitsSelectionMode() {
        val adapter = EntryAdapter(RuntimeEnvironment.getApplication())
        val a = row("a.txt")
        val b = row("b.txt")
        adapter.submit(listOf(a, b))
        adapter.selectionMode = true
        adapter.selected.add(a.path)

        adapter.submit(emptyList(), keepSelection = false)

        assertFalse("Le mode sélection doit être quitté avec la sélection", adapter.selectionMode)
        assertTrue(adapter.selected.isEmpty())
        assertEquals(0, adapter.count)
    }

    @Test
    fun submitKeepingSelectionDropsMissingRowsAndExitsWhenNothingRemains() {
        val adapter = EntryAdapter(RuntimeEnvironment.getApplication())
        val a = row("a.txt")
        val b = row("b.txt")
        adapter.submit(listOf(a, b))
        adapter.selectionMode = true
        adapter.selected.add(a.path)
        adapter.selected.add(b.path)

        adapter.submit(listOf(a), keepSelection = true)
        assertTrue(adapter.selectionMode)
        assertEquals(setOf(a.path), adapter.selected)

        adapter.submit(listOf(row("c.txt")), keepSelection = true)
        assertFalse("Sans élément sélectionné valide, le mode sélection s'arrête", adapter.selectionMode)
        assertTrue(adapter.selected.isEmpty())
    }
}
