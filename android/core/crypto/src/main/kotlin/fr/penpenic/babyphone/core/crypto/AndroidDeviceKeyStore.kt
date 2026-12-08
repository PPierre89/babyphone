package fr.penpenic.babyphone.core.crypto

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.ProviderException
import java.security.Signature
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec

/**
 * Clé d'appareil stockée dans l'Android Keystore, non exportable.
 *
 * ECDSA P-256 est retenu car disponible dans le Keystore dès Android 8 (minSdk 26),
 * contrairement à Ed25519 (Android 13+). StrongBox est utilisé quand le téléphone en dispose.
 *
 * La clé autorise aussi le condensat « NONE » : la pile TLS d'Android (Conscrypt) calcule elle-même
 * le SHA-256 puis demande au Keystore de signer le condensat. Sans cela, le TLS local échouerait.
 */
class AndroidDeviceKeyStore private constructor(private val context: Context) : DeviceKeyStore {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    override fun publicKey(): ByteArray = tlsCertificate().publicKey.encoded

    override fun sign(data: ByteArray): ByteArray = Signature.getInstance(SIGNATURE_ALGORITHM).run {
        initSign(tlsPrivateKey())
        update(data)
        sign()
    }

    override fun tlsPrivateKey(): PrivateKey {
        ensureKeyPair()
        return keyStore.getKey(ALIAS, null) as PrivateKey
    }

    override fun tlsCertificate(): X509Certificate {
        ensureKeyPair()
        return keyStore.getCertificate(ALIAS) as X509Certificate
    }

    /** Efface l'identité (réinitialisation complète) : tous les appairages devront être refaits. */
    fun reset() {
        if (keyStore.containsAlias(ALIAS)) keyStore.deleteEntry(ALIAS)
    }

    @Synchronized
    private fun ensureKeyPair() {
        if (keyStore.containsAlias(ALIAS)) return
        val wantsStrongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        if (!wantsStrongBox) {
            generate(strongBox = false)
            return
        }
        // StrongBoxUnavailableException n'existe qu'à partir d'Android 9 : on attrape sa classe
        // parente pour ne pas casser le chargement de la classe sur Android 8.
        try {
            generate(strongBox = true)
        } catch (e: ProviderException) {
            generate(strongBox = false)
        }
    }

    private fun generate(strongBox: Boolean) {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
            .apply { if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setIsStrongBoxBacked(true) }
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE).run {
            initialize(spec)
            generateKeyPair()
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "babyphone_device_key_v2"
        private const val SIGNATURE_ALGORITHM = "SHA256withECDSA"

        @Volatile
        private var instance: AndroidDeviceKeyStore? = null

        fun get(context: Context): AndroidDeviceKeyStore =
            instance ?: synchronized(this) { instance ?: AndroidDeviceKeyStore(context.applicationContext).also { instance = it } }
    }
}
