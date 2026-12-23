package fr.gestionnaire.fichiers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Garde-fou anti-dérive : la palette de référence (Ui.kt, thème « Graphite doux »)
 * et les ressources XML (colors.xml / themes.xml) doivent rester alignées.
 */
class PaletteConsistencyTest {

    private val appDir: File by lazy { locateAppDir() }

    private fun locateAppDir(): File {
        var dir: File? = File("").absoluteFile
        val marker = "src/main/java/fr/gestionnaire/fichiers/ui/Ui.kt"
        val colors = "src/main/res/values/colors.xml"
        while (dir != null) {
            if (File(dir, marker).isFile && File(dir, colors).isFile) return dir
            val sub = File(dir, "app")
            if (File(sub, marker).isFile && File(sub, colors).isFile) return sub
            dir = dir.parentFile
        }
        error("Module app introuvable depuis ${File("").absolutePath}")
    }

    private fun read(relative: String): String = File(appDir, relative).readText()

    private fun uiPalette(): Map<String, String> {
        val regex = Regex("""const val (\w+) = 0xFF([0-9A-Fa-f]{6})\.toInt\(\)""")
        return regex.findAll(read("src/main/java/fr/gestionnaire/fichiers/ui/Ui.kt"))
            .associate { it.groupValues[1] to it.groupValues[2].uppercase() }
    }

    private fun xmlColors(): Map<String, String> {
        val regex = Regex("""<color name="(\w+)">#([0-9A-Fa-f]{3,8})</color>""")
        return regex.findAll(read("src/main/res/values/colors.xml"))
            .associate { it.groupValues[1] to it.groupValues[2].uppercase() }
    }

    @Test
    fun colorsXmlMatchesUiPalette() {
        val ui = uiPalette()
        val xml = xmlColors()

        // La palette de référence doit bien contenir les couleurs du thème Graphite doux.
        assertEquals("1A1C22", ui["BG"])
        assertEquals("262A33", ui["SURFACE"])
        assertEquals("30343F", ui["SURFACE_HIGH"])
        assertEquals("F4F0E8", ui["TEXT_PRIMARY"])
        assertEquals("B7B5AE", ui["TEXT_SECONDARY"])
        assertEquals("8B8C92", ui["TEXT_TERTIARY"])
        assertEquals("E0C08A", ui["ACCENT"])
        assertEquals("B8935C", ui["ACCENT_STRONG"])
        assertEquals("3B3325", ui["ACCENT_SOFT"])
        assertEquals("1E1B16", ui["ON_ACCENT"])

        assertEquals(
            setOf("bg", "surface_high", "text_primary", "text_secondary", "text_tertiary", "accent", "accent_ripple", "icon_background"),
            xml.keys,
        )

        val mapped = mapOf(
            "bg" to "BG",
            "surface_high" to "SURFACE_HIGH",
            "text_primary" to "TEXT_PRIMARY",
            "text_secondary" to "TEXT_SECONDARY",
            "text_tertiary" to "TEXT_TERTIARY",
            "accent" to "ACCENT",
        )
        for ((xmlName, uiName) in mapped) {
            assertEquals("colors.xml/$xmlName doit refléter Ui.$uiName", ui[uiName], xml[xmlName])
        }
        // Reflet des contrôles : accent à 20 % d'opacité (alpha 0x33).
        assertEquals("33" + ui["ACCENT"], xml["accent_ripple"])
        // Couleur de fond de l'icône de lancement (hors palette Ui).
        assertEquals("20232A", xml["icon_background"])
    }

    @Test
    fun themesUseColorReferencesOnly() {
        val themes = read("src/main/res/values/themes.xml")
        val hex = Regex("""#[0-9A-Fa-f]{3,8}\b""")
        assertFalse("themes.xml ne doit contenir aucune couleur littérale", hex.containsMatchIn(themes))
        assertTrue(themes.contains("@color/accent_ripple"))

        val colors = xmlColors().keys
        val referenced = Regex("@color/([A-Za-z_]+)").findAll(themes).map { it.groupValues[1] }.toSet()
        val missing = referenced - colors
        assertTrue("Couleurs référencées absentes de colors.xml : $missing", missing.isEmpty())
        assertTrue("bg absent des références : $referenced", "bg" in referenced)
        assertTrue("accent absent des références : $referenced", "accent" in referenced)
    }
}
