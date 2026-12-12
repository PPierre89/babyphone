package fr.penpenic.babyphone.core.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.random.Random

class MotionDetectorTest {

    private val width = 320
    private val height = 240
    private val stride = 336 // lignes plus longues que l'image, comme souvent avec les caméras
    private val random = Random(7)

    /** Image : fond texturé fixe + bruit de capteur, éventuellement un carré clair (bébé qui bouge) et un décalage global. */
    private fun frame(squareX: Int? = null, brightness: Int = 0, noise: Int = 3): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(stride * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var v = 60 + ((x / 16 + y / 16) % 2) * 20 + brightness + random.nextInt(-noise, noise + 1)
                if (squareX != null && x in squareX until squareX + 60 && y in 90 until 150) v = 200
                buf.put(y * stride + x, v.coerceIn(0, 255).toByte())
            }
        }
        return buf
    }

    private fun run(detector: MotionDetector, frames: List<ByteBuffer>, startMs: Long = 0): List<MotionDetector.Motion> =
        frames.mapIndexedNotNull { i, f -> detector.process(f, width, height, stride, startMs + i * 400L) }

    @Test
    fun `une scène immobile ne déclenche rien`() {
        val detector = MotionDetector(minChangedFraction = MotionDetector.HIGH)
        assertTrue(run(detector, List(60) { frame() }).isEmpty())
    }

    @Test
    fun `un objet qui bouge déclenche une alerte`() {
        val detector = MotionDetector()
        val still = List(10) { frame(squareX = 40) }
        val moving = List(8) { frame(squareX = 40 + (it + 1) * 25) }
        val motions = run(detector, still + moving)
        assertEquals(1, motions.size)
        assertTrue(motions.single().changedFraction > MotionDetector.MEDIUM)
    }

    @Test
    fun `allumer la lumière ne compte pas comme un mouvement`() {
        val detector = MotionDetector(minChangedFraction = MotionDetector.HIGH)
        val frames = List(10) { frame() } + List(10) { frame(brightness = 70) } + List(10) { frame(brightness = 70) }
        assertTrue(run(detector, frames).isEmpty())
    }

    @Test
    fun `une caméra bruitée dans le noir ne déclenche rien`() {
        val detector = MotionDetector(minChangedFraction = MotionDetector.HIGH)
        val frames = List(80) { frame(brightness = -40, noise = 12) }
        assertTrue(run(detector, frames).isEmpty())
    }

    @Test
    fun `une seule alerte pendant le délai de répit puis une nouvelle`() {
        val detector = MotionDetector(cooldownMs = 20_000)
        val frames = List(8) { frame(squareX = 20) } + List(60) { frame(squareX = 20 + (it % 8) * 30) }
        val times = frames.mapIndexedNotNull { i, f -> if (detector.process(f, width, height, stride, i * 400L) != null) i * 400L else null }
        assertTrue("alertes : $times", times.size == 2 && times[1] - times[0] >= 20_000)
    }

    @Test
    fun `cadence limitée`() {
        val detector = MotionDetector()
        assertNotNull(detector)
        val f = frame()
        detector.process(f, width, height, stride, 0)
        detector.process(frame(squareX = 100), width, height, stride, 100) // trop tôt : ignorée
        assertEquals(0.0, detector.lastChangedFraction, 0.0)
    }
}
