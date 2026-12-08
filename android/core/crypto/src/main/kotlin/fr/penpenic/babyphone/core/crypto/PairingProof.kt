package fr.penpenic.babyphone.core.crypto

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Preuve d'appairage : le téléphone parent prouve qu'il a lu le QR code affiché par le téléphone bébé,
 * sans jamais envoyer le secret du QR sur le réseau.
 *
 * preuve = HMAC-SHA256(secret du QR, contexte ‖ clé publique du parent ‖ identifiants)
 *
 * La clé publique du parent est celle qu'il a présentée dans la poignée de main TLS : un intermédiaire
 * qui substituerait sa propre clé ne pourrait pas calculer la preuve correspondante.
 */
object PairingProof {
    private const val CONTEXT = "babyphone-pair-v1"

    fun compute(secret: ByteArray, parentPublicKey: ByteArray, parentId: String, babyId: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        return mac.doFinal(encode(CONTEXT.toByteArray(), parentPublicKey, parentId.toByteArray(), babyId.toByteArray()))
    }

    fun verify(secret: ByteArray, parentPublicKey: ByteArray, parentId: String, babyId: String, proof: ByteArray): Boolean =
        MessageDigest.isEqual(compute(secret, parentPublicKey, parentId, babyId), proof)

    /** Champs préfixés par leur longueur : aucune ambiguïté possible entre deux découpages. */
    private fun encode(vararg parts: ByteArray): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            parts.forEach {
                out.writeInt(it.size)
                out.write(it)
            }
        }
        return bytes.toByteArray()
    }
}

/** Aléa cryptographique et encodage base64url, partagés par les modules. */
object Secrets {
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also { random.nextBytes(it) }

    /** Identifiant aléatoire de 128 bits, en hexadécimal (32 caractères). */
    fun randomId(): String = randomBytes(16).joinToString("") { "%02x".format(it) }

    fun b64(bytes: ByteArray): String = encoder.encodeToString(bytes)

    fun unb64(text: String): ByteArray? = runCatching { decoder.decode(text) }.getOrNull()

    /** Message signé pour s'authentifier auprès du NAS (voir server/signaling/PROTOCOL.md). */
    fun authMessage(familyId: String, deviceId: String, nonce: String): ByteArray =
        "babyphone-auth-v1\n$familyId\n$deviceId\n$nonce".toByteArray()
}
