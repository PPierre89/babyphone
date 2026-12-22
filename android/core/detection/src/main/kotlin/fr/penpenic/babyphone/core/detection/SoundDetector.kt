package fr.penpenic.babyphone.core.detection

import kotlin.math.sqrt

/** Ce que le téléphone bébé a entendu. */
enum class SoundKind {
    /** Son tonal à la hauteur d'une voix de nourrisson (250 à 750 Hz), soutenu : pleurs probables. */
    CRY,

    /** Bruit soutenu d'une autre nature (choc, voix d'adulte, porte…). */
    NOISE,
}

data class Detection(val kind: SoundKind, val levelDbfs: Double, val cryRatio: Double)

/**
 * Détection en deux étages, sans réseau ni modèle à télécharger :
 *
 * 1. **Niveau, relatif au bruit de fond** : fenêtres de 40 ms. Le bruit de fond est le 20e centile
 *    des niveaux de la dernière minute ; une fenêtre est « bruyante » si elle le dépasse de [marginDb]
 *    (12 dB par défaut). Un seuil relatif marche quel que soit le micro du téléphone, alors qu'un
 *    seuil fixe en dBFS dépend trop de son gain. Le seuil reste entre [MIN_THRESHOLD] et [MAX_THRESHOLD].
 *    On continue si au moins [loudFraction] des fenêtres des [historyMs] dernières millisecondes
 *    sont bruyantes : les inspirations entre deux cris ne remettent pas le compteur à zéro.
 *    Pendant des pleurs, le bruit de fond ne peut que baisser : des pleurs presque ininterrompus deviendraient
 *    sinon leur propre bruit de fond, et les alertes s'arrêteraient au bout de 30 s. Ce gel tient [floorHoldMs]
 *    après chaque détection de pleurs, et au plus [maxHoldMs] d'affilée (un son aigu permanent finit par être appris).
 * 2. **Hauteur** : sur les fenêtres bruyantes, autocorrélation normalisée pour trouver la fréquence
 *    fondamentale. Les pleurs d'un nourrisson sont nettement voisés entre 250 et 900 Hz (un adulte
 *    parle plutôt entre 85 et 255 Hz, un choc ou un souffle n'a pas de hauteur nette).
 *
 * Pendant une berceuse, le son que ce téléphone joue ([playback]) est d'abord retiré par [PlaybackFilter] ; les mêmes
 * étages jugent ce qui reste.
 *
 * Le calcul de hauteur n'a lieu que sur les fenêtres bruyantes : quasiment rien la nuit au calme.
 * Pas de dépendance Android : testable sur la JVM. Appels depuis un seul fil, ou synchronisés.
 */
class SoundDetector(
    @Volatile var marginDb: Double = 12.0,
    private val historyMs: Int = 3_000,
    private val loudFraction: Double = 0.35,
    private val cryFraction: Double = 0.3,
    private val cooldownMs: Long = 30_000,
    floorWindowMs: Int = 60_000,
    private val floorHoldMs: Long = 60_000,
    private val maxHoldMs: Long = 30 * 60_000,
) {
    private val windows = ArrayDeque<Pair<Boolean, Boolean>>() // (bruyante, voisée dans la bande des pleurs)
    private var buffer = DoubleArray(0)
    private var filled = 0
    private var rate = 0
    private var msSinceTrigger = Long.MAX_VALUE / 2

    // Épisode de pleurs en cours : temps depuis la dernière détection de pleurs, et depuis la première.
    private var msSinceCry = Long.MAX_VALUE / 2
    private var cryEpisodeMs = 0L

    // Bruit de fond : histogramme des niveaux (1 dB par case) sur une fenêtre glissante.
    private val ring = IntArray(floorWindowMs / WINDOW_MS)
    private var ringPos = 0
    private var ringCount = 0
    private val histogram = IntArray(HISTOGRAM_BINS)

    /** Mis en pause (un parent parle) : rien n'est analysé. */
    @Volatile
    var paused: Boolean = false

    private val filter = PlaybackFilter()

    /** Pendant une berceuse : la détection ne peut encore rien garantir (réglage en cours, ou son trop fort). */
    @Volatile
    private var blindedByPlayback = false

    /** Aucune alerte de pleurs ne peut arriver en ce moment. */
    val blind: Boolean get() = paused || blindedByPlayback

    /** Niveau de la berceuse au micro (dBFS), ou `null` s'il n'y en a pas. */
    @Volatile
    private var playbackDbfs: Double? = null

    /** Bruit de fond estimé (dBFS), pour l'affichage. */
    @Volatile
    var noiseFloorDbfs: Double = MIN_THRESHOLD - 12
        private set

    /** Seuil courant (dBFS) au-delà duquel une fenêtre compte comme bruyante. */
    val thresholdDbfs: Double
        get() = (noiseFloorDbfs + marginDb).coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)

    /** Seuil à afficher en face du niveau du micro : pendant une berceuse, il passe au-dessus d'elle. */
    val shownThresholdDbfs: Double
        get() = maxOf(thresholdDbfs, minOf(playbackDbfs?.plus(playbackMarginDb) ?: MIN_THRESHOLD, MAX_THRESHOLD))

    /** La berceuse est connue bande par bande : l'écart exigé peut être un peu plus petit qu'avec un niveau global. */
    private val playbackMarginDb: Double get() = maxOf(MIN_PLAYBACK_MARGIN, marginDb - 3)

    /**
     * Analyse une trame PCM 16 bits mono, de n'importe quelle durée et fréquence d'échantillonnage
     * (capture locale à 16 kHz, capture WebRTC à 48 kHz pendant une écoute).
     */
    @Synchronized
    fun process(frame: ShortArray, sampleRateHz: Int): Detection? {
        if (paused || frame.isEmpty()) return null
        val factor = decimation(sampleRateHz)
        val effectiveRate = sampleRateHz / factor
        if (effectiveRate != rate) reset(effectiveRate)

        var result: Detection? = null
        var i = 0
        while (i + factor <= frame.size) {
            var sum = 0.0
            for (k in 0 until factor) sum += frame[i + k]
            buffer[filled++] = sum / factor / 32_768.0
            i += factor
            if (filled == buffer.size) {
                result = onWindow() ?: result
                filled = 0
            }
        }
        return result
    }

    /**
     * Son que ce téléphone s'apprête à jouer (berceuse) : à appeler pour chaque trame, au moment où elle est envoyée
     * au haut-parleur. Peut venir d'un autre fil que [process].
     */
    @Synchronized
    fun playback(frame: ShortArray, sampleRateHz: Int) = filter.reference(frame, sampleRateHz, noiseFloorDbfs)

    /** Le volume ou le haut-parleur a changé pendant la berceuse : ce que le micro en capte est à réapprendre. */
    @Synchronized
    fun playbackChanged() = filter.forget()

    /** Le micro a changé de source, ou des trames ont été perdues : la berceuse n'est plus calée sur le micro. */
    @Synchronized
    fun captureInterrupted() = filter.resync()

    /** Oublie l'historique récent (un parent a fini de parler) ; le bruit de fond appris est conservé. */
    @Synchronized
    fun reset() {
        windows.clear()
        filled = 0
        msSinceTrigger = Long.MAX_VALUE / 2
        filter.resync()
    }

    private fun reset(effectiveRate: Int) {
        rate = effectiveRate
        buffer = DoubleArray(effectiveRate * WINDOW_MS / 1000)
        filled = 0
        windows.clear()
    }

    private fun onWindow(): Detection? {
        msSinceTrigger += WINDOW_MS
        msSinceCry += WINDOW_MS
        cryEpisodeMs = if (msSinceCry <= floorHoldMs) cryEpisodeMs + WINDOW_MS else 0
        var level = dbfs(buffer)
        val loud: Boolean
        val cry: Boolean
        val residual = if (filter.active) filter.analyse(buffer, rate, playbackMarginDb, crying = isCrying()) else null
        blindedByPlayback = residual?.state == PlaybackFilter.State.LEARNING || residual?.state == PlaybackFilter.State.MASKED
        if (blindedByPlayback) {
            playbackDbfs = filter.echoDbfs
            windows.clear()
            return null
        }
        if (residual == null || residual.state == PlaybackFilter.State.INAUDIBLE) {
            playbackDbfs = null
            learnFloor(level)
            if (ringCount < WARM_UP_WINDOWS) return null
            loud = level >= thresholdDbfs
            cry = loud && isCryPitch(buffer, rate)
        } else {
            // Le bruit de fond de la pièce reste celui d'avant la berceuse.
            playbackDbfs = filter.echoDbfs
            level = residual.levelDbfs
            loud = level >= thresholdDbfs
            cry = loud && residual.f0 != null && residual.f0 in MIN_F0..MAX_F0
        }
        windows.addLast(loud to cry)
        val maxWindows = historyMs / WINDOW_MS
        while (windows.size > maxWindows) windows.removeFirst()
        if (windows.size < maxWindows || msSinceTrigger < cooldownMs) return null

        val loudCount = windows.count { it.first }
        if (loudCount < loudFraction * maxWindows) return null
        val cryRatio = windows.count { it.second }.toDouble() / loudCount
        val kind = if (cryRatio >= cryFraction) SoundKind.CRY else SoundKind.NOISE
        // Berceuse à peine audible qui vient de commencer : ce « bruit » est sans doute elle, le temps que le fond s'ajuste.
        if (kind == SoundKind.NOISE && residual?.state == PlaybackFilter.State.INAUDIBLE && filter.justStarted) return null
        // Pendant des pleurs déjà signalés, pas de nouveau doute : le réglage reprendrait sur les pleurs eux-mêmes.
        if (residual?.state == PlaybackFilter.State.READY && !isCrying() && !filter.confirm()) {
            windows.clear()
            return null
        }
        msSinceTrigger = 0
        windows.clear()
        if (kind == SoundKind.CRY) msSinceCry = 0
        return Detection(kind, level, cryRatio)
    }

    /** Épisode de pleurs en cours : ce qui est appris ne doit pas monter (voir la description de la classe). */
    private fun isCrying() = msSinceCry <= floorHoldMs && cryEpisodeMs <= maxHoldMs

    /**
     * 20e centile des niveaux de la fenêtre glissante. Des pleurs entrecoupés de silences le déplacent peu ; pour
     * les autres (cris longs, inspirations bruyantes, écho de la pièce), il ne monte pas pendant l'épisode.
     */
    private fun learnFloor(level: Double) {
        val bin = (level + 120).toInt().coerceIn(0, HISTOGRAM_BINS - 1)
        if (ringCount == ring.size) histogram[ring[ringPos]]-- else ringCount++
        ring[ringPos] = bin
        histogram[bin]++
        ringPos = (ringPos + 1) % ring.size
        val target = maxOf(1, ringCount / 5)
        var seen = 0
        for (b in histogram.indices) {
            seen += histogram[b]
            if (seen >= target) {
                val floor = b - 120.0
                if (!isCrying() || floor < noiseFloorDbfs) noiseFloorDbfs = floor
                return
            }
        }
    }

    companion object {
        /** Seuil jamais plus bas : évite de déclencher sur le souffle du micro dans une pièce très calme. */
        const val MIN_THRESHOLD = -62.0

        /** Seuil jamais plus haut : un son très fort déclenche même dans une pièce bruyante. */
        const val MAX_THRESHOLD = -18.0

        private const val TARGET_RATE = 16_000
        internal const val WINDOW_MS = 40
        private const val WARM_UP_WINDOWS = 25 // 1 s pour une première estimation du bruit de fond
        private const val HISTOGRAM_BINS = 121 // -120 à 0 dBFS
        private const val MIN_F0 = 250.0
        private const val MAX_F0 = 900.0
        internal const val MIN_CLARITY = 0.5
        private const val MIN_PLAYBACK_MARGIN = 9.0

        /** Échantillons à moyenner pour ramener [sampleRateHz] vers 16 kHz. */
        internal fun decimation(sampleRateHz: Int): Int = maxOf(1, Math.round(sampleRateHz / TARGET_RATE.toDouble()).toInt())

        fun dbfs(window: DoubleArray): Double {
            var sum = 0.0
            for (v in window) sum += v * v
            val rms = sqrt(sum / window.size)
            return if (rms <= 0.0) -120.0 else maxOf(-120.0, 20 * kotlin.math.log10(rms))
        }

        /**
         * Fréquence fondamentale par autocorrélation normalisée. Pour éviter les erreurs d'octave,
         * on retient le plus petit décalage dont la corrélation atteint 90 % du maximum.
         * @return la fréquence en Hz, ou `null` si le son n'est pas assez périodique.
         */
        fun fundamentalHz(window: DoubleArray, sampleRate: Int, minHz: Double = 60.0, maxHz: Double = 1_100.0): Double? {
            val minLag = maxOf(2, (sampleRate / maxHz).toInt())
            val maxLag = minOf(window.size / 2, (sampleRate / minHz).toInt())
            if (maxLag <= minLag) return null
            val scores = DoubleArray(maxLag + 1)
            var best = 0.0
            for (lag in minLag..maxLag) {
                var xy = 0.0
                var xx = 0.0
                var yy = 0.0
                for (n in 0 until window.size - lag) {
                    val a = window[n]
                    val b = window[n + lag]
                    xy += a * b
                    xx += a * a
                    yy += b * b
                }
                val r = if (xx <= 0 || yy <= 0) 0.0 else xy / sqrt(xx * yy)
                scores[lag] = r
                if (r > best) best = r
            }
            if (best < MIN_CLARITY) return null
            for (lag in minLag..maxLag) {
                val isPeak = (lag == minLag || scores[lag] >= scores[lag - 1]) && (lag == maxLag || scores[lag] >= scores[lag + 1])
                if (isPeak && scores[lag] >= 0.9 * best) return sampleRate.toDouble() / lag
            }
            return null
        }

        private fun isCryPitch(window: DoubleArray, sampleRate: Int): Boolean {
            val f0 = fundamentalHz(window, sampleRate) ?: return false
            return f0 in MIN_F0..MAX_F0
        }
    }
}
