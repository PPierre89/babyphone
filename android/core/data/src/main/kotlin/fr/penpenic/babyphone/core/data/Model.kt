package fr.penpenic.babyphone.core.data

import kotlinx.serialization.Serializable

enum class DeviceRole { BABY, PARENT }

/**
 * Sensibilité de la détection : écart (dB) au-dessus du bruit de fond de la chambre pour le son,
 * proportion de l'image qui doit bouger pour le mouvement.
 */
enum class Sensitivity(val marginDb: Double, val motionFraction: Double) {
    LOW(18.0, 0.06),
    MEDIUM(12.0, 0.025),
    HIGH(7.0, 0.01),
}

/** Ce qui déclenche une notification sur le téléphone parent. */
enum class AlertFilter { CRY_ONLY, ANY_NOISE, NONE }

/** Écoute continue (le son en permanence) ou alertes seules (très économe). */
enum class ListenMode { CONTINUOUS, ALERTS_ONLY }

/**
 * Thème du téléphone parent. AUTO : Nuit de 20 h à 7 h, et à toute heure si le système est sombre ;
 * NIGHT : toujours Nuit ; SYSTEM : comme le réglage du téléphone. Le téléphone bébé est toujours en Nuit.
 */
enum class ThemeMode { AUTO, NIGHT, SYSTEM }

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
    /**
     * Version du format, pour corriger les réglages par défaut des versions précédentes.
     * Absente des configurations enregistrées avant la v2, d'où la valeur 1 par défaut.
     */
    val configVersion: Int = 1,
    val deviceId: String,
    val deviceName: String,
    /** Côté bébé : famille créée au premier appairage. */
    val familyId: String? = null,
    /** Côté bébé : adresse du NAS (`wss://…`) pour l'accès à distance. */
    val serverUrl: String? = null,
    /** Côté bébé : code d'enrôlement du NAS, effacé dès que la famille est créée. */
    val enrollmentToken: String? = null,
    val remoteEnrolled: Boolean = false,
    /**
     * Côté bébé : port du serveur Wi-Fi, repris à chaque démarrage. Il changeait à chaque fois, et un parent dont la
     * box bloque la découverte automatique ne retrouvait plus le téléphone bébé.
     */
    val lanServerPort: Int? = null,
    val sensitivity: Sensitivity = Sensitivity.MEDIUM,
    val alertFilter: AlertFilter = AlertFilter.ANY_NOISE,
    /** Côté parent : dernier mode d'écoute choisi, proposé en premier au lancement suivant. */
    val listenMode: ListenMode = ListenMode.CONTINUOUS,
    /** Côté parent : thème de l'application (voir [ThemeMode]). */
    val themeMode: ThemeMode = ThemeMode.AUTO,
    val useFrontCamera: Boolean = false,
    /** Côté bébé : détection de mouvement par la caméra (désactivée par défaut : la caméra reste allumée). */
    val motionDetection: Boolean = false,
    val motionSensitivity: Sensitivity = Sensitivity.MEDIUM,
    /** Côté parent : amplification du son reçu (1 = normal), pour entendre un bébé qui chuchote. */
    val listenGain: Double = 1.0,
    /** Côté parent : dernière berceuse lancée (nom de Soundscape), que le bouton « Berceuse » relance. */
    val lullaby: String? = null,
    val paired: List<PairedDevice> = emptyList(),
) {
    fun device(id: String): PairedDevice? = paired.firstOrNull { it.id == id }
    fun deviceByKey(publicKey: String): PairedDevice? = paired.firstOrNull { it.publicKey == publicKey }
    val babies: List<PairedDevice> get() = paired.filter { it.role == DeviceRole.BABY }
    val parents: List<PairedDevice> get() = paired.filter { it.role == DeviceRole.PARENT }

    /** Met à niveau une configuration enregistrée par une version précédente. */
    fun migrated(): LocalConfig {
        var cfg = this
        // v2 : on prévient pour tout bruit par défaut (« pleurs seulement » laissait passer des alertes utiles).
        if (cfg.configVersion < 2 && cfg.alertFilter == AlertFilter.CRY_ONLY) cfg = cfg.copy(alertFilter = AlertFilter.ANY_NOISE)
        return if (cfg.configVersion == CURRENT_VERSION) cfg else cfg.copy(configVersion = CURRENT_VERSION)
    }

    companion object {
        const val CURRENT_VERSION = 2
    }
}
