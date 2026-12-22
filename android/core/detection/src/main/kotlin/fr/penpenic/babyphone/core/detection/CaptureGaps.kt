package fr.penpenic.babyphone.core.detection

/**
 * Repère le son perdu en route : un micro donne exactement une seconde de son par seconde. S'il en manque plus de
 * [toleranceMs] par rapport à l'horloge, des trames ont été perdues (téléphone surchargé, enregistreur recréé).
 */
class CaptureGaps(private val toleranceMs: Double = 300.0) {
    private var source: Any? = null
    private var startedAt = 0L
    private var receivedMs = 0.0
    private var usualDelayMs = 0.0

    /**
     * Trame de [samples] échantillons reçue à [nowMs] (horloge monotone) de [source].
     * @return `true` si du son a été perdu juste avant, ou si la source vient de changer.
     */
    @Synchronized
    fun onFrame(source: Any, samples: Int, sampleRateHz: Int, nowMs: Long): Boolean {
        val frameMs = samples * 1_000.0 / sampleRateHz
        if (source != this.source) {
            val first = this.source == null
            restart(source, nowMs, frameMs)
            return !first
        }
        receivedMs += frameMs
        val delay = nowMs - startedAt - receivedMs
        if (delay > usualDelayMs + toleranceMs) {
            restart(source, nowMs, frameMs)
            return true
        }
        // Suit les plus faibles retards, et l'écart d'horloge entre le micro et le téléphone.
        usualDelayMs = minOf(delay, usualDelayMs + frameMs * CLOCK_DRIFT)
        return false
    }

    private fun restart(source: Any, nowMs: Long, frameMs: Double) {
        this.source = source
        startedAt = nowMs - frameMs.toLong()
        receivedMs = frameMs
        usualDelayMs = 0.0
    }

    private companion object {
        /** Dérive admise : 1 ms par seconde, bien plus qu'un quartz de téléphone. */
        const val CLOCK_DRIFT = 0.001
    }
}
