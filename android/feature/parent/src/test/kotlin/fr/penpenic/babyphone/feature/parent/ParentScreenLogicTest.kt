package fr.penpenic.babyphone.feature.parent

import org.junit.Assert.assertEquals
import org.junit.Test

class ParentScreenLogicTest {

    @Test
    fun `duree d'ecoute lisible pour le test de 8 h`() {
        assertEquals("0 h 00 min 05 s", formatDuration(5_000))
        assertEquals("8 h 03 min 07 s", formatDuration((8 * 3600 + 3 * 60 + 7) * 1000L))
        assertEquals("0 h 00 min 00 s", formatDuration(-10))
    }
}
