package fr.gestionnaire.fichiers.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Mise en forme des tailles et des dates (français). */
object Formatters {

    private val SIZE_UNITS = arrayOf("Ko", "Mo", "Go", "To")

    private val DATE_FORMAT = ThreadLocal.withInitial {
        SimpleDateFormat("d MMM yyyy", Locale.FRENCH)
    }

    private val DATE_TIME_FORMAT = ThreadLocal.withInitial {
        SimpleDateFormat("d MMM yyyy 'à' HH:mm", Locale.FRENCH)
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 0) return "0 o"
        if (bytes < 1024) return "$bytes o"
        var value = bytes.toDouble() / 1024.0
        var unit = 0
        while (value >= 1024.0 && unit < SIZE_UNITS.lastIndex) {
            value /= 1024.0
            unit++
        }
        // Un arrondi à 1024 (ex. 1023,7 Ko) doit passer à l'unité supérieure (« 1 Mo »),
        // jamais afficher « 1024 Ko ».
        if (unit < SIZE_UNITS.lastIndex && Math.round(value) >= 1024L) {
            value /= 1024.0
            unit++
        }
        val text = if (value >= 100.0) {
            Math.round(value).toString()
        } else {
            val tenths = Math.round(value * 10.0)
            val whole = tenths / 10L
            val frac = tenths % 10L
            if (frac == 0L) whole.toString() else "$whole,$frac"
        }
        return "$text ${SIZE_UNITS[unit]}"
    }

    fun formatDate(millis: Long): String {
        if (millis <= 0L) return "—"
        return DATE_FORMAT.get()!!.format(Date(millis))
    }

    fun formatDateTime(millis: Long): String {
        if (millis <= 0L) return "—"
        return DATE_TIME_FORMAT.get()!!.format(Date(millis))
    }

    /** « Download › Sous-dossier » ou « Stockage interne » à partir d'un chemin et de sa racine. */
    fun locationLabel(path: String, rootPath: String?, rootLabel: String? = null): String {
        val parent = path.substringBeforeLast('/', "")
        if (parent.isEmpty()) return rootLabel ?: ""
        if (rootPath != null && (parent == rootPath)) return rootLabel ?: parent.substringAfterLast('/')
        if (rootPath != null && parent.startsWith(rootPath + "/")) {
            val rel = parent.substring(rootPath.length + 1)
            return if (rootLabel != null) "$rootLabel › $rel" else rel
        }
        return parent
    }
}
