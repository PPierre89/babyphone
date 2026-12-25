package fr.penpenic.babyphone.feature.parent

import fr.penpenic.babyphone.core.media.Soundscape
import fr.penpenic.babyphone.core.network.BabyStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le téléphone parent est souvent mis à jour avant celui du bébé. */
class ParentLullabyTest {

    private val upToDate = BabyStatus(volume = 0.4)
    private val older = BabyStatus()

    @Test
    fun `un téléphone bébé plus ancien ne reçoit que des berceuses qu'il connaît`() {
        assertTrue(Soundscape.BACH_PRELUDE in soundscapesFor(upToDate))
        assertFalse(Soundscape.BACH_PRELUDE in soundscapesFor(older))
        assertEquals(9, soundscapesFor(older).size)
    }

    @Test
    fun `et un niveau modéré, puisqu'on ne peut pas régler son volume d'ici`() {
        assertEquals(0.5, playLullaby(Soundscape.OCEAN, older).volume!!, 0.0)
        assertNull(playLullaby(Soundscape.OCEAN, upToDate).volume)
    }

    @Test
    fun `le bouton relance la dernière berceuse, si ce téléphone bébé la connaît`() {
        assertEquals(Soundscape.BRAHMS, usualLullaby(null, upToDate))
        assertEquals(Soundscape.OCEAN, usualLullaby("OCEAN", older))
        assertEquals(Soundscape.PACHELBEL_CANON, usualLullaby("PACHELBEL_CANON", upToDate))
        assertEquals(Soundscape.BRAHMS, usualLullaby("PACHELBEL_CANON", older))
    }
}
