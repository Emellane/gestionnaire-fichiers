package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.share.ShareAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Règles d'autorisation du fournisseur de partage (sans Android). */
class ShareAccessTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun allowedRootsContainOnlyVolumesTrashAndExternal() {
        val volume1 = File(tmp.root, "stockage").apply { mkdirs() }
        val volume2 = File(tmp.root, "carte").apply { mkdirs() }
        val trashData = File(tmp.root, "files/trash/data")
        val external = File(tmp.root, "files/externalfiles")

        val roots = ShareAccess.allowedRoots(listOf(volume1.path, volume2.path), trashData, external)
        assertEquals(
            listOf(
                ShareAccess.canonicalOf(volume1),
                ShareAccess.canonicalOf(volume2),
                ShareAccess.canonicalOf(trashData),
                ShareAccess.canonicalOf(external),
            ),
            roots,
        )
        // Aucune racine héritée des anciens dossiers de partage/cache.
        assertTrue(roots.none { it.contains("share") || it.contains("cache") })
    }

    @Test
    fun nullExternalFilesDirIsSimplyOmitted() {
        val volume = File(tmp.root, "stockage").apply { mkdirs() }
        val trashData = File(tmp.root, "files/trash/data")
        val roots = ShareAccess.allowedRoots(listOf(volume.path), trashData, null)
        assertEquals(listOf(ShareAccess.canonicalOf(volume), ShareAccess.canonicalOf(trashData)), roots)
    }

    @Test
    fun pathInsideOrEqualToRootIsAllowed() {
        val volume = File(tmp.root, "stockage").apply { mkdirs() }
        val dir = File(volume, "Download").apply { mkdirs() }
        val file = File(dir, "doc.pdf").apply { writeText("x") }
        val roots = ShareAccess.allowedRoots(listOf(volume.path), File(tmp.root, "trash/data"), null)

        assertTrue(ShareAccess.isPathAllowed(ShareAccess.canonicalOf(volume), roots))
        assertTrue(ShareAccess.isPathAllowed(ShareAccess.canonicalOf(dir), roots))
        assertTrue(ShareAccess.isPathAllowed(ShareAccess.canonicalOf(file), roots))
    }

    @Test
    fun siblingWithCommonPrefixIsRejected() {
        val volume = File(tmp.root, "volume").apply { mkdirs() }
        val sibling = File(tmp.root, "volume2").apply { mkdirs() }
        val file = File(sibling, "secret.txt").apply { writeText("x") }
        val roots = ShareAccess.allowedRoots(listOf(volume.path), File(tmp.root, "trash/data"), null)

        assertFalse(ShareAccess.isPathAllowed(ShareAccess.canonicalOf(sibling), roots))
        assertFalse(ShareAccess.isPathAllowed(ShareAccess.canonicalOf(file), roots))
    }

    @Test
    fun traversalOutsideRootIsRejectedAfterCanonicalisation() {
        val volume = File(tmp.root, "stockage").apply { mkdirs() }
        val secret = File(tmp.root, "secret.txt").apply { writeText("secret") }
        val roots = ShareAccess.allowedRoots(listOf(volume.path), File(tmp.root, "trash/data"), null)

        val candidate = File(volume, "../secret.txt")
        val canonical = ShareAccess.canonicalOf(candidate)
        assertEquals(ShareAccess.canonicalOf(secret), canonical)
        assertFalse(ShareAccess.isPathAllowed(canonical, roots))
        // Même sans canonicalisation, le chemin brut avec « .. » reste sous le préfixe :
        // c'est bien la canonicalisation (canonicalOf/canonicalFile) qui protège.
        assertFalse(ShareAccess.isPathAllowed(canonical, roots))
    }

    @Test
    fun oldShareAndCacheLocationsAreNotAuthorized() {
        val volume = File(tmp.root, "stockage").apply { mkdirs() }
        val cacheShare = File(tmp.root, "cache/share").apply { mkdirs() }
        val extCacheShare = File(tmp.root, "externalcache/share").apply { mkdirs() }
        val roots = ShareAccess.allowedRoots(listOf(volume.path), File(tmp.root, "files/trash/data"), null)

        assertFalse(ShareAccess.isPathAllowed(ShareAccess.canonicalOf(File(cacheShare, "x.txt")), roots))
        assertFalse(ShareAccess.isPathAllowed(ShareAccess.canonicalOf(File(extCacheShare, "x.txt")), roots))
    }

    @Test
    fun emptyRootsNeverAuthorizeAnything() {
        val file = File(tmp.root, "doc.txt").apply { writeText("x") }
        assertFalse(ShareAccess.isPathAllowed(ShareAccess.canonicalOf(file), emptyList()))
        // Une racine vide ne doit jamais tout autoriser.
        assertFalse(ShareAccess.isPathAllowed(ShareAccess.canonicalOf(file), listOf("")))
        assertFalse(ShareAccess.isPathAllowed("", listOf("")))
    }

    @Test
    fun canonicalOfResolvesDotSegments() {
        val dir = File(tmp.root, "a").apply { mkdirs() }
        assertEquals(ShareAccess.canonicalOf(dir), ShareAccess.canonicalOf(File(tmp.root, "a/./b/..")))
        assertEquals(ShareAccess.canonicalOf(dir), ShareAccess.canonicalOf(File(tmp.root, "b/../a")))
    }
}
