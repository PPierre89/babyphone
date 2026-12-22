package fr.penpenic.babyphone.feature.parent

/**
 * Quand faire sonner une panne qui dure (téléphone bébé injoignable, micro coupé). Tant que personne n'a répondu :
 * toutes les 30 s pendant 5 min, puis toutes les 2 min. Après « J'ai vu » : un rappel toutes les 10 min, car le parent
 * a pu se rendormir et la chambre n'est toujours pas surveillée. Horloge monotone, appels depuis un seul fil.
 */
internal class OutageAlarm {
    private var startedAt: Long? = null
    private var lastRing = 0L

    var seen = false
        private set

    /** La panne est là à [now]. @return faut-il sonner maintenant ? */
    fun shouldRing(now: Long): Boolean {
        val start = startedAt ?: now.also {
            startedAt = it
            lastRing = it - RING_MS
        }
        val every = when {
            seen -> REMINDER_MS
            now - start < INSIST_MS -> RING_MS
            else -> SLOW_RING_MS
        }
        if (now - lastRing < every) return false
        lastRing = now
        return true
    }

    /** « J'ai vu » : le rappel est compté à partir de là. Sans effet s'il n'y a pas de panne. */
    fun acknowledge(now: Long) {
        if (startedAt == null) return
        seen = true
        lastRing = now
    }

    fun over() {
        startedAt = null
        seen = false
    }

    companion object {
        /** Un peu moins de 30 s : l'état du téléphone bébé, qui sert de tic, arrive à quelques millisecondes près. */
        const val RING_MS = 28_000L
        const val INSIST_MS = 300_000L
        const val SLOW_RING_MS = 120_000L
        const val REMINDER_MS = 600_000L
    }
}
