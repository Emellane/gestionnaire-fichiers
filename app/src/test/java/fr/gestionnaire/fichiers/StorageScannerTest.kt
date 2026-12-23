package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.core.FileTypes
import fr.gestionnaire.fichiers.core.StorageScanner
import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.ScanIndex
import fr.gestionnaire.fichiers.model.StorageRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

/**
 * Vérification du scanner NIO (Lot 3) sur JVM pure : équivalence exacte avec l'ancien
 * parcours `File.listFiles()` sur un arbre temporaire, y compris racines imbriquées,
 * et comportement sur liens symboliques (boucles, liens cassés) quand le système les permet.
 */
class StorageScannerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun file(base: File, relative: String, content: String): File =
        File(base, relative).apply {
            parentFile?.mkdirs()
            writeText(content)
        }

    private fun rootDef(dir: File): StorageRoot =
        StorageRoot(dir.absolutePath, dir.name.ifEmpty { "volume" }, false)

    /**
     * Oracle : copie fidèle de l'ancien scanner `File.listFiles()` / `canonicalPath` /
     * `isDirectory` / `length` / `lastModified` / `listFiles` en pile, avant le Lot 3.
     */
    private fun legacyBuildIndex(roots: List<StorageRoot>): ScanIndex {
        val entries = ArrayList<FileEntry>()
        val files = ArrayList<FileEntry>()
        val visited = HashSet<String>()
        val now = System.currentTimeMillis()

        for (root in roots) {
            val rootDir = File(root.path)
            if (!rootDir.exists() || !rootDir.isDirectory) continue
            val rootCanonical = runCatching { rootDir.canonicalPath }.getOrDefault(rootDir.absolutePath)
            if (!visited.add(rootCanonical)) continue

            val stack = ArrayDeque<Pair<File, Boolean>>()
            stack.add(rootDir to false)
            while (stack.isNotEmpty()) {
                val (dir, parentHidden) = stack.removeLast()
                val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
                for (child in children) {
                    val name = child.name
                    if (name.isEmpty()) continue
                    val isDir = runCatching { child.isDirectory }.getOrDefault(false)
                    if (isDir && name in setOf("Android", ".thumbnails")) continue
                    val canonical = runCatching { child.canonicalPath }.getOrDefault(child.absolutePath)
                    val hidden = parentHidden || name.startsWith(".")
                    if (isDir) {
                        if (!visited.add(canonical)) continue
                        val modified = runCatching { child.lastModified() }.getOrDefault(0L)
                        entries.add(
                            FileEntry(
                                path = child.absolutePath,
                                name = name,
                                size = 0L,
                                lastModified = modified,
                                isDir = true,
                                category = FileCategory.OTHER,
                                hidden = hidden,
                            ),
                        )
                        stack.add(child to hidden)
                    } else {
                        val size = runCatching { child.length() }.getOrDefault(0L)
                        val modified = runCatching { child.lastModified() }.getOrDefault(0L)
                        val entry = FileEntry(
                            path = child.absolutePath,
                            name = name,
                            size = size,
                            lastModified = modified,
                            isDir = false,
                            category = FileTypes.categoryFor(name, false),
                            hidden = hidden,
                        )
                        entries.add(entry)
                        files.add(entry)
                    }
                }
            }
        }
        return ScanIndex(entries = entries, files = files, roots = roots, createdAt = now)
    }

    private fun assertSameIndex(expected: ScanIndex, actual: ScanIndex) {
        assertEquals(expected.roots, actual.roots)
        assertEquals(expected.entries, actual.entries)
        assertEquals(expected.files, actual.files)
        assertEquals(actual.files.size, actual.files.count { !it.isDir })
        assertTrue(actual.createdAt > 0L)
        assertEquals(actual.entries.size, actual.files.size + actual.entries.count { it.isDir })
    }

    private fun sampleTree(): File {
        val root = File(tmp.root, "volume")
        root.mkdirs()
        file(root, "a.jpg", "abc").setLastModified(1_600_000_000_000L)
        file(root, "note.txt", "salut")
        file(root, ".cache", "x")
        file(root, "Android/secret.txt", "caché")
        file(root, ".thumbnails/x.jpg", "miniature")
        file(root, "sub/b.bin", "12")
        file(root, "sub/Android/deep.txt", "profond")
        file(root, "sub/.hiddenDir/c.txt", "3")
        file(root, "sub/.hiddenDir/.inner", "4")
        file(root, "sub/.secret", "s")
        file(root, "sub/emptyDir/.keep", "")
        file(root, "Photos.jpg/inside.txt", "photo")
        file(root, "deep/l1/l2/l3/l3.dat", "0123456789")
        file(root, "Rapport été.pdf", "pdf")
        File(root, "vide").mkdirs()
        return root
    }

    @Test
    fun nioScannerMatchesLegacyTreeExactly() {
        val root = sampleTree()
        val roots = listOf(rootDef(root))

        val expected = legacyBuildIndex(roots)
        val actual = StorageScanner.buildIndex(roots)
        assertSameIndex(expected, actual)

        // Le contenu de référence couvre bien fichiers, dossiers, cachés, exclusions et accents.
        val names = actual.entries.map { it.name }
        assertTrue(
            names.containsAll(
                listOf("a.jpg", "note.txt", ".cache", "b.bin", "c.txt", "emptyDir", "inside.txt", "l3.dat", "Rapport été.pdf", "vide"),
            ),
        )
        assertFalse(names.any { it == "Android" || it == ".thumbnails" || it == "secret.txt" || it == "x.jpg" || it == "deep.txt" })
        assertEquals(actual.entries.size, actual.entries.map { it.path }.distinct().size)

        val files = actual.files.associateBy { it.name }
        assertEquals(3L, files.getValue("a.jpg").size)
        assertEquals(1_600_000_000_000L, files.getValue("a.jpg").lastModified)
        assertEquals(FileCategory.IMAGES, files.getValue("a.jpg").category)
        assertEquals(10L, files.getValue("l3.dat").size)
        assertEquals(FileCategory.DOCUMENTS, files.getValue("Rapport été.pdf").category)
        assertTrue(files.getValue(".cache").hidden)
        assertTrue(files.getValue("c.txt").hidden)
        assertTrue(files.getValue(".inner").hidden)
        assertTrue(files.getValue(".secret").hidden)
        assertFalse(files.getValue("b.bin").hidden)
        assertTrue(actual.entries.single { it.name == "Photos.jpg" }.isDir)
        assertTrue(actual.entries.single { it.name == ".hiddenDir" }.hidden)
        assertEquals(File(root, "sub/.hiddenDir").absolutePath, actual.entries.single { it.name == ".hiddenDir" }.path)
    }

    @Test
    fun directoryStreamOrderMatchesLegacyListFilesOrderOnFixture() {
        val root = sampleTree()
        val dirs = listOf(root, File(root, "sub"), File(root, "deep/l1/l2/l3"), File(root, "sub/.hiddenDir"))
        for (dir in dirs) {
            val legacyOrder = dir.listFiles()!!.map { it.name }
            val streamOrder = Files.newDirectoryStream(dir.toPath()).use { stream -> stream.map { it.fileName.toString() } }
            assertEquals("Ordre des entrées de $dir", legacyOrder, streamOrder)
        }
    }

    @Test
    fun nestedDuplicateAndSpecialRootsMatchLegacyInBothOrders() {
        val root = sampleTree()
        val second = File(tmp.root, "volume2").apply { mkdirs() }
        file(second, "z.txt", "zz")
        file(second, "Dossier/y.bin", "y")
        val nested = File(root, "sub")
        val missing = File(tmp.root, "absent")
        val regularFile = File(root, "a.jpg")

        val rootDef = rootDef(root)
        val secondDef = rootDef(second)
        val nestedDef = rootDef(nested)
        val missingDef = StorageRoot(missing.absolutePath, "Absent", true)
        val fileDef = StorageRoot(regularFile.absolutePath, "Fichier", false)

        val cases = listOf(
            emptyList(),
            listOf(rootDef),
            listOf(rootDef, secondDef),
            listOf(rootDef, nestedDef),
            listOf(nestedDef, rootDef),
            listOf(rootDef, rootDef),
            listOf(secondDef, rootDef, nestedDef, secondDef),
            listOf(missingDef),
            listOf(fileDef),
            listOf(missingDef, fileDef, rootDef),
        )
        for (roots in cases) {
            val expected = legacyBuildIndex(roots)
            val actual = StorageScanner.buildIndex(roots)
            assertSameIndex(expected, actual)
        }

        // Un dossier déjà visité n'est jamais réémis, quel que soit l'ordre des racines.
        val parentFirst = StorageScanner.buildIndex(listOf(rootDef, nestedDef))
        assertEquals(1, parentFirst.entries.count { it.path == nested.absolutePath })
        val nestedFirst = StorageScanner.buildIndex(listOf(nestedDef, rootDef))
        // La racine emboîtée n'est jamais listée comme enfant ; ses descendants ne sont parcourus qu'une fois.
        assertEquals(0, nestedFirst.entries.count { it.path == nested.absolutePath })
        assertEquals(1, nestedFirst.entries.count { it.name == "b.bin" })
        assertEquals(nestedFirst.entries.map { it.path }.distinct().size, nestedFirst.entries.size)

        // Racine fichier ou absente : aucun élément, mais les racines demandées sont conservées.
        val fileOnly = StorageScanner.buildIndex(listOf(fileDef))
        assertTrue(fileOnly.entries.isEmpty())
        assertTrue(fileOnly.files.isEmpty())
        assertEquals(listOf(fileDef), fileOnly.roots)
        val missingOnly = StorageScanner.buildIndex(listOf(missingDef))
        assertTrue(missingOnly.entries.isEmpty())
        assertEquals(listOf(missingDef), missingOnly.roots)
    }

    private fun createSymlink(link: File, target: File): Boolean {
        link.parentFile?.mkdirs()
        return try {
            Files.createSymbolicLink(link.toPath(), target.toPath())
            Files.isSymbolicLink(link.toPath())
        } catch (_: Exception) {
            false
        }
    }

    @Test
    fun symlinkedFilesAndDirectoriesMatchLegacyWithoutDuplicateTraversal() {
        val root = File(tmp.root, "volume").apply { mkdirs() }
        file(root, "real/file.txt", "hello")
        val outside = File(tmp.root, "outside")
        file(outside, "in.txt", "inside")
        file(outside, "nested/deep.dat", "deep")

        val linkFile = File(root, "linkFile")
        val linkDir = File(root, "linkDir")
        val linkOutside = File(root, "linkOutside")
        val okFile = createSymlink(linkFile, File(root, "real/file.txt"))
        val okDir = createSymlink(linkDir, File(root, "real"))
        val okOutside = createSymlink(linkOutside, outside)
        assumeTrue("Liens symboliques indisponibles sur cette plateforme (privilège Windows requis)", okFile && okDir && okOutside)

        val roots = listOf(rootDef(root))
        val expected = legacyBuildIndex(roots)
        val actual = StorageScanner.buildIndex(roots)
        assertSameIndex(expected, actual)

        // Le lien vers un dossier déjà visité n'est pas parcouru deux fois.
        assertEquals(1, actual.entries.count { it.name == "file.txt" })
        // Le lien vers un dossier externe est parcouru sous son chemin de lien.
        val viaLink = actual.files.filter { it.path.startsWith(linkOutside.absolutePath) }.map { it.name }.toSet()
        assertEquals(setOf("in.txt", "deep.dat"), viaLink)
        val linkedFile = actual.files.single { it.name == "linkFile" }
        assertEquals("hello", File(linkedFile.path).readText())
        assertEquals(5L, linkedFile.size)
        assertFalse(linkedFile.hidden)
    }

    @Test
    fun symlinkLoopAndBrokenLinkTerminateMatchLegacyAndStayAsFile() {
        val root = File(tmp.root, "volume").apply { mkdirs() }
        file(root, "sub/data.txt", "data")

        val loopRoot = File(root, "loopRoot")
        val broken = File(root, "brokenLink")
        val okLoop = createSymlink(loopRoot, root)
        val okBroken = createSymlink(broken, File(tmp.root, "nowhere/absent.txt"))
        assumeTrue("Liens symboliques indisponibles sur cette plateforme (privilège Windows requis)", okLoop && okBroken)

        val roots = listOf(rootDef(root))
        val expected = legacyBuildIndex(roots)
        val actual = StorageScanner.buildIndex(roots)
        assertSameIndex(expected, actual)

        // Boucle : une seule entrée de dossier, parcours terminé sans récursion infinie.
        val loopEntry = actual.entries.single { it.path == loopRoot.absolutePath }
        assertTrue(loopEntry.isDir)
        assertEquals(1, actual.files.count { it.name == "data.txt" })
        // Lien cassé : fichier vide de date nulle, comme l'ancien scanner.
        val brokenEntry = actual.entries.single { it.path == broken.absolutePath }
        assertFalse(brokenEntry.isDir)
        assertEquals(0L, brokenEntry.size)
        assertEquals(0L, brokenEntry.lastModified)
    }
}
