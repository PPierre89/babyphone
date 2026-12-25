package fr.penpenic.babyphone.feature.baby

import fr.penpenic.babyphone.core.detection.SoundKind
import fr.penpenic.babyphone.core.media.Soundscape
import fr.penpenic.babyphone.core.ui.SoundLevel
import fr.penpenic.babyphone.feature.pairing.PairingPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Veilleuse affichée sur l'écran du téléphone bébé. */
data class NightLight(val color: NightLightColor, val brightness: Float)

enum class NightLightColor(val argb: Long) {
    /** Ambre : la lumière qui perturbe le moins le sommeil. */
    WARM(0xFFFF9A3C),
    RED(0xFFE5483C),
    BLUE(0xFF4A78D8),
    GREEN(0xFF4CAF7A),
    ;

    companion object {
        fun fromName(name: String?) = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}

/** Accès à distance (NAS) tel qu'affiché sur le téléphone bébé. */
enum class RemoteStatus { DISABLED, CONNECTING, ONLINE, OFFLINE, REFUSED }

data class BabySnapshot(
    val running: Boolean = false,
    val lastDetectionAtMillis: Long? = null,
    val lastDetectionKind: SoundKind? = null,
    val localListeners: Int = 0,
    val remoteListeners: Int = 0,
    val address: String? = null,
    /** QR code d'appairage affiché, ou null. */
    val pairing: PairingPayload? = null,
    /** Dernier appairage réussi : nom du parent (pour le message de confirmation). */
    val pairedParentName: String? = null,
    val pairingError: String? = null,
    val lullaby: Soundscape? = null,
    val lullabyEndsAtMillis: Long? = null,
    /** Volume de ce téléphone (0..1), ou null tant qu'il n'a pas été lu. */
    val volume: Double? = null,
    /** La berceuse couvre les pleurs : la détection ne peut rien garantir. */
    val lullabyTooLoud: Boolean = false,
    /** Plus aucun son du micro depuis 20 s : la chambre n'est pas surveillée. */
    val micLost: Boolean = false,
    val nightLight: NightLight? = null,
    val remote: RemoteStatus = RemoteStatus.DISABLED,
    val remoteDetail: String? = null,
    val cameraOn: Boolean = false,
    /** Un parent parle (bouton « Parler ») : seul moment où ce téléphone joue du son reçu. */
    val parentTalking: Boolean = false,
    val motionOn: Boolean = false,
    val lastMotionAtMillis: Long? = null,
)

/** État de la surveillance, partagé entre le service et l'écran (même processus). */
object BabyMonitorState {
    private val _snapshot = MutableStateFlow(BabySnapshot())
    val snapshot: StateFlow<BabySnapshot> = _snapshot.asStateFlow()

    /** L'écran du téléphone bébé est-il au premier plan (la veilleuse n'est visible que dans ce cas) ? */
    private val _screenVisible = MutableStateFlow(false)
    val screenVisible: StateFlow<Boolean> = _screenVisible.asStateFlow()

    /** Niveau sonore, à part : il change plusieurs fois par seconde. */
    private val _level = MutableStateFlow(SoundLevel())
    val level: StateFlow<SoundLevel> = _level.asStateFlow()

    internal fun update(transform: (BabySnapshot) -> BabySnapshot) = _snapshot.update(transform)

    internal fun onLevel(db: Double, thresholdDbfs: Double, nowMillis: Long) = _level.update { it.plus(db, thresholdDbfs, nowMillis) }

    fun setScreenVisible(visible: Boolean) {
        _screenVisible.value = visible
    }

    /** Éteint la veilleuse depuis l'écran du bébé (appui). */
    fun dismissNightLight() = _snapshot.update { it.copy(nightLight = null) }

    internal fun reset() {
        _snapshot.value = BabySnapshot()
        _level.value = SoundLevel()
    }
}
