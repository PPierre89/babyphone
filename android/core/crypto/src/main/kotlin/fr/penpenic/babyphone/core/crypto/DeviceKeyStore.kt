package fr.penpenic.babyphone.core.crypto

import java.security.PrivateKey
import java.security.cert.X509Certificate

/**
 * Identité cryptographique de l'appareil.
 *
 * La clé privée ne quitte jamais le matériel sécurisé du téléphone : on peut seulement obtenir
 * la clé publique (partagée lors de l'appairage), faire signer des données, et confier la clé
 * à la pile TLS du système (qui la fait signer par le Keystore sans jamais la lire).
 */
interface DeviceKeyStore {
    /** Clé publique encodée en X.509 (SubjectPublicKeyInfo). Crée la paire de clés au premier appel. */
    fun publicKey(): ByteArray

    /** Signature ECDSA P-256 / SHA-256 au format DER. */
    fun sign(data: ByteArray): ByteArray

    /** Référence opaque à la clé privée, pour le TLS local entre téléphones appairés. */
    fun tlsPrivateKey(): PrivateKey

    /** Certificat auto-signé associé à la clé ; seule sa clé publique compte (épinglage). */
    fun tlsCertificate(): X509Certificate
}
