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

    /** Le volume suit le doigt du parent : un saut d'un bloc à l'autre s'entendrait comme un craquement. */
    @Test
    fun `changer le volume ne craque pas`() {
        val steady = SoundSynth(Soundscape.BRAHMS)
        val moved = SoundSynth(Soundscape.BRAHMS)
        val a = ShortArray(2_205)
        val b = ShortArray(2_205)
        repeat(30) {
            steady.render(a)
            moved.render(b)
        }
        val last = b.last()
        moved.volume = 0.2
        steady.render(a)
        moved.render(b)
        assertTrue(abs(b.first() - last) <= abs(a.first() - last) + 40)
        assertTrue(abs(b.last() - 0.2 * a.last()) <= 2)
    }

    /** Un haut-parleur de téléphone ne rend presque rien sous 200 Hz : l'ancien battement (55 Hz) y était muet. */
    @Test
    fun `chaque ambiance s'entend sur un haut-parleur de téléphone`() {
        Soundscape.entries.forEach { scape ->
            val buffer = ShortArray(22_050 * 20)
            SoundSynth(scape).render(buffer)
            var low = 0.0
            var lower = 0.0
            var energy = 0.0
            for (v in buffer) {
                val x = v / 32_768.0
                low += (x - low) * 0.055 // passe-haut du 2e ordre vers 200 Hz
                val y = x - low
                lower += (y - lower) * 0.055
                energy += (y - lower) * (y - lower)
            }
            val dbfs = 10 * kotlin.math.log10(energy / buffer.size)
            assertTrue("$scape : $dbfs dBFS", dbfs > -36)
        }
    }

    @Test
    fun `les noms enregistrés se relisent`() {
        assertTrue(Soundscape.fromName("BRAHMS") == Soundscape.BRAHMS)
        assertTrue(Soundscape.fromName("inconnu") == null)
    }
}
