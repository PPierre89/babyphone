package fr.penpenic.babyphone.core.network.remote

import fr.penpenic.babyphone.core.crypto.SecretKeyAeadCipher
import fr.penpenic.babyphone.core.network.SignalingMessage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PayloadSealerTest {

    private val key = ByteArray(32) { it.toByte() }
    private var now = 1_800_000_000_000L
    private val sender = PayloadSealer(SecretKeyAeadCipher(key), clock = { now })
    private val receiver = PayloadSealer(SecretKeyAeadCipher(key), clock = { now })

    private val alert = SignalingMessage(type = SignalingMessage.ALERT, payload = buildJsonObject { put("kind", JsonPrimitive("cry")) })

    /** Ce que le NAS livre : `from` renseigné par le serveur. */
    private fun relay(message: SignalingMessage, from: String = "bebe_chambre_01") = message.copy(from = from)

    @Test
    fun `le contenu traverse le NAS sans y être lisible`() {
        val sealed = sender.seal(alert, from = "bebe_chambre_01", to = "parent_pierre_01")
        assertEquals("parent_pierre_01", sealed.to)
        assertFalse(sealed.encode().contains("cry"))
        val opened = receiver.open(relay(sealed), me = "parent_pierre_01")!!
        assertEquals("cry", (opened.payload as JsonObject)["kind"]!!.jsonPrimitive.content)
    }

    @Test
    fun `un message rejoué est refusé`() {
        val sealed = relay(sender.seal(alert, "bebe_chambre_01", "parent_pierre_01"))
        receiver.open(sealed, "parent_pierre_01")!!
        assertNull(receiver.open(sealed, "parent_pierre_01"))
    }

    @Test
    fun `le NAS ne peut pas changer l'émetteur, le destinataire ou le type`() {
        val sealed = sender.seal(alert, "bebe_chambre_01", "parent_pierre_01")
        assertNull(receiver.open(relay(sealed, from = "autre_appareil"), "parent_pierre_01"))
        assertNull(receiver.open(relay(sealed), "parent_autre_01"))
        assertNull(receiver.open(relay(sealed.copy(type = SignalingMessage.COMMAND)), "parent_pierre_01"))
    }

    @Test
    fun `un message vu avant un redémarrage est refusé au lancement suivant`() {
        val memory = object : ReplayFloor {
            var value = 0L
            override fun load() = value
            override fun save(sentAt: Long) { value = sentAt }
        }
        val first = PayloadSealer(SecretKeyAeadCipher(key), clock = { now }, floor = memory)
        val captured = relay(sender.seal(alert, "bebe_chambre_01", "parent_pierre_01"))
        first.open(captured, "parent_pierre_01")!!
        first.flush()
        // Redémarrage : nouvelle mémoire des nonces, mais l'horodatage du dernier message accepté est conservé.
        now += 30_000
        val restarted = PayloadSealer(SecretKeyAeadCipher(key), clock = { now }, floor = memory)
        assertNull(restarted.open(captured, "parent_pierre_01"))
        val fresh = relay(sender.seal(alert, "bebe_chambre_01", "parent_pierre_01"))
        assertNotNull(restarted.open(fresh, "parent_pierre_01"))
    }

    @Test
    fun `un message trop ancien est refusé`() {
        val sealed = relay(sender.seal(alert, "bebe_chambre_01", "parent_pierre_01"))
        now += 10 * 60_000
        assertNull(receiver.open(sealed, "parent_pierre_01"))
    }

    @Test
    fun `des horloges décalées sont signalées, dans les deux sens`() {
        var babyClock = now + 5 * 60_000
        val baby = PayloadSealer(SecretKeyAeadCipher(key), clock = { babyClock })
        assertNull(receiver.open(relay(baby.seal(alert, "bebe_chambre_01", "parent_pierre_01")), "parent_pierre_01"))
        assertEquals(5 * 60_000L, receiver.clockSkewMs)
        babyClock = now - 3 * 60_000
        assertNull(receiver.open(relay(baby.seal(alert, "bebe_chambre_01", "parent_pierre_01")), "parent_pierre_01"))
        assertEquals(-3 * 60_000L, receiver.clockSkewMs)
        // Horloge remise à l'heure : les messages passent, l'écart n'est plus signalé.
        babyClock = now
        assertNotNull(receiver.open(relay(baby.seal(alert, "bebe_chambre_01", "parent_pierre_01")), "parent_pierre_01"))
        assertNull(receiver.clockSkewMs)
    }

    @Test
    fun `un message d'une autre clé ne peut pas faire croire à des horloges décalées`() {
        val other = PayloadSealer(SecretKeyAeadCipher(ByteArray(32) { 9 }), clock = { now + 10 * 60_000 })
        assertNull(receiver.open(relay(other.seal(alert, "bebe_chambre_01", "parent_pierre_01")), "parent_pierre_01"))
        assertNull(receiver.clockSkewMs)
    }

    @Test
    fun `une autre clé de lien ne peut pas ouvrir`() {
        val other = PayloadSealer(SecretKeyAeadCipher(ByteArray(32) { 9 }), clock = { now })
        assertNull(other.open(relay(sender.seal(alert, "bebe_chambre_01", "parent_pierre_01")), "parent_pierre_01"))
    }

    @Test
    fun `serveurs ICE du NAS`() {
        val servers = RemoteSignaling.parseIceServers(
            JsonArray(
                listOf(
                    buildJsonObject {
                        put("urls", JsonArray(listOf(JsonPrimitive("turn:nas.exemple.fr:3478"), JsonPrimitive("http://pirate"))))
                        put("username", JsonPrimitive("1800000000:parent"))
                        put("credential", JsonPrimitive("abc"))
                    },
                    buildJsonObject { put("urls", JsonArray(listOf(JsonPrimitive("ftp://x")))) },
                ),
            ),
        )
        assertEquals(1, servers.size)
        assertEquals(listOf("turn:nas.exemple.fr:3478"), servers.single().urls)
    }
}
