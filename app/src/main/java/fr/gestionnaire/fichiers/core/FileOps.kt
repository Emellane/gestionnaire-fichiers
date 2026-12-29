package fr.gestionnaire.fichiers.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Opérations élémentaires sur les fichiers (copie, déplacement, suppression récursives). */
object FileOps {

    private const val BUFFER = 128 * 1024

    class FileOpException(message: String) : IOException(message)

    /** Association réelle source → destination d'un élément déplacé dans un dossier. */
    data class MoveResult(val source: File, val destination: File)

    /** Copie [input] vers [output] par blocs de 128 Kio, sans fermer les flux. */
    fun copyStream(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(BUFFER)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read > 0) output.write(buffer, 0, read)
        }
    }

    /** Vrai si [child] est identique à [parent] ou se trouve à l'intérieur. */
    fun isSameOrInside(child: File, parent: File): Boolean {
        val c = child.canonicalPath.trimEnd(File.separatorChar)
        val p = parent.canonicalPath.trimEnd(File.separatorChar)
        return c == p || c.startsWith(p + File.separator)
    }

    fun copyRecursive(src: File, dst: File, onProgress: ((String) -> Unit)? = null) {
        if (src.isDirectory) {
            if (!dst.exists() && !dst.mkdirs()) throw IOException("Impossible de créer ${dst.absolutePath}")
            val children = src.listFiles() ?: throw IOException("Lecture impossible : ${src.absolutePath}")
            for (child in children) {
                copyRecursive(child, File(dst, child.name), onProgress)
            }
            dst.setLastModified(src.lastModified())
        } else {
            dst.parentFile?.let { if (!it.exists()) it.mkdirs() }
            BufferedInputStream(FileInputStream(src)).use { input ->
                BufferedOutputStream(FileOutputStream(dst)).use { output ->
                    copyStream(input, output)
                }
            }
            dst.setLastModified(src.lastModified())
            onProgress?.invoke(src.name)
        }
    }

    /** Déplace un fichier ou dossier. Tente un rename rapide puis bascule sur copie + suppression. */
    fun move(src: File, dst: File, onProgress: ((String) -> Unit)? = null) {
        dst.parentFile?.let { if (!it.exists()) it.mkdirs() }
        if (src.renameTo(dst)) return
        val created = !dst.exists()
        try {
            copyRecursive(src, dst, onProgress)
        } catch (t: Throwable) {
            // Copie interrompue : on retire la destination partielle, la source reste intacte.
            if (created) runCatching { deleteRecursive(dst) }
            throw t
        }
        deleteRecursive(src)
    }

    fun deleteRecursive(file: File) {
        if (!file.exists()) return
        if (file.isDirectory) {
            val children = file.listFiles()
            if (children != null) {
                for (child in children) deleteRecursive(child)
            }
        }
        if (!file.delete() && file.exists()) {
            throw IOException("Impossible de supprimer ${file.absolutePath}")
        }
    }

    /** Taille totale et nombre d'éléments (fichiers + dossiers) d'un dossier. */
    fun folderStats(dir: File): Pair<Long, Int> {
        var size = 0L
        var count = 0
        val stack = ArrayDeque<File>()
        stack.add(dir)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            val children = current.listFiles() ?: continue
            for (child in children) {
                count++
                if (child.isDirectory) {
                    stack.add(child)
                } else {
                    size += child.length()
                }
            }
        }
        return size to count
    }

    /**
     * Copie chaque élément vers [destDir]. [onItemDone] est appelé après chaque copie réussie
     * (avec source → destination réelle) afin que l'appelant puisse traiter un échec partiel.
     */
    fun copyToDir(
        items: List<File>,
        destDir: File,
        onItemDone: ((MoveResult) -> Unit)? = null,
        onProgress: ((String) -> Unit)? = null,
    ): List<File> {
        if (!destDir.exists() && !destDir.mkdirs()) throw IOException("Destination inaccessible")
        val created = ArrayList<File>()
        for (src in items) {
            if (!src.exists()) continue
            if (src.isDirectory && isSameOrInside(destDir, src)) {
                throw FileOpException("Impossible de copier un dossier dans lui-même")
            }
            val name = Names.uniqueName(src.name, src.isDirectory) { File(destDir, it).exists() }
            val dst = File(destDir, name)
            val createdNow = !dst.exists()
            try {
                copyRecursive(src, dst, onProgress)
            } catch (t: Throwable) {
                // Copie interrompue à mi-chemin : la destination partielle est supprimée.
                if (createdNow) runCatching { deleteRecursive(dst) }
                throw t
            }
            created.add(dst)
            onItemDone?.invoke(MoveResult(src, dst))
        }
        return created
    }

    /**
     * Déplace chaque élément vers [destDir] et renvoie les couples source → destination réels.
     * [onItemDone] est appelé après chaque déplacement réussi pour traiter un échec partiel.
     */
    fun moveToDir(
        items: List<File>,
        destDir: File,
        onItemDone: ((MoveResult) -> Unit)? = null,
        onProgress: ((String) -> Unit)? = null,
    ): List<MoveResult> {
        if (!destDir.exists() && !destDir.mkdirs()) throw IOException("Destination inaccessible")
        val destCanonical = destDir.canonicalPath
        val moved = ArrayList<MoveResult>()
        for (src in items) {
            if (!src.exists()) continue
            if (src.parentFile?.canonicalPath == destCanonical) continue // déjà dans le dossier
            if (src.isDirectory && isSameOrInside(destDir, src)) {
                throw FileOpException("Impossible de déplacer un dossier dans lui-même")
            }
            val name = Names.uniqueName(src.name, src.isDirectory) { File(destDir, it).exists() }
            val dst = File(destDir, name)
            move(src, dst, onProgress)
            moved.add(MoveResult(src, dst))
            onItemDone?.invoke(MoveResult(src, dst))
        }
        return moved
    }
}
