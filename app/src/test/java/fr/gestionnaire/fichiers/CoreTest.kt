package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.core.DuplicateSelection
import fr.gestionnaire.fichiers.core.DuplicatesFinder
import fr.gestionnaire.fichiers.core.EntrySort
import fr.gestionnaire.fichiers.core.FileOps
import fr.gestionnaire.fichiers.core.FileTypes
import fr.gestionnaire.fichiers.core.Formatters
import fr.gestionnaire.fichiers.core.IndexQueries
import fr.gestionnaire.fichiers.core.Names
import fr.gestionnaire.fichiers.core.TextMatch
import fr.gestionnaire.fichiers.core.TrashPolicy
import fr.gestionnaire.fichiers.core.ZipUtils
import fr.gestionnaire.fichiers.model.CategoryKey
import fr.gestionnaire.fichiers.model.DuplicateGroup
import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.ScanIndex
import fr.gestionnaire.fichiers.model.SortMode
import fr.gestionnaire.fichiers.model.StorageRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FileTypesTest {

    @Test
    fun extensionIsLowercaseAndIgnoresLeadingDot() {
        assertEquals("jpg", FileTypes.extension("Photo.JPG"))
        assertEquals("tar", FileTypes.extension("archive.TAR"))
        assertEquals("", FileTypes.extension("README"))
        assertEquals("", FileTypes.extension(".hidden"))
        assertEquals("", FileTypes.extension("fichier."))
        assertEquals("gz", FileTypes.extension("a.b.c.GZ"))
    }

    @Test
    fun categoriesFollowExtensions() {
        assertEquals(FileCategory.IMAGES, FileTypes.categoryFor("vacances.heic"))
        assertEquals(FileCategory.VIDEOS, FileTypes.categoryFor("clip.MP4"))
        assertEquals(FileCategory.AUDIO, FileTypes.categoryFor("son.flac"))
        assertEquals(FileCategory.DOCUMENTS, FileTypes.categoryFor("rapport.pdf"))
        assertEquals(FileCategory.APK, FileTypes.categoryFor("app.apk"))
        assertEquals(FileCategory.ARCHIVES, FileTypes.categoryFor("sauvegarde.zip"))
        assertEquals(FileCategory.ARCHIVES, FileTypes.categoryFor("gros.7z"))
        assertEquals(FileCategory.OTHER, FileTypes.categoryFor("inconnu.bin"))
        assertEquals(FileCategory.OTHER, FileTypes.categoryFor("dossier.jpg", isDir = true))
    }

    @Test
    fun mimeAndHelpers() {
        assertEquals("image/jpeg", FileTypes.mimeFor("a.jpg"))
        assertEquals("application/vnd.android.package-archive", FileTypes.mimeFor("a.apk"))
        assertEquals("application/octet-stream", FileTypes.mimeFor("a.bin"))
        assertEquals("inode/directory", FileTypes.mimeFor("dossier", isDir = true))

        assertTrue(FileTypes.isZip("archive.zip"))
        assertFalse(FileTypes.isZip("archive.rar"))
        assertTrue(FileTypes.isExtractable("x.ZIP"))
        assertFalse(FileTypes.isExtractable("x.7z"))
        assertTrue(FileTypes.isApk("x.xapk"))
        assertFalse(FileTypes.isApk("x.zip"))
    }

    @Test
    fun downloadsDetection() {
        assertTrue(FileTypes.isInDownloadsDir("/storage/emulated/0/Download/a.pdf"))
        assertTrue(FileTypes.isInDownloadsDir("/storage/emulated/0/Downloads/sous/b.pdf"))
        assertFalse(FileTypes.isInDownloadsDir("/storage/emulated/0/Documents/a.pdf"))
        assertFalse(FileTypes.isInDownloadsDir("/storage/emulated/0/Download2/a.pdf"))
    }
}

class FormattersTest {

    @Test
    fun sizesAreFrenchFormatted() {
        assertEquals("0 o", Formatters.formatSize(0))
        assertEquals("0 o", Formatters.formatSize(-5))
        assertEquals("1023 o", Formatters.formatSize(1023))
        assertEquals("1 Ko", Formatters.formatSize(1024))
        assertEquals("1,5 Ko", Formatters.formatSize(1536))
        assertEquals("10 Mo", Formatters.formatSize(10L * 1024 * 1024))
        assertEquals("2,5 Go", Formatters.formatSize(2560L * 1024 * 1024))
        assertEquals("1 To", Formatters.formatSize(1024L * 1024 * 1024 * 1024))
        // Arrondi à 1024 dans une unité : promotion vers l'unité supérieure au lieu de « 1024 Ko ».
        assertEquals("1 Mo", Formatters.formatSize(1024L * 1024 - 1))
        assertEquals("1 Go", Formatters.formatSize(1024L * 1024 * 1024 - 1))
        assertEquals("1023 Ko", Formatters.formatSize(1023L * 1024 + 500))
    }

    /** Implémentation d'origine (String.format) + promotion d'unité, oracle de non-régression. */
    private fun referenceFormatSize(bytes: Long): String {
        if (bytes < 0) return "0 o"
        if (bytes < 1024) return "$bytes o"
        val units = arrayOf("Ko", "Mo", "Go", "To")
        var value = bytes.toDouble() / 1024.0
        var unit = 0
        while (value >= 1024.0 && unit < units.lastIndex) {
            value /= 1024.0
            unit++
        }
        if (unit < units.lastIndex && Math.round(value) >= 1024L) {
            value /= 1024.0
            unit++
        }
        val raw = if (value >= 100.0) {
            String.format(Locale.FRENCH, "%.0f", value)
        } else {
            String.format(Locale.FRENCH, "%.1f", value)
        }
        val text = if (raw.endsWith(",0")) raw.dropLast(2) else raw
        return "$text ${units[unit]}"
    }

    @Test
    fun formatSizeMatchesStringFormatReferenceAcrossRanges() {
        val samples = ArrayList<Long>()
        samples += listOf(Long.MIN_VALUE, -1L, 0L, 1L, 1023L, 1024L, 1536L, Long.MAX_VALUE)
        for (unit in 1..4) {
            val base = 1L shl (10 * unit)
            for (delta in -2L..2L) {
                val threshold = base + delta
                if (threshold >= 0) samples.add(threshold)
            }
            val ninetyNine = base * 99 + base / 2
            for (delta in -4L..4L) samples.add(ninetyNine + delta)
            // Voisinage immédiat de chaque frontière de dixième (n + 0,05), là où l'arrondi se joue.
            for (tenths in 10..10239) {
                val nearHalf = Math.round((tenths + 0.5) / 10.0 * base)
                samples.add(nearHalf - 1)
                samples.add(nearHalf)
                samples.add(nearHalf + 1)
            }
        }
        val random = java.util.Random(20261223L)
        repeat(20_000) { samples.add(random.nextLong()) }
        for (bytes in samples) {
            assertEquals("formatSize($bytes)", referenceFormatSize(bytes), Formatters.formatSize(bytes))
        }
    }

    @Test
    fun invalidDatesGiveDash() {
        assertEquals("—", Formatters.formatDate(0))
        assertEquals("—", Formatters.formatDateTime(-1))
    }

    @Test
    fun datesContainYear() {
        val sample = 1_700_000_000_000L
        assertTrue(Formatters.formatDate(sample).contains("2023"))
        assertTrue(Formatters.formatDateTime(sample).contains("2023"))
        assertTrue(Formatters.formatDateTime(sample).contains("à"))
    }

    @Test
    fun locationLabelUsesRootLabel() {
        assertEquals("Stockage interne", Formatters.locationLabel("/storage/emulated/0/a.txt", "/storage/emulated/0", "Stockage interne"))
        assertEquals("Stockage interne › Download", Formatters.locationLabel("/storage/emulated/0/Download/a.txt", "/storage/emulated/0", "Stockage interne"))
        assertEquals("Stockage interne › Download/Sous", Formatters.locationLabel("/storage/emulated/0/Download/Sous/a.txt", "/storage/emulated/0", "Stockage interne"))
        assertEquals("Download › Sous", Formatters.locationLabel("/storage/emulated/0/Download/Sous/a.txt", "/storage/emulated/0/Download", "Download"))
    }
}

class NamesTest {

    @Test
    fun validatesUserProvidedNames() {
        assertTrue(Names.isValidName("rapport.pdf"))
        assertTrue(Names.isValidName("Sans titre"))
        assertFalse(Names.isValidName(""))
        assertFalse(Names.isValidName("   "))
        assertFalse(Names.isValidName("."))
        assertFalse(Names.isValidName(".."))
        assertFalse(Names.isValidName("a/b"))
        assertFalse(Names.isValidName("a\\b"))
        assertFalse(Names.isValidName("a\u0000b"))
        assertFalse(Names.isValidName("x".repeat(256)))
        // Limite en octets UTF-8 (et non en caractères) : 255 octets maximum.
        assertTrue(Names.isValidName("x".repeat(255)))
        assertTrue(Names.isValidName("é".repeat(127))) // 254 octets
        assertFalse(Names.isValidName("é".repeat(128))) // 256 octets
        assertTrue(Names.isValidName("😀".repeat(63))) // 252 octets
        assertFalse(Names.isValidName("😀".repeat(64))) // 256 octets
        assertFalse(Names.isValidName("a\uD83D")) // demi-paire isolée
    }

    @Test
    fun uniqueNameIncrementsSuffix() {
        val existing = setOf("photo.jpg", "photo (1).jpg")
        assertEquals("photo (2).jpg", Names.uniqueName("photo.jpg") { it in existing })
        assertEquals("photo.jpg", Names.uniqueName("photo.jpg") { false })
        assertEquals("Dossier (1)", Names.uniqueName("Dossier", isDirectory = true) { it == "Dossier" })
        assertEquals("v1.2 (1)", Names.uniqueName("v1.2", isDirectory = true) { it == "v1.2" })
        assertEquals("archive.tar (1).gz", Names.uniqueName("archive.tar.gz") { it == "archive.tar.gz" })
        assertEquals(".bashrc (1)", Names.uniqueName(".bashrc") { it == ".bashrc" })
    }

    @Test
    fun uniqueNameTruncatesBaseToStayWithinUtf8ByteLimit() {
        // Base ASCII trop longue : tronquée à 255 octets, puis 251 + « (1) ».
        val longAscii = "a".repeat(300)
        val firstAscii = "a".repeat(255)
        val suffixedAscii = Names.uniqueName(longAscii) { it == firstAscii }
        assertEquals("a".repeat(251) + " (1)", suffixedAscii)
        assertEquals(255, suffixedAscii.toByteArray(Charsets.UTF_8).size)

        // Extension préservée même si la base dépasse largement la limite.
        val longWithExt = "é".repeat(130) + ".txt"
        val firstWithExt = Names.uniqueName(longWithExt) { false }
        assertTrue(firstWithExt.endsWith(".txt"))
        assertTrue(firstWithExt.toByteArray(Charsets.UTF_8).size <= 255)
        val suffixedWithExt = Names.uniqueName(longWithExt) { it == firstWithExt }
        assertTrue(suffixedWithExt.endsWith(" (1).txt"))
        assertTrue(suffixedWithExt.toByteArray(Charsets.UTF_8).size <= 255)
        assertFalse(suffixedWithExt.contains('\uFFFD'))

        // Les paires de substitution ne sont jamais coupées en deux.
        val emoji = "😀".repeat(70)
        val freeEmoji = Names.uniqueName(emoji) { false }
        assertEquals("😀".repeat(63), freeEmoji)
        val suffixedEmoji = Names.uniqueName(emoji) { it == freeEmoji }
        assertTrue(suffixedEmoji.endsWith(" (1)"))
        assertEquals("😀".repeat(62) + " (1)", suffixedEmoji)
        assertEquals(252, suffixedEmoji.toByteArray(Charsets.UTF_8).size)
        assertEquals(suffixedEmoji, String(suffixedEmoji.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
    }

    @Test
    fun archiveNames() {
        assertEquals("photos", Names.archiveFolderName("photos.zip"))
        assertEquals(".zip", Names.archiveFolderName(".zip"))
        assertEquals("sans-extension", Names.archiveFolderName("sans-extension"))
        assertEquals("photos", Names.archiveBaseName("photos.jpg", 1))
        assertEquals("Archives", Names.archiveBaseName("photos.jpg", 3))
        assertEquals("archive", Names.archiveBaseName("", 1))
    }

    @Test
    fun relativePathStripsRoot() {
        assertEquals("Download/a.txt", Names.relativePath("/storage/emulated/0", "/storage/emulated/0/Download/a.txt"))
        assertEquals("Download/a.txt", Names.relativePath("/storage/emulated/0/", "/storage/emulated/0/Download/a.txt"))
        assertEquals("autre/a.txt", Names.relativePath("/storage/emulated/0", "/autre/a.txt"))
    }
}

class EntrySortTest {

    private fun entry(name: String, size: Long = 0, date: Long = 0, dir: Boolean = false, path: String? = null) =
        FileEntry(path ?: "/x/$name", name, size, date, dir)

    private val dirA = entry("alpha", dir = true)
    private val dirB = entry("beta", dir = true)
    private val fileA = entry("alpha.txt", size = 10, date = 100)
    private val fileB = entry("beta.jpg", size = 50, date = 200)
    private val fileC = entry("gamma.txt", size = 20, date = 300)

    @Test
    fun directoriesAlwaysComeFirst() {
        val sorted = listOf(fileA, dirB, fileB, dirA, fileC).sortedWith(EntrySort.comparator(SortMode.NAME, true))
        assertEquals(listOf(dirA, dirB, fileA, fileB, fileC), sorted)

        val desc = listOf(fileA, dirB, fileB, dirA, fileC).sortedWith(EntrySort.comparator(SortMode.NAME, false))
        assertEquals(listOf(dirB, dirA, fileC, fileB, fileA), desc)
    }

    @Test
    fun sortsBySizeAndDate() {
        val bySize = listOf(fileB, fileA, fileC).sortedWith(EntrySort.comparator(SortMode.SIZE, false))
        assertEquals(listOf(fileB, fileC, fileA), bySize)

        val byDate = listOf(fileB, fileC, fileA).sortedWith(EntrySort.comparator(SortMode.DATE, true))
        assertEquals(listOf(fileA, fileB, fileC), byDate)
    }

    @Test
    fun dateDescendingPutsNewestFirstDownToTheMinute() {
        val morning = entry("matin.apk", date = 1_700_000_000_000L)
        val evening = entry("soir.apk", date = 1_700_000_000_000L + 3_600_000L)
        val old = entry("ancien.apk", date = 1_600_000_000_000L)

        val sorted = listOf(old, morning, evening).sortedWith(EntrySort.comparator(SortMode.DATE, false))
        assertEquals(listOf(evening, morning, old), sorted)
        assertTrue(sorted.first().name == "soir.apk")
    }

    @Test
    fun sortsByTypeThenName() {
        val byType = listOf(fileC, fileB, fileA).sortedWith(EntrySort.comparator(SortMode.TYPE, true))
        assertEquals(listOf(fileB, fileA, fileC), byType)
    }

    @Test
    fun accentsAreIgnoredForNameSort() {
        val e = entry("école.txt")
        val z = entry("zèbre.txt")
        val c = entry("chat.txt")
        val sorted = listOf(z, e, c).sortedWith(EntrySort.comparator(SortMode.NAME, true))
        assertEquals(listOf(c, e, z), sorted)
    }

    @Test
    fun foldedNameSortIgnoresCaseAccentsAndLigatures() {
        val coeur = entry("Cœur.txt")
        val ecole = entry("ÉCOLE.txt")
        val eclair = entry("eclair.txt")
        val chat = entry("Chât.txt")
        val zebre = entry("zèbre.txt")
        val aether = entry("Æther.txt")
        val expected = listOf(aether, chat, coeur, eclair, ecole, zebre)
        val input = listOf(zebre, ecole, coeur, chat, aether, eclair)

        assertEquals(expected, input.sortedWith(EntrySort.comparator(SortMode.NAME, true)))
        assertEquals(expected, EntrySort.sorted(input, SortMode.NAME, true) { it })
        assertEquals(
            expected.reversed(),
            EntrySort.sorted(input, SortMode.NAME, false) { it },
        )

        // Clés repliées identiques (casse, accent, ligature) : départage stable par le chemin.
        val upper = entry("Cœur.txt", path = "/b/Cœur.txt")
        val lower = entry("coeur.txt", path = "/a/coeur.txt")
        assertEquals(
            listOf(lower, upper),
            EntrySort.sorted(listOf(upper, lower), SortMode.NAME, true) { it },
        )
        assertEquals(
            listOf(lower, upper),
            listOf(upper, lower).sortedWith(EntrySort.comparator(SortMode.NAME, true)),
        )
    }

    @Test
    fun foldedTypeSortComparesExtensionsCaseInsensitivelyThenName() {
        val jpgB = entry("b.JPG")
        val jpgA = entry("a.jpg")
        val png = entry("z.PNG")
        val txt = entry("m.TxT")
        val input = listOf(txt, png, jpgB, jpgA)

        val expected = listOf(jpgA, jpgB, png, txt)
        assertEquals(expected, input.sortedWith(EntrySort.comparator(SortMode.TYPE, true)))
        assertEquals(expected, EntrySort.sorted(input, SortMode.TYPE, true) { it })
        // En ordre inverse, les extensions restent le critère principal et les noms suivent.
        assertEquals(
            listOf(txt, png, jpgB, jpgA),
            EntrySort.sorted(input, SortMode.TYPE, false) { it },
        )
    }

    @Test
    fun fastSortMatchesComparatorForAllModesAndDirections() {
        val names = listOf(
            "alpha", "Alpha", "ALPHA", "école", "École", "eclair", "éclair", "ÉCLAIR",
            "zèbre", "Zebre", "cœur", "coeur", "Cœur", "æther", "aether", "Æther",
            "10", "2", "a.txt", "b.TXT", "c.jpg", "d.JPG", "e.pdf", "sans",
            "archive.tar.gz", "image.PNG", "note.txt", "dup", "dup",
        )
        val entries = ArrayList<FileEntry>()
        for ((index, name) in names.withIndex()) {
            entries.add(
                FileEntry(
                    path = "/storage/emulated/0/dossier${index % 3}/$name",
                    name = name,
                    size = if (index % 5 == 0) 0L else (index % 4) * 1024L,
                    lastModified = 1_700_000_000_000L + (index % 3) * 60_000L,
                    isDir = index % 5 == 0,
                ),
            )
        }
        // Doublons de nom, dates et tailles égales : départage par le nom puis par le chemin.
        entries += FileEntry("/a/dup.txt", "dup.txt", 2048, 1_700_000_000_000L, false)
        entries += FileEntry("/b/dup.txt", "dup.txt", 2048, 1_700_000_000_000L, false)
        entries += FileEntry("/a/dup", "dup", 0, 0, true)
        entries += FileEntry("/b/dup", "dup", 0, 0, true)
        val before = entries.toList()

        for (mode in SortMode.values()) {
            for (ascending in listOf(true, false)) {
                val expected = entries.sortedWith(EntrySort.comparator(mode, ascending))
                val actual = EntrySort.sorted(entries, mode, ascending) { it }
                assertEquals("$mode asc=$ascending", expected, actual)
            }
        }
        assertEquals("La liste source ne doit pas être modifiée", before, entries)
    }

    @Test
    fun sortedAppliesSelectorAndHandlesEmptyOrSingleInput() {
        data class Wrapper(val id: Int, val entry: FileEntry)

        val wrapped = listOf(Wrapper(1, fileB), Wrapper(2, fileA), Wrapper(3, fileC))
        val byName = EntrySort.sorted(wrapped, SortMode.NAME, true) { it.entry }
        assertEquals(listOf(2, 1, 3), byName.map { it.id })

        assertEquals(
            emptyList<Wrapper>(),
            EntrySort.sorted(emptyList<Wrapper>(), SortMode.DATE, false) { it.entry },
        )
        val only = listOf(Wrapper(7, fileC))
        assertEquals(only, EntrySort.sorted(only, SortMode.SIZE, true) { it.entry })
    }
}

private val REFERENCE_DIACRITICS = Regex("\\p{Mn}+")

private fun referenceNormalize(text: String): String {
    val folded = text.lowercase(Locale.ROOT).replace("œ", "oe").replace("æ", "ae")
    return Normalizer.normalize(folded, Normalizer.Form.NFD).replace(REFERENCE_DIACRITICS, "")
}

private fun referenceMatches(name: String, query: String): Boolean {
    val q = referenceNormalize(query.trim())
    if (q.isEmpty()) return false
    return referenceNormalize(name).contains(q)
}

class TextMatchTest {

    @Test
    fun matchesIgnoresCaseAndAccents() {
        assertTrue(TextMatch.matches("Rapport_été.pdf", "ete"))
        assertTrue(TextMatch.matches("Rapport_été.pdf", "ÉTÉ"))
        assertTrue(TextMatch.matches("PHOTO.JPG", "photo"))
        assertTrue(TextMatch.matches("élève", "eleve"))
        assertTrue(TextMatch.matches("Cœur.txt", "coeur"))
        assertFalse(TextMatch.matches("photo.jpg", "video"))
        assertFalse(TextMatch.matches("photo.jpg", "   "))
    }

    @Test
    fun normalizeStripsDiacritics() {
        assertEquals("apercu", TextMatch.normalize("Aperçu"))
        assertEquals("coeur", TextMatch.normalize("Cœur"))
    }

    @Test
    fun normalizeFastMatchesReferenceOnAsciiAndUnicodeSamples() {
        val ascii = (0..127).map { it.toChar().toString() }
        for (s in ascii) {
            assertEquals("ASCII U+${s[0].code.toString(16)}", referenceNormalize(s), TextMatch.normalizeFast(s))
        }
        for (a in ascii) {
            for (b in ascii) {
                val s = a + b
                assertEquals("ASCII pair '$s'", referenceNormalize(s), TextMatch.normalizeFast(s))
            }
        }
        val samples = listOf(
            "", " ", "Rapport_été.pdf", "ÉTÉ", "Cœur.txt", "ŒUVRE", "Æther", "encyclopædia",
            "e\u0301", "A\u030A", "İstanbul", "ıI", "ﬁchier", "Straße", "Σίσυφος", "Москва",
            "日本語", "😀 Emoji", "a\u0301\u0327b", "ŒÆœæ", "ǅungla", "İ", "ß", "ﬀ", "①",
        )
        val atoms = listOf(
            "a", "Z", "9", "_", "-", ".", " ", "é", "É", "ç", "œ", "Œ", "æ", "Æ", "e\u0301",
            "ß", "Σ", "中", "😀", "\u0301", "\u0308", "İ", "ı", "ﬁ", "ǅ", "Å", "\u212A", "\u212B",
        )
        val random = kotlin.random.Random(20261223)
        val generated = List(500) {
            buildString {
                repeat(random.nextInt(0, 8)) { append(atoms[random.nextInt(atoms.size)]) }
            }
        }
        for (s in samples + generated) {
            assertEquals("échantillon '$s'", referenceNormalize(s), TextMatch.normalizeFast(s))
            assertEquals("normalize '$s'", referenceNormalize(s), TextMatch.normalize(s))
        }
    }

    @Test
    fun matchesBehavesLikeReferenceAcrossQueries() {
        val names = listOf(
            "Rapport_été.pdf", "Cœur.txt", "PHOTO.JPG", "ŒUVRE_2026.APK", "e\u0301le\u0300ve.txt",
            "ﬁchier.txt", "😀.png", "Æther.md", "Rapport_ETE.PDF", "a b c.txt",
        )
        val queries = listOf(
            "", " ", "   ", "ete", "ÉTÉ", "coeur", "COEUR", "oe", "oeuvre", "œuvre", "photo",
            "É", "\u0301", "\u0301\u0327", "jpg", "pdf", "rapport", "RAPPORT_ETE", "a b", "zz",
        )
        for (name in names) {
            for (query in queries) {
                assertEquals(
                    "name='$name' query='$query'",
                    referenceMatches(name, query),
                    TextMatch.matches(name, query),
                )
            }
        }
    }
}

class TrashPolicyTest {

    private val day = 24L * 60 * 60 * 1000

    @Test
    fun retentionIsThirtyDays() {
        val t0 = 1_000_000_000_000L
        assertEquals(t0 + 30 * day, TrashPolicy.expiresAt(t0))
        assertFalse(TrashPolicy.isExpired(t0, t0 + 29 * day))
        assertTrue(TrashPolicy.isExpired(t0, t0 + 30 * day))
        assertTrue(TrashPolicy.isExpired(t0, t0 + 31 * day))
        assertEquals(30, TrashPolicy.remainingDays(t0, t0))
        assertEquals(1, TrashPolicy.remainingDays(t0, t0 + 30 * day - 1))
        assertEquals(0, TrashPolicy.remainingDays(t0, t0 + 30 * day))
        assertEquals(0, TrashPolicy.remainingDays(t0, t0 + 40 * day))
    }
}

class ZipUtilsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun write(file: File, content: String) {
        file.parentFile?.mkdirs()
        file.writeText(content)
    }

    @Test
    fun createsListsAndExtractsArchive() {
        val root = tmp.root
        val src = File(root, "source").apply { mkdirs() }
        write(File(src, "a.txt"), "bonjour")
        write(File(src, "sous/b.txt"), "monde")
        write(File(File(src, "vide"), "c.bin"), "xyz")

        val zip = File(root, "archive.zip")
        ZipUtils.createZip(listOf(src), zip)
        assertTrue(zip.exists())
        assertFalse(File(root, "archive.zip.part").exists())

        val entries = ZipUtils.listEntries(zip)
        val names = entries.map { it.name }.toSet()
        assertTrue("source/a.txt" in names)
        assertTrue("source/sous/b.txt" in names)
        assertTrue("source/vide/c.bin" in names)
        assertTrue(entries.first { it.name == "source/sous/" }.isDir)
        assertEquals(7L, entries.first { it.name == "source/a.txt" }.size)

        val dest = File(root, "extrait")
        val count = ZipUtils.extract(zip, dest)
        assertEquals(3, count)
        assertEquals("bonjour", File(dest, "source/a.txt").readText())
        assertEquals("monde", File(dest, "source/sous/b.txt").readText())
    }

    @Test
    fun extractsOnlySelectedEntries() {
        val root = tmp.root
        val a = File(root, "a.txt").apply { writeText("A") }
        val b = File(root, "b.txt").apply { writeText("B") }
        val zip = File(root, "sel.zip")
        ZipUtils.createZip(listOf(a, b), zip)

        val dest = File(root, "out")
        val count = ZipUtils.extract(zip, dest, setOf("b.txt"))
        assertEquals(1, count)
        assertFalse(File(dest, "a.txt").exists())
        assertEquals("B", File(dest, "b.txt").readText())
    }

    @Test
    fun doesNotIncludeArchiveItself() {
        val root = tmp.root
        val folder = File(root, "dossier").apply { mkdirs() }
        write(File(folder, "x.txt"), "x")
        val zip = File(folder, "auto.zip")
        ZipUtils.createZip(listOf(folder), zip)
        val names = ZipUtils.listEntries(zip).map { it.name }
        assertTrue(names.any { it.endsWith("x.txt") })
        assertFalse(names.any { it.endsWith("auto.zip") })
        assertFalse(names.any { it.endsWith("auto.zip.part") })
    }

    @Test
    fun safeChildRejectsTraversal() {
        val base = File(tmp.root, "base").apply { mkdirs() }.canonicalPath
        val ok = ZipUtils.safeChild(base, "a/b.txt")
        assertEquals(File(base, "a/b.txt").canonicalPath, ok.canonicalPath)
        // Un chemin absolu dans l'archive est ramené sous la destination.
        assertEquals(File(base, "etc/passwd").canonicalPath, ZipUtils.safeChild(base, "/etc/passwd").canonicalPath)

        for (bad in listOf("../evil.txt", "a/../../evil.txt", "..\\evil.txt", "a\\..\\..\\evil.txt")) {
            try {
                ZipUtils.safeChild(base, bad)
                fail("Devrait refuser $bad")
            } catch (_: ZipUtils.ZipSafetyException) {
                // attendu
            }
        }
        try {
            ZipUtils.safeChild(base, "")
            fail("Devrait refuser un nom vide")
        } catch (_: ZipUtils.ZipSafetyException) {
        }
    }

    @Test
    fun duplicateTopLevelNamesGetUniqueEntriesInsteadOfFailing() {
        val root = tmp.root
        val first = File(root, "a/rapport.txt").apply { parentFile?.mkdirs(); writeText("premier") }
        val second = File(root, "b/rapport.txt").apply { parentFile?.mkdirs(); writeText("second") }
        val zip = File(root, "doublons.zip")

        ZipUtils.createZip(listOf(first, second), zip)

        val entries = ZipUtils.listEntries(zip).filter { !it.isDir }
        assertEquals(2, entries.size)
        assertEquals(setOf("rapport.txt", "rapport (1).txt"), entries.map { it.name }.toSet())
        val dest = File(root, "out")
        assertEquals(2, ZipUtils.extract(zip, dest))
        assertEquals("premier", File(dest, "rapport.txt").readText())
        assertEquals("second", File(dest, "rapport (1).txt").readText())
    }

    @Test
    fun symlinkLoopDoesNotRecurseInfinitelyOrDuplicateEntries() {
        val root = tmp.root
        val folder = File(root, "dossier").apply { mkdirs() }
        write(File(folder, "a.txt"), "contenu")
        val loop = File(folder, "boucle")
        val linkOk = try {
            Files.createSymbolicLink(loop.toPath(), folder.toPath())
            Files.isSymbolicLink(loop.toPath())
        } catch (_: Exception) {
            false
        }
        assumeTrue("Liens symboliques indisponibles sur cette plateforme (privilège Windows requis)", linkOk)

        val zip = File(root, "boucle.zip")
        ZipUtils.createZip(listOf(folder), zip)

        val names = ZipUtils.listEntries(zip).map { it.name }
        assertTrue("dossier/a.txt" in names)
        assertEquals(1, names.count { it == "dossier/a.txt" })
        assertFalse(names.any { it.startsWith("dossier/boucle/") })
    }

    @Test
    fun extractBlocksZipSlipEntry() {
        val root = tmp.root
        val evil = File(root, "evil.zip")
        ZipOutputStream(FileOutputStream(evil)).use { zos ->
            zos.putNextEntry(ZipEntry("ok.txt"))
            zos.write("ok".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("../intrus.txt"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }
        val dest = File(root, "cible")
        try {
            ZipUtils.extract(evil, dest)
            fail("L'extraction aurait dû être refusée")
        } catch (_: ZipUtils.ZipSafetyException) {
            // attendu
        }
        assertFalse(File(root, "intrus.txt").exists())
    }

    @Test
    fun unreadableZipIsDetected() {
        val bogus = File(tmp.root, "faux.zip").apply { writeText("pas un zip") }
        try {
            ZipUtils.listEntries(bogus)
            fail("La lecture d'un faux zip aurait dû échouer")
        } catch (_: Exception) {
            // attendu : ZipException / IOException
        }
    }
}

class FileOpsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun copyToDirAvoidsOverwriting() {
        val root = tmp.root
        val src = File(root, "src").apply { mkdirs() }
        File(src, "a.txt").writeText("nouveau")
        val dst = File(root, "dst").apply { mkdirs() }
        File(dst, "a.txt").writeText("ancien")

        val created = FileOps.copyToDir(listOf(File(src, "a.txt")), dst)
        assertEquals(listOf(File(dst, "a (1).txt")), created)
        assertEquals("ancien", File(dst, "a.txt").readText())
        assertEquals("nouveau", File(dst, "a (1).txt").readText())
    }

    @Test
    fun moveToDirSkipsItemsAlreadyThere() {
        val root = tmp.root
        val a = File(root, "a.txt").apply { writeText("A") }
        val b = File(root, "b.txt").apply { writeText("B") }
        val dst = File(root, "dst").apply { mkdirs() }

        val moved = FileOps.moveToDir(listOf(a, b), dst)
        assertEquals(listOf(File(dst, "a.txt"), File(dst, "b.txt")), moved.map { it.destination })
        assertEquals(listOf(a, b), moved.map { it.source })
        assertFalse(a.exists())
        assertTrue(File(dst, "a.txt").exists())

        val again = FileOps.moveToDir(listOf(File(dst, "a.txt")), dst)
        assertTrue(again.isEmpty())
        assertTrue(File(dst, "a.txt").exists())
    }

    @Test
    fun moveToDirReportsOnlyActuallyMovedItemsForPathRemapping() {
        val root = tmp.root
        val missing = File(root, "absent.txt")
        val a = File(root, "a.txt").apply { writeText("A") }
        val dst = File(root, "dst").apply { mkdirs() }
        val existing = File(dst, "a.txt").apply { writeText("déjà là") }

        val moved = FileOps.moveToDir(listOf(missing, File(existing.path), a), dst)
        assertEquals(1, moved.size)
        assertEquals(a, moved.single().source)
        assertEquals(File(dst, "a (1).txt"), moved.single().destination)
        assertEquals("A", File(dst, "a (1).txt").readText())
        assertEquals("déjà là", existing.readText())
    }

    @Test
    fun copyToDirRemovesPartialDestinationWhenCopyFails() {
        val root = tmp.root
        val src = File(root, "dossier").apply { mkdirs() }
        val first = File(src, "a.txt").apply { writeText("A") }
        val second = File(src, "b.txt").apply { writeText("B") }
        val dest = File(root, "dest").apply { mkdirs() }

        var deletedOther = false
        try {
            FileOps.copyToDir(listOf(src), dest) { name ->
                if (!deletedOther) {
                    deletedOther = true
                    // Supprime le fichier pas encore copié pour faire échouer la copie à mi-chemin.
                    val remaining = if (name == "a.txt") second else first
                    assertTrue(remaining.delete())
                }
            }
            fail("La copie aurait dû échouer")
        } catch (_: java.io.IOException) {
            // attendu : le second fichier a disparu pendant la copie
        }
        assertTrue(deletedOther)
        assertFalse("Le dossier de destination partiel doit être supprimé", File(dest, "dossier").exists())
        assertTrue("Aucun résidu ne doit rester dans la destination", dest.list().orEmpty().isEmpty())
        assertTrue("La source n'est pas supprimée par une copie en échec", src.exists())
    }

    @Test
    fun refusesToCopyOrMoveFolderIntoItself() {
        val root = tmp.root
        val folder = File(root, "dossier").apply { mkdirs() }
        val child = File(folder, "enfant").apply { mkdirs() }
        assertTrue(FileOps.isSameOrInside(child, folder))
        assertTrue(FileOps.isSameOrInside(folder, folder))
        assertFalse(FileOps.isSameOrInside(folder, child))
        try {
            FileOps.copyToDir(listOf(folder), child)
            fail("Copie dans soi-même refusée")
        } catch (_: FileOps.FileOpException) {
        }
        try {
            FileOps.moveToDir(listOf(folder), child)
            fail("Déplacement dans soi-même refusé")
        } catch (_: FileOps.FileOpException) {
        }
    }

    @Test
    fun copyToDirReportsCompletedItemsBeforeFailure() {
        val root = tmp.root
        val a = File(root, "a.txt").apply { writeText("A") }
        val dest = File(root, "dest").apply { mkdirs() }
        val inside = File(dest, "sous").apply { mkdirs() }
        val completed = ArrayList<FileOps.MoveResult>()
        try {
            // Le premier élément est copié, le second (dossier contenant la destination) est refusé.
            FileOps.copyToDir(listOf(a, dest), inside, onItemDone = { completed.add(it) })
            fail("La copie du dossier dans lui-même aurait dû échouer")
        } catch (_: FileOps.FileOpException) {
        }
        assertEquals(1, completed.size)
        assertEquals(a, completed.single().source)
        assertEquals(File(inside, "a.txt"), completed.single().destination)
        assertEquals("A", File(inside, "a.txt").readText())
    }

    @Test
    fun moveToDirReportsCompletedItemsBeforeFailure() {
        val root = tmp.root
        val a = File(root, "a.txt").apply { writeText("A") }
        val dest = File(root, "dest").apply { mkdirs() }
        val inside = File(dest, "sous").apply { mkdirs() }
        val completed = ArrayList<FileOps.MoveResult>()
        try {
            FileOps.moveToDir(listOf(a, dest), inside, onItemDone = { completed.add(it) })
            fail("Le déplacement du dossier dans lui-même aurait dû échouer")
        } catch (_: FileOps.FileOpException) {
        }
        assertEquals(1, completed.size)
        assertEquals(a, completed.single().source)
        assertEquals(File(inside, "a.txt"), completed.single().destination)
        assertFalse(a.exists())
        assertEquals("A", File(inside, "a.txt").readText())
    }

    @Test
    fun folderStatsAndDelete() {
        val root = tmp.root
        val folder = File(root, "f").apply { mkdirs() }
        File(folder, "a.txt").writeText("12345")
        File(folder, "sub").mkdirs()
        File(folder, "sub/b.txt").writeText("123")

        val (size, count) = FileOps.folderStats(folder)
        assertEquals(8L, size)
        assertEquals(3, count) // a.txt, dossier sub, sub/b.txt

        FileOps.deleteRecursive(folder)
        assertFalse(folder.exists())
    }
}

class DuplicatesFinderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun entryOf(file: File, hidden: Boolean = file.name.startsWith(".")): FileEntry {
        file.parentFile?.mkdirs()
        return FileEntry(file.absolutePath, file.name, file.length(), file.lastModified(), false, hidden = hidden)
    }

    @Test
    fun findsGroupsByContentNotJustSize() {
        val root = tmp.root
        val a1 = File(root, "a1.txt").apply { writeText("meme contenu") }
        val a2 = File(root, "dossier/a2.txt").apply { parentFile?.mkdirs(); writeText("meme contenu") }
        val b1 = File(root, "b1.txt").apply { writeText("autre texte!") } // même taille, contenu différent
        val c1 = File(root, "c1.txt").apply { writeText("unique") }

        val entries = listOf(a1, a2, b1, c1).map { entryOf(it) }
        val groups = DuplicatesFinder.find(entries)
        assertEquals(1, groups.size)
        val group = groups.first()
        assertEquals(setOf("a1.txt", "a2.txt"), group.files.map { it.name }.toSet())
        assertEquals(a1.length(), group.size)
        assertTrue(group.hash.isNotBlank())
    }

    @Test
    fun ignoresHiddenEmptyAndDirectories() {
        val root = tmp.root
        val visible = File(root, "v.txt").apply { writeText("donnees") }
        val hidden = File(root, ".cache").apply { writeText("donnees") }
        val empty1 = File(root, "e1.txt").apply { writeText("") }
        val empty2 = File(root, "e2.txt").apply { writeText("") }

        val entries = listOf(visible, hidden, empty1, empty2).map { entryOf(it) } +
            FileEntry(File(root, "dir").absolutePath, "dir", 0, 0, true)

        assertTrue(DuplicatesFinder.find(entries).isEmpty())

        // Le fichier caché n'est jamais considéré comme doublon, même seul avec son contenu.
        val onlyHiddenTwice = listOf(hidden, File(root, ".cache2").apply { writeText("donnees") }).map { entryOf(it) }
        assertTrue(DuplicatesFinder.find(onlyHiddenTwice).isEmpty())
    }

    @Test
    fun largeFilesSharingPrefixAreDistinguishedByFullHash() {
        val root = tmp.root
        val prefix = "x".repeat(70_000)
        val f1 = File(root, "gros1.bin").apply { writeText(prefix + "AAAA") }
        val f2 = File(root, "gros2.bin").apply { writeText(prefix + "AAAB") }
        val f3 = File(root, "gros3.bin").apply { writeText(prefix + "AAAA") }
        val groups = DuplicatesFinder.find(listOf(f1, f2, f3).map { entryOf(it) })
        assertEquals(1, groups.size)
        assertEquals(setOf("gros1.bin", "gros3.bin"), groups.first().files.map { it.name }.toSet())
    }

    @Test
    fun samePathNeverFormsADuplicateWithItself() {
        val f = File(tmp.root, "seul.bin").apply { writeText("contenu unique") }
        val entry = entryOf(f)
        assertTrue(DuplicatesFinder.find(listOf(entry, entry.copy())).isEmpty())
    }

    @Test
    fun ignoresStaleIndexSizesAndVerifiesActualFiles() {
        val root = tmp.root
        val a = File(root, "a.bin").apply { writeText("identique") }
        val b = File(root, "b.bin").apply { writeText("identique") }
        val c = File(root, "c.bin").apply { writeText("different") }
        val entries = listOf(
            entryOf(a).copy(size = 0, lastModified = 1),
            entryOf(b).copy(size = 999_999, lastModified = 1),
            entryOf(c).copy(size = 0),
        )
        val groups = DuplicatesFinder.find(entries)
        assertEquals(1, groups.size)
        assertEquals(setOf("a.bin", "b.bin"), groups.first().files.map { it.name }.toSet())
        assertEquals(a.length(), groups.first().size)
    }

    @Test
    fun oldestCopyIsListedFirstAsTheOneToKeep() {
        val root = tmp.root
        val original = File(root, "original.bin").apply { writeText("meme fichier") }
        val copie = File(root, "copie.bin").apply { writeText("meme fichier") }
        original.setLastModified(1_600_000_000_000L)
        copie.setLastModified(1_700_000_000_000L)
        val entries = listOf(entryOf(copie), entryOf(original)).sortedByDescending { it.lastModified }
        val groups = DuplicatesFinder.find(entries)
        assertEquals(1, groups.size)
        assertEquals("original.bin", groups.first().files.first().name)
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            (it.toInt() and 0xFF).toString(16).padStart(2, '0')
        }

    @Test
    fun digestHexFormatsUnsignedBytesAsLowerCaseFixedWidth() {
        val bytes = byteArrayOf(0x00, 0x0f, 0x0a, 0x7f, 0x80.toByte(), 0xa5.toByte(), 0xff.toByte())
        assertEquals("000f0a7f80a5ff", DuplicatesFinder.digestHex(bytes))
        assertEquals("", DuplicatesFinder.digestHex(ByteArray(0)))

        val hash = DuplicatesFinder.digestHex(MessageDigest.getInstance("SHA-256").digest("abc".toByteArray()))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash)
        assertEquals(64, hash.length)
        assertTrue(hash.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun smallFilesAreHashedOnceWithWholeContentAsFullSha256() {
        val root = tmp.root
        val bytes = byteArrayOf(0x00, 0x01, 0x0f, 0x7f, 0x80.toByte(), 0xa5.toByte(), 0xff.toByte()) +
            ByteArray(1_000) { (it % 251).toByte() }
        val a = File(root, "a.bin").apply { writeBytes(bytes) }
        val b = File(root, "b.bin").apply { writeBytes(bytes) }
        val c = File(root, "c.bin").apply { writeBytes(bytes.copyOf().also { it[0] = 1 }) }

        val groups = DuplicatesFinder.find(listOf(a, b, c).map { entryOf(it) })
        assertEquals(1, groups.size)
        assertEquals(setOf("a.bin", "b.bin"), groups.first().files.map { it.name }.toSet())
        assertEquals(bytes.size.toLong(), groups.first().size)
        assertEquals(sha256Hex(bytes), groups.first().hash)
    }

    @Test
    fun quickHashBoundarySplitsSmallAndLargeFilesCorrectly() {
        val root = tmp.root
        val boundary = 64 * 1024
        val content = ByteArray(boundary) { (it % 251).toByte() }
        val a = File(root, "a.bin").apply { writeBytes(content) }
        val b = File(root, "b.bin").apply { writeBytes(content) }
        val lastDifferent = File(root, "last.bin").apply {
            writeBytes(content.copyOf().also { it[boundary - 1] = (it[boundary - 1] + 1).toByte() })
        }

        val smallGroups = DuplicatesFinder.find(listOf(a, b, lastDifferent).map { entryOf(it) })
        assertEquals(1, smallGroups.size)
        assertEquals(setOf("a.bin", "b.bin"), smallGroups.first().files.map { it.name }.toSet())
        assertEquals(sha256Hex(content), smallGroups.first().hash)

        val above = ByteArray(boundary + 1) { (it % 251).toByte() }
        val x = File(root, "x.bin").apply { writeBytes(above) }
        val y = File(root, "y.bin").apply { writeBytes(above) }
        val z = File(root, "z.bin").apply {
            writeBytes(above.copyOf().also { it[boundary] = (it[boundary] + 1).toByte() })
        }

        val largeGroups = DuplicatesFinder.find(listOf(x, y, z).map { entryOf(it) })
        assertEquals(1, largeGroups.size)
        assertEquals(setOf("x.bin", "y.bin"), largeGroups.first().files.map { it.name }.toSet())
        assertEquals(sha256Hex(above), largeGroups.first().hash)
    }

    @Test
    fun sameSizeLargeFilesDifferingInFirstQuickBlockAreSeparated() {
        val root = tmp.root
        val base = ByteArray(70_000) { (it % 251).toByte() }
        val other = base.copyOf().also { it[10] = (it[10] + 1).toByte() }
        val a1 = File(root, "a1.bin").apply { writeBytes(base) }
        val a2 = File(root, "a2.bin").apply { writeBytes(base) }
        val b1 = File(root, "b1.bin").apply { writeBytes(other) }
        val b2 = File(root, "b2.bin").apply { writeBytes(other) }

        val groups = DuplicatesFinder.find(listOf(a1, b1, a2, b2).map { entryOf(it) })
        assertEquals(2, groups.size)
        val byHash = groups.associateBy { it.hash }
        assertEquals(setOf("a1.bin", "a2.bin"), byHash.getValue(sha256Hex(base)).files.map { it.name }.toSet())
        assertEquals(setOf("b1.bin", "b2.bin"), byHash.getValue(sha256Hex(other)).files.map { it.name }.toSet())
    }

    @Test
    fun sameCanonicalFileUnderTwoEntryPathsIsCountedOnce() {
        val root = tmp.root
        val dir = File(root, "sub").apply { mkdirs() }
        val original = File(root, "unique.bin").apply { writeText("meme contenu") }
        val alias = File(dir, "../unique.bin")
        val copy = File(root, "copie.bin").apply { writeText("meme contenu") }

        assertEquals(alias.canonicalPath, original.canonicalPath)
        val groups = DuplicatesFinder.find(listOf(entryOf(original), entryOf(alias), entryOf(copy)))
        assertEquals(1, groups.size)
        assertEquals(2, groups.first().files.size)
        assertEquals(setOf("unique.bin", "copie.bin"), groups.first().files.map { it.name }.toSet())
    }

    @Test
    fun progressEndsAtHundredAndIgnoresUniqueSizes() {
        val root = tmp.root
        val entries = ArrayList<FileEntry>()
        for (i in 0 until 9) {
            entries.add(entryOf(File(root, "p$i.bin").apply { writeText("unique-$i") }))
        }
        entries.add(entryOf(File(root, "solo.bin").apply { writeText("solo") }))

        val progress = ArrayList<Int>()
        DuplicatesFinder.find(entries) { progress.add(it) }
        assertTrue(progress.isNotEmpty())
        assertTrue(progress.all { it in 0..100 })
        assertEquals(100, progress.last())
    }

    @Test
    fun progressEndsAtHundredWhenNoSizeGroupExists() {
        val root = tmp.root
        // Tailles strictement différentes (1, 2, 3 octets) : aucun groupe de taille possible.
        val entries = listOf(
            entryOf(File(root, "a.bin").apply { writeText("1") }),
            entryOf(File(root, "b.bin").apply { writeText("22") }),
            entryOf(File(root, "c.bin").apply { writeText("333") }),
        )
        val progress = ArrayList<Int>()
        val groups = DuplicatesFinder.find(entries) { progress.add(it) }
        assertTrue(groups.isEmpty())
        assertEquals(listOf(100), progress)

        // Liste vide : la progression aboutit aussi à 100 %.
        val emptyProgress = ArrayList<Int>()
        assertTrue(DuplicatesFinder.find(emptyList()) { emptyProgress.add(it) }.isEmpty())
        assertEquals(listOf(100), emptyProgress)
    }

    @Test
    fun progressStaysWithinFirstHalfDuringQuickHashesThenFinishesAtHundred() {
        val root = tmp.root
        val content = ByteArray(70_000) { (it % 251).toByte() }
        val a = File(root, "gros-a.bin").apply { writeBytes(content) }
        val b = File(root, "gros-b.bin").apply { writeBytes(content) }

        val progress = ArrayList<Int>()
        val groups = DuplicatesFinder.find(listOf(entryOf(a), entryOf(b))) { progress.add(it) }
        assertEquals(1, groups.size)
        assertTrue(progress.isNotEmpty())
        assertTrue(progress.all { it in 0..100 })
        assertEquals(progress.sorted(), progress)
        assertEquals(100, progress.last())
        // La phase rapide (empreintes des 64 premiers Kio) plafonne à 50 % : les 100 % ne
        // tombent qu'après les hachages complets qui ont réellement confirmé le doublon.
        assertTrue("La phase rapide doit rester à 50 % au plus : $progress", progress.first() <= 50)
        assertEquals("La barre ne doit atteindre 100 % qu'en fin de phase complète", 1, progress.count { it == 100 })
    }
}

class DuplicateSelectionTest {

    private fun file(path: String, date: Long = 0) =
        FileEntry(path, path.substringAfterLast('/'), 100, date, false)

    private val first = file("/storage/emulated/0/DCIM/a.jpg", 100)
    private val second = file("/storage/emulated/0/Download/a.jpg", 200)
    private val third = file("/storage/emulated/0/Pictures/a.jpg", 300)
    private val group = DuplicateGroup("hash", 100, listOf(first, second, third))
    private val other = DuplicateGroup("hash2", 50, listOf(file("/x/b.bin"), file("/y/b.bin")))
    private val groups = listOf(group, other)

    @Test
    fun defaultSelectionKeepsFirstCopyOfEachGroup() {
        val checked = DuplicateSelection.defaultChecked(groups)
        assertEquals(setOf(second.path, third.path, other.files[1].path), checked)
        assertFalse(first.path in checked)
        assertFalse(other.files[0].path in checked)
    }

    @Test
    fun cannotCheckTheLastRemainingCopyOfAGroup() {
        val checked = mutableSetOf(second.path, third.path)
        assertFalse(DuplicateSelection.canCheck(groups, checked, first.path))
        checked.remove(third.path)
        assertTrue(DuplicateSelection.canCheck(groups, checked, first.path))
        assertTrue(DuplicateSelection.canCheck(groups, checked, "/ailleurs/z.txt"))
    }

    @Test
    fun fullyCheckedGroupsAreDetected() {
        val all = setOf(first.path, second.path, third.path, other.files[0].path, other.files[1].path)
        assertEquals(2, DuplicateSelection.fullyCheckedGroups(groups, all).size)
        val almost = all - third.path
        assertEquals(listOf(other), DuplicateSelection.fullyCheckedGroups(groups, almost))
    }

    @Test
    fun filesToTrashNeverEmptiesAGroup() {
        val all = setOf(first.path, second.path, third.path, other.files[0].path)
        val safe = DuplicateSelection.filesToTrash(groups, all)
        assertEquals(listOf(other.files[0].path), safe.map { it.path })
        assertTrue(DuplicateSelection.filesToTrash(groups, setOf(first.path, second.path, third.path)).isEmpty())
        assertEquals(
            setOf(second.path, third.path, other.files[1].path),
            DuplicateSelection.filesToTrash(groups, DuplicateSelection.defaultChecked(groups)).map { it.path }.toSet(),
        )
    }
}

class IndexQueriesTest {

    private val root = StorageRoot("/storage/emulated/0", "Stockage interne", false)
    private val entries = listOf(
        FileEntry("/storage/emulated/0/DCIM/photo.jpg", "photo.jpg", 2_000, 1, false, FileCategory.IMAGES),
        FileEntry("/storage/emulated/0/Download/doc.pdf", "doc.pdf", 5_000, 2, false, FileCategory.DOCUMENTS),
        FileEntry("/storage/emulated/0/Download/app.apk", "app.apk", 9_000, 3, false, FileCategory.APK),
        FileEntry("/storage/emulated/0/Download/été.jpg", "été.jpg", 1_000, 4, false, FileCategory.IMAGES),
        FileEntry("/storage/emulated/0/.secret/cache.jpg", "cache.jpg", 50_000, 5, false, FileCategory.IMAGES, hidden = true),
        FileEntry("/storage/emulated/0/Music/song.mp3", "song.mp3", 7_000, 6, false, FileCategory.AUDIO),
    )
    private val index = ScanIndex(entries, entries.filter { !it.isDir }, listOf(root), 0)

    @Test
    fun hiddenEntriesAreFilteredOut() {
        assertEquals(6, IndexQueries.visible(index, true).size)
        assertEquals(5, IndexQueries.visible(index, false).size)
        assertEquals(6, IndexQueries.visibleFiles(index, true).size)
        assertEquals(5, IndexQueries.visibleFiles(index, false).size)
    }

    @Test
    fun categoryCountsAndEntries() {
        val counts = IndexQueries.categoryCounts(index, includeHidden = false)
        assertEquals(2, counts[CategoryKey.IMAGES])
        assertEquals(0, counts[CategoryKey.VIDEOS])
        assertEquals(1, counts[CategoryKey.AUDIO])
        assertEquals(1, counts[CategoryKey.DOCUMENTS])
        assertEquals(1, counts[CategoryKey.APK])
        assertEquals(0, counts[CategoryKey.ARCHIVES])
        assertEquals(3, counts[CategoryKey.DOWNLOADS])

        val downloads = IndexQueries.categoryEntries(index, CategoryKey.DOWNLOADS, includeHidden = false)
        assertEquals(setOf("doc.pdf", "app.apk", "été.jpg"), downloads.map { it.name }.toSet())
        assertEquals(3, IndexQueries.categoryEntries(index, CategoryKey.IMAGES, includeHidden = true).size)
    }

    @Test
    fun breakdownAndLargestFiles() {
        val breakdown = IndexQueries.breakdown(index, includeHidden = false)
        assertEquals(FileCategory.IMAGES to 3_000L, FileCategory.IMAGES to breakdown[FileCategory.IMAGES])
        assertEquals(5_000L, breakdown[FileCategory.DOCUMENTS])
        assertEquals(0L, breakdown[FileCategory.ARCHIVES])
        assertEquals(53_000L, IndexQueries.breakdown(index, includeHidden = true)[FileCategory.IMAGES])

        val largest = IndexQueries.largestFiles(index, includeHidden = false, limit = 2)
        assertEquals(listOf("app.apk", "song.mp3"), largest.map { it.name })
        assertEquals(6, IndexQueries.largestFiles(index, includeHidden = true, limit = 20).size)
    }

    @Test
    fun searchRespectsScopeAndAccents() {
        assertEquals(listOf("été.jpg"), IndexQueries.search(index, "ETE", null, false).map { it.name })
        assertEquals(
            setOf("photo.jpg", "été.jpg"),
            IndexQueries.search(index, "jpg", "/storage/emulated/0", false).map { it.name }.toSet(),
        )
        val scoped = IndexQueries.search(index, "jpg", "/storage/emulated/0/Download", false)
        assertEquals(listOf("été.jpg"), scoped.map { it.name })
        assertTrue(IndexQueries.search(index, "cache", null, false).isEmpty())
        assertTrue(IndexQueries.search(index, "cache", "/storage/emulated/0", false).isEmpty())
        assertEquals(1, IndexQueries.search(index, "cache", "/storage/emulated/0", true).size)
        assertTrue(IndexQueries.search(index, "   ", null, true).isEmpty())
    }

    // --- Référence : sémantique de l'ancienne implémentation (filtres et tris complets) ---

    private fun referenceVisible(index: ScanIndex, includeHidden: Boolean): List<FileEntry> =
        if (includeHidden) index.entries else index.entries.filter { !it.hidden }

    private fun referenceVisibleFiles(index: ScanIndex, includeHidden: Boolean): List<FileEntry> =
        if (includeHidden) index.files else index.files.filter { !it.hidden }

    private fun referenceCategoryEntries(
        index: ScanIndex,
        key: CategoryKey,
        includeHidden: Boolean,
    ): List<FileEntry> {
        val files = referenceVisibleFiles(index, includeHidden)
        return when (key) {
            CategoryKey.DOWNLOADS -> files.filter { FileTypes.isInDownloadsDir(it.path) }
            else -> {
                val wanted = key.fileCategory ?: return emptyList()
                files.filter { it.category == wanted }
            }
        }
    }

    private fun referenceCategoryCounts(index: ScanIndex, includeHidden: Boolean): Map<CategoryKey, Int> {
        val files = referenceVisibleFiles(index, includeHidden)
        val counts = HashMap<CategoryKey, Int>()
        counts[CategoryKey.DOWNLOADS] = files.count { FileTypes.isInDownloadsDir(it.path) }
        for (key in CategoryKey.values()) {
            val type = key.fileCategory ?: continue
            counts[key] = files.count { it.category == type }
        }
        return counts
    }

    private fun referenceBreakdown(index: ScanIndex, includeHidden: Boolean): Map<FileCategory, Long> {
        val result = LinkedHashMap<FileCategory, Long>()
        for (category in FileCategory.values()) result[category] = 0L
        for (file in referenceVisibleFiles(index, includeHidden)) {
            result[file.category] = (result[file.category] ?: 0L) + file.size
        }
        return result
    }

    private fun referenceLargestFiles(
        index: ScanIndex,
        includeHidden: Boolean,
        limit: Int,
    ): List<FileEntry> =
        referenceVisibleFiles(index, includeHidden)
            .filter { it.size > 0 }
            .sortedByDescending { it.size }
            .take(limit)

    private fun referenceSearch(
        index: ScanIndex,
        query: String,
        scopeDir: String?,
        includeHidden: Boolean,
    ): List<FileEntry> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val scopePrefix = scopeDir?.trimEnd('/')?.plus("/")
        return referenceVisible(index, includeHidden).filter { entry ->
            if (scopePrefix != null && !entry.path.startsWith(scopePrefix)) {
                false
            } else {
                val nq = referenceNormalize(q)
                nq.isNotEmpty() && referenceNormalize(entry.name).contains(nq)
            }
        }
    }

    private val referenceQueries = listOf(
        "", "   ", "jpg", "JPG", "ETE", "été", "ÉTÉ", "coeur", "Cœur", "cache",
        "a", "é", "oe", "œ", ".", "x", "zzz", "rapport", "photo",
    )
    private val referenceScopes = listOf(
        null,
        "/storage/emulated/0",
        "/storage/emulated/0/",
        "/storage/emulated/0/Download",
        "/storage/emulated/0/Download/",
        "/storage/nope",
        "",
        "/",
    )
    private val referenceLimits = listOf(0, 1, 2, 5, 15, 20, 50)

    private fun assertQueriesMatchReference(
        index: ScanIndex,
        queries: List<String> = referenceQueries,
        scopes: List<String?> = referenceScopes,
        limits: List<Int> = referenceLimits,
    ) {
        for (includeHidden in listOf(false, true)) {
            val label = "hidden=$includeHidden"
            assertEquals("visible $label", referenceVisible(index, includeHidden), IndexQueries.visible(index, includeHidden))
            assertEquals(
                "visibleFiles $label",
                referenceVisibleFiles(index, includeHidden),
                IndexQueries.visibleFiles(index, includeHidden),
            )
            assertEquals(
                "categoryCounts $label",
                referenceCategoryCounts(index, includeHidden),
                IndexQueries.categoryCounts(index, includeHidden),
            )
            assertEquals("breakdown $label", referenceBreakdown(index, includeHidden), IndexQueries.breakdown(index, includeHidden))
            for (key in CategoryKey.values()) {
                assertEquals(
                    "categoryEntries $key $label",
                    referenceCategoryEntries(index, key, includeHidden),
                    IndexQueries.categoryEntries(index, key, includeHidden),
                )
            }
            for (limit in limits) {
                assertEquals(
                    "largestFiles limit=$limit $label",
                    referenceLargestFiles(index, includeHidden, limit),
                    IndexQueries.largestFiles(index, includeHidden, limit),
                )
            }
            for (scope in scopes) {
                for (q in queries) {
                    assertEquals(
                        "search q='$q' scope=$scope $label",
                        referenceSearch(index, q, scope, includeHidden),
                        IndexQueries.search(index, q, scope, includeHidden),
                    )
                }
            }
        }
    }

    @Test
    fun matchesReferenceOnEmptySingleDirOnlyAndHiddenOnlyIndexes() {
        val empty = ScanIndex(emptyList(), emptyList(), listOf(root), 0)
        assertQueriesMatchReference(
            empty,
            queries = listOf("", "   ", "a", "é", "jpg"),
            scopes = listOf(null, "/storage/emulated/0"),
            limits = referenceLimits,
        )

        val singleName = "Rapport_été_2026.PDF"
        val single = FileEntry(
            "/storage/emulated/0/Download/$singleName",
            singleName,
            123L,
            1L,
            false,
            FileCategory.DOCUMENTS,
        )
        val singleIndex = ScanIndex(listOf(single), listOf(single), listOf(root), 0)
        assertQueriesMatchReference(
            singleIndex,
            queries = listOf("", "   ", "ETE", "été", "RAPPORT", "pdf", "coeur", "oe", "2026", "zz"),
            scopes = listOf(
                null,
                "/storage/emulated/0",
                "/storage/emulated/0/Download",
                "/storage/emulated/0/Download/",
                "/storage/emulated/0/Music",
                "",
            ),
            limits = listOf(0, 1, 2, 15, 20),
        )

        val dirOnly = FileEntry("/storage/emulated/0/DCIM", "DCIM", 0L, 1L, true, FileCategory.OTHER)
        val dirOnlyIndex = ScanIndex(listOf(dirOnly), emptyList(), listOf(root), 0)
        assertQueriesMatchReference(
            dirOnlyIndex,
            queries = listOf("dci", "zzz", ""),
            scopes = listOf(null, "/storage/emulated/0"),
            limits = listOf(0, 1, 15),
        )

        val hiddenFiles = listOf(
            FileEntry(
                "/storage/emulated/0/.secret/Cœur.JPG",
                "Cœur.JPG",
                50_000L,
                2L,
                false,
                FileCategory.IMAGES,
                hidden = true,
            ),
            FileEntry(
                "/storage/emulated/0/Download/.hidden.pdf",
                ".hidden.pdf",
                7_000L,
                3L,
                false,
                FileCategory.DOCUMENTS,
                hidden = true,
            ),
        )
        val hiddenDir = FileEntry("/storage/emulated/0/.secret", ".secret", 0L, 1L, true, FileCategory.OTHER, hidden = true)
        val hiddenOnly = ScanIndex(listOf(hiddenDir) + hiddenFiles, hiddenFiles, listOf(root), 0)
        assertQueriesMatchReference(
            hiddenOnly,
            queries = listOf("coeur", "COEUR", "cache", "secret", "hidden", "jpg", "   "),
            scopes = listOf(null, "/storage/emulated/0", "/storage/emulated/0/Download", "/storage/emulated/0/Music"),
            limits = listOf(0, 1, 15, 20),
        )

        assertQueriesMatchReference(index)
    }

    @Test
    fun matchesReferenceOnTiedSizesAndLimitsBeyondPrecomputedTop() {
        val files = (0 until 40).map { i ->
            val folder = if (i % 3 == 0) "Download" else "DCIM"
            val suffix = if (i % 5 == 0) "Été.jpg" else "photo.png"
            val name = "fichier_${i}_$suffix"
            FileEntry(
                "/storage/emulated/0/$folder/$name",
                name,
                if (i % 10 == 0) 0L else (i % 4).toLong() * 1_000L,
                i.toLong(),
                false,
                if (i % 2 == 0) FileCategory.IMAGES else FileCategory.DOCUMENTS,
                hidden = i % 7 == 0,
            )
        }
        val hiddenDir = FileEntry("/storage/emulated/0/.cache", ".cache", 0L, 99L, true, FileCategory.OTHER, hidden = true)
        val tied = ScanIndex(listOf(hiddenDir) + files, files, listOf(root), 0)
        assertQueriesMatchReference(tied, limits = referenceLimits)
    }

    private fun syntheticIndex(seed: Int, fileCount: Int, dirCount: Int): ScanIndex {
        val random = kotlin.random.Random(seed)
        val rootPath = "/storage/emulated/0"
        val folders = listOf(
            "", "DCIM", "Download", "Downloads", "Music", "Documents",
            "Sub/Download", "MyDownloads", "Downloaded", "Temp",
        )
        val atoms = listOf(
            "a", "Z", "é", "É", "ç", "œ", "Œ", "æ", "e\u0301", "ß", "_", "-", ".", "1",
            "photo", "Rapport", "fichier", "JPG", "pdf", "apk", "zip",
        )
        val categories = FileCategory.values()
        val entries = ArrayList<FileEntry>()
        val files = ArrayList<FileEntry>()
        for (i in 0 until dirCount) {
            val folder = folders[random.nextInt(folders.size)]
            val name = if (i % 5 == 0) ".cache$i" else "Dossier_${i}_é"
            val path = if (folder.isEmpty()) "$rootPath/$name" else "$rootPath/$folder/$name"
            entries.add(
                FileEntry(
                    path,
                    name,
                    0L,
                    i.toLong(),
                    isDir = true,
                    category = FileCategory.OTHER,
                    hidden = i % 5 == 0 || i % 7 == 0,
                ),
            )
        }
        for (i in 0 until fileCount) {
            val folder = folders[random.nextInt(folders.size)]
            val base = buildString {
                repeat(random.nextInt(1, 4)) { append(atoms[random.nextInt(atoms.size)]) }
            }
            val name = base + "_$i." + listOf("jpg", "mp4", "mp3", "pdf", "apk", "zip", "bin")[i % 7]
            val path = if (folder.isEmpty()) "$rootPath/$name" else "$rootPath/$folder/$name"
            val size = when {
                i % 11 == 0 -> 0L
                i % 4 == 0 -> (i % 6).toLong() * 100L
                else -> random.nextLong(1L, 50_000L)
            }
            val entry = FileEntry(
                path,
                name,
                size,
                i.toLong(),
                isDir = false,
                category = categories[random.nextInt(categories.size)],
                hidden = i % 9 == 0,
            )
            entries.add(entry)
            files.add(entry)
        }
        return ScanIndex(entries, files, listOf(root), 0)
    }

    @Test
    fun matchesReferenceOnSyntheticRandomIndex() {
        val synthetic = syntheticIndex(seed = 20261223, fileCount = 180, dirCount = 24)
        assertQueriesMatchReference(synthetic)
    }

    @Test
    fun singlePassAggregatesKeepOrderCountsImmutabilityAndTieBreaks() {
        val visibleBigA = FileEntry(
            "/storage/emulated/0/Download/photo.jpg", "photo.jpg", 500, 1, false, FileCategory.IMAGES,
        )
        val hiddenBig = FileEntry(
            "/storage/emulated/0/.secret/hidden.jpg", "hidden.jpg", 900, 2, false, FileCategory.IMAGES,
            hidden = true,
        )
        val visibleBigB = FileEntry(
            "/storage/emulated/0/DCIM/photo2.jpg", "photo2.jpg", 500, 3, false, FileCategory.IMAGES,
        )
        val zero = FileEntry(
            "/storage/emulated/0/Music/zero.mp3", "zero.mp3", 0, 4, false, FileCategory.AUDIO,
        )
        val hiddenDoc = FileEntry(
            "/storage/emulated/0/Download/.doc.pdf", ".doc.pdf", 100, 5, false, FileCategory.DOCUMENTS,
            hidden = true,
        )
        val dir = FileEntry("/storage/emulated/0/DCIM", "DCIM", 0, 6, true, FileCategory.OTHER)
        val fileList = listOf(visibleBigA, hiddenBig, visibleBigB, zero, hiddenDoc)
        val index = ScanIndex(listOf(dir) + fileList, fileList, listOf(root), 0)

        val imagesVisible = IndexQueries.categoryEntries(index, CategoryKey.IMAGES, includeHidden = false)
        assertEquals(listOf("photo.jpg", "photo2.jpg"), imagesVisible.map { it.name })
        assertEquals(
            listOf("photo.jpg"),
            IndexQueries.categoryEntries(index, CategoryKey.DOWNLOADS, includeHidden = false).map { it.name },
        )
        assertEquals(
            listOf("photo.jpg", ".doc.pdf"),
            IndexQueries.categoryEntries(index, CategoryKey.DOWNLOADS, includeHidden = true).map { it.name },
        )
        try {
            @Suppress("UNCHECKED_CAST")
            (imagesVisible as MutableList<FileEntry>).add(visibleBigA)
            fail("La liste des catégories doit être non modifiable")
        } catch (_: UnsupportedOperationException) {
        }
        try {
            @Suppress("UNCHECKED_CAST")
            (IndexQueries.categoryCounts(index, true) as MutableMap<CategoryKey, Int>)[CategoryKey.IMAGES] = 99
            fail("Les compteurs doivent être non modifiables")
        } catch (_: UnsupportedOperationException) {
        }

        assertEquals(2, IndexQueries.categoryCounts(index, false)[CategoryKey.IMAGES])
        assertEquals(3, IndexQueries.categoryCounts(index, true)[CategoryKey.IMAGES])
        assertEquals(1, IndexQueries.categoryCounts(index, false)[CategoryKey.DOWNLOADS])
        assertEquals(2, IndexQueries.categoryCounts(index, true)[CategoryKey.DOWNLOADS])
        assertEquals(0, IndexQueries.categoryCounts(index, false)[CategoryKey.VIDEOS])

        assertEquals(1_000L, IndexQueries.breakdown(index, false)[FileCategory.IMAGES])
        assertEquals(1_900L, IndexQueries.breakdown(index, true)[FileCategory.IMAGES])
        assertEquals(0L, IndexQueries.breakdown(index, false)[FileCategory.DOCUMENTS])
        assertEquals(100L, IndexQueries.breakdown(index, true)[FileCategory.DOCUMENTS])

        assertEquals(
            listOf("photo.jpg", "photo2.jpg"),
            IndexQueries.largestFiles(index, false, 15).map { it.name },
        )
        assertEquals(
            listOf("hidden.jpg", "photo.jpg", "photo2.jpg", ".doc.pdf"),
            IndexQueries.largestFiles(index, true, 15).map { it.name },
        )

        assertEquals(
            listOf("photo.jpg"),
            IndexQueries.search(index, "PHOTO", "/storage/emulated/0/Download", false).map { it.name },
        )
    }

    @Test
    fun largestFilesNegativeLimitStillFailsLikeTake() {
        try {
            IndexQueries.largestFiles(index, includeHidden = false, limit = -1)
            fail("Un limit négatif doit être refusé comme take(-1)")
        } catch (_: IllegalArgumentException) {
            // Comportement identique à l'implémentation de référence.
        }
    }
}
