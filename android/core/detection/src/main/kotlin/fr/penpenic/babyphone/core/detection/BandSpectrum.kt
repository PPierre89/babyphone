package fr.penpenic.babyphone.core.detection

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/**
 * Spectre de puissance d'une fenêtre courte, regroupé en [BANDS] bandes de [BAND_HZ] Hz (de 187 à 4 000 Hz : là où
 * sont les pleurs, et ce qu'un haut-parleur de téléphone sait jouer). Tableaux réutilisés d'une fenêtre à l'autre.
 */
internal class BandSpectrum {
    private val re = DoubleArray(SIZE)
    private val im = DoubleArray(SIZE)

    /** Puissance par raie, ramenée à la pleine échelle (la somme des raies vaut la puissance moyenne du signal). */
    private val power = DoubleArray(SIZE / 2 + 1)
    private var bandOfBin = IntArray(0)
    private var bandRate = 0
    private var taper = DoubleArray(0)
    private var taperPower = 1.0

    /** Niveau de chaque bande (dBFS) pour [window], écrit dans [levels]. */
    fun analyse(window: DoubleArray, rate: Int, levels: DoubleArray) {
        prepare(window.size, rate)
        re.fill(0.0)
        im.fill(0.0)
        for (i in taper.indices) re[i] = window[i] * taper[i]
        fft(re, im)
        levels.fill(0.0)
        for (k in power.indices) {
            power[k] = 2 * (re[k] * re[k] + im[k] * im[k]) / (SIZE * taperPower)
            val band = bandOfBin[k]
            if (band >= 0) levels[band] += power[k]
        }
        for (b in levels.indices) levels[b] = db(levels[b])
    }

    /** Ne garde que les bandes [kept] du dernier spectre. @return leur niveau total (dBFS). */
    fun keep(kept: BooleanArray): Double {
        var total = 0.0
        for (k in power.indices) {
            val band = bandOfBin[k]
            if (band >= 0 && kept[band]) total += power[k] else power[k] = 0.0
        }
        return db(total)
    }

    /**
     * Fréquence fondamentale du spectre restant, ou `null` s'il n'est pas assez périodique. L'autocorrélation est la
     * transformée du spectre de puissance : la hauteur se retrouve même si le fondamental a été retiré.
     */
    fun fundamentalHz(minClarity: Double, minHz: Double = 100.0, maxHz: Double = 1_100.0): Double? {
        im.fill(0.0)
        for (k in 0..SIZE / 2) {
            re[k] = power[k]
            if (k in 1 until SIZE / 2) re[SIZE - k] = power[k]
        }
        fft(re, im)
        val energy = re[0]
        if (energy <= 0) return null
        val minLag = maxOf(2, (bandRate / maxHz).toInt())
        val maxLag = minOf(SIZE / 2 - 1, (bandRate / minHz).toInt())
        var best = 0.0
        for (lag in minLag..maxLag) best = maxOf(best, re[lag])
        if (best < minClarity * energy) return null
        for (lag in minLag..maxLag) {
            if (re[lag] >= 0.9 * best && re[lag] >= re[lag - 1] && re[lag] >= re[lag + 1]) return bandRate.toDouble() / lag
        }
        return null
    }

    private fun prepare(size: Int, rate: Int) {
        val n = minOf(size, SIZE)
        if (taper.size != n) {
            taper = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * (it + 0.5) / n) }
            taperPower = taper.sumOf { it * it }
        }
        if (bandRate != rate) {
            bandRate = rate
            bandOfBin = IntArray(SIZE / 2 + 1) { k ->
                val position = (k * rate.toDouble() / SIZE - FIRST_HZ) / BAND_HZ
                if (position < 0 || position >= BANDS) -1 else position.toInt()
            }
        }
    }

    companion object {
        const val BANDS = 61
        private const val BAND_HZ = 62.5
        private const val FIRST_HZ = 187.5
        private const val SIZE = 1_024

        private val COS = DoubleArray(SIZE / 2) { cos(2 * PI * it / SIZE) }
        private val SIN = DoubleArray(SIZE / 2) { -sin(2 * PI * it / SIZE) }

        fun bandOf(hz: Double): Int = ((hz - FIRST_HZ) / BAND_HZ).toInt()

        fun db(power: Double): Double = if (power <= 1e-12) -120.0 else 10 * log10(power)

        fun power(db: Double): Double = 10.0.pow(db / 10)

        /** Transformée de Fourier rapide sur place (longueur [SIZE], puissance de deux). */
        private fun fft(re: DoubleArray, im: DoubleArray) {
            var j = 0
            for (i in 1 until SIZE) {
                var bit = SIZE shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    re[i] = re[j].also { re[j] = re[i] }
                    im[i] = im[j].also { im[j] = im[i] }
                }
            }
            var length = 2
            while (length <= SIZE) {
                val half = length / 2
                val step = SIZE / length
                for (start in 0 until SIZE step length) {
                    for (k in 0 until half) {
                        val a = start + k
                        val b = a + half
                        val xr = re[b] * COS[k * step] - im[b] * SIN[k * step]
                        val xi = re[b] * SIN[k * step] + im[b] * COS[k * step]
                        re[b] = re[a] - xr
                        im[b] = im[a] - xi
                        re[a] += xr
                        im[a] += xi
                    }
                }
                length *= 2
            }
        }
    }
}
