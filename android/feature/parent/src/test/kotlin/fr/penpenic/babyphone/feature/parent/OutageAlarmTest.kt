package fr.penpenic.babyphone.feature.parent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutageAlarmTest {

    private val alarm = OutageAlarm()

    /** Sonneries (en secondes) de [from] à [to], avec un nouvel essai toutes les [tick] secondes comme dans le service. */
    private fun rings(from: Int, to: Int, tick: Int = 10): List<Int> = (from..to step tick).filter { alarm.shouldRing(it * 1_000L) }

    @Test
    fun `sonne tout de suite, puis toutes les 30 s et non à chaque essai`() {
        assertEquals(listOf(0, 30, 60, 90, 120), rings(0, 120))
    }

    @Test
    fun `s'espace après 5 minutes sans réponse, mais ne s'arrête jamais`() {
        assertEquals(270, rings(0, 290).last())
        assertEquals(listOf(390, 510, 630), rings(300, 700))
    }

    @Test
    fun `« J'ai vu », silence puis rappel toutes les 10 minutes`() {
        assertEquals(listOf(0, 30), rings(0, 40))
        alarm.acknowledge(45_000)
        assertTrue(alarm.seen)
        assertEquals(listOf(650, 1_250), rings(50, 1_300))
    }

    @Test
    fun `une nouvelle panne sonne tout de suite, même après « J'ai vu »`() {
        assertTrue(alarm.shouldRing(0))
        alarm.acknowledge(5_000)
        alarm.over()
        assertFalse(alarm.seen)
        assertTrue(alarm.shouldRing(20_000))
    }

    @Test
    fun `« J'ai vu » sans panne ne fait pas taire la suivante`() {
        alarm.acknowledge(0)
        assertFalse(alarm.seen)
        assertTrue(alarm.shouldRing(1_000))
    }
}
