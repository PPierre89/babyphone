package fr.penpenic.babyphone.core.crypto

import android.security.keystore.KeyProperties
import android.security.keystore.KeyProtection
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Chiffrement authentifié AES-256-GCM avec la « clé de lien » partagée par deux téléphones appairés.
 * Sert aux messages qui transitent par le NAS : le serveur relaie sans pouvoir lire ni modifier.
 */
interface AeadCipher {
    /** Renvoie `iv (12 octets) ‖ texte chiffré ‖ tag (16 octets)`. */
    fun seal(plaintext: ByteArray, aad: ByteArray): ByteArray

    /** Déchiffre et vérifie ; `null` si le message a été altéré ou ne vient pas de ce lien. */
    fun open(sealed: ByteArray, aad: ByteArray): ByteArray?
}

/** Implémentation logicielle (tests, et chiffrement juste après l'appairage). */
open class SecretKeyAeadCipher(private val key: SecretKey) : AeadCipher {

    constructor(rawKey: ByteArray) : this(SecretKeySpec(rawKey, "AES"))

    override fun seal(plaintext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        initEncrypt(cipher)
        cipher.updateAAD(aad)
        val body = cipher.doFinal(plaintext)
        val iv = cipher.iv
        check(iv.size == IV_BYTES) { "IV inattendu" }
        return iv + body
    }

    override fun open(sealed: ByteArray, aad: ByteArray): ByteArray? {
        if (sealed.size < IV_BYTES + TAG_BYTES) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, sealed, 0, IV_BYTES))
            cipher.updateAAD(aad)
            cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
        } catch (e: GeneralSecurityException) {
            null
        }
    }

    /** Par défaut, IV aléatoire tiré ici ; le Keystore, lui, impose de le générer lui-même. */
    protected open fun initEncrypt(cipher: Cipher) {
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, iv))
    }

    companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
        private val random = SecureRandom()
    }
}

/** Clé AES conservée dans l'Android Keystore : l'IV est tiré par le Keystore (aléa matériel). */
private class KeystoreAeadCipher(key: SecretKey) : SecretKeyAeadCipher(key) {
    private val secret = key

    override fun initEncrypt(cipher: Cipher) {
        cipher.init(Cipher.ENCRYPT_MODE, secret)
    }
}

/** Clés de lien, une par appareil appairé. */
interface LinkKeyStore {
    fun save(peerId: String, rawKey: ByteArray)
    fun cipher(peerId: String): AeadCipher?
    fun delete(peerId: String)
}

/**
 * Clés de lien importées dans l'Android Keystore : une fois rangées, elles ne sont plus lisibles
 * par l'application elle-même, seulement utilisables pour chiffrer et déchiffrer.
 */
object AndroidLinkKeyStore : LinkKeyStore {
    private const val PREFIX = "babyphone_link_"
    private val keyStore: KeyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    override fun save(peerId: String, rawKey: ByteArray) {
        require(rawKey.size == LinkKeys.SIZE_BYTES) { "Clé de lien invalide" }
        val protection = KeyProtection.Builder(KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        keyStore.setEntry(PREFIX + peerId, KeyStore.SecretKeyEntry(SecretKeySpec(rawKey, "AES")), protection)
        rawKey.fill(0)
    }

    override fun cipher(peerId: String): AeadCipher? {
        val key = keyStore.getKey(PREFIX + peerId, null) as? SecretKey ?: return null
        return KeystoreAeadCipher(key)
    }

    override fun delete(peerId: String) {
        if (keyStore.containsAlias(PREFIX + peerId)) keyStore.deleteEntry(PREFIX + peerId)
    }
}

object LinkKeys {
    const val SIZE_BYTES = 32
    private val random = SecureRandom()

    fun generate(): ByteArray = ByteArray(SIZE_BYTES).also { random.nextBytes(it) }
}
