package fr.penpenic.babyphone.feature.parent

import android.content.Context
import fr.penpenic.babyphone.core.crypto.AndroidDeviceKeyStore
import fr.penpenic.babyphone.core.crypto.AndroidLinkKeyStore
import fr.penpenic.babyphone.core.crypto.PairingProof
import fr.penpenic.babyphone.core.crypto.Secrets
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.data.DeviceRole
import fr.penpenic.babyphone.core.data.PairedDevice
import fr.penpenic.babyphone.core.media.payloadObject
import fr.penpenic.babyphone.core.network.SignalingMessage
import fr.penpenic.babyphone.core.network.lan.LanSignalingClient
import fr.penpenic.babyphone.core.network.tls.PinnedTls
import fr.penpenic.babyphone.feature.pairing.PairingMessages
import fr.penpenic.babyphone.feature.pairing.PairingPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

/**
 * Appairage côté parent, une fois le QR code lu :
 * TLS vers le téléphone bébé avec sa clé épinglée (lue dans le QR code), preuve de lecture du QR code,
 * réception de la clé de lien. Rien ne passe par Internet.
 */
object ParentPairing {

    sealed interface Outcome {
        data class Paired(val baby: PairedDevice) : Outcome
        data class Failed(val reason: String) : Outcome
    }

    suspend fun pair(context: Context, payload: PairingPayload): Outcome = withContext(Dispatchers.IO) {
        val store = BabyphoneStore.get(context)
        val identity = AndroidDeviceKeyStore.get(context)
        val cfg = store.current()
        val tls = PinnedTls.context(identity) { key -> key.contentEquals(payload.publicKey) }
        try {
            coroutineScope {
                val connection = LanSignalingClient.connect(payload.lanHost, payload.lanPort, tls, payload.deviceId, this)
                try {
                    val proof = PairingProof.compute(payload.secret, identity.publicKey(), cfg.deviceId, payload.deviceId)
                    connection.send(PairingMessages.request(cfg.deviceId, cfg.deviceName, proof))
                    val reply = withTimeoutOrNull(REPLY_TIMEOUT_MS) {
                        connection.incoming.first { it.type == SignalingMessage.PAIR_ACCEPT || it.type == SignalingMessage.PAIR_REJECT }
                    } ?: return@coroutineScope Outcome.Failed("Pas de réponse du téléphone bébé")
                    if (reply.type == SignalingMessage.PAIR_REJECT) {
                        return@coroutineScope Outcome.Failed(reply.payloadObject()["reason"]?.jsonPrimitive?.contentOrNull ?: "Appairage refusé")
                    }
                    val accept = PairingMessages.parseAccept(reply.payloadObject())
                    if (accept == null || accept.babyId != payload.deviceId || accept.familyId != payload.familyId) {
                        return@coroutineScope Outcome.Failed("Réponse incohérente du téléphone bébé")
                    }
                    AndroidLinkKeyStore.save(accept.babyId, accept.linkKey)
                    val baby = PairedDevice(
                        id = accept.babyId,
                        name = accept.babyName,
                        role = DeviceRole.BABY,
                        publicKey = Secrets.b64(payload.publicKey),
                        pairedAtMillis = System.currentTimeMillis(),
                        familyId = accept.familyId,
                        serverUrl = accept.serverUrl ?: payload.serverUrl,
                        lanHost = payload.lanHost,
                        lanPort = payload.lanPort,
                    )
                    store.upsert(baby)
                    Outcome.Paired(baby)
                } finally {
                    connection.close()
                }
            }
        } catch (e: IOException) {
            Outcome.Failed("Téléphone bébé injoignable : vérifiez que les deux téléphones sont sur le même Wi-Fi")
        }
    }

    private const val REPLY_TIMEOUT_MS = 10_000L
}
