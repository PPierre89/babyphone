package fr.penpenic.babyphone.core.ui

import androidx.compose.runtime.Immutable

/**
 * Niveau sonore de la chambre et son historique récent, pour l'indicateur de bruit.
 *
 * @param db dernier niveau (dBFS).
 * @param thresholdDbfs seuil de détection courant, ou null s'il n'est pas connu.
 * @param history niveaux successifs (dBFS), du plus ancien au plus récent.
 * @param atMillis heure de la dernière mesure, 0 si aucune.
 */
@Immutable
data class SoundLevel(
    val db: Double = SILENCE,
    val thresholdDbfs: Double? = null,
    val history: List<Float> = emptyList(),
    val atMillis: Long = 0,
) {
    /** Ajoute une mesure ; l'historique garde les [maxPoints] dernières. */
    fun plus(db: Double, thresholdDbfs: Double?, nowMillis: Long, maxPoints: Int = HISTORY_POINTS): SoundLevel =
        SoundLevel(db, thresholdDbfs, (history + db.toFloat()).takeLast(maxPoints), nowMillis)

    /** Pas de mesure récente : la liaison est coupée ou le téléphone bébé n'envoie pas de niveau. */
    fun isStale(nowMillis: Long, maxAgeMillis: Long = 3_000): Boolean = atMillis == 0L || nowMillis - atMillis > maxAgeMillis

    /** Classement grossier pour le texte affiché à côté de la jauge. */
    val loudness: Loudness
        get() {
            val threshold = thresholdDbfs ?: return Loudness.QUIET
            return when {
                db >= threshold + LOUD_MARGIN -> Loudness.LOUD
                db >= threshold -> Loudness.NOISE
                db >= threshold - SOFT_MARGIN -> Loudness.SOFT
                else -> Loudness.QUIET
            }
        }

    enum class Loudness { QUIET, SOFT, NOISE, LOUD }

    companion object {
        const val SILENCE = -120.0

        /** Une mesure toutes les 400 ms : 150 points font une minute. */
        const val HISTORY_POINTS = 150
        const val INTERVAL_MS = 400L

        /** Bornes de l'échelle affichée (dBFS). */
        const val SCALE_MIN = -80.0
        const val SCALE_MAX = -10.0

        private const val LOUD_MARGIN = 12.0
        private const val SOFT_MARGIN = 6.0

        /** Position (0..1) d'un niveau sur l'échelle affichée. */
        fun fraction(db: Double): Float = ((db - SCALE_MIN) / (SCALE_MAX - SCALE_MIN)).toFloat().coerceIn(0f, 1f)
    }
}
