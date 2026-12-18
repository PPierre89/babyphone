package fr.penpenic.babyphone.core.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertSame
import org.junit.Test

class DownmixTest {

    @Test
    fun `le mono passe tel quel`() {
        val mono = shortArrayOf(1, -2, 3)
        assertSame(mono, WebRtcEngine.downmix(mono, 1))
    }

    @Test
    fun `la stéréo est mélangée au lieu d'être jetée`() {
        val stereo = shortArrayOf(100, 300, -200, -400, Short.MAX_VALUE, Short.MAX_VALUE)
        assertArrayEquals(shortArrayOf(200, -300, Short.MAX_VALUE), WebRtcEngine.downmix(stereo, 2))
    }
}
