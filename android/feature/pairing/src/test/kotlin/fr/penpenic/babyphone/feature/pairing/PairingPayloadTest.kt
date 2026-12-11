package fr.penpenic.babyphone.feature.pairing

import fr.penpenic.babyphone.core.crypto.PairingProof
import fr.penpenic.babyphone.core.network.SignalingMessage
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingPayloadTest {

    private val now = 1_800_000_000L
    private val payload = PairingPayload(
        familyId = "famille_test_0001",
        deviceId = "bebe_chambre_01",
        deviceName = "Chambre de Léa",
        publicKey = ByteArray(91) { it.toByte() },
        lanHost = "192.168.1.20",
        lanPort = 41234,
        secret = ByteArray(32) { (it * 7).toByte() },
        expiresAtEpochSec = now + 120,
        serverUrl = "wss://babyphone.exemple.fr",
    )

    private fun reason(uri: String) = (PairingPayload.parse(uri, now) as PairingPayload.ParseResult.Invalid).reason

    @Test
    fun `aller-retour complet`() {
        val parsed = (PairingPayload.parse(payload.toUri(), now) as PairingPayload.ParseResult.Valid).payload
        assertEquals(payload.familyId, parsed.familyId)
        assertEquals(payload.deviceId, parsed.deviceId)
        assertEquals("Chambre de Léa", parsed.deviceName)
        assertArrayEquals(payload.publicKey, parsed.publicKey)
        assertEquals("192.168.1.20", parsed.lanHost)
        assertEquals(41234, parsed.lanPort)
        assertArrayEquals(payload.secret, parsed.secret)
        assertEquals("wss://babyphone.exemple.fr", parsed.serverUrl)
    }

    @Test
    fun `sans NAS`() {
        val uri = PairingPayload("famille_test_0001", "bebe_chambre_01", "Bébé", ByteArray(91), "10.0.0.5", 5000, ByteArray(32), now + 60).toUri()
        val parsed = (PairingPayload.parse(uri, now) as PairingPayload.ParseResult.Valid).payload
        assertNull(parsed.serverUrl)
    }

    @Test
    fun `refuse un QR code expiré`() = assertTrue(reason(payload.toUri().replace("exp=${now + 120}", "exp=${now - 1}")).contains("expiré"))

    @Test
    fun `refuse une validité anormalement longue`() =
        assertEquals("Durée de validité anormale", reason(payload.toUri().replace("exp=${now + 120}", "exp=${now + 86_400}")))

    @Test
    fun `refuse un serveur non chiffré`() =
        assertTrue(reason(payload.toUri().replace("wss%3A", "ws%3A")).contains("wss://"))

    @Test
    fun `refuse un secret trop court`() =
        assertEquals("Secret d'appairage invalide", reason(payload.toUri().replace(Regex("sec=[^&]+"), "sec=AAAA")))

    @Test
    fun `refuse un autre schéma`() = assertEquals("Ce n'est pas un QR code Babyphone", reason("https://exemple.fr/pair?v=2"))

    @Test
    fun `refuse l'ancienne version`() = assertTrue(reason(payload.toUri().replace("v=2", "v=1")).contains("incompatible"))

    @Test
    fun `refuse un identifiant avec caractères spéciaux`() =
        assertEquals("Identifiant de famille invalide", reason(payload.toUri().replace("famille_test_0001", "a%2F..%2F..%2Fetc")))

    @Test
    fun `refuse une adresse Wi-Fi invalide`() =
        assertEquals("Adresse Wi-Fi invalide", reason(payload.toUri().replace("192.168.1.20", "999.168.1.20")))

    @Test
    fun `le secret n'apparaît pas dans toString`() =
        assertFalse(payload.toString().contains("sec") || payload.toString().contains("secret"))

    @Test
    fun `messages d'appairage`() {
        val proof = PairingProof.compute(payload.secret, ByteArray(91) { 1 }, "parent_pierre_01", payload.deviceId)
        val request = PairingMessages.request("parent_pierre_01", "Pierre", proof)
        assertEquals(SignalingMessage.PAIR_REQUEST, request.type)
        val parsed = PairingMessages.parseRequest(request.payload as JsonObject)!!
        assertTrue(PairingProof.verify(payload.secret, ByteArray(91) { 1 }, parsed.deviceId, payload.deviceId, parsed.proof))
        assertFalse(PairingProof.verify(payload.secret, ByteArray(91) { 2 }, parsed.deviceId, payload.deviceId, parsed.proof))

        val accept = PairingMessages.accept(PairingMessages.Accept("famille_test_0001", "bebe_chambre_01", "Chambre", ByteArray(32) { 3 }, null))
        val back = PairingMessages.parseAccept(accept.payload as JsonObject)!!
        assertArrayEquals(ByteArray(32) { 3 }, back.linkKey)
        assertNull(PairingMessages.parseAccept(JsonObject(emptyMap())))
    }
}
