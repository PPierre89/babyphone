package fr.penpenic.babyphone.feature.parent

/**
 * Report des alertes de la chambre (pleurs, bruit, mouvement) : le parent est levé, ou s'en occupe déjà. Ce téléphone
 * ne sonne plus pendant 10 min ; si bébé pleure encore après, l'alerte suivante sonne comme d'habitude.
 *
 * Seules ces alertes se taisent. Une panne (téléphone bébé injoignable, micro coupé, écoute arrêtée) sonne quand même :
 * le parent croirait la chambre surveillée. Horloge monotone, appels depuis un seul fil. Rien n'est enregistré : si
 * Android relance l'écoute, les alertes sonnent.
 */
internal class AlertSnooze {
    private var until: Long? = null

    fun start(now: Long) {
        until = now + DURATION_MS
    }

    fun cancel() {
        until = null
    }

    fun active(now: Long): Boolean = until?.let { now < it } == true

    companion object {
        const val DURATION_MS = 10 * 60_000L
    }
}
