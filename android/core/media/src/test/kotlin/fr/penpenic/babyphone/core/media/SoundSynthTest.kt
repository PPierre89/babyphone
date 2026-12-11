package fr.penpenic.babyphone.core.media

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SoundSynthTest {

    @Test
    fun `chaque ambiance produit un son audible et sans saturation`() {
        Soundscape.entries.forEach { scape ->
            val synth = SoundSynth(scape)
            val buffer = ShortArray(22_050 * 3)
            synth.render(buffer)
            val peak = buffer.maxOf { abs(it.toInt()) }
            assertTrue("$scape trop faible", peak > 1_000)
            assertTrue("$scape sature", peak < Short.MAX_VALUE)
        }
    }

    @Test
    fun `le volume à zéro donne le silence`() {
        val synth = SoundSynth(Soundscape.PINK_NOISE).apply { volume = 0.0 }
        val buffer = ShortArray(4_096)
        synth.render(buffer)
        assertTrue(buffer.all { it.toInt() == 0 })
    }

    @Test
    fun `les noms enregistrés se relisent`() {
        assertTrue(Soundscape.fromName("BRAHMS") == Soundscape.BRAHMS)
        assertTrue(Soundscape.fromName("inconnu") == null)
    }
}
