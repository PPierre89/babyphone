package fr.penpenic.babyphone.core.detection

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max

/**
 * Détection de mouvement sur l'image de la caméra du téléphone bébé. Rien n'est enregistré ni envoyé :
 * seule une alerte part quand l'image bouge.
 *
 * - L'image (luminance) est réduite à une grille de [GRID_W]×[GRID_H] cases, chacune moyennée sur quelques pixels.
 * - D'une image à l'autre, on retire le décalage d'ensemble (exposition automatique, lumière qu'on allume)
 *   puis on compte les cases qui changent nettement plus que le bruit de la caméra, estimé en continu.
 * - Il y a mouvement si au moins [minChangedFraction] des cases changent sur 3 des 6 dernières images analysées
 *   (environ 2 secondes), puis rien pendant [cooldownMs].
 * - Un changement brutal de toute l'image (lumière allumée) ne compte pas.
 *
 * Analyse au plus [MIN_INTERVAL_MS] : 3 images par seconde suffisent pour un bébé dans son lit.
 * Pas de dépendance Android : testable sur la JVM. Appels depuis un seul fil, ou synchronisés.
 */
class MotionDetector(
    @Volatile var minChangedFraction: Double = MEDIUM,
    private val cooldownMs: Long = 30_000,
) {
    data class Motion(val changedFraction: Double)

    private var previous: FloatArray? = null
    private val recent = ArrayDeque<Boolean>()
    private var noise = INITIAL_NOISE
    private var frames = 0
    private var lastAnalysisMs = Long.MIN_VALUE / 2
    private var lastMotionMs = Long.MIN_VALUE / 2

    /** Dernière proportion de cases qui ont changé (0..1), pour l'affichage. */
    @Volatile
    var lastChangedFraction = 0.0
        private set

    /** Oublie l'image précédente (caméra rouverte, changement de caméra). */
    @Synchronized
    fun reset() {
        previous = null
        recent.clear()
        frames = 0
    }

    /**
     * Analyse le plan de luminance (Y) d'une image.
     * @param rowStride octets par ligne (souvent plus que [width]).
     * @return un mouvement à signaler, ou null.
     */
    @Synchronized
    fun process(luma: ByteBuffer, width: Int, height: Int, rowStride: Int, nowMs: Long): Motion? {
        if (width < GRID_W || height < GRID_H || nowMs - lastAnalysisMs < MIN_INTERVAL_MS) return null
        lastAnalysisMs = nowMs
        val grid = downsample(luma, width, height, rowStride)
        val prev = previous
        previous = grid
        frames++
        if (prev == null) return null

        val diffs = FloatArray(grid.size) { grid[it] - prev[it] }
        val shift = median(diffs)
        if (abs(shift) > GLOBAL_CHANGE) { // lumière allumée ou éteinte : on repart de cette image
            recent.clear()
            return null
        }
        val deviations = FloatArray(diffs.size) { abs(diffs[it] - shift) }
        val threshold = max(MIN_DELTA, noise * NOISE_FACTOR)
        val changed = deviations.count { it > threshold }.toDouble() / deviations.size
        lastChangedFraction = changed
        val moving = changed >= minChangedFraction
        // Le bruit de la caméra n'est appris que sur les images calmes : un bébé qui bouge longtemps ne relève pas le seuil.
        if (!moving) noise += (median(deviations) - noise) * NOISE_LEARNING

        recent.addLast(moving)
        while (recent.size > WINDOW) recent.removeFirst()
        if (frames < WARM_UP_FRAMES || nowMs - lastMotionMs < cooldownMs) return null
        if (recent.count { it } < REQUIRED) return null
        lastMotionMs = nowMs
        recent.clear()
        return Motion(changed)
    }

    private fun downsample(luma: ByteBuffer, width: Int, height: Int, rowStride: Int): FloatArray {
        val grid = FloatArray(GRID_W * GRID_H)
        val cellW = width / GRID_W
        val cellH = height / GRID_H
        val stepX = max(1, cellW / SAMPLES)
        val stepY = max(1, cellH / SAMPLES)
        for (gy in 0 until GRID_H) {
            for (gx in 0 until GRID_W) {
                var sum = 0
                var n = 0
                var y = gy * cellH
                while (y < (gy + 1) * cellH) {
                    var x = gx * cellW
                    val row = y * rowStride
                    while (x < (gx + 1) * cellW) {
                        sum += luma.get(row + x).toInt() and 0xFF
                        n++
                        x += stepX
                    }
                    y += stepY
                }
                grid[gy * GRID_W + gx] = sum.toFloat() / n
            }
        }
        return grid
    }

    companion object {
        /** Proportion de cases qui doivent bouger, selon la sensibilité. */
        const val LOW = 0.06
        const val MEDIUM = 0.025
        const val HIGH = 0.01

        const val GRID_W = 32
        const val GRID_H = 24
        const val MIN_INTERVAL_MS = 330L
        private const val SAMPLES = 5
        private const val WINDOW = 6
        private const val REQUIRED = 3
        private const val WARM_UP_FRAMES = 6
        private const val GLOBAL_CHANGE = 25f
        private const val MIN_DELTA = 6f
        private const val NOISE_FACTOR = 4f
        private const val INITIAL_NOISE = 2f
        private const val NOISE_LEARNING = 0.05f

        private fun median(values: FloatArray): Float {
            val sorted = values.sortedArray()
            return sorted[sorted.size / 2]
        }
    }
}
