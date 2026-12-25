package fr.penpenic.babyphone.feature.parent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertSnoozeTest {

    private val snooze = AlertSnooze()

    @Test
    fun `sans report, tout sonne`() = assertFalse(snooze.active(0))

    @Test
    fun `se tait 10 minutes, pas une seconde de plus`() {
        snooze.start(1_000)
        assertTrue(snooze.active(1_000))
        assertTrue(snooze.active(600_999))
        assertFalse(snooze.active(601_000))
    }

    @Test
    fun `reporter encore repart pour 10 minutes`() {
        snooze.start(0)
        snooze.start(500_000)
        assertTrue(snooze.active(1_099_999))
        assertFalse(snooze.active(1_100_000))
    }

    @Test
    fun `réactiver rend les alertes tout de suite`() {
        snooze.start(0)
        snooze.cancel()
        assertFalse(snooze.active(1))
    }
}
