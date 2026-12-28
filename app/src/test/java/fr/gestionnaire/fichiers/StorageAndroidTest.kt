package fr.gestionnaire.fichiers

import android.content.Context
import android.os.Environment
import android.os.Looper
import fr.gestionnaire.fichiers.core.IndexStore
import fr.gestionnaire.fichiers.core.StorageRoots
import fr.gestionnaire.fichiers.core.StorageScanner
import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.ScanIndex
import fr.gestionnaire.fichiers.model.StorageRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File

/** Volumes, parcours du stockage (index) et cache d'index sous Android/Robolectric. */
@RunWith(RobolectricTestRunner::class)
class StorageAndroidTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
    }

    private fun file(base: File, relative: String, content: String): File =
        File(base, relative).apply {
            parentFile?.mkdirs()
            writeText(content)
        }

    private fun sampleRoot(): File {
        val root = File(tmp.root, "volume")
        root.mkdirs()
        file(root, "a.jpg", "abc")
        file(root, "note.txt", "salut")
        file(root, ".cache", "x")
        file(root, "Android/secret.txt", "caché")
        file(root, ".thumbnails/x.jpg", "miniature")
        file(root, "sub/b.bin", "12")
        file(root, "sub/Android/deep.txt", "profond")
        file(root, "sub/.hiddenDir/c.txt", "3")
        File(root, "vide").mkdirs()
        return root
    }

    @Test
    fun scanIndexesFilesAndFoldersWithExclusionsAndHiddenFlag() {
        val root = sampleRoot()
        val roots = listOf(StorageRoot(root.absolutePath, "Test", false))
        val index = StorageScanner.buildIndex(context, roots)

        assertEquals(roots, index.roots)
        assertTrue(index.createdAt > 0L)
        val files = index.files.associateBy { it.name }
        assertEquals(setOf("a.jpg", "note.txt", ".cache", "b.bin", "c.txt"), files.keys)

        val dirs = index.entries.filter { it.isDir }.associateBy { it.name }
        assertEquals(setOf("sub", ".hiddenDir", "vide"), dirs.keys)

        // Les dossiers exclus ne figurent nulle part, à aucun niveau.
        val names = index.entries.map { it.name }.toSet()
        assertTrue(names.none { it == "Android" || it == ".thumbnails" })
        assertTrue(index.entries.none { it.name == "secret.txt" || it.name == "x.jpg" || it.name == "deep.txt" })

        val a = files.getValue("a.jpg")
        assertEquals(FileCategory.IMAGES, a.category)
        assertEquals(3L, a.size)
        assertFalse(a.hidden)
        assertFalse(a.isDir)

        val note = files.getValue("note.txt")
        assertEquals(FileCategory.DOCUMENTS, note.category)
        assertEquals(5L, note.size)
        assertFalse(note.hidden)

        // Fichier caché : inclus dans l'index mais marqué caché.
        assertTrue(files.getValue(".cache").hidden)
        // Dossier caché et ses descendants : marqués cachés.
        assertTrue(dirs.getValue(".hiddenDir").hidden)
        assertTrue(files.getValue("c.txt").hidden)
        assertEquals(File(root, "sub/.hiddenDir/c.txt").absolutePath, files.getValue("c.txt").path)
        assertFalse(dirs.getValue("sub").hidden)
        assertFalse(files.getValue("b.bin").hidden)

        assertEquals(index.files.size + dirs.size, index.entries.size)
        assertEquals(2L, files.getValue("b.bin").size)
    }

    @Test
    fun scanDeduplicatesRootsAndSkipsMissingOrEmptyOnes() {
        val root = sampleRoot()
        val rootDef = StorageRoot(root.absolutePath, "Test", false)

        val twice = StorageScanner.buildIndex(context, listOf(rootDef, rootDef))
        val once = StorageScanner.buildIndex(context, listOf(rootDef))
        assertEquals(once.entries.map { it.path }.toSet(), twice.entries.map { it.path }.toSet())
        assertEquals(once.entries.size, twice.entries.size)

        val missing = StorageRoot(File(tmp.root, "absent").absolutePath, "Absent", false)
        val emptyDir = File(tmp.root, "vide").apply { mkdirs() }
        val empty = StorageScanner.buildIndex(
            context,
            listOf(missing, StorageRoot(emptyDir.absolutePath, "Vide", false)),
        )
        assertTrue(empty.entries.isEmpty())
        assertTrue(empty.files.isEmpty())
        assertEquals(2, empty.roots.size)
    }

    @Test
    fun rootForChoosesMostSpecificVolumeWithPathBoundary() {
        val roots = listOf(
            StorageRoot("/storage/emulated/0", "Stockage interne", false),
            StorageRoot("/storage/AB12-3456", "Carte SD", true),
            StorageRoot("/storage/emulated/0/Download", "Téléchargements", false),
        )
        assertEquals(roots[0], StorageRoots.rootFor(roots, "/storage/emulated/0"))
        assertEquals(roots[0], StorageRoots.rootFor(roots, "/storage/emulated/0/Documents/a.txt"))
        assertEquals(roots[2], StorageRoots.rootFor(roots, "/storage/emulated/0/Download"))
        assertEquals(roots[2], StorageRoots.rootFor(roots, "/storage/emulated/0/Download/fichier.bin"))
        assertEquals(roots[1], StorageRoots.rootFor(roots, "/storage/AB12-3456"))
        assertEquals(roots[1], StorageRoots.rootFor(roots, "/storage/AB12-3456/DCIM/photo.jpg"))

        // Un simple préfixe de nom ne doit pas être rattaché au volume.
        assertNull(StorageRoots.rootFor(roots, "/storage/emulated/00"))
        assertNull(StorageRoots.rootFor(roots, "/storage/AB12-34567"))
        assertNull(StorageRoots.rootFor(roots, "/stockage/autre"))
        assertNull(StorageRoots.rootFor(emptyList(), "/storage/emulated/0"))

        // Chemins normalisés avec un slash final sur la racine.
        val trailing = listOf(StorageRoot("/storage/AB12-3456/", "Carte SD", true))
        assertEquals(trailing[0], StorageRoots.rootFor(trailing, "/storage/AB12-3456/DCIM"))
        assertNull(StorageRoots.rootFor(trailing, "/storage/AB12-3456"))
    }

    @Test
    fun loadIncludesPrimaryStorageRoot() {
        val roots = StorageRoots.load(context)
        assertTrue(roots.isNotEmpty())
        val primary = File(Environment.getExternalStorageDirectory().absolutePath)
        val first = roots.first()
        assertEquals(primary.absolutePath, first.path)
        assertEquals("Stockage interne", first.label)
        assertFalse(first.removable)
        // Aucun doublon de chemin.
        assertEquals(roots.size, roots.map { it.path }.distinct().size)
    }

    @Test
    fun indexStoreReturnsCachedIndexImmediatelyAndRefreshes() {
        IndexStore.invalidate()
        assertNull(IndexStore.peek())

        val results = ArrayList<ScanIndex>()
        IndexStore.get(context, refresh = true) { results.add(it) }
        val deadline = System.currentTimeMillis() + 15_000L
        while (results.isEmpty() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (results.isEmpty()) Thread.sleep(10L)
        }
        assertEquals(1, results.size)
        val scanned = results.single()
        assertNotNull(IndexStore.peek())
        assertSame(IndexStore.peek(), scanned)
        assertTrue(scanned.createdAt > 0L)

        // Sans rafraîchissement, l'index en cache est fourni via un callback posté au thread
        // principal (jamais appelé synchroniquement).
        val cached = ArrayList<ScanIndex>()
        IndexStore.get(context, refresh = false) { cached.add(it) }
        assertTrue("Le callback en cache doit être posté, pas synchrone", cached.isEmpty())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, cached.size)
        assertSame(scanned, cached.single())

        // Invalidation : l'index en cache disparaît.
        IndexStore.invalidate()
        assertNull(IndexStore.peek())
        val refreshed = ArrayList<ScanIndex>()
        IndexStore.get(context, refresh = false) { refreshed.add(it) }
        val deadline2 = System.currentTimeMillis() + 15_000L
        while (refreshed.isEmpty() && System.currentTimeMillis() < deadline2) {
            shadowOf(Looper.getMainLooper()).idle()
            if (refreshed.isEmpty()) Thread.sleep(10L)
        }
        assertEquals(1, refreshed.size)
        assertNotNull(IndexStore.peek())
        assertSame(refreshed.single(), IndexStore.peek())
    }

    @Test
    fun invalidateDuringScanPublishesOnlyAFreshIndexToWaiters() {
        IndexStore.invalidate()
        val results = ArrayList<ScanIndex>()
        IndexStore.get(context, refresh = true) { results.add(it) }
        // Invalidation immédiate : si le scan est déjà en cours, il doit être relancé et
        // l'index périmé ne doit jamais être publié ni servi entre-temps.
        IndexStore.invalidate()
        val deadline = System.currentTimeMillis() + 15_000L
        while (results.isEmpty() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (results.isEmpty()) Thread.sleep(10L)
        }
        assertEquals(1, results.size)
        val delivered = results.single()
        shadowOf(Looper.getMainLooper()).idle()
        assertSame("L'index publié doit être exactement celui fourni aux appelants", delivered, IndexStore.peek())
    }
}
