package fr.gestionnaire.fichiers.core

import java.util.concurrent.Executor

/**
 * État d'un listing d'écran (dossier ou catégorie) calculé hors du thread UI.
 *
 * [get] renvoie immédiatement la valeur prête pour la clé demandée ; sinon il planifie un seul
 * calcul sur [io] pour cette clé et renvoie null (état « chargement »). Le résultat est ensuite
 * publié via [post] et [listener] est appelé sur le thread de [post] quand il devient
 * disponible. Un calcul obsolète (autre clé, [reset] ou jeton d'invalidation modifié) est
 * ignoré. Toutes les méthodes autres que le calcul sur [io] s'appellent sur le thread de [post].
 */
class ListingState<K : Any, V : Any>(
    private val io: Executor,
    private val post: (Runnable) -> Unit,
    private val invalidationToken: () -> Long = { 0L },
) {
    private var requestId = 0
    private var lastToken: Long? = null
    private var readyKey: K? = null
    private var readyValue: V? = null
    private var loadingKey: K? = null

    /** Appelé sur le thread de [post] après la publication d'un résultat. */
    @Volatile
    var listener: (() -> Unit)? = null

    /**
     * Valeur prête pour [key], ou null pendant que [compute] s'exécute sur [io].
     * [compute] n'est planifié qu'une fois par clé et ne doit pas lever d'exception.
     */
    fun get(key: K, compute: () -> V): V? {
        syncToken()
        if (readyKey == key) return readyValue
        if (loadingKey == key) return null
        requestId++
        loadingKey = key
        readyKey = null
        readyValue = null
        val request = requestId
        io.execute {
            val value: V? = try {
                compute()
            } catch (_: Exception) {
                // Un calcul en échec ne doit pas laisser l'écran bloqué sur « Chargement… » :
                // on libère la clé et on notifie comme pour un résultat disponible.
                null
            }
            post(
                Runnable {
                    syncToken()
                    if (request == requestId) {
                        loadingKey = null
                        if (value != null) {
                            readyKey = key
                            readyValue = value
                        }
                        listener?.invoke()
                    }
                },
            )
        }
        return null
    }

    /** Valeur prête pour [key] sans déclencher de calcul. */
    fun peek(key: K): V? {
        syncToken()
        return if (readyKey == key) readyValue else null
    }

    /** Oublie le résultat prêt et ignore les calculs en cours (nouvel écran, actualisation). */
    fun reset() {
        requestId++
        loadingKey = null
        readyKey = null
        readyValue = null
    }

    private fun syncToken() {
        val token = invalidationToken()
        if (token != lastToken) {
            lastToken = token
            reset()
        }
    }
}
