package fr.gestionnaire.fichiers

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import fr.gestionnaire.fichiers.core.Formatters
import fr.gestionnaire.fichiers.core.IndexStore
import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.SortMode
import fr.gestionnaire.fichiers.ui.Dialogs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Dialogues extraits (détails, tri) testés seuls sous Robolectric. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [TestShadowEnvironment::class])
class DialogsRobolectricTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        IndexStore.invalidate()
        TestShadowEnvironment.allFilesAccess = true
    }

    @After
    fun tearDown() {
        TestShadowEnvironment.allFilesAccess = false
        IndexStore.invalidate()
    }

    private fun allViews(root: View?): List<View> {
        if (root == null) return emptyList()
        val out = ArrayList<View>()
        fun visit(v: View) {
            out.add(v)
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) visit(v.getChildAt(i))
            }
        }
        visit(root)
        return out
    }

    private fun clickableAncestor(view: View): View? {
        var current: View? = view
        while (current != null) {
            if (current.isClickable) return current
            current = current.parent as? View
        }
        return null
    }

    private fun dialogTexts(dialog: android.app.Dialog): List<String> =
        allViews(dialog.window!!.decorView).filterIsInstance<TextView>().map { it.text?.toString() ?: "" }

    private fun clickDialogText(dialog: android.app.Dialog, text: String) {
        val root = dialog.window!!.decorView
        val target = allViews(root).filterIsInstance<TextView>()
            .firstOrNull { (it.text?.toString() ?: "") == text && clickableAncestor(it) != null }
            ?: error("Texte cliquable « $text » introuvable. Présents : ${dialogTexts(dialog).filter { it.isNotBlank() }}")
        clickableAncestor(target)!!.performClick()
    }

    private fun normalize(text: String): String = text.replace('\u202F', ' ').replace('\u00A0', ' ')

    private fun launch(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    @Test
    fun detailsDialogShowsFileRowsAndCloses() {
        val activity = launch()
        val timestamp = 1_700_000_000_000L
        val entry = FileEntry(
            path = "/storage/emulated/0/Documents/notes.txt",
            name = "notes.txt",
            size = 2048,
            lastModified = timestamp,
            isDir = false,
            category = FileCategory.DOCUMENTS,
        )
        Dialogs.details(
            ctx = activity,
            entry = entry,
            size = 2048,
            count = 1,
            folder = false,
            typeLabel = "Document",
            location = "Stockage interne › Documents",
        )
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)
        val texts = dialogTexts(dialog)
        assertTrue(texts.contains("notes.txt"))
        assertTrue(texts.contains("Type"))
        assertTrue(texts.contains("Document"))
        assertTrue(texts.contains("Emplacement"))
        assertTrue(texts.contains("Stockage interne › Documents"))
        assertTrue(texts.contains("Taille"))
        assertTrue(texts.contains("2 Ko"))
        assertTrue(texts.contains("Modifié le"))
        assertTrue(texts.contains(Formatters.formatDateTime(timestamp)))
        assertTrue(texts.contains("Chemin complet"))
        assertTrue(texts.contains(entry.path))
        assertFalse(texts.contains("Contient"))

        clickDialogText(dialog, "Fermer")
        assertFalse(dialog.isShowing)
    }

    @Test
    fun detailsDialogShowsFolderItemCount() {
        val activity = launch()
        val folder = FileEntry(
            path = "/storage/emulated/0/Documents/Projets",
            name = "Projets",
            size = 0,
            lastModified = 1_700_000_000_000L,
            isDir = true,
        )
        Dialogs.details(
            ctx = activity,
            entry = folder,
            size = 4096,
            count = 1,
            folder = true,
            typeLabel = "Dossier",
            location = "Stockage interne › Documents",
        )
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)
        val texts = dialogTexts(dialog)
        assertTrue(texts.contains("Contient"))
        assertTrue(texts.contains("1 élément"))
        assertTrue(texts.contains("4 Ko"))
        clickDialogText(dialog, "Fermer")
        assertFalse(dialog.isShowing)

        Dialogs.details(
            ctx = activity,
            entry = folder,
            size = 4096,
            count = 1500,
            folder = true,
            typeLabel = "Dossier",
            location = "Stockage interne › Documents",
        )
        val plural = ShadowDialog.getLatestDialog()
        assertNotNull(plural)
        assertTrue(plural.isShowing)
        assertTrue(normalize(dialogTexts(plural).joinToString("\n")).contains("1 500 éléments"))
        clickDialogText(plural, "Fermer")
        assertFalse(plural.isShowing)
    }

    @Test
    fun sortDialogReportsModeChoiceAndDismisses() {
        val activity = launch()
        val picks = ArrayList<Pair<SortMode, Boolean>>()
        Dialogs.sort(activity, SortMode.DATE, false) { mode, asc -> picks.add(mode to asc) }
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)
        val texts = dialogTexts(dialog)
        assertTrue(texts.contains("Trier par"))
        assertTrue(texts.contains("Nom"))
        assertTrue(texts.contains("Date de modification"))
        assertTrue(texts.contains("Taille"))
        assertTrue(texts.contains("Type"))
        assertTrue(texts.contains("Ordre : décroissant (appuyer pour inverser)"))
        assertTrue(texts.contains("Fermer"))

        clickDialogText(dialog, "Taille")
        assertFalse(dialog.isShowing)
        assertEquals(listOf(SortMode.SIZE to false), picks)
    }

    @Test
    fun sortDialogInvertsOrderAndKeepsMode() {
        val activity = launch()
        val picks = ArrayList<Pair<SortMode, Boolean>>()
        Dialogs.sort(activity, SortMode.NAME, true) { mode, asc -> picks.add(mode to asc) }
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)
        assertTrue(dialogTexts(dialog).contains("Ordre : croissant (appuyer pour inverser)"))

        clickDialogText(dialog, "Ordre : croissant (appuyer pour inverser)")
        assertFalse(dialog.isShowing)
        assertEquals(listOf(SortMode.NAME to false), picks)
    }
}
