package fr.penpenic.babyphone.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceNamesTest {

    @Test
    fun `nom nettoyé`() {
        assertEquals("Chambre de Léa", DeviceNames.clean("  Chambre   de\tLéa \n"))
        assertEquals("Papa", DeviceNames.clean("Pa\u0000pa"))
    }

    @Test
    fun `vide ou absent`() {
        assertNull(DeviceNames.clean(null))
        assertNull(DeviceNames.clean("   "))
        assertNull(DeviceNames.clean("\u0007"))
    }

    @Test
    fun `40 caractères au plus`() {
        val long = "a".repeat(39) + " bcd"
        assertEquals("a".repeat(39), DeviceNames.clean(long))
        assertEquals(DeviceNames.MAX_LENGTH, DeviceNames.clean("x".repeat(100))?.length)
    }
}
