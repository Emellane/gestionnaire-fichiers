package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.core.ListingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

/**
 * État d'un listing d'écran calculé hors du thread UI : un seul calcul par clé et par vol,
 * résultat obsolète ignoré (changement de clé, reset, jeton d'invalidation), publication via
 * post avant notification du listener.
 */
class ListingStateTest {

    private class ManualExecutor : Executor {
        private val tasks = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            tasks.addLast(command)
        }

        val pending: Int get() = tasks.size

        fun runAll() {
            while (tasks.isNotEmpty()) tasks.removeFirst().run()
        }
    }

    private inner class Harness {
        val executor = ManualExecutor()
        var token = 0L
        val posted = ArrayDeque<Runnable>()
        var notifications = 0
        var computations = 0

        val state = ListingState<String, String>(
            io = executor,
            post = { posted.addLast(it) },
            invalidationToken = { token },
        ).also { it.listener = { notifications++ } }

        fun compute(tag: String): String {
            computations++
            return "$tag#$computations"
        }

        fun runPosted() {
            while (posted.isNotEmpty()) posted.removeFirst().run()
        }
    }

    @Test
    fun computesOncePerKeyOnIoThenPublishesBeforeNotifyingListener() {
        val h = Harness()

        assertNull(h.state.get("a") { h.compute("a") })
        assertEquals(1, h.executor.pending)
        assertEquals("Le calcul ne doit pas s'exécuter sur le thread appelant", 0, h.computations)
        assertNull(h.state.peek("a"))

        // Appels répétés pendant le vol : un seul calcul planifié.
        assertNull(h.state.get("a") { h.compute("a") })
        assertEquals(1, h.executor.pending)
        assertEquals(0, h.computations)

        h.executor.runAll()
        assertEquals(1, h.computations)
        assertEquals(1, h.posted.size)
        assertEquals("Le listener n'est appelé qu'après publication", 0, h.notifications)
        assertNull("Rien n'est prêt avant le post", h.state.peek("a"))

        h.runPosted()
        assertEquals(1, h.notifications)
        assertEquals("a#1", h.state.peek("a"))
        assertEquals("a#1", h.state.get("a") { h.compute("a") })
        assertEquals(1, h.computations)
        assertEquals(0, h.executor.pending)
        assertTrue(h.posted.isEmpty())
        assertEquals(1, h.notifications)
    }

    @Test
    fun keyChangeDiscardsObsoleteResultAndKeepsOnlyCurrentKey() {
        val h = Harness()

        // Premier calcul terminé côté IO mais pas encore publié sur le thread principal.
        assertNull(h.state.get("a") { h.compute("a") })
        h.executor.runAll()
        assertEquals(1, h.posted.size)

        // Changement de clé avant publication : le résultat de « a » devient obsolète.
        assertNull(h.state.get("b") { h.compute("b") })
        assertEquals(1, h.executor.pending)
        h.runPosted()
        assertEquals("Le résultat obsolète ne doit pas notifier", 0, h.notifications)
        assertNull(h.state.peek("a"))
        assertNull(h.state.peek("b"))

        // Seule la clé courante est publiée, une seule fois.
        h.executor.runAll()
        assertEquals(2, h.computations)
        h.runPosted()
        assertEquals(1, h.notifications)
        assertEquals("b#2", h.state.peek("b"))
        assertNull(h.state.peek("a"))
        assertEquals("b#2", h.state.get("b") { h.compute("b") })
        assertEquals(2, h.computations)
        assertTrue(h.posted.isEmpty())

        // Revenir sur « a » exige un nouveau calcul (aucun cache périmé conservé).
        assertNull(h.state.get("a") { h.compute("a") })
        assertEquals(1, h.executor.pending)
        h.executor.runAll()
        h.runPosted()
        assertEquals(2, h.notifications)
        assertEquals("a#3", h.state.peek("a"))
    }

    @Test
    fun resetClearsReadyAndInFlightComputations() {
        val h = Harness()
        assertNull(h.state.get("a") { h.compute("a") })
        h.executor.runAll()
        h.runPosted()
        assertEquals("a#1", h.state.peek("a"))
        assertEquals(1, h.notifications)

        // reset efface le résultat prêt : le prochain get relance un calcul.
        h.state.reset()
        assertNull(h.state.peek("a"))
        assertNull(h.state.get("a") { h.compute("a") })
        assertEquals(1, h.executor.pending)
        h.executor.runAll()
        h.runPosted()
        assertEquals(2, h.notifications)
        assertEquals("a#2", h.state.peek("a"))

        // reset pendant un vol : le résultat tardif est ignoré et non notifié.
        assertNull(h.state.get("b") { h.compute("b") })
        assertEquals(1, h.executor.pending)
        h.state.reset()
        h.executor.runAll()
        h.runPosted()
        assertEquals(2, h.notifications)
        assertNull(h.state.peek("b"))
        assertNull(h.state.peek("a"))

        // Un nouveau get après reset planifie bien un nouveau calcul pour la même clé.
        assertNull(h.state.get("b") { h.compute("b") })
        assertEquals(1, h.executor.pending)
        h.executor.runAll()
        assertEquals(4, h.computations)
        h.runPosted()
        assertEquals(3, h.notifications)
        assertEquals("b#4", h.state.peek("b"))
    }

    @Test
    fun computeFailureClearsLoadingAndNotifiesListener() {
        val h = Harness()

        assertNull(h.state.get("boom") { throw IllegalStateException("échec du calcul") })
        assertEquals(1, h.executor.pending)
        assertEquals(0, h.computations)

        h.executor.runAll()
        assertEquals("Un post doit libérer l'état de chargement", 1, h.posted.size)
        assertEquals("Le listener n'est appelé qu'après publication", 0, h.notifications)
        h.runPosted()

        assertEquals("Le listener doit être notifié malgré l'échec", 1, h.notifications)
        assertNull("Aucun résultat ne doit être publié", h.state.peek("boom"))

        // La clé n'est pas restée bloquée : un nouveau get relance bien un calcul.
        assertNull(h.state.get("boom") { h.compute("boom") })
        assertEquals(1, h.executor.pending)
        h.executor.runAll()
        h.runPosted()
        assertEquals(2, h.notifications)
        assertEquals("boom#1", h.state.peek("boom"))
    }

    @Test
    fun changedInvalidationTokenClearsReadyAndReschedules() {
        val h = Harness()
        assertNull(h.state.get("a") { h.compute("a") })
        h.executor.runAll()
        h.runPosted()
        assertEquals("a#1", h.state.peek("a"))

        // Jeton modifié : peek efface le prêt sans déclencher de calcul.
        h.token = 1L
        assertNull(h.state.peek("a"))
        assertEquals(0, h.executor.pending)
        assertEquals("peek ne doit pas lancer de calcul", 1, h.computations)

        // Le get suivant replanifie un calcul et publie le nouveau résultat.
        assertNull(h.state.get("a") { h.compute("a") })
        assertEquals(1, h.executor.pending)
        h.executor.runAll()
        h.runPosted()
        assertEquals(2, h.notifications)
        assertEquals("a#2", h.state.peek("a"))
        assertEquals("Même jeton : pas de nouveau calcul", 0, h.executor.pending)

        // Jeton modifié pendant un vol : le résultat tardif est ignoré sans notification.
        h.token = 2L
        assertNull(h.state.get("a") { h.compute("a") })
        assertEquals(1, h.executor.pending)
        h.token = 3L
        h.executor.runAll()
        h.runPosted()
        assertEquals(2, h.notifications)
        assertNull(h.state.peek("a"))

        // Le get suivant replanifie sur le jeton courant.
        assertNull(h.state.get("a") { h.compute("a") })
        assertEquals(1, h.executor.pending)
        h.executor.runAll()
        h.runPosted()
        assertEquals(3, h.notifications)
        assertEquals("a#4", h.state.peek("a"))
    }
}
