package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.core.FileOps
import fr.gestionnaire.fichiers.core.TrashFiles
import fr.gestionnaire.fichiers.core.TrashPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Comportement de la corbeille sur un dossier temporaire (sans Android). */
class TrashFilesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val trashDir: File get() = File(tmp.root, "trash")
    private val dataDir: File get() = File(trashDir, "data")
    private val indexFile: File get() = File(trashDir, "index.json")
    private val trash: TrashFiles get() = TrashFiles(trashDir)

    private fun file(path: String, content: String): File =
        File(tmp.root, path).apply {
            parentFile?.mkdirs()
            writeText(content)
        }

    @Test
    fun movesFileAndFolderThenListsThem() {
        val f = file("docs/lettre.txt", "bonjour")
        val folder = File(tmp.root, "photos").apply { mkdirs() }
        File(folder, "a.jpg").writeText("12345")

        val count = trash.moveToTrash(listOf(f, folder), now = 1_000L)
        assertEquals(2, count)
        assertFalse(f.exists())
        assertFalse(folder.exists())

        val entries = trash.list(1_000L)
        assertEquals(setOf("lettre.txt", "photos"), entries.map { it.name }.toSet())
        val letter = entries.first { it.name == "lettre.txt" }
        assertEquals(f.path, letter.originalPath)
        assertFalse(letter.isDir)
        assertEquals(7L, letter.size)
        val photos = entries.first { it.name == "photos" }
        assertTrue(photos.isDir)
        assertEquals(1_000L, photos.deletedAt)
        assertEquals("bonjour", trash.storedFile(letter).readText())
        assertTrue(trash.storedFile(photos).isDirectory)
        assertTrue(File(trash.storedFile(photos), "a.jpg").isFile)
    }

    @Test
    fun listIsNewestFirstAndPersistsAcrossInstances() {
        val a = file("a.txt", "a")
        val b = file("b.txt", "b")
        trash.moveToTrash(listOf(a), now = 100L)
        trash.moveToTrash(listOf(b), now = 200L)

        val entries = TrashFiles(trashDir).list(250L)
        assertEquals(listOf("b.txt", "a.txt"), entries.map { it.name })
        assertEquals(listOf(200L, 100L), entries.map { it.deletedAt })
    }

    @Test
    fun childOfSelectedFolderIsIgnored() {
        val folder = File(tmp.root, "dossier").apply { mkdirs() }
        val child = File(folder, "enfant.txt").apply { writeText("x") }
        val other = File(folder, "sous").apply { mkdirs() }
        val grandChild = File(other, "profond.txt").apply { writeText("y") }

        // Peu importe l'ordre de sélection, seul le dossier ancêtre est déplacé.
        val moved = trash.moveToTrash(listOf(grandChild, folder, child), now = 500L)
        assertEquals(1, moved)
        val entries = trash.list(500L)
        assertEquals(1, entries.size)
        assertEquals("dossier", entries[0].name)
        assertFalse(folder.exists())
        assertTrue(File(trash.storedFile(entries[0]), "enfant.txt").isFile)
        assertTrue(File(trash.storedFile(entries[0]), "sous/profond.txt").isFile)
    }

    @Test
    fun duplicateInputsAndMissingFilesAreIgnored() {
        val f = file("unique.txt", "u")
        assertEquals(1, trash.moveToTrash(listOf(f, f), now = 10L))
        assertEquals(0, trash.moveToTrash(listOf(f, File(tmp.root, "absent.txt")), now = 20L))
        assertEquals(1, trash.list(20L).size)
    }

    @Test
    fun progressCallbackReceivesMovedNames() {
        val a = file("a.txt", "a")
        val b = file("b.txt", "b")
        val seen = ArrayList<String>()
        trash.moveToTrash(listOf(a, b), onProgress = { seen.add(it) }, now = 10L)
        assertEquals(listOf("a.txt", "b.txt"), seen)
    }

    @Test
    fun orphanDataFoldersAreCleanedUp() {
        val orphan = File(dataDir, "orphelin").apply { mkdirs() }
        assertTrue(orphan.exists())
        assertTrue(trash.list(100L).isEmpty())
        assertFalse(orphan.exists())
    }

    @Test
    fun indexEntryWithoutStoredFileIsPurgedAsGhost() {
        val f = file("fantome.txt", "x")
        trash.moveToTrash(listOf(f), now = 100L)
        val entry = trash.list(100L).single()
        assertTrue(trash.storedFile(entry).delete())

        // Le fichier stocké a disparu : l'entrée ne doit pas rester comme fantôme dans la liste.
        assertTrue(trash.list(100L).isEmpty())
        assertFalse(indexFile.readText().contains(entry.id))
        assertFalse(File(dataDir, entry.id).exists())
    }

    @Test
    fun indexIsWrittenAfterEachMovedItem() {
        val a = file("a.txt", "a")
        val b = file("b.txt", "b")
        val firstIndexedAtCallback = ArrayList<Boolean>()
        trash.moveToTrash(
            listOf(a, b),
            onProgress = {
                // onProgress est appelé avant de traiter l'élément courant : au premier passage
                // rien n'est encore indexé, au second le premier élément doit déjà l'être.
                firstIndexedAtCallback.add(indexFile.exists() && indexFile.readText().contains("\"a.txt\""))
            },
            now = 10L,
        )
        assertEquals(listOf(false, true), firstIndexedAtCallback)
        assertEquals(setOf("a.txt", "b.txt"), TrashFiles(trashDir).list(10L).map { it.name }.toSet())
    }

    @Test
    fun corruptIndexIsTreatedAsEmptyThenRepaired() {
        trashDir.mkdirs()
        indexFile.writeText("pas du json")
        assertTrue(trash.list(100L).isEmpty())

        val f = file("ok.txt", "ok")
        assertEquals(1, trash.moveToTrash(listOf(f), now = 100L))
        val entries = TrashFiles(trashDir).list(100L)
        assertEquals(listOf("ok.txt"), entries.map { it.name })
    }

    @Test
    fun expiredEntriesArePurgedAtThirtyDays() {
        val day = 24L * 60L * 60L * 1000L
        val t0 = 1_600_000_000_000L
        val old = file("ancien.txt", "ancien")
        trash.moveToTrash(listOf(old), now = t0)
        val oldEntry = trash.list(t0).single()
        val oldFolder = File(dataDir, oldEntry.id)
        assertTrue(oldFolder.exists())

        val recent = file("recent.txt", "recent")
        val tRecent = t0 + 29L * day
        trash.moveToTrash(listOf(recent), now = tRecent)
        val recentEntry = trash.list(tRecent).first { it.name == "recent.txt" }

        // Juste avant l'expiration : tout est conservé.
        assertEquals(2, trash.list(t0 + 30L * day - 1L).size)

        // À l'échéance exacte (t0 + 30 jours), l'ancien est purgé, le récent reste.
        val atExpiry = trash.list(t0 + 30L * day)
        assertEquals(listOf(recentEntry), atExpiry)
        assertFalse(oldFolder.exists())
        assertTrue(File(dataDir, recentEntry.id).exists())
        assertEquals(true, TrashPolicy.isExpired(t0, t0 + 30L * day))
    }

    @Test
    fun restorePutsFileBackAtOriginalLocation() {
        val f = file("docs/lettre.txt", "bonjour")
        trash.moveToTrash(listOf(f), now = 100L)
        val entry = trash.list(100L).single()
        assertFalse(f.exists())

        val restored = trash.restore(entry, now = 200L)
        assertNotNull(restored)
        assertEquals(f.path, restored!!.path)
        assertEquals("bonjour", restored.readText())
        assertTrue(trash.list(200L).isEmpty())
        assertFalse(trash.storedFile(entry).exists())
    }

    @Test
    fun restorePutsFolderBackWithContent() {
        val folder = File(tmp.root, "photos").apply { mkdirs() }
        File(folder, "a.jpg").writeText("image")
        trash.moveToTrash(listOf(folder), now = 100L)
        val entry = trash.list(100L).single()
        val restored = trash.restore(entry, now = 200L)
        assertNotNull(restored)
        assertTrue(restored!!.isDirectory)
        assertEquals("image", File(restored, "a.jpg").readText())
        assertTrue(trash.list(200L).isEmpty())
    }

    @Test
    fun restoreConflictGivesUniqueNameAndKeepsBoth() {
        val f = file("docs/photo.jpg", "ancien contenu")
        trash.moveToTrash(listOf(f), now = 100L)
        val entry = trash.list(100L).single()

        // Un nouveau fichier occupe déjà l'emplacement d'origine.
        f.writeText("nouveau contenu")
        val restored = trash.restore(entry, now = 200L)
        assertNotNull(restored)
        assertEquals(File(f.parentFile, "photo (1).jpg").path, restored!!.path)
        assertEquals("ancien contenu", restored.readText())
        assertEquals("nouveau contenu", f.readText())
        assertTrue(trash.list(200L).isEmpty())
    }

    @Test
    fun restoreConflictOnFolderGivesUniqueName() {
        val folder = File(tmp.root, "photos").apply { mkdirs() }
        File(folder, "a.jpg").writeText("ancien")
        trash.moveToTrash(listOf(folder), now = 100L)
        val entry = trash.list(100L).single()

        folder.mkdirs()
        File(folder, "nouveau.jpg").writeText("nouveau")
        val restored = trash.restore(entry, now = 200L)
        assertNotNull(restored)
        assertEquals(File(tmp.root, "photos (1)").path, restored!!.path)
        assertEquals("ancien", File(restored, "a.jpg").readText())
        assertEquals("nouveau", File(folder, "nouveau.jpg").readText())
    }

    @Test
    fun restoreRecreatesMissingParentDirectory() {
        val f = file("dossier/sous/f.txt", "contenu")
        trash.moveToTrash(listOf(f), now = 100L)
        val entry = trash.list(100L).single()
        FileOps.deleteRecursive(File(tmp.root, "dossier"))
        assertFalse(File(tmp.root, "dossier").exists())

        val restored = trash.restore(entry, now = 200L)
        assertNotNull(restored)
        assertEquals(f.path, restored!!.path)
        assertEquals("contenu", restored.readText())
    }

    @Test
    fun restoreMissingStoredFileReturnsNullAndDropsEntry() {
        val f = file("disparu.txt", "x")
        trash.moveToTrash(listOf(f), now = 100L)
        val entry = trash.list(100L).single()
        FileOps.deleteRecursive(File(dataDir, entry.id))
        assertFalse(trash.storedFile(entry).exists())

        assertNull(trash.restore(entry, now = 200L))
        assertTrue(trash.list(200L).isEmpty())
        assertFalse(f.exists())
    }

    @Test
    fun restoreExpiredEntryReturnsNull() {
        val day = 24L * 60L * 60L * 1000L
        val f = file("vieux.txt", "x")
        trash.moveToTrash(listOf(f), now = 0L)
        val entry = trash.list(0L).single()

        assertNull(trash.restore(entry, now = 30L * day))
        assertFalse(f.exists())
        assertTrue(trash.list(30L * day).isEmpty())
        assertFalse(File(dataDir, entry.id).exists())
    }

    @Test
    fun deletePermanentlyAndEmpty() {
        val a = file("a.txt", "a")
        val b = file("b.txt", "b")
        trash.moveToTrash(listOf(a, b), now = 100L)
        val entries = trash.list(100L)
        val first = entries[0]
        val second = entries[1]

        trash.deletePermanently(first, now = 150L)
        assertFalse(File(dataDir, first.id).exists())
        assertEquals(listOf(second), trash.list(150L))

        // Supprimer une entrée déjà absente est sans effet.
        trash.deletePermanently(first, now = 160L)
        assertEquals(listOf(second), trash.list(160L))

        trash.empty()
        assertTrue(trash.list(160L).isEmpty())
        assertEquals(0, dataDir.listFiles()?.size ?: 0)
        assertEquals("[]", indexFile.readText())
    }

    @Test
    fun emptyOnFreshTrashCreatesEmptyIndex() {
        trash.empty()
        assertTrue(trash.list(1L).isEmpty())
        assertTrue(indexFile.isFile)
        assertEquals("[]", indexFile.readText())
    }
}
