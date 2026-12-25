package fr.penpenic.babyphone.feature.parent

import fr.penpenic.babyphone.core.data.ListenMode
import fr.penpenic.babyphone.core.network.AlertPayload
import fr.penpenic.babyphone.core.network.BabyStatus
import fr.penpenic.babyphone.core.network.CommandPayload
import fr.penpenic.babyphone.core.network.LevelPayload
import fr.penpenic.babyphone.core.network.Transport
import fr.penpenic.babyphone.core.ui.SoundLevel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.webrtc.EglBase
import org.webrtc.VideoTrack

enum class ListenStatus {
    IDLE,
    CONNECTING,

    /** Liaison établie : alertes et état reçus, sans le son (veille). */
    WATCHING,

    /** Le son de la chambre arrive. */
    LISTENING,
    RECONNECTING,
    UNREACHABLE,
}

data class ListenSnapshot(
    val status: ListenStatus = ListenStatus.IDLE,
    val babyId: String? = null,
    val babyName: String? = null,
    val mode: ListenMode = ListenMode.CONTINUOUS,
    val transport: Transport? = null,
    /** Le parent a demandé à écouter maintenant, en mode veille. */
    val listenNow: Boolean = false,
    val videoRequested: Boolean = false,
    val video: VideoTrack? = null,
    val talking: Boolean = false,
    /** Début de l'écoute (durée affichée, test de 8 h). */
    val startedAtMillis: Long? = null,
    /** Nombre de coupures depuis le début. */
    val interruptions: Int = 0,
    val latencyMs: Int? = null,
    val lossPercent: Double? = null,
    /** Le son passe par le relais TURN du NAS. */
    val relayed: Boolean = false,
    val baby: BabyStatus? = null,
    /**
     * Dernière alerte reçue. Son `at` est l'heure de **réception sur ce téléphone** : l'horloge du téléphone bébé
     * peut être décalée, et le halo comme le journal la comparent à l'horloge d'ici.
     */
    val lastAlert: AlertPayload? = null,
    /** La chambre est surveillée sans trou depuis ce moment : « Calme depuis… » ne compte jamais une coupure ou une pause. */
    val watchedSinceMillis: Long? = null,
    /** À distance, les messages du bébé sont refusés parce que les deux horloges diffèrent (ms, positif s'il avance). */
    val clockSkewMs: Long? = null,
    /** Le parent a répondu « J'ai vu » à la panne en cours : l'alarme ne sonne plus que pour un rappel. */
    val alarmSeen: Boolean = false,
    /** Alertes de la chambre reportées jusqu'à cette heure (voir [AlertSnooze]), ou null. */
    val snoozedUntilMillis: Long? = null,
)

/** Panne qui empêche toute alerte de pleurs, et que l'application fait sonner jusqu'à « J'ai vu ». */
internal enum class Outage { UNREACHABLE, MIC }

internal fun ListenSnapshot.outage(): Outage? = when {
    status == ListenStatus.UNREACHABLE -> Outage.UNREACHABLE
    baby?.micLost == true && (status == ListenStatus.WATCHING || status == ListenStatus.LISTENING) -> Outage.MIC
    else -> null
}

/** La détection est en pause (un parent parle, ou une berceuse trop forte couvre les pleurs) : le téléphone bébé n'enverra aucune alerte de bruit. */
internal fun BabyStatus.isPaused(): Boolean = detectionPaused

/** Demandes de l'écran au service d'écoute (même processus). */
sealed interface ParentRequest {
    data class ListenNow(val on: Boolean) : ParentRequest
    data class Video(val on: Boolean) : ParentRequest
    data class Talk(val on: Boolean) : ParentRequest
    data class Command(val payload: CommandPayload) : ParentRequest
}

/** État de l'écoute, partagé entre le service et l'écran (même processus). */
object ParentListenState {
    private val _snapshot = MutableStateFlow(ListenSnapshot())
    val snapshot: StateFlow<ListenSnapshot> = _snapshot.asStateFlow()

    private val _requests = MutableSharedFlow<ParentRequest>(extraBufferCapacity = 16)
    val requests: SharedFlow<ParentRequest> = _requests.asSharedFlow()

    /** Contexte OpenGL du moteur WebRTC, pour afficher la vidéo. */
    @Volatile
    var eglBase: EglBase? = null
        internal set

    /** Niveau sonore de la chambre, à part : il change plusieurs fois par seconde. */
    private val _level = MutableStateFlow(SoundLevel())
    val level: StateFlow<SoundLevel> = _level.asStateFlow()

    /** L'écran d'écoute est affiché : le téléphone bébé n'envoie son niveau que dans ce cas (batterie). */
    private val _levelsWanted = MutableStateFlow(false)
    val levelsWanted: StateFlow<Boolean> = _levelsWanted.asStateFlow()

    /**
     * Les souhaits durables (écouter maintenant, vidéo) sont inscrits tout de suite dans l'état : une demande faite
     * pendant une reconnexion, quand personne n'écoute le flux de demandes, s'applique à la liaison suivante
     * au lieu d'être perdue.
     */
    fun request(request: ParentRequest) {
        when (request) {
            is ParentRequest.ListenNow -> update { it.copy(listenNow = request.on) }
            is ParentRequest.Video -> update { it.copy(videoRequested = request.on) }
            else -> Unit
        }
        _requests.tryEmit(request)
    }

    fun setDashboardVisible(visible: Boolean) {
        _levelsWanted.value = visible
    }

    internal fun update(transform: (ListenSnapshot) -> ListenSnapshot) = _snapshot.update(transform)

    internal fun onLevel(level: LevelPayload, nowMillis: Long = System.currentTimeMillis()) =
        _level.update { it.plus(level.db.coerceIn(SoundLevel.SILENCE, 0.0), level.threshold.coerceIn(SoundLevel.SILENCE, 0.0), nowMillis) }

    internal fun clearLevel() {
        _level.value = SoundLevel()
    }

    internal fun reset() {
        _snapshot.value = ListenSnapshot()
        _level.value = SoundLevel()
    }
}
