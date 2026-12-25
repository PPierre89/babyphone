package fr.penpenic.babyphone.core.detection

import fr.penpenic.babyphone.core.media.SoundSynth
import fr.penpenic.babyphone.core.media.Soundscape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Les berceuses sur des téléphones et dans des chambres tirés au hasard : graves coupés, résonance, déformation, retard,
 * écho, bruit de fond. Une version réduite du banc de mesure de l'ADR 0020, avec des tirages qui ont trompé le filtre.
 */
class RandomPhonesTest {

    /** Ce qu'un téléphone entend de ce qu'il joue. */
    private class Phone(seed: Int) {
        private val random = Random(seed)
        private val delay = ArrayDeque(List((random.nextDouble(0.06, 0.6) * RATE).toInt()) { 0.0 })
        private val bassCut = 2 * PI * random.nextDouble(200.0, 650.0) / RATE
        private val w = 2 * PI * random.nextDouble(700.0, 2_800.0) / RATE
        private val alpha = sin(w) / (2 * random.nextDouble(1.0, 4.0))
        private val peak = random.nextDouble(1.0, 3.0)
        private val distortion = random.nextDouble(0.0, 0.12)
        private val wet = random.nextDouble(0.1, 0.5)
        private val gain = 10.0.pow(random.nextDouble(-10.0, 0.0) / 20)
        private val noise = 10.0.pow(random.nextDouble(-66.0, -50.0) / 20)
        private val walls = listOf(29.7, 37.1, 41.1, 43.7).map { DoubleArray((it / 1_000 * RATE).toInt()) }
        private var bass1 = 0.0
        private var bass2 = 0.0
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0
        private var time = 0

        fun hear(played: ShortArray) = ShortArray(RATE / 10) { i ->
            val at = i * SYNTH_RATE.toDouble() / RATE
            val k = at.toInt().coerceAtMost(played.size - 2)
            var x = (played[k] + (at - k) * (played[k + 1] - played[k])) / 32_768.0
            x += distortion * x * x * (1 + x)
            bass1 += (x - bass1) * bassCut
            val a = x - bass1
            bass2 += (a - bass2) * bassCut
            val b = a - bass2
            val y = (alpha * (b - x2) + 2 * cos(w) * y1 - (1 - alpha) * y2) / (1 + alpha)
            x2 = x1
            x1 = b
            y2 = y1
            y1 = y
            val direct = gain * (b + peak * y)
            var echo = 0.0
            for (wall in walls) {
                val slot = time % wall.size
                echo += wall[slot] / walls.size
                wall[slot] = direct + 0.65 * wall[slot]
            }
            time++
            delay.addLast(direct + wet * echo)
            val heard = delay.removeFirst() + (random.nextDouble() * 2 - 1) * noise
            (heard * 32_767).toInt().coerceIn(-32_768, 32_767).toShort()
        }
    }

    private class Night(val alerts: List<String>, val blindSeconds: Double)

    /** 8 s de silence, puis [seconds] de berceuse. */
    private fun night(scape: Soundscape, seed: Int, seconds: Int): Night {
        val detector = SoundDetector()
        val phone = Phone(seed)
        val synth = SoundSynth(scape, SYNTH_RATE)
        val played = ShortArray(SYNTH_RATE / 10)
        val alerts = mutableListOf<String>()
        var blind = 0
        for (t in 0 until (8 + seconds) * 10) {
            if (t >= 80) {
                synth.render(played)
                detector.playback(played, SYNTH_RATE)
            }
            detector.process(phone.hear(played), RATE)?.let { alerts += "${it.kind} à ${t / 10 - 8} s" }
            if (t > 230 && detector.blind) blind++
        }
        return Night(alerts, blind / 10.0)
    }

    /** Les harmoniques d'un vrai instrument, très faibles dans le son envoyé, ressortent au micro d'un petit téléphone. */
    @Test
    fun `une vraie mélodie ne se fait pas passer pour des pleurs`() {
        for (scape in listOf(Soundscape.AH_VOUS_DIRAI_JE, Soundscape.PACHELBEL_CANON)) for (seed in 0..5) {
            assertEquals("$scape, téléphone $seed", emptyList<String>(), night(scape, seed, seconds = 60).alerts)
        }
    }

    /** Entre deux passages, le micro n'entend que la chambre : le filtre ne doit pas en conclure que la musique est faible. */
    @Test
    fun `la reprise après un silence de la musique ne rend pas aveugle`() {
        for (seed in 0..3) {
            val night = night(Soundscape.FRERE_JACQUES, seed, seconds = 165)
            assertEquals("téléphone $seed", emptyList<String>(), night.alerts)
            assertTrue("téléphone $seed : aveugle ${night.blindSeconds} s", night.blindSeconds < 5)
        }
    }

    private companion object {
        const val RATE = 16_000
        const val SYNTH_RATE = 22_050
    }
}
