package fr.penpenic.babyphone.core.media

import kotlin.math.pow
import kotlin.math.sqrt

/**
 * L'écho doux d'une petite pièce : huit lignes à retard qui se renvoient le son l'une à l'autre. Sans lui, les notes
 * s'arrêtent net et la mélodie paraît sèche. Les aigus s'y éteignent plus vite que les graves, comme dans une chambre.
 */
internal class Reverb(sampleRate: Int, decaySeconds: Double = 1.9, private val damping: Double = 0.42) {
    private val near = Allpass((0.0047 * sampleRate).toInt())
    private val far = Allpass((0.0079 * sampleRate).toInt())
    private val lines = DELAYS_MS.map { DoubleArray((it / 1000 * sampleRate).toInt()) }
    private val gains = DoubleArray(lines.size) { 10.0.pow(-3.0 * DELAYS_MS[it] / 1000 / decaySeconds) }
    private val positions = IntArray(lines.size)
    private val dark = DoubleArray(lines.size)
    private val taps = DoubleArray(lines.size)

    fun process(input: Double): Double {
        val x = far.process(near.process(input))
        var out = 0.0
        for (i in lines.indices) {
            dark[i] += (lines[i][positions[i]] - dark[i]) * (1 - damping)
            taps[i] = dark[i] * gains[i]
            out += if (i % 2 == 0) taps[i] else -taps[i]
        }
        // Mélange de Hadamard : chaque ligne nourrit toutes les autres, l'énergie ne change pas.
        var half = lines.size / 2
        while (half >= 1) {
            for (i in taps.indices) if (i and half == 0) {
                val a = taps[i]
                val b = taps[i or half]
                taps[i] = a + b
                taps[i or half] = a - b
            }
            half /= 2
        }
        for (i in lines.indices) {
            lines[i][positions[i]] = x + taps[i] * NORM
            if (++positions[i] == lines[i].size) positions[i] = 0
        }
        return out * NORM
    }

    private class Allpass(size: Int) {
        private val line = DoubleArray(size)
        private var at = 0

        fun process(x: Double): Double {
            val late = line[at]
            val fed = x + 0.6 * late
            line[at] = fed
            if (++at == line.size) at = 0
            return late - 0.6 * fed
        }
    }

    private companion object {
        /** Sans diviseur commun : aucune note ne résonne plus que les autres. */
        val DELAYS_MS = doubleArrayOf(23.3, 29.9, 34.7, 41.3, 47.9, 53.3, 61.1, 67.3)
        val NORM = 1 / sqrt(8.0)
    }
}
