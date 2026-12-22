package fr.penpenic.babyphone.core.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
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

    private fun whiteNoise(seconds: Double, amplitude: Double = 0.3, seed: Int = 42): ShortArray {
        val random = Random(seed)
        return ShortArray((seconds * rate).toInt()) { ((random.nextDouble() * 2 - 1) * amplitude * 32_767).toInt().toShort() }
    }

    /** Somme de deux signaux de même longueur (pleurs sur un bruit de fond). */
    private fun mix(a: ShortArray, b: ShortArray) = ShortArray(a.size) { i -> (a[i] + b[i]).coerceIn(-32_768, 32_767).toShort() }

    /** Amplitude d'un bruit blanc uniforme pour un niveau RMS donné en dBFS. */
    private fun noiseAmplitude(dbfs: Double) = 10.0.pow(dbfs / 20) * sqrt(3.0)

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
    fun `en pause pendant qu'un parent parle`() {
        val detector = SoundDetector().apply { paused = true }
        assertTrue(feed(detector, cry(4.0)).isEmpty())
    }

    @Test
    fun `la sensibilité règle l'écart au bruit de fond`() {
        // 10 s de bruit de fond à -50 dBFS, puis des pleurs faibles environ 9 dB au-dessus.
        val background = whiteNoise(10.0, noiseAmplitude(-50.0))
        val faint = mix(cry(4.0, amplitude = 0.012), whiteNoise(4.0, noiseAmplitude(-50.0), seed = 7))
        val signal = background + faint
        assertTrue(feed(SoundDetector(marginDb = 18.0), signal).isEmpty())
        assertNotNull(feed(SoundDetector(marginDb = 7.0), signal).firstOrNull())
    }

    @Test
    fun `des pleurs sur le bruit d'un ventilateur sont reconnus`() {
        val fan = whiteNoise(20.0, noiseAmplitude(-38.0))
        val crying = mix(cry(5.0, amplitude = 0.3), whiteNoise(5.0, noiseAmplitude(-38.0), seed = 3))
        val detector = SoundDetector()
        val detections = feed(detector, fan + crying)
        assertEquals(SoundKind.CRY, detections.single().kind)
        assertEquals(-38.0, detector.noiseFloorDbfs, 3.0)
    }

    /** Pleurs intenses : cris de 1,6 s, inspirations de 0,3 s au niveau [gapDbfs], dans une pièce calme. */
    private fun intenseCry(seconds: Int, gapDbfs: Double): ShortArray {
        val random = Random(5)
        val room = noiseAmplitude(-65.0)
        val gap = noiseAmplitude(gapDbfs)
        var phase = 0.0
        return ShortArray(seconds * rate) { i ->
            val t = i.toDouble() / rate
            phase += 2 * PI * (450 + 27 * sin(2 * PI * 1.1 * t)) / rate
            val white = random.nextDouble() * 2 - 1
            val v = white * room + if (t % 1.9 < 1.6) 0.04 * (sin(phase) + 0.6 * sin(2 * phase) + 0.4 * sin(3 * phase)) else white * gap
            (v * 32_767).toInt().coerceIn(-32_768, 32_767).toShort()
        }
    }

    @Test
    fun `des pleurs qui durent alertent jusqu'au bout`() {
        // Avant : les pleurs devenaient le bruit de fond, deux alertes puis plus rien, et l'écran du parent repassait à « Calme ».
        val quietRoom = whiteNoise(60.0, noiseAmplitude(-65.0))
        for (gapDbfs in listOf(-60.0, -40.0)) {
            val detections = feed(SoundDetector(), quietRoom + intenseCry(240, gapDbfs))
            assertEquals("inspirations à $gapDbfs dBFS", 8, detections.size)
            assertTrue(detections.all { it.kind == SoundKind.CRY })
        }
    }

    @Test
    fun `après des pleurs, le bruit de fond redevient celui de la pièce`() {
        val detector = SoundDetector()
        feed(detector, whiteNoise(60.0, noiseAmplitude(-65.0)) + intenseCry(120, -40.0) + whiteNoise(120.0, noiseAmplitude(-50.0), seed = 9))
        assertEquals(-50.0, detector.noiseFloorDbfs, 3.0)
    }

    @Test
    fun `un son aigu permanent finit par être appris`() {
        val detections = feed(SoundDetector(maxHoldMs = 60_000), whiteNoise(60.0, noiseAmplitude(-65.0)) + intenseCry(240, -40.0))
        assertTrue("${detections.size} alertes", detections.size in 2..4)
    }

    @Test
    fun `un bruit continu qui n'est pas un pleur est toujours appris en une minute`() {
        val detector = SoundDetector()
        feed(detector, whiteNoise(60.0, noiseAmplitude(-65.0)) + whiteNoise(70.0, noiseAmplitude(-40.0), seed = 3))
        assertEquals(-40.0, detector.noiseFloorDbfs, 3.0)
    }

    @Test
    fun `micro peu sensible, pleurs à -45 dBFS dans une pièce calme`() {
        // Avec l'ancien seuil fixe (-36 dBFS), ce téléphone n'aurait jamais alerté.
        val quietRoom = whiteNoise(10.0, noiseAmplitude(-72.0))
        val crying = cry(4.0, amplitude = 0.3 * 10.0.pow(-27 / 20.0))
        assertEquals(SoundKind.CRY, feed(SoundDetector(), quietRoom + crying).single().kind)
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
