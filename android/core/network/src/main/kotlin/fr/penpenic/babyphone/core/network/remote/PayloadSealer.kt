package fr.penpenic.babyphone.core.network.remote

import fr.penpenic.babyphone.core.crypto.AeadCipher
import fr.penpenic.babyphone.core.crypto.Secrets
import fr.penpenic.babyphone.core.network.SignalingMessage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.math.abs

/**
 * Scelle le contenu des messages qui passent par le NAS (chiffrement de bout en bout, AES-256-GCM
 * avec la clé de lien du couple bébé/parent).
 *
 * - Données associées : type, émetteur et destinataire. Le NAS ne peut ni lire le contenu,
 *   ni le modifier, ni le présenter comme venant d'un autre appareil ou d'un autre type.
 * - Anti-rejeu : horodatage dans le contenu chiffré (± [maxSkewMs]) et mémoire des nonces récents.
 *   La mémoire des nonces disparaît au redémarrage de l'application : [floor] garde l'horodatage du dernier
 *   message accepté, et tout message envoyé avant lui est refusé au lancement suivant.
 */
class PayloadSealer(
    private val cipher: AeadCipher,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxSkewMs: Long = 120_000,
    private val floor: ReplayFloor? = null,
) {
    private val seen = LinkedHashMap<String, Long>()

    /** Horodatage (horloge de l'émetteur) du dernier message accepté lors d'un lancement précédent. */
    private val startFloor = floor?.load() ?: 0L
    private var newest = startFloor
    private var savedAt = 0L

    /**
     * Écart d'horloge (ms, positif si l'émetteur avance) du dernier message authentique refusé pour sa date,
     * ou `null` si le dernier message a été accepté. Sert seulement à expliquer une liaison muette : un ancien
     * message rejoué par le NAS donnerait aussi un écart, il ne doit donc jamais assouplir le contrôle.
     */
    @Volatile
    var clockSkewMs: Long? = null
        private set

    fun seal(message: SignalingMessage, from: String, to: String): SignalingMessage {
        val plain = buildJsonObject {
            put("t", JsonPrimitive(clock()))
            message.payload?.let { put("p", it) }
        }
        val blob = cipher.seal(json.encodeToString(JsonObject.serializer(), plain).toByteArray(), aad(message.type, from, to))
        return message.copy(to = to, from = null, payload = buildJsonObject { put(FIELD, JsonPrimitive(Secrets.b64(blob))) })
    }

    /** Message en clair, ou `null` s'il est altéré, rejoué, trop ancien ou d'un autre lien. */
    fun open(message: SignalingMessage, me: String): SignalingMessage? {
        val from = message.from ?: return null
        val text = (message.payload as? JsonObject)?.get(FIELD)?.jsonPrimitive?.contentOrNull ?: return null
        val blob = Secrets.unb64(text) ?: return null
        val plain = cipher.open(blob, aad(message.type, from, me)) ?: return null
        val obj = runCatching { json.parseToJsonElement(String(plain)) as? JsonObject }.getOrNull() ?: return null
        val sentAt = obj["t"]?.jsonPrimitive?.longOrNull ?: return null
        val now = clock()
        if (abs(now - sentAt) > maxSkewMs) {
            clockSkewMs = sentAt - now
            return null
        }
        if (sentAt <= startFloor) return null
        val nonce = Secrets.b64(blob.copyOf(NONCE_BYTES))
        synchronized(seen) {
            val iterator = seen.entries.iterator()
            while (iterator.hasNext()) {
                if (now - iterator.next().value > 2 * maxSkewMs) iterator.remove() else break
            }
            if (seen.put(nonce, now) != null) return null
            if (sentAt > newest) {
                newest = sentAt
                // Écrit au plus toutes les 5 s : les messages de niveau sonore arrivent plusieurs fois par seconde.
                if (floor != null && now - savedAt >= SAVE_EVERY_MS) {
                    floor.save(newest)
                    savedAt = now
                }
            }
        }
        clockSkewMs = null
        return message.copy(payload = obj["p"])
    }

    /** Enregistre le dernier horodatage accepté (à l'arrêt de la liaison). */
    fun flush() {
        synchronized(seen) { if (newest > startFloor) floor?.save(newest) }
    }

    private fun aad(type: String, from: String, to: String) = "babyphone-seal-v1|$type|$from|$to".toByteArray()

    private companion object {
        const val FIELD = "sealed"
        const val NONCE_BYTES = 12
        const val SAVE_EVERY_MS = 5_000L
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** Mémoire durable de l'anti-rejeu : dernier horodatage accepté d'un appareil appairé. */
interface ReplayFloor {
    fun load(): Long
    fun save(sentAt: Long)
}
