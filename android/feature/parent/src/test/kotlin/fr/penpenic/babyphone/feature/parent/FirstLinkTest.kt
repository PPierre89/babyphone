package fr.penpenic.babyphone.feature.parent

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FirstLinkTest {

    private val discarded = mutableListOf<String>()

    /** Chaque chemin aboutit (ou échoue, si `null`) après son délai, et ne s'interrompt pas, comme une connexion TCP. */
    private suspend fun TestScope.race(wifi: Pair<Long, String?>, nas: Pair<Long, String?>, headStart: Long = 3_000) =
        firstLink(backgroundScope, headStart, { path(wifi) }, { path(nas) }, { discarded += it })

    private suspend fun path(result: Pair<Long, String?>): String? = withContext(NonCancellable) {
        delay(result.first)
        result.second
    }

    @Test
    fun `à la maison, le Wi-Fi gagne sans que le NAS soit sollicité`() = runTest {
        assertEquals("wifi", race(300L to "wifi", 100L to "nas"))
        assertEquals(300, currentTime)
        advanceUntilIdle()
        assertEquals(emptyList<String>(), discarded)
    }

    @Test
    fun `en 4G, le NAS répond sans attendre la fin des essais Wi-Fi`() = runTest {
        assertEquals("nas", race(6_500L to null, 400L to "nas", headStart = 0))
        assertEquals(400, currentTime)
    }

    @Test
    fun `sur le Wi-Fi d'un autre, le NAS prend le relais après l'avance`() = runTest {
        assertEquals("nas", race(6_500L to null, 400L to "nas"))
        assertEquals(3_400, currentTime)
    }

    @Test
    fun `NAS absent, le Wi-Fi lent est attendu`() = runTest {
        assertEquals("wifi", race(6_500L to "wifi", 100L to null))
        assertEquals(6_500, currentTime)
    }

    @Test
    fun `aucun chemin`() = runTest {
        assertNull(race(6_500L to null, 6_000L to null))
        assertEquals(9_000, currentTime)
    }

    @Test
    fun `une liaison Wi-Fi arrivée trop tard est refermée`() = runTest {
        assertEquals("nas", race(5_000L to "wifi", 400L to "nas"))
        delay(5_000)
        assertEquals(listOf("wifi"), discarded)
    }
}
