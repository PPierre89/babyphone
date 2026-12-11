package fr.penpenic.babyphone.feature.pairing

import fr.penpenic.babyphone.core.crypto.Secrets
import fr.penpenic.babyphone.core.network.SignalingMessage
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Échange d'appairage, dans le tunnel TLS ouvert grâce au QR code :
 *
 * 1. parent → bébé `pair_request` : identifiant, nom, preuve HMAC du secret liée à la clé TLS du parent ;
 * 2. bébé → parent `pair_accept` : clé de lien (256 bits) pour les échanges via le NAS, ou `pair_reject`.
 */
object PairingMessages {

    data class Request(val deviceId: String, val name: String, val proof: ByteArray)

    data class Accept(val familyId: String, val babyId: String, val babyName: String, val linkKey: ByteArray, val serverUrl: String?)

    fun request(deviceId: String, name: String, proof: ByteArray) = SignalingMessage(
        type = SignalingMessage.PAIR_REQUEST,
        payload = buildJsonObject {
            put("deviceId", JsonPrimitive(deviceId))
            put("name", JsonPrimitive(name.take(40)))
            put("proof", JsonPrimitive(Secrets.b64(proof)))
        },
    )

    fun parseRequest(payload: JsonObject): Request? {
        val id = payload.string("deviceId")?.takeIf { ID.matches(it) } ?: return null
        val name = payload.string("name")?.trim()?.take(40)?.ifEmpty { null } ?: "Parent"
        val proof = payload.string("proof")?.let(Secrets::unb64) ?: return null
        return Request(id, name, proof)
    }

    fun accept(accept: Accept) = SignalingMessage(
        type = SignalingMessage.PAIR_ACCEPT,
        payload = buildJsonObject {
            put("familyId", JsonPrimitive(accept.familyId))
            put("babyId", JsonPrimitive(accept.babyId))
            put("babyName", JsonPrimitive(accept.babyName))
            put("linkKey", JsonPrimitive(Secrets.b64(accept.linkKey)))
            accept.serverUrl?.let { put("serverUrl", JsonPrimitive(it)) }
        },
    )

    fun parseAccept(payload: JsonObject): Accept? {
        val family = payload.string("familyId")?.takeIf { ID.matches(it) } ?: return null
        val baby = payload.string("babyId")?.takeIf { ID.matches(it) } ?: return null
        val name = payload.string("babyName")?.take(40) ?: "Bébé"
        val key = payload.string("linkKey")?.let(Secrets::unb64)?.takeIf { it.size == 32 } ?: return null
        val server = payload.string("serverUrl")?.takeIf { it.startsWith("wss://") }
        return Accept(family, baby, name, key, server)
    }

    fun reject(reason: String) = SignalingMessage(
        type = SignalingMessage.PAIR_REJECT,
        payload = buildJsonObject { put("reason", JsonPrimitive(reason)) },
    )

    private val ID = Regex("^[A-Za-z0-9_-]{8,64}$")

    private fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.contentOrNull
}
