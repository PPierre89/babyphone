package fr.penpenic.babyphone.core.media

import fr.penpenic.babyphone.core.network.SignalingMessage
import fr.penpenic.babyphone.core.network.remote.IceServerConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** État d'une session d'écoute, tel qu'affiché aux parents. */
enum class SessionState { CONNECTING, CONNECTED, INTERRUPTED, FAILED, CLOSED }

/**
 * Une session audio (et vidéo à la demande) entre le téléphone bébé et un téléphone parent.
 *
 * Négociation : le parent envoie une offre — audio en réception (ou réception + émission s'il veut
 * pouvoir parler), vidéo en réception s'il la demande ; le bébé y attache son micro et sa caméra.
 * Changer d'avis (activer la vidéo) = nouvelle session : plus simple et plus robuste qu'une renégociation.
 * Les candidats ICE arrivés avant la description distante sont mis en attente.
 *
 * Le son et l'image sont chiffrés par DTLS-SRTP ; l'empreinte DTLS voyage dans la signalisation,
 * elle-même authentifiée (TLS local épinglé, ou scellée de bout en bout via le NAS).
 */
class MediaPeerSession(
    engine: WebRtcEngine,
    iceServers: List<IceServerConfig>,
    private val send: (SignalingMessage) -> Boolean,
) {
    private val _state = MutableStateFlow(SessionState.CONNECTING)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _remoteVideo = MutableStateFlow<VideoTrack?>(null)

    /** Image du téléphone bébé, côté parent, quand la vidéo a été demandée. */
    val remoteVideo: StateFlow<VideoTrack?> = _remoteVideo.asStateFlow()

    private val pendingCandidates = mutableListOf<IceCandidate>()
    private var remoteDescriptionSet = false
    private var audioTransceiver: RtpTransceiver? = null

    @Volatile
    private var remoteAudio: AudioTrack? = null

    @Volatile
    private var playbackGain = 1.0

    /**
     * Amplification du son reçu (1 = normal, jusqu'à 10) : « écoute renforcée » pour entendre un bébé
     * qui chuchote. Elle amplifie aussi le bruit de fond.
     */
    fun setPlaybackGain(gain: Double) {
        playbackGain = gain.coerceIn(0.0, 10.0)
        remoteAudio?.setVolume(playbackGain)
    }

    private val peer: PeerConnection = engine.createPeerConnection(
        object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) {
                val _ = send(SignalingMessage(type = SignalingMessage.ICE, payload = candidate.toJson()))
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                if (_state.value == SessionState.CLOSED) return
                _state.value = when (newState) {
                    PeerConnection.PeerConnectionState.NEW,
                    PeerConnection.PeerConnectionState.CONNECTING -> SessionState.CONNECTING
                    PeerConnection.PeerConnectionState.CONNECTED -> SessionState.CONNECTED
                    PeerConnection.PeerConnectionState.DISCONNECTED -> SessionState.INTERRUPTED
                    PeerConnection.PeerConnectionState.FAILED -> SessionState.FAILED
                    PeerConnection.PeerConnectionState.CLOSED -> SessionState.CLOSED
                }
            }

            override fun onTrack(transceiver: RtpTransceiver) {
                when (val track = transceiver.receiver.track()) {
                    is VideoTrack -> _remoteVideo.value = track
                    is AudioTrack -> {
                        track.setVolume(playbackGain)
                        remoteAudio = track
                    }
                }
            }

            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
            override fun onAddStream(stream: MediaStream) = Unit
            override fun onRemoveStream(stream: MediaStream) = Unit
            override fun onDataChannel(channel: DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) = Unit
        },
        iceServers,
    )

    /**
     * Côté parent : propose une session.
     * @param video demande l'image de la caméra du bébé.
     * @param talkback prépare un canal pour parler au bébé (le micro ne s'ouvre qu'avec [setTalking]).
     * @param everySound écoute renforcée : le bébé transmet aussi les sons très faibles (voir [OpusTuning]).
     */
    suspend fun startAsListener(video: Boolean, talkback: Boolean, everySound: Boolean = false) {
        val direction = if (talkback) RtpTransceiver.RtpTransceiverDirection.SEND_RECV else RtpTransceiver.RtpTransceiverDirection.RECV_ONLY
        audioTransceiver = peer.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, RtpTransceiver.RtpTransceiverInit(direction))
        if (video) {
            peer.addTransceiver(
                MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY),
            )
        }
        // Les réglages Opus de l'offre s'appliquent au son que le bébé nous envoie (voir [OpusTuning]).
        val offer = peer.awaitCreate(offer = true).tunedForBabyphone(everySound)
        peer.awaitSetLocal(offer)
        val _ = send(SignalingMessage(type = SignalingMessage.OFFER, payload = offer.toJson()))
    }

    /**
     * Côté parent : parler au bébé (appui maintenu). Sans piste, WebRTC n'ouvre pas le micro.
     * Pendant qu'on parle, le son de la chambre est coupé pour éviter l'écho.
     */
    fun setTalking(talking: Boolean, microphone: AudioTrack?) {
        audioTransceiver?.sender?.setTrack(if (talking) microphone else null, false)
        remoteAudio?.setEnabled(!talking)
    }

    /** Côté bébé : répond à l'offre d'un parent avec le micro, et la caméra si l'offre la demande. */
    suspend fun answer(offerPayload: JsonObject, microphone: AudioTrack, camera: () -> VideoTrack?) {
        val offer = sessionDescription(SessionDescription.Type.OFFER, offerPayload)
        peer.awaitSetRemote(offer)
        onRemoteDescriptionSet()
        peer.addTrack(microphone, listOf(STREAM_ID))
        if (offer.description.contains("m=video")) camera()?.let { peer.addTrack(it, listOf(STREAM_ID)) }
        val answer = peer.awaitCreate(offer = false).tunedForBabyphone()
        peer.awaitSetLocal(answer)
        val _ = send(SignalingMessage(type = SignalingMessage.ANSWER, payload = answer.toJson()))
    }

    /** Côté parent : applique la réponse du bébé. */
    suspend fun applyAnswer(answerPayload: JsonObject) {
        peer.awaitSetRemote(sessionDescription(SessionDescription.Type.ANSWER, answerPayload))
        onRemoteDescriptionSet()
    }

    fun addRemoteCandidate(payload: JsonObject) {
        val candidate = runCatching {
            IceCandidate(
                payload.getValue("sdpMid").jsonPrimitive.content,
                payload.getValue("sdpMLineIndex").jsonPrimitive.int,
                payload.getValue("candidate").jsonPrimitive.content,
            )
        }.getOrNull() ?: return
        synchronized(pendingCandidates) {
            if (!remoteDescriptionSet) {
                pendingCandidates += candidate
                return
            }
        }
        peer.addIceCandidate(candidate)
    }

    /** Statistiques brutes pour l'estimation de latence (voir [LatencyEstimator]). */
    suspend fun sample(): StatsSample = suspendCancellableCoroutine { cont ->
        peer.getStats { report -> cont.resume(StatsSample.from(report)) }
    }

    fun close() {
        if (_state.value == SessionState.CLOSED) return
        _state.value = SessionState.CLOSED
        _remoteVideo.value = null
        peer.dispose()
    }

    private fun onRemoteDescriptionSet() {
        val queued = synchronized(pendingCandidates) {
            remoteDescriptionSet = true
            pendingCandidates.toList().also { pendingCandidates.clear() }
        }
        queued.forEach { peer.addIceCandidate(it) }
    }

    private companion object {
        const val STREAM_ID = "babyphone"

        fun SessionDescription.toJson() = buildJsonObject { put("sdp", JsonPrimitive(description)) }

        fun SessionDescription.tunedForBabyphone(everySound: Boolean = false) = SessionDescription(type, OpusTuning.apply(description, everySound))

        fun sessionDescription(type: SessionDescription.Type, payload: JsonObject) =
            SessionDescription(type, payload.getValue("sdp").jsonPrimitive.content)

        fun IceCandidate.toJson() = buildJsonObject {
            put("sdpMid", JsonPrimitive(sdpMid))
            put("sdpMLineIndex", JsonPrimitive(sdpMLineIndex))
            put("candidate", JsonPrimitive(sdp))
        }

        suspend fun PeerConnection.awaitCreate(offer: Boolean): SessionDescription =
            suspendCancellableCoroutine { cont ->
                val observer = object : SdpObserver {
                    override fun onCreateSuccess(description: SessionDescription) = cont.resume(description)
                    override fun onCreateFailure(error: String?) =
                        cont.resumeWithException(IllegalStateException("Création SDP impossible : $error"))
                    override fun onSetSuccess() = Unit
                    override fun onSetFailure(error: String?) = Unit
                }
                if (offer) createOffer(observer, MediaConstraints()) else createAnswer(observer, MediaConstraints())
            }

        suspend fun PeerConnection.awaitSetLocal(description: SessionDescription) =
            awaitSet { observer -> setLocalDescription(observer, description) }

        suspend fun PeerConnection.awaitSetRemote(description: SessionDescription) =
            awaitSet { observer -> setRemoteDescription(observer, description) }

        suspend fun awaitSet(block: (SdpObserver) -> Unit): Unit = suspendCancellableCoroutine { cont ->
            block(object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription) = Unit
                override fun onCreateFailure(error: String?) = Unit
                override fun onSetSuccess() = cont.resume(Unit)
                override fun onSetFailure(error: String?) =
                    cont.resumeWithException(IllegalStateException("Description SDP refusée : $error"))
            })
        }
    }
}

/** Extrait de RTCStats utile pour la latence et la qualité. */
data class StatsSample(
    val roundTripSeconds: Double?,
    val jitterBufferDelaySeconds: Double?,
    val jitterBufferEmittedCount: Double?,
    val packetsReceived: Double?,
    val packetsLost: Double?,
    /** Chemin réseau : `true` si le son passe par le relais TURN du NAS. */
    val relayed: Boolean = false,
) {
    companion object {
        fun from(report: org.webrtc.RTCStatsReport): StatsSample {
            var rtt: Double? = null
            var jbDelay: Double? = null
            var jbCount: Double? = null
            var received: Double? = null
            var lost: Double? = null
            var localCandidate: String? = null
            for (stats in report.statsMap.values) {
                val m = stats.members
                when (stats.type) {
                    "candidate-pair" -> if (m["nominated"] == true && m["state"] == "succeeded") {
                        rtt = (m["currentRoundTripTime"] as? Number)?.toDouble() ?: rtt
                        localCandidate = m["localCandidateId"] as? String
                    }
                    "inbound-rtp" -> if (m["kind"] == "audio") {
                        jbDelay = (m["jitterBufferDelay"] as? Number)?.toDouble()
                        jbCount = (m["jitterBufferEmittedCount"] as? Number)?.toDouble()
                        received = (m["packetsReceived"] as? Number)?.toDouble()
                        lost = (m["packetsLost"] as? Number)?.toDouble()
                    }
                }
            }
            val relayed = localCandidate?.let { report.statsMap[it]?.members?.get("candidateType") == "relay" } ?: false
            return StatsSample(rtt, jbDelay, jbCount, received, lost, relayed)
        }
    }
}

/** Accès pratique au payload JSON d'un message. */
fun SignalingMessage.payloadObject(): JsonObject = (payload as? JsonObject) ?: payload?.let { runCatching { it.jsonObject }.getOrNull() } ?: JsonObject(emptyMap())
