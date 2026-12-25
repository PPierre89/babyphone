package fr.penpenic.babyphone.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ScoreTest {

    private val scores = Soundscape.entries.filter { it.isMelody }.associateWith { it.score!!.invoke() }

    @Test
    fun `les noms de notes`() {
        assertEquals(60, ScoreBuilder.midi("C4"))
        assertEquals(66, ScoreBuilder.midi("F#4"))
        assertEquals(58, ScoreBuilder.midi("Bb3"))
    }

    @Test
    fun `une mesure fausse ne passe pas`() {
        val builder = ScoreBuilder(bpm = 60.0, beats = 3.0)
        assertThrows(IllegalArgumentException::class.java) { builder.section(Voice(Instrument.PIANO, 0.5, "C4 D4")) }
        assertThrows(IllegalArgumentException::class.java) {
            builder.section(Voice(Instrument.PIANO, 0.5, "C4 D4 E4"), Voice(Instrument.HARP, 0.5, "C3:3 | G2:3"))
        }
    }

    /** Toutes les partitions se lisent (mesures justes, voix de même longueur) et durent assez pour ne pas lasser. */
    @Test
    fun `chaque berceuse dure plus d'une minute`() = scores.forEach { (scape, score) ->
        assertTrue("$scape : ${score.seconds} s", score.seconds in 60.0..200.0)
    }

    @Test
    fun `aucune note n'est transposée de plus de trois demi-tons`() = scores.forEach { (scape, score) ->
        score.notes.forEach { note ->
            val stretch = abs(note.instrument.nearest(note.midi) - note.midi)
            assertTrue("$scape : note ${note.midi} de ${note.instrument}", stretch <= 3)
        }
    }

    @Test
    fun `le début de « Au clair de la lune » est le bon air`() {
        val melody = scores.getValue(Soundscape.CLAIR_DE_LUNE).notes.filter { it.midi >= 72 }.take(11).map { it.midi - 72 }
        assertEquals(listOf(0, 0, 0, 2, 4, 2, 0, 4, 2, 2, 0), melody)
    }
}
