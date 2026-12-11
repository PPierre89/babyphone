package fr.penpenic.babyphone.core.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

class SoundDetectorTest {

    private val rate = 16_000

    /** Pleurs synthétiques : fondamentale ~450 Hz avec harmoniques, cris de 1 s séparés d'inspirations de 0,3 s. */
    private fun cry(seconds: Double, sampleRate: Int = rate, amplitude: Double = 0.3): ShortArray {
        val n = (seconds * sampleRate).toInt()
        var phase = 0.0
        return ShortArray(n) { i ->
            val t = i.toDouble() / sampleRate
            val inBurst = (t % 1.3) < 1.0
            val f0 = 450 + 40 * sin(2 * PI * 3 * t) // légère modulation, comme une vraie voix
            phase += 2 * PI * f0 / sampleRate
            val v = if (inBurst) amplitude * (sin(phase) + 0.5 * sin(2 * phase) + 0.25 * sin(3 * phase)) / 1.75 else 0.0
            (v * 32_767).toInt().toShort()
        }
    }

    private fun whiteNoise(seconds: Double, amplitude: Double = 0.3): ShortArray {
        val random = Random(42)
        return ShortArray((seconds * rate).toInt()) { ((random.nextDouble() * 2 - 1) * amplitude * 32_767).toInt().toShort() }
    }

    private fun feed(detector: SoundDetector, signal: ShortArray, sampleRate: Int = rate, chunk: Int = sampleRate / 10): List<Detection> {
        val out = mutableListOf<Detection>()
        var i = 0
        while (i < signal.size) {
            val end = minOf(signal.size, i + chunk)
            detector.process(signal.copyOfRange(i, end), sampleRate)?.let(out::add)
            i = end
        }
        return out
    }

    @Test
    fun `reconnaît des pleurs`() {
        val detections = feed(SoundDetector(), cry(4.0))
        assertEquals(1, detections.size)
        assertEquals(SoundKind.CRY, detections.single().kind)
    }

    @Test
    fun `reconnaît des pleurs captés à 48 kHz pendant une écoute`() {
        val detections = feed(SoundDetector(), cry(4.0, sampleRate = 48_000), sampleRate = 48_000, chunk = 480)
        assertEquals(SoundKind.CRY, detections.single().kind)
    }

    @Test
    fun `un bruit blanc fort est un bruit, pas des pleurs`() {
        val detections = feed(SoundDetector(), whiteNoise(4.0))
        assertEquals(SoundKind.NOISE, detections.single().kind)
    }

    @Test
    fun `une voix grave d'adulte n'est pas classée comme pleurs`() {
        val voice = ShortArray(4 * rate) { i -> (0.3 * sin(2 * PI * 120 * i / rate) * 32_767).toInt().toShort() }
        assertEquals(SoundKind.NOISE, feed(SoundDetector(), voice).single().kind)
    }

    @Test
    fun `le calme ne déclenche rien`() {
        assertTrue(feed(SoundDetector(), whiteNoise(10.0, amplitude = 0.001)).isEmpty())
    }

    @Test
    fun `délai de garde entre deux alertes`() {
        val detections = feed(SoundDetector(cooldownMs = 30_000), cry(20.0))
        assertEquals(1, detections.size)
    }

    @Test
    fun `en pause pendant une berceuse`() {
        val detector = SoundDetector().apply { paused = true }
        assertTrue(feed(detector, cry(4.0)).isEmpty())
    }

    @Test
    fun `la sensibilité règle le seuil`() {
        val quiet = cry(4.0, amplitude = 0.3 * 10.0.pow(-20 / 20.0)) // 20 dB plus bas
        assertTrue(feed(SoundDetector(thresholdDbfs = -28.0), quiet).isEmpty())
        assertNotNull(feed(SoundDetector(thresholdDbfs = -44.0), quiet).firstOrNull())
    }

    @Test
    fun `fondamentale d'un son pur`() {
        val window = DoubleArray(640) { i -> sin(2 * PI * 440 * i / rate) }
        val f0 = SoundDetector.fundamentalHz(window, rate)
        assertNotNull(f0)
        assertEquals(440.0, f0!!, 15.0)
        assertNull(SoundDetector.fundamentalHz(DoubleArray(640), rate))
    }
}
