package fr.gestionnaire.fichiers.core

import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.ScanIndex
import fr.gestionnaire.fichiers.model.StorageRoot
import fr.gestionnaire.fichiers.model.VolumeInfo
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.Executors

/** Détection des volumes de stockage : stockage interne + carte SD amovible. */
object StorageRoots {

    fun load(context: Context): List<StorageRoot> {
        val result = ArrayList<StorageRoot>()
        val seen = HashSet<String>()

        val primary = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        if (primary != null) {
            val path = primary.absolutePath
            if (seen.add(path)) result.add(StorageRoot(path, "Stockage interne", false))
        }

        // Volumes amovibles : chemins de type /storage/XXXX-XXXX/Android/data/<pkg>/files
        val appDirs = runCatching { context.getExternalFilesDirs(null) }.getOrNull()
        var sdIndex = 0
        if (appDirs != null) {
            for (dir in appDirs) {
                if (dir == null) continue
                val raw = dir.absolutePath.replace('\\', '/')
                val marker = "/Android/data/"
                val cut = raw.indexOf(marker)
                val rootPath = (if (cut > 0) raw.substring(0, cut) else raw).trimEnd('/')
                if (rootPath.isEmpty() || !seen.add(rootPath)) continue
                val rootDir = File(rootPath)
                if (!rootDir.exists() || !rootDir.canRead()) continue
                sdIndex++
                val label = if (sdIndex == 1) "Carte SD" else "Carte SD $sdIndex"
                result.add(StorageRoot(rootPath, label, true))
            }
        }

        // Filet de sécurité : carte SD visible dans /storage sans être remontée par le système.
        val storageDir = File("/storage")
        val children = runCatching { storageDir.listFiles() }.getOrNull()
        if (children != null) {
            for (child in children) {
                val name = child.name
                if (!child.isDirectory) continue
                if (name == "emulated" || name == "self" || name == "sdcard0" || name == "enc_emulated") continue
                val removable = runCatching { Environment.isExternalStorageRemovable(child) }.getOrDefault(true)
                if (!removable) continue
                val path = child.absolutePath
                if (!seen.add(path)) continue
                if (!child.canRead()) continue
                sdIndex++
                val label = if (sdIndex == 1) "Carte SD" else "Carte SD $sdIndex"
                result.add(StorageRoot(path, label, true))
            }
        }
        return result
    }

    /** Volume conteneur d'un chemin (le plus spécifique). */
    fun rootFor(roots: List<StorageRoot>, path: String): StorageRoot? =
        roots.filter { path == it.path || path.startsWith(it.path.trimEnd('/') + "/") }
            .maxByOrNull { it.path.length }
}

/**
 * Parcours du stockage pour construire l'index en mémoire (fichiers + dossiers).
 * Le dossier « Android » et « .thumbnails » sont exclus, comme dans Mes fichiers.
 */
object StorageScanner {

    private val EXCLUDED_DIRS = setOf("Android", ".thumbnails")

    fun buildIndex(context: Context, roots: List<StorageRoot>): ScanIndex = buildIndex(roots)

    internal fun buildIndex(roots: List<StorageRoot>): ScanIndex {
        val entries = ArrayList<FileEntry>()
        val files = ArrayList<FileEntry>()
        val visited = HashSet<Any>()
        val now = System.currentTimeMillis()

        for (root in roots) {
            val rootPath = try {
                Paths.get(root.path)
            } catch (_: Exception) {
                continue
            }
            val rootAttrs = try {
                Files.readAttributes(rootPath, BasicFileAttributes::class.java)
            } catch (_: Exception) {
                null
            } ?: continue
            if (!rootAttrs.isDirectory) continue
            if (!visited.add(identityOf(rootPath, rootAttrs))) continue

            // Pile : (dossier, chemin masqué ?) — itératif pour éviter les débordements de pile.
            val stack = ArrayDeque<Pair<Path, Boolean>>()
            stack.add(rootPath to false)
            while (stack.isNotEmpty()) {
                val (dir, parentHidden) = stack.removeLast()
                val children: List<Path> = try {
                    Files.newDirectoryStream(dir).use { it.toList() }
                } catch (_: Exception) {
                    continue
                }
                for (child in children) {
                    val name = try {
                        child.fileName?.toString()
                    } catch (_: Exception) {
                        null
                    }
                    if (name.isNullOrEmpty()) continue
                    val hidden = parentHidden || name.startsWith(".")
                    val path = child.toAbsolutePath().toString()

                    val nofollow = try {
                        Files.readAttributes(child, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    } catch (_: Exception) {
                        null
                    }
                    if (nofollow == null) {
                        // Entrée illisible : l'ancien scanner la rangeait comme fichier vide à date nulle.
                        val entry = FileEntry(
                            path = path,
                            name = name,
                            size = 0L,
                            lastModified = 0L,
                            isDir = false,
                            category = FileTypes.categoryFor(name, false),
                            hidden = hidden,
                        )
                        entries.add(entry)
                        files.add(entry)
                        continue
                    }

                    val target = if (nofollow.isSymbolicLink) {
                        try {
                            Files.readAttributes(child, BasicFileAttributes::class.java)
                        } catch (_: Exception) {
                            null
                        }
                    } else {
                        null
                    }
                    val attrs = if (nofollow.isSymbolicLink) target else nofollow
                    val isDir = attrs?.isDirectory ?: false
                    val modified = if (attrs == null) {
                        0L
                    } else {
                        try {
                            attrs.lastModifiedTime().toMillis()
                        } catch (_: Exception) {
                            0L
                        }
                    }
                    if (isDir && name in EXCLUDED_DIRS) continue
                    if (isDir) {
                        val key = attrs?.let { identityOf(child, it) } ?: path
                        if (!visited.add(key)) continue
                        entries.add(
                            FileEntry(
                                path = path,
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
                        val size = if (attrs == null) {
                            0L
                        } else {
                            try {
                                attrs.size()
                            } catch (_: Exception) {
                                0L
                            }
                        }
                        val entry = FileEntry(
                            path = path,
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

    /** Identité stable d'un dossier : clé de fichier (inode/volume) sinon chemin réel. */
    private fun identityOf(path: Path, attrs: BasicFileAttributes): Any {
        val key = try {
            attrs.fileKey()
        } catch (_: Exception) {
            null
        }
        if (key != null) return key
        return try {
            path.toRealPath()
        } catch (_: Exception) {
            try {
                path.toAbsolutePath().toString()
            } catch (_: Exception) {
                path.toString()
            }
        }
    }

    /** Informations d'espace d'un volume (StatFs). */
    fun volume(path: String): VolumeInfo? = try {
        val stat = StatFs(path)
        val total = stat.blockCountLong * stat.blockSizeLong
        val free = stat.availableBlocksLong * stat.blockSizeLong
        if (total <= 0L) null else VolumeInfo(total = total, free = free, used = (total - free).coerceAtLeast(0L))
    } catch (_: Exception) {
        null
    }
}

/**
 * Cache de l'index du stockage. Un seul scan à la fois ; les demandes concurrentes sont
 * regroupées et les callbacks sont toujours postés sur le thread principal.
 */
object IndexStore {

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "index-scan").apply { isDaemon = true }
    }

    @Volatile
    private var cached: ScanIndex? = null

    /** Incrémenté à chaque invalidation ; sert de jeton aux caches dérivés de l'index. */
    @Volatile
    var generation: Long = 0L
        private set

    private var scanning = false
    private var rescan = false
    private val waiters = ArrayList<(ScanIndex) -> Unit>()

    /** Index déjà disponible, sans lancer de scan. */
    fun peek(): ScanIndex? = cached

    /** Invalide l'index après une écriture sur le stockage. */
    fun invalidate() {
        synchronized(lock) {
            cached = null
            generation++
            if (scanning) rescan = true
        }
    }

    /**
     * Fournit l'index à [callback] via le thread principal. Avec [refresh] = true, un nouveau scan
     * est toujours lancé ; sinon l'index en cache est renvoyé s'il existe (callback posté, jamais
     * appelé de façon synchrone).
     */
    fun get(context: Context, refresh: Boolean, callback: (ScanIndex) -> Unit) {
        if (!refresh) {
            val cachedNow = cached
            if (cachedNow != null) {
                mainHandler.post { callback(cachedNow) }
                return
            }
        }
        val app = context.applicationContext
        var start = false
        synchronized(lock) {
            waiters.add(callback)
            if (scanning) {
                if (refresh) rescan = true
            } else {
                scanning = true
                start = true
            }
        }
        if (start) executor.execute { runScan(app) }
    }

    private fun runScan(app: Context) {
        while (true) {
            val index = try {
                StorageScanner.buildIndex(app, StorageRoots.load(app))
            } catch (_: Throwable) {
                ScanIndex(emptyList(), emptyList(), StorageRoots.load(app), System.currentTimeMillis())
            }
            var publish = false
            var callbacks: List<(ScanIndex) -> Unit> = emptyList()
            synchronized(lock) {
                if (rescan) {
                    // Invalidation pendant le scan : l'index obtenu est périmé, on relance
                    // sans le publier ni répondre aux appelants encore en attente.
                    rescan = false
                } else {
                    cached = index
                    scanning = false
                    callbacks = waiters.toList()
                    waiters.clear()
                    publish = true
                }
            }
            if (!publish) continue
            if (callbacks.isNotEmpty()) {
                mainHandler.post { for (cb in callbacks) cb(index) }
            }
            return
        }
    }
}
