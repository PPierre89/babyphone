package fr.penpenic.babyphone.core.network

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** État du téléphone bébé, envoyé aux parents à la connexion puis toutes les 30 s et à chaque changement. */
@Serializable
data class BabyStatus(
    val battery: Int? = null,
    val charging: Boolean? = null,
    val listeners: Int = 0,
    /** Ambiance sonore en cours (nom de Soundscape), ou null. */
    val lullaby: String? = null,
    /** Fin prévue, sur l'horloge du téléphone bébé (gardée pour les parents pas encore à jour) : voir [lullabyLeftMs]. */
    val lullabyEndsAtMillis: Long? = null,
    /** Temps restant de la berceuse (ms) : indifférent à l'heure réglée sur chaque téléphone. */
    val lullabyLeftMs: Long? = null,
    /**
     * Volume du téléphone bébé (0..1) : berceuses et voix des parents. `null` : version trop ancienne pour qu'un parent
     * le règle ([CommandPayload.VOLUME]) ou lance les berceuses récentes.
     */
    val volume: Double? = null,
    val nightLight: Boolean = false,
    /** L'écran du téléphone bébé est-il visible (veilleuse affichable) ? */
    val screenVisible: Boolean = false,
    val detectionPaused: Boolean = false,
    /** Le micro ne donne plus aucun son (appel en cours, autre application) : [detectionPaused] est vrai aussi. */
    val micLost: Boolean = false,
    val sensitivity: String? = null,
    val camera: Boolean = false,
    /** Détection de mouvement active, et sa sensibilité. */
    val motion: Boolean = false,
    val motionSensitivity: String? = null,
    /** Lumière dans la chambre (lux), si le téléphone a un capteur de luminosité. */
    val lightLux: Int? = null,
    /** Température de la pièce (°C), seulement si le téléphone a un vrai capteur de température ambiante. */
    val temperatureC: Double? = null,
    /** Nom du téléphone bébé (« Chambre de Léa ») : un renommage s'affiche aussitôt chez les parents. */
    val name: String? = null,
    /**
     * Adresse et port sur le Wi-Fi (« 192.168.1.20:41234 ») : un parent passé par le NAS retrouve ainsi le Wi-Fi, même
     * si la box bloque la découverte automatique. Chiffrée comme le reste, le NAS ne la lit pas.
     */
    val lan: String? = null,
)

/**
 * Alerte du téléphone bébé : `kind` vaut [KIND_CRY], [KIND_NOISE] ou [KIND_MOTION].
 * Pour un mouvement, [levelDbfs] porte la part de l'image qui a bougé (en %).
 */
@Serializable
data class AlertPayload(val kind: String, val levelDbfs: Double, val at: Long) {
    companion object {
        const val KIND_CRY = "cry"
        const val KIND_NOISE = "noise"
        const val KIND_MOTION = "motion"
    }
}

/**
 * Commande d'un parent : [action] vaut [LULLABY], [VOLUME], [NIGHT_LIGHT], [SENSITIVITY]…
 * Les champs inutiles pour une action sont ignorés ; le bébé valide chaque valeur.
 */
@Serializable
data class CommandPayload(
    val action: String,
    val scape: String? = null,
    val minutes: Int? = null,
    val volume: Double? = null,
    val on: Boolean? = null,
    val color: String? = null,
    val brightness: Double? = null,
    val level: String? = null,
    val name: String? = null,
) {
    companion object {
        const val LULLABY = "lullaby"

        /** Volume du téléphone bébé : `volume` de 0 à 1, à tout moment, berceuse en cours ou non. */
        const val VOLUME = "volume"
        const val NIGHT_LIGHT = "nightlight"
        const val SENSITIVITY = "sensitivity"

        /** Le parent parle (`on = true`) ou a fini : le téléphone bébé ne joue le son reçu que pendant ce temps. */
        const val TALK = "talk"

        /** Le parent affiche (`on = true`) ou quitte l'indicateur de bruit : le bébé envoie son niveau tant qu'il est affiché. */
        const val LEVELS = "levels"

        /** Détection de mouvement : `on`, et `level` = sensibilité (LOW, MEDIUM, HIGH). */
        const val MOTION = "motion"

        /** Le parent donne son nom (`name`) à chaque connexion et quand il le change. */
        const val NAME = "name"
    }
}

/**
 * Niveau sonore de la chambre (dBFS), envoyé deux fois par seconde aux parents, en écoute comme en veille :
 * de quoi afficher un indicateur de bruit sans transmettre le son.
 *
 * @param threshold seuil de détection courant (bruit de fond + sensibilité).
 */
@Serializable
data class LevelPayload(val db: Double, val threshold: Double)

private val payloadJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

fun <T> encodePayload(serializer: KSerializer<T>, value: T): JsonElement = payloadJson.encodeToJsonElement(serializer, value)

/** Décode un payload ; `null` s'il est absent ou malformé (message d'un pair d'une autre version, par exemple). */
fun <T> SignalingMessage.decodePayload(serializer: KSerializer<T>): T? =
    payload?.let { runCatching { payloadJson.decodeFromJsonElement(serializer, it) }.getOrNull() }

fun BabyStatus.toMessage() = SignalingMessage(type = SignalingMessage.STATUS, payload = encodePayload(BabyStatus.serializer(), this))
fun AlertPayload.toMessage() = SignalingMessage(type = SignalingMessage.ALERT, payload = encodePayload(AlertPayload.serializer(), this))
fun LevelPayload.toMessage() = SignalingMessage(type = SignalingMessage.LEVEL, payload = encodePayload(LevelPayload.serializer(), this))
fun CommandPayload.toMessage() = SignalingMessage(type = SignalingMessage.COMMAND, payload = encodePayload(CommandPayload.serializer(), this))
