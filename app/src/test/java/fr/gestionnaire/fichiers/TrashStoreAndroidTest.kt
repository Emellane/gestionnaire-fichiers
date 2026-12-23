package fr.gestionnaire.fichiers

import android.content.Context
import fr.gestionnaire.fichiers.core.FileOps
import fr.gestionnaire.fichiers.core.TrashStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Façade Android de la corbeille : dossier privé, déplacement, restauration et purge. */
@RunWith(RobolectricTestRunner::class)
class TrashStoreAndroidTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        FileOps.deleteRecursive(File(context.filesDir, "trash"))
    }

    private fun source(relative: String, content: String): File =
        File(File(context.cacheDir, "sources"), relative).apply {
            parentFile?.mkdirs()
            writeText(content)
        }

    @Test
    fun dataDirIsInsidePrivateFilesDir() {
        val dataDir = TrashStore.dataDir(context)
        assertEquals(File(File(context.filesDir, "trash"), "data").absolutePath, dataDir.absolutePath)
        assertFalse(dataDir.exists())
        assertTrue(TrashStore.list(context, now = 10L).isEmpty())
    }

    @Test
    fun moveListRestoreAndDeleteThroughContext() {
        val a = source("docs/lettre.txt", "bonjour")
        val folder = File(context.cacheDir, "sources/photos").apply { mkdirs() }
        File(folder, "a.jpg").writeText("image")
        val notes = source("notes.txt", "note")

        // La façade utilise l'horloge réelle pour la purge ; on reste dans la fenêtre de 30 jours.
        val t0 = System.currentTimeMillis()
        val moved = TrashStore.moveToTrash(context, listOf(a, folder, notes), now = t0)
        assertEquals(3, moved)
        assertFalse(a.exists())
        assertFalse(folder.exists())
        assertFalse(notes.exists())

        val entries = TrashStore.list(context, now = t0)
        assertEquals(setOf("lettre.txt", "photos", "notes.txt"), entries.map { it.name }.toSet())
        val letter = entries.first { it.name == "lettre.txt" }
        val photos = entries.first { it.name == "photos" }
        val note = entries.first { it.name == "notes.txt" }

        val storedLetter = TrashStore.storedFile(context, letter)
        assertTrue(storedLetter.isFile)
        assertTrue(storedLetter.absolutePath.startsWith(TrashStore.dataDir(context).absolutePath))
        assertEquals("bonjour", storedLetter.readText())
        assertTrue(File(TrashStore.storedFile(context, photos), "a.jpg").isFile)

        // Restauration avec conflit : l'élément d'origine n'est jamais écrasé.
        folder.mkdirs()
        File(folder, "nouveau.jpg").writeText("nouveau")
        val restored = TrashStore.restore(context, photos)
        assertNotNull(restored)
        val conflict = File(folder.parentFile, "photos (1)")
        assertEquals(conflict.absolutePath, restored!!.absolutePath)
        assertEquals("image", File(restored, "a.jpg").readText())
        assertEquals("nouveau", File(folder, "nouveau.jpg").readText())

        TrashStore.deletePermanently(context, letter)
        assertEquals(listOf(note), TrashStore.list(context, now = t0 + 2_000L))
        assertFalse(storedLetter.exists())
        // Supprimer ou restaurer une entrée déjà retirée est sans effet.
        TrashStore.deletePermanently(context, letter)
        assertNull(TrashStore.restore(context, letter))
        assertEquals(listOf(note), TrashStore.list(context, now = t0 + 2_000L))

        TrashStore.empty(context)
        assertTrue(TrashStore.list(context, now = t0 + 2_000L).isEmpty())
        assertEquals(0, TrashStore.dataDir(context).listFiles()?.size ?: 0)
        assertEquals("[]", File(File(context.filesDir, "trash"), "index.json").readText())
    }

    @Test
    fun restorePutsFileBackAtOriginalPath() {
        val f = source("docs/lettre.txt", "bonjour")
        val t0 = System.currentTimeMillis()
        assertEquals(1, TrashStore.moveToTrash(context, listOf(f), now = t0))
        val entry = TrashStore.list(context, now = t0).single()
        assertTrue(TrashStore.dataDir(context).exists())

        val restored = TrashStore.restore(context, entry)
        assertNotNull(restored)
        assertEquals(f.absolutePath, restored!!.absolutePath)
        assertEquals("bonjour", restored.readText())
        assertTrue(TrashStore.list(context, now = t0 + 100L).isEmpty())
    }

    @Test
    fun expiredEntriesArePurgedAfterThirtyDays() {
        val day = 24L * 60L * 60L * 1000L
        val t0 = 1_600_000_000_000L
        val old = source("ancien.txt", "ancien")
        TrashStore.moveToTrash(context, listOf(old), now = t0)
        val entry = TrashStore.list(context, now = t0).single()
        val storedDir = File(TrashStore.dataDir(context), entry.id)
        assertTrue(storedDir.exists())

        assertEquals(1, TrashStore.list(context, now = t0 + 30L * day - 1L).size)
        assertTrue(TrashStore.list(context, now = t0 + 30L * day).isEmpty())
        assertFalse(storedDir.exists())
    }
}
