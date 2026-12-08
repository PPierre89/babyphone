package fr.penpenic.babyphone.core.data

import kotlinx.serialization.Serializable

enum class DeviceRole { BABY, PARENT }

/** Sensibilité de la détection, en seuil de niveau sonore (dBFS). */
enum class Sensitivity(val thresholdDbfs: Double) {
    LOW(-28.0),
    MEDIUM(-36.0),
    HIGH(-44.0),
}

/** Ce qui déclenche une notification sur le téléphone parent. */
enum class AlertFilter { CRY_ONLY, ANY_NOISE, NONE }

/** Écoute continue (le son en permanence) ou veille (seulement les alertes, très économe). */
enum class ListenMode { CONTINUOUS, ALERTS_ONLY }

/**
 * Appareil de confiance, appairé par QR code.
 *
 * @param publicKey clé publique X.509 (base64url) : épinglée pour le TLS local et l'identité.
 * @param familyId côté parent : famille du téléphone bébé (pour le NAS).
 * @param serverUrl côté parent : NAS utilisé par ce téléphone bébé, s'il y en a un.
 */
@Serializable
data class PairedDevice(
    val id: String,
    val name: String,
    val role: DeviceRole,
    val publicKey: String,
    val pairedAtMillis: Long,
    val familyId: String? = null,
    val serverUrl: String? = null,
    val lanHost: String? = null,
    val lanPort: Int? = null,
)

/** Réglages et appairages de ce téléphone, enregistrés localement (jamais sauvegardés dans le cloud). */
@Serializable
data class LocalConfig(
    val deviceId: String,
    val deviceName: String,
    /** Côté bébé : famille créée au premier appairage. */
    val familyId: String? = null,
    /** Côté bébé : adresse du NAS (`wss://…`) pour l'accès à distance. */
    val serverUrl: String? = null,
    /** Côté bébé : code d'enrôlement du NAS, effacé dès que la famille est créée. */
    val enrollmentToken: String? = null,
    val remoteEnrolled: Boolean = false,
    val sensitivity: Sensitivity = Sensitivity.MEDIUM,
    val alertFilter: AlertFilter = AlertFilter.CRY_ONLY,
    val listenMode: ListenMode = ListenMode.CONTINUOUS,
    val useFrontCamera: Boolean = false,
    val paired: List<PairedDevice> = emptyList(),
) {
    fun device(id: String): PairedDevice? = paired.firstOrNull { it.id == id }
    fun deviceByKey(publicKey: String): PairedDevice? = paired.firstOrNull { it.publicKey == publicKey }
    val babies: List<PairedDevice> get() = paired.filter { it.role == DeviceRole.BABY }
    val parents: List<PairedDevice> get() = paired.filter { it.role == DeviceRole.PARENT }
}
