package fr.gestionnaire.fichiers

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import fr.gestionnaire.fichiers.core.DuplicateSelection
import fr.gestionnaire.fichiers.core.DuplicatesFinder
import fr.gestionnaire.fichiers.core.EntryPresenceCache
import fr.gestionnaire.fichiers.core.EntrySort
import fr.gestionnaire.fichiers.core.EntryTexts
import fr.gestionnaire.fichiers.core.FileOps
import fr.gestionnaire.fichiers.core.FileTypes
import fr.gestionnaire.fichiers.core.Formatters
import fr.gestionnaire.fichiers.core.IndexQueries
import fr.gestionnaire.fichiers.core.IndexStore
import fr.gestionnaire.fichiers.core.ListingState
import fr.gestionnaire.fichiers.core.LocalEntries
import fr.gestionnaire.fichiers.core.Names
import fr.gestionnaire.fichiers.core.Prefs
import fr.gestionnaire.fichiers.core.StorageRoots
import fr.gestionnaire.fichiers.core.StorageScanner
import fr.gestionnaire.fichiers.core.TrashStore
import fr.gestionnaire.fichiers.core.ZipUtils
import fr.gestionnaire.fichiers.model.CategoryKey
import fr.gestionnaire.fichiers.model.ClipboardState
import fr.gestionnaire.fichiers.model.DuplicateGroup
import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.ScanIndex
import fr.gestionnaire.fichiers.model.SortMode
import fr.gestionnaire.fichiers.model.StorageRoot
import fr.gestionnaire.fichiers.model.TrashEntry
import fr.gestionnaire.fichiers.model.ZipEntryInfo
import fr.gestionnaire.fichiers.share.FileShareProvider
import fr.gestionnaire.fichiers.ui.Dialogs
import fr.gestionnaire.fichiers.ui.DupAdapter
import fr.gestionnaire.fichiers.ui.DupRow
import fr.gestionnaire.fichiers.ui.EntryAdapter
import fr.gestionnaire.fichiers.ui.EntryRow
import fr.gestionnaire.fichiers.ui.MATCH
import fr.gestionnaire.fichiers.ui.PullRefreshLayout
import fr.gestionnaire.fichiers.ui.TrashAdapter
import fr.gestionnaire.fichiers.ui.Ui
import fr.gestionnaire.fichiers.ui.Widgets
import fr.gestionnaire.fichiers.ui.WRAP
import fr.gestionnaire.fichiers.ui.ZipAdapter
import fr.gestionnaire.fichiers.ui.ZipRow
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executors

private const val REQ_PERM_LEGACY = 41
private const val MAX_SEARCH_RESULTS = 1500
private const val SEARCH_DEBOUNCE_MS = 150L

/** Clé d'un listing navigateur ou catégorie : écran, fichiers cachés et tri. */
private data class ListingKey(
    val dest: Dest,
    val showHidden: Boolean,
    val mode: SortMode,
    val ascending: Boolean,
)

/** Listing prêt : lignes à afficher et états particuliers du navigateur. */
private class ListingResult(
    val rows: List<EntryRow>,
    val missing: Boolean = false,
    val empty: LocalEntries.EmptyDir? = null,
)

/**
 * Activité unique du gestionnaire de fichiers.
 * Interface 100 % programmatique (thème sombre), aucune dépendance réseau.
 */
class MainActivity : Activity() {

    companion object {
        private val IO = Executors.newSingleThreadExecutor { r ->
            Thread(r, "fichiers-io").apply { isDaemon = true }
        }
        private const val KEY_DEST = "dest"
        private const val KEY_STACK = "stack"
        private const val KEY_CLIP = "clip"
        private const val KEY_CLIP_MOVE = "clip_move"
    }

    // --- Structure de l'écran ---------------------------------------------
    private lateinit var rootView: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var contentHost: FrameLayout
    private lateinit var bottomBar: LinearLayout

    private val nav = Navigator()
    private var dest: Dest
        get() = nav.current
        set(value) = nav.replace(value)
    private var roots: List<StorageRoot> = emptyList()
    private var favorites: Set<String> = emptySet()
    private var clipboard: ClipboardState? = null
    private val progressHandles = ArrayList<Ui.ProgressHandle>()
    private val main = Handler(Looper.getMainLooper())

    // --- Permissions --------------------------------------------------------
    private var lastPermission = false

    // --- Références de vues (remises à zéro à chaque rendu complet) ---------
    private var adapter: EntryAdapter? = null

    // --- Recherche ------------------------------------------------------------
    private var searchUiActive = false
    private var pendingFocusSearch = false
    private var searchCountView: TextView? = null
    private var searchEmpty: LinearLayout? = null
    private var searchEmptyTitle: TextView? = null
    private var searchEmptyMessage: TextView? = null
    private var searchEmptyIcon: ImageView? = null
    private var searchList: AbsListView? = null
    private var searchEdit: EditText? = null
    private var searchPending = false
    private var searchRequestId = 0
    private val searchDebounce = Runnable { updateSearchResults() }

    // --- Corbeille ------------------------------------------------------------
    private var trashItems: List<TrashEntry>? = null
    private var trashAdapter: TrashAdapter? = null
    private var trashLoading = false
    private var trashToken = 0

    // --- Doublons -------------------------------------------------------------
    private var dupGroups: List<DuplicateGroup>? = null
    private var dupRunning = false
    private var dupProgressText = "Recherche des doublons…"
    private var dupProgressView: TextView? = null
    private val dupChecked: MutableSet<String> = HashSet()
    private var dupAdapter: DupAdapter? = null
    private var dupRows: List<DupRow> = emptyList()
    private var dupToken = 0

    // --- Archive ZIP ----------------------------------------------------------
    private var zipLoadedPath: String? = null
    private var zipLoadingPath: String? = null
    private var zipErrorPath: String? = null
    private var zipError: String? = null
    private var zipEntries: List<ZipEntryInfo> = emptyList()
    private var zipRows: List<ZipRow> = emptyList()
    private val zipChecked: MutableSet<String> = HashSet()
    private var zipDest: File? = null
    private var zipAdapter: ZipAdapter? = null

    // --- Index ----------------------------------------------------------------
    private var indexRequested = false
    private lateinit var presence: EntryPresenceCache

    // --- Listes navigateur / catégorie (calculées hors thread UI) -------------
    private lateinit var listings: ListingState<ListingKey, ListingResult>

    // =======================================================================
    // Cycle de vie
    // =======================================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupEdgeToEdge()
        roots = StorageRoots.load(this)
        favorites = Prefs.favorites(this).toSet()
        presence = EntryPresenceCache(
            io = IO,
            post = { main.post(it) },
            invalidationToken = { IndexStore.generation },
        )
        presence.listener = { onPresenceUpdated() }
        listings = ListingState(
            io = IO,
            post = { main.post(it) },
            invalidationToken = { IndexStore.generation },
        )
        listings.listener = { onListingReady() }
        lastPermission = hasStoragePermission()
        buildLayout()
        restoreFrom(savedInstanceState)
        registerBack()
        render()
    }

    private fun setupEdgeToEdge() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
        }
    }

    private fun buildLayout() {
        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
            layoutParams = ViewGroup.LayoutParams(MATCH, MATCH)
        }
        topBar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contentHost = FrameLayout(this)
        bottomBar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rootView.addView(topBar, LinearLayout.LayoutParams(MATCH, WRAP))
        rootView.addView(contentHost, LinearLayout.LayoutParams(MATCH, 0, 1f))
        rootView.addView(bottomBar, LinearLayout.LayoutParams(MATCH, WRAP))
        rootView.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
                )
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom,
                )
            }
            insets
        }
        setContentView(rootView)
    }

    private fun restoreFrom(state: Bundle?) {
        if (state == null) return
        nav.restore(state.getString(KEY_DEST), state.getStringArrayList(KEY_STACK))
        val clip = state.getStringArrayList(KEY_CLIP)
        if (clip != null) clipboard = ClipboardState(clip, state.getBoolean(KEY_CLIP_MOVE, false))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_DEST, encodeDest(dest))
        outState.putStringArrayList(KEY_STACK, ArrayList(nav.saveStack()))
        clipboard?.let { c ->
            outState.putStringArrayList(KEY_CLIP, ArrayList(c.paths))
            outState.putBoolean(KEY_CLIP_MOVE, c.move)
        }
    }

    private fun registerBack() {
        if (Build.VERSION.SDK_INT >= 33) registerBackApi33()
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.TIRAMISU)
    private fun registerBackApi33() {
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
            object : android.window.OnBackInvokedCallback {
                override fun onBackInvoked() {
                    handleBack()
                }
            },
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT >= 33) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        } else {
            handleBack()
        }
    }

    private fun handleBack() {
        if (!hasStoragePermission()) {
            finish()
            return
        }
        val ad = adapter
        if (ad != null && ad.selectionMode) {
            exitSelection()
            return
        }
        when (nav.back()) {
            BackOutcome.FINISH -> finish()
            BackOutcome.POP -> {
                hideKeyboard()
                resetScreenState()
                render()
            }
            BackOutcome.HOME -> {
                resetScreenState()
                render()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val granted = hasStoragePermission()
        if (granted != lastPermission) {
            lastPermission = granted
            roots = StorageRoots.load(this)
            IndexStore.invalidate()
            favorites = Prefs.favorites(this).toSet()
            render()
        }
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        if (::presence.isInitialized) presence.listener = null
        if (::listings.isInitialized) listings.listener = null
        for (h in progressHandles.toList()) h.dismissNow()
        progressHandles.clear()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERM_LEGACY) return
        val ok = hasStoragePermission()
        if (ok != lastPermission) {
            lastPermission = ok
            roots = StorageRoots.load(this)
            IndexStore.invalidate()
            favorites = Prefs.favorites(this).toSet()
            render()
        } else if (!ok) {
            Ui.toast(this, "Autorisation refusée : le stockage reste inaccessible")
        }
    }

    // =======================================================================
    // Permissions
    // =======================================================================

    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= 30) {
            openStoragePermissionSettings()
        } else {
            requestPermissions(
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQ_PERM_LEGACY,
            )
        }
    }

    private fun openStoragePermissionSettings() {
        if (Build.VERSION.SDK_INT >= 30) {
            val appIntent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            try {
                startActivity(appIntent)
            } catch (_: Exception) {
                runCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            }
        } else {
            requestStoragePermission()
        }
    }

    private fun renderPermissionScreen() {
        resetViewRefs()
        topBar.removeAllViews()
        bottomBar.removeAllViews()
        contentHost.removeAllViews()
        val col = Widgets.permissionScreen(this) { requestStoragePermission() }
        contentHost.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    // =======================================================================
    // Navigation et rendu
    // =======================================================================

    private fun navigate(d: Dest) {
        if (!hasStoragePermission()) {
            render()
            return
        }
        nav.navigate(d)
        if (d is Dest.Search) pendingFocusSearch = true
        hideKeyboard()
        resetScreenState()
        render()
    }

    private fun switchTab(index: Int) {
        nav.switchTab(index)
        hideKeyboard()
        resetScreenState()
        render()
    }

    /**
     * Vide les états transitoires désynchronisés après un changement d'écran.
     * En mode [refreshing] (« tirer pour actualiser »), ce sont au contraire les états de
     * l'écran courant (hors recherche, traitée à part) qui sont vidés pour forcer leur rechargement.
     */
    private fun resetScreenState(refreshing: Boolean = false) {
        listings.reset()
        val d = dest
        if (!refreshing && d !is Dest.Search) {
            searchUiActive = false
            searchPending = false
            searchRequestId++
            main.removeCallbacks(searchDebounce)
            searchList = null
            searchEmpty = null
            searchEmptyTitle = null
            searchEmptyMessage = null
            searchEmptyIcon = null
            searchCountView = null
            searchEdit = null
        }
        val onTrash = d is Dest.Tab && d.index == TAB_TRASH
        if (if (refreshing) onTrash else !onTrash) {
            trashItems = null
            trashAdapter = null
            trashLoading = false
            trashToken++
        }
        val onDuplicates = d == Dest.Duplicates
        if (if (refreshing) onDuplicates else !onDuplicates) {
            dupToken++
            dupRunning = false
            dupGroups = null
            dupRows = emptyList()
            dupChecked.clear()
            dupProgressView = null
            dupProgressText = "Recherche des doublons…"
        }
        val onZip = d is Dest.ZipViewer
        if (if (refreshing) onZip else !onZip) {
            zipLoadedPath = null
            zipLoadingPath = null
            zipErrorPath = null
            zipError = null
            zipEntries = emptyList()
            zipRows = emptyList()
            zipChecked.clear()
            zipDest = null
            zipAdapter = null
        }
    }

    /** Remet à zéro les seules références de vues avant un rendu complet du contenu. */
    private fun resetViewRefs() {
        adapter = null
        searchCountView = null
        searchEmpty = null
        searchEmptyTitle = null
        searchEmptyMessage = null
        searchEmptyIcon = null
        searchList = null
        searchEdit = null
        dupProgressView = null
        dupAdapter = null
        zipAdapter = null
        trashAdapter = null
    }

    private fun render() {
        if (!hasStoragePermission()) {
            resetScreenState()
            renderPermissionScreen()
            return
        }
        favorites = Prefs.favorites(this).toSet()
        val d = dest
        if (d is Dest.Search && searchUiActive) {
            updateSearchResults()
            return
        }
        resetViewRefs()
        contentHost.removeAllViews()
        when (d) {
            is Dest.Tab -> when (d.index) {
                TAB_HOME -> renderHome()
                TAB_FAVORITES -> renderFavorites()
                TAB_STORAGE -> renderStorage()
                else -> renderTrash()
            }
            is Dest.Browser -> renderBrowser(d)
            is Dest.Category -> renderCategory(d)
            is Dest.Search -> renderSearch(d)
            is Dest.ZipViewer -> renderZipViewer(d)
            Dest.Recents -> renderRecents()
            Dest.Analysis -> renderAnalysis()
            Dest.Duplicates -> renderDuplicates()
            Dest.Settings -> renderSettings()
        }
        updateBars()
    }

    /** Après une écriture sur le stockage : invalide l'index et rafraîchit l'écran courant. */
    private fun refreshAfterChange() {
        clearSelectionState()
        IndexStore.invalidate()
        if (dest is Dest.Search && searchUiActive) updateBars()
        render()
    }

    /** Enveloppe un contenu défilable dans le geste natif « tirer pour actualiser ». */
    private fun attachPullRefresh(content: View): PullRefreshLayout {
        val layout = PullRefreshLayout(this, content)
        layout.onRefresh = { refreshFromPull(layout) }
        return layout
    }

    /** Page défilable standard (marges 16 dp, 4 dp en haut, 24 dp en bas) avec « tirer pour actualiser ». */
    private fun scrollPage(): LinearLayout {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(4f), dp(16f), dp(24f))
        }
        scroll.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        contentHost.addView(attachPullRefresh(scroll), FrameLayout.LayoutParams(MATCH, MATCH))
        return col
    }

    /**
     * Relit le stockage (volumes, favoris, index) puis reconstruit ou relance
     * l'écran courant, comme un nouveau rendu.
     */
    private fun refreshFromPull(source: PullRefreshLayout) {
        if (isDestroyed || isFinishing) return
        if (!hasStoragePermission()) {
            source.finishRefresh()
            render()
            return
        }
        clearSelectionState()
        roots = StorageRoots.load(this)
        favorites = Prefs.favorites(this).toSet()
        IndexStore.invalidate()
        if (dest is Dest.Search) {
            updateSearchResults()
            source.finishRefresh()
            return
        }
        resetScreenState(refreshing = true)
        render()
        source.finishRefresh()
    }

    private fun ensureIndex() {
        if (IndexStore.peek() != null) return
        if (indexRequested) return
        indexRequested = true
        IndexStore.get(this, false) {
            indexRequested = false
            if (isDestroyed || isFinishing) return@get
            onIndexReady()
        }
    }

    private fun onIndexReady() {
        favorites = Prefs.favorites(this).toSet()
        if (dest is Dest.Search && searchUiActive) {
            updateSearchResults()
        } else if (needsIndex(dest)) {
            render()
        }
    }

    private fun needsIndex(d: Dest): Boolean = when (d) {
        is Dest.Tab -> d.index == TAB_HOME
        is Dest.Category, is Dest.Search, Dest.Analysis, Dest.Duplicates -> true
        else -> false
    }

    /** Rafraîchit l'écran quand la validation hors thread des favoris ou des récents aboutit. */
    private fun onPresenceUpdated() {
        if (isDestroyed || isFinishing || !hasStoragePermission()) return
        val d = dest
        val relevant = d == Dest.Recents || (d is Dest.Tab && (d.index == TAB_HOME || d.index == TAB_FAVORITES))
        if (!relevant || adapter?.selectionMode == true) return
        render()
    }

    /** Rafraîchit l'écran quand le listing hors thread du navigateur ou d'une catégorie aboutit. */
    private fun onListingReady() {
        if (isDestroyed || isFinishing) return
        val d = dest
        if (d is Dest.Browser || d is Dest.Category) render()
    }

    // =======================================================================
    // Barres (haut / bas)
    // =======================================================================

    private fun updateBars() {
        topBar.removeAllViews()
        bottomBar.removeAllViews()
        if (!hasStoragePermission()) {
            topBar.visibility = View.GONE
            bottomBar.visibility = View.GONE
            return
        }
        topBar.visibility = View.VISIBLE
        bottomBar.visibility = View.VISIBLE

        val ad = adapter
        if (ad != null && ad.selectionMode) {
            buildSelectionBars(ad)
            return
        }
        when (val d = dest) {
            is Dest.Tab -> {
                when (d.index) {
                    TAB_HOME -> screenTop("Accueil", "Mes fichiers, en local", actions = listOf(searchAction()))
                    TAB_FAVORITES -> screenTop("Favoris", favoritesSubtitle(), actions = listOf(searchAction()))
                    TAB_STORAGE -> screenTop("Stockage", "Volumes et espace disponible", actions = listOf(searchAction()))
                    else -> {
                        val items = trashItems
                        val sub = when {
                            items == null -> null
                            items.isEmpty() -> "Vide"
                            items.size == 1 -> "1 élément · conservé 30 jours"
                            else -> "${formatCount(items.size)} éléments · conservés 30 jours"
                        }
                        screenTop(
                            "Corbeille",
                            sub,
                            onBack = null,
                            actions = listOf(searchAction()) + if (items != null && items.isNotEmpty()) {
                                listOf(textAction("Vider", Ui.RED) { confirmEmptyTrash() })
                            } else {
                                emptyList()
                            },
                        )
                    }
                }
                buildBottomNav(d.index)
            }
            is Dest.Browser -> {
                val listing = listings.peek(listingKey(d))
                val subtitle = when {
                    listing == null -> "Chargement…"
                    listing.missing -> "Dossier introuvable"
                    listing.rows.isEmpty() -> "Aucun élément"
                    listing.rows.size == 1 -> "1 élément"
                    else -> "${formatCount(listing.rows.size)} éléments"
                }
                screenTop(
                    dirTitle(d.dir),
                    subtitle,
                    onBack = { handleBack() },
                    actions = listOf(
                        Ui.iconButton(this, R.drawable.ic_search, Ui.TEXT_PRIMARY, description = "Rechercher dans ce dossier") { navigate(Dest.Search(d.dir, "")) },
                        Ui.iconButton(this, R.drawable.ic_more, Ui.TEXT_PRIMARY, description = "Options d'affichage") { showViewMenu(includeFolder = true) },
                    ),
                )
                buildBrowserBottomBar(d.dir)
            }
            is Dest.Category -> {
                val listing = listings.peek(listingKey(d))
                val count = if (IndexStore.peek() == null || listing == null) null else listing.rows.size
                val subtitle = when (count) {
                    null -> "Chargement…"
                    0 -> "Aucun élément"
                    1 -> "1 élément"
                    else -> "${formatCount(count)} éléments"
                }
                screenTop(
                    Ui.keyLabel(d.key),
                    subtitle,
                    onBack = { handleBack() },
                    actions = listOf(
                        Ui.iconButton(this, R.drawable.ic_search, Ui.TEXT_PRIMARY, description = "Rechercher dans tout le stockage") { navigate(Dest.Search(null, "")) },
                        Ui.iconButton(this, R.drawable.ic_more, Ui.TEXT_PRIMARY, description = "Options d'affichage") { showViewMenu(includeFolder = false) },
                    ),
                )
            }
            is Dest.Search -> {
                buildSearchTopBar(d)
                if (pendingFocusSearch) {
                    pendingFocusSearch = false
                    main.post {
                        searchEdit?.let { edit ->
                            edit.requestFocus()
                            edit.setSelection(edit.text.length)
                            showKeyboard(edit)
                        }
                    }
                }
            }
            is Dest.ZipViewer -> {
                val loaded = zipLoadedPath == d.zipPath
                val totalSize = zipEntries.sumOf { if (it.isDir) 0L else it.size }
                val subtitle = when {
                    loaded -> "${formatCount(zipEntries.size)} entrée${if (zipEntries.size > 1) "s" else ""} · ${Formatters.formatSize(totalSize)}"
                    zipErrorPath == d.zipPath -> "Archive illisible"
                    else -> "Lecture de l'archive…"
                }
                screenTop(zipFileName(d.zipPath), subtitle, onBack = { handleBack() })
                if (loaded && zipEntries.isNotEmpty()) buildZipBottomBar()
            }
            Dest.Recents -> {
                val recentSource = Prefs.recents(this)
                val recentView = presence.recents(recentSource)
                val pending = !recentView.ready && recentSource.isNotEmpty() && recentView.entries.isEmpty()
                val count = recentView.entries.size
                val subtitle = when {
                    pending -> null
                    count == 0 -> "Aucun fichier récent"
                    count == 1 -> "1 fichier"
                    else -> "${formatCount(count)} fichiers"
                }
                screenTop(
                    "Récents",
                    subtitle,
                    onBack = { handleBack() },
                    actions = if (count > 0) {
                        listOf(Ui.iconButton(this, R.drawable.ic_trash, Ui.TEXT_PRIMARY, description = "Effacer les récents") { confirmClearRecents() })
                    } else {
                        emptyList()
                    },
                )
            }
            Dest.Analysis -> screenTop("Analyse du stockage", "Répartition et gros fichiers", onBack = { handleBack() })
            Dest.Duplicates -> {
                val groups = dupGroups
                val subtitle = when {
                    groups == null -> "Recherche en cours…"
                    groups.isEmpty() -> "Aucun doublon"
                    groups.size == 1 -> "1 groupe de doublons"
                    else -> "${formatCount(groups.size)} groupes de doublons"
                }
                screenTop("Doublons", subtitle, onBack = { handleBack() })
                if (groups != null && groups.isNotEmpty()) buildDupBottomBar(groups)
            }
            Dest.Settings -> screenTop("Paramètres", "Affichage, données et à propos", onBack = { handleBack() })
        }
    }

    private fun screenTop(
        title: String,
        subtitle: String? = null,
        onBack: (() -> Unit)? = null,
        actions: List<View> = emptyList(),
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(if (onBack != null) 6f else 20f), dp(10f), dp(8f), dp(6f))
        }
        if (onBack != null) {
            row.addView(Ui.iconButton(this, R.drawable.ic_back, Ui.TEXT_PRIMARY, description = "Retour") { onBack() })
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(
            Ui.text(this, title, if (onBack != null) 21f else 24f, Ui.TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        if (!subtitle.isNullOrEmpty()) {
            col.addView(
                Ui.text(this, subtitle, 12.5f, Ui.TEXT_SECONDARY).apply {
                    setPadding(0, dp(3f), 0, 0)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
        }
        row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(2f) })
        for (a in actions) row.addView(a)
        topBar.addView(row)
    }

    private fun searchAction(): View = Ui.iconButton(
        this,
        R.drawable.ic_search,
        Ui.TEXT_PRIMARY,
        description = "Rechercher",
    ) { navigate(Dest.Search(null, "")) }

    private fun buildBottomNav(active: Int) {
        bottomBar.addView(divider())
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4f), 0, dp(4f))
        }
        val items = listOf(
            Triple("Accueil", R.drawable.ic_home, TAB_HOME),
            Triple("Favoris", R.drawable.ic_star_outline, TAB_FAVORITES),
            Triple("Stockage", R.drawable.ic_storage, TAB_STORAGE),
            Triple("Corbeille", R.drawable.ic_trash, TAB_TRASH),
        )
        for ((label, iconRes, index) in items) {
            val selected = index == active
            val color = if (selected) Ui.ACCENT else Ui.TEXT_SECONDARY
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(8f), 0, dp(8f))
                background = Ui.ripple(Ui.rounded(this@MainActivity, Color.TRANSPARENT, 14f), 0x22FFFFFF)
                isClickable = true
                setOnClickListener {
                    if (index != active || dest !is Dest.Tab || nav.canGoBack) switchTab(index)
                }
            }
            val res = if (index == TAB_FAVORITES && selected) R.drawable.ic_star else iconRes
            item.addView(Ui.icon(this, res, color, 22))
            item.addView(
                Ui.text(this, label, 11f, color, bold = selected).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(4f), 0, 0)
                },
            )
            item.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
            row.addView(item)
        }
        bottomBar.addView(row)
    }

    private fun buildBrowserBottomBar(dirPath: String) {
        bottomBar.addView(divider())
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
        }
        val clip = clipboard
        val newBtn = Ui.pillButton(this, "Nouveau dossier", primary = clip == null) { newFolderDialog() }
        newBtn.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        row.addView(newBtn)
        if (clip != null) {
            row.addView(View(this), LinearLayout.LayoutParams(dp(10f), 1))
            val label = (if (clip.move) "Déplacer ici" else "Coller ici") + " (${clip.paths.size})"
            val pasteBtn = Ui.pillButton(this, label, primary = true) { pasteClipboard(File(dirPath)) }
            pasteBtn.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
            row.addView(pasteBtn)
        }
        bottomBar.addView(row)
    }

    private fun buildSelectionBars(ad: EntryAdapter) {
        val count = ad.selected.size
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), dp(4f), dp(8f), dp(4f))
        }
        top.addView(Ui.iconButton(this, R.drawable.ic_close, Ui.TEXT_PRIMARY, description = "Quitter la sélection") { exitSelection() })
        top.addView(
            Ui.text(
                this,
                if (count <= 1) "$count sélectionné" else "${formatCount(count)} sélectionnés",
                19f,
                Ui.TEXT_PRIMARY,
                bold = true,
            ).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(4f) },
        )
        top.addView(textAction("Tout sélectionner") { selectAll() })
        topBar.addView(top)

        bottomBar.addView(divider())
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        row.addView(selectionAction(R.drawable.ic_share, "Partager", Ui.TEXT_PRIMARY) { shareSelection() })
        row.addView(selectionAction(R.drawable.ic_copy, "Copier", Ui.TEXT_PRIMARY) { startClipboard(false) })
        row.addView(selectionAction(R.drawable.ic_move, "Déplacer", Ui.TEXT_PRIMARY) { startClipboard(true) })
        row.addView(selectionAction(R.drawable.ic_trash, "Supprimer", Ui.RED) { askDelete(selectedEntries()) })
        row.addView(selectionAction(R.drawable.ic_more, "Plus", Ui.TEXT_PRIMARY) { showSelectionMore() })
        bottomBar.addView(row)
    }

    private fun selectionAction(iconRes: Int, label: String, tint: Int, onClick: () -> Unit): LinearLayout {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8f), 0, dp(6f))
            background = Ui.ripple(Ui.rounded(this@MainActivity, Color.TRANSPARENT, 14f), 0x22FFFFFF)
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        }
        col.addView(Ui.icon(this, iconRes, tint, 22))
        col.addView(
            Ui.text(this, label, 11f, tint).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(5f), 0, 0)
                maxLines = 1
            },
        )
        return col
    }

    private fun buildSearchTopBar(d: Dest.Search) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), dp(8f), dp(8f), dp(8f))
        }
        row.addView(Ui.iconButton(this, R.drawable.ic_back, Ui.TEXT_PRIMARY, description = "Retour") { handleBack() })
        val edit = EditText(this).apply {
            setText(d.query)
            setSelection(text.length)
            hint = "Rechercher"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(Ui.TEXT_PRIMARY)
            setHintTextColor(Ui.TEXT_TERTIARY)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = Ui.rounded(this@MainActivity, Ui.SURFACE, 14f, Ui.STROKE, 1f)
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
        }
        row.addView(edit, LinearLayout.LayoutParams(0, WRAP, 1f))
        val clear = Ui.iconButton(this, R.drawable.ic_close, Ui.TEXT_SECONDARY, description = "Effacer la recherche") { edit.setText("") }
        clear.visibility = if (d.query.isEmpty()) View.GONE else View.VISIBLE
        row.addView(clear)
        edit.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                updateSearchResults()
                hideKeyboard()
                true
            } else {
                false
            }
        }
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString() ?: ""
                clear.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
                val cur = dest
                if (cur !is Dest.Search) return
                if (cur.query == q) return
                dest = Dest.Search(cur.scopeDir, q)
                val ad = adapter
                if (ad != null && ad.selectionMode) {
                    ad.selectionMode = false
                    ad.selected.clear()
                    updateBars()
                    searchEdit?.requestFocus()
                    searchEdit?.setSelection(searchEdit?.text?.length ?: 0)
                }
                scheduleSearchUpdate()
            }
        })
        searchEdit = edit
        topBar.addView(row)
    }

    private fun buildDupBottomBar(groups: List<DuplicateGroup>) {
        val checkedFiles = DuplicateSelection.filesToTrash(groups, dupChecked)
        val fullyChecked = DuplicateSelection.fullyCheckedGroups(groups, dupChecked)
        val reclaim = checkedFiles.sumOf { it.size }
        bottomBar.addView(divider())
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(8f), dp(12f), dp(8f))
        }
        val label = when {
            fullyChecked.isNotEmpty() -> "Conservez au moins une copie par groupe"
            checkedFiles.isEmpty() -> "Aucun fichier sélectionné"
            checkedFiles.size == 1 -> "1 fichier · ${Formatters.formatSize(reclaim)} récupérable"
            else -> "${formatCount(checkedFiles.size)} fichiers · ${Formatters.formatSize(reclaim)} récupérables"
        }
        row.addView(
            Ui.text(this, label, 13f, if (checkedFiles.isEmpty()) Ui.TEXT_SECONDARY else Ui.TEXT_PRIMARY).apply {
                setLineSpacing(Ui.dpF(this@MainActivity, 2f), 1f)
            },
            LinearLayout.LayoutParams(0, WRAP, 1f),
        )
        val button = Ui.pillButton(
            this,
            "Supprimer",
            primary = false,
            danger = true,
            enabled = checkedFiles.isNotEmpty() && fullyChecked.isEmpty(),
        ) { confirmDeleteDuplicates(checkedFiles) }
        row.addView(button, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(10f) })
        bottomBar.addView(row)
    }

    private fun buildZipBottomBar() {
        val selected = zipEntries.count { it.name in zipChecked }
        val destDir = zipDest
        bottomBar.addView(divider())
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(8f), dp(14f), dp(10f))
        }
        val destParent = destDir?.parent
        val destParentTitle = if (destParent != null) dirTitle(destParent) else ""
        if (destDir != null) {
            col.addView(
                Ui.text(this@MainActivity, "Destination : $destParentTitle › ${destDir.name}", 12.5f, Ui.TEXT_SECONDARY).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val label = when (selected) {
            0 -> "Aucune entrée sélectionnée"
            1 -> "1 entrée sélectionnée"
            else -> "${formatCount(selected)} entrées sélectionnées"
        }
        row.addView(
            Ui.text(this, label, 13f, if (selected == 0) Ui.TEXT_SECONDARY else Ui.TEXT_PRIMARY),
            LinearLayout.LayoutParams(0, WRAP, 1f),
        )
        val button = Ui.pillButton(this, "Extraire", primary = true, enabled = selected > 0) { startExtraction() }
        row.addView(button, LinearLayout.LayoutParams(WRAP, WRAP))
        col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8f) })
        bottomBar.addView(col)
    }

    // =======================================================================
    // Petits composants d'interface
    // =======================================================================

    private fun dp(value: Float): Int = Ui.dp(this, value)

    private fun divider(): View = Widgets.divider(this)

    private fun textAction(label: String, color: Int = Ui.ACCENT, onClick: () -> Unit): TextView =
        Widgets.textAction(this, label, color, onClick)

    private fun sectionHeaderRow(label: String, action: String?, onAction: () -> Unit): LinearLayout =
        Widgets.sectionHeaderRow(this, label, action, onAction)

    private fun note(text: String): TextView = Widgets.note(this, text)

    private fun noteCard(text: String): TextView = Widgets.noteCard(this, text)

    private fun cardBox(): LinearLayout = Widgets.cardBox(this)

    private fun infoRow(
        iconRes: Int,
        title: String,
        subtitle: String?,
        color: Int = Ui.ACCENT,
        onClick: (() -> Unit)? = null,
    ): LinearLayout = Widgets.infoRow(this, iconRes, title, subtitle, color, onClick)

    private fun switchRow(title: String, subtitle: String, checked: Boolean, onChanged: (Boolean) -> Unit): LinearLayout =
        Widgets.switchRow(this, title, subtitle, checked, onChanged)

    private fun volumeCard(root: StorageRoot): LinearLayout =
        Widgets.volumeCard(this, root) { navigate(Dest.Browser(root.path)) }

    private fun recentCard(entry: FileEntry): LinearLayout =
        Widgets.recentCard(this, entry) { openEntry(entry) }

    private fun categoryTile(key: CategoryKey, count: Int?): LinearLayout =
        Widgets.categoryTile(this, key, count) { navigate(Dest.Category(key)) }

    // =======================================================================
    // Écrans : Accueil, Favoris, Stockage, Corbeille
    // =======================================================================

    private fun renderHome() {
        val col = scrollPage()

        // Récents
        val recentSource = Prefs.recents(this)
        val recentView = presence.recents(recentSource)
        val recents = recentView.entries.take(10)
        col.addView(sectionHeaderRow("Récents", if (recents.isNotEmpty()) "Tout voir" else null) { navigate(Dest.Recents) })
        if (recents.isEmpty()) {
            if (!recentView.ready && recentSource.isNotEmpty()) {
                col.addView(noteCard("Chargement des récents…"))
            } else {
                col.addView(noteCard("Les fichiers que vous ouvrez apparaîtront ici."))
            }
        } else {
            val hScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
            }
            val cards = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (e in recents) cards.addView(recentCard(e))
            hScroll.addView(cards)
            col.addView(hScroll, LinearLayout.LayoutParams(MATCH, WRAP))
        }

        // Catégories
        col.addView(Ui.sectionHeader(this, "Catégories"))
        val index = IndexStore.peek()
        if (index == null) ensureIndex()
        val counts: Map<CategoryKey, Int>? = index?.let { IndexQueries.categoryCounts(it, Prefs.showHidden(this)) }
        val catScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        val catRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (key in CategoryKey.values()) catRow.addView(categoryTile(key, counts?.get(key)))
        catScroll.addView(catRow)
        col.addView(catScroll, LinearLayout.LayoutParams(MATCH, WRAP))

        // Stockage
        col.addView(sectionHeaderRow("Stockage", "Détails") { switchTab(TAB_STORAGE) })
        if (roots.isEmpty()) {
            col.addView(noteCard("Aucun volume de stockage détecté."))
        } else {
            for (root in roots) col.addView(volumeCard(root))
        }

        // Outils
        col.addView(Ui.sectionHeader(this, "Outils"))
        col.addView(infoRow(R.drawable.ic_pie, "Analyse du stockage", "Répartition par type, plus gros fichiers, doublons", Ui.CYAN) { navigate(Dest.Analysis) })
        col.addView(infoRow(R.drawable.ic_duplicates, "Fichiers en double", "Repérer les copies identiques pour libérer de l'espace", Ui.PURPLE) { navigate(Dest.Duplicates) })
        col.addView(infoRow(R.drawable.ic_settings, "Paramètres", "Tri, affichage, corbeille, à propos", Ui.TEXT_SECONDARY) { navigate(Dest.Settings) })
    }

    private fun renderFavorites() {
        val favList = Prefs.favorites(this)
        val view = presence.favorites(favList)
        if (!view.ready && view.entries.isEmpty() && favList.isNotEmpty()) {
            contentHost.addView(
                Ui.loadingState(this, "Chargement des favoris…"),
                FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER),
            )
            return
        }
        val entries = view.entries
        val sorted = EntrySort.sorted(entries, SortMode.NAME, true) { it }
        if (sorted.isEmpty()) {
            val msg = if (favList.isEmpty()) {
                "Ajoutez des fichiers ou dossiers à vos favoris depuis le menu Plus pour les retrouver ici."
            } else {
                "Les éléments favoris n'existent plus sur le stockage."
            }
            contentHost.addView(Ui.emptyState(this, R.drawable.ic_star_outline, "Aucun favori", msg))
            return
        }
        val host = FrameLayout(this)
        contentHost.addView(host, FrameLayout.LayoutParams(MATCH, MATCH))
        buildEntryList(host, sorted.map { EntryRow.located(it, roots) }, allowGrid = true)
    }

    private fun renderStorage() {
        val col = scrollPage()

        col.addView(Ui.sectionHeader(this, "Volumes"))
        if (roots.isEmpty()) {
            col.addView(noteCard("Aucun volume de stockage détecté."))
        } else {
            for (root in roots) col.addView(volumeCard(root))
        }
        col.addView(Ui.sectionHeader(this, "Analyse"))
        col.addView(infoRow(R.drawable.ic_pie, "Analyse du stockage", "Répartition par type, plus gros fichiers, doublons", Ui.CYAN) { navigate(Dest.Analysis) })
        col.addView(
            note(
                "Les dossiers « Android » et « .thumbnails » ne sont pas inclus dans les catégories ni dans l'analyse, " +
                    "mais restent accessibles depuis le navigateur de dossiers. Les volumes amovibles apparaissent " +
                    "lorsqu'ils sont connectés.",
            ),
        )
    }

    private fun renderTrash() {
        val items = trashItems
        if (items == null) {
            contentHost.addView(
                Ui.loadingState(this, "Chargement de la corbeille…"),
                FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER),
            )
            requestTrashLoad()
            return
        }
        if (items.isEmpty()) {
            contentHost.addView(
                Ui.emptyState(
                    this,
                    R.drawable.ic_trash,
                    "Corbeille vide",
                    "Les éléments supprimés sont conservés 30 jours ici avant d'être effacés définitivement.",
                ),
            )
            return
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val totalSize = items.sumOf { it.size }
        val summary = "${formatCount(items.size)} élément${if (items.size > 1) "s" else ""} · ${Formatters.formatSize(totalSize)} · conservés 30 jours"
        col.addView(
            Ui.text(this, summary, 12.5f, Ui.TEXT_SECONDARY).apply { setPadding(dp(18f), dp(8f), dp(18f), dp(6f)) },
            LinearLayout.LayoutParams(MATCH, WRAP),
        )
        val list = ListView(this).apply {
            divider = null
            dividerHeight = 0
            isVerticalScrollBarEnabled = false
            setPadding(dp(8f), 0, dp(8f), dp(8f))
            clipToPadding = false
        }
        val tAd = TrashAdapter(this)
        tAd.submit(items)
        trashAdapter = tAd
        list.adapter = tAd
        list.setOnItemClickListener { _, _, position, _ ->
            val entry = tAd.getItem(position) as? TrashEntry ?: return@setOnItemClickListener
            showTrashActions(entry)
        }
        col.addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
        contentHost.addView(attachPullRefresh(col), FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun requestTrashLoad() {
        if (trashLoading) return
        trashLoading = true
        val token = trashToken
        val ctx = applicationContext
        IO.execute {
            val list = runCatching { TrashStore.list(ctx) }.getOrElse { emptyList() }
            main.post {
                if (isDestroyed || isFinishing) return@post
                if (token != trashToken) return@post
                trashLoading = false
                if (dest != Dest.Tab(TAB_TRASH)) return@post
                if (trashItems == null) {
                    trashItems = list
                    render()
                }
            }
        }
    }

    // =======================================================================
    // Écrans : Navigateur, Catégorie, Recherche, Récents
    // =======================================================================

    private fun renderBrowser(d: Dest.Browser) {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contentHost.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        col.addView(buildCrumbs(d.dir), LinearLayout.LayoutParams(MATCH, WRAP))
        val host = FrameLayout(this)
        col.addView(host, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val key = listingKey(d)
        val listing = listings.get(key) {
            val result = try {
                LocalEntries.browserListing(File(d.dir), key.showHidden, key.mode, key.ascending)
            } catch (_: Throwable) {
                LocalEntries.DirListing.Missing
            }
            when (result) {
                LocalEntries.DirListing.Missing -> ListingResult(emptyList(), missing = true)
                is LocalEntries.DirListing.Present -> ListingResult(
                    rows = result.entries.map { EntryRow.browser(it) },
                    empty = result.empty,
                )
            }
        }
        if (listing == null) {
            host.addView(Ui.loadingState(this, "Chargement du dossier…"))
            return
        }
        if (listing.missing) {
            host.addView(Ui.emptyState(this, R.drawable.ic_folder, "Dossier introuvable", "Ce dossier n'existe plus ou n'est pas accessible."))
            return
        }
        if (listing.rows.isEmpty()) {
            val (icon, title, msg) = when (listing.empty) {
                LocalEntries.EmptyDir.UNREADABLE -> Triple(R.drawable.ic_folder, "Accès refusé", "Ce dossier ne peut pas être lu.")
                LocalEntries.EmptyDir.HIDDEN_ONLY -> Triple(
                    R.drawable.ic_folder_open,
                    "Dossier vide",
                    "Ce dossier ne contient que des éléments cachés. Activez « Afficher les fichiers cachés » dans les paramètres.",
                )
                else -> Triple(R.drawable.ic_folder_open, "Dossier vide", "Ce dossier ne contient aucun élément.")
            }
            host.addView(Ui.emptyState(this, icon, title, msg))
            return
        }
        buildEntryList(host, listing.rows, allowGrid = true)
    }

    private fun buildCrumbs(dirPath: String): HorizontalScrollView =
        Widgets.crumbs(this, roots, dirPath) { target -> navigate(Dest.Browser(target)) }

    private fun renderCategory(d: Dest.Category) {
        val index = IndexStore.peek()
        if (index == null) {
            contentHost.addView(
                Ui.loadingState(this, "Analyse du stockage…"),
                FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER),
            )
            ensureIndex()
            return
        }
        val key = listingKey(d)
        val rootsSnapshot = roots
        val listing = listings.get(key) {
            val sorted: List<FileEntry> = try {
                EntrySort.sorted(
                    IndexQueries.categoryEntries(index, d.key, key.showHidden),
                    key.mode,
                    key.ascending,
                ) { it }
            } catch (_: Throwable) {
                emptyList()
            }
            ListingResult(sorted.map { EntryRow.located(it, rootsSnapshot) })
        }
        if (listing == null) {
            contentHost.addView(
                Ui.loadingState(this, "Chargement des fichiers…"),
                FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER),
            )
            return
        }
        if (listing.rows.isEmpty()) {
            val msg = when (d.key) {
                CategoryKey.DOWNLOADS -> "Aucun fichier trouvé dans les dossiers Download ou Downloads."
                else -> "Aucun fichier de type « ${Ui.keyLabel(d.key)} » trouvé pour le moment."
            }
            contentHost.addView(Ui.emptyState(this, Ui.keyIcon(d.key), "Aucun élément", msg))
            return
        }
        val host = FrameLayout(this)
        contentHost.addView(host, FrameLayout.LayoutParams(MATCH, MATCH))
        buildEntryList(host, listing.rows, allowGrid = true)
    }

    private fun renderSearch(d: Dest.Search) {
        searchUiActive = true
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contentHost.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16f), dp(8f), dp(16f), dp(2f))
        }
        val scopeText = if (d.scopeDir == null) "Dans tout le stockage" else "Dans « ${scopeName(d.scopeDir)} »"
        val chip = Ui.text(this, scopeText, 12.5f, Ui.ACCENT, bold = true).apply {
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            background = Ui.rounded(this@MainActivity, Ui.ACCENT_SOFT, 12f, Ui.withAlpha(Ui.ACCENT, 0.35f), 1f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        chipRow.addView(chip, LinearLayout.LayoutParams(WRAP, WRAP))
        col.addView(chipRow, LinearLayout.LayoutParams(MATCH, WRAP))

        val countView = Ui.text(this, "", 12.5f, Ui.TEXT_SECONDARY).apply {
            setPadding(dp(18f), dp(4f), dp(18f), dp(6f))
        }
        searchCountView = countView
        col.addView(countView, LinearLayout.LayoutParams(MATCH, WRAP))

        val host = FrameLayout(this)
        col.addView(host, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val empty = Ui.emptyState(this, R.drawable.ic_search, "Rechercher un fichier", "")
        empty.visibility = View.GONE
        searchEmpty = empty
        searchEmptyTitle = empty.getChildAt(1) as? TextView
        searchEmptyMessage = empty.getChildAt(2) as? TextView
        host.addView(empty)

        val list = buildEntryList(host, emptyList(), allowGrid = true)
        searchList = list
        updateSearchResults()
    }

    private fun scheduleSearchUpdate() {
        searchRequestId++
        main.removeCallbacks(searchDebounce)
        main.postDelayed(searchDebounce, SEARCH_DEBOUNCE_MS)
    }

    private fun updateSearchResults() {
        main.removeCallbacks(searchDebounce)
        val d = dest as? Dest.Search ?: return
        if (!searchUiActive) return
        val q = d.query.trim()
        val reqId = ++searchRequestId
        searchPending = false
        if (q.isEmpty()) {
            applySearchResults(emptyList(), 0, searching = false)
            return
        }
        val index = IndexStore.peek()
        if (index == null) {
            searchPending = true
            applySearchResults(emptyList(), 0, searching = true)
            ensureIndex()
            return
        }
        applySearchResults(emptyList(), 0, searching = true)
        val showHidden = Prefs.showHidden(this)
        val scope = d.scopeDir
        val order = Prefs.sortResolved(this)
        val rootsSnapshot = roots
        IO.execute {
            val all = try {
                IndexQueries.search(index, q, scope, showHidden)
            } catch (_: Throwable) {
                emptyList()
            }
            val limited = if (all.size > MAX_SEARCH_RESULTS) ArrayList(all.subList(0, MAX_SEARCH_RESULTS)) else all
            val totalCount = all.size
            val rows = EntrySort.sorted(limited, order.mode, order.ascending) { it }
                .map { EntryRow.located(it, rootsSnapshot) }
            main.post {
                if (isDestroyed || isFinishing) return@post
                if (reqId != searchRequestId) return@post
                if (dest !is Dest.Search) return@post
                applySearchResults(rows, totalCount, searching = false)
            }
        }
    }

    private fun applySearchResults(rows: List<EntryRow>, total: Int, searching: Boolean) {
        val list = searchList
        val empty = searchEmpty
        val count = searchCountView
        val ad = adapter
        // Si une sélection était active (barre d'actions à la place de la barre de recherche),
        // il faut reconstruire les barres quand les nouveaux résultats la font sortir ou la
        // réduisent ; sinon on ne recrée pas le champ de recherche pendant la saisie.
        val wasSelecting = ad?.selectionMode == true
        if (searching) {
            count?.text = if (searchPending) "Analyse du stockage…" else "Recherche…"
            list?.visibility = View.GONE
            empty?.visibility = View.GONE
            ad?.submit(emptyList(), keepSelection = false)
            if (wasSelecting) updateBars()
            return
        }
        if (rows.isEmpty()) {
            list?.visibility = View.GONE
            empty?.visibility = View.VISIBLE
            val q = (dest as? Dest.Search)?.query?.trim().orEmpty()
            searchEmptyTitle?.text = if (q.isEmpty()) "Rechercher un fichier" else "Aucun résultat"
            searchEmptyMessage?.text = if (q.isEmpty()) {
                "Saisissez un nom ou une partie de nom. La recherche ignore les majuscules et les accents."
            } else {
                "Aucun élément ne correspond à « $q »."
            }
            count?.text = if (q.isEmpty()) "" else "Aucun résultat"
            ad?.submit(emptyList(), keepSelection = false)
            if (wasSelecting) updateBars()
            return
        }
        list?.visibility = View.VISIBLE
        empty?.visibility = View.GONE
        val suffix = if (total > rows.size) {
            " (${formatCount(rows.size)} premiers sur ${formatCount(total)})"
        } else {
            ""
        }
        count?.text = "${formatCount(rows.size)} résultat${if (rows.size > 1) "s" else ""}$suffix"
        ad?.submit(rows, keepSelection = true)
        if (wasSelecting) updateBars()
    }

    private fun renderRecents() {
        val recentSource = Prefs.recents(this)
        val view = presence.recents(recentSource)
        if (!view.ready && view.entries.isEmpty() && recentSource.isNotEmpty()) {
            contentHost.addView(
                Ui.loadingState(this, "Chargement des récents…"),
                FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER),
            )
            return
        }
        val entries = view.entries
        if (entries.isEmpty()) {
            contentHost.addView(
                Ui.emptyState(
                    this,
                    R.drawable.ic_refresh,
                    "Aucun fichier récent",
                    "Les fichiers que vous ouvrez depuis le Gestionnaire apparaissent ici.",
                ),
            )
            return
        }
        val host = FrameLayout(this)
        contentHost.addView(host, FrameLayout.LayoutParams(MATCH, MATCH))
        buildEntryList(host, entries.map { EntryRow.located(it, roots) }, allowGrid = false)
    }

    // =======================================================================
    // Écrans : Paramètres, Analyse, Doublons, Archive ZIP
    // =======================================================================

    private fun renderSettings() {
        val col = scrollPage()

        col.addView(Ui.sectionHeader(this, "Affichage"))
        col.addView(switchRow("Afficher les fichiers cachés", "Les éléments dont le nom commence par un point", Prefs.showHidden(this)) { checked ->
            Prefs.setShowHidden(applicationContext, checked)
            render()
        })
        col.addView(switchRow("Vue en grille", "Afficher les fichiers en grille plutôt qu'en liste", Prefs.gridView(this)) { checked ->
            Prefs.setGridView(applicationContext, checked)
            render()
        })
        val sort = Prefs.sortResolved(this)
        col.addView(
            infoRow(
                R.drawable.ic_sort,
                "Tri par défaut",
                "${sortLabel(sort.mode)} · ${if (sort.ascending) "croissant" else "décroissant"}",
                Ui.ACCENT,
            ) { showSortDialog { render() } },
        )

        col.addView(Ui.sectionHeader(this, "Données"))
        col.addView(infoRow(R.drawable.ic_trash, "Corbeille", "Éléments supprimés conservés 30 jours", Ui.RED) { navigate(Dest.Tab(TAB_TRASH)) })
        col.addView(infoRow(R.drawable.ic_pie, "Analyse du stockage", "Répartition par type et plus gros fichiers", Ui.CYAN) { navigate(Dest.Analysis) })
        col.addView(infoRow(R.drawable.ic_duplicates, "Fichiers en double", "Repérer les copies identiques", Ui.PURPLE) { navigate(Dest.Duplicates) })
        col.addView(infoRow(R.drawable.ic_refresh, "Effacer les récents", "Vider l'historique des fichiers ouverts", Ui.TEXT_SECONDARY) { confirmClearRecents() })

        col.addView(Ui.sectionHeader(this, "Autorisation"))
        col.addView(
            infoRow(
                R.drawable.ic_shield,
                "Accès au stockage",
                if (hasStoragePermission()) "Accordé (tous les fichiers)" else "Non accordé",
                if (hasStoragePermission()) Ui.GREEN else Ui.RED,
            ) { openStoragePermissionSettings() },
        )

        col.addView(Ui.sectionHeader(this, "À propos"))
        val about = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            background = Ui.rounded(this@MainActivity, Ui.SURFACE, 16f, Ui.STROKE_SOFT, 1f)
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP)
        }
        about.addView(Ui.text(this, "Gestionnaire de fichiers", 16f, Ui.TEXT_PRIMARY, bold = true))
        about.addView(Ui.text(this, "Version ${BuildConfig.VERSION_NAME}", 12.5f, Ui.TEXT_SECONDARY).apply { setPadding(0, dp(3f), 0, 0) })
        about.addView(
            Ui.text(
                this,
                "Application 100 % locale : aucun accès réseau, aucune donnée envoyée. " +
                    "Les archives ZIP peuvent être créées et extraites ; les autres formats (RAR, 7z…) ne sont pas extraits par l'application.",
                13f,
                Ui.TEXT_SECONDARY,
            ).apply {
                setPadding(0, dp(10f), 0, 0)
                setLineSpacing(Ui.dpF(this@MainActivity, 3f), 1f)
            },
        )
        col.addView(about)
    }

    private fun renderAnalysis() {
        val index = IndexStore.peek()
        if (index == null) {
            contentHost.addView(
                Ui.loadingState(this, "Analyse du stockage…"),
                FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER),
            )
            ensureIndex()
            return
        }
        val showHidden = Prefs.showHidden(this)
        val visible = IndexQueries.visible(index, showHidden)
        val files = visible.filter { !it.isDir }
        val dirs = visible.count { it.isDir }
        val totalSize = files.sumOf { it.size }
        val breakdown = IndexQueries.breakdown(index, showHidden).entries.filter { it.value > 0 }.sortedByDescending { it.value }
        val largest = IndexQueries.largestFiles(index, showHidden, 15)

        val col = scrollPage()

        // Vue d'ensemble
        col.addView(Ui.sectionHeader(this, "Vue d'ensemble"))
        val overview = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(16f), dp(16f), dp(16f))
            background = Ui.rounded(this@MainActivity, Ui.SURFACE, 16f, Ui.STROKE_SOFT, 1f)
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP)
        }
        overview.addView(Ui.text(this, Formatters.formatSize(totalSize), 30f, Ui.TEXT_PRIMARY, bold = true))
        overview.addView(
            Ui.text(this, "Taille des fichiers indexés", 12.5f, Ui.TEXT_SECONDARY).apply { setPadding(0, dp(4f), 0, 0) },
        )
        overview.addView(
            Ui.text(
                this,
                "${formatCount(files.size)} fichier${if (files.size > 1) "s" else ""} · ${formatCount(dirs)} dossier${if (dirs > 1) "s" else ""}",
                13f,
                Ui.TEXT_PRIMARY,
            ).apply { setPadding(0, dp(12f), 0, 0) },
        )
        if (!showHidden) {
            overview.addView(
                Ui.text(this, "Les fichiers cachés sont exclus de l'analyse.", 12f, Ui.TEXT_TERTIARY).apply {
                    setPadding(0, dp(4f), 0, 0)
                },
            )
        }
        for (root in roots) {
            val vol = StorageScanner.volume(root.path) ?: continue
            if (vol.total <= 0L) continue
            val fraction = (vol.used.toDouble() / vol.total.toDouble()).toFloat().coerceIn(0f, 1f)
            overview.addView(
                Ui.text(
                    this,
                    "${root.label} : ${Formatters.formatSize(vol.used)} utilisés sur ${Formatters.formatSize(vol.total)} (${percent(vol.used, vol.total)} %)",
                    12.5f,
                    Ui.TEXT_SECONDARY,
                ).apply { setPadding(0, dp(14f), 0, 0) },
            )
            overview.addView(
                Ui.gauge(this, fraction, if (root.removable) Ui.CYAN else Ui.ACCENT, 8f),
                LinearLayout.LayoutParams(MATCH, dp(8f)).apply { topMargin = dp(8f) },
            )
        }
        col.addView(overview)

        // Répartition par type
        col.addView(Ui.sectionHeader(this, "Répartition par type"))
        val breakdownBox = cardBox()
        if (breakdown.isEmpty()) {
            breakdownBox.addView(Ui.text(this, "Aucun fichier à analyser.", 13.5f, Ui.TEXT_SECONDARY))
        } else {
            val max = breakdown.first().value.coerceAtLeast(1L)
            for ((category, size) in breakdown) {
                val color = Ui.categoryColor(category)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(9f), 0, dp(9f))
                }
                row.addView(Ui.tile(this, Ui.categoryIcon(category), color, 32f, 17f, 10f))
                val colT = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                head.addView(
                    Ui.text(this, Ui.categoryLabel(category), 14f, Ui.TEXT_PRIMARY),
                    LinearLayout.LayoutParams(0, WRAP, 1f),
                )
                head.addView(
                    Ui.text(this, "${Formatters.formatSize(size)} · ${percent(size, totalSize)} %", 12.5f, Ui.TEXT_SECONDARY),
                )
                colT.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))
                colT.addView(
                    Ui.gauge(this, size.toFloat() / max.toFloat(), color, 6f),
                    LinearLayout.LayoutParams(MATCH, dp(6f)).apply { topMargin = dp(7f) },
                )
                row.addView(colT, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(10f) })
                breakdownBox.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            }
        }
        col.addView(breakdownBox)

        // Plus gros fichiers
        col.addView(Ui.sectionHeader(this, "Plus gros fichiers"))
        if (largest.isEmpty()) {
            col.addView(noteCard("Aucun fichier à afficher."))
        } else {
            val box = cardBox()
            for ((i, entry) in largest.withIndex()) {
                if (i > 0) box.addView(divider())
                box.addView(largestRow(i + 1, entry))
            }
            col.addView(box)
        }

        // Doublons
        col.addView(Ui.sectionHeader(this, "Doublons"))
        col.addView(
            infoRow(
                R.drawable.ic_duplicates,
                "Rechercher les doublons",
                "Identifier les fichiers identiques pour libérer de l'espace",
                Ui.PURPLE,
            ) { navigate(Dest.Duplicates) },
        )
    }

    private fun largestRow(rank: Int, entry: FileEntry): LinearLayout =
        Widgets.largestRow(this, rank, entry, locationOf(entry.path)) { openEntry(entry) }

    private fun renderDuplicates() {
        val groups = dupGroups
        if (groups == null) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(32f), dp(40f), dp(32f), dp(40f))
            }
            val bar = ProgressBar(this).apply {
                isIndeterminate = true
                indeterminateTintList = ColorStateList.valueOf(Ui.ACCENT)
            }
            col.addView(bar, LinearLayout.LayoutParams(dp(32f), dp(32f)))
            val label = Ui.text(this, dupProgressText.ifEmpty { "Recherche des doublons…" }, 13.5f, Ui.TEXT_SECONDARY).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(12f), 0, 0)
            }
            dupProgressView = label
            col.addView(label, LinearLayout.LayoutParams(WRAP, WRAP))
            contentHost.addView(col, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
            if (!dupRunning) {
                val index = IndexStore.peek()
                if (index == null) ensureIndex() else startDuplicateScan(index)
            }
            return
        }
        if (groups.isEmpty()) {
            contentHost.addView(
                Ui.emptyState(
                    this,
                    R.drawable.ic_duplicates,
                    "Aucun doublon",
                    "Aucun fichier identique n'a été trouvé dans le stockage.",
                ),
            )
            return
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contentHost.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        col.addView(
            Ui.text(
                this,
                "Les fichiers cochés seront déplacés dans la corbeille. Décochez les copies à conserver : au moins une copie reste toujours en place par groupe.",
                12.5f,
                Ui.TEXT_SECONDARY,
            ).apply {
                setPadding(dp(18f), dp(10f), dp(18f), dp(8f))
                setLineSpacing(Ui.dpF(this@MainActivity, 2f), 1f)
            },
            LinearLayout.LayoutParams(MATCH, WRAP),
        )
        val host = FrameLayout(this)
        col.addView(host, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val list = ListView(this).apply {
            divider = null
            dividerHeight = 0
            isVerticalScrollBarEnabled = false
            setPadding(dp(8f), 0, dp(8f), dp(8f))
            clipToPadding = false
        }
        val dAd = DupAdapter(this)
        dupRows = buildDupRows(groups)
        dAd.submit(dupRows)
        dupAdapter = dAd
        list.adapter = dAd
        list.setOnItemClickListener { _, _, position, _ ->
            val row = dupRows.getOrNull(position) as? DupRow.Item ?: return@setOnItemClickListener
            val currentGroups = dupGroups ?: return@setOnItemClickListener
            val p = row.entry.path
            if (p in dupChecked) {
                dupChecked.remove(p)
            } else if (DuplicateSelection.canCheck(currentGroups, dupChecked, p)) {
                dupChecked.add(p)
            } else {
                Ui.toast(this, "Au moins une copie doit être conservée par groupe")
                return@setOnItemClickListener
            }
            dupRows = buildDupRows(currentGroups)
            dupAdapter?.submit(dupRows)
            updateBars()
        }
        host.addView(attachPullRefresh(list), FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun startDuplicateScan(index: ScanIndex) {
        if (dupRunning) return
        dupRunning = true
        dupProgressText = "Comparaison des fichiers…"
        val token = ++dupToken
        val files = index.files
        IO.execute {
            val groups = try {
                DuplicatesFinder.find(files) { p ->
                    main.post {
                        if (isDestroyed || isFinishing) return@post
                        if (token == dupToken && dupRunning) {
                            dupProgressText = "Comparaison des fichiers… $p %"
                            dupProgressView?.text = dupProgressText
                        }
                    }
                }
            } catch (_: Throwable) {
                emptyList()
            }
            main.post {
                if (isDestroyed || isFinishing) return@post
                if (token != dupToken) return@post
                dupRunning = false
                if (dest != Dest.Duplicates) return@post
                dupGroups = groups
                dupChecked.clear()
                dupChecked.addAll(DuplicateSelection.defaultChecked(groups))
                render()
            }
        }
    }

    private fun buildDupRows(groups: List<DuplicateGroup>): List<DupRow> {
        val rows = ArrayList<DupRow>()
        for (g in groups) {
            val ext = g.files.first().extension.uppercase(Locale.ROOT)
            val typeLabel = if (ext.isEmpty()) "Fichier" else ".$ext"
            rows.add(
                DupRow.Header(
                    "${g.files.size} copies · ${Formatters.formatSize(g.size)} chacune",
                    "$typeLabel · ${Formatters.formatSize(g.size * g.files.size)} au total",
                ),
            )
            for (f in g.files) rows.add(DupRow.Item(f, locationOf(f.path), f.path in dupChecked))
        }
        return rows
    }

    private fun renderZipViewer(d: Dest.ZipViewer) {
        if (zipLoadedPath == d.zipPath) {
            renderZipLoaded(d)
            return
        }
        if (zipErrorPath == d.zipPath) {
            contentHost.addView(
                Ui.emptyState(this, R.drawable.ic_archive, "Archive illisible", zipError ?: "Impossible de lire cette archive ZIP."),
            )
            return
        }
        contentHost.addView(
            Ui.loadingState(this, "Lecture de l'archive…"),
            FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER),
        )
        if (zipLoadingPath == d.zipPath) return
        zipLoadingPath = d.zipPath
        val path = d.zipPath
        IO.execute {
            val result = runCatching {
                val file = File(path)
                if (!file.exists() || !file.isFile) throw IOException("Fichier introuvable")
                val entries = ZipUtils.listEntries(file)
                val parent = file.parentFile ?: throw IOException("Dossier parent introuvable")
                val folderName = Names.uniqueName(Names.archiveFolderName(file.name), true) { File(parent, it).exists() }
                entries to File(parent, folderName)
            }
            main.post {
                if (isDestroyed || isFinishing) return@post
                if (zipLoadingPath != path) return@post
                zipLoadingPath = null
                val d = dest
                if (d !is Dest.ZipViewer || d.zipPath != path) return@post
                result.onSuccess { pair ->
                    val entries = pair.first
                    val folder = pair.second
                    zipEntries = entries
                    zipChecked.clear()
                    for (e in entries) zipChecked.add(e.name)
                    zipDest = folder
                    zipLoadedPath = path
                    zipError = null
                    zipErrorPath = null
                    zipRows = buildZipRows()
                    render()
                }.onFailure { t ->
                    zipLoadedPath = null
                    zipErrorPath = path
                    zipError = t.message ?: "Impossible de lire cette archive ZIP."
                    render()
                }
            }
        }
    }

    private fun renderZipLoaded(d: Dest.ZipViewer) {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contentHost.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        val file = File(d.zipPath)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(8f), dp(16f), dp(4f))
        }
        header.addView(Ui.tile(this, R.drawable.ic_archive, Ui.ICE, 42f, 22f, 12f))
        val headCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headCol.addView(
            Ui.text(this, file.name, 15.5f, Ui.TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
            },
        )
        val totalSize = zipEntries.sumOf { if (it.isDir) 0L else it.size }
        headCol.addView(
            Ui.text(
                this,
                "${Formatters.formatSize(totalSize)} · ${formatCount(zipEntries.size)} entrée${if (zipEntries.size > 1) "s" else ""}",
                12.5f,
                Ui.TEXT_SECONDARY,
            ).apply { setPadding(0, dp(3f), 0, 0) },
        )
        header.addView(headCol, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(12f) })
        col.addView(header, LinearLayout.LayoutParams(MATCH, WRAP))

        val destDir = zipDest
        if (destDir != null) {
            col.addView(
                Ui.text(this, "Sera extrait dans le dossier « ${destDir.name} »", 12.5f, Ui.TEXT_SECONDARY).apply {
                    setPadding(dp(18f), dp(2f), dp(18f), dp(4f))
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(MATCH, WRAP),
            )
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
        }
        val allSelected = zipEntries.isNotEmpty() && zipEntries.all { it.name in zipChecked }
        btnRow.addView(
            textAction("Tout sélectionner", if (allSelected) Ui.TEXT_TERTIARY else Ui.ACCENT) {
                zipChecked.clear()
                for (e in zipEntries) zipChecked.add(e.name)
                refreshZip()
            },
        )
        btnRow.addView(
            textAction("Tout désélectionner", if (zipChecked.isEmpty()) Ui.TEXT_TERTIARY else Ui.TEXT_SECONDARY) {
                zipChecked.clear()
                refreshZip()
            },
        )
        col.addView(btnRow, LinearLayout.LayoutParams(MATCH, WRAP))

        val host = FrameLayout(this)
        col.addView(host, LinearLayout.LayoutParams(MATCH, 0, 1f))
        if (zipEntries.isEmpty()) {
            host.addView(Ui.emptyState(this, R.drawable.ic_archive, "Archive vide", "Cette archive ne contient aucune entrée."))
            return
        }
        val list = ListView(this).apply {
            divider = null
            dividerHeight = 0
            isVerticalScrollBarEnabled = false
            setPadding(dp(8f), 0, dp(8f), dp(8f))
            clipToPadding = false
        }
        val zAd = ZipAdapter(this)
        zipRows = buildZipRows()
        zAd.submit(zipRows)
        zipAdapter = zAd
        list.adapter = zAd
        list.setOnItemClickListener { _, _, position, _ ->
            val row = zipRows.getOrNull(position) ?: return@setOnItemClickListener
            val info = row.info
            if (info.isDir) {
                val prefix = info.name.trimEnd('/') + "/"
                val affected = zipEntries.filter { it.name == info.name || it.name.startsWith(prefix) }
                val anyUnchecked = affected.any { it.name !in zipChecked }
                for (e in affected) {
                    if (anyUnchecked) zipChecked.add(e.name) else zipChecked.remove(e.name)
                }
            } else {
                if (!zipChecked.add(info.name)) zipChecked.remove(info.name)
            }
            refreshZip()
        }
        host.addView(attachPullRefresh(list), FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun buildZipRows(): List<ZipRow> = zipEntries.map { info ->
        val trimmed = info.name.trimEnd('/')
        val segments = trimmed.split('/').filter { it.isNotEmpty() }
        val display = segments.lastOrNull() ?: info.name
        val depth = (segments.size - 1).coerceAtLeast(0)
        ZipRow(info, display, depth, info.name in zipChecked)
    }

    private fun refreshZip() {
        zipRows = buildZipRows()
        zipAdapter?.submit(zipRows)
        updateBars()
    }

    private fun startExtraction() {
        val d = dest as? Dest.ZipViewer ?: return
        val destDir = zipDest ?: return
        val archive = File(d.zipPath)
        val selected = zipChecked.toSet()
        if (selected.isEmpty()) {
            Ui.toast(this, "Sélectionnez au moins une entrée")
            return
        }
        val destPath = destDir.absolutePath
        runFileOp(
            title = "Extraction…",
            initialMessage = "Extraction de l'archive…",
            onError = { e ->
                IndexStore.invalidate()
                showError(e)
            },
            work = { setMessage ->
                ZipUtils.extract(archive, destDir, selected) { name ->
                    setMessage("Extraction de ${name.trimEnd('/').substringAfterLast('/')}")
                }
            },
        ) { count ->
            IndexStore.invalidate()
            // Le dossier vient d'être créé : la prochaine extraction doit utiliser un
            // nouveau dossier unique au lieu d'écraser silencieusement ces fichiers.
            if (dest is Dest.ZipViewer) {
                destDir.parentFile?.let { parent ->
                    val nextName = Names.uniqueName(Names.archiveFolderName(archive.name), true) {
                        File(parent, it).exists()
                    }
                    zipDest = File(parent, nextName)
                    // Réaffiche l'écran pour actualiser le dossier de destination annoncé.
                    render()
                }
            }
            val noun = if (count == 1) "1 fichier extrait" else "$count fichiers extraits"
            Ui.dialog(
                this,
                title = "Extraction terminée",
                message = "$noun dans « ${destDir.name} ».",
                positive = "Ouvrir le dossier",
                negative = "Fermer",
            ) {
                navigate(Dest.Browser(destPath))
            }.show()
        }
    }

    // =======================================================================
    // Liste de fichiers (adaptateur commun)
    // =======================================================================

    private fun buildEntryList(target: FrameLayout, rows: List<EntryRow>, allowGrid: Boolean): AbsListView {
        val grid = allowGrid && Prefs.gridView(this)
        val ad = EntryAdapter(this)
        ad.grid = grid
        ad.favorites = favorites
        ad.submit(rows)
        adapter = ad
        val view: AbsListView = if (grid) {
            GridView(this).apply {
                numColumns = 3
                verticalSpacing = dp(4f)
                horizontalSpacing = dp(4f)
                stretchMode = GridView.STRETCH_COLUMN_WIDTH
                setPadding(dp(8f), dp(4f), dp(8f), dp(12f))
                clipToPadding = false
                isVerticalScrollBarEnabled = false
            }
        } else {
            ListView(this).apply {
                divider = null
                dividerHeight = 0
                setPadding(dp(8f), dp(2f), dp(8f), dp(10f))
                clipToPadding = false
                isVerticalScrollBarEnabled = false
            }
        }
        view.adapter = ad
        view.setOnItemClickListener { _, _, position, _ ->
            val row = ad.rows.getOrNull(position) ?: return@setOnItemClickListener
            handleEntryClick(row.entry)
        }
        view.setOnItemLongClickListener { _, _, position, _ ->
            val row = ad.rows.getOrNull(position) ?: return@setOnItemLongClickListener false
            handleEntryLongClick(row.entry)
            true
        }
        target.addView(attachPullRefresh(view), 0, FrameLayout.LayoutParams(MATCH, MATCH))
        return view
    }

    // =======================================================================
    // Sélection et actions sur les éléments
    // =======================================================================

    private fun supportsSelection(): Boolean = when (val d = dest) {
        is Dest.Browser, is Dest.Category, is Dest.Search -> true
        is Dest.Tab -> d.index == TAB_FAVORITES
        else -> false
    }

    private fun selectedEntries(): List<FileEntry> {
        val ad = adapter ?: return emptyList()
        return ad.rows.map { it.entry }.filter { it.path in ad.selected }
    }

    private fun handleEntryClick(entry: FileEntry) {
        val ad = adapter
        if (ad != null && ad.selectionMode) {
            if (!ad.selected.add(entry.path)) ad.selected.remove(entry.path)
            if (ad.selected.isEmpty()) ad.selectionMode = false
            ad.notifyDataSetChanged()
            updateBars()
            return
        }
        openEntry(entry)
    }

    private fun handleEntryLongClick(entry: FileEntry) {
        if (!supportsSelection()) return
        val ad = adapter ?: return
        if (!ad.selectionMode) {
            ad.selectionMode = true
            ad.selected.clear()
            ad.selected.add(entry.path)
        } else {
            if (!ad.selected.add(entry.path)) ad.selected.remove(entry.path)
        }
        if (ad.selected.isEmpty()) ad.selectionMode = false
        ad.notifyDataSetChanged()
        updateBars()
    }

    private fun clearSelectionState() {
        val ad = adapter ?: return
        ad.selectionMode = false
        ad.selected.clear()
    }

    private fun exitSelection() {
        val ad = adapter ?: return
        ad.selectionMode = false
        ad.selected.clear()
        ad.notifyDataSetChanged()
        updateBars()
    }

    private fun selectAll() {
        val ad = adapter ?: return
        if (ad.rows.isEmpty()) return
        ad.selectionMode = true
        ad.selected.clear()
        for (row in ad.rows) ad.selected.add(row.path)
        ad.notifyDataSetChanged()
        updateBars()
    }

    private fun showSelectionMore() {
        val items = selectedEntries()
        if (items.isEmpty()) return
        val actions = ArrayList<Ui.Action>()
        if (items.size == 1) {
            actions.add(Ui.Action("Renommer", R.drawable.ic_edit) { renameDialog(items[0]) })
            actions.add(Ui.Action("Détails", R.drawable.ic_info) { showDetails(items[0]) })
        }
        val allFav = items.all { it.path in favorites }
        actions.add(
            Ui.Action(
                if (allFav) "Retirer des favoris" else "Ajouter aux favoris",
                if (allFav) R.drawable.ic_star else R.drawable.ic_star_outline,
            ) { toggleFavorites(items, !allFav) },
        )
        actions.add(Ui.Action("Compresser en ZIP", R.drawable.ic_archive) { compressDialog(items) })
        if (items.size == 1 && !items[0].isDir && FileTypes.isExtractable(items[0].name)) {
            actions.add(Ui.Action("Extraire…", R.drawable.ic_extract) { navigate(Dest.ZipViewer(items[0].path)) })
        }
        if (items.size == 1 && !items[0].isDir) {
            actions.add(Ui.Action("Ouvrir avec", R.drawable.ic_file) { openWith(items[0]) })
        }
        Ui.actionsDialog(
            this,
            title = if (items.size == 1) items[0].name else "${formatCount(items.size)} éléments",
            actions = actions,
        )
    }

    private fun startClipboard(move: Boolean) {
        val items = selectedEntries()
        if (items.isEmpty()) return
        clipboard = ClipboardState(items.map { it.path }, move)
        exitSelection()
        Ui.toast(this, if (move) "Éléments prêts à être déplacés" else "Éléments copiés")
    }

    private fun pasteClipboard(destDir: File) {
        val clip = clipboard ?: return
        if (!destDir.exists() || !destDir.isDirectory) {
            Ui.toast(this, "Dossier de destination introuvable")
            return
        }
        val sources = clip.paths.map { File(it) }.filter { it.exists() }
        if (sources.isEmpty()) {
            clipboard = null
            Ui.toast(this, "Les éléments du presse-papiers n'existent plus")
            updateBars()
            return
        }
        val move = clip.move
        val ctx = applicationContext
        // Éléments déjà copiés/déplacés, renseignés sur le thread d'arrière-plan au fil du lot.
        val completed = ArrayList<FileOps.MoveResult>()
        fun applyMovedResults() {
            if (!move || completed.isEmpty()) return
            for (result in completed) {
                Prefs.replacePath(ctx, result.source.path, result.destination.path)
                remapNavigation(result.source.path, result.destination.path)
            }
            favorites = Prefs.favorites(this).toSet()
        }
        fun dropMovedFromClipboard() {
            if (!move) return
            val movedPaths = completed.map { it.source.path }.toSet()
            val remaining = clipboard?.paths?.filter { it !in movedPaths }
            clipboard = if (remaining.isNullOrEmpty()) null else clipboard?.copy(paths = remaining)
        }
        fun toastPartialFailure() {
            if (completed.isEmpty()) return
            val message = if (move) {
                if (completed.size == 1) "1 élément déplacé avant l'échec" else "${completed.size} éléments déplacés avant l'échec"
            } else {
                if (completed.size == 1) "1 élément copié avant l'échec" else "${completed.size} éléments copiés avant l'échec"
            }
            Ui.toast(this, message)
        }
        runFileOp(
            title = if (move) "Déplacement…" else "Copie…",
            initialMessage = "Destination : ${dirTitle(destDir.absolutePath)}…",
            onError = { e ->
                // Un échec en cours de lot ne doit pas masquer les éléments déjà traités :
                // on remappe favoris/récents/navigation et on retire du presse-papiers les déplacés.
                applyMovedResults()
                dropMovedFromClipboard()
                toastPartialFailure()
                showError(e)
                refreshAfterChange()
            },
            work = { setMessage ->
                if (move) {
                    FileOps.moveToDir(
                        sources,
                        destDir,
                        onItemDone = { completed.add(it) },
                        onProgress = { name -> setMessage("Déplacement de $name") },
                    )
                } else {
                    FileOps.copyToDir(
                        sources,
                        destDir,
                        onItemDone = { completed.add(it) },
                        onProgress = { name -> setMessage("Copie de $name") },
                    ).map { FileOps.MoveResult(it, it) }
                }
            },
        ) { created ->
            if (move) {
                applyMovedResults()
                clipboard = null
            }
            Ui.toast(
                this,
                if (move) {
                    if (created.size == 1) "1 élément déplacé" else "${created.size} éléments déplacés"
                } else {
                    if (created.size == 1) "1 élément copié" else "${created.size} éléments copiés"
                },
            )
            refreshAfterChange()
        }
    }

    private fun shareSelection() {
        shareFiles(selectedEntries())
    }

    private fun shareFiles(entries: List<FileEntry>) {
        val files = entries.filter { !it.isDir }.map { File(it.path) }.filter { it.exists() }
        if (files.isEmpty()) {
            Ui.toast(this, "Seuls les fichiers peuvent être partagés")
            return
        }
        val uris = ArrayList<Uri>()
        val mimes = ArrayList<String>()
        for (f in files) {
            uris.add(FileShareProvider.uriFor(this, f))
            mimes.add(FileTypes.mimeFor(f.name))
        }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mimes[0]
                putExtra(Intent.EXTRA_STREAM, uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = if (mimes.distinct().size == 1) mimes[0] else "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
        }
        intent.clipData = ClipData.newUri(contentResolver, "partage", uris[0]).apply {
            for (i in 1 until uris.size) addItem(ClipData.Item(uris[i]))
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(intent, "Partager avec"))
        } catch (_: Exception) {
            Ui.toast(this, "Aucune application disponible pour le partage")
        }
    }

    private fun askDelete(entries: List<FileEntry>) {
        if (entries.isEmpty()) return
        val title = if (entries.size == 1) "Supprimer « ${entries[0].name} » ?" else "Supprimer ${entries.size} éléments ?"
        Ui.dialog(
            this,
            title = title,
            message = "Les éléments sélectionnés seront déplacés dans la corbeille et conservés 30 jours.",
            positive = "Déplacer vers la corbeille",
            danger = true,
        ) {
            runTrashFiles(entries.map { File(it.path) }) {
                refreshAfterChange()
            }
        }.show()
    }

    private fun runTrashFiles(files: List<File>, onDone: (() -> Unit)? = null) {
        if (files.isEmpty()) return
        val ctx = applicationContext
        val paths = files.map { it.absolutePath }
        runFileOp(
            title = "Suppression…",
            initialMessage = "Déplacement vers la corbeille…",
            onError = { e ->
                showError(e)
                onDone?.invoke()
            },
            work = { setMessage ->
                TrashStore.moveToTrash(ctx, files, onProgress = { name -> setMessage("Suppression de $name") })
            },
        ) { moved ->
            if (moved > 0) {
                dropFromFavorites(paths)
                Ui.toast(
                    this,
                    if (moved == 1) "1 élément déplacé dans la corbeille" else "$moved éléments déplacés dans la corbeille",
                )
            }
            onDone?.invoke()
        }
    }

    private fun dropFromFavorites(paths: List<String>) {
        val favs = Prefs.favorites(this)
        if (favs.isEmpty()) return
        val removed = favs.filter { fav -> paths.any { p -> fav == p || fav.startsWith(p.trimEnd('/') + "/") } }
        if (removed.isNotEmpty()) {
            Prefs.removeFavorites(this, removed)
            favorites = Prefs.favorites(this).toSet()
        }
    }

    private fun renameDialog(entry: FileEntry) {
        val src = File(entry.path)
        Ui.inputDialog(
            ctx = this,
            title = "Renommer",
            hint = "Nom",
            initial = entry.name,
            positive = "Renommer",
            validate = { value ->
                when {
                    !Names.isValidName(value) -> "Nom invalide (caractères / et \\\\) interdits"
                    value != entry.name && src.parentFile?.let { File(it, value).exists() } == true -> "Un élément porte déjà ce nom"
                    else -> null
                }
            },
        ) { value ->
            if (value == entry.name) return@inputDialog
            val parent = src.parentFile
            if (parent == null) {
                Ui.toast(this, "Emplacement introuvable")
                return@inputDialog
            }
            val dst = File(parent, value)
            val ctx = applicationContext
            runFileOp(
                title = "Renommage…",
                initialMessage = "Renommage de ${entry.name}…",
                work = { _ ->
                    if (!src.exists()) throw IOException("Élément introuvable")
                    if (dst.exists()) throw IOException("Un élément porte déjà ce nom")
                    if (!src.renameTo(dst)) FileOps.move(src, dst)
                    dst
                },
            ) { renamed ->
                Prefs.replacePath(ctx, src.path, renamed.path)
                favorites = Prefs.favorites(this).toSet()
                remapNavigation(src.path, renamed.path)
                refreshAfterChange()
            }
        }
    }

    private fun newFolderDialog() {
        val dirPath = (dest as? Dest.Browser)?.dir ?: return
        Ui.inputDialog(
            ctx = this,
            title = "Nouveau dossier",
            hint = "Nom du dossier",
            initial = "",
            positive = "Créer",
            validate = { value ->
                when {
                    !Names.isValidName(value) -> "Nom invalide (caractères / et \\\\) interdits"
                    File(dirPath, value).exists() -> "Ce nom est déjà utilisé"
                    else -> null
                }
            },
        ) { value ->
            runFileOp(
                title = "Création…",
                initialMessage = "Création du dossier…",
                work = { _ ->
                    val folder = File(dirPath, value)
                    if (!folder.mkdirs()) throw IOException("Impossible de créer le dossier")
                    folder
                },
            ) { _ ->
                refreshAfterChange()
            }
        }
    }

    private fun compressDialog(items: List<FileEntry>) {
        if (items.isEmpty()) return
        val destDir: File = when (val d = dest) {
            is Dest.Browser -> File(d.dir)
            else -> File(items.first().path).parentFile
        } ?: run {
            Ui.toast(this, "Dossier de destination introuvable")
            return
        }
        if (!destDir.exists() || !destDir.isDirectory) {
            Ui.toast(this, "Dossier de destination introuvable")
            return
        }
        val base = Names.archiveBaseName(items.first().name, items.size)
        val suggested = Names.uniqueName("$base.zip", false) { File(destDir, it).exists() }
        Ui.inputDialog(
            ctx = this,
            title = "Compresser en ZIP",
            hint = "Nom de l'archive",
            initial = suggested,
            positive = "Créer",
            validate = { value ->
                val finalName = if (value.endsWith(".zip", ignoreCase = true)) value else "$value.zip"
                when {
                    !Names.isValidName(finalName) -> "Nom invalide (caractères / et \\\\) interdits"
                    File(destDir, finalName).exists() -> "Un fichier porte déjà ce nom"
                    else -> null
                }
            },
        ) { value ->
            val name = if (value.endsWith(".zip", ignoreCase = true)) value else "$value.zip"
            val sources = items.map { File(it.path) }.filter { it.exists() }
            if (sources.isEmpty()) {
                Ui.toast(this, "Aucun élément à compresser")
                return@inputDialog
            }
            startCompress(sources, File(destDir, name))
        }
    }

    private fun startCompress(items: List<File>, zipFile: File) {
        runFileOp(
            title = "Compression…",
            initialMessage = "Création de l'archive…",
            onError = { e ->
                runCatching { zipFile.delete() }
                showError(e)
            },
            work = { setMessage ->
                ZipUtils.createZip(items, zipFile) { name ->
                    setMessage("Compression de ${name.trimEnd('/').substringAfterLast('/')}")
                }
                zipFile
            },
        ) { file ->
            Ui.toast(this, "Archive créée : ${file.name}")
            refreshAfterChange()
        }
    }

    private fun toggleFavorites(items: List<FileEntry>, add: Boolean) {
        val paths = items.map { it.path }
        favorites = if (add) Prefs.addFavorites(this, paths).toSet() else Prefs.removeFavorites(this, paths).toSet()
        Ui.toast(
            this,
            when {
                add && items.size == 1 -> "Ajouté aux favoris"
                add -> "${items.size} éléments ajoutés aux favoris"
                items.size == 1 -> "Retiré des favoris"
                else -> "${items.size} éléments retirés des favoris"
            },
        )
        if (dest is Dest.Tab && (dest as Dest.Tab).index == TAB_FAVORITES) {
            clearSelectionState()
            render()
        } else {
            val ad = adapter
            if (ad != null) {
                ad.favorites = favorites
                ad.notifyDataSetChanged()
            }
        }
    }

    private fun showDetails(entry: FileEntry) {
        val file = File(entry.path)
        if (!file.exists()) {
            Ui.toast(this, "Élément introuvable")
            return
        }
        if (file.isDirectory) {
            val handle = Ui.progressDialog(this, "Détails", "Calcul de la taille du dossier…")
            progressHandles.add(handle)
            IO.execute {
                val stats = try {
                    FileOps.folderStats(file)
                } catch (_: Exception) {
                    0L to 0
                }
                main.post {
                    progressHandles.remove(handle)
                    handle.dismissNow()
                    if (isDestroyed || isFinishing) return@post
                    showDetailsDialog(entry, stats.first, stats.second, folder = true)
                }
            }
        } else {
            showDetailsDialog(entry, file.length(), 1, folder = false)
        }
    }

    private fun showDetailsDialog(entry: FileEntry, size: Long, count: Int, folder: Boolean) {
        Dialogs.details(
            ctx = this,
            entry = entry,
            size = size,
            count = count,
            folder = folder,
            typeLabel = Ui.typeLabel(entry),
            location = locationOf(entry.path),
        )
    }

    private fun showSortDialog(onChanged: () -> Unit) {
        val sort = Prefs.sortResolved(this)
        Dialogs.sort(this, sort.mode, sort.ascending) { mode, asc ->
            Prefs.setSort(this, mode, asc)
            onChanged()
        }
    }

    private fun showViewMenu(includeFolder: Boolean) {
        val grid = Prefs.gridView(this)
        val hidden = Prefs.showHidden(this)
        val actions = ArrayList<Ui.Action>()
        if (includeFolder && dest is Dest.Browser) {
            actions.add(Ui.Action("Nouveau dossier", R.drawable.ic_create_folder) { newFolderDialog() })
        }
        actions.add(
            Ui.Action(
                if (grid) "Vue en liste" else "Vue en grille",
                if (grid) R.drawable.ic_list else R.drawable.ic_grid,
            ) {
                Prefs.setGridView(applicationContext, !grid)
                render()
            },
        )
        actions.add(Ui.Action("Trier…", R.drawable.ic_sort) { showSortDialog { render() } })
        actions.add(
            Ui.Action(
                if (hidden) "Masquer les fichiers cachés" else "Afficher les fichiers cachés",
                R.drawable.ic_folder_open,
            ) {
                Prefs.setShowHidden(applicationContext, !hidden)
                render()
            },
        )
        actions.add(Ui.Action("Tout sélectionner", R.drawable.ic_check_circle) { selectAll() })
        if (includeFolder && clipboard != null) {
            actions.add(
                Ui.Action("Coller dans ce dossier", R.drawable.ic_copy) {
                    (dest as? Dest.Browser)?.let { pasteClipboard(File(it.dir)) }
                },
            )
        }
        Ui.actionsDialog(this, title = "Options d'affichage", actions = actions)
    }

    // =======================================================================
    // Corbeille : actions
    // =======================================================================

    private fun showTrashActions(entry: TrashEntry) {
        Ui.actionsDialog(
            this,
            title = entry.name,
            message = "Supprimé le ${Formatters.formatDateTime(entry.deletedAt)}",
            actions = listOf(
                Ui.Action("Restaurer", R.drawable.ic_refresh) { restoreTrashEntry(entry) },
                Ui.Action("Supprimer définitivement", R.drawable.ic_trash, danger = true) { confirmDeleteTrashEntry(entry) },
            ),
        )
    }

    private fun restoreTrashEntry(entry: TrashEntry) {
        val ctx = applicationContext
        runFileOp(
            title = "Restauration…",
            initialMessage = "Restauration de ${entry.name}…",
            onError = { e ->
                showError(e)
                trashItems = null
                render()
            },
            work = { _ -> TrashStore.restore(ctx, entry) },
        ) { restored ->
            IndexStore.invalidate()
            if (restored == null) {
                Ui.toast(this, "Élément introuvable dans la corbeille")
            } else {
                Ui.toast(this, "Restauré : ${restored.name}")
            }
            trashItems = null
            if (dest == Dest.Tab(TAB_TRASH)) render() else updateBars()
        }
    }

    private fun confirmDeleteTrashEntry(entry: TrashEntry) {
        Ui.dialog(
            this,
            title = "Supprimer définitivement ?",
            message = "« ${entry.name} » sera effacé définitivement. Cette action est irréversible.",
            positive = "Supprimer",
            danger = true,
        ) {
            val ctx = applicationContext
            runFileOp(
                title = "Suppression…",
                initialMessage = "Suppression définitive…",
                onError = { e ->
                    showError(e)
                    trashItems = null
                    render()
                },
                work = { _ -> TrashStore.deletePermanently(ctx, entry) },
            ) {
                trashItems = null
                render()
            }
        }.show()
    }

    private fun confirmEmptyTrash() {
        Ui.dialog(
            this,
            title = "Vider la corbeille ?",
            message = "Tous les éléments de la corbeille seront supprimés définitivement. Cette action est irréversible.",
            positive = "Vider",
            danger = true,
        ) {
            val ctx = applicationContext
            runFileOp(
                title = "Corbeille…",
                initialMessage = "Suppression définitive…",
                onError = { e ->
                    showError(e)
                    trashItems = null
                    render()
                },
                work = { _ -> TrashStore.empty(ctx) },
            ) {
                Ui.toast(this, "Corbeille vidée")
                trashItems = null
                render()
            }
        }.show()
    }

    private fun confirmClearRecents() {
        Ui.dialog(
            this,
            title = "Effacer les récents ?",
            message = "L'historique des fichiers récemment ouverts sera effacé. Les fichiers eux-mêmes ne sont pas supprimés.",
            positive = "Effacer",
            danger = true,
        ) {
            Prefs.clearRecents(applicationContext)
            if (dest == Dest.Tab(TAB_HOME) || dest == Dest.Recents) render()
        }.show()
    }

    private fun confirmDeleteDuplicates(files: List<FileEntry>) {
        if (files.isEmpty()) return
        val groups = dupGroups.orEmpty()
        if (DuplicateSelection.fullyCheckedGroups(groups, dupChecked).isNotEmpty()) {
            Ui.dialog(
                this,
                title = "Copie à conserver",
                message = "Au moins une copie de chaque fichier doit rester sur le stockage. Décochez une copie dans chaque groupe concerné avant de continuer.",
                positive = "OK",
                negative = null,
            ).show()
            return
        }
        Ui.dialog(
            this,
            title = "Déplacer vers la corbeille ?",
            message = if (files.size == 1) {
                "1 copie sera déplacée dans la corbeille (conservée 30 jours). Les autres copies restent en place."
            } else {
                "${files.size} copies seront déplacées dans la corbeille (conservées 30 jours). Une copie de chaque fichier reste en place."
            },
            positive = "Déplacer",
            danger = true,
        ) {
            runTrashFiles(files.map { File(it.path) }) {
                IndexStore.invalidate()
                dupToken++
                dupRunning = false
                dupGroups = null
                dupRows = emptyList()
                dupChecked.clear()
                dupProgressText = "Comparaison des fichiers…"
                render()
            }
        }.show()
    }

    // =======================================================================
    // Ouverture des fichiers
    // =======================================================================

    private fun openEntry(entry: FileEntry) {
        val file = File(entry.path)
        if (entry.isDir) {
            if (!file.exists() || !file.isDirectory) {
                Ui.toast(this, "Dossier introuvable")
                return
            }
            navigate(Dest.Browser(entry.path))
            return
        }
        if (!file.exists()) {
            Ui.toast(this, "Fichier introuvable")
            return
        }
        if (FileTypes.isZip(entry.name)) {
            navigate(Dest.ZipViewer(entry.path))
            return
        }
        openFileExternally(file)
    }

    private fun openWith(entry: FileEntry) {
        if (entry.isDir) {
            Ui.toast(this, "Seuls les fichiers peuvent être ouverts avec une application")
            return
        }
        val file = File(entry.path)
        if (!file.exists()) {
            Ui.toast(this, "Fichier introuvable")
            return
        }
        openFileExternally(file, forceChooser = true)
    }

    private fun canInstallPackages(): Boolean = try {
        packageManager.canRequestPackageInstalls()
    } catch (_: Exception) {
        false
    }

    private fun openFileExternally(file: File, forceChooser: Boolean = false) {
        val uri = FileShareProvider.uriFor(this, file)
        val mime = FileTypes.mimeFor(file.name)
        val isApk = FileTypes.isApk(file.name)
        if (isApk && !canInstallPackages()) {
            Ui.dialog(
                this,
                title = "Autoriser l'installation",
                message = "Pour installer des applications téléchargées depuis le Gestionnaire, autorisez « Installer des applications inconnues » pour cette application.",
                positive = "Paramètres",
                negative = "Annuler",
            ) {
                runCatching {
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                }
            }.show()
            return
        }
        val viewMime = if (isApk) "application/vnd.android.package-archive" else mime
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, viewMime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(contentResolver, "fichier", uri)
        }
        try {
            if (forceChooser) startActivity(Intent.createChooser(intent, "Ouvrir avec")) else startActivity(intent)
            Prefs.addRecent(applicationContext, file.path)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent.createChooser(intent, "Ouvrir avec"))
                Prefs.addRecent(applicationContext, file.path)
            } catch (_: Exception) {
                Ui.toast(this, "Aucune application ne peut ouvrir ce fichier")
            }
        } catch (_: SecurityException) {
            Ui.toast(this, "Ouverture refusée par le système")
        }
    }

    // =======================================================================
    // Opérations en arrière-plan
    // =======================================================================

    private fun <T> runFileOp(
        title: String,
        initialMessage: String,
        onError: ((Exception) -> Unit)? = null,
        work: (setMessage: (String) -> Unit) -> T,
        onSuccess: (T) -> Unit,
    ) {
        val handle = Ui.progressDialog(this, title, initialMessage.ifEmpty { "Veuillez patienter…" })
        progressHandles.add(handle)
        IO.execute {
            try {
                val result = work { msg -> handle.setMessage(msg) }
                main.post {
                    progressHandles.remove(handle)
                    handle.dismissNow()
                    if (isDestroyed || isFinishing) return@post
                    onSuccess(result)
                }
            } catch (t: Throwable) {
                main.post {
                    progressHandles.remove(handle)
                    handle.dismissNow()
                    if (isDestroyed || isFinishing) return@post
                    val ex = if (t is Exception) t else RuntimeException(t.message ?: "Erreur inconnue", t)
                    if (onError != null) onError(ex) else showError(ex)
                }
            }
        }
    }

    private fun showError(e: Exception) {
        val msg = when (e) {
            is SecurityException -> "Accès refusé. Vérifiez l'autorisation d'accès au stockage."
            is IOException -> e.message ?: "Erreur d'entrée/sortie."
            else -> e.message ?: "Une erreur inattendue s'est produite."
        }
        Ui.dialog(this, title = "Opération impossible", message = msg, positive = "OK", negative = null).show()
    }

    // =======================================================================
    // Utilitaires
    // =======================================================================

    private fun formatCount(n: Int): String = EntryTexts.formatCount(n)

    private fun percent(part: Long, total: Long): Int = EntryTexts.percent(part, total)

    private fun showKeyboard(view: View) {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        val token = rootView.windowToken ?: return
        imm.hideSoftInputFromWindow(token, 0)
    }

    /** Clé de listing pour l'écran [d] avec les préférences d'affichage et de tri courantes. */
    private fun listingKey(d: Dest): ListingKey {
        val order = Prefs.sortResolved(this)
        return ListingKey(d, Prefs.showHidden(this), order.mode, order.ascending)
    }

    private fun locationOf(path: String): String = EntryTexts.locationOf(path, roots)

    private fun dirTitle(path: String): String = EntryTexts.dirTitle(path, roots)

    private fun zipFileName(path: String): String = EntryTexts.zipFileName(path)

    private fun scopeName(scopeDir: String): String = EntryTexts.scopeName(scopeDir, roots)

    private fun favoritesSubtitle(): String? {
        val favList = Prefs.favorites(this)
        if (favList.isEmpty()) return EntryTexts.favoritesSubtitle(emptyList()) { false }
        val view = presence.favorites(favList)
        if (!view.ready && view.entries.isEmpty()) return null
        val existing = view.existing
        return EntryTexts.favoritesSubtitle(favorites) { it in existing }
    }

    private fun sortLabel(mode: SortMode): String = EntryTexts.sortLabel(mode)

    private fun remapNavigation(oldPath: String, newPath: String) {
        nav.remapPaths(oldPath, newPath)
    }
}
