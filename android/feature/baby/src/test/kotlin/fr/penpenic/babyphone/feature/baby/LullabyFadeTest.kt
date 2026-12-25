package fr.penpenic.babyphone.feature.baby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LullabyFadeTest {

    private val fade = LullabyFade().apply { start(0, 60_000) }

    private fun gain(at: Long) = fade.gain(at)!!

    @Test
    fun `monte au début et descend en fin de minuterie`() {
        assertEquals(0.0, gain(0), 0.0)
        assertEquals(0.5, gain(1_500), 1e-9)
        assertEquals(1.0, gain(3_000), 0.0)
        assertEquals(1.0, gain(50_000), 0.0)
        assertEquals(0.5, gain(55_000), 1e-9)
        assertEquals(0.0, gain(60_000), 0.0)
        assertNull(fade.gain(60_300))
    }

    @Test
    fun `l'arrêt s'éteint en 3 s, sans saut`() {
        fade.leave(20_000, LullabyFade.STOP_MS)
        assertEquals(1.0, gain(20_000), 0.0)
        var before = 1.0
        for (at in 20_000L..23_000L step 100) {
            assertTrue(before - gain(at) < 0.04)
            before = gain(at)
        }
        assertEquals(0.0, gain(23_000), 0.0)
        assertNotNull(fade.gain(23_200))
        assertNull(fade.gain(23_300))
    }

    @Test
    fun `une autre berceuse raccourcit l'extinction, jamais l'inverse`() {
        fade.leave(20_000, LullabyFade.STOP_MS)
        fade.leave(20_100, LullabyFade.SWITCH_MS)
        assertNull(fade.gain(21_000))
        fade.leave(20_200, LullabyFade.STOP_MS)
        assertNull(fade.gain(21_000))
    }
}
