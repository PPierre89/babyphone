package fr.penpenic.babyphone.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundLevelTest {

    @Test
    fun `l'historique garde la dernière minute`() {
        var level = SoundLevel()
        repeat(200) { level = level.plus(-50.0 + it % 10, -40.0, it * 400L) }
        assertEquals(SoundLevel.HISTORY_POINTS, level.history.size)
        assertEquals(-50f + 199 % 10, level.history.last())
    }

    @Test
    fun `classement par rapport au seuil`() {
        val base = SoundLevel(thresholdDbfs = -40.0, atMillis = 1)
        assertEquals(SoundLevel.Loudness.QUIET, base.copy(db = -60.0).loudness)
        assertEquals(SoundLevel.Loudness.SOFT, base.copy(db = -43.0).loudness)
        assertEquals(SoundLevel.Loudness.NOISE, base.copy(db = -35.0).loudness)
        assertEquals(SoundLevel.Loudness.LOUD, base.copy(db = -20.0).loudness)
    }

    @Test
    fun `mesure périmée`() {
        assertTrue(SoundLevel().isStale(10_000))
        assertFalse(SoundLevel(atMillis = 9_000).isStale(10_000))
        assertTrue(SoundLevel(atMillis = 5_000).isStale(10_000))
        assertEquals(0f, SoundLevel.fraction(-120.0))
        assertEquals(1f, SoundLevel.fraction(0.0))
    }
}
