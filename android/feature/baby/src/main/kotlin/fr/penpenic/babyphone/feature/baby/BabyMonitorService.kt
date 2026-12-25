package fr.penpenic.babyphone.feature.baby

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import fr.penpenic.babyphone.core.crypto.AndroidDeviceKeyStore
import fr.penpenic.babyphone.core.crypto.AndroidLinkKeyStore
import fr.penpenic.babyphone.core.crypto.LinkKeys
import fr.penpenic.babyphone.core.crypto.PairingProof
import fr.penpenic.babyphone.core.crypto.Secrets
import fr.penpenic.babyphone.core.data.AppInfo
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.data.DeviceRole
import fr.penpenic.babyphone.core.data.LocalConfig
import fr.penpenic.babyphone.core.data.PairedDevice
import fr.penpenic.babyphone.core.data.Sensitivity
import fr.penpenic.babyphone.core.detection.LoudnessDetector
import fr.penpenic.babyphone.core.detection.MotionDetector
import fr.penpenic.babyphone.core.ui.SoundLevel
import fr.penpenic.babyphone.core.detection.CaptureGaps
import fr.penpenic.babyphone.core.detection.SoundDetector
import fr.penpenic.babyphone.core.detection.SoundKind
import fr.penpenic.babyphone.core.media.EngineRole
import fr.penpenic.babyphone.core.media.MediaPeerSession
import fr.penpenic.babyphone.core.media.SessionState
import fr.penpenic.babyphone.core.media.Soundscape
import fr.penpenic.babyphone.core.media.WebRtcEngine
import fr.penpenic.babyphone.core.media.payloadObject
import fr.penpenic.babyphone.core.network.AlertPayload
import fr.penpenic.babyphone.core.network.BabyStatus
import fr.penpenic.babyphone.core.network.CommandPayload
import fr.penpenic.babyphone.core.network.LevelPayload
import fr.penpenic.babyphone.core.network.PeerLink
import fr.penpenic.babyphone.core.network.SignalingMessage
import fr.penpenic.babyphone.core.network.Transport
import fr.penpenic.babyphone.core.network.decodePayload
import fr.penpenic.babyphone.core.network.lan.LanConnection
import fr.penpenic.babyphone.core.network.lan.LanDiscovery
import fr.penpenic.babyphone.core.network.lan.LanSignalingServer
import fr.penpenic.babyphone.core.network.lan.WifiAwake
import fr.penpenic.babyphone.core.network.remote.IceServerConfig
import fr.penpenic.babyphone.core.network.remote.PrefsReplayFloor
import fr.penpenic.babyphone.core.network.remote.RemoteLinkHub
import fr.penpenic.babyphone.core.network.remote.RemoteSignaling
import fr.penpenic.babyphone.core.network.remote.RemoteState
import fr.penpenic.babyphone.core.network.tls.PinnedTls
import fr.penpenic.babyphone.core.network.toMessage
import fr.penpenic.babyphone.feature.pairing.PairingMessages
import fr.penpenic.babyphone.feature.pairing.PairingPayload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.webrtc.AudioTrack
import java.io.IOException
import java.net.Inet4Address
import org.webrtc.VideoFrame
import org.webrtc.VideoSink

/**
 * Service au premier plan du téléphone bébé.
 *
 * - Sans parent à l'écoute : capte le micro localement et détecte pleurs et bruits. Rien ne sort du téléphone,
 *   sauf les alertes envoyées aux parents en veille.
 * - Un parent écoute : le micro (et la caméra s'il la demande) passe par WebRTC, chiffré de bout en bout,
 *   et la détection continue sur les mêmes échantillons. Plusieurs parents peuvent écouter.
 * - Liaisons : Wi-Fi direct (TLS mutuel épinglé) et, si configuré, via le NAS (messages scellés).
 * - Appairage : QR code affiché deux minutes, secret à usage unique.
 * Le son et l'image ne sont jamais enregistrés.
 *
 * Tout l'état est modifié sur un seul fil ([serial]) : pas de verrou à gérer.
 */
class BabyMonitorService : LifecycleService() {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val serial = Dispatchers.Default.limitedParallelism(1)

    private val store by lazy { BabyphoneStore.get(this) }
    private val identity by lazy { AndroidDeviceKeyStore.get(this) }
    private val detector = SoundDetector()
    private val captureGaps = CaptureGaps()

    /** Depuis quand la berceuse empêche de juger ce qu'entend le micro (horloge monotone, ms), ou null. */
    @Volatile
    private var blindSince: Long? = null
    private val motionDetector = MotionDetector()
    private var motionSink: VideoSink? = null
    private var motionActive = false

    @Volatile
    private var lastMotionFrameAt = 0L
    private val sensors by lazy { RoomSensors(this) }

    @Volatile
    private var config: LocalConfig? = null

    private var engine: WebRtcEngine? = null
    private var microphone: AudioTrack? = null
    private var camera: WebRtcEngine.Camera? = null
    private var lan: LanSignalingServer? = null
    private var lanPort = 0
    private var announcement: LanDiscovery.Registration? = null
    private var remote: RemoteSignaling? = null
    private var remoteHub: RemoteLinkHub? = null
    private var remoteKey: Pair<String, String>? = null
    private var remoteWatch: Job? = null
    private var localCaptureJob: Job? = null
    private val links = mutableMapOf<String, PeerLink>()
    private val sessions = mutableMapOf<String, Session>()

    @Volatile
    private var pairing: PairingWindow? = null
    private var lullaby: LullabyPlayer? = null
    private val phoneVolume by lazy { PhoneVolume(this) }
    private var wakeLock: PowerManager.WakeLock? = null
    private val wifiAwake by lazy { WifiAwake(this, "babyphone:monitor") }
    /** La surveillance tourne. Sans elle, le service peut ne servir qu'à ajouter un parent (voir [startPairingOnly]). */
    @Volatile
    private var started = false

    /** Parents qui parlent (clé de liaison → échéance de sécurité). */
    private val talkers = mutableMapOf<String, Long>()

    /** Parents dont l'écran affiche l'indicateur de bruit : eux seuls reçoivent le niveau. */
    private val levelSubscribers = mutableSetOf<String>()

    @Volatile
    private var hasLevelSubscribers = false

    @Volatile
    private var lastLevelAt = 0L

    @Volatile
    private var levelPeak = SoundLevel.SILENCE

    /** [levelPeak] et [lastLevelAt] sont mis à jour par deux fils (WebRTC et capture locale) au moment des relais. */
    private val levelLock = Any()

    /** Dernière trame reçue de WebRTC (horloge monotone, ms) : tant qu'elle est récente, WebRTC alimente la détection. */
    @Volatile
    private var lastWebRtcSamplesAt = 0L

    /** Lus et écrits par le seul fil de capture de WebRTC. */
    private var silenceCheckedAt = 0L
    private var webRtcSilenced = false

    /** Dernière trame de la chambre analysée, quelle que soit sa source (horloge monotone, ms). */
    @Volatile
    private var lastAnalysedAt = SystemClock.elapsedRealtime()

    /** Liaisons sur lesquelles un parent s'est manifesté : celles qu'il utilise vraiment (voir [updateListeners]). */
    private val activeLinks = mutableSetOf<String>()

    /** @param startedAt horloge monotone (ms). @property connectedAt établissement de la connexion, ou null. */
    private class Session(val link: PeerLink, val media: MediaPeerSession, val video: Boolean, val startedAt: Long) {
        var connectedAt: Long? = null
    }

    private class PairingWindow(val secret: ByteArray, val expiresAtMillis: Long) {
        /** Preuves fausses reçues : au-delà de [MAX_PAIRING_FAILURES], la fenêtre se ferme. */
        var failures = 0
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // Ajouter un parent ne demande pas de surveiller : sans surveillance en cours, le service n'ouvre que
        // le serveur d'appairage, sans micro ni notification, le temps que le QR code est affiché.
        if (!started && (intent?.action == ACTION_PAIR || intent?.action == ACTION_CANCEL_PAIR)) {
            when (intent.action) {
                ACTION_PAIR -> lifecycleScope.launch(serial) { if (startPairingOnly()) openPairing() }
                else -> lifecycleScope.launch(serial) {
                    closePairing()
                    stopSelf()
                }
            }
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP || !hasPermission(Manifest.permission.RECORD_AUDIO)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!startInForeground()) {
            // Relancé par le système en arrière-plan : Android refuse alors l'accès au micro.
            // Mieux vaut s'arrêter franchement (le parent est prévenu de la coupure) que d'écouter du silence.
            notifyStopped()
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started) {
            started = true
            acquireLocks()
            sensors.start()
            lullaby = LullabyPlayer(
                this, lifecycleScope, detector,
                onVolumeChanged = { lifecycleScope.launch(serial) { broadcastStatus() } },
                onFinished = { lifecycleScope.launch(serial) { onLullabyStopped() } },
            )
            lifecycleScope.launch(serial) { startMonitoring() }
        }
        when (intent?.action) {
            ACTION_PAIR -> lifecycleScope.launch(serial) { openPairing() }
            ACTION_CANCEL_PAIR -> lifecycleScope.launch(serial) { closePairing() }
            ACTION_COMMAND -> {
                val command = CommandPayload(
                    action = intent.getStringExtra(EXTRA_ACTION).orEmpty(),
                    scape = intent.getStringExtra(EXTRA_SCAPE),
                    minutes = intent.getIntExtra(EXTRA_MINUTES, 30),
                    volume = intent.getDoubleExtra(EXTRA_VOLUME, 1.0),
                    on = intent.getBooleanExtra(EXTRA_ON, false),
                    color = intent.getStringExtra(EXTRA_COLOR),
                    brightness = intent.getDoubleExtra(EXTRA_BRIGHTNESS, 0.3),
                )
                lifecycleScope.launch(serial) { applyCommand(command) }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        lullaby?.stop()
        announcement?.unregister()
        lan?.stop()
        remote?.stop()
        sensors.stop()
        releaseLocks()
        // Sur le fil des sessions, et dans l'ordre : une réponse à un parent en cours de préparation ne doit pas
        // utiliser un moteur audio déjà détruit.
        CoroutineScope(serial).launch {
            sessions.values.forEach { it.media.close() }
            sessions.clear()
            links.values.toList().forEach { it.close() }
            motionSink?.let { sink -> camera?.track?.removeSink(sink) }
            camera?.close()
            camera = null
            microphone?.dispose()
            engine?.dispose()
        }
        BabyMonitorState.reset()
        super.onDestroy()
    }

    private suspend fun startMonitoring() {
        val cfg = store.current().let { if (it.familyId == null) store.update { c -> c.copy(familyId = Secrets.randomId()) } else it }
        config = cfg
        detector.marginDb = cfg.sensitivity.marginDb
        // Haut-parleur coupé : ce téléphone ne joue le son reçu que pendant qu'un parent parle (pas d'écho).
        engine = WebRtcEngine(this, EngineRole.BABY) { pcm, rate ->
            lastWebRtcSamplesAt = SystemClock.elapsedRealtime()
            if (!isSilencedWebRtc(pcm)) analyse(pcm, rate, MicSource.WEBRTC)
        }.also { it.setSpeakerMuted(true) }
        lastAnalysedAt = SystemClock.elapsedRealtime()
        startLocalCapture()
        lifecycleScope.launch(serial) {
            while (currentCoroutineContext().isActive) {
                delay(MIC_WATCHDOG_MS)
                checkMicrophone()
            }
        }

        ensureLanServer()
        announce(cfg)
        BabyMonitorState.update { it.copy(running = true, address = localIpv4()?.let { ip -> "$ip:$lanPort" }, volume = phoneVolume.get()) }

        lifecycleScope.launch { store.config.collect { next -> withContext(serial) { onConfig(next) } } }
        lifecycleScope.launch { BabyMonitorState.screenVisible.collect { withContext(serial) { broadcastStatus() } } }
        lifecycleScope.launch {
            BabyMonitorState.snapshot.map { it.nightLight != null }.distinctUntilChanged().collect { withContext(serial) { broadcastStatus() } }
        }
        lifecycleScope.launch(serial) {
            while (currentCoroutineContext().isActive) {
                delay(STATUS_INTERVAL_MS)
                broadcastStatus()
            }
        }
        onConfig(cfg)
    }

    // --- Configuration ---

    private fun onConfig(cfg: LocalConfig) {
        val previous = config
        config = cfg
        detector.marginDb = cfg.sensitivity.marginDb
        updateMotion(cfg)
        if (announcement == null) announce(cfg)
        // Un parent retiré perd immédiatement l'accès.
        val parents = cfg.parents.map { it.id }.toSet()
        links.entries.filter { it.value.peerId !in parents && !it.value.peerId.startsWith(PAIRING_PREFIX) }.forEach { it.value.close() }
        restartRemote(cfg)
        if (previous != null && (previous.parents != cfg.parents || previous.deviceName != cfg.deviceName)) syncRemoteDevices()
        broadcastStatus()
    }

    /**
     * Serveur TLS du Wi-Fi, partagé par l'appairage et la surveillance. Les parents appairés n'y entrent que pendant
     * la surveillance ; hors surveillance, seul un téléphone qui présente le QR code en cours peut se connecter.
     */
    private fun ensureLanServer() {
        if (lan != null) return
        val tls = PinnedTls.context(identity) { key -> (started && knownParent(key) != null) || pairingOpen() }
        val server = LanSignalingServer(
            scope = lifecycleScope,
            tls = tls,
            identify = { key -> knownParent(key)?.id?.takeIf { started } ?: if (pairingOpen()) PAIRING_PREFIX + Secrets.randomId() else null },
            onConnection = { connection -> lifecycleScope.launch(serial) { handleLink(connection) } },
        )
        // Même port d'une surveillance à l'autre : les parents retrouvent ce téléphone à sa dernière adresse connue.
        val usual = config?.lanServerPort ?: 0
        lanPort = try {
            server.start(usual)
        } catch (e: IOException) {
            server.start() // port pris par une autre application : un autre fera l'affaire
        }
        lan = server
        if (lanPort != usual) lifecycleScope.launch { store.update { it.copy(lanServerPort = lanPort) } }
    }

    /** Appairage sans surveillance : la configuration et le serveur du Wi-Fi seulement. */
    private suspend fun startPairingOnly(): Boolean {
        if (started) return true
        if (config == null) {
            store.ensureFamily()
            config = store.current()
        }
        return runCatching { ensureLanServer() }.isSuccess.also { ok ->
            if (!ok) BabyMonitorState.update { it.copy(pairingError = getString(R.string.baby_pairing_no_wifi)) }
        }
    }

    private fun announce(cfg: LocalConfig) {
        if (lanPort == 0) return
        announcement?.unregister()
        // Nom neutre : le prénom de l'enfant ne circule pas en clair sur le Wi-Fi. Le parent retrouve
        // son téléphone bébé par l'identifiant, et la clé épinglée vérifie ensuite que c'est bien lui.
        announcement = LanDiscovery(this).announce(MDNS_NAME, lanPort, cfg.deviceId)
    }

    private fun knownParent(publicKey: ByteArray): PairedDevice? {
        val encoded = Secrets.b64(publicKey)
        return config?.parents?.firstOrNull { it.publicKey == encoded }
    }

    // --- Liaisons et sessions ---

    private fun handleLink(link: PeerLink) {
        if (link.peerId.startsWith(PAIRING_PREFIX)) {
            lifecycleScope.launch(serial) {
                val request = withTimeoutOrNull(PAIRING_REQUEST_TIMEOUT_MS) { link.incoming.first { it.type == SignalingMessage.PAIR_REQUEST } }
                if (request != null && link is LanConnection) completePairing(link, request)
                delay(500) // laisse partir la réponse
                link.close()
            }
            return
        }
        val key = "${link.transport}/${link.peerId}"
        links.remove(key)?.close()
        links[key] = link
        updateListeners()
        link.send(status().toMessage())
        lifecycleScope.launch(serial) {
            try {
                link.incoming.collect { message -> onMessage(key, link, message) }
            } finally {
                withContext(NonCancellable) {
                    if (links[key] === link) {
                        links.remove(key)
                        activeLinks.remove(key)
                        levelSubscribers.remove(key)
                        hasLevelSubscribers = levelSubscribers.isNotEmpty()
                        if (talkers.remove(key) != null) updateTalk()
                    }
                    // Une reconnexion rapide du même parent a pu déjà ouvrir une nouvelle session : ne pas la fermer.
                    if (sessions[key]?.link === link) endSession(key)
                    updateListeners()
                }
            }
        }
    }

    private suspend fun onMessage(key: String, link: PeerLink, message: SignalingMessage) {
        if (activeLinks.add(key)) updateListeners()
        try {
            when (message.type) {
                SignalingMessage.OFFER -> startSession(key, link, message)
                SignalingMessage.ICE -> sessions[key]?.media?.addRemoteCandidate(message.payloadObject())
                SignalingMessage.HANGUP -> endSession(key)
                SignalingMessage.COMMAND -> message.decodePayload(CommandPayload.serializer())?.let { applyCommand(it, from = key) }
                SignalingMessage.PAIR_REQUEST -> if (link is LanConnection) completePairing(link, message)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Message malformé (autre version de l'application) : on l'ignore. Avant, l'exception remontait
            // jusqu'au service et arrêtait la surveillance de la chambre.
        }
    }

    private suspend fun startSession(key: String, link: PeerLink, offer: SignalingMessage) {
        endSession(key)
        // Android 9 et avant : le micro ne s'ouvre qu'une fois, WebRTC doit l'avoir pour lui.
        // Depuis Android 10, la capture locale continue jusqu'à ce que WebRTC fournisse vraiment le son : il n'ouvre
        // le micro qu'une fois la connexion établie, et la détection s'arrêtait pendant tout ce temps (voir [checkMicrophone]).
        if (!CONCURRENT_CAPTURE) stopLocalCapture()
        val audio = engine ?: return
        val ice: List<IceServerConfig> = if (link.transport == Transport.REMOTE) remoteIceServers() else emptyList()
        val media = MediaPeerSession(audio, ice, link::send)
        val wantsVideo = offer.payloadObject()["sdp"]?.jsonPrimitive?.contentOrNull?.contains("m=video") == true
        val session = Session(link, media, wantsVideo, SystemClock.elapsedRealtime())
        sessions[key] = session
        updateListeners()
        try {
            media.answer(offer.payloadObject(), microphoneTrack()) { if (wantsVideo) ensureCamera()?.track else null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            endSession(key)
            // Sans réponse, le parent attendait indéfiniment : il relance une session.
            link.send(SignalingMessage(type = SignalingMessage.HANGUP))
            return
        }
        lifecycleScope.launch(serial) {
            media.state.takeWhile { it != SessionState.FAILED && it != SessionState.CLOSED }.collect { state ->
                if (state == SessionState.CONNECTED && session.connectedAt == null) {
                    session.connectedAt = SystemClock.elapsedRealtime()
                    if (!CONCURRENT_CAPTURE) stopLocalCapture()
                }
            }
            if (sessions[key]?.media === media) endSession(key)
        }
        broadcastStatus()
    }

    private fun endSession(key: String) {
        val session = sessions.remove(key) ?: return
        session.media.close()
        if (talkers.remove(key) != null) updateTalk()
        if (sessions.values.none { it.video } && !motionActive) closeCamera()
        updateListeners()
        if (sessions.isEmpty() && started) startLocalCapture()
        broadcastStatus()
    }

    /**
     * Parents connectés, en écoute comme en veille (avant, un parent en « alertes seules » n'était pas compté et
     * l'écran affichait « Aucun parent à l'écoute »). Un parent garde une liaison par chemin possible (Wi-Fi et NAS)
     * mais n'en utilise qu'une : seules comptent celles sur lesquelles il s'est manifesté (il envoie au moins la
     * commande `levels` en arrivant), et un parent présent sur les deux chemins compte une fois, pour le Wi-Fi.
     */
    private fun updateListeners() {
        val keys = activeLinks + sessions.keys
        fun parentsOn(transport: Transport) = keys.filter { it.startsWith("${transport.name}/") }.map { it.substringAfter('/') }.toSet()
        val local = parentsOn(Transport.LOCAL)
        val remote = parentsOn(Transport.REMOTE) - local
        BabyMonitorState.update { state -> state.copy(localListeners = local.size, remoteListeners = remote.size) }
    }

    private fun microphoneTrack(): AudioTrack =
        microphone ?: requireNotNull(engine).createMicrophoneTrack("baby-mic").also {
            microphone = it
            it.setEnabled(talkers.isEmpty())
        }

    private fun ensureCamera(): WebRtcEngine.Camera? {
        camera?.let { return it }
        if (!hasPermission(Manifest.permission.CAMERA)) return null
        return runCatching { engine?.openCamera(front = config?.useFrontCamera == true) }.getOrNull()?.also {
            camera = it
            BabyMonitorState.update { s -> s.copy(cameraOn = true) }
        }
    }

    private fun closeCamera() {
        camera?.close()
        camera = null
        BabyMonitorState.update { it.copy(cameraOn = false) }
    }

    // --- Détection de mouvement (caméra, rien n'est enregistré) ---

    private fun updateMotion(cfg: LocalConfig) {
        motionDetector.minChangedFraction = cfg.motionSensitivity.motionFraction
        val wanted = cfg.motionDetection && hasPermission(Manifest.permission.CAMERA)
        if (wanted == motionActive) return
        if (wanted) {
            val cam = ensureCamera() ?: return
            val sink = VideoSink { frame -> analyseFrame(frame) }
            cam.track.addSink(sink)
            motionSink = sink
            motionDetector.reset()
            motionActive = true
        } else {
            motionSink?.let { sink -> camera?.track?.removeSink(sink) }
            motionSink = null
            motionActive = false
            if (sessions.values.none { it.video }) closeCamera()
        }
        BabyMonitorState.update { it.copy(motionOn = motionActive) }
    }

    /** Fil de la caméra : une image toutes les 330 ms au plus, convertie puis analysée, jamais conservée. */
    private fun analyseFrame(frame: VideoFrame) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastMotionFrameAt < MotionDetector.MIN_INTERVAL_MS) return
        lastMotionFrameAt = now
        val i420 = frame.buffer.toI420() ?: return
        val motion = try {
            motionDetector.process(i420.dataY, i420.width, i420.height, i420.strideY, now)
        } finally {
            i420.release()
        } ?: return
        val at = System.currentTimeMillis()
        BabyMonitorState.update { it.copy(lastMotionAtMillis = at) }
        val percent = Math.round(motion.changedFraction * 1000) / 10.0
        lifecycleScope.launch(serial) { broadcast(AlertPayload(AlertPayload.KIND_MOTION, percent, at).toMessage()) }
    }

    private fun broadcast(message: SignalingMessage) {
        links.values.forEach { it.send(message) }
    }

    private fun broadcastStatus() {
        val volume = phoneVolume.get()
        if (volume != BabyMonitorState.snapshot.value.volume) BabyMonitorState.update { it.copy(volume = volume) }
        if (links.isNotEmpty()) broadcast(status().toMessage())
    }

    // --- Appairage ---

    private fun pairingOpen(): Boolean = pairing?.let { it.expiresAtMillis > System.currentTimeMillis() } == true

    private fun openPairing() {
        val cfg = config ?: return
        val family = cfg.familyId ?: return
        val ip = localIpv4()
        if (ip == null || lanPort == 0) {
            BabyMonitorState.update { it.copy(pairingError = getString(R.string.baby_pairing_no_wifi)) }
            return
        }
        val secret = Secrets.randomBytes(PairingPayload.SECRET_BYTES)
        val expiresAt = System.currentTimeMillis() / 1000 + PairingPayload.VALIDITY_SECONDS
        val window = PairingWindow(secret, expiresAt * 1000)
        pairing = window
        val payload = PairingPayload(family, cfg.deviceId, cfg.deviceName, identity.publicKey(), ip, lanPort, secret, expiresAt, cfg.serverUrl)
        BabyMonitorState.update { it.copy(pairing = payload, pairedParentName = null, pairingError = null) }
        lifecycleScope.launch(serial) {
            delay(PairingPayload.VALIDITY_SECONDS * 1000)
            if (pairing === window) {
                closePairing()
                // QR code expiré sans surveillance : plus rien à servir.
                if (!started) stopSelf()
            }
        }
    }

    private fun closePairing() {
        pairing = null
        BabyMonitorState.update { it.copy(pairing = null) }
    }

    /** Vérifie la preuve du parent, l'enregistre et lui transmet la clé de lien. Usage unique du QR code. */
    private suspend fun completePairing(connection: LanConnection, message: SignalingMessage) {
        val cfg = config ?: return
        val window = pairing?.takeIf { it.expiresAtMillis > System.currentTimeMillis() }
        val request = PairingMessages.parseRequest(message.payloadObject())
        if (window == null || request == null || request.deviceId == cfg.deviceId ||
            !PairingProof.verify(window.secret, connection.peerPublicKey, request.deviceId, cfg.deviceId, request.proof)
        ) {
            connection.send(PairingMessages.reject(getString(R.string.baby_pairing_refused)))
            // Une preuve fausse ne s'affiche pas : un appareil du Wi-Fi ne peut pas perturber l'écran en boucle.
            // Après plusieurs essais, la fenêtre se ferme et le téléphone bébé l'explique.
            if (window != null && ++window.failures >= MAX_PAIRING_FAILURES && pairing === window) {
                closePairing()
                BabyMonitorState.update { it.copy(pairingError = getString(R.string.baby_pairing_closed)) }
            }
            return
        }
        pairing = null
        val linkKey = LinkKeys.generate()
        AndroidLinkKeyStore.save(request.deviceId, linkKey.copyOf())
        config = store.upsert(
            PairedDevice(
                id = request.deviceId,
                name = request.name,
                role = DeviceRole.PARENT,
                publicKey = Secrets.b64(connection.peerPublicKey),
                pairedAtMillis = System.currentTimeMillis(),
            ),
        )
        connection.send(PairingMessages.accept(PairingMessages.Accept(cfg.familyId!!, cfg.deviceId, cfg.deviceName, linkKey, cfg.serverUrl)))
        linkKey.fill(0)
        BabyMonitorState.update { it.copy(pairing = null, pairedParentName = request.name, pairingError = null) }
        syncRemoteDevices()
    }

    // --- Accès à distance (NAS) ---

    private fun restartRemote(cfg: LocalConfig) {
        val url = cfg.serverUrl
        val family = cfg.familyId
        val wanted = if (url != null && family != null) url to family else null
        if (wanted == remoteKey) return
        remoteWatch?.cancel()
        remoteHub?.close()
        remote?.stop()
        remote = null
        remoteHub = null
        remoteKey = wanted
        if (wanted == null) {
            BabyMonitorState.update { it.copy(remote = RemoteStatus.DISABLED, remoteDetail = null) }
            return
        }
        val signaling = RemoteSignaling(
            serverUrl = wanted.first,
            familyId = wanted.second,
            deviceId = cfg.deviceId,
            identity = identity,
            scope = lifecycleScope,
            enrollmentToken = { config?.takeIf { !it.remoteEnrolled }?.enrollmentToken },
            onEnrolled = { lifecycleScope.launch { config = store.update { it.copy(enrollmentToken = null, remoteEnrolled = true) } } },
            appVersion = AppInfo.version(this),
        )
        signaling.onOnline = { lifecycleScope.launch(serial) { syncRemoteDevices() } }
        remoteHub = RemoteLinkHub(
            remote = signaling,
            myId = cfg.deviceId,
            cipherFor = { id -> if (config?.device(id)?.role == DeviceRole.PARENT) AndroidLinkKeyStore.cipher(id) else null },
            scope = lifecycleScope,
            onLink = { link -> lifecycleScope.launch(serial) { handleLink(link) } },
            floorFor = { id -> PrefsReplayFloor(this, id) },
        )
        remote = signaling
        remoteWatch = lifecycleScope.launch {
            signaling.state.collect { state ->
                val (status, detail) = when (state) {
                    RemoteState.Connecting -> RemoteStatus.CONNECTING to null
                    is RemoteState.Online -> RemoteStatus.ONLINE to null
                    is RemoteState.Offline -> RemoteStatus.OFFLINE to state.reason
                    is RemoteState.Refused -> RemoteStatus.REFUSED to state.code
                }
                BabyMonitorState.update { it.copy(remote = status, remoteDetail = detail) }
            }
        }
        signaling.start()
    }

    /** Déclare au NAS la liste exacte des parents appairés : un parent oublié y perd l'accès. */
    private fun syncRemoteDevices() {
        val signaling = remote ?: return
        val parents = config?.parents.orEmpty()
        signaling.send(
            SignalingMessage(
                type = SignalingMessage.SYNC_DEVICES,
                payload = buildJsonObject {
                    // Les noms servent seulement à l'administration du NAS (« Chambre », « Pierre »).
                    put("ownerName", JsonPrimitive(config?.deviceName.orEmpty()))
                    put(
                        "devices",
                        JsonArray(
                            parents.map { p ->
                                buildJsonObject {
                                    put("id", JsonPrimitive(p.id))
                                    put("publicKey", JsonPrimitive(p.publicKey))
                                    put("name", JsonPrimitive(p.name))
                                }
                            },
                        ),
                    )
                },
            ),
        )
    }

    private fun remoteIceServers(): List<IceServerConfig> = (remote?.state?.value as? RemoteState.Online)?.iceServers.orEmpty()

    // --- Commandes (parents ou écran du bébé) ---

    /** @param from liaison du parent qui envoie la commande, ou null si elle vient de l'écran du bébé. */
    private fun applyCommand(command: CommandPayload, from: String? = null) {
        when (command.action) {
            CommandPayload.LULLABY -> {
                val scape = Soundscape.fromName(command.scape)
                if (scape == null) {
                    lullaby?.stop()
                    onLullabyStopped()
                } else {
                    val minutes = (command.minutes ?: 30).coerceIn(1, 240)
                    // Les parents à jour règlent le volume du téléphone (VOLUME) ; les autres n'envoient que ce niveau-ci.
                    lullaby?.play(scape, minutes, (command.volume ?: 1.0).coerceIn(0.05, 1.0))
                    BabyMonitorState.update { it.copy(lullaby = scape, lullabyEndsAtMillis = System.currentTimeMillis() + minutes * 60_000L) }
                }
            }
            CommandPayload.VOLUME -> command.volume?.let(phoneVolume::set)
            CommandPayload.TALK -> if (from != null) setTalking(from, command.on == true)
            CommandPayload.MOTION -> {
                val level = Sensitivity.entries.firstOrNull { it.name == command.level }
                lifecycleScope.launch {
                    store.update { it.copy(motionDetection = command.on ?: it.motionDetection, motionSensitivity = level ?: it.motionSensitivity) }
                }
            }
            CommandPayload.LEVELS -> if (from != null) {
                if (command.on == true) levelSubscribers += from else levelSubscribers -= from
                hasLevelSubscribers = levelSubscribers.isNotEmpty()
                // Le parent l'envoie à chaque (re)connexion : il reçoit aussitôt l'état à jour, quel que soit le chemin.
                links[from]?.send(status().toMessage())
                return
            }
            CommandPayload.NIGHT_LIGHT -> BabyMonitorState.update {
                it.copy(
                    nightLight = if (command.on == true) {
                        NightLight(NightLightColor.fromName(command.color) ?: NightLightColor.WARM, (command.brightness ?: 0.3).toFloat().coerceIn(0.02f, 1f))
                    } else {
                        null
                    },
                )
            }
            CommandPayload.SENSITIVITY -> Sensitivity.entries.firstOrNull { it.name == command.level }?.let { level ->
                lifecycleScope.launch { store.update { it.copy(sensitivity = level) } }
            }
            // Le parent donne son nom (à chaque connexion, et quand il le change) : la liste des parents le suit.
            CommandPayload.NAME -> {
                val parentId = from?.substringAfter('/') ?: return
                if (config?.device(parentId)?.role == DeviceRole.PARENT) lifecycleScope.launch { store.rename(parentId, command.name) }
                return
            }
        }
        broadcastStatus()
    }

    private fun onLullabyStopped() {
        BabyMonitorState.update { it.copy(lullaby = null, lullabyEndsAtMillis = null) }
        broadcastStatus()
    }

    // --- Parler au bébé (talkback) ---

    private fun setTalking(key: String, on: Boolean) {
        if (on) {
            val deadline = System.currentTimeMillis() + TALK_MAX_MS
            talkers[key] = deadline
            // Filet de sécurité si le « fin de parole » se perd : le haut-parleur se recoupe tout seul.
            lifecycleScope.launch(serial) {
                delay(TALK_MAX_MS)
                if (talkers[key] == deadline) {
                    talkers.remove(key)
                    updateTalk()
                }
            }
        } else {
            talkers.remove(key)
        }
        updateTalk()
    }

    /**
     * Pendant qu'un parent parle : haut-parleur ouvert, micro du bébé coupé (sa voix ne repart pas vers
     * les parents) et détection suspendue (elle ne déclenche pas sur sa voix). Le reste du temps, l'inverse.
     */
    private fun updateTalk() {
        val talking = talkers.isNotEmpty()
        engine?.setSpeakerMuted(!talking)
        microphone?.setEnabled(!talking)
        BabyMonitorState.update { it.copy(parentTalking = talking) }
        if (detector.paused && !talking) detector.reset()
        detector.paused = talking
    }

    // --- Détection ---

    private enum class MicSource { LOCAL, WEBRTC }

    private fun analyse(pcm: ShortArray, sampleRate: Int, source: MicSource) {
        val now = System.currentTimeMillis()
        lastAnalysedAt = SystemClock.elapsedRealtime()
        if (captureGaps.onFrame(source, pcm.size, sampleRate, lastAnalysedAt)) detector.captureInterrupted()
        val frameLevel = LoudnessDetector.levelDbfs(pcm)
        var due: Double? = null
        synchronized(levelLock) {
            levelPeak = maxOf(levelPeak, frameLevel)
            if (now - lastLevelAt >= SoundLevel.INTERVAL_MS) {
                lastLevelAt = now
                due = levelPeak
                levelPeak = SoundLevel.SILENCE
            }
        }
        due?.let { peak ->
            val threshold = detector.shownThresholdDbfs
            BabyMonitorState.onLevel(peak, threshold, now)
            if (hasLevelSubscribers) {
                val message = LevelPayload(Math.round(peak * 10) / 10.0, Math.round(threshold * 10) / 10.0).toMessage()
                lifecycleScope.launch(serial) { levelSubscribers.forEach { links[it]?.send(message) } }
            }
        }
        val detection = detector.process(pcm, sampleRate)
        updateBlind()
        if (detection == null) return
        BabyMonitorState.update { it.copy(lastDetectionAtMillis = now, lastDetectionKind = detection.kind) }
        val kind = if (detection.kind == SoundKind.CRY) AlertPayload.KIND_CRY else AlertPayload.KIND_NOISE
        lifecycleScope.launch(serial) { broadcast(AlertPayload(kind, detection.levelDbfs, now).toMessage()) }
    }

    /**
     * Dit aux parents et à l'écran quand une berceuse trop forte couvre les pleurs. Les quelques secondes de réglage,
     * au début d'une berceuse ou après un changement de volume, ne sont pas annoncées.
     */
    private fun updateBlind() {
        val now = SystemClock.elapsedRealtime()
        val since = if (detector.blind && !detector.paused) blindSince ?: now else null
        blindSince = since
        val masked = since != null && now - since >= BLIND_NOTICE_MS
        if (masked == BabyMonitorState.snapshot.value.lullabyTooLoud) return
        BabyMonitorState.update { it.copy(lullabyTooLoud = masked) }
        lifecycleScope.launch(serial) { broadcastStatus() }
    }

    // --- Capture locale (aucun parent à l'écoute) ---

    private fun startLocalCapture() {
        if (localCaptureJob?.isActive == true) return
        localCaptureJob = lifecycleScope.launch(Dispatchers.IO) { captureLocally() }
    }

    private suspend fun stopLocalCapture() {
        localCaptureJob?.cancelAndJoin()
        localCaptureJob = null
    }

    /**
     * Capture locale, recréée si le micro tombe (serveur audio redémarré, micro pris par un appel…). Avant, une
     * erreur de lecture faisait tourner la boucle à vide : plus de niveau ni de détection, sans aucun signe.
     */
    private suspend fun captureLocally() {
        while (currentCoroutineContext().isActive) {
            if (hasPermission(Manifest.permission.RECORD_AUDIO)) recordUntilError()
            delay(LOCAL_CAPTURE_RETRY_MS)
        }
    }

    private suspend fun recordUntilError() {
        val minBuffer = AudioRecord.getMinBufferSize(LOCAL_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) return
        val frame = ShortArray(LOCAL_SAMPLE_RATE / 10) // trames de 100 ms
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, // pas de contrôle de gain automatique
                LOCAL_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, frame.size * 2 * 2),
            )
        } catch (e: SecurityException) {
            return
        } catch (e: IllegalArgumentException) {
            return
        }
        try {
            if (record.state != AudioRecord.STATE_INITIALIZED) return
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) return
            var frames = 0
            var silenced = false
            while (currentCoroutineContext().isActive) {
                val read = record.read(frame, 0, frame.size)
                if (read < 0) return // ERROR_DEAD_OBJECT, ERROR_INVALID_OPERATION… : on recrée l'enregistreur
                if (read == 0) {
                    delay(EMPTY_READ_PAUSE_MS)
                    continue
                }
                // WebRTC fournit déjà le son de la chambre : on ne l'analyse pas deux fois.
                if (SystemClock.elapsedRealtime() - lastWebRtcSamplesAt < WEBRTC_FRESH_MS) continue
                // Micro pris par une autre application : Android livre du silence. Ce n'est pas une chambre calme.
                if (frames++ % FRAMES_PER_CHECK == 0) silenced = record.isSilencedByAndroid()
                if (silenced) continue
                analyse(if (read == frame.size) frame else frame.copyOf(read), LOCAL_SAMPLE_RATE, MicSource.LOCAL)
            }
        } catch (e: IllegalStateException) {
            // Enregistreur inutilisable (micro occupé) : nouvel essai dans un instant.
        } finally {
            val _ = runCatching { record.stop() }
            record.release()
        }
    }

    /**
     * Pendant une écoute, c'est WebRTC qui tient le micro, et il ne dit pas qu'Android l'a rendu muet (appel en cours) :
     * des zéros exacts, confirmés par le système au plus une fois par seconde.
     */
    private fun isSilencedWebRtc(pcm: ShortArray): Boolean {
        if (pcm.any { it.toInt() != 0 }) {
            webRtcSilenced = false
            return false
        }
        val now = SystemClock.elapsedRealtime()
        if (now - silenceCheckedAt >= SILENCE_CHECK_MS) {
            silenceCheckedAt = now
            webRtcSilenced = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                getSystemService(AudioManager::class.java).activeRecordingConfigurations.any { it.isClientSilenced }
        }
        return webRtcSilenced
    }

    private fun AudioRecord.isSilencedByAndroid(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && activeRecordingConfiguration?.isClientSilenced == true

    /**
     * Garantit que la détection reçoit toujours le son de la chambre. WebRTC n'ouvre le micro qu'une fois la session
     * établie ; avant, la capture locale s'arrêtait dès l'offre du parent, et une session lente ou en échec (NAS,
     * relais) laissait le téléphone bébé sourd : ni alerte, ni niveau, statut figé côté parent.
     * Tant que WebRTC ne fournit pas d'échantillons, la capture locale prend le relais.
     */
    private suspend fun checkMicrophone() {
        if (!started) return
        val now = SystemClock.elapsedRealtime()
        updateMicLost(now)
        if (now - lastWebRtcSamplesAt < WEBRTC_FRESH_MS) {
            stopLocalCapture() // WebRTC alimente la détection
            return
        }
        if (CONCURRENT_CAPTURE || sessions.isEmpty()) {
            startLocalCapture()
            return
        }
        // Android 9 et avant : le micro ne se partage pas entre WebRTC et la capture locale.
        val connected = sessions.filterValues { it.connectedAt != null }
        if (connected.isEmpty()) {
            // Session qui tarde à s'établir : la détection reprend en attendant.
            if (sessions.values.all { now - it.startedAt > CONNECT_GRACE_MS }) startLocalCapture()
            return
        }
        // Session établie mais sans son : WebRTC n'a pas pu ouvrir le micro. On la referme, le parent en relance une.
        connected.filterValues { now - (it.connectedAt ?: now) > NO_SAMPLES_AFTER_CONNECT_MS }.forEach { (key, session) ->
            session.link.send(SignalingMessage(type = SignalingMessage.HANGUP))
            endSession(key)
        }
    }

    /**
     * Le micro ne donne plus rien (appel en cours, autre application) : personne ne surveille la chambre. L'écran et
     * les parents le disent, au lieu d'une jauge figée et d'un « Calme » que rien ne justifie.
     */
    private fun updateMicLost(now: Long) {
        val lost = now - lastAnalysedAt > MIC_LOST_MS
        if (lost == BabyMonitorState.snapshot.value.micLost) return
        BabyMonitorState.update { it.copy(micLost = lost) }
        broadcastStatus()
    }

    // --- Système ---

    private fun hasPermission(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun status(): BabyStatus {
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val snapshot = BabyMonitorState.snapshot.value
        return BabyStatus(
            battery = level,
            charging = plugged,
            listeners = sessions.size,
            lullaby = snapshot.lullaby?.name,
            lullabyEndsAtMillis = snapshot.lullabyEndsAtMillis,
            lullabyLeftMs = snapshot.lullabyEndsAtMillis?.let { maxOf(0, it - System.currentTimeMillis()) },
            volume = Math.round(phoneVolume.get() * 100) / 100.0,
            nightLight = snapshot.nightLight != null,
            screenVisible = BabyMonitorState.screenVisible.value,
            detectionPaused = detector.paused || snapshot.lullabyTooLoud || snapshot.micLost,
            micLost = snapshot.micLost,
            sensitivity = config?.sensitivity?.name,
            camera = camera != null,
            motion = motionActive,
            motionSensitivity = config?.motionSensitivity?.name,
            lightLux = sensors.lux?.let { Math.round(it) },
            temperatureC = sensors.temperature?.let { Math.round(it * 10) / 10.0 },
            name = config?.deviceName,
            lan = localIpv4()?.takeIf { lanPort != 0 }?.let { "$it:$lanPort" },
        )
    }

    /** Adresse IPv4 du téléphone sur le Wi-Fi (pas sur le réseau mobile). */
    @Suppress("DEPRECATION") // allNetworks : seule API qui liste le Wi-Fi quand la 4G est le réseau par défaut
    private fun localIpv4(): String? {
        val cm = getSystemService(ConnectivityManager::class.java)
        val wifi = cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
            ?: cm.activeNetwork
            ?: return null
        val props = cm.getLinkProperties(wifi) ?: return null
        return props.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }

    @SuppressLint("WakelockTimeout") // tenu tant que la surveillance est active, libéré dans onDestroy
    private fun acquireLocks() {
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "babyphone:monitor")
            .apply { acquire() }
        wifiAwake.acquire()
    }

    private fun releaseLocks() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiAwake.release()
    }

    private fun notifyStopped() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(STOPPED_CHANNEL_ID, getString(R.string.baby_stopped_channel), NotificationManager.IMPORTANCE_HIGH),
        )
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        manager.notify(
            STOPPED_NOTIFICATION_ID,
            NotificationCompat.Builder(this, STOPPED_CHANNEL_ID)
                .setSmallIcon(fr.penpenic.babyphone.core.data.R.drawable.ic_stat_babyphone)
                .setContentTitle(getString(R.string.baby_stopped_title))
                .setContentText(getString(R.string.baby_stopped_text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    /** @return `false` si Android refuse le service au premier plan (démarrage depuis l'arrière-plan). */
    private fun startInForeground(): Boolean {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.baby_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(fr.penpenic.babyphone.core.data.R.drawable.ic_stat_babyphone)
            .setContentTitle(getString(R.string.baby_notification_title))
            .setContentText(getString(R.string.baby_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        var type = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            // La caméra ne peut être ouverte en arrière-plan que si le service l'a déclarée en démarrant.
            if (hasPermission(Manifest.permission.CAMERA)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            true
        } catch (e: SecurityException) {
            false
        } catch (e: IllegalStateException) {
            false // ForegroundServiceStartNotAllowedException (Android 12+)
        }
    }

    companion object {
        private const val CHANNEL_ID = "baby_monitor"
        private const val STOPPED_CHANNEL_ID = "baby_stopped"
        private const val STOPPED_NOTIFICATION_ID = 6
        private const val NOTIFICATION_ID = 1
        private const val LOCAL_SAMPLE_RATE = 16_000
        private const val STATUS_INTERVAL_MS = 30_000L

        /** Depuis Android 10, deux enregistrements du micro par la même application reçoivent tous deux le son. */
        private val CONCURRENT_CAPTURE = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        private const val MIC_WATCHDOG_MS = 1_000L
        private const val MIC_LOST_MS = 20_000L
        private const val SILENCE_CHECK_MS = 1_000L
        private const val FRAMES_PER_CHECK = 10 // une fois par seconde
        private const val WEBRTC_FRESH_MS = 1_500L
        private const val CONNECT_GRACE_MS = 5_000L
        private const val NO_SAMPLES_AFTER_CONNECT_MS = 4_000L
        private const val LOCAL_CAPTURE_RETRY_MS = 1_000L
        private const val EMPTY_READ_PAUSE_MS = 20L
        private const val TALK_MAX_MS = 5 * 60_000L
        private const val BLIND_NOTICE_MS = 10_000L
        private const val PAIRING_REQUEST_TIMEOUT_MS = 15_000L
        private const val PAIRING_PREFIX = "pairing:"
        private const val MAX_PAIRING_FAILURES = 5
        private const val MDNS_NAME = "Babyphone"
        private const val ACTION_STOP = "fr.penpenic.babyphone.action.STOP_MONITOR"
        private const val ACTION_PAIR = "fr.penpenic.babyphone.action.PAIR"
        private const val ACTION_CANCEL_PAIR = "fr.penpenic.babyphone.action.CANCEL_PAIR"
        private const val ACTION_COMMAND = "fr.penpenic.babyphone.action.BABY_COMMAND"
        private const val EXTRA_ACTION = "action"
        private const val EXTRA_SCAPE = "scape"
        private const val EXTRA_MINUTES = "minutes"
        private const val EXTRA_VOLUME = "volume"
        private const val EXTRA_ON = "on"
        private const val EXTRA_COLOR = "color"
        private const val EXTRA_BRIGHTNESS = "brightness"

        /** À appeler depuis l'écran au premier plan (exigence Android 14 pour un service micro/caméra). */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, BabyMonitorService::class.java))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, BabyMonitorService::class.java).setAction(ACTION_STOP))
        }

        /** Affiche un QR code d'appairage pendant 2 minutes. */
        fun startPairing(context: Context) {
            context.startService(Intent(context, BabyMonitorService::class.java).setAction(ACTION_PAIR))
        }

        fun cancelPairing(context: Context) {
            context.startService(Intent(context, BabyMonitorService::class.java).setAction(ACTION_CANCEL_PAIR))
        }

        /** Berceuse depuis l'écran du bébé ; `scape = null` l'arrête. */
        fun lullaby(context: Context, scape: Soundscape?, minutes: Int) {
            context.startService(
                Intent(context, BabyMonitorService::class.java).setAction(ACTION_COMMAND)
                    .putExtra(EXTRA_ACTION, CommandPayload.LULLABY)
                    .putExtra(EXTRA_SCAPE, scape?.name)
                    .putExtra(EXTRA_MINUTES, minutes),
            )
        }

        /** Volume de ce téléphone (0..1), réglé depuis son écran. */
        fun volume(context: Context, volume: Double) {
            context.startService(
                Intent(context, BabyMonitorService::class.java).setAction(ACTION_COMMAND)
                    .putExtra(EXTRA_ACTION, CommandPayload.VOLUME)
                    .putExtra(EXTRA_VOLUME, volume),
            )
        }

        fun nightLight(context: Context, on: Boolean, color: NightLightColor, brightness: Double) {
            context.startService(
                Intent(context, BabyMonitorService::class.java).setAction(ACTION_COMMAND)
                    .putExtra(EXTRA_ACTION, CommandPayload.NIGHT_LIGHT)
                    .putExtra(EXTRA_ON, on)
                    .putExtra(EXTRA_COLOR, color.name)
                    .putExtra(EXTRA_BRIGHTNESS, brightness),
            )
        }
    }
}
