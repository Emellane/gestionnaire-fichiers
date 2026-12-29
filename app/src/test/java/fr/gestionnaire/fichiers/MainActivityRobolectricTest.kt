package fr.gestionnaire.fichiers

import android.content.Context
import android.os.Bundle
import android.os.Environment
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.EditText
import android.widget.GridView
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView
import fr.gestionnaire.fichiers.core.IndexStore
import fr.gestionnaire.fichiers.core.Prefs
import fr.gestionnaire.fichiers.core.TrashStore
import fr.gestionnaire.fichiers.core.ZipUtils
import fr.gestionnaire.fichiers.model.SortMode
import fr.gestionnaire.fichiers.ui.EntryAdapter
import fr.gestionnaire.fichiers.ui.EntryRow
import fr.gestionnaire.fichiers.ui.TrashAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowEnvironment
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Robolectric n'initialise pas les volumes externes attendus par le vrai
 * `Environment.isExternalStorageManager()` (il lit le premier volume externe).
 * Ce shadow de test expose directement l'état d'autorisation simulé.
 */
@Implements(Environment::class)
class TestShadowEnvironment : ShadowEnvironment() {
    companion object {
        @JvmStatic
        var allFilesAccess: Boolean = false

        @JvmStatic
        @Implementation
        fun isExternalStorageManager(): Boolean = allFilesAccess
    }
}

/** Parcours réels de MainActivity sous Robolectric : permission, rendu, navigation, état, réglages. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [TestShadowEnvironment::class])
class MainActivityRobolectricTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        IndexStore.invalidate()
        TestShadowEnvironment.allFilesAccess = false
    }

    private fun grantAllFilesAccess() {
        // Le vrai contrôle passe par AppOpsManager et Environment.system; le shadow de test
        // expose directement le résultat de Environment.isExternalStorageManager().
        TestShadowEnvironment.allFilesAccess = true
        assertTrue("MANAGE_EXTERNAL_STORAGE doit être accordé pour ce test", Environment.isExternalStorageManager())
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

    private fun allViews(activity: MainActivity): List<View> = allViews(activity.window.decorView)

    private fun texts(activity: MainActivity): List<String> =
        allViews(activity).filterIsInstance<TextView>().map { it.text?.toString() ?: "" }

    private fun hasText(activity: MainActivity, text: String): Boolean = texts(activity).contains(text)

    private fun exactText(activity: MainActivity, text: String): TextView =
        allViews(activity).filterIsInstance<TextView>().firstOrNull { (it.text?.toString() ?: "") == text }
            ?: error("Texte « $text » introuvable. Présents : ${texts(activity).filter { it.isNotBlank() }.take(60)}")

    private fun clickableAncestor(view: View): View? {
        var current: View? = view
        while (current != null) {
            if (current.isClickable) return current
            current = current.parent as? View
        }
        return null
    }

    private fun clickText(activity: MainActivity, text: String) {
        val target = allViews(activity).filterIsInstance<TextView>()
            .firstOrNull { (it.text?.toString() ?: "") == text && clickableAncestor(it) != null }
            ?: error("Texte cliquable « $text » introuvable. Présents : ${texts(activity).filter { it.isNotBlank() }.take(60)}")
        clickableAncestor(target)!!.performClick()
    }

    private fun clickBack(activity: MainActivity) {
        val back = allViews(activity).firstOrNull { it.contentDescription == "Retour" && it.isClickable }
            ?: error("Bouton Retour introuvable")
        back.performClick()
    }

    private fun launch(bundle: Bundle? = null): MainActivity =
        if (bundle == null) {
            Robolectric.buildActivity(MainActivity::class.java).setup().get()
        } else {
            Robolectric.buildActivity(MainActivity::class.java).setup(bundle).get()
        }

    private fun awaitUntil(message: String, timeoutMs: Long = 15_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(15L)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(message, condition())
    }

    private fun contentList(activity: MainActivity): ListView =
        allViews(activity).filterIsInstance<ListView>().singleOrNull()
            ?: error("ListView de contenu introuvable")

    /** Lignes de l'adaptateur de fichiers affiché (liste ou grille), null si absent. */
    private fun entryRows(activity: MainActivity): List<EntryRow>? =
        (allViews(activity).filterIsInstance<AbsListView>().singleOrNull()?.adapter as? EntryAdapter)?.rows

    private fun clickEntry(activity: MainActivity, name: String) {
        val list = allViews(activity).filterIsInstance<AbsListView>().singleOrNull()
            ?: error("Liste de fichiers introuvable pour cliquer « $name »")
        val adapter = list.adapter as EntryAdapter
        val position = adapter.rows.indexOfFirst { it.entry.name == name }
        assertTrue("Élément « $name » introuvable parmi ${adapter.rows.map { it.entry.name }}", position >= 0)
        list.performItemClick(null, position, 0)
    }

    /** Appui long sur un élément de la liste de fichiers (entrée en mode sélection). */
    private fun longClickEntry(activity: MainActivity, name: String) {
        val list = allViews(activity).filterIsInstance<AbsListView>().singleOrNull()
            ?: error("Liste de fichiers introuvable pour appuyer sur « $name »")
        val adapter = list.adapter as EntryAdapter
        val position = adapter.rows.indexOfFirst { it.entry.name == name }
        assertTrue("Élément « $name » introuvable parmi ${adapter.rows.map { it.entry.name }}", position >= 0)
        val listener = list.onItemLongClickListener ?: error("Appui long non géré par la liste")
        listener.onItemLongClick(list, null, position, position.toLong())
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun dialogTexts(dialog: android.app.Dialog): List<String> =
        allViews(dialog.window!!.decorView).filterIsInstance<TextView>().map { it.text?.toString() ?: "" }

    private fun clickDialogText(dialog: android.app.Dialog, text: String) {
        val root = dialog.window!!.decorView
        val target = allViews(root).filterIsInstance<TextView>()
            .firstOrNull { (it.text?.toString() ?: "") == text && clickableAncestor(it) != null }
            ?: error("Texte cliquable « $text » introuvable dans le dialogue. Présents : ${dialogTexts(dialog).filter { it.isNotBlank() }}")
        clickableAncestor(target)!!.performClick()
    }

    private fun clickDesc(activity: MainActivity, desc: String) {
        val target = allViews(activity).firstOrNull { it.contentDescription?.toString() == desc && it.isClickable }
            ?: error("Bouton « $desc » introuvable")
        target.performClick()
    }

    private fun openPrimaryVolume(activity: MainActivity) {
        clickText(activity, "Stockage interne")
        awaitUntil("Le navigateur doit afficher la racine du volume") {
            hasText(activity, "Nouveau dossier") &&
                !hasText(activity, "Chargement du dossier…") &&
                !hasText(activity, "Chargement…")
        }
    }

    private fun selectAllFromViewMenu(activity: MainActivity) {
        clickDesc(activity, "Options d'affichage")
        val menu = ShadowDialog.getLatestDialog()
        assertNotNull(menu)
        assertTrue(menu.isShowing)
        clickDialogText(menu, "Tout sélectionner")
        assertFalse(menu.isShowing)
    }

    @Test
    fun permissionScreenIsShownWithoutAccessAndButtonOpensSettings() {
        assertFalse(Environment.isExternalStorageManager())
        val activity = launch()

        assertTrue(hasText(activity, "Accès au stockage requis"))
        assertTrue(hasText(activity, "Autoriser l'accès"))
        assertTrue(texts(activity).any { it.startsWith("Le Gestionnaire a besoin de lire") })
        // Les barres et le contenu habituel ne sont pas affichés.
        assertFalse(hasText(activity, "Mes fichiers, en local"))
        assertFalse(hasText(activity, "Catégories"))

        clickText(activity, "Autoriser l'accès")
        val intent = shadowOf(activity).nextStartedActivity
        assertNotNull("L'appui doit ouvrir les réglages d'accès au stockage", intent)
        assertEquals(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, intent.action)
        assertEquals("package:${activity.packageName}", intent.dataString)
    }

    @Test
    fun grantedLaunchRendersHomeWithBarsAndContent() {
        grantAllFilesAccess()
        val activity = launch()

        assertFalse(hasText(activity, "Accès au stockage requis"))
        assertTrue(hasText(activity, "Mes fichiers, en local"))
        assertTrue(hasText(activity, "Récents"))
        assertTrue(hasText(activity, "Les fichiers que vous ouvrez apparaîtront ici."))
        assertTrue(hasText(activity, "Catégories"))
        assertTrue(hasText(activity, "Stockage"))
        assertTrue(hasText(activity, "Outils"))
        assertTrue(hasText(activity, "Analyse du stockage"))
        assertTrue(hasText(activity, "Paramètres"))
        // Navigation basse : Accueil, Favoris, Stockage, Corbeille.
        assertTrue(hasText(activity, "Accueil"))
        assertTrue(hasText(activity, "Favoris"))
        assertTrue(hasText(activity, "Corbeille"))
    }

    @Test
    fun settingsSwitchAndSortDialogUpdatePreferencesAndRerender() {
        grantAllFilesAccess()
        val activity = launch()

        clickText(activity, "Paramètres")
        assertTrue(hasText(activity, "Affichage, données et à propos"))
        assertTrue(hasText(activity, "Vue en grille"))
        assertFalse(Prefs.gridView(context))

        // La ligne commute le Switch et persiste la préférence.
        val gridText = exactText(activity, "Vue en grille")
        val gridRow = clickableAncestor(gridText)!!
        val gridSwitch = allViews(gridRow).filterIsInstance<Switch>().single()
        assertFalse(gridSwitch.isChecked)
        gridRow.performClick()
        assertTrue(Prefs.gridView(context))
        val gridRowAfter = clickableAncestor(exactText(activity, "Vue en grille"))!!
        assertTrue(allViews(gridRowAfter).filterIsInstance<Switch>().single().isChecked)

        // Le dialogue de tri s'ouvre et enregistre le choix.
        assertTrue(hasText(activity, "Tri par défaut"))
        clickText(activity, "Tri par défaut")
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)
        val dialogViews = allViews(dialog.window!!.decorView)
        val nameChoice = dialogViews.filterIsInstance<TextView>().first { it.text?.toString() == "Nom" }
        (clickableAncestor(nameChoice) ?: error("Choix Nom non cliquable")).performClick()
        assertEquals(SortMode.NAME, Prefs.sortMode(context))
        assertFalse(Prefs.sortAscending(context))
        assertFalse(dialog.isShowing)
        // Le sous-titre du réglage est réactualisé par le rendu.
        assertTrue(hasText(activity, "Nom · décroissant"))
    }

    @Test
    fun navigationHistorySurvivesStateRestoreAndBackPopsIt() {
        grantAllFilesAccess()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertTrue(hasText(activity, "Mes fichiers, en local"))

        clickText(activity, "Paramètres")
        assertTrue(hasText(activity, "Affichage, données et à propos"))
        clickText(activity, "Analyse du stockage")
        assertTrue(hasText(activity, "Répartition et gros fichiers"))

        val state = Bundle()
        controller.pause().saveInstanceState(state).stop()
        assertFalse(state.isEmpty)

        // Recréation avec l'état sauvegardé : écran courant et historique sont restaurés.
        val restored = launch(state)
        assertTrue(hasText(restored, "Analyse du stockage"))
        assertTrue(hasText(restored, "Répartition et gros fichiers"))

        clickBack(restored)
        assertTrue(hasText(restored, "Affichage, données et à propos"))

        clickBack(restored)
        assertTrue(hasText(restored, "Mes fichiers, en local"))
        assertFalse(hasText(restored, "Affichage, données et à propos"))
    }

    @Test
    fun bottomNavigationSwitchesTabsAndShowsTheirScreens() {
        grantAllFilesAccess()
        val activity = launch()
        assertTrue(hasText(activity, "Mes fichiers, en local"))

        clickText(activity, "Stockage")
        assertTrue(hasText(activity, "Volumes et espace disponible"))
        assertTrue(hasText(activity, "Volumes"))
        // Les onglets n'affichent pas de bouton Retour dans la barre du haut.
        assertTrue(allViews(activity).none { it.contentDescription == "Retour" && it.isClickable })

        clickText(activity, "Corbeille")
        assertTrue(hasText(activity, "Chargement de la corbeille…") || hasText(activity, "Corbeille vide"))
        assertTrue(hasText(activity, "Corbeille"))

        clickText(activity, "Favoris")
        assertTrue(hasText(activity, "Aucun favori"))

        clickText(activity, "Accueil")
        assertTrue(hasText(activity, "Mes fichiers, en local"))
    }

    @Test
    fun sortDialogOrderInversionAndModeChoicePersist() {
        grantAllFilesAccess()
        val activity = launch()
        clickText(activity, "Paramètres")
        assertTrue(hasText(activity, "Date de modification · décroissant"))

        clickText(activity, "Tri par défaut")
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)
        clickDialogText(dialog, "Ordre : décroissant (appuyer pour inverser)")
        assertFalse(dialog.isShowing)
        assertTrue(Prefs.sortAscending(context))
        assertEquals(SortMode.DATE, Prefs.sortMode(context))
        assertTrue(hasText(activity, "Date de modification · croissant"))

        // Rouvrir le dialogue : l'ordre affiché suit la préférence, le mode choisi conserve le sens.
        clickText(activity, "Tri par défaut")
        val second = ShadowDialog.getLatestDialog()
        assertNotNull(second)
        assertTrue(second.isShowing)
        assertTrue(dialogTexts(second).contains("Ordre : croissant (appuyer pour inverser)"))
        clickDialogText(second, "Taille")
        assertFalse(second.isShowing)
        assertEquals(SortMode.SIZE, Prefs.sortMode(context))
        assertTrue(Prefs.sortAscending(context))
        assertTrue(hasText(activity, "Taille · croissant"))
    }

    @Test
    fun newFolderFlowValidatesAndCreatesFolder() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        val activity = launch()
        openPrimaryVolume(activity)

        clickText(activity, "Nouveau dossier")
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)
        val input = allViews(dialog.window!!.decorView).filterIsInstance<EditText>().single()
        assertEquals("", input.text.toString())
        input.setText("Archive 2026")
        clickDialogText(dialog, "Créer")
        assertFalse(dialog.isShowing)

        val created = File(root, "Archive 2026")
        awaitUntil("Le dossier créé doit exister sur le stockage") { created.isDirectory }
        awaitUntil("Le dossier créé doit être listé dans le navigateur") {
            entryRows(activity)?.any { it.entry.name == "Archive 2026" } == true
        }

        // Nom déjà utilisé : le dialogue reste ouvert avec l'erreur.
        clickText(activity, "Nouveau dossier")
        val duplicate = ShadowDialog.getLatestDialog()
        assertNotNull(duplicate)
        val duplicateInput = allViews(duplicate.window!!.decorView).filterIsInstance<EditText>().single()
        duplicateInput.setText("Archive 2026")
        clickDialogText(duplicate, "Créer")
        assertTrue(duplicate.isShowing)
        assertNotNull(duplicateInput.error)
        assertEquals("Ce nom est déjà utilisé", duplicateInput.error.toString())

        // Nom invalide : refusé aussi, sans créer de fichier.
        duplicateInput.setText("a/b")
        clickDialogText(duplicate, "Créer")
        assertTrue(duplicate.isShowing)
        assertNotNull(duplicateInput.error)
        clickDialogText(duplicate, "Annuler")
        assertFalse(duplicate.isShowing)
        assertTrue(created.isDirectory)
        assertFalse(File(root, "a").exists())
    }

    @Test
    fun renameFlowValidatesThenRenamesAndRemapsPreferences() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        val src = File(root, "contrat.txt").apply { writeText("bonjour") }
        val dst = File(root, "convention.txt")
        Prefs.addFavorites(context, listOf(src.absolutePath))
        Prefs.addRecent(context, src.absolutePath, now = 1_000L)

        val activity = launch()
        openPrimaryVolume(activity)
        selectAllFromViewMenu(activity)
        assertTrue(hasText(activity, "1 sélectionné"))

        clickText(activity, "Plus")
        val menu = ShadowDialog.getLatestDialog()
        assertNotNull(menu)
        clickDialogText(menu, "Renommer")
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)
        val input = allViews(dialog.window!!.decorView).filterIsInstance<EditText>().single()
        assertEquals("contrat.txt", input.text.toString())

        input.setText("a/b")
        clickDialogText(dialog, "Renommer")
        assertTrue(dialog.isShowing)
        assertNotNull(input.error)
        assertTrue(src.exists())
        assertFalse(dst.exists())

        input.setText("convention.txt")
        clickDialogText(dialog, "Renommer")
        assertFalse(dialog.isShowing)
        awaitUntil("Le fichier doit être renommé sur le stockage") { dst.exists() && !src.exists() }
        awaitUntil("Favoris et récents doivent pointer vers le nouveau chemin") {
            Prefs.favorites(context) == listOf(dst.absolutePath) &&
                Prefs.recents(context).singleOrNull()?.path == dst.absolutePath
        }
        assertEquals("bonjour", dst.readText())
        awaitUntil("Le nouveau nom doit apparaître dans la liste") {
            entryRows(activity)?.any { it.entry.name == "convention.txt" } == true
        }
        assertTrue(hasText(activity, "1 élément"))
    }

    @Test
    fun deleteMovesFileToTrashThenRestoreBringsItBack() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        val src = File(root, "photo.jpg").apply { writeText("image") }

        val activity = launch()
        openPrimaryVolume(activity)
        selectAllFromViewMenu(activity)
        assertTrue(hasText(activity, "1 sélectionné"))

        clickText(activity, "Supprimer")
        val confirm = ShadowDialog.getLatestDialog()
        assertNotNull(confirm)
        assertTrue(confirm.isShowing)
        val confirmText = dialogTexts(confirm)
        assertTrue(confirmText.contains("Supprimer « photo.jpg » ?"))
        assertTrue(confirmText.any { it.contains("corbeille et conservés 30 jours") })
        clickDialogText(confirm, "Déplacer vers la corbeille")
        assertFalse(confirm.isShowing)
        awaitUntil("Le fichier doit être déplacé dans la corbeille") {
            !src.exists() && TrashStore.list(context).any { it.name == "photo.jpg" }
        }

        // Revenir à l'accueil (le navigateur n'a pas la barre d'onglets), puis ouvrir la corbeille.
        clickBack(activity)
        assertTrue(hasText(activity, "Mes fichiers, en local"))
        clickText(activity, "Corbeille")
        awaitUntil("La corbeille doit afficher le fichier supprimé") {
            val list = allViews(activity).filterIsInstance<ListView>().singleOrNull()
            list?.adapter is TrashAdapter && list.adapter.count == 1
        }
        val trashList = contentList(activity)
        trashList.performItemClick(null, 0, 0)
        val actions = ShadowDialog.getLatestDialog()
        assertNotNull(actions)
        assertTrue(actions.isShowing)
        assertTrue(dialogTexts(actions).contains("Restaurer"))
        clickDialogText(actions, "Restaurer")
        awaitUntil("Le fichier restauré doit revenir à son emplacement d'origine") {
            src.exists() && TrashStore.list(context).isEmpty()
        }
        assertEquals("image", src.readText())
    }

    @Test
    fun searchDebouncesTypingThenShowsFilteredResults() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        File(root, "Rapport_été.txt").apply { writeText("bonjour") }

        val activity = launch()
        clickDesc(activity, "Rechercher")
        val edit = allViews(activity).filterIsInstance<EditText>().single()
        val list = contentList(activity)
        assertEquals(0, list.adapter.count)

        // Saisie rapide : rien n'est exécuté tant que le délai de stabilisation n'est pas écoulé.
        edit.setText("rap")
        edit.setText("rapport")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, list.adapter.count)

        shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
        awaitUntil("La recherche doit afficher le fichier correspondant") {
            val rows = (contentList(activity).adapter as? EntryAdapter)?.rows.orEmpty()
            rows.any { it.entry.name == "Rapport_été.txt" }
        }
        val rows = (contentList(activity).adapter as EntryAdapter).rows
        assertEquals(listOf("Rapport_été.txt"), rows.map { it.entry.name })
        assertTrue(hasText(activity, "1 résultat"))
    }

    @Test
    fun searchReloadExitsSelectionModeAndRestoresSearchField() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        File(root, "Rapport_été.txt").apply { writeText("bonjour") }

        val activity = launch()
        clickDesc(activity, "Rechercher")
        val edit = allViews(activity).filterIsInstance<EditText>().single()
        edit.setText("rapport")
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
        awaitUntil("La recherche doit afficher le fichier correspondant") {
            (contentList(activity).adapter as? EntryAdapter)?.rows?.any { it.entry.name == "Rapport_été.txt" } == true
        }

        // Nouvelle saisie puis appui long sur un ancien résultat avant la fin du délai de
        // stabilisation : la barre de sélection remplace alors le champ de recherche.
        edit.setText("Rapport")
        longClickEntry(activity, "Rapport_été.txt")
        assertTrue(hasText(activity, "1 sélectionné"))
        assertTrue("Le champ de recherche laisse place à la barre de sélection", allViews(activity).none { it === edit })

        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
        awaitUntil("La recherche doit reprendre et sortir du mode sélection") {
            !hasText(activity, "1 sélectionné") &&
                (contentList(activity).adapter as? EntryAdapter)?.rows?.map { it.entry.name } == listOf("Rapport_été.txt")
        }
        assertEquals("Le champ de recherche doit revenir", 1, allViews(activity).filterIsInstance<EditText>().size)
        val rows = (contentList(activity).adapter as EntryAdapter).rows
        assertEquals(listOf("Rapport_été.txt"), rows.map { it.entry.name })
        assertFalse("La barre de sélection ne doit pas rester affichée", hasText(activity, "Supprimer"))
    }

    @Test
    fun reExtractingZipTargetsANewFolderAndKeepsFirstExtraction() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        val note = File(root, "note.txt").apply { writeText("version 1") }
        val zip = File(root, "archive.zip")
        ZipUtils.createZip(listOf(note), zip)

        val activity = launch()
        openPrimaryVolume(activity)
        awaitUntil("L'archive doit être listée à la racine") {
            entryRows(activity)?.any { it.entry.name == "archive.zip" } == true
        }
        longClickEntry(activity, "archive.zip")
        assertTrue(hasText(activity, "1 sélectionné"))
        clickText(activity, "Plus")
        val menu = ShadowDialog.getLatestDialog()
        assertNotNull(menu)
        clickDialogText(menu, "Extraire…")

        awaitUntil("L'aperçu de l'archive doit proposer le dossier « archive »") {
            hasText(activity, "Sera extrait dans le dossier « archive »")
        }
        clickText(activity, "Extraire")
        awaitUntil("La première extraction doit se terminer") {
            val dialog = ShadowDialog.getLatestDialog()
            dialog != null && dialog.isShowing && dialogTexts(dialog).contains("Extraction terminée")
        }
        val done = ShadowDialog.getLatestDialog()
        assertTrue(dialogTexts(done).any { it.contains("dans « archive »") })
        clickDialogText(done, "Fermer")
        assertFalse(done.isShowing)

        // Le dossier « archive » existe désormais : la prochaine extraction doit viser un
        // nouveau dossier et l'annoncer, au lieu d'écraser silencieusement les fichiers extraits.
        awaitUntil("Le dossier de destination annoncé doit être actualisé") {
            hasText(activity, "Sera extrait dans le dossier « archive (1) »")
        }
        clickText(activity, "Extraire")
        awaitUntil("La seconde extraction doit se terminer") {
            val dialog = ShadowDialog.getLatestDialog()
            dialog != null && dialog.isShowing && dialogTexts(dialog).contains("Extraction terminée")
        }
        val second = ShadowDialog.getLatestDialog()
        assertTrue(dialogTexts(second).any { it.contains("dans « archive (1) »") })
        clickDialogText(second, "Ouvrir le dossier")
        assertFalse(second.isShowing)

        assertEquals("version 1", File(root, "archive/note.txt").readText())
        assertEquals("version 1", File(root, "archive (1)/note.txt").readText())
        awaitUntil("Le dossier « archive (1) » doit être ouvert dans le navigateur") {
            entryRows(activity)?.map { it.entry.name } == listOf("note.txt")
        }
    }

    @Test
    fun homeFavoritesAndRecentsShowValidatedEntriesAfterAsyncPresenceLoad() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        val favorite = File(root, "favori.txt").apply { writeText("abc") }
        val missingFavorite = File(root, "favori-absent.txt")
        val recent = File(root, "recent.txt").apply { writeText("bonjour") }
        val missingRecent = File(root, "recent-absent.txt")
        Prefs.addFavorites(context, listOf(favorite.absolutePath, missingFavorite.absolutePath))
        Prefs.addRecent(context, missingRecent.absolutePath, now = 3_000L)
        Prefs.addRecent(context, recent.absolutePath, now = 2_000L)

        val activity = launch()

        // Accueil : la validation des récents se termine hors thread et rafraîchit l'écran.
        awaitUntil("Le fichier récent existant doit apparaître sur l'accueil") {
            hasText(activity, "recent.txt")
        }
        assertFalse(hasText(activity, "recent-absent.txt"))
        assertFalse(hasText(activity, "Chargement des récents…"))

        // Favoris : seule l'entrée encore présente est listée, sous-titre compté sur l'existant.
        clickText(activity, "Favoris")
        awaitUntil("Le favori existant doit apparaître dans l'onglet Favoris") {
            val rows = (allViews(activity).filterIsInstance<ListView>().singleOrNull()?.adapter as? EntryAdapter)?.rows
            rows?.map { it.entry.name } == listOf("favori.txt")
        }
        val favoriteRows = (contentList(activity).adapter as EntryAdapter).rows
        assertEquals(listOf("favori.txt"), favoriteRows.map { it.entry.name })
        assertFalse(hasText(activity, "Chargement des favoris…"))
        assertTrue(hasText(activity, "1 élément"))

        // Retour à l'accueil puis écran Récents complet : une seule entrée valide, sans manquant.
        clickText(activity, "Accueil")
        awaitUntil("L'accueil doit réafficher le récent validé") { hasText(activity, "recent.txt") }
        clickText(activity, "Tout voir")
        awaitUntil("L'écran Récents doit lister le fichier encore présent") {
            val rows = (allViews(activity).filterIsInstance<ListView>().singleOrNull()?.adapter as? EntryAdapter)?.rows
            rows?.map { it.entry.name } == listOf("recent.txt")
        }
        val recentRows = (contentList(activity).adapter as EntryAdapter).rows
        assertEquals(listOf("recent.txt"), recentRows.map { it.entry.name })
        assertTrue(hasText(activity, "1 fichier"))
        assertFalse(hasText(activity, "Chargement des récents…"))
    }

    @Test
    fun emptyAndHiddenOnlyFoldersShowTheirStateAndRevealHiddenEntries() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        File(root, "DossierVide").mkdirs()
        val hiddenDir = File(root, "DossierCache").apply { mkdirs() }
        File(hiddenDir, ".secret.txt").writeText("secret")

        val activity = launch()
        openPrimaryVolume(activity)
        awaitUntil("Les dossiers de test doivent être listés à la racine") {
            val names = entryRows(activity)?.map { it.entry.name }.orEmpty()
            names.contains("DossierVide") && names.contains("DossierCache")
        }

        // Dossier réellement vide : état vide dédié et sous-titre sans aller-retour disque.
        clickEntry(activity, "DossierVide")
        awaitUntil("Le dossier vide doit afficher son état vide") {
            hasText(activity, "Dossier vide") &&
                hasText(activity, "Ce dossier ne contient aucun élément.") &&
                hasText(activity, "Aucun élément")
        }
        assertFalse(hasText(activity, "Chargement du dossier…"))
        assertNull(entryRows(activity))

        // Retour à la racine : le listing est recalculé hors thread puis réaffiché.
        clickBack(activity)
        awaitUntil("Le retour doit relister la racine") {
            entryRows(activity)?.any { it.entry.name == "DossierCache" } == true
        }

        // Dossier ne contenant qu'un fichier caché : explication tant que les cachés sont masqués.
        clickEntry(activity, "DossierCache")
        awaitUntil("Le dossier à éléments cachés doit expliquer l'état vide") {
            hasText(activity, "Dossier vide") &&
                hasText(
                    activity,
                    "Ce dossier ne contient que des éléments cachés. Activez « Afficher les fichiers cachés » dans les paramètres.",
                ) &&
                hasText(activity, "Aucun élément")
        }
        assertNull(entryRows(activity))

        // Activer les fichiers cachés depuis le menu d'affichage : nouveau listing, fichier révélé.
        clickDesc(activity, "Options d'affichage")
        val menu = ShadowDialog.getLatestDialog()
        assertNotNull(menu)
        assertTrue(menu.isShowing)
        clickDialogText(menu, "Afficher les fichiers cachés")
        assertFalse(menu.isShowing)
        assertTrue(Prefs.showHidden(context))
        awaitUntil("Le fichier caché doit apparaître après activation") {
            entryRows(activity)?.map { it.entry.name } == listOf(".secret.txt")
        }
        assertTrue(hasText(activity, "1 élément"))
        assertFalse(hasText(activity, "Chargement du dossier…"))
    }

    @Test
    fun categoryScreenListsSortedIndexFilesOffThreadAndReusesListingForGridToggle() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        File(root, "rect.png").apply {
            writeText("png")
            assertTrue(setLastModified(1_000L))
        }
        File(root, "photo.jpg").apply {
            writeText("jpg")
            assertTrue(setLastModified(5_000L))
        }
        File(root, ".cache.jpg").writeText("hidden")

        val activity = launch()
        awaitUntil("L'accueil doit proposer la tuile Images") { hasText(activity, "Images") }
        clickText(activity, "Images")

        awaitUntil("La catégorie Images doit lister les fichiers triés par date décroissante") {
            entryRows(activity)?.map { it.entry.name } == listOf("photo.jpg", "rect.png")
        }
        assertTrue(hasText(activity, "2 éléments"))
        assertFalse(hasText(activity, "Chargement des fichiers…"))
        assertFalse(hasText(activity, "Analyse du stockage…"))

        // Basculer en grille garde la même clé et le même tri : le listing prêt est réutilisé.
        clickDesc(activity, "Options d'affichage")
        val menu = ShadowDialog.getLatestDialog()
        assertNotNull(menu)
        assertTrue(menu.isShowing)
        clickDialogText(menu, "Vue en grille")
        assertFalse(menu.isShowing)
        assertTrue(Prefs.gridView(context))
        val grid = allViews(activity).filterIsInstance<AbsListView>().singleOrNull()
        assertTrue("La vue grille doit être affichée", grid is GridView)
        assertFalse(hasText(activity, "Chargement des fichiers…"))
        assertEquals(listOf("photo.jpg", "rect.png"), entryRows(activity)?.map { it.entry.name })
        assertTrue(hasText(activity, "2 éléments"))
    }

    @Test
    fun movePasteRemapsFavoritesAndRecentsThenClearsClipboard() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        val src = File(root, "deplacer.txt").apply { writeText("contenu") }
        val target = File(root, "Cible").apply { mkdirs() }
        Prefs.addFavorites(context, listOf(src.absolutePath))
        Prefs.addRecent(context, src.absolutePath, now = 1_000L)

        val activity = launch()
        openPrimaryVolume(activity)
        awaitUntil("Le fichier à déplacer doit être listé") {
            entryRows(activity)?.any { it.entry.name == "deplacer.txt" } == true
        }
        longClickEntry(activity, "deplacer.txt")
        assertTrue(hasText(activity, "1 sélectionné"))
        clickText(activity, "Déplacer")
        assertTrue(hasText(activity, "Déplacer ici (1)"))

        clickEntry(activity, "Cible")
        awaitUntil("Le dossier cible doit être ouvert") {
            hasText(activity, "Dossier vide") && hasText(activity, "Déplacer ici (1)")
        }
        clickText(activity, "Déplacer ici (1)")

        val moved = File(target, "deplacer.txt")
        awaitUntil("Le fichier doit être déplacé dans le dossier cible") {
            moved.isFile && !src.exists()
        }
        awaitUntil("Favoris et récents doivent pointer vers le nouveau chemin") {
            Prefs.favorites(context) == listOf(moved.absolutePath) &&
                Prefs.recents(context).map { it.path } == listOf(moved.absolutePath)
        }
        awaitUntil("Le presse-papiers doit être vidé et le fichier listé") {
            !hasText(activity, "Déplacer ici (1)") &&
                entryRows(activity)?.map { it.entry.name } == listOf("deplacer.txt")
        }
        assertEquals("contenu", moved.readText())
    }

    @Test
    fun copyPasteKeepsClipboardAndAllowsRepeatedPaste() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        val src = File(root, "copie.txt").apply { writeText("données") }
        val target = File(root, "Cible").apply { mkdirs() }

        val activity = launch()
        openPrimaryVolume(activity)
        awaitUntil("Le fichier à copier doit être listé") {
            entryRows(activity)?.any { it.entry.name == "copie.txt" } == true
        }
        longClickEntry(activity, "copie.txt")
        clickText(activity, "Copier")
        assertTrue(hasText(activity, "Coller ici (1)"))

        clickEntry(activity, "Cible")
        awaitUntil("Le dossier cible doit être ouvert") {
            hasText(activity, "Dossier vide") && hasText(activity, "Coller ici (1)")
        }
        clickText(activity, "Coller ici (1)")
        awaitUntil("La copie doit apparaître dans le dossier cible") {
            File(target, "copie.txt").isFile
        }
        awaitUntil("Le presse-papiers doit rester actif après une copie") {
            entryRows(activity)?.map { it.entry.name } == listOf("copie.txt") &&
                hasText(activity, "Coller ici (1)")
        }
        assertTrue("La source reste en place", src.isFile)
        assertEquals("données", File(target, "copie.txt").readText())

        clickText(activity, "Coller ici (1)")
        awaitUntil("Une seconde copie doit créer un nom unique") {
            entryRows(activity)?.map { it.entry.name }?.toSet() == setOf("copie (1).txt", "copie.txt")
        }
        assertEquals("données", File(target, "copie (1).txt").readText())
    }

    @Test
    fun partialMovePasteRemapsCompletedItemsAndKeepsRemainingClipboard() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        val folderA = File(root, "A").apply { mkdirs() }
        File(folderA, "note.txt").writeText("note A")
        val folderB = File(root, "B").apply { mkdirs() }
        val insideB = File(folderB, "Cible").apply { mkdirs() }
        assertTrue(folderA.setLastModified(2_000L))
        assertTrue(folderB.setLastModified(1_000L))
        Prefs.addFavorites(context, listOf(folderA.absolutePath, folderB.absolutePath))
        Prefs.addRecent(context, File(folderA, "note.txt").absolutePath, now = 1_000L)

        val activity = launch()
        openPrimaryVolume(activity)
        awaitUntil("Les deux dossiers doivent être listés dans l'ordre attendu") {
            entryRows(activity)?.map { it.entry.name } == listOf("A", "B")
        }
        longClickEntry(activity, "A")
        longClickEntry(activity, "B")
        assertTrue(hasText(activity, "2 sélectionnés"))
        clickText(activity, "Déplacer")
        assertTrue(hasText(activity, "Déplacer ici (2)"))

        clickEntry(activity, "B")
        awaitUntil("Le dossier B doit être ouvert") {
            entryRows(activity)?.map { it.entry.name } == listOf("Cible") &&
                hasText(activity, "Déplacer ici (2)")
        }
        clickEntry(activity, "Cible")
        awaitUntil("Le dossier Cible doit être ouvert") {
            hasText(activity, "Dossier vide") && hasText(activity, "Déplacer ici (2)")
        }
        clickText(activity, "Déplacer ici (2)")

        // A est déplacé dans Cible, puis B échoue (la destination se trouve dans B).
        val movedA = File(insideB, "A")
        awaitUntil("Le premier élément doit être déplacé") {
            movedA.isDirectory && !folderA.exists()
        }
        awaitUntil("Le dialogue d'erreur doit s'afficher") {
            val dialog = ShadowDialog.getLatestDialog()
            dialog != null && dialog.isShowing &&
                dialogTexts(dialog).any { it.contains("déplacer un dossier dans lui-même") }
        }
        val errorDialog = ShadowDialog.getLatestDialog()
        clickDialogText(errorDialog, "OK")
        assertFalse(errorDialog.isShowing)

        val movedNote = File(movedA, "note.txt")
        awaitUntil("Favoris et récents de A doivent être remappés malgré l'échec partiel") {
            Prefs.favorites(context).contains(movedA.absolutePath) &&
                Prefs.recents(context).singleOrNull()?.path == movedNote.absolutePath
        }
        assertTrue("B reste en place après l'échec", folderB.isDirectory && insideB.isDirectory)
        awaitUntil("Seul l'élément non déplacé doit rester dans le presse-papiers") {
            hasText(activity, "Déplacer ici (1)")
        }
        assertEquals("note A", movedNote.readText())
    }

    @Test
    fun openingApkWithoutInstallPermissionAsksFirstWithoutRecordingRecent() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        File(root, "application.apk").writeText("apk")

        val activity = launch()
        openPrimaryVolume(activity)
        awaitUntil("L'APK doit être listé") {
            entryRows(activity)?.any { it.entry.name == "application.apk" } == true
        }
        clickEntry(activity, "application.apk")
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)
        assertTrue(dialogTexts(dialog).contains("Autoriser l'installation"))
        assertTrue("Aucun récent ne doit être ajouté avant l'ouverture réelle", Prefs.recents(context).isEmpty())
    }

    @Test
    fun openingFileRecordsRecentAfterLaunchSucceeds() {
        grantAllFilesAccess()
        val root = Environment.getExternalStorageDirectory()
        val note = File(root, "note.txt").apply { writeText("bonjour") }

        val activity = launch()
        openPrimaryVolume(activity)
        awaitUntil("Le fichier doit être listé") {
            entryRows(activity)?.any { it.entry.name == "note.txt" } == true
        }
        clickEntry(activity, "note.txt")
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(note.absolutePath), Prefs.recents(context).map { it.path })
    }
}
