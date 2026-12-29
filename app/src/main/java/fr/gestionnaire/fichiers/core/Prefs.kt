package fr.gestionnaire.fichiers.core

import android.content.Context
import android.content.SharedPreferences
import fr.gestionnaire.fichiers.model.SortMode
import org.json.JSONArray
import org.json.JSONObject

/** Élément de l'historique des fichiers ouverts. */
data class RecentItem(val path: String, val openedAt: Long)

/** Version courante des valeurs de tri par défaut (v2 : date de modification décroissante). */
internal const val SORT_DEFAULTS_VERSION = 2
private val DEFAULT_SORT_MODE = SortMode.DATE
private const val DEFAULT_SORT_ASC = false

/** Valeurs de tri persistées, avant migration et validation. */
internal data class StoredSort(val mode: String?, val ascending: Boolean, val version: Int)

/** Tri résolu ; [migrated] indique que les valeurs par défaut doivent être réécrites. */
internal data class ResolvedSort(val mode: SortMode, val ascending: Boolean, val version: Int, val migrated: Boolean)

/**
 * Applique la migration des valeurs de tri par défaut : une installation dont la version
 * persistée est antérieure à [SORT_DEFAULTS_VERSION] repasse sur le tri par date décroissante.
 * Logique pure, testable sans Android.
 */
internal fun resolveSort(stored: StoredSort): ResolvedSort {
    if (stored.version < SORT_DEFAULTS_VERSION) {
        return ResolvedSort(DEFAULT_SORT_MODE, DEFAULT_SORT_ASC, SORT_DEFAULTS_VERSION, migrated = true)
    }
    val mode = stored.mode?.let { raw -> runCatching { SortMode.valueOf(raw) }.getOrNull() } ?: DEFAULT_SORT_MODE
    return ResolvedSort(mode, stored.ascending, stored.version, migrated = false)
}

/** Décode la liste JSON des favoris ; une valeur corrompue donne une liste vide. */
internal fun parseFavorites(raw: String?): List<String> {
    if (raw == null) return emptyList()
    val result = ArrayList<String>()
    try {
        val array = JSONArray(raw)
        for (i in 0 until array.length()) {
            val path = array.optString(i, "")
            if (path.isNotEmpty()) result.add(path)
        }
    } catch (_: Exception) {
        // Liste corrompue : on repart d'une liste vide.
    }
    return result
}

internal fun encodeFavorites(list: List<String>): String {
    val array = JSONArray()
    for (item in list) array.put(item)
    return array.toString()
}

/** Décode l'historique JSON des récents ; une valeur corrompue est ignorée. */
internal fun parseRecents(raw: String?): List<RecentItem> {
    if (raw == null) return emptyList()
    val result = ArrayList<RecentItem>()
    try {
        val array = JSONArray(raw)
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val path = o.optString("p", "")
            if (path.isNotEmpty()) result.add(RecentItem(path, o.optLong("t", 0L)))
        }
    } catch (_: Exception) {
        // Historique corrompu : ignoré.
    }
    return result
}

internal fun encodeRecents(items: List<RecentItem>): String {
    val array = JSONArray()
    for (item in items) {
        array.put(
            JSONObject().apply {
                put("p", item.path)
                put("t", item.openedAt)
            },
        )
    }
    return array.toString()
}

/** Remonte [path] en tête des récents, sans doublon, en plafonnant à [max] entrées. */
internal fun mergeRecent(
    existing: List<RecentItem>,
    path: String,
    now: Long,
    max: Int = Prefs.MAX_RECENTS,
): List<RecentItem> {
    val updated = ArrayList<RecentItem>()
    updated.add(RecentItem(path, now))
    for (item in existing) {
        if (item.path != path && updated.size < max) updated.add(item)
    }
    return updated
}

/**
 * Applique le remappage de chemin aux récents, en conservant la date d'ouverture.
 * Si le remappage crée un doublon de chemin, seule l'entrée la plus récente est conservée.
 */
internal fun remapRecents(recents: List<RecentItem>, oldPath: String, newPath: String): List<RecentItem> {
    val out = ArrayList<RecentItem>(recents.size)
    val indexByPath = HashMap<String, Int>(recents.size)
    for (item in recents) {
        val path = PathRemap.remapPath(item.path, oldPath, newPath)
        val mapped = if (path == item.path) item else item.copy(path = path)
        val existing = indexByPath[path]
        if (existing == null) {
            indexByPath[path] = out.size
            out.add(mapped)
        } else if (mapped.openedAt > out[existing].openedAt) {
            out[existing] = mapped
        }
    }
    return out
}

private const val PREFS_NAME = "settings"
private const val KEY_HIDDEN = "show_hidden"
private const val KEY_GRID = "grid_view"
private const val KEY_SORT_MODE = "sort_mode"
private const val KEY_SORT_ASC = "sort_asc"
private const val KEY_SORT_VERSION = "sort_version"
private const val KEY_FAVORITES = "favorites"
private const val KEY_RECENTS = "recents"

/** Lit le tri persisté et effectue la migration des valeurs par défaut une seule fois. */
private fun readSort(sp: SharedPreferences): ResolvedSort {
    val resolved = resolveSort(
        StoredSort(
            mode = sp.getString(KEY_SORT_MODE, null),
            ascending = sp.getBoolean(KEY_SORT_ASC, DEFAULT_SORT_ASC),
            version = sp.getInt(KEY_SORT_VERSION, 0),
        ),
    )
    if (resolved.migrated) {
        sp.edit()
            .putString(KEY_SORT_MODE, resolved.mode.name)
            .putBoolean(KEY_SORT_ASC, resolved.ascending)
            .putInt(KEY_SORT_VERSION, resolved.version)
            .apply()
    }
    return resolved
}

/**
 * Cache mémoire des préférences pour une instance SharedPreferences.
 * Chaque écriture de [Prefs] met le cache à jour ; le listener Android le tient cohérent
 * avec les modifications externes éventuelles (clear/commit directs, restauration).
 */
private class PrefsCache(val sp: SharedPreferences) {

    @Volatile
    var showHidden: Boolean = sp.getBoolean(KEY_HIDDEN, false)

    @Volatile
    var gridView: Boolean = sp.getBoolean(KEY_GRID, false)

    @Volatile
    var sort: ResolvedSort = readSort(sp)

    @Volatile
    var favorites: List<String> = parseFavorites(sp.getString(KEY_FAVORITES, null))

    @Volatile
    var recents: List<RecentItem> = parseRecents(sp.getString(KEY_RECENTS, null))

    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        synchronized(this) {
            when (key) {
                KEY_HIDDEN -> showHidden = sp.getBoolean(KEY_HIDDEN, false)
                KEY_GRID -> gridView = sp.getBoolean(KEY_GRID, false)
                KEY_SORT_MODE, KEY_SORT_ASC, KEY_SORT_VERSION -> sort = readSort(sp)
                KEY_FAVORITES -> favorites = parseFavorites(sp.getString(KEY_FAVORITES, null))
                KEY_RECENTS -> recents = parseRecents(sp.getString(KEY_RECENTS, null))
                null -> {
                    showHidden = sp.getBoolean(KEY_HIDDEN, false)
                    gridView = sp.getBoolean(KEY_GRID, false)
                    sort = readSort(sp)
                    favorites = parseFavorites(sp.getString(KEY_FAVORITES, null))
                    recents = parseRecents(sp.getString(KEY_RECENTS, null))
                }
                else -> Unit
            }
        }
    }
}

private class PrefsCacheHolder(val sp: SharedPreferences, val cache: PrefsCache)

/**
 * Préférences locales de l'application (SharedPreferences « settings »).
 * Aucune donnée ne quitte l'appareil.
 */
object Prefs {

    const val MAX_RECENTS = 30

    private val cacheLock = Any()

    @Volatile
    private var cacheHolder: PrefsCacheHolder? = null

    private fun sp(context: Context) = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun cache(context: Context): PrefsCache {
        val sp = sp(context)
        val holder = cacheHolder
        if (holder != null && holder.sp === sp) return holder.cache
        synchronized(cacheLock) {
            val current = cacheHolder
            if (current != null && current.sp === sp) return current.cache
            val fresh = PrefsCache(sp)
            sp.registerOnSharedPreferenceChangeListener(fresh.listener)
            cacheHolder = PrefsCacheHolder(sp, fresh)
            return fresh
        }
    }

    // --- Affichage ---------------------------------------------------------

    fun showHidden(context: Context): Boolean = cache(context).showHidden

    fun setShowHidden(context: Context, value: Boolean) {
        val c = cache(context)
        synchronized(c) {
            c.showHidden = value
            c.sp.edit().putBoolean(KEY_HIDDEN, value).apply()
        }
    }

    fun gridView(context: Context): Boolean = cache(context).gridView

    fun setGridView(context: Context, value: Boolean) {
        val c = cache(context)
        synchronized(c) {
            c.gridView = value
            c.sp.edit().putBoolean(KEY_GRID, value).apply()
        }
    }

    // --- Tri ---------------------------------------------------------------

    /**
     * Depuis la version 1.2, le tri par défaut est la date de modification,
     * du plus récent au plus ancien (fichiers reçus ou modifiés en tête).
     * La migration s'applique une seule fois aux installations existantes.
     */
    internal fun sortResolved(context: Context): ResolvedSort = cache(context).sort

    fun sortMode(context: Context): SortMode = cache(context).sort.mode

    fun sortAscending(context: Context): Boolean = cache(context).sort.ascending

    fun setSort(context: Context, mode: SortMode, ascending: Boolean) {
        val c = cache(context)
        synchronized(c) {
            c.sort = ResolvedSort(mode, ascending, SORT_DEFAULTS_VERSION, migrated = false)
            c.sp.edit()
                .putString(KEY_SORT_MODE, mode.name)
                .putBoolean(KEY_SORT_ASC, ascending)
                .putInt(KEY_SORT_VERSION, SORT_DEFAULTS_VERSION)
                .apply()
        }
    }

    // --- Favoris -----------------------------------------------------------

    fun favorites(context: Context): List<String> = cache(context).favorites

    /** Met à jour cache et préférences sous le verrou de [c] (lecture-modification-écriture atomique). */
    private fun saveFavoritesLocked(c: PrefsCache, list: List<String>) {
        c.favorites = list
        c.sp.edit().putString(KEY_FAVORITES, encodeFavorites(list)).apply()
    }

    /** Ajoute des chemins aux favoris (sans doublons) et renvoie la liste complète. */
    fun addFavorites(context: Context, paths: List<String>): List<String> {
        val c = cache(context)
        synchronized(c) {
            val current = c.favorites
            val updated = ArrayList<String>(current.size + paths.size)
            updated.addAll(current)
            val seen = HashSet<String>(current)
            for (path in paths) if (seen.add(path)) updated.add(path)
            saveFavoritesLocked(c, updated)
            return updated
        }
    }

    /** Retire des chemins des favoris et renvoie la liste restante. */
    fun removeFavorites(context: Context, paths: List<String>): List<String> {
        val c = cache(context)
        synchronized(c) {
            val removed = paths.toHashSet()
            val updated = c.favorites.filter { it !in removed }
            saveFavoritesLocked(c, updated)
            return updated
        }
    }

    // --- Récents -----------------------------------------------------------

    fun recents(context: Context): List<RecentItem> = cache(context).recents

    /** Met à jour cache et préférences sous le verrou de [c] (lecture-modification-écriture atomique). */
    private fun saveRecentsLocked(c: PrefsCache, items: List<RecentItem>) {
        c.recents = items
        c.sp.edit().putString(KEY_RECENTS, encodeRecents(items)).apply()
    }

    /** Ajoute (ou remonte) un fichier en tête des récents (30 maximum). */
    fun addRecent(context: Context, path: String, now: Long = System.currentTimeMillis()): List<RecentItem> {
        val c = cache(context)
        synchronized(c) {
            val updated = mergeRecent(c.recents, path, now)
            saveRecentsLocked(c, updated)
            return updated
        }
    }

    fun clearRecents(context: Context) {
        val c = cache(context)
        synchronized(c) {
            c.recents = emptyList()
            c.sp.edit().remove(KEY_RECENTS).apply()
        }
    }

    /**
     * Met à jour favoris et récents après le renommage ou le déplacement d'un chemin
     * (le chemin et tous ses descendants sont concernés).
     */
    fun replacePath(context: Context, oldPath: String, newPath: String) {
        val c = cache(context)
        synchronized(c) {
            val favs = c.favorites
            val newFavs = PathRemap.remapPaths(favs, oldPath, newPath)
            if (newFavs != favs) saveFavoritesLocked(c, newFavs.distinct())
            val recent = c.recents
            val newRecents = remapRecents(recent, oldPath, newPath)
            if (newRecents != recent) saveRecentsLocked(c, newRecents)
        }
    }
}
