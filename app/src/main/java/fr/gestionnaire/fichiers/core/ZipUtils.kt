package fr.gestionnaire.fichiers.core

import fr.gestionnaire.fichiers.model.ZipEntryInfo
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Création, lecture et extraction d'archives ZIP.
 * Toutes les entrées extraites sont confinées au dossier de destination (anti « zip slip »).
 */
object ZipUtils {

    private const val MAX_ENTRIES = 60_000

    class ZipSafetyException(message: String) : IOException(message)

    fun createZip(items: List<File>, zipFile: File, onProgress: ((String) -> Unit)? = null) {
        require(items.isNotEmpty()) { "Aucun élément à compresser" }
        zipFile.parentFile?.mkdirs()
        val tempFile = File(zipFile.parentFile, zipFile.name + ".part")
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tempFile))).use { zos ->
                for (item in items) {
                    if (!item.exists()) continue
                    if (item.canonicalPath == zipFile.canonicalPath || item.canonicalPath == tempFile.canonicalPath) continue
                    addRecursively(zos, item, item.name, zipFile, tempFile, onProgress)
                }
            }
            if (!tempFile.renameTo(zipFile)) {
                tempFile.copyTo(zipFile, overwrite = true)
                tempFile.delete()
            }
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    private fun addRecursively(
        zos: ZipOutputStream,
        file: File,
        entryName: String,
        zipFile: File,
        tempFile: File,
        onProgress: ((String) -> Unit)?,
    ) {
        if (file.isDirectory) {
            val dirName = if (entryName.endsWith("/")) entryName else "$entryName/"
            val dirEntry = ZipEntry(dirName).apply { time = file.lastModified() }
            zos.putNextEntry(dirEntry)
            zos.closeEntry()
            onProgress?.invoke(entryName)
            val children = file.listFiles() ?: return
            for (child in children) {
                if (child.canonicalPath == zipFile.canonicalPath || child.canonicalPath == tempFile.canonicalPath) continue
                addRecursively(zos, child, "$dirName${child.name}", zipFile, tempFile, onProgress)
            }
        } else {
            val entry = ZipEntry(entryName).apply { time = file.lastModified() }
            zos.putNextEntry(entry)
            BufferedInputStream(FileInputStream(file)).use { input ->
                FileOps.copyStream(input, zos)
            }
            zos.closeEntry()
            onProgress?.invoke(entryName)
        }
    }

    /** Liste le contenu d'une archive ZIP (nom, taille, taille compressée, dossier). */
    fun listEntries(zipFile: File): List<ZipEntryInfo> {
        val result = ArrayList<ZipEntryInfo>()
        ZipFile(zipFile).use { zf ->
            val entries = zf.entries()
            var count = 0
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (++count > MAX_ENTRIES) throw IOException("Archive trop volumineuse")
                result.add(
                    ZipEntryInfo(
                        name = entry.name,
                        size = entry.size.coerceAtLeast(0L),
                        compressedSize = entry.compressedSize.coerceAtLeast(0L),
                        isDir = entry.isDirectory,
                    ),
                )
            }
        }
        return result
    }

    /**
     * Extrait [zipFile] dans [destDir]. Si [selected] est non nul, seules les entrées dont le nom
     * figure dans l'ensemble sont extraites. Retourne le nombre de fichiers extraits.
     */
    fun extract(
        zipFile: File,
        destDir: File,
        selected: Set<String>? = null,
        onProgress: ((String) -> Unit)? = null,
    ): Int {
        if (!destDir.exists() && !destDir.mkdirs()) throw IOException("Impossible de créer le dossier de destination")
        val baseCanonical = destDir.canonicalPath
        var extracted = 0
        var seen = 0
        ZipFile(zipFile).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (++seen > MAX_ENTRIES) throw IOException("Archive trop volumineuse")
                if (selected != null && entry.name !in selected) continue
                val dest = safeChild(baseCanonical, entry.name)
                if (entry.isDirectory) {
                    if (!dest.exists() && !dest.mkdirs()) throw IOException("Impossible de créer ${dest.name}")
                    continue
                }
                dest.parentFile?.let { if (!it.exists()) it.mkdirs() }
                zf.getInputStream(entry).use { raw ->
                    BufferedInputStream(raw).use { input ->
                        BufferedOutputStream(FileOutputStream(dest)).use { output ->
                            FileOps.copyStream(input, output)
                        }
                    }
                }
                if (entry.time > 0) dest.setLastModified(entry.time)
                extracted++
                onProgress?.invoke(entry.name)
            }
        }
        return extracted
    }

    /** Calcule le chemin de destination d'une entrée en refusant toute sortie du dossier cible. */
    fun safeChild(baseCanonicalPath: String, entryName: String): File {
        val normalized = entryName.replace('\\', '/').trimStart('/')
        if (normalized.isEmpty()) throw ZipSafetyException("Nom d'entrée vide")
        if (normalized.contains('\u0000')) throw ZipSafetyException("Nom d'entrée invalide")
        val dest = File(baseCanonicalPath, normalized)
        val destPath = dest.canonicalPath
        val base = baseCanonicalPath.trimEnd(File.separatorChar)
        if (destPath != base && !destPath.startsWith(base + File.separator)) {
            throw ZipSafetyException("Entrée hors du dossier de destination : $entryName")
        }
        return dest
    }
}
