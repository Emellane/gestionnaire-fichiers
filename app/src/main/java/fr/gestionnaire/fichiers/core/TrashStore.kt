package fr.gestionnaire.fichiers.core

import android.content.Context
import fr.gestionnaire.fichiers.model.TrashEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Corbeille privée de l'application (comme sur One UI : 30 jours de rétention).
 *
 * Les éléments supprimés sont déplacés dans `filesDir/trash/data/<uuid>/<nom>` et décrits
 * dans `filesDir/trash/index.json`. Toutes les opérations sont sérialisées ; les opérations
 * lourdes (déplacement) doivent être appelées depuis un thread d'arrière-plan.
 */
object TrashStore {

    private const val DIR_TRASH = "trash"

    private fun trashDir(context: Context) = File(context.filesDir, DIR_TRASH)

    /** Dossier privé contenant les fichiers de la corbeille. */
    internal fun dataDir(context: Context): File = File(trashDir(context), TrashFiles.DIR_DATA)

    /** Fichier réellement stocké pour une entrée de la corbeille. */
    fun storedFile(context: Context, entry: TrashEntry): File = trashFiles(context).storedFile(entry)

    /** Liste de la corbeille (plus récents d'abord), avec purge automatique des éléments expirés. */
    fun list(context: Context, now: Long = System.currentTimeMillis()): List<TrashEntry> =
        trashFiles(context).list(now)

    /**
     * Déplace des fichiers ou dossiers vers la corbeille. Les éléments dont un ancêtre est déjà
     * sélectionné sont ignorés. Retourne le nombre d'éléments déplacés.
     */
    fun moveToTrash(
        context: Context,
        files: List<File>,
        onProgress: ((String) -> Unit)? = null,
        now: Long = System.currentTimeMillis(),
    ): Int = trashFiles(context).moveToTrash(files, onProgress, now)

    /**
     * Restaure une entrée à son emplacement d'origine. En cas de conflit, un nom unique est
     * attribué. Retourne le fichier restauré, ou null si l'entrée n'existe plus.
     */
    fun restore(context: Context, entry: TrashEntry): File? = trashFiles(context).restore(entry)

    /** Supprime définitivement une entrée de la corbeille. */
    fun deletePermanently(context: Context, entry: TrashEntry) {
        trashFiles(context).deletePermanently(entry)
    }

    /** Vide complètement la corbeille. */
    fun empty(context: Context) {
        trashFiles(context).empty()
    }

    private fun trashFiles(context: Context) = TrashFiles(trashDir(context))
}

/**
 * Implémentation de la corbeille sur un dossier donné, sans dépendance Android
 * (testable sur JVM avec un dossier temporaire).
 */
internal class TrashFiles(private val trashDir: File) {

    companion object {
        const val DIR_DATA = "data"
        private const val INDEX = "index.json"
        private val lock = Any()
    }

    private val dataDir = File(trashDir, DIR_DATA)
    private val indexFile = File(trashDir, INDEX)

    /** Fichier réellement stocké pour une entrée de la corbeille. */
    fun storedFile(entry: TrashEntry): File = File(File(dataDir, entry.id), entry.name)

    private fun readIndex(): MutableList<TrashEntry> {
        val list = ArrayList<TrashEntry>()
        if (!indexFile.exists()) return list
        return try {
            val array = JSONArray(indexFile.readText())
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                list.add(
                    TrashEntry(
                        id = o.getString("id"),
                        name = o.getString("name"),
                        originalPath = o.getString("originalPath"),
                        size = o.optLong("size"),
                        isDir = o.optBoolean("isDir"),
                        deletedAt = o.optLong("deletedAt"),
                    ),
                )
            }
            list
        } catch (_: Exception) {
            list
        }
    }

    private fun writeIndex(entries: List<TrashEntry>) {
        val array = JSONArray()
        for (e in entries) {
            array.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("name", e.name)
                    put("originalPath", e.originalPath)
                    put("size", e.size)
                    put("isDir", e.isDir)
                    put("deletedAt", e.deletedAt)
                },
            )
        }
        trashDir.mkdirs()
        val tmp = File(trashDir, "$INDEX.tmp")
        tmp.writeText(array.toString())
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeText(array.toString())
            tmp.delete()
        }
    }

    /**
     * Lit l'index, purge les éléments expirés ou sans fichier stocké (entrées fantômes),
     * et renvoie les entrées conservées.
     */
    private fun loadAndPurge(now: Long): MutableList<TrashEntry> {
        val all = readIndex()
        val kept = ArrayList<TrashEntry>()
        val dropped = ArrayList<TrashEntry>()
        for (e in all) {
            val expired = TrashPolicy.isExpired(e.deletedAt, now)
            val missing = !storedFile(e).exists()
            if (expired || missing) dropped.add(e) else kept.add(e)
        }
        if (dropped.isNotEmpty()) {
            for (e in dropped) runCatching { FileOps.deleteRecursive(File(dataDir, e.id)) }
            writeIndex(kept)
        }
        // Dossiers sans entrée d'index (reliquats d'une opération interrompue).
        val known = kept.map { it.id }.toSet()
        dataDir.listFiles()?.forEach { dir ->
            if (dir.name !in known) runCatching { FileOps.deleteRecursive(dir) }
        }
        return kept
    }

    /** Liste de la corbeille (plus récents d'abord), avec purge automatique des éléments expirés. */
    fun list(now: Long = System.currentTimeMillis()): List<TrashEntry> = synchronized(lock) {
        loadAndPurge(now).sortedByDescending { it.deletedAt }
    }

    /**
     * Déplace des fichiers ou dossiers vers la corbeille. Les éléments dont un ancêtre est déjà
     * sélectionné sont ignorés. Retourne le nombre d'éléments déplacés.
     */
    fun moveToTrash(
        files: List<File>,
        onProgress: ((String) -> Unit)? = null,
        now: Long = System.currentTimeMillis(),
    ): Int = synchronized(lock) {
        val entries = loadAndPurge(now)
        val existing = files.filter { it.exists() }.map { runCatching { it.canonicalFile }.getOrDefault(it.absoluteFile) }
        val selectedPaths = existing.map { it.path }.toSet()
        val top = existing.distinctBy { it.path }.filter { f ->
            var parent = f.parentFile
            var nested = false
            while (parent != null) {
                if (parent.path in selectedPaths) {
                    nested = true
                    break
                }
                parent = parent.parentFile
            }
            !nested
        }
        var moved = 0
        for (src in top) {
            if (!src.exists()) continue
            onProgress?.invoke(src.name)
            val id = UUID.randomUUID().toString()
            val name = src.name.ifEmpty { "sans-nom" }
            val folder = File(dataDir, id)
            if (!folder.mkdirs()) continue
            val dest = File(folder, name)
            val isDir = src.isDirectory
            val size = try {
                if (isDir) FileOps.folderStats(src).first else src.length()
            } catch (_: Exception) {
                0L
            }
            try {
                FileOps.move(src, dest)
            } catch (_: Exception) {
                runCatching { FileOps.deleteRecursive(folder) }
                continue
            }
            entries.add(TrashEntry(id, name, src.path, size, isDir, now))
            try {
                // Écriture immédiate : un arrêt brutal en cours de lot ne doit pas laisser
                // les éléments déjà déplacés hors de l'index (ils seraient purgés comme orphelins).
                writeIndex(entries)
            } catch (e: Exception) {
                entries.removeAt(entries.lastIndex)
                val restored = runCatching {
                    if (!src.exists()) {
                        FileOps.move(dest, src)
                        true
                    } else {
                        false
                    }
                }.getOrDefault(false)
                if (restored) runCatching { FileOps.deleteRecursive(folder) }
                throw e
            }
            moved++
        }
        moved
    }

    /**
     * Restaure une entrée à son emplacement d'origine. En cas de conflit, un nom unique est
     * attribué. Retourne le fichier restauré, ou null si l'entrée n'existe plus.
     */
    fun restore(entry: TrashEntry, now: Long = System.currentTimeMillis()): File? = synchronized(lock) {
        val entries = loadAndPurge(now)
        val index = entries.indexOfFirst { it.id == entry.id }
        val stored = storedFile(entry)
        if (index < 0 || !stored.exists()) {
            if (index >= 0) {
                entries.removeAt(index)
                writeIndex(entries)
            }
            runCatching { FileOps.deleteRecursive(File(dataDir, entry.id)) }
            return null
        }
        val original = File(entry.originalPath)
        val parent = original.parentFile ?: File(entry.originalPath)
        if (!parent.exists()) parent.mkdirs()
        val name = Names.uniqueName(original.name, entry.isDir) { File(parent, it).exists() }
        val dest = File(parent, name)
        FileOps.move(stored, dest)
        runCatching { FileOps.deleteRecursive(File(dataDir, entry.id)) }
        entries.removeAt(index)
        writeIndex(entries)
        dest
    }

    /** Supprime définitivement une entrée de la corbeille. */
    fun deletePermanently(entry: TrashEntry, now: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            runCatching { FileOps.deleteRecursive(File(dataDir, entry.id)) }
            val entries = loadAndPurge(now).filter { it.id != entry.id }
            writeIndex(entries)
        }
    }

    /** Vide complètement la corbeille. */
    fun empty() {
        synchronized(lock) {
            dataDir.listFiles()?.forEach { runCatching { FileOps.deleteRecursive(it) } }
            writeIndex(emptyList())
        }
    }
}
