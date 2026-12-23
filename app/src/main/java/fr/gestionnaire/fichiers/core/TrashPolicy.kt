package fr.gestionnaire.fichiers.core

/** Règles de rétention de la corbeille (30 jours, comme sur One UI). */
object TrashPolicy {
    const val RETENTION_DAYS = 30
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    fun expiresAt(deletedAt: Long): Long = deletedAt + RETENTION_DAYS * DAY_MS

    fun isExpired(deletedAt: Long, now: Long): Boolean = now >= expiresAt(deletedAt)

    fun remainingDays(deletedAt: Long, now: Long): Int {
        val remaining = expiresAt(deletedAt) - now
        if (remaining <= 0L) return 0
        return ((remaining + DAY_MS - 1) / DAY_MS).toInt()
    }
}
