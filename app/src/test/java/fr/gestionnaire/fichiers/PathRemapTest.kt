package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.core.PathRemap
import org.junit.Assert.assertEquals
import org.junit.Test

/** Caractérisation du remappage de chemins après renommage ou déplacement. */
class PathRemapTest {

    @Test
    fun exactPathIsReplaced() {
        assertEquals("/b/nouveau", PathRemap.remapPath("/a/ancien", "/a/ancien", "/b/nouveau"))
    }

    @Test
    fun descendantsAreRewritten() {
        assertEquals("/b/nouveau/sous/f.txt", PathRemap.remapPath("/a/ancien/sous/f.txt", "/a/ancien", "/b/nouveau"))
        assertEquals("/b/nouveau/f.txt", PathRemap.remapPath("/a/ancien/f.txt", "/a/ancien/", "/b/nouveau/"))
        assertEquals("/a/autre.txt", PathRemap.remapPath("/a/autre.txt", "/a/ancien", "/b/nouveau"))
    }

    @Test
    fun windowsSeparatorsAreRewrittenForExactPathAndDescendants() {
        assertEquals(
            "C:\\b\\nouveau\\sous\\f.txt",
            PathRemap.remapPath("C:\\a\\ancien\\sous\\f.txt", "C:\\a\\ancien", "C:\\b\\nouveau"),
        )
        assertEquals(
            "C:\\b\\nouveau\\f.txt",
            PathRemap.remapPath("C:\\a\\ancien\\f.txt", "C:\\a\\ancien\\", "C:\\b\\nouveau\\"),
        )
        assertEquals(
            "C:\\a\\ancien2\\f.txt",
            PathRemap.remapPath("C:\\a\\ancien2\\f.txt", "C:\\a\\ancien", "C:\\b\\nouveau"),
        )
    }

    @Test
    fun similarPrefixIsNotTouched() {
        assertEquals("/a/ancien2/f.txt", PathRemap.remapPath("/a/ancien2/f.txt", "/a/ancien", "/b/nouveau"))
        assertEquals("/a/ancien", PathRemap.remapPath("/a/ancien", "/a/anc", "/b/nouveau"))
        assertEquals("/a/ancienne", PathRemap.remapPath("/a/ancienne", "/a/ancien", "/b/nouveau"))
    }

    @Test
    fun remapPathsAppliesToWholeList() {
        val paths = listOf("/a/ancien", "/a/ancien/x", "/a/ancien2/y", "/z")
        assertEquals(
            listOf("/b/nouveau", "/b/nouveau/x", "/a/ancien2/y", "/z"),
            PathRemap.remapPaths(paths, "/a/ancien", "/b/nouveau"),
        )
    }

    @Test
    fun emptyListStaysEmpty() {
        assertEquals(emptyList<String>(), PathRemap.remapPaths(emptyList(), "/a", "/b"))
    }
}
