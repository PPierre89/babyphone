package fr.penpenic.babyphone.feature.parent

import fr.penpenic.babyphone.core.network.AlertPayload

/**
 * Reconnaît une alerte déjà signalée (même nature, même heure d'émission), par exemple reçue une seconde fois
 * en changeant de chemin (Wi-Fi, NAS).
 *
 * On ne compare pas l'heure à celle de la dernière alerte : l'horloge du téléphone bébé peut reculer
 * (mise à l'heure automatique, redémarrage), et toutes les alertes suivantes étaient alors ignorées en silence.
 * Appels depuis un seul fil.
 */
internal class AlertDeduplicator(private val capacity: Int = 64) {
    private val seen = LinkedHashSet<String>()

    /** @return `true` la première fois qu'on voit cette alerte. */
    fun isNew(alert: AlertPayload): Boolean {
        val key = "${alert.kind}@${alert.at}"
        if (!seen.add(key)) return false
        if (seen.size > capacity) seen.remove(seen.first())
        return true
    }
}
