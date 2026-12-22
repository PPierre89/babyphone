package fr.penpenic.babyphone.feature.parent

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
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
import fr.penpenic.babyphone.core.crypto.Secrets
import fr.penpenic.babyphone.core.data.AlertFilter
import fr.penpenic.babyphone.core.data.AppInfo
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.data.DeviceNames
import fr.penpenic.babyphone.core.data.journal.JournalKind
import fr.penpenic.babyphone.core.data.journal.JournalStore
import fr.penpenic.babyphone.core.data.ListenMode
import fr.penpenic.babyphone.core.data.PairedDevice
import fr.penpenic.babyphone.core.media.EngineRole
import fr.penpenic.babyphone.core.media.LatencyEstimator
import fr.penpenic.babyphone.core.media.MediaPeerSession
import fr.penpenic.babyphone.core.media.SessionState
import fr.penpenic.babyphone.core.media.StatsSample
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
import fr.penpenic.babyphone.core.network.lan.BabyEndpoint
import fr.penpenic.babyphone.core.network.lan.LanDiscovery
import fr.penpenic.babyphone.core.network.lan.LanSignalingClient
import fr.penpenic.babyphone.core.network.remote.PrefsReplayFloor
import fr.penpenic.babyphone.core.network.remote.RemoteLinkHub
import fr.penpenic.babyphone.core.network.remote.RemoteSignaling
import fr.penpenic.babyphone.core.network.remote.RemoteState
import fr.penpenic.babyphone.core.network.tls.PinnedTls
import fr.penpenic.babyphone.core.network.toMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.AudioTrack
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import javax.net.ssl.SSLContext

/**
 * Service au premier plan du téléphone parent : écoute (ou veille) le téléphone bébé, écran éteint compris.
 *
 * - Chemin : d'abord le Wi-Fi (TLS mutuel, clé du bébé épinglée), sinon le NAS s'il est configuré.
 * - Mode écoute continue : le son arrive en permanence. Mode veille : seulement les alertes et l'état,
 *   le son à la demande (« Écouter maintenant », ou le bouton de la notification d'alerte).
 * - Une liaison ne compte que si le téléphone bébé y donne son état : tant qu'il ne l'a pas fait, ou s'il se tait
 *   plus de 75 s, l'écran n'affiche pas « Calme » et la liaison est refaite.
 * - Se reconnecte tout seul ; si le bébé reste injoignable plus de 30 s, une notification prioritaire prévient.
 */
class ParentListenService : LifecycleService() {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val serial = Dispatchers.Default.limitedParallelism(1)

    private val store by lazy { BabyphoneStore.get(this) }
    private val journal by lazy { JournalStore.get(this) }

    /** Téléphone bébé écouté, pour le journal. */
    @Volatile
    private var journalBaby: String? = null

    /** Le téléphone bébé a été signalé injoignable : son retour sera noté au journal. */
    private var reportedLost = false
    private val identity by lazy { AndroidDeviceKeyStore.get(this) }
    private var engine: WebRtcEngine? = null
    private var microphone: AudioTrack? = null
    private var loop: Job? = null
    private var remote: RemoteSignaling? = null
    private var hub: RemoteLinkHub? = null
    private var remoteKey: Pair<String, String>? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    /** Alertes déjà signalées : seulement sur le fil [serial]. */
    private val alerts = AlertDeduplicator()
    private var batteryWarned = false

    /** Périodes réellement surveillées, pour « Calme depuis… » : seulement sur le fil [serial]. */
    private var watch = WatchClock()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // « Écouter » d'une notification. Une demande redélivrée par le système après l'arrêt du processus
        // relance la surveillance, sans ouvrir le son de lui-même.
        val listenNow = intent?.action == ACTION_LISTEN_NOW && (flags and START_FLAG_REDELIVERY) == 0
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_LISTEN_NOW -> if (loop?.isActive == true) {
                if (listenNow) ParentListenState.request(ParentRequest.ListenNow(true))
                return START_REDELIVER_INTENT
            }
        }
        // La demande « Écouter » porte aussi le bébé et le mode : redélivrée seule après l'arrêt du processus,
        // elle suffit à reprendre la même surveillance (avant, le service s'arrêtait sans prévenir).
        val current = ParentListenState.snapshot.value
        val babyId = intent?.getStringExtra(EXTRA_BABY) ?: current.babyId
        val mode = intent?.getStringExtra(EXTRA_MODE)?.let { m -> ListenMode.entries.firstOrNull { it.name == m } }
            ?: current.mode.takeIf { current.babyId != null }
            ?: ListenMode.CONTINUOUS
        if (babyId == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground(mode)
        acquireLocks()
        loop?.cancel()
        ParentListenState.update {
            ListenSnapshot(status = ListenStatus.CONNECTING, babyId = babyId, mode = mode, startedAtMillis = System.currentTimeMillis(), listenNow = listenNow)
        }
        loop = lifecycleScope.launch(serial) {
            val baby = store.current().device(babyId)
            if (baby == null) {
                stopSelf()
                return@launch
            }
            ParentListenState.update { it.copy(babyName = baby.name) }
            if (journalBaby != baby.id) {
                journalBaby?.let { journal.record(JournalKind.STOP, it) }
                journal.record(JournalKind.START, baby.id)
                journalBaby = baby.id
            }
            launch {
                store.config.map { it.alertFilter }.distinctUntilChanged().collect { filter ->
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, ongoingNotification(mode, filter))
                }
            }
            listenForever(baby)
        }
        // Si le système tue le service, il le relance avec la même demande : l'écoute ne doit
        // jamais s'arrêter sans que le parent l'ait demandé.
        return START_REDELIVER_INTENT
    }

    override fun onDestroy() {
        journalBaby?.let { journal.record(JournalKind.STOP, it) }
        loop?.cancel()
        remote?.stop()
        microphone?.dispose()
        engine?.dispose()
        ParentListenState.eglBase = null
        releaseLocks()
        getSystemService(NotificationManager::class.java).cancel(LOST_NOTIFICATION_ID)
        ParentListenState.reset()
        super.onDestroy()
    }

    private suspend fun listenForever(baby: PairedDevice) {
        val audio = engine ?: WebRtcEngine(this, EngineRole.PARENT).also {
            // Micro coupé hors de l'appui sur « Parler » : rien de cette pièce ne part vers la chambre.
            it.setMicrophoneMuted(true)
            engine = it
            ParentListenState.eglBase = it.eglBase
        }
        startRemote(baby)
        val tls = PinnedTls.context(identity) { key -> Secrets.b64(key) == baby.publicKey }
        var attempt = 0
        var unreachableSince: Long? = null
        var hadLink = false
        watch = WatchClock()
        while (currentCoroutineContext().isActive) {
            val link = connect(baby, tls)
            if (link != null) {
                runLink(audio, link) {
                    if (hadLink) ParentListenState.update { it.copy(interruptions = it.interruptions + 1) }
                    hadLink = true
                    attempt = 0
                    unreachableSince = null
                    if (reportedLost) {
                        reportedLost = false
                        journal.record(JournalKind.BACK, baby.id)
                    }
                    getSystemService(NotificationManager::class.java).cancel(LOST_NOTIFICATION_ID)
                }
            }
            val now = System.currentTimeMillis()
            val since = unreachableSince ?: now.also { unreachableSince = it }
            val unreachable = now - since >= UNREACHABLE_AFTER_MS
            ParentListenState.update {
                it.copy(
                    status = if (unreachable) ListenStatus.UNREACHABLE else ListenStatus.RECONNECTING,
                    transport = null, video = null, latencyMs = null, lossPercent = null, talking = false,
                    clockSkewMs = hub?.clockSkewMs(baby.id),
                )
            }
            if (unreachable) {
                if (!reportedLost) journal.record(JournalKind.LOST, baby.id)
                reportedLost = true
                notifyLost()
            }
            delay(BACKOFF_MS[minOf(attempt++, BACKOFF_MS.lastIndex)])
        }
    }

    // --- Connexion : Wi-Fi d'abord, NAS ensuite ---

    private suspend fun connect(baby: PairedDevice, tls: SSLContext): PeerLink? {
        suspend fun tryLan(endpoint: BabyEndpoint): PeerLink? = try {
            withContext(Dispatchers.IO) { LanSignalingClient.connect(endpoint.host, endpoint.port, tls, baby.id, lifecycleScope) }
        } catch (e: IOException) {
            null
        }
        // Dernière adresse connue d'abord (cas le plus fréquent, immédiat), puis annonce mDNS si elle a changé.
        val host = baby.lanHost
        val port = baby.lanPort
        val last = if (host != null && port != null) BabyEndpoint(baby.name, host, port, baby.id) else null
        last?.let { tryLan(it) }?.let { return it }
        val found = discoverOnLan(baby)
        if (found != null && found != last) {
            tryLan(found)?.let { link ->
                store.upsert(baby.copy(lanHost = found.host, lanPort = found.port))
                return link
            }
        }
        val remoteHub = hub ?: return null
        return withTimeoutOrNull(REMOTE_WAIT_MS) {
            var link: PeerLink? = remoteHub.linkFor(baby.id)
            while (link == null) {
                delay(250)
                link = remoteHub.linkFor(baby.id)
            }
            link
        }
    }

    /** Annonce mDNS du téléphone bébé : son adresse peut changer après un redémarrage de la box. */
    private suspend fun discoverOnLan(baby: PairedDevice): BabyEndpoint? = withTimeoutOrNull(MDNS_WAIT_MS) {
        LanDiscovery(this@ParentListenService).discover().firstOrNull { list -> list.any { it.id == baby.id } }?.firstOrNull { it.id == baby.id }
    }

    private fun startRemote(baby: PairedDevice) {
        val url = baby.serverUrl ?: return
        val family = baby.familyId ?: return
        if (remoteKey == url to family) return
        hub?.close()
        remote?.stop()
        remote = null
        hub = null
        remoteKey = url to family
        lifecycleScope.launch {
            val cfg = store.current()
            val signaling = RemoteSignaling(url, family, cfg.deviceId, identity, lifecycleScope, appVersion = AppInfo.version(this@ParentListenService))
            hub = RemoteLinkHub(
                signaling,
                cfg.deviceId,
                { id -> if (id == baby.id) AndroidLinkKeyStore.cipher(id) else null },
                lifecycleScope,
                floorFor = { id -> PrefsReplayFloor(this@ParentListenService, id) },
            )
            remote = signaling
            signaling.start()
        }
    }

    // --- Une liaison, jusqu'à sa coupure ---

    /** @param onAlive appelé une fois, quand le téléphone bébé a donné son état : la liaison sert vraiment. */
    private suspend fun runLink(audio: WebRtcEngine, link: PeerLink, onAlive: () -> Unit) = coroutineScope {
        val linkScope = this
        val mode = ParentListenState.snapshot.value.mode
        var session: MediaPeerSession? = null
        var sessionJobs = emptyList<Job>()
        var listenNow = false
        var wantVideo = false

        // Être « en ligne » sur le NAS ne prouve rien : si les messages sont refusés (horloges décalées, clé de lien
        // périmée), aucune alerte n'arrivera. Seul un état reçu du téléphone bébé établit la liaison.
        val alive = CompletableDeferred<Boolean>()
        var heardAt = SystemClock.elapsedRealtime()

        /** Sessions abandonnées par le bébé d'affilée : la relance s'espace si le problème persiste. */
        var babyHangups = 0

        fun wantMedia() = mode == ListenMode.CONTINUOUS || listenNow || wantVideo

        fun stopMedia() {
            sessionJobs.forEach { it.cancel() }
            sessionJobs = emptyList()
            if (session != null) link.send(SignalingMessage(type = SignalingMessage.HANGUP))
            session?.close()
            session = null
            ParentListenState.update { it.copy(status = ListenStatus.WATCHING, video = null, latencyMs = null, lossPercent = null, talking = false) }
        }

        suspend fun startMedia() {
            stopMedia()
            if (!wantMedia()) return
            val ice = if (link.transport == Transport.REMOTE) (remote?.state?.value as? RemoteState.Online)?.iceServers.orEmpty() else emptyList()
            val media = MediaPeerSession(audio, ice, link::send)
            media.setPlaybackGain(store.current().listenGain)
            session = media

            // Relance dans la portée de la liaison : celle de la session va être annulée.
            fun restart(afterMs: Long) = linkScope.launch {
                delay(afterMs)
                if (session === media) startMedia()
            }

            sessionJobs = listOf(
                launch {
                    media.state.collect { state ->
                        when (state) {
                            SessionState.CONNECTED -> {
                                babyHangups = 0
                                ParentListenState.update { it.copy(status = ListenStatus.LISTENING) }
                            }
                            // Le son ne passe plus : le halo le dit, « Parler » disparaît (ce qui referme le micro).
                            SessionState.INTERRUPTED -> ParentListenState.update { it.copy(status = ListenStatus.WATCHING) }
                            SessionState.FAILED -> restart(1_000)
                            else -> Unit
                        }
                    }
                },
                // Chien de garde : une session qui ne s'établit pas (offre restée sans réponse) ou qui reste
                // interrompue est relancée, au lieu de rester indéfiniment sans le son.
                launch {
                    media.state.collectLatest { state ->
                        val limit = when (state) {
                            SessionState.CONNECTING -> CONNECT_TIMEOUT_MS
                            SessionState.INTERRUPTED -> INTERRUPTED_TIMEOUT_MS
                            else -> return@collectLatest
                        }
                        delay(limit)
                        restart(0)
                    }
                },
                launch { media.remoteVideo.collect { track -> ParentListenState.update { it.copy(video = track) } } },
                launch {
                    var previous: StatsSample? = null
                    while (isActive) {
                        delay(STATS_INTERVAL_MS)
                        // Latence et pertes ne servent qu'à l'écran : tableau de bord caché, on ne réveille plus le
                        // processeur toutes les 2 s pour les mesurer (on attend son retour sans rien faire).
                        if (!ParentListenState.levelsWanted.value) {
                            ParentListenState.levelsWanted.first { it }
                            previous = null
                            continue
                        }
                        if (media.state.value != SessionState.CONNECTED) continue
                        val current = media.sample()
                        val quality = LatencyEstimator.estimate(previous, current)
                        previous = current
                        ParentListenState.update { it.copy(latencyMs = quality.latencyMs, lossPercent = quality.lossPercent, relayed = current.relayed) }
                    }
                },
            )
            try {
                media.startAsListener(video = wantVideo, talkback = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Offre impossible : on réessaie plutôt que de rester sans le son jusqu'à la prochaine coupure.
                restart(MEDIA_RETRY_MS)
            }
        }

        // Lancé une fois la liaison prouvée.
        fun collectRequests() = launch(start = CoroutineStart.UNDISPATCHED) {
            ParentListenState.requests.collect { request ->
                when (request) {
                    is ParentRequest.ListenNow -> {
                        listenNow = request.on
                        ParentListenState.update { it.copy(listenNow = request.on) }
                        startMedia()
                    }
                    is ParentRequest.Video -> {
                        wantVideo = request.on
                        ParentListenState.update { it.copy(videoRequested = request.on) }
                        startMedia()
                    }
                    is ParentRequest.Talk -> {
                        val talking = request.on && hasMicPermission() && session != null
                        val wasTalking = ParentListenState.snapshot.value.talking
                        // Le téléphone bébé n'ouvre son haut-parleur que sur ce signal, et le referme à la fin.
                        if (talking) link.send(CommandPayload(action = CommandPayload.TALK, on = true).toMessage())
                        audio.setMicrophoneMuted(!talking)
                        session?.setTalking(talking, if (talking) microphoneTrack(audio) else null)
                        if (!talking && wasTalking) link.send(CommandPayload(action = CommandPayload.TALK, on = false).toMessage())
                        ParentListenState.update { it.copy(talking = talking) }
                    }
                    is ParentRequest.Command -> link.send(request.payload.toMessage())
                }
            }
        }
        launch {
            link.incoming.collect { message ->
                heardAt = SystemClock.elapsedRealtime()
                when (message.type) {
                    // Une réponse malformée ne doit pas faire tomber le service : on renégocie.
                    SignalingMessage.ANSWER -> try {
                        session?.applyAnswer(message.payloadObject())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        startMedia()
                    }
                    SignalingMessage.ICE -> session?.addRemoteCandidate(message.payloadObject())
                    // Le téléphone bébé a abandonné la session (réponse impossible, micro indisponible) : on en relance une.
                    SignalingMessage.HANGUP -> session?.let { ended ->
                        val wait = minOf(MAX_HANGUP_RETRY_MS, 1_000L shl minOf(babyHangups++, 5))
                        linkScope.launch {
                            delay(wait)
                            if (session === ended) startMedia()
                        }
                    }
                    SignalingMessage.STATUS -> {
                        message.decodePayload(BabyStatus.serializer())?.let(::onStatus)
                        alive.complete(true)
                    }
                    SignalingMessage.ALERT -> message.decodePayload(AlertPayload.serializer())?.let { onAlert(it) }
                    SignalingMessage.LEVEL -> message.decodePayload(LevelPayload.serializer())?.let { ParentListenState.onLevel(it) }
                }
            }
        }
        launch {
            store.config.map { it.listenGain }.distinctUntilChanged().collect { session?.setPlaybackGain(it) }
        }
        launch {
            ParentListenState.levelsWanted.collect { wanted ->
                link.send(CommandPayload(action = CommandPayload.LEVELS, on = wanted).toMessage())
            }
        }
        // Notre nom, à chaque connexion et à chaque changement : le téléphone bébé met sa liste à jour.
        launch {
            store.config.map { it.deviceName }.distinctUntilChanged().collect { name ->
                link.send(CommandPayload(action = CommandPayload.NAME, name = name).toMessage())
            }
        }
        launch {
            link.closed.first { it }
            alive.complete(false)
        }
        // Le téléphone bébé envoie son état toutes les 30 s : au-delà de deux envois manqués, la liaison est morte.
        launch {
            while (isActive) {
                delay(SILENCE_CHECK_MS)
                if (SystemClock.elapsedRealtime() - heardAt > LINK_SILENCE_MS) link.close()
            }
        }
        try {
            // Le téléphone bébé donne son état dès la connexion, et en réponse à notre commande `levels`.
            if (withTimeoutOrNull(FIRST_STATUS_MS) { alive.await() } == true) {
                onAlive()
                ParentListenState.update { it.copy(status = ListenStatus.WATCHING, transport = link.transport, clockSkewMs = null) }
                // Abonnement d'abord, souhaits durables ensuite : aucune demande ne se perd entre les deux.
                collectRequests()
                listenNow = ParentListenState.snapshot.value.listenNow
                wantVideo = ParentListenState.snapshot.value.videoRequested
                startMedia()
                link.closed.first { it }
            }
        } finally {
            watch.blind(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - heardAt))
            // Tout ce qui vit avec la liaison, relances du son en attente comprises : une relance prévue dans 30 s
            // retenait sinon la reconnexion, avec un dernier état « Calme » resté à l'écran.
            linkScope.coroutineContext.cancelChildren()
            audio.setMicrophoneMuted(true)
            ParentListenState.clearLevel()
            session?.close()
            link.close()
        }
    }

    private fun microphoneTrack(audio: WebRtcEngine): AudioTrack =
        microphone ?: audio.createMicrophoneTrack("parent-mic").also { microphone = it }

    private fun hasMicPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    // --- État et alertes ---

    private fun onStatus(status: BabyStatus) {
        val now = System.currentTimeMillis()
        val watchedSince = if (status.isPaused()) {
            watch.blind(now)
            null
        } else {
            watch.watching(now)
        }
        ParentListenState.update { it.copy(baby = status, watchedSinceMillis = watchedSince) }
        // Le téléphone bébé a été renommé : l'accueil, le tableau de bord et les notifications suivent.
        DeviceNames.clean(status.name)?.let { name ->
            val babyId = ParentListenState.snapshot.value.babyId
            if (name != ParentListenState.snapshot.value.babyName && babyId != null) {
                ParentListenState.update { it.copy(babyName = name) }
                lifecycleScope.launch { store.rename(babyId, name) }
            }
        }
        val battery = status.battery ?: return
        if (battery <= LOW_BATTERY && status.charging == false && !batteryWarned) {
            batteryWarned = true
            journalBaby?.let { journal.record(JournalKind.BATTERY, it, "$battery %") }
            notify(BATTERY_NOTIFICATION_ID, getString(R.string.parent_battery_title), getString(R.string.parent_battery_text, battery), listenAction = false)
        } else if (battery > LOW_BATTERY + 5 || status.charging == true) {
            batteryWarned = false
        }
    }

    private suspend fun onAlert(alert: AlertPayload) {
        // La même alerte peut arriver par le Wi-Fi et par le NAS : on ne la signale qu'une fois.
        if (!alerts.isNew(alert)) return
        // L'heure d'émission vient de l'horloge du téléphone bébé, qui peut être décalée : le halo, la notification
        // et le journal utilisent l'heure de réception, sur l'horloge de ce téléphone.
        val receivedAt = System.currentTimeMillis()
        ParentListenState.update { it.copy(lastAlert = alert.copy(at = receivedAt)) }
        val kind = when (alert.kind) {
            AlertPayload.KIND_CRY -> JournalKind.CRY
            AlertPayload.KIND_MOTION -> JournalKind.MOTION
            else -> JournalKind.NOISE
        }
        journalBaby?.let { journal.record(kind, it, at = receivedAt) }
        val filter = store.current().alertFilter
        val cry = alert.kind == AlertPayload.KIND_CRY
        val notify = when (filter) {
            AlertFilter.CRY_ONLY -> cry
            AlertFilter.ANY_NOISE -> true
            AlertFilter.NONE -> false
        }
        if (!notify) return
        val name = ParentListenState.snapshot.value.babyName.orEmpty()
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(receivedAt))
        notify(
            ALERT_NOTIFICATION_ID,
            getString(
                when (kind) {
                    JournalKind.CRY -> R.string.parent_alert_cry
                    JournalKind.MOTION -> R.string.parent_alert_motion
                    else -> R.string.parent_alert_noise
                },
                name,
            ),
            getString(R.string.parent_alert_text, time),
            listenAction = ParentListenState.snapshot.value.status != ListenStatus.LISTENING,
            urgent = kind == JournalKind.CRY,
        )
    }

    private fun notifyLost() = notify(
        LOST_NOTIFICATION_ID,
        getString(R.string.parent_lost_title),
        getString(if (ParentListenState.snapshot.value.clockSkewMs != null) R.string.parent_lost_clock_text else R.string.parent_lost_text),
        listenAction = false,
        urgent = true,
    )

    private fun notify(id: Int, title: String, text: String, listenAction: Boolean, urgent: Boolean = false) {
        val current = ParentListenState.snapshot.value
        val listen = if (listenAction) {
            getString(R.string.parent_listen_now) to PendingIntent.getService(
                this, 1,
                Intent(this, ParentListenService::class.java)
                    .setAction(ACTION_LISTEN_NOW)
                    .putExtra(EXTRA_BABY, current.babyId)
                    .putExtra(EXTRA_MODE, current.mode.name),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        } else {
            null
        }
        ParentAlerts.post(this, id, title, text, urgent, listen)
    }

    private fun openAppIntent(): PendingIntent? = packageManager.getLaunchIntentForPackage(packageName)?.let {
        PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    @SuppressLint("WakelockTimeout") // tenu tant que l'écoute est active, libéré dans onDestroy
    private fun acquireLocks() {
        if (wakeLock?.isHeld != true) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "babyphone:listen")
                .apply { acquire() }
        }
        if (wifiLock?.isHeld != true) {
            wifiLock = getSystemService(WifiManager::class.java).createWifiLock(wifiLockMode(), "babyphone:listen").apply { acquire() }
        }
    }

    private fun releaseLocks() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
    }

    private fun startInForeground(mode: ListenMode) {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.parent_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, ongoingNotification(mode, filter = null), type)
    }

    /** @param filter alertes choisies par le parent : la notification ne promet que ce qui arrivera. `null` : pas encore lu. */
    private fun ongoingNotification(mode: ListenMode, filter: AlertFilter?): Notification {
        val stop = PendingIntent.getService(
            this, 2, Intent(this, ParentListenService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(fr.penpenic.babyphone.core.data.R.drawable.ic_stat_babyphone)
            .setContentTitle(getString(if (mode == ListenMode.CONTINUOUS) R.string.parent_notification_title else R.string.parent_notification_watch))
            .setContentText(
                when (filter) {
                    null -> null
                    AlertFilter.CRY_ONLY -> getString(R.string.parent_notification_cry)
                    AlertFilter.ANY_NOISE -> getString(R.string.parent_notification_noise)
                    AlertFilter.NONE -> getString(R.string.parent_notification_none)
                },
            )
            .setContentIntent(openAppIntent())
            .addAction(0, getString(R.string.parent_stop), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "parent_listen"
        private const val NOTIFICATION_ID = 2
        private const val LOST_NOTIFICATION_ID = 3
        private const val ALERT_NOTIFICATION_ID = 4
        private const val BATTERY_NOTIFICATION_ID = 5
        private const val STATS_INTERVAL_MS = 2_000L

        /** Une session audio doit s'établir en 20 s ; interrompue plus de 15 s, elle est relancée. */
        private const val CONNECT_TIMEOUT_MS = 20_000L
        private const val INTERRUPTED_TIMEOUT_MS = 15_000L
        private const val MEDIA_RETRY_MS = 2_000L
        private const val MAX_HANGUP_RETRY_MS = 30_000L
        private const val UNREACHABLE_AFTER_MS = 30_000L

        /** Premier état du téléphone bébé sur une nouvelle liaison, puis silence maximal (il parle toutes les 30 s). */
        private const val FIRST_STATUS_MS = 10_000L
        private const val LINK_SILENCE_MS = 75_000L
        private const val SILENCE_CHECK_MS = 5_000L
        private const val MDNS_WAIT_MS = 2_500L
        private const val REMOTE_WAIT_MS = 6_000L
        private const val LOW_BATTERY = 15
        private val BACKOFF_MS = longArrayOf(500, 1_000, 2_000, 5_000, 10_000)
        private const val EXTRA_BABY = "baby"
        private const val EXTRA_MODE = "mode"
        private const val ACTION_STOP = "fr.penpenic.babyphone.action.STOP_LISTEN"
        private const val ACTION_LISTEN_NOW = "fr.penpenic.babyphone.action.LISTEN_NOW"

        fun start(context: Context, babyId: String, mode: ListenMode) {
            val intent = Intent(context, ParentListenService::class.java)
                .putExtra(EXTRA_BABY, babyId)
                .putExtra(EXTRA_MODE, mode.name)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ParentListenService::class.java).setAction(ACTION_STOP))
        }
    }
}

@Suppress("DEPRECATION")
private fun wifiLockMode(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF

