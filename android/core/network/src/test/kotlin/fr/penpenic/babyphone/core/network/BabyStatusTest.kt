package fr.penpenic.babyphone.core.network

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Les deux téléphones ne sont pas toujours à la même version. */
class BabyStatusTest {

    @Test
    fun `état d'un téléphone bébé plus ancien`() {
        val payload = buildJsonObject {
            put("battery", JsonPrimitive(80))
            put("lullaby", JsonPrimitive("OCEAN"))
            put("lullabyEndsAtMillis", JsonPrimitive(1_000L))
        }
        val status = SignalingMessage(type = SignalingMessage.STATUS, payload = payload).decodePayload(BabyStatus.serializer())!!
        assertEquals(1_000L, status.lullabyEndsAtMillis)
        assertNull(status.lullabyLeftMs)
        assertNull(status.lan)
        assertNull("volume non réglable d'ici", status.volume)
        assertFalse(status.micLost)
    }

    @Test
    fun `aller et retour, et champ inconnu ignoré`() {
        val status = BabyStatus(lullabyLeftMs = 600_000, volume = 0.47, micLost = true, detectionPaused = true, lan = "192.168.1.20:41234")
        val sent = status.toMessage()
        assertEquals(status, sent.decodePayload(BabyStatus.serializer()))
        val newer = sent.copy(payload = buildJsonObject {
            sent.payload!!.jsonObject.forEach { (key, value) -> put(key, value) }
            put("futur", JsonPrimitive(true))
        })
        assertEquals(status, newer.decodePayload(BabyStatus.serializer()))
    }
}
