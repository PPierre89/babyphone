package fr.penpenic.babyphone.feature.parent

import fr.penpenic.babyphone.core.network.AlertPayload
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertDeduplicatorTest {

    private fun cry(at: Long) = AlertPayload(AlertPayload.KIND_CRY, -30.0, at)

    @Test
    fun `une alerte reçue deux fois n'est signalée qu'une fois`() {
        val dedup = AlertDeduplicator()
        assertTrue(dedup.isNew(cry(1_000)))
        assertFalse(dedup.isNew(cry(1_000)))
    }

    @Test
    fun `une horloge du bébé qui recule ne fait plus taire les alertes`() {
        val dedup = AlertDeduplicator()
        assertTrue(dedup.isNew(cry(1_000_000)))
        // Le téléphone bébé se remet à l'heure : ses alertes suivantes sont « plus anciennes ».
        assertTrue(dedup.isNew(cry(400_000)))
        assertTrue(dedup.isNew(cry(430_000)))
    }

    @Test
    fun `même heure, natures différentes`() {
        val dedup = AlertDeduplicator()
        assertTrue(dedup.isNew(cry(5_000)))
        assertTrue(dedup.isNew(AlertPayload(AlertPayload.KIND_MOTION, 3.0, 5_000)))
    }

    @Test
    fun `mémoire bornée`() {
        val dedup = AlertDeduplicator(capacity = 2)
        assertTrue(dedup.isNew(cry(1)))
        assertTrue(dedup.isNew(cry(2)))
        assertTrue(dedup.isNew(cry(3)))
        assertFalse(dedup.isNew(cry(3)))
        assertTrue(dedup.isNew(cry(1))) // oubliée
    }
}
