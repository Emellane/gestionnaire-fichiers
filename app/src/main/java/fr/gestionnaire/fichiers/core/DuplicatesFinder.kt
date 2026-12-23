package fr.gestionnaire.fichiers.core

import fr.gestionnaire.fichiers.model.DuplicateGroup
import fr.gestionnaire.fichiers.model.FileEntry
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Détection des doublons : regroupement par taille réelle, empreinte rapide des 64 premiers Kio,
 * puis empreinte SHA-256 complète pour confirmer.
 *
 * Sécurité :
 * - un même fichier n'est jamais compté deux fois (déduplication par chemin canonique) ;
 * - la taille réelle est relue sur le disque (l'index en mémoire peut être périmé) ;
 * - un fichier modifié pendant sa lecture est écarté ;
 * - seuls des contenus strictement identiques (SHA-256 complet) forment un groupe ;
 * - la copie la plus ancienne (probable original) est placée en premier dans chaque groupe,
 *   c'est elle qui est conservée par défaut.
 */
object DuplicatesFinder {

    private const val QUICK_BYTES = 64 * 1024

    fun find(files: List<FileEntry>, onProgress: ((Int) -> Unit)? = null): List<DuplicateGroup> {
        val seen = HashSet<String>()
        val candidates = ArrayList<FileEntry>()
        for (entry in files) {
            if (entry.isDir || entry.hidden || entry.name.startsWith(".")) continue
            val file = File(entry.path)
            if (!file.isFile) continue
            val length = runCatching { file.length() }.getOrDefault(0L)
            if (length <= 0L) continue
            val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            if (!seen.add(canonical)) continue
            val modified = runCatching { file.lastModified() }.getOrDefault(entry.lastModified)
            candidates.add(entry.copy(size = length, lastModified = modified))
        }
        val bySize = candidates.groupBy { it.size }.filterValues { it.size > 1 }
        if (bySize.isEmpty()) return emptyList()

        val groups = ArrayList<DuplicateGroup>()
        val total = bySize.values.sumOf { it.size }
        var done = 0
        for ((size, sameSize) in bySize) {
            val byQuick = HashMap<String, MutableList<FileEntry>>()
            for (entry in sameSize) {
                val quick = quickDigest(File(entry.path), size)
                done++
                if (done % 8 == 0 || done == total) onProgress?.invoke(done * 100 / total.coerceAtLeast(1))
                if (quick == null) continue
                byQuick.getOrPut(quick) { ArrayList() }.add(entry)
            }
            for (quickGroup in byQuick.values) {
                if (quickGroup.size < 2) continue
                val byFull = HashMap<String, MutableList<FileEntry>>()
                for (entry in quickGroup) {
                    val full = fullDigest(File(entry.path), size)
                    if (full == null) continue
                    byFull.getOrPut(full) { ArrayList() }.add(entry)
                }
                for ((hash, duplicates) in byFull) {
                    if (duplicates.size > 1) {
                        val sorted = duplicates.sortedWith(
                            compareBy<FileEntry> { it.lastModified }.thenBy { it.path },
                        )
                        groups.add(DuplicateGroup(hash, size, sorted))
                    }
                }
            }
        }
        return groups.sortedByDescending { it.size * (it.files.size - 1) }
    }

    private fun quickDigest(file: File, size: Long): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(QUICK_BYTES)
                var remaining = QUICK_BYTES
                while (remaining > 0) {
                    val read = input.read(buffer, 0, minOf(remaining, buffer.size))
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                    remaining -= read
                }
            }
            val bytes = digest.digest()
            digestHex(bytes) + ":" + size
        } catch (_: Exception) {
            null
        }
    }

    private fun fullDigest(file: File, expectedSize: Long): String? {
        return try {
            if (runCatching { file.length() }.getOrDefault(-1L) != expectedSize) return null
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            FileInputStream(file).use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                    total += read
                }
            }
            // Fichier tronqué, agrandi ou modifié pendant la lecture : on ne conclut pas.
            if (total != expectedSize) return null
            if (runCatching { file.length() }.getOrDefault(-1L) != expectedSize) return null
            val bytes = digest.digest()
            digestHex(bytes)
        } catch (_: Exception) {
            null
        }
    }

    private fun digestHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(String.format("%02x", b))
        return sb.toString()
    }
}
