package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.core.EntryTexts
import fr.gestionnaire.fichiers.core.Formatters
import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.SortMode
import fr.gestionnaire.fichiers.model.StorageRoot
import fr.gestionnaire.fichiers.ui.EntryRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryTextsTest {

    private val roots = listOf(
        StorageRoot("/storage/emulated/0", "Stockage interne", false),
        StorageRoot("/storage/AB12-3456", "Carte SD", true),
        StorageRoot("/storage/emulated/0/Download", "Téléchargements", false),
    )

    private fun normalize(text: String): String = text.replace('\u202F', ' ').replace('\u00A0', ' ')

    @Test
    fun formatCountUsesFrenchGrouping() {
        assertEquals("0", EntryTexts.formatCount(0))
        assertEquals("999", EntryTexts.formatCount(999))
        assertEquals("1 500", normalize(EntryTexts.formatCount(1500)))
        assertEquals("1 234 567", normalize(EntryTexts.formatCount(1_234_567)))
    }

    @Test
    fun percentHandlesZeroBoundsAndRounding() {
        assertEquals(0, EntryTexts.percent(5, 0))
        assertEquals(0, EntryTexts.percent(5, -1))
        assertEquals(0, EntryTexts.percent(0, 100))
        assertEquals(50, EntryTexts.percent(1, 2))
        assertEquals(33, EntryTexts.percent(1, 3))
        assertEquals(67, EntryTexts.percent(2, 3))
        assertEquals(100, EntryTexts.percent(100, 100))
        assertEquals(100, EntryTexts.percent(250, 100))
        assertEquals(0, EntryTexts.percent(-10, 100))
    }

    @Test
    fun locationOfUsesRootLabelAndRelativeFolder() {
        assertEquals("Stockage interne", EntryTexts.locationOf("/storage/emulated/0/photo.jpg", roots))
        assertEquals(
            "Stockage interne › Documents",
            EntryTexts.locationOf("/storage/emulated/0/Documents/lettre.txt", roots),
        )
        // Le sous-volume le plus spécifique l'emporte.
        assertEquals("Téléchargements", EntryTexts.locationOf("/storage/emulated/0/Download/a.bin", roots))
        assertEquals("Carte SD › DCIM", EntryTexts.locationOf("/storage/AB12-3456/DCIM/photo.jpg", roots))
        // Hors volumes : dossier parent tel quel.
        assertEquals("/autre/dossier", EntryTexts.locationOf("/autre/dossier/fichier.txt", roots))
        assertEquals("fichier.txt", EntryTexts.locationOf("fichier.txt", roots))
        // Un préfixe de nom ne doit pas être confondu avec un volume.
        assertEquals("/storage/emulated/00", EntryTexts.locationOf("/storage/emulated/00/a.txt", roots))
    }

    @Test
    fun dirTitleUsesRootLabelOrLastSegment() {
        assertEquals("Stockage interne", EntryTexts.dirTitle("/storage/emulated/0", roots))
        assertEquals("Stockage interne", EntryTexts.dirTitle("/storage/emulated/0/", roots))
        assertEquals("Documents", EntryTexts.dirTitle("/storage/emulated/0/Documents", roots))
        assertEquals("Téléchargements", EntryTexts.dirTitle("/storage/emulated/0/Download", roots))
        assertEquals("dir", EntryTexts.dirTitle("relative/dir", roots))
        assertEquals("/", EntryTexts.dirTitle("/", roots))
        assertEquals("/", EntryTexts.dirTitle("", roots))
    }

    @Test
    fun zipFileNameHandlesTrailingSlashAndEmptyPath() {
        assertEquals("archive.zip", EntryTexts.zipFileName("/storage/emulated/0/archive.zip"))
        assertEquals("archive.zip", EntryTexts.zipFileName("/storage/emulated/0/archive.zip/"))
        assertEquals("b", EntryTexts.zipFileName("/a/b/"))
        assertEquals("simple.zip", EntryTexts.zipFileName("simple.zip"))
        assertEquals("/", EntryTexts.zipFileName("/"))
        assertEquals("", EntryTexts.zipFileName(""))
    }

    @Test
    fun scopeNameUsesRootLabelOrFolderName() {
        assertEquals("Stockage interne", EntryTexts.scopeName("/storage/emulated/0", roots))
        assertEquals("Stockage interne", EntryTexts.scopeName("/storage/emulated/0/", roots))
        assertEquals("Téléchargements", EntryTexts.scopeName("/storage/emulated/0/Download", roots))
        assertEquals("Documents", EntryTexts.scopeName("/storage/emulated/0/Documents", roots))
        assertEquals("autre", EntryTexts.scopeName("/autre", roots))
        assertEquals("relative", EntryTexts.scopeName("relative", roots))
    }

    @Test
    fun favoritesSubtitleCountsOnlyExistingPaths() {
        assertEquals("Aucun favori", EntryTexts.favoritesSubtitle(emptyList()) { true })
        assertEquals("Aucun favori", EntryTexts.favoritesSubtitle(listOf("/a", "/b")) { false })
        assertEquals("1 élément", EntryTexts.favoritesSubtitle(listOf("/a", "/absent")) { it == "/a" })
        assertEquals(
            "2 éléments",
            EntryTexts.favoritesSubtitle(listOf("/a", "/b", "/absent")) { it != "/absent" },
        )
        val many = (1..1500).map { "/fichier/$it" }
        assertEquals("1 500 éléments", normalize(EntryTexts.favoritesSubtitle(many) { true }))
    }

    @Test
    fun entryTextsDescribeFilesFoldersAndSortModes() {
        val timestamp = 1_700_000_000_000L
        val date = Formatters.formatDateTime(timestamp)
        val file = FileEntry(
            path = "/storage/emulated/0/Documents/notes.txt",
            name = "notes.txt",
            size = 2048,
            lastModified = timestamp,
            isDir = false,
            category = FileCategory.DOCUMENTS,
        )
        val dir = FileEntry(
            path = "/storage/emulated/0/Documents/Projets",
            name = "Projets",
            size = 0,
            lastModified = timestamp,
            isDir = true,
        )

        assertEquals("2 Ko · $date", EntryTexts.browserRow(file))
        assertEquals("Dossier · $date", EntryTexts.browserRow(dir))
        assertEquals("2 Ko · $date · Stockage interne › Documents", EntryTexts.locatedSubtitle(file, roots))
        assertEquals("Dossier · Stockage interne › Documents · $date", EntryTexts.locatedSubtitle(dir, roots))
        assertEquals("2 Ko", EntryTexts.compactSubtitle(file))
        assertEquals("Dossier", EntryTexts.compactSubtitle(dir))

        assertEquals("Nom", EntryTexts.sortLabel(SortMode.NAME))
        assertEquals("Date de modification", EntryTexts.sortLabel(SortMode.DATE))
        assertEquals("Taille", EntryTexts.sortLabel(SortMode.SIZE))
        assertEquals("Type", EntryTexts.sortLabel(SortMode.TYPE))
        assertTrue(EntryTexts.sortLabel(SortMode.DATE).isNotBlank())
    }

    @Test
    fun entryRowComputesSubtitlesOnDemand() {
        val timestamp = 1_700_000_000_000L
        val date = Formatters.formatDateTime(timestamp)
        val file = FileEntry(
            path = "/storage/emulated/0/Documents/notes.txt",
            name = "notes.txt",
            size = 2048,
            lastModified = timestamp,
            isDir = false,
            category = FileCategory.DOCUMENTS,
        )
        val dir = FileEntry(
            path = "/storage/emulated/0/Documents/Projets",
            name = "Projets",
            size = 0,
            lastModified = timestamp,
            isDir = true,
        )

        val browserFile = EntryRow.browser(file)
        assertEquals("2 Ko · $date", browserFile.subtitle)
        assertEquals("2 Ko", browserFile.compactSubtitle)
        assertEquals(file, browserFile.entry)
        assertEquals(file.path, browserFile.path)

        val browserDir = EntryRow.browser(dir)
        assertEquals("Dossier · $date", browserDir.subtitle)
        assertEquals("Dossier", browserDir.compactSubtitle)

        val locatedFile = EntryRow.located(file, roots)
        assertEquals(EntryTexts.locatedSubtitle(file, roots), locatedFile.subtitle)
        assertEquals("2 Ko", locatedFile.compactSubtitle)

        val locatedDir = EntryRow.located(dir, roots)
        assertEquals("Dossier · Stockage interne › Documents · $date", locatedDir.subtitle)
        assertEquals("Dossier", locatedDir.compactSubtitle)

        val fixed = EntryRow.fixed(file, "Sous-titre", "Court")
        assertEquals("Sous-titre", fixed.subtitle)
        assertEquals("Court", fixed.compactSubtitle)
        val fixedDefault = EntryRow.fixed(file, "Sous-titre")
        assertEquals("Sous-titre", fixedDefault.subtitle)
        assertEquals("Sous-titre", fixedDefault.compactSubtitle)
    }
}
