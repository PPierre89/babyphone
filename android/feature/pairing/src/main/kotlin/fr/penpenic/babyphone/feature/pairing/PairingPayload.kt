package fr.penpenic.babyphone.feature.pairing

import fr.penpenic.babyphone.core.crypto.Secrets
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Contenu du QR code d'appairage affiché par le téléphone bébé, valable 2 minutes.
 *
 * Format : `babyphone://pair?v=2&fam=…&dev=…&name=…&key=…&lan=IP:port&sec=…&exp=…[&srv=wss://…]`
 * - `key` : clé publique X.509 du téléphone bébé (base64url) : le parent l'épinglera pour le TLS ;
 * - `sec` : secret à usage unique de 256 bits ; il ne circule jamais sur le réseau, le parent s'en
 *   sert seulement pour calculer une preuve (voir PairingProof) ;
 * - `srv` : adresse du NAS, si l'accès à distance est configuré.
 *
 * Le QR code est le canal de confiance : il passe par les yeux (la caméra), pas par le Wi-Fi.
 */
class PairingPayload(
    val familyId: String,
    val deviceId: String,
    val deviceName: String,
    val publicKey: ByteArray,
    val lanHost: String,
    val lanPort: Int,
    val secret: ByteArray,
    val expiresAtEpochSec: Long,
    val serverUrl: String? = null,
) {
    fun toUri(): String = buildString {
        append("$SCHEME://$HOST?v=$VERSION")
        append("&fam=").append(enc(familyId))
        append("&dev=").append(enc(deviceId))
        append("&name=").append(enc(deviceName))
        append("&key=").append(Secrets.b64(publicKey))
        append("&lan=").append(enc("$lanHost:$lanPort"))
        append("&sec=").append(Secrets.b64(secret))
        append("&exp=").append(expiresAtEpochSec)
        serverUrl?.let { append("&srv=").append(enc(it)) }
    }

    // Ne jamais journaliser le secret.
    override fun toString(): String = "PairingPayload(family=$familyId, device=$deviceId, lan=$lanHost:$lanPort, server=$serverUrl)"

    sealed interface ParseResult {
        class Valid(val payload: PairingPayload) : ParseResult
        data class Invalid(val reason: String) : ParseResult
    }

    companion object {
        const val SCHEME = "babyphone"
        const val HOST = "pair"
        const val VERSION = 2
        const val VALIDITY_SECONDS = 120L
        const val SECRET_BYTES = 32
        private val ID_PATTERN = Regex("^[A-Za-z0-9_-]{8,64}$")
        private val LAN_PATTERN = Regex("""^(\d{1,3}(?:\.\d{1,3}){3}):(\d{1,5})$""")

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        fun parse(text: String, nowEpochSec: Long): ParseResult {
            val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return ParseResult.Invalid("QR code illisible")
            if (uri.scheme != SCHEME || uri.host != HOST) return ParseResult.Invalid("Ce n'est pas un QR code Babyphone")

            val params = uri.rawQuery.orEmpty().split("&").mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) null else part.substring(0, i) to runCatching { URLDecoder.decode(part.substring(i + 1), "UTF-8") }.getOrDefault("")
            }.toMap()

            if (params["v"] != VERSION.toString()) return ParseResult.Invalid("Version de l'application incompatible : mettez les deux téléphones à jour")
            val family = params["fam"]?.takeIf { ID_PATTERN.matches(it) } ?: return ParseResult.Invalid("Identifiant de famille invalide")
            val device = params["dev"]?.takeIf { ID_PATTERN.matches(it) } ?: return ParseResult.Invalid("Identifiant d'appareil invalide")
            val name = params["name"]?.trim()?.take(40)?.takeIf { it.isNotEmpty() } ?: "Bébé"
            val key = params["key"]?.let(Secrets::unb64)?.takeIf { it.size in 60..200 } ?: return ParseResult.Invalid("Clé publique invalide")
            val lan = params["lan"]?.let(LAN_PATTERN::matchEntire) ?: return ParseResult.Invalid("Adresse Wi-Fi invalide")
            val (host, portText) = lan.destructured
            if (host.split('.').any { it.toInt() > 255 }) return ParseResult.Invalid("Adresse Wi-Fi invalide")
            val port = portText.toInt().takeIf { it in 1..65535 } ?: return ParseResult.Invalid("Adresse Wi-Fi invalide")
            val secret = params["sec"]?.let(Secrets::unb64)?.takeIf { it.size == SECRET_BYTES } ?: return ParseResult.Invalid("Secret d'appairage invalide")
            val exp = params["exp"]?.toLongOrNull() ?: return ParseResult.Invalid("Date d'expiration absente")
            if (exp < nowEpochSec) return ParseResult.Invalid("QR code expiré, affichez-en un nouveau")
            if (exp > nowEpochSec + VALIDITY_SECONDS + 30) return ParseResult.Invalid("Durée de validité anormale")
            val server = params["srv"]?.let { srv ->
                srv.takeIf { it.startsWith("wss://") } ?: return ParseResult.Invalid("Le serveur doit utiliser une connexion chiffrée (wss://)")
            }
            return ParseResult.Valid(PairingPayload(family, device, name, key, host, port, secret, exp, server))
        }
    }
}
