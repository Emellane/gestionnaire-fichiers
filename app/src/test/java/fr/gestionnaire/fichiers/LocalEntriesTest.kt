package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.core.LocalEntries
import fr.gestionnaire.fichiers.core.RecentItem
import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.SortMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalEntriesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun entryOfDescribesFilesDirectoriesAndHiddenNames() {
        val file = File(tmp.root, "rapport.pdf").apply { writeText("bonjour") }
        val entry = LocalEntries.entryOf(file)
        assertEquals(file.absolutePath, entry.path)
        assertEquals("rapport.pdf", entry.name)
        assertEquals(7L, entry.size)
        assertTrue(entry.lastModified > 0L)
        assertFalse(entry.isDir)
        assertEquals(FileCategory.DOCUMENTS, entry.category)
        assertFalse(entry.hidden)

        // Un dossier nommé comme un fichier image reste un dossier (catégorie OTHER, taille 0).
        val folder = File(tmp.root, "Photos.jpg").apply { mkdirs() }
        val dir = LocalEntries.entryOf(folder)
        assertTrue(dir.isDir)
        assertEquals(0L, dir.size)
        assertEquals(FileCategory.OTHER, dir.category)
        assertFalse(dir.hidden)

        val hidden = File(tmp.root, ".cache").apply { writeText("x") }
        val hiddenEntry = LocalEntries.entryOf(hidden)
        assertTrue(hiddenEntry.hidden)
        assertFalse(hiddenEntry.isDir)

        val hiddenDir = File(tmp.root, ".secret").apply { mkdirs() }
        val hiddenDirEntry = LocalEntries.entryOf(hiddenDir)
        assertTrue(hiddenDirEntry.hidden)
        assertTrue(hiddenDirEntry.isDir)

        // Chemin absent : aucune exception, simple entrée à zéro.
        val missing = LocalEntries.entryOf(File(tmp.root, "absent.txt"))
        assertEquals("absent.txt", missing.name)
        assertFalse(missing.isDir)
        assertEquals(0L, missing.size)
        assertEquals(0L, missing.lastModified)
    }

    @Test
    fun visibleChildrenExcludesHiddenEntriesUnlessRequested() {
        File(tmp.root, "a.txt").writeText("abc")
        File(tmp.root, ".cache").writeText("x")
        File(tmp.root, "sub").mkdirs()
        File(tmp.root, ".hiddenDir").mkdirs()

        val visible = LocalEntries.visibleChildren(tmp.root, showHidden = false).associateBy { it.name }
        assertEquals(setOf("a.txt", "sub"), visible.keys)
        val a = visible.getValue("a.txt")
        assertFalse(a.isDir)
        assertFalse(a.hidden)
        assertEquals(3L, a.size)
        assertEquals(FileCategory.DOCUMENTS, a.category)
        val sub = visible.getValue("sub")
        assertTrue(sub.isDir)
        assertEquals(0L, sub.size)
        assertEquals(FileCategory.OTHER, sub.category)
        assertFalse(sub.hidden)

        val all = LocalEntries.visibleChildren(tmp.root, showHidden = true).associateBy { it.name }
        assertEquals(setOf("a.txt", ".cache", "sub", ".hiddenDir"), all.keys)
        assertTrue(all.getValue(".cache").hidden)
        assertEquals(FileCategory.OTHER, all.getValue(".cache").category)
        assertTrue(all.getValue(".hiddenDir").hidden)
        assertTrue(all.getValue(".hiddenDir").isDir)
        // Les indicateurs cachés des éléments ordinaires ne changent pas.
        assertFalse(all.getValue("a.txt").hidden)
        assertFalse(all.getValue("sub").hidden)

        assertTrue(LocalEntries.visibleChildren(File(tmp.root, "inconnu"), showHidden = false).isEmpty())
    }

    @Test
    fun browserListingReportsMissingPathOrNonDirectory() {
        val missing = File(tmp.root, "absent")
        assertEquals(
            LocalEntries.DirListing.Missing,
            LocalEntries.browserListing(missing, showHidden = false, mode = SortMode.NAME, ascending = true),
        )

        val file = File(tmp.root, "fichier.txt").apply { writeText("x") }
        assertEquals(
            LocalEntries.DirListing.Missing,
            LocalEntries.browserListing(file, showHidden = true, mode = SortMode.DATE, ascending = false),
        )
    }

    @Test
    fun browserListingDistinguishesEmptyAndHiddenOnlyDirectories() {
        val empty = File(tmp.root, "vide").apply { mkdirs() }
        val emptyListing = LocalEntries.browserListing(empty, showHidden = false, mode = SortMode.NAME, ascending = true)
        assertEquals(LocalEntries.DirListing.Present(emptyList(), LocalEntries.EmptyDir.EMPTY), emptyListing)
        // Même avec les fichiers cachés activés, un dossier sans enfants reste vide.
        val emptyAll = LocalEntries.browserListing(empty, showHidden = true, mode = SortMode.NAME, ascending = true)
        assertEquals(LocalEntries.DirListing.Present(emptyList(), LocalEntries.EmptyDir.EMPTY), emptyAll)

        val hiddenOnly = File(tmp.root, "cache").apply { mkdirs() }
        File(hiddenOnly, ".secret.txt").writeText("x")
        File(hiddenOnly, ".cacheDir").mkdirs()

        val masked = LocalEntries.browserListing(hiddenOnly, showHidden = false, mode = SortMode.NAME, ascending = true)
        assertEquals(LocalEntries.DirListing.Present(emptyList(), LocalEntries.EmptyDir.HIDDEN_ONLY), masked)

        val revealed = LocalEntries.browserListing(hiddenOnly, showHidden = true, mode = SortMode.NAME, ascending = true)
        assertTrue(revealed is LocalEntries.DirListing.Present)
        val present = revealed as LocalEntries.DirListing.Present
        assertEquals(listOf(".cacheDir", ".secret.txt"), present.entries.map { it.name })
        assertTrue(present.entries.all { it.hidden })
        assertNull(present.empty)
    }

    @Test
    fun browserListingReportsUnreadableWhenListingFailsOrCannotRead() {
        // listFiles() renvoie null alors que canRead() répond vrai (échec d'E/S ou permission) :
        // le dossier doit être signalé illisible, pas vide.
        val failing = object : File(tmp.root, "illisible") {
            override fun isDirectory(): Boolean = true
            override fun canRead(): Boolean = true
            override fun listFiles(): Array<File>? = null
        }
        assertEquals(
            LocalEntries.DirListing.Present(emptyList(), LocalEntries.EmptyDir.UNREADABLE),
            LocalEntries.browserListing(failing, showHidden = false, mode = SortMode.NAME, ascending = true),
        )

        val denied = object : File(tmp.root, "refuse") {
            override fun isDirectory(): Boolean = true
            override fun canRead(): Boolean = false
            override fun listFiles(): Array<File>? = null
        }
        assertEquals(
            LocalEntries.DirListing.Present(emptyList(), LocalEntries.EmptyDir.UNREADABLE),
            LocalEntries.browserListing(denied, showHidden = true, mode = SortMode.DATE, ascending = false),
        )
    }

    @Test
    fun browserListingSortsFoldersFirstAndFiltersHiddenEntries() {
        val dir = File(tmp.root, "tri").apply { mkdirs() }
        fun dirEntry(name: String, modified: Long) = File(dir, name).apply {
            mkdirs()
            assertTrue(setLastModified(modified))
        }
        fun fileEntry(name: String, modified: Long) = File(dir, name).apply {
            writeText(name)
            assertTrue(setLastModified(modified))
        }
        dirEntry("zeta", 5_000L)
        dirEntry("alpha", 1_000L)
        fileEntry("a.txt", 2_000L)
        fileEntry("b.jpg", 4_000L)
        fileEntry("c.txt", 3_000L)
        fileEntry(".hidden", 9_000L)

        val byName = LocalEntries.browserListing(dir, showHidden = false, mode = SortMode.NAME, ascending = true)
        val byNamePresent = byName as LocalEntries.DirListing.Present
        assertNull(byNamePresent.empty)
        assertEquals(
            listOf("alpha", "zeta", "a.txt", "b.jpg", "c.txt"),
            byNamePresent.entries.map { it.name },
        )
        assertEquals(listOf(true, true, false, false, false), byNamePresent.entries.map { it.isDir })

        // Tri par date décroissant (défaut de l'application), dossiers toujours en tête.
        val byDate = LocalEntries.browserListing(dir, showHidden = false, mode = SortMode.DATE, ascending = false)
        assertEquals(
            listOf("zeta", "alpha", "b.jpg", "c.txt", "a.txt"),
            (byDate as LocalEntries.DirListing.Present).entries.map { it.name },
        )

        // Ordre inverse : les dossiers restent devant les fichiers.
        val reversed = LocalEntries.browserListing(dir, showHidden = false, mode = SortMode.NAME, ascending = false)
        assertEquals(
            listOf("zeta", "alpha", "c.txt", "b.jpg", "a.txt"),
            (reversed as LocalEntries.DirListing.Present).entries.map { it.name },
        )

        // Fichiers cachés inclus et triés avec les autres (le dossier caché reste en premier).
        val withHidden = LocalEntries.browserListing(dir, showHidden = true, mode = SortMode.DATE, ascending = false)
        val hiddenPresent = withHidden as LocalEntries.DirListing.Present
        assertEquals(
            listOf("zeta", "alpha", ".hidden", "b.jpg", "c.txt", "a.txt"),
            hiddenPresent.entries.map { it.name },
        )
        assertTrue(hiddenPresent.entries.first { it.name == ".hidden" }.hidden)
    }

    @Test
    fun recentEntriesSkipsMissingDirectoriesAndDuplicatesInOrder() {
        val a = File(tmp.root, "a.txt").apply { writeText("a") }
        val b = File(tmp.root, "b.jpg").apply { writeText("bb") }
        val folder = File(tmp.root, "dossier").apply { mkdirs() }
        val missing = File(tmp.root, "disparu.txt")

        val recents = listOf(
            RecentItem(a.absolutePath, 3L),
            RecentItem(missing.absolutePath, 2L),
            RecentItem(a.absolutePath, 1L),
            RecentItem(folder.absolutePath, 0L),
            RecentItem(b.absolutePath, 4L),
        )
        val entries = LocalEntries.recentEntries(recents)
        assertEquals(listOf("a.txt", "b.jpg"), entries.map { it.name })
        assertEquals(a.absolutePath, entries[0].path)
        assertEquals(b.absolutePath, entries[1].path)
        assertEquals(1L, entries[0].size)
        assertEquals(2L, entries[1].size)
        assertEquals(FileCategory.IMAGES, entries[1].category)
        assertTrue(LocalEntries.recentEntries(emptyList()).isEmpty())
    }

    @Test
    fun existingFavoritesKeepOrderFilesFoldersHiddenAndSkipMissing() {
        val photo = File(tmp.root, "photo.jpg").apply { writeText("img") }
        val folder = File(tmp.root, "Dossier").apply { mkdirs() }
        val hidden = File(tmp.root, ".cache").apply { writeText("x") }
        val document = File(tmp.root, "Rapport.docx").apply { writeText("docx!") }
        val missing = File(tmp.root, "absent.txt")

        val favorites = listOf(
            document.absolutePath,
            missing.absolutePath,
            folder.absolutePath,
            hidden.absolutePath,
            photo.absolutePath,
        )
        val entries = LocalEntries.existingFavorites(favorites)
        assertEquals(listOf("Rapport.docx", "Dossier", ".cache", "photo.jpg"), entries.map { it.name })
        assertEquals(
            listOf(document.absolutePath, folder.absolutePath, hidden.absolutePath, photo.absolutePath),
            entries.map { it.path },
        )

        val doc = entries[0]
        assertFalse(doc.isDir)
        assertEquals(5L, doc.size)
        assertEquals(document.lastModified(), doc.lastModified)
        assertEquals(FileCategory.DOCUMENTS, doc.category)
        assertFalse(doc.hidden)

        val dir = entries[1]
        assertTrue(dir.isDir)
        assertEquals(0L, dir.size)
        assertEquals(folder.lastModified(), dir.lastModified)
        assertEquals(FileCategory.OTHER, dir.category)
        assertFalse(dir.hidden)

        val hiddenEntry = entries[2]
        assertTrue(hiddenEntry.hidden)
        assertFalse(hiddenEntry.isDir)
        assertEquals(1L, hiddenEntry.size)

        val image = entries[3]
        assertEquals(FileCategory.IMAGES, image.category)
        assertEquals(3L, image.size)
        assertEquals(photo.lastModified(), image.lastModified)
        assertFalse(image.isDir)

        assertTrue(LocalEntries.existingFavorites(emptyList()).isEmpty())
    }

    @Test
    fun recentEntriesIncludeHiddenFilesAndNIOMetadata() {
        val hidden = File(tmp.root, ".notes.txt").apply { writeText("1234") }
        val pdf = File(tmp.root, "facture.pdf").apply { writeText("pdf") }
        val missing = File(tmp.root, "disparu.pdf")

        val entries = LocalEntries.recentEntries(
            listOf(
                RecentItem(hidden.absolutePath, 1L),
                RecentItem(missing.absolutePath, 2L),
                RecentItem(pdf.absolutePath, 3L),
            ),
        )
        assertEquals(listOf(".notes.txt", "facture.pdf"), entries.map { it.name })

        val hiddenEntry = entries[0]
        assertTrue(hiddenEntry.hidden)
        assertFalse(hiddenEntry.isDir)
        assertEquals(4L, hiddenEntry.size)
        assertEquals(hidden.lastModified(), hiddenEntry.lastModified)
        assertEquals(FileCategory.DOCUMENTS, hiddenEntry.category)

        val pdfEntry = entries[1]
        assertFalse(pdfEntry.hidden)
        assertFalse(pdfEntry.isDir)
        assertEquals(3L, pdfEntry.size)
        assertEquals(pdf.lastModified(), pdfEntry.lastModified)
        assertEquals(FileCategory.DOCUMENTS, pdfEntry.category)
    }
}
