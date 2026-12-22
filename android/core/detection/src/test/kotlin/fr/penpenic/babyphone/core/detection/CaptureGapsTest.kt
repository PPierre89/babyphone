package fr.penpenic.babyphone.core.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureGapsTest {

    private val gaps = CaptureGaps()

    /** Trames de 100 ms à 16 kHz, reçues aux instants [times]. @return nombre de trous signalés. */
    private fun feed(times: Iterable<Long>, source: String = "micro") = times.count { gaps.onFrame(source, 1_600, 16_000, it) }

    @Test
    fun `un micro régulier, même livré par à-coups, n'a pas de trou`() {
        assertEquals(0, feed((0L..600L).map { it * 100 + if (it % 7 == 0L) 150 else 0 }))
    }

    @Test
    fun `une seconde perdue est signalée une seule fois`() {
        assertEquals(1, feed((0L..50L).map { it * 100 } + (61L..200L).map { it * 100 }))
    }

    @Test
    fun `une horloge qui dérive un peu n'est pas un trou`() {
        // 100 ppm d'écart pendant 3 h : plus d'une seconde de décalage au total.
        assertEquals(0, feed((0L..108_000L).map { it * 100 + it / 100 }))
    }

    @Test
    fun `un changement de micro est signalé`() {
        assertFalse(gaps.onFrame("local", 1_600, 16_000, 0))
        assertTrue(gaps.onFrame("webrtc", 480, 48_000, 100))
        assertFalse(gaps.onFrame("webrtc", 480, 48_000, 110))
    }
}
