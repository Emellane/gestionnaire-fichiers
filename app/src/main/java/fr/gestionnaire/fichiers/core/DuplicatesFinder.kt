package fr.gestionnaire.fichiers.core

import fr.gestionnaire.fichiers.model.DuplicateGroup
import fr.gestionnaire.fichiers.model.FileEntry
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/**
 * Détection des doublons : regroupement par taille réelle, empreinte rapide des 64 premiers Kio,
 * puis empreinte SHA-256 complète pour confirmer.
 *
 * Les fichiers de taille ≤ 64 Kio sont hachés en une seule passe : leur empreinte rapide couvre
 * tout leur contenu et sert directement de SHA-256 complet. Au-delà, l'empreinte rapide n'est
 * qu'un filtre et seuls les fichiers partageant la même empreinte sont relus en entier.
 *
 * Sécurité :
 * - un même fichier n'est jamais compté deux fois (déduplication par chemin canonique) ;
 * - la taille réelle est relue sur le disque en une seule lecture d'attributs (l'index en
 *   mémoire peut être périmé) ;
 * - un fichier modifié, tronqué ou agrandi pendant sa lecture est écarté (taille et date de
 *   modification comparées après lecture) ;
 * - seuls des contenus strictement identiques (SHA-256 complet) forment un groupe ;
 * - la copie la plus ancienne (probable original) est placée en premier dans chaque groupe,
 *   c'est elle qui est conservée par défaut.
 */
object DuplicatesFinder {

    private const val QUICK_BYTES = 64 * 1024
    private const val FULL_BUFFER_BYTES = 128 * 1024
    private const val HEX_DIGITS = "0123456789abcdef"

    private class Candidate(
        val entry: FileEntry,
        val file: File,
        val size: Long,
        val modified: Long,
    )

    fun find(files: List<FileEntry>, onProgress: ((Int) -> Unit)? = null): List<DuplicateGroup> {
        val candidates = ArrayList<Candidate>()
        val countBySize = HashMap<Long, Int>()
        for (entry in files) {
            if (entry.isDir || entry.hidden || entry.name.startsWith(".")) continue
            val file = File(entry.path)
            val attrs = attributesOf(file) ?: continue
            if (!attrs.isRegularFile) continue
            val length = attrs.size()
            if (length <= 0L) continue
            val modified = attrs.lastModifiedTime().toMillis()
            candidates.add(Candidate(entry.copy(size = length, lastModified = modified), file, length, modified))
            countBySize[length] = (countBySize[length] ?: 0) + 1
        }

        // Déduplication par chemin canonique, résolue seulement pour les tailles en double :
        // un fichier de taille unique ne peut former aucun groupe.
        val bySize = LinkedHashMap<Long, MutableList<Candidate>>()
        val seen = HashSet<String>()
        for (candidate in candidates) {
            if ((countBySize[candidate.size] ?: 0) < 2) continue
            val canonical = canonicalPath(candidate.file)
            if (!seen.add(canonical)) continue
            bySize.getOrPut(candidate.size) { ArrayList() }.add(candidate)
        }
        val sizeGroups = bySize.filterValues { it.size > 1 }
        if (sizeGroups.isEmpty()) {
            onProgress?.invoke(100)
            return emptyList()
        }

        val digest = MessageDigest.getInstance("SHA-256")
        val groups = ArrayList<DuplicateGroup>()
        val total = sizeGroups.values.sumOf { it.size }
        val quickBuffer = ByteArray(QUICK_BYTES)
        var doneQuick = 0
        // Phase 1 (0 → 50 %) : empreintes rapides ; phase 2 (50 → 100 %) : SHA-256 complets.
        val pendingFull = ArrayList<Pair<Long, List<Candidate>>>()
        var fullTotal = 0
        for ((size, sameSize) in sizeGroups) {
            val byQuick = HashMap<String, MutableList<Candidate>>()
            for (candidate in sameSize) {
                val quick = quickDigest(candidate, quickBuffer, digest)
                doneQuick++
                if (doneQuick % 8 == 0 || doneQuick == total) onProgress?.invoke(doneQuick * 50 / total)
                if (quick == null) continue
                byQuick.getOrPut(quick) { ArrayList() }.add(candidate)
            }
            if (size <= QUICK_BYTES) {
                // Le contenu entier a été haché : l'empreinte rapide est le SHA-256 complet.
                for ((hash, duplicates) in byQuick) {
                    if (duplicates.size > 1) addGroup(groups, hash, size, duplicates)
                }
            } else {
                for (quickGroup in byQuick.values) {
                    if (quickGroup.size < 2) continue
                    pendingFull.add(size to quickGroup)
                    fullTotal += quickGroup.size
                }
            }
        }

        if (pendingFull.isNotEmpty()) {
            val buffer = ByteArray(FULL_BUFFER_BYTES)
            var doneFull = 0
            for ((size, quickGroup) in pendingFull) {
                val byFull = HashMap<String, MutableList<Candidate>>()
                for (candidate in quickGroup) {
                    val full = fullDigest(candidate, buffer, digest)
                    doneFull++
                    if (doneFull % 4 == 0 || doneFull == fullTotal) {
                        onProgress?.invoke(50 + doneFull * 50 / fullTotal)
                    }
                    if (full == null) continue
                    byFull.getOrPut(full) { ArrayList() }.add(candidate)
                }
                for ((hash, duplicates) in byFull) {
                    if (duplicates.size > 1) addGroup(groups, hash, size, duplicates)
                }
            }
        } else {
            // Aucun gros fichier à confirmer : les empreintes rapides faisaient office de hash complet.
            onProgress?.invoke(100)
        }
        return groups.sortedByDescending { it.size * (it.files.size - 1) }
    }

    private fun addGroup(
        groups: MutableList<DuplicateGroup>,
        hash: String,
        size: Long,
        duplicates: List<Candidate>,
    ) {
        val sorted = duplicates.map { it.entry }.sortedWith(
            compareBy<FileEntry> { it.lastModified }.thenBy { it.path },
        )
        groups.add(DuplicateGroup(hash, size, sorted))
    }

    /**
     * Empreinte rapide des premiers Kio (tout le contenu si le fichier tient dans [QUICK_BYTES]).
     * Renvoie null si le fichier a changé pendant la lecture ou n'a pas fourni le nombre d'octets
     * attendu.
     */
    private fun quickDigest(candidate: Candidate, buffer: ByteArray, digest: MessageDigest): String? {
        return try {
            val limit = minOf(candidate.size, QUICK_BYTES.toLong()).toInt()
            digest.reset()
            var bytesRead = 0
            FileInputStream(candidate.file).use { input ->
                var remaining = limit
                while (remaining > 0) {
                    val read = input.read(buffer, 0, remaining)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                    remaining -= read
                    bytesRead += read
                }
            }
            if (bytesRead != limit) return null
            if (!unchanged(candidate)) return null
            digestHex(digest.digest())
        } catch (_: Exception) {
            null
        }
    }

    private fun fullDigest(candidate: Candidate, buffer: ByteArray, digest: MessageDigest): String? {
        return try {
            digest.reset()
            var total = 0L
            FileInputStream(candidate.file).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    // Fichier agrandi pendant la lecture : inutile de continuer.
                    if (total > candidate.size) return null
                    digest.update(buffer, 0, read)
                }
            }
            // Fichier tronqué, agrandi ou modifié pendant la lecture : on ne conclut pas.
            if (total != candidate.size) return null
            if (!unchanged(candidate)) return null
            digestHex(digest.digest())
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Relit les attributs après lecture : la taille et la date de modification doivent être
     * identiques à celles relevées au recensement, sinon le fichier est écarté.
     */
    private fun unchanged(candidate: Candidate): Boolean {
        val attrs = attributesOf(candidate.file) ?: return false
        return attrs.isRegularFile &&
            attrs.size() == candidate.size &&
            attrs.lastModifiedTime().toMillis() == candidate.modified
    }

    /** Attributs d'une entrée en suivant les liens symboliques, ou null si elle est absente/illisible. */
    private fun attributesOf(file: File): BasicFileAttributes? = try {
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
    } catch (_: Exception) {
        null
    }

    private fun canonicalPath(file: File): String = try {
        file.canonicalPath
    } catch (_: Exception) {
        file.absolutePath
    }

    internal fun digestHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        var i = 0
        for (b in bytes) {
            val value = b.toInt() and 0xFF
            out[i++] = HEX_DIGITS[value ushr 4]
            out[i++] = HEX_DIGITS[value and 0x0F]
        }
        return String(out)
    }
}
