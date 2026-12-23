package fr.gestionnaire.fichiers.model

import fr.gestionnaire.fichiers.core.IndexStats

/** Type de fichier utilisé pour les catégories et l'analyse du stockage. */
enum class FileCategory {
    IMAGES,
    VIDEOS,
    AUDIO,
    DOCUMENTS,
    APK,
    ARCHIVES,
    OTHER,
}

/** Catégories affichées sur l'accueil (DOWNLOADS est un filtre sur le dossier Download). */
enum class CategoryKey(val fileCategory: FileCategory?) {
    IMAGES(FileCategory.IMAGES),
    VIDEOS(FileCategory.VIDEOS),
    AUDIO(FileCategory.AUDIO),
    DOCUMENTS(FileCategory.DOCUMENTS),
    DOWNLOADS(null),
    APK(FileCategory.APK),
    ARCHIVES(FileCategory.ARCHIVES),
}

/**
 * Élément de fichier ou de dossier manipulé par l'interface.
 * [path] est le chemin absolu réel, sauf pour les entrées de la corbeille où il sert d'identifiant.
 */
data class FileEntry(
    val path: String,
    val name: String,
    val size: Long,
    val lastModified: Long,
    val isDir: Boolean,
    val category: FileCategory = FileCategory.OTHER,
    val hidden: Boolean = false,
) {
    val extension: String get() = if (isDir) "" else fr.gestionnaire.fichiers.core.FileTypes.extension(name)
}

data class StorageRoot(
    val path: String,
    val label: String,
    val removable: Boolean,
)

data class ScanIndex(
    val entries: List<FileEntry>,
    val files: List<FileEntry>,
    val roots: List<StorageRoot>,
    val createdAt: Long,
) {
    /**
     * Agrégats pré-calculés une fois à la construction (catégories, répartition, top 15,
     * noms normalisés) : un nouvel index étant créé après chaque écriture, ils restent
     * valables pendant toute la durée de vie de celui-ci.
     */
    internal val stats: IndexStats = IndexStats.build(entries, files)
}

enum class SortMode { NAME, DATE, SIZE, TYPE }

/** Presse-papiers interne de l'application (copier / déplacer). */
data class ClipboardState(
    val paths: List<String>,
    val move: Boolean,
)

data class TrashEntry(
    val id: String,
    val name: String,
    val originalPath: String,
    val size: Long,
    val isDir: Boolean,
    val deletedAt: Long,
)

data class ZipEntryInfo(
    val name: String,
    val size: Long,
    val compressedSize: Long,
    val isDir: Boolean,
)

data class DuplicateGroup(
    val hash: String,
    val size: Long,
    val files: List<FileEntry>,
)

data class VolumeInfo(
    val total: Long,
    val free: Long,
    val used: Long,
)
