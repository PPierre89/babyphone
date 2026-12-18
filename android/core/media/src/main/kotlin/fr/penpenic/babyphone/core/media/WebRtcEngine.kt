package fr.penpenic.babyphone.core.media

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaRecorder
import fr.penpenic.babyphone.core.network.remote.IceServerConfig
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Qui utilise le moteur : les réglages audio diffèrent. */
enum class EngineRole {
    /** Téléphone bébé : micro brut (pas de réduction de bruit), caméra à la demande. */
    BABY,

    /** Téléphone parent : écoute, et micro avec annulation d'écho pour parler au bébé. */
    PARENT,
}

/**
 * Moteur WebRTC : une seule instance par service (bébé ou parent).
 *
 * - Côté bébé, l'annulation d'écho et la réduction de bruit sont désactivées : elles atténuent
 *   précisément les sons qu'on veut entendre (pleurs, respiration).
 * - Sur le Wi-Fi, aucun serveur STUN/TURN : seules les adresses locales sont proposées et aucun
 *   service tiers n'est contacté. Via le NAS, seuls les serveurs du NAS sont utilisés.
 *
 * @param onMicSamples reçoit le son capté par WebRTC (PCM 16 bits mono) pendant une écoute,
 *   pour que la détection continue sans ouvrir le micro une seconde fois.
 */
class WebRtcEngine(
    context: Context,
    private val role: EngineRole,
    private val onMicSamples: ((ShortArray, Int) -> Unit)? = null,
) {
    private val appContext = context.applicationContext
    private val audioModule: JavaAudioDeviceModule
    private val factory: PeerConnectionFactory

    /** Contexte OpenGL partagé par la caméra, l'encodeur, le décodeur et l'affichage. */
    val eglBase: EglBase = EglBase.create()

    init {
        ensureInitialized(appContext)
        val baby = role == EngineRole.BABY
        audioModule = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(!baby)
            .setUseHardwareNoiseSuppressor(!baby)
            .setUseStereoInput(false)
            .setUseStereoOutput(false)
            .setAudioSource(if (baby) MediaRecorder.AudioSource.VOICE_RECOGNITION else MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setSamplesReadyCallback { samples ->
                val callback = onMicSamples ?: return@setSamplesReadyCallback
                val interleaved = ShortArray(samples.data.size / 2)
                ByteBuffer.wrap(samples.data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(interleaved)
                // Mono demandé, mais un appareil qui livre plusieurs canaux privait la détection de tout son : on les mélange.
                callback(downmix(interleaved, samples.channelCount), samples.sampleRate)
            }
            .createAudioDeviceModule()
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioModule)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .createPeerConnectionFactory()
    }

    /** Piste micro. Bébé : son brut. Parent : voix nettoyée pour la fonction « parler ». */
    fun createMicrophoneTrack(id: String = "mic"): AudioTrack {
        val raw = role == EngineRole.BABY
        val constraints = MediaConstraints().apply {
            mandatory += MediaConstraints.KeyValuePair("googEchoCancellation", (!raw).toString())
            mandatory += MediaConstraints.KeyValuePair("googNoiseSuppression", (!raw).toString())
            mandatory += MediaConstraints.KeyValuePair("googAutoGainControl", "true")
            mandatory += MediaConstraints.KeyValuePair("googHighpassFilter", "true")
        }
        return factory.createAudioTrack(id, factory.createAudioSource(constraints))
    }

    /**
     * Caméra du téléphone bébé, démarrée à la demande d'un parent. 640×480 à 15 images/s :
     * assez pour voir le bébé, sobre en batterie et en données mobiles.
     */
    fun openCamera(front: Boolean): Camera? {
        val enumerator: CameraEnumerator = if (Camera2Enumerator.isSupported(appContext)) Camera2Enumerator(appContext) else Camera1Enumerator(false)
        val names = enumerator.deviceNames
        val name = names.firstOrNull { enumerator.isFrontFacing(it) == front } ?: names.firstOrNull() ?: return null
        val capturer = enumerator.createCapturer(name, null) ?: return null
        val helper = SurfaceTextureHelper.create("camera", eglBase.eglBaseContext)
        val source = factory.createVideoSource(false)
        capturer.initialize(helper, appContext, source.capturerObserver)
        capturer.startCapture(640, 480, 15)
        return Camera(capturer, helper, source, factory.createVideoTrack("camera", source))
    }

    class Camera internal constructor(
        private val capturer: VideoCapturer,
        private val helper: SurfaceTextureHelper,
        private val source: VideoSource,
        val track: VideoTrack,
    ) {
        fun close() {
            val _ = runCatching { capturer.stopCapture() }
            capturer.dispose()
            track.dispose()
            source.dispose()
            helper.dispose()
        }
    }

    /**
     * Coupe le son capté (envoie du silence). Côté parent, le micro reste coupé hors de l'appui sur
     * « Parler » : rien de la pièce des parents ne peut repartir vers la chambre.
     */
    fun setMicrophoneMuted(muted: Boolean) = audioModule.setMicrophoneMute(muted)

    /**
     * Coupe tout le son joué par ce téléphone via WebRTC. Côté bébé, le haut-parleur reste coupé
     * hors des moments où un parent parle : le téléphone bébé ne peut jamais rejouer la chambre (écho).
     */
    fun setSpeakerMuted(muted: Boolean) = audioModule.setSpeakerMute(muted)

    internal fun createPeerConnection(observer: PeerConnection.Observer, iceServers: List<IceServerConfig>): PeerConnection {
        val servers = iceServers.map { server ->
            PeerConnection.IceServer.builder(server.urls)
                .apply {
                    server.username?.let(::setUsername)
                    server.credential?.let(::setPassword)
                }
                .createIceServer()
        }
        val config = PeerConnection.RTCConfiguration(servers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.DISABLED
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        }
        return requireNotNull(factory.createPeerConnection(config, observer)) { "Impossible de créer la connexion WebRTC" }
    }

    fun dispose() {
        factory.dispose()
        audioModule.release()
        eglBase.release()
    }

    companion object {
        @Volatile
        private var initialized = false

        /** Moyenne des canaux d'un PCM entrelacé ; le mono est rendu tel quel. */
        internal fun downmix(interleaved: ShortArray, channels: Int): ShortArray {
            if (channels <= 1) return interleaved
            return ShortArray(interleaved.size / channels) { i ->
                var sum = 0
                for (c in 0 until channels) sum += interleaved[i * channels + c]
                (sum / channels).toShort()
            }
        }

        /** Charge la bibliothèque native une fois par processus. */
        @Synchronized
        fun ensureInitialized(context: Context) {
            if (initialized) return
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions(),
            )
            initialized = true
        }
    }
}
