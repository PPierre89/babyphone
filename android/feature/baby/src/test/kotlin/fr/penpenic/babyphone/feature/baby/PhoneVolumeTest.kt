package fr.penpenic.babyphone.feature.baby

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneVolumeTest {

    @Test
    fun `le cran le plus proche, et jamais muet sans l'avoir demandé`() {
        assertEquals(0, PhoneVolume.stepFor(0.0, 15))
        assertEquals(1, PhoneVolume.stepFor(0.01, 15))
        assertEquals(8, PhoneVolume.stepFor(0.5, 15))
        assertEquals(15, PhoneVolume.stepFor(1.0, 15))
    }

    @Test
    fun `une valeur hors limites reste dans les limites du téléphone`() {
        assertEquals(0, PhoneVolume.stepFor(-3.0, 25))
        assertEquals(25, PhoneVolume.stepFor(7.0, 25))
    }
}
