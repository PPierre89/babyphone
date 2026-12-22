package fr.penpenic.babyphone.feature.parent

import fr.penpenic.babyphone.core.data.ListenMode
import fr.penpenic.babyphone.core.network.AlertPayload
import fr.penpenic.babyphone.core.network.BabyStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParentScreenLogicTest {

    @Test
    fun `duree d'ecoute lisible pour le test de 8 h`() {
        assertEquals("0 h 00 min 05 s", formatDuration(5_000))
        assertEquals("8 h 03 min 07 s", formatDuration((8 * 3600 + 3 * 60 + 7) * 1000L))
        assertEquals("0 h 00 min 00 s", formatDuration(-10))
    }

    @Test
    fun `le halo passe aux pleurs puis revient au calme une minute après la dernière alerte`() {
        val receivedAt = 10_000_000L
        val snapshot = ListenSnapshot(status = ListenStatus.WATCHING, lastAlert = AlertPayload(AlertPayload.KIND_CRY, -25.0, receivedAt))
        assertEquals(AlertPayload.KIND_CRY, recentAlert(snapshot, receivedAt + 5_000)?.kind)
        assertEquals(AlertPayload.KIND_CRY, recentAlert(snapshot, receivedAt + RECENT_ALERT_MS - 1)?.kind)
        assertNull(recentAlert(snapshot, receivedAt + RECENT_ALERT_MS))
        assertEquals("12 s", formatSince(12_000))
    }

    @Test
    fun `en écoute continue, la liaison sans le son n'est pas « alertes seules »`() {
        val watching = ListenSnapshot(status = ListenStatus.WATCHING, mode = ListenMode.CONTINUOUS)
        assertEquals(R.string.parent_halo_audio_connecting, haloTopLine(watching))
        assertEquals(R.string.parent_halo_watching, haloTopLine(watching.copy(mode = ListenMode.ALERTS_ONLY)))
        assertEquals(R.string.parent_halo_audio_connecting, haloTopLine(watching.copy(mode = ListenMode.ALERTS_ONLY, listenNow = true)))
        assertEquals(R.string.parent_halo_listening, haloTopLine(watching.copy(status = ListenStatus.LISTENING)))
        assertNull(haloTopLine(watching.copy(status = ListenStatus.RECONNECTING)))
    }

    @Test
    fun `« calme depuis » part de la dernière alerte ou de la reprise de la surveillance`() {
        val alert = AlertPayload(AlertPayload.KIND_CRY, -25.0, 5_000)
        val snapshot = ListenSnapshot(status = ListenStatus.WATCHING, startedAtMillis = 0)
        assertNull("rien reçu du téléphone bébé", calmSince(snapshot))
        assertEquals(1_000L, calmSince(snapshot.copy(watchedSinceMillis = 1_000)))
        assertEquals(5_000L, calmSince(snapshot.copy(watchedSinceMillis = 1_000, lastAlert = alert)))
        assertEquals("berceuse après l'alerte", 9_000L, calmSince(snapshot.copy(watchedSinceMillis = 9_000, lastAlert = alert)))
    }

    @Test
    fun `une berceuse ou un parent qui parle met la surveillance en pause`() {
        assertFalse(BabyStatus().isPaused())
        assertTrue(BabyStatus(lullaby = "OCEAN", detectionPaused = true).isPaused())
        assertTrue(BabyStatus(detectionPaused = true).isPaused())
        // Le téléphone bébé écoute pendant la berceuse : « Calme » veut encore dire quelque chose.
        assertFalse(BabyStatus(lullaby = "OCEAN").isPaused())
    }
}
