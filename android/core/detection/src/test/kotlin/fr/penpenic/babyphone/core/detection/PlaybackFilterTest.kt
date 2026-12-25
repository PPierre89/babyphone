package fr.penpenic.babyphone.core.detection

import fr.penpenic.babyphone.core.media.SoundSynth
import fr.penpenic.babyphone.core.media.Soundscape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Détection pendant une berceuse : le téléphone joue de vraies ambiances de [SoundSynth] et s'entend lui-même. */
class PlaybackFilterTest {

    private val rate = 16_000
    private val synthRate = 22_050
    private val detector = SoundDetector()
    private val random = Random(7)
    private val alerts = mutableListOf<Pair<Double, SoundKind>>()
    private var seconds = 0.0

    // Haut-parleur : 280 ms de retard, peu de graves, un peu de distorsion.
    private val delay = ArrayDeque(List((0.28 * rate).toInt()) { 0.0 })
    private var bass = 0.0
    private var gain = 0.4
    private var cryPhase = 0.0

    /**
     * Fait tourner la chambre [duration] secondes. [synth] : berceuse jouée, ou null. [cryDbfs] : niveau des pleurs
     * au micro (cris de 1 s, pauses de 0,3 s), ou null.
     */
    private fun room(duration: Double, synth: SoundSynth? = null, cryDbfs: Double? = null) {
        repeat((duration * 10).toInt()) {
            val played = ShortArray(synthRate / 10)
            if (synth != null) {
                synth.render(played)
                detector.playback(played, synthRate)
            }
            val heard = ShortArray(rate / 10) { i ->
                val at = i * synthRate.toDouble() / rate
                val k = at.toInt().coerceAtMost(played.size - 2)
                val x = (played[k] + (at - k) * (played[k + 1] - played[k])) / 32_768.0
                bass += (x - bass) * 0.15
                val speaker = x - bass
                delay.addLast(gain * (speaker + 0.05 * speaker * speaker))
                val t = seconds + i.toDouble() / rate
                cryPhase += 2 * PI * (450 + 40 * sin(2 * PI * 3 * t)) / rate
                val cry = if (cryDbfs != null && t % 1.3 < 1.0) {
                    10.0.pow(cryDbfs / 20) * 1.2 * (sin(cryPhase) + 0.7 * sin(2 * cryPhase) + 0.5 * sin(3 * cryPhase) + 0.4 * sin(4 * cryPhase) + 0.3 * sin(6 * cryPhase))
                } else {
                    0.0
                }
                val background = (random.nextDouble() * 2 - 1) * sqrt(3.0) * 10.0.pow(-60 / 20.0)
                ((delay.removeFirst() + cry + background) * 32_767).toInt().coerceIn(-32_768, 32_767).toShort()
            }
            seconds += 0.1
            detector.process(heard, rate)?.let { alerts += seconds to it.kind }
        }
    }

    private fun synth(scape: Soundscape) = SoundSynth(scape, synthRate)

    @Test
    fun `aucune berceuse ne déclenche d'alerte`() {
        for (scape in Soundscape.entries) {
            room(5.0)
            room(75.0, synth(scape))
            assertEquals("$scape", emptyList<Any>(), alerts)
        }
    }

    @Test
    fun `des pleurs pendant chaque berceuse sont reconnus`() {
        for (scape in Soundscape.entries) {
            alerts.clear()
            val synth = synth(scape)
            room(5.0)
            room(30.0, synth)
            assertFalse("$scape", detector.blind)
            assertEquals("$scape", emptyList<Any>(), alerts)
            val start = seconds
            room(15.0, synth, cryDbfs = -18.0)
            assertEquals("$scape", SoundKind.CRY, alerts.firstOrNull()?.second)
            assertTrue("$scape : ${alerts.first().first - start} s", alerts.first().first - start < 12)
            room(40.0)
        }
    }

    @Test
    fun `une berceuse lancée pendant les pleurs ne les fait pas taire`() {
        for (scape in listOf(Soundscape.PINK_NOISE, Soundscape.OCEAN, Soundscape.FRERE_JACQUES)) {
            alerts.clear()
            room(5.0)
            room(4.0, cryDbfs = -18.0)
            room(100.0, synth(scape), cryDbfs = -18.0)
            assertTrue("$scape : $alerts", alerts.size >= 3)
            assertTrue("$scape : $alerts", alerts.count { it.second == SoundKind.CRY } >= 3)
            room(60.0)
        }
    }

    @Test
    fun `monter le volume pendant la berceuse n'alerte pas`() {
        for (scape in listOf(Soundscape.PINK_NOISE, Soundscape.BRAHMS)) {
            val synth = synth(scape)
            gain = 0.15
            room(5.0)
            room(30.0, synth)
            gain = 0.4
            detector.playbackChanged()
            room(40.0, synth)
            assertEquals("$scape", emptyList<Any>(), alerts)
        }
    }

    @Test
    fun `même si personne ne signale le changement de volume`() {
        val synth = synth(Soundscape.PINK_NOISE)
        gain = 0.15
        room(5.0)
        room(30.0, synth)
        gain = 0.4
        room(40.0, synth)
        assertEquals(emptyList<Any>(), alerts)
    }

    @Test
    fun `une berceuse qui couvre tout rend la détection aveugle, et le dit`() {
        gain = 24.0
        room(5.0)
        room(20.0, synth(Soundscape.WHITE_NOISE))
        assertTrue(detector.blind)
        assertEquals(emptyList<Any>(), alerts)
        room(5.0)
        assertFalse(detector.blind)
    }

    @Test
    fun `téléphone en sourdine, la détection reste celle du silence`() {
        gain = 0.0
        val synth = synth(Soundscape.CLAIR_DE_LUNE)
        room(5.0)
        room(20.0, synth)
        assertFalse(detector.blind)
        room(5.0, synth, cryDbfs = -40.0)
        assertEquals(listOf(SoundKind.CRY), alerts.map { it.second })
    }

    @Test
    fun `après la berceuse, tout redevient normal`() {
        room(5.0)
        room(30.0, synth(Soundscape.BRAHMS))
        room(10.0)
        assertEquals(emptyList<Any>(), alerts)
        assertEquals(-60.0, detector.noiseFloorDbfs, 3.0)
        assertEquals(detector.thresholdDbfs, detector.shownThresholdDbfs, 0.0)
        room(4.0, cryDbfs = -40.0)
        assertEquals(listOf(SoundKind.CRY), alerts.map { it.second })
    }
}
