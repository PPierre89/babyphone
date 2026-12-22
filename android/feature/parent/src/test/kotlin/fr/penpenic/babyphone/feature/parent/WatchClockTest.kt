package fr.penpenic.babyphone.feature.parent

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchClockTest {

    private val minute = 60_000L

    @Test
    fun `compte depuis le premier état reçu`() {
        val watch = WatchClock()
        assertEquals(1_000L, watch.watching(1_000))
        assertEquals(1_000L, watch.watching(10 * minute))
    }

    @Test
    fun `une coupure brève ne remet pas le calme à zéro`() {
        val watch = WatchClock()
        watch.watching(0)
        watch.blind(10 * minute)
        assertEquals(0L, watch.watching(10 * minute + 30_000))
    }

    @Test
    fun `une berceuse ou une longue coupure ne compte pas comme du calme`() {
        val watch = WatchClock()
        watch.watching(0)
        watch.blind(10 * minute)
        watch.blind(39 * minute) // l'état « en pause » revient toutes les 30 s : le début du trou ne bouge pas
        assertEquals(40 * minute, watch.watching(40 * minute))
        assertEquals(40 * minute, watch.watching(50 * minute))
    }
}
