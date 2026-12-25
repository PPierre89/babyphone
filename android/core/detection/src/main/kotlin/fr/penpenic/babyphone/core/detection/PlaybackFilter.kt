package fr.penpenic.babyphone.core.detection

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Retire de ce qu'entend le micro le son que ce téléphone joue lui-même (berceuse, bruit apaisant), pour que la
 * détection des pleurs continue pendant ce temps.
 *
 * Le téléphone connaît exactement ce qu'il joue ([reference]). Il reste à savoir ce que le micro en capte, ce qui
 * dépend du haut-parleur, du volume et de la chambre. Par fenêtre de 40 ms et par bande de fréquence :
 *
 * 1. **Retard** entre le son envoyé et le son capté (tampons d'Android, enceinte Bluetooth…) : celui pour lequel les
 *    variations du micro et de la référence se ressemblent le plus. Des pleurs ne ressemblent à aucun retard : ils
 *    ne faussent pas la recherche.
 * 2. **Gain** de chaque bande : 30e centile de l'écart entre le micro et la référence quand la bande est jouée. Même
 *    idée que le bruit de fond de [SoundDetector] : les pleurs, entrecoupés, le déplacent peu. Un second gain, à part,
 *    pour ce que le haut-parleur ajoute en déformant le son : selon la note, une même bande contient l'un ou l'autre.
 * 3. **Reste** : une bande est gardée si elle dépasse d'au moins `marginDb` ce que la berceuse explique. Il en faut
 *    [MIN_BANDS] en même temps : des pleurs ont beaucoup d'harmoniques, une erreur du modèle en touche une ou deux.
 * 4. **Contrôle** avant la première alerte d'un épisode ([confirm]) : si ce qui dépasse ressemble encore à la berceuse (volume changé,
 *    son coupé un instant), le filtre se règle à nouveau au lieu d'alerter.
 *
 * Seules les puissances comptent, pas les phases : le résultat ne dépend pas d'un alignement à l'échantillon près,
 * qu'Android ne garantit pas. Aucun son n'est gardé, seulement des niveaux par bande sur 6 s.
 */
internal class PlaybackFilter {

    enum class State {
        /** Retard ou gains pas encore connus : ce que capte le micro ne peut pas être jugé. */
        LEARNING,

        /** La berceuse est comprise : [Residual] dit ce qui n'en vient pas. */
        READY,

        /** Le son joué est si fort que des pleurs francs n'en ressortiraient pas. */
        MASKED,

        /** Le micro n'entend pas la berceuse (volume à zéro, son trop grave pour le haut-parleur) : rien à retirer. */
        INAUDIBLE,
    }

    /** Ce qui ne vient pas de la berceuse. [f0] : sa hauteur, si elle est nette. */
    class Residual(val state: State, val levelDbfs: Double, val f0: Double?)

    private val spectrum = BandSpectrum()

    // Référence : niveaux par bande des dernières fenêtres, et leurs écarts à la moyenne (pour chercher le retard).
    private val refLevels = Array(RING) { DoubleArray(BandSpectrum.BANDS) }
    private val refSwings = Array(RING) { DoubleArray(BandSpectrum.BANDS) }

    /** Ce qu'un petit haut-parleur peut ajouter en déformant le son, par bande. */
    private val refHarmonics = Array(RING) { DoubleArray(BandSpectrum.BANDS) }
    private val refMean = DoubleArray(BandSpectrum.BANDS)
    private var refCount = 0L
    private var refStart = 0L
    private var refBuffer = DoubleArray(0)
    private var harmonicBuffer = DoubleArray(0)
    private var refFilled = 0
    private var refRate = 0
    private var refPeak = MIN_PEAK
    private var idleWindows = Int.MAX_VALUE
    private var sinceStart = 0

    // Recherche du retard : corrélation des variations, par retard possible.
    private val micLevels = DoubleArray(BandSpectrum.BANDS)
    private val micSwings = Array(CHECK_WINDOWS) { DoubleArray(BandSpectrum.BANDS) }
    private val micMean = DoubleArray(BandSpectrum.BANDS)
    private val cross = DoubleArray(LAGS)
    private val refEnergy = DoubleArray(LAGS)
    private var micEnergy = 0.0
    private var micIndex = UNSET
    private var searched = 0
    private var lag = UNKNOWN_LAG
    private var sinceLock = 0

    // Contrôle avant alerte.
    private var usualLikeness = 0.0
    private var sinceDoubt = Int.MAX_VALUE / 2

    // Ce que le micro capte de la berceuse.
    private val played = DoubleArray(BandSpectrum.BANDS)
    private val steady = DoubleArray(BandSpectrum.BANDS)
    private val direct = DoubleArray(BandSpectrum.BANDS)
    private val both = DoubleArray(BandSpectrum.BANDS)
    private val playedHarmonics = DoubleArray(BandSpectrum.BANDS)
    private val directHarmonics = DoubleArray(BandSpectrum.BANDS)
    private var playedTotal = SILENCE

    /** Force habituelle de la berceuse telle qu'elle est envoyée : dit si l'instant est un silence entre deux morceaux. */
    private var usualTotal = SILENCE
    private val gains = Quantiles()
    private val harmonicGains = Quantiles()
    private val leaks = Quantiles()
    private var roomDbfs = SILENCE
    private val kept = BooleanArray(BandSpectrum.BANDS)
    private val expected = DoubleArray(BandSpectrum.BANDS)
    private val sorted = DoubleArray(BandSpectrum.BANDS)
    private var needDbfs = SILENCE

    /** Une berceuse est en cours, ou vient de s'arrêter (son encore dans les tampons et dans la pièce). */
    val active: Boolean get() = idleWindows <= TAIL_WINDOWS

    /** La berceuse vient de commencer : même trop faible pour être reconnue, elle peut avoir relevé le niveau de la pièce. */
    val justStarted: Boolean get() = sinceStart < SETTLE_WINDOWS

    /** Niveau de la berceuse au micro (dBFS), avec une mémoire de quelques secondes : il ne suit pas chaque note. */
    var echoDbfs = SILENCE
        private set

    /** Son sur le point d'être joué. [roomDbfs] : bruit de fond de la pièce, appris avant la berceuse. */
    fun reference(frame: ShortArray, sampleRateHz: Int, roomDbfs: Double) {
        if (!active) {
            this.roomDbfs = roomDbfs
            refStart = refCount
            sinceDoubt = Int.MAX_VALUE / 2
            forget()
        }
        val factor = SoundDetector.decimation(sampleRateHz)
        if (sampleRateHz / factor != refRate) {
            refRate = sampleRateHz / factor
            refBuffer = DoubleArray(refRate * SoundDetector.WINDOW_MS / 1000)
            harmonicBuffer = DoubleArray(refBuffer.size)
            refFilled = 0
        }
        var i = 0
        while (i + factor <= frame.size) {
            var sum = 0.0
            for (k in 0 until factor) sum += frame[i + k]
            refBuffer[refFilled++] = sum / factor / 32_768.0
            i += factor
            if (refFilled == refBuffer.size) {
                addReference()
                refFilled = 0
            }
        }
        idleWindows = 0
    }

    private fun addReference() {
        // Un petit haut-parleur déforme : il ajoute des harmoniques que la partition ne contient pas. On les calcule à
        // part pour savoir où les attendre ; leur force réelle, très variable d'un téléphone à l'autre, est apprise.
        var peak = MIN_PEAK
        for (v in refBuffer) peak = maxOf(peak, abs(v))
        refPeak = maxOf(peak, refPeak * PEAK_DECAY)
        for (i in refBuffer.indices) {
            val x = refBuffer[i] / refPeak
            harmonicBuffer[i] = refPeak * DISTORTION * x * x * (1 + x)
        }
        val slot = (refCount % RING).toInt()
        val levels = refLevels[slot]
        val harmonics = refHarmonics[slot]
        spectrum.analyse(refBuffer, refRate, levels)
        spectrum.analyse(harmonicBuffer, refRate, harmonics)
        for (b in levels.indices) both[b] = BandSpectrum.db(BandSpectrum.power(levels[b]) + BandSpectrum.power(harmonics[b]))
        val floor = total(both) - SWING_RANGE_DB
        swing(both, floor, refMean, refSwings[slot], first = refCount == refStart)
        refCount++
    }

    /** Volume ou haut-parleur changé : les gains appris ne valent plus rien. */
    fun forget() {
        gains.clear()
        harmonicGains.clear()
        leaks.clear()
        echoDbfs = SILENCE
        needDbfs = SILENCE
        resync()
    }

    /** Le fil du son a été coupé (autre source micro, son interrompu) : retard à retrouver, gains conservés. */
    fun resync() {
        cross.fill(0.0)
        refEnergy.fill(0.0)
        micEnergy = 0.0
        micIndex = UNSET
        searched = 0
        sinceStart = 0
        lag = UNKNOWN_LAG
        sinceLock = 0
        played.fill(SILENCE)
        playedHarmonics.fill(SILENCE)
        playedTotal = SILENCE
        usualTotal = SILENCE
    }

    /**
     * @param marginDb dépassement exigé dans chaque bande.
     * @param crying des pleurs viennent d'être détectés : n'apprendre que très lentement, pour qu'ils ne deviennent
     *   pas eux-mêmes « la berceuse ».
     */
    fun analyse(window: DoubleArray, rate: Int, marginDb: Double, crying: Boolean): Residual {
        idleWindows++
        sinceStart++
        sinceDoubt++
        spectrum.analyse(window, rate, micLevels)
        if (micIndex == UNSET) micIndex = refCount - 1
        val index = micIndex++
        findLag(index)
        if (lag == UNKNOWN_LAG) return Residual(if (searched >= INAUDIBLE_WINDOWS) State.INAUDIBLE else State.LEARNING, SILENCE, null)
        sinceLock++

        val hearing = readReference(index - lag)
        val step = if (crying) STEP_DB * CRYING_STEP else STEP_DB
        val activeFrom = playedTotal - ACTIVE_RANGE_DB
        val directTotal = total(direct)
        val currentFrom = directTotal - ACTIVE_RANGE_DB
        // Pendant un silence de la musique, le micro n'entend que la chambre : l'écart n'apprend rien du haut-parleur, et
        // la reprise paraîtrait bien plus forte qu'elle n'est.
        usualTotal = maxOf(usualTotal - LEVEL_DECAY_DB / 4, directTotal)
        val learning = hearing && directTotal > usualTotal - QUIET_DB
        val roomBand = roomDbfs - ROOM_BAND_DB
        var count = 0
        var echo = 0.0
        for (b in kept.indices) {
            val mic = micLevels[b]
            val isPlayed = played[b] > activeFrom && played[b] > INAUDIBLE_DBFS
            val isDistorted = playedHarmonics[b] > activeFrom && playedHarmonics[b] > INAUDIBLE_DBFS
            val gainKnown = isPlayed && gains.known(b)
            val harmonicGainKnown = isDistorted && harmonicGains.known(b)
            var level = roomBand
            if (leaks.known(b)) level = maxOf(level, playedTotal + leaks[b])
            if (gainKnown) level = maxOf(level, played[b] + gains[b])
            if (harmonicGainKnown) level = maxOf(level, playedHarmonics[b] + harmonicGains[b])
            val known = if (isPlayed) gainKnown else harmonicGainKnown || !isDistorted
            expected[b] = level
            echo += BandSpectrum.power(level)
            kept[b] = known && mic > level + marginDb
            if (kept[b]) count++
            if (!learning) continue
            // Gain appris sur le son présent, jamais sur ce qu'il en reste dans la pièce : le rapport serait faux.
            if (isPlayed && direct[b] >= directHarmonics[b] - WRITTEN_DB) {
                val present = direct[b] > currentFrom && steady[b] > INAUDIBLE_DBFS && steady[b] > played[b] - STEADY_DB
                if (present) gains.learn(b, mic - direct[b], step)
            } else if (isDistorted) {
                val present = directHarmonics[b] > currentFrom && directHarmonics[b] > playedHarmonics[b] - STEADY_DB
                if (present) harmonicGains.learn(b, mic - directHarmonics[b], step)
            } else if (playedTotal > INAUDIBLE_DBFS) {
                leaks.learn(b, mic - playedTotal, step)
            }
        }
        echoDbfs = maxOf(echoDbfs - LEVEL_DECAY_DB, BandSpectrum.db(echo))
        updateNeed(marginDb)
        val state = when {
            sinceLock < LEARN_WINDOWS -> State.LEARNING
            needDbfs > MAX_NEED_DBFS || echoDbfs > MAX_ECHO_DBFS -> State.MASKED
            else -> State.READY
        }
        if (count < MIN_BANDS) {
            val likeness = likeness(lag)
            usualLikeness = if (sinceLock <= LEARN_WINDOWS) likeness else usualLikeness + (likeness - usualLikeness) * USUAL_RATE
            return Residual(state, SILENCE, null)
        }
        val level = spectrum.keep(kept)
        return Residual(state, level, spectrum.fundamentalHz(SoundDetector.MIN_CLARITY))
    }

    /**
     * Dernier contrôle avant d'alerter. @return `false` si ce qui dépasse vient sans doute de la berceuse ; le filtre
     * se règle alors à nouveau (quelques secondes). Au pire, de vrais pleurs sont signalés après ce délai : un même
     * doute ne se répète pas avant une minute.
     */
    fun confirm(): Boolean {
        if (lag == UNKNOWN_LAG || sinceDoubt <= DOUBT_WINDOWS) return true
        // Le micro suit-il encore la berceuse comme d'habitude ? Des pleurs l'en éloigneraient. S'il la suit avec un
        // autre retard, le son a sauté ; avec le même, c'est le volume qui a changé.
        val shifted = isShifted()
        val louder = !shifted && likenessAround(CHECK_WINDOWS) > usualLikeness * SAME_SOUND
        if (!shifted && !louder) return true
        sinceDoubt = 0
        if (shifted) resync() else forget()
        return false
    }

    /** Sur la dernière seconde seulement (avant, le son était encore calé), donc avec une ressemblance moins nette. */
    private fun isShifted(): Boolean {
        val atLeast = maxOf(usualLikeness * SAME_SOUND_SHORT, likenessAround(SHIFT_WINDOWS) + 2 * MIN_LEAD)
        return (0 until LAGS).any { abs(it - lag) > 1 && recentLikeness(it, SHIFT_WINDOWS) > atLeast }
    }

    private fun likenessAround(windows: Int): Double =
        (maxOf(0, lag - 1)..minOf(LAGS - 1, lag + 1)).maxOf { recentLikeness(it, windows) }

    /** Ressemblance entre le micro et la référence sur les dernières [windows] fenêtres, pour le retard [l]. */
    private fun recentLikeness(l: Int, windows: Int): Double {
        var xy = 0.0
        var xx = 0.0
        var yy = 0.0
        for (index in micIndex - minOf(windows, searched) until micIndex) {
            val i = index - l
            if (i < refStart || i >= refCount || i < refCount - RING) continue
            val swings = refSwings[(i % RING).toInt()]
            val mic = micSwings[Math.floorMod(index, CHECK_WINDOWS)]
            for (b in swings.indices) {
                xy += swings[b] * mic[b]
                xx += swings[b] * swings[b]
                yy += mic[b] * mic[b]
            }
        }
        return if (xx * yy <= 0) 0.0 else xy / sqrt(xx * yy)
    }

    /** Son joué à l'instant [at] : maximum sur trois fenêtres (retard imprécis), puis décroissance de la pièce. */
    private fun readReference(at: Long): Boolean {
        for (b in played.indices) {
            played[b] = maxOf(SILENCE, played[b] - ROOM_DECAY_DB)
            playedHarmonics[b] = maxOf(SILENCE, playedHarmonics[b] - ROOM_DECAY_DB)
        }
        playedTotal = maxOf(SILENCE, playedTotal - ROOM_DECAY_DB)
        direct.fill(SILENCE)
        directHarmonics.fill(SILENCE)
        steady.fill(0.0)
        var complete = true
        for (i in at - 1..at + 1) {
            if (i < refStart || i >= refCount || i < refCount - RING) {
                complete = false
                continue
            }
            val levels = refLevels[(i % RING).toInt()]
            val harmonics = refHarmonics[(i % RING).toInt()]
            for (b in levels.indices) {
                direct[b] = maxOf(direct[b], levels[b])
                directHarmonics[b] = maxOf(directHarmonics[b], harmonics[b])
                steady[b] = minOf(steady[b], levels[b])
            }
        }
        for (b in played.indices) {
            played[b] = maxOf(played[b], direct[b])
            playedHarmonics[b] = maxOf(playedHarmonics[b], directHarmonics[b])
        }
        playedTotal = maxOf(playedTotal, total(direct))
        return complete
    }

    private fun findLag(index: Long) {
        val micSwing = micSwings[Math.floorMod(index, CHECK_WINDOWS)]
        swing(micLevels, maxOf(roomDbfs - ROOM_BAND_DB, -90.0), micMean, micSwing, first = searched == 0)
        searched++
        micEnergy *= FORGET
        for (v in micSwing) micEnergy += v * v
        for (l in 0 until LAGS) {
            cross[l] *= FORGET
            refEnergy[l] *= FORGET
            val i = index - l
            if (i < refStart || i >= refCount || i < refCount - RING) continue
            val swings = refSwings[(i % RING).toInt()]
            var xy = 0.0
            var xx = 0.0
            for (b in swings.indices) {
                xy += swings[b] * micSwing[b]
                xx += swings[b] * swings[b]
            }
            cross[l] += xy
            refEnergy[l] += xx
        }
        if (searched < MIN_SEARCH_WINDOWS) return
        var best = 0
        for (l in 1 until LAGS) if (likeness(l) > likeness(best)) best = l
        val score = likeness(best)
        if (lag == UNKNOWN_LAG) {
            var other = 0.0
            for (l in 0 until LAGS) if (abs(l - best) > 2) other = maxOf(other, likeness(l))
            if (score >= MIN_LIKENESS && (score >= other + MIN_LEAD || score >= other * MIN_RATIO)) {
                lag = best
                sinceLock = if (gains.any) LEARN_WINDOWS / 2 else 0
            }
        } else if (best != lag && score > likeness(lag) + MIN_LEAD) {
            // Horloges du haut-parleur et du micro qui dérivent, ou son perdu en route.
            lag = best
        }
    }

    private fun likeness(l: Int): Double {
        val energy = refEnergy[l] * micEnergy
        return if (energy <= 0) 0.0 else cross[l] / sqrt(energy)
    }

    /** Niveau que des pleurs devraient atteindre pour ressortir de la berceuse, avec une mémoire de quelques secondes. */
    private fun updateNeed(marginDb: Double) {
        expected.copyInto(sorted)
        sorted.sort(FIRST_CRY_BAND, LAST_CRY_BAND)
        val free = sorted[FIRST_CRY_BAND + (LAST_CRY_BAND - FIRST_CRY_BAND) / 5]
        needDbfs = maxOf(needDbfs - LEVEL_DECAY_DB, free + marginDb + CRY_SPREAD_DB)
    }

    private fun total(levels: DoubleArray): Double {
        var sum = 0.0
        for (v in levels) sum += BandSpectrum.power(v)
        return BandSpectrum.db(sum)
    }

    /** Écart de chaque bande à sa moyenne récente ; sous [floor], une bande ne varie pas (bruit sans intérêt). */
    private fun swing(levels: DoubleArray, floor: Double, mean: DoubleArray, out: DoubleArray, first: Boolean) {
        for (b in levels.indices) {
            val v = maxOf(levels[b], floor)
            if (first) mean[b] = v else mean[b] += (v - mean[b]) * MEAN_RATE
            out[b] = v - mean[b]
        }
    }

    /** Un centile par bande : calculé sur les [INIT] premières valeurs, puis suivi à petits pas. */
    private class Quantiles {
        private val values = DoubleArray(BandSpectrum.BANDS)
        private val seen = IntArray(BandSpectrum.BANDS)
        private val start = Array(BandSpectrum.BANDS) { DoubleArray(INIT) }

        val any: Boolean get() = seen.any { it >= INIT }

        operator fun get(band: Int) = values[band]

        fun known(band: Int) = seen[band] >= INIT

        fun clear() = seen.fill(0)

        fun learn(band: Int, value: Double, step: Double) {
            if (seen[band] < INIT) {
                start[band][seen[band]++] = value
                if (seen[band] == INIT) {
                    start[band].sort()
                    values[band] = start[band][(INIT * QUANTILE).toInt()]
                }
            } else {
                values[band] += if (value > values[band]) step * QUANTILE else -step * (1 - QUANTILE)
            }
        }
    }

    companion object {
        /** Bandes qui doivent dépasser en même temps. */
        private const val MIN_BANDS = 4

        private const val RING = 160 // 6,4 s : le plus long retard et la durée du contrôle
        private const val LAGS = 64 // retard cherché jusqu'à 2,5 s (enceinte Bluetooth comprise)
        private const val UNSET = -1L
        private const val UNKNOWN_LAG = -1
        private const val TAIL_WINDOWS = 40 // 1,6 s
        private const val SETTLE_WINDOWS = 2_250 // 90 s, plus que le temps d'apprendre un nouveau bruit de fond

        private const val MIN_SEARCH_WINDOWS = 50 // 2 s
        private const val INAUDIBLE_WINDOWS = 200 // 8 s
        private const val LEARN_WINDOWS = 75 // 3 s
        private const val MIN_LIKENESS = 0.05
        private const val MIN_LEAD = 0.05
        private const val MIN_RATIO = 3

        private const val CHECK_WINDOWS = 75 // 3 s, comme l'historique de SoundDetector
        private const val SHIFT_WINDOWS = 30 // 1,2 s
        private const val DOUBT_WINDOWS = 1_500 // 1 min
        private const val SAME_SOUND = 0.7
        private const val SAME_SOUND_SHORT = 0.5
        private const val USUAL_RATE = 1.0 / 500
        private const val FORGET = 1 - 1.0 / 125 // mémoire de 5 s
        private const val MEAN_RATE = 1.0 / 4
        private const val SWING_RANGE_DB = 45.0

        private const val INIT = 50
        private const val QUANTILE = 0.3
        private const val STEP_DB = 0.04 // environ 1 dB en 3 s vers le haut
        private const val CRYING_STEP = 0.125

        /**
         * Une bande compte comme jouée jusqu'à 55 dB sous le total : les harmoniques d'un vrai instrument, très faibles
         * dans le son envoyé, ressortent au micro, car un petit haut-parleur éteint surtout les graves qui font ce total.
         */
        private const val ACTIVE_RANGE_DB = 55.0
        private const val STEADY_DB = 12.0
        private const val ROOM_DECAY_DB = 2.0
        private const val ROOM_BAND_DB = 10.0

        /** Déformation supposée, volontairement forte. Une note jusqu'à 10 dB sous elle l'emporte encore sur la vraie. */
        private const val DISTORTION = 0.2
        private const val WRITTEN_DB = 10.0
        private const val MIN_PEAK = 1e-4
        private const val PEAK_DECAY = 0.995

        private const val SILENCE = -120.0
        private const val INAUDIBLE_DBFS = -100.0

        /** Au-delà, même des pleurs francs à 1,5 m (environ -25 à -15 dBFS) risquent de ne pas ressortir. */
        private const val MAX_NEED_DBFS = -20.0
        private const val LEVEL_DECAY_DB = 0.04
        private const val QUIET_DB = 25.0

        /** Au-delà, le micro sature : ce qu'il entend n'a plus de rapport simple avec ce qui est joué. */
        private const val MAX_ECHO_DBFS = -16.0
        private const val CRY_SPREAD_DB = 8.0
        private val FIRST_CRY_BAND = BandSpectrum.bandOf(500.0)
        private val LAST_CRY_BAND = BandSpectrum.bandOf(3_000.0)
    }
}
