package fr.gestionnaire.fichiers.core

import fr.gestionnaire.fichiers.model.FileCategory
import java.util.Locale

/**
 * Classification des fichiers par extension et types MIME.
 * Fonctions pures (aucune dépendance Android) pour être testables sur la JVM.
 */
object FileTypes {

    private val IMAGE_EXT = hashSetOf(
        "jpg", "jpeg", "png", "gif", "bmp", "webp", "heic", "heif", "avif", "svg",
        "dng", "cr2", "nef", "arw", "orf", "rw2", "tif", "tiff", "ico",
    )
    private val VIDEO_EXT = hashSetOf(
        "mp4", "mkv", "avi", "mov", "wmv", "flv", "3gp", "webm", "m4v", "mpg", "mpeg",
        "ts", "m2ts", "mts", "ogv", "3g2", "asf", "vob", "rm", "rmvb",
    )
    private val AUDIO_EXT = hashSetOf(
        "mp3", "wav", "flac", "aac", "ogg", "m4a", "wma", "opus", "amr", "mid", "midi",
        "aiff", "aif", "mka", "oga", "m3u", "m3u8", "pls",
    )
    private val DOCUMENT_EXT = hashSetOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "ods",
        "odp", "csv", "md", "markdown", "log", "epub", "mobi", "azw3", "json", "xml",
        "html", "htm", "srt", "vtt", "tex", "pages", "numbers", "key", "xps", "oxps",
    )
    private val APK_EXT = hashSetOf("apk", "apks", "xapk", "apkm")
    private val ARCHIVE_EXT = hashSetOf(
        "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz", "zst",
        "iso", "img", "cab", "lz", "lzma", "jar",
    )

    private val MIME: Map<String, String> = mapOf(
        // Images
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png",
        "gif" to "image/gif", "bmp" to "image/bmp", "webp" to "image/webp",
        "heic" to "image/heic", "heif" to "image/heif", "avif" to "image/avif",
        "svg" to "image/svg+xml", "tif" to "image/tiff", "tiff" to "image/tiff",
        "ico" to "image/x-icon", "dng" to "image/x-adobe-dng",
        // Vidéos
        "mp4" to "video/mp4", "m4v" to "video/mp4", "mkv" to "video/x-matroska",
        "avi" to "video/x-msvideo", "mov" to "video/quicktime", "wmv" to "video/x-ms-wmv",
        "flv" to "video/x-flv", "webm" to "video/webm", "3gp" to "video/3gpp",
        "3g2" to "video/3gpp2", "mpg" to "video/mpeg", "mpeg" to "video/mpeg",
        "ts" to "video/mp2t", "m2ts" to "video/mp2t", "ogv" to "video/ogg",
        // Audio
        "mp3" to "audio/mpeg", "wav" to "audio/wav", "flac" to "audio/flac",
        "aac" to "audio/aac", "ogg" to "audio/ogg", "oga" to "audio/ogg",
        "opus" to "audio/ogg", "m4a" to "audio/mp4", "wma" to "audio/x-ms-wma",
        "amr" to "audio/amr", "mid" to "audio/midi", "midi" to "audio/midi",
        "aiff" to "audio/aiff", "aif" to "audio/aiff",
        // Documents
        "pdf" to "application/pdf", "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "txt" to "text/plain", "log" to "text/plain", "md" to "text/markdown",
        "markdown" to "text/markdown", "csv" to "text/csv", "rtf" to "application/rtf",
        "odt" to "application/vnd.oasis.opendocument.text",
        "ods" to "application/vnd.oasis.opendocument.spreadsheet",
        "odp" to "application/vnd.oasis.opendocument.presentation",
        "epub" to "application/epub+zip", "json" to "application/json",
        "xml" to "text/xml", "html" to "text/html", "htm" to "text/html",
        "srt" to "application/x-subrip", "vtt" to "text/vtt",
        // Applications
        "apk" to "application/vnd.android.package-archive",
        "apks" to "application/vnd.android.package-archive",
        "xapk" to "application/octet-stream",
        // Archives
        "zip" to "application/zip", "rar" to "application/vnd.rar",
        "7z" to "application/x-7z-compressed", "tar" to "application/x-tar",
        "gz" to "application/gzip", "tgz" to "application/gzip",
        "bz2" to "application/x-bzip2", "xz" to "application/x-xz",
        "iso" to "application/x-iso9660-image",
    )

    fun extension(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot >= name.length - 1) return ""
        return name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun categoryFor(name: String, isDir: Boolean = false): FileCategory {
        if (isDir) return FileCategory.OTHER
        val ext = extension(name)
        return when {
            ext in IMAGE_EXT -> FileCategory.IMAGES
            ext in VIDEO_EXT -> FileCategory.VIDEOS
            ext in AUDIO_EXT -> FileCategory.AUDIO
            ext in DOCUMENT_EXT -> FileCategory.DOCUMENTS
            ext in APK_EXT -> FileCategory.APK
            ext in ARCHIVE_EXT -> FileCategory.ARCHIVES
            else -> FileCategory.OTHER
        }
    }

    fun mimeFor(name: String, isDir: Boolean = false): String {
        if (isDir) return "inode/directory"
        return MIME[extension(name)] ?: "application/octet-stream"
    }

    fun isZip(name: String): Boolean = extension(name) == "zip"

    fun isExtractable(name: String): Boolean = isZip(name)

    fun isApk(name: String): Boolean = extension(name) in APK_EXT

    /** Vrai si le fichier se trouve dans le dossier Download / Downloads du stockage. */
    fun isInDownloadsDir(path: String): Boolean {
        val p = path.replace('\\', '/').lowercase(Locale.ROOT)
        return p.contains("/download/") || p.contains("/downloads/")
    }
}
