package fr.gestionnaire.fichiers

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import fr.gestionnaire.fichiers.core.TrashStore
import fr.gestionnaire.fichiers.share.FileShareProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.FileNotFoundException

/** Fournisseur de partage : URI, lecture seule et liste blanche des emplacements autorisés. */
@RunWith(RobolectricTestRunner::class)
class FileShareProviderAndroidTest {

    private lateinit var context: Context
    private lateinit var provider: FileShareProvider
    private lateinit var externalRoot: File

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        provider = Robolectric.buildContentProvider(FileShareProvider::class.java).create().get()
        externalRoot = context.getExternalFilesDir(null) ?: error("dossier externe indisponible")
        externalRoot.mkdirs()
        File(externalRoot, "rapport.txt").writeText("bonjour")
    }

    private fun readAll(pfd: ParcelFileDescriptor): String =
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { String(it.readBytes(), Charsets.UTF_8) }

    @Test
    fun uriRoundTripAndAuthority() {
        val file = File(externalRoot, "rapport.txt")
        val uri = FileShareProvider.uriFor(context, file)
        assertEquals(FileShareProvider.authority(context), uri.authority)
        assertEquals("content", uri.scheme)
        assertEquals(listOf("f", uri.lastPathSegment), uri.pathSegments)
        assertEquals(file.absolutePath, FileShareProvider.fileFromUri(context, uri)?.absolutePath)

        // Chemins avec accents, espaces et deux-points : encodage Base64 URL-safe.
        val weird = File(externalRoot, "été 2026 : notes.txt").apply { writeText("ok") }
        val weirdUri = FileShareProvider.uriFor(context, weird)
        assertEquals(weird.absolutePath, FileShareProvider.fileFromUri(context, weirdUri)?.absolutePath)
    }

    @Test
    fun malformedOrForeignUrisAreRejected() {
        val authority = FileShareProvider.authority(context)
        val malformed = listOf(
            Uri.parse("content://autre.app/files/abc"),
            Uri.parse("content://$authority/autre/abc"),
            Uri.parse("content://$authority/f/%%%"),
            Uri.parse("content://$authority/f"),
            Uri.parse("content://$authority/f/a/b"),
            Uri.parse("file:///stockage/a.txt"),
        )
        for (uri in malformed) {
            assertNull("fileFromUri devrait refuser $uri", FileShareProvider.fileFromUri(context, uri))
            assertThrows(FileNotFoundException::class.java) { provider.openFile(uri, "r") }
            assertNull(provider.query(uri, null, null, null, null))
            assertNull(provider.getType(uri))
        }
    }

    @Test
    fun allowedExternalFileIsReadOnlyAndDescribed() {
        val file = File(externalRoot, "rapport.txt")
        val uri = FileShareProvider.uriFor(context, file)

        val content = readAll(provider.openFile(uri, "r"))
        assertEquals("bonjour", content)
        val contentRt = readAll(provider.openFile(uri, "rt"))
        assertEquals("bonjour", contentRt)

        for (mode in listOf("w", "rw", "rwt", "wa", "a", "")) {
            assertThrows("mode $mode", SecurityException::class.java) { provider.openFile(uri, mode) }
        }

        provider.query(uri, null, null, null, null)!!.use { cursor ->
            assertEquals(1, cursor.count)
            assertEquals(listOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), cursor.columnNames.toList())
            assertTrue(cursor.moveToFirst())
            assertEquals("rapport.txt", cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)))
            assertEquals(7L, cursor.getLong(cursor.getColumnIndexOrThrow(OpenableColumns.SIZE)))
        }

        provider.query(
            uri,
            arrayOf(OpenableColumns.SIZE, OpenableColumns.DISPLAY_NAME, "colonne_inconnue"),
            null,
            null,
            null,
        )!!.use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(7L, cursor.getLong(0))
            assertEquals("rapport.txt", cursor.getString(1))
            assertTrue(cursor.isNull(2))
        }

        assertEquals("text/plain", provider.getType(uri))
    }

    @Test
    fun trashFileIsReadableUntilPermanentlyDeleted() {
        val src = File(context.cacheDir, "secret.txt").apply { writeText("contenu corbeille") }
        assertEquals(1, TrashStore.moveToTrash(context, listOf(src), now = 100L))
        val entry = TrashStore.list(context, now = 100L).single()
        val stored = TrashStore.storedFile(context, entry)
        val uri = FileShareProvider.uriFor(context, stored)

        assertEquals("contenu corbeille", readAll(provider.openFile(uri, "r")))
        assertEquals("secret.txt", provider.query(uri, null, null, null, null)!!.use { c ->
            assertTrue(c.moveToFirst())
            c.getString(0)
        })
        assertEquals("text/plain", provider.getType(uri))

        TrashStore.deletePermanently(context, entry)
        assertThrows(FileNotFoundException::class.java) { provider.openFile(uri, "r") }
        assertNull(provider.query(uri, null, null, null, null))
        assertNull(provider.getType(uri))
    }

    @Test
    fun filesOutsideAllowedRootsAreForbidden() {
        val outsider = File(context.cacheDir, "prive.txt").apply { writeText("secret") }
        val uri = FileShareProvider.uriFor(context, outsider)

        assertThrows(SecurityException::class.java) { provider.openFile(uri, "r") }
        assertNull(provider.query(uri, null, null, null, null))
        assertNull(provider.getType(uri))

        // Un chemin autorisé mais qui n'existe pas (ou qui est un dossier) est introuvable.
        val missing = FileShareProvider.uriFor(context, File(externalRoot, "absent.txt"))
        assertThrows(FileNotFoundException::class.java) { provider.openFile(missing, "r") }
        assertNull(provider.query(missing, null, null, null, null))
        assertNull(provider.getType(missing))

        val dir = File(externalRoot, "sous-dossier").apply { mkdirs() }
        val dirUri = FileShareProvider.uriFor(context, dir)
        assertThrows(FileNotFoundException::class.java) { provider.openFile(dirUri, "r") }
        assertNull(provider.query(dirUri, null, null, null, null))
        assertNull(provider.getType(dirUri))
    }

    @Test
    fun providerRejectsAllWriteOperations() {
        val uri = FileShareProvider.uriFor(context, File(externalRoot, "rapport.txt"))
        assertNull(provider.insert(uri, null))
        assertEquals(0, provider.delete(uri, null, null))
        assertEquals(0, provider.update(uri, null, null, null))
        assertTrue(provider.onCreate())
    }

    @Test
    fun externalStorageVolumeIsAllowed() {
        val primary = android.os.Environment.getExternalStorageDirectory()
        assertNotNull(primary)
        val f = File(primary, "gestionnaire-test-partage.txt").apply { writeText("volume") }
        try {
            val uri = FileShareProvider.uriFor(context, f)
            assertEquals("volume", readAll(provider.openFile(uri, "r")))
        } finally {
            f.delete()
        }
    }

}
