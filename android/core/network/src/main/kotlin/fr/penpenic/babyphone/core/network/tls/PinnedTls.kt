package fr.penpenic.babyphone.core.network.tls

import fr.penpenic.babyphone.core.crypto.DeviceKeyStore
import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

/** Décide si la clé publique (X.509) présentée par l'autre téléphone est acceptée. */
fun interface PeerTrust {
    fun accepts(publicKey: ByteArray): Boolean
}

/**
 * TLS entre téléphones appairés, sans autorité de certification : chaque côté présente le certificat
 * auto-signé de sa clé Keystore, et n'accepte que les clés publiques échangées lors de l'appairage
 * (épinglage). Authentification mutuelle, confidentialité et intégrité de toute la signalisation locale.
 */
object PinnedTls {
    private const val ALIAS = "device"

    /** TLS 1.3 quand le système le propose (Android 10+), sinon TLS 1.2. Jamais en dessous. */
    val PROTOCOLS = listOf("TLSv1.3", "TLSv1.2")

    fun context(identity: DeviceKeyStore, trust: PeerTrust): SSLContext =
        context(identity::tlsPrivateKey, identity::tlsCertificate, trust)

    fun context(privateKey: () -> PrivateKey, certificate: () -> X509Certificate, trust: PeerTrust): SSLContext {
        val keyManager = object : X509ExtendedKeyManager() {
            private fun alias(keyType: String?) = ALIAS.takeIf { keyType == null || keyType.startsWith("EC") }
            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = alias(keyType)?.let { arrayOf(it) }
            override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = alias(keyType)?.let { arrayOf(it) }
            override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) =
                keyType.orEmpty().firstNotNullOfOrNull { alias(it) }
            override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = alias(keyType)
            override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) =
                keyType.orEmpty().firstNotNullOfOrNull { alias(it) }
            override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = alias(keyType)
            override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(certificate())
            override fun getPrivateKey(alias: String?): PrivateKey = privateKey()
        }

        val trustManager = object : X509ExtendedTrustManager() {
            private fun check(chain: Array<out X509Certificate>?) {
                val key = chain?.firstOrNull()?.publicKey?.encoded ?: throw CertificateException("Aucun certificat présenté")
                if (!trust.accepts(key)) throw CertificateException("Appareil non appairé")
            }
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain)
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain)
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain)
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain)
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        return SSLContext.getInstance("TLS").apply { init(arrayOf(keyManager), arrayOf(trustManager), SecureRandom()) }
    }

    /** Restreint la socket aux versions sûres de TLS. */
    fun harden(socket: SSLSocket) {
        val enabled = PROTOCOLS.filter { it in socket.supportedProtocols }
        if (enabled.isNotEmpty()) socket.enabledProtocols = enabled.toTypedArray()
    }

    /** Clé publique présentée par l'autre côté, après la poignée de main. */
    fun peerPublicKey(socket: SSLSocket): ByteArray =
        (socket.session.peerCertificates.first() as X509Certificate).publicKey.encoded
}
