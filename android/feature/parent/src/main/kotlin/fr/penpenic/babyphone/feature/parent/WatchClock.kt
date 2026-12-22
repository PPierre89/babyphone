package fr.penpenic.babyphone.feature.parent

/**
 * Depuis quand la chambre est surveillée sans trou. Pendant une coupure ou une pause de la détection, personne ne sait
 * si bébé est calme : au-delà de [maxGapMs], ce temps ne compte pas et « Calme depuis… » repart de zéro.
 * Une coupure brève ne remet rien à zéro. Appels depuis un seul fil.
 */
internal class WatchClock(private val maxGapMs: Long = 30_000) {
    private var since: Long? = null
    private var blindSince: Long? = null

    /** La chambre n'est plus surveillée depuis [at] (sans effet si c'était déjà le cas). */
    fun blind(at: Long) {
        if (blindSince == null) blindSince = at
    }

    /** Le téléphone bébé vient de confirmer qu'il surveille. @return le début de la surveillance sans trou. */
    fun watching(now: Long): Long {
        val gap = blindSince?.let { now - it } ?: 0
        blindSince = null
        return (since?.takeIf { gap <= maxGapMs } ?: now).also { since = it }
    }
}
