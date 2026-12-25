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
import fr.penpenic.babyphone.core.network.lan.LanAddress
import fr.penpenic.babyphone.core.network.lan.LanDiscovery
import fr.penpenic.babyphone.core.network.lan.LanSignalingClient
import fr.penpenic.babyphone.core.network.lan.WifiAwake
import fr.penpenic.babyphone.core.network.lan.WifiPresence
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.AudioTrack
import java.io.IOException
import javax.net.ssl.SSLContext

/**
 * Service au premier plan du téléphone parent : écoute (ou veille) le téléphone bébé, écran éteint compris.
 *
 * - Chemin : d'abord le Wi-Fi (TLS mutuel, clé du bébé épinglée), sinon le NAS s'il est configuré.
 * - Mode écoute continue : le son arrive en permanence. Mode veille : seulement les alertes et l'état,
 *   le son à la demande (« Écouter maintenant », ou le bouton de la notification d'alerte).
 * - Une liaison ne compte que si le téléphone bébé y donne son état : tant qu'il ne l'a pas fait, ou s'il se tait
 *   plus de 45 s, l'écran n'affiche pas « Calme » et la liaison est refaite.
 * - Se reconnecte tout seul ; sans nouvelles du bébé depuis plus de 30 s, une notification prioritaire prévient.
 * - Passé par le NAS, il revient au Wi-Fi dès que le téléphone bébé y répond.
 * - Le parent peut reporter les alertes de la chambre de 10 min ([AlertSnooze]) ; les pannes sonnent quand même.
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
    private val wifiAwake by lazy { WifiAwake(this, "babyphone:listen") }
    private val wifi by lazy { WifiPresence(this) }

    /** Liaison Wi-Fi ouverte pendant une écoute par le NAS : elle prend la suite. Seulement sur le fil [serial]. */
    private var upgrade: PeerLink? = null

    /** Alertes déjà signalées : seulement sur le fil [serial]. */
    private val alerts = AlertDeduplicator()
    private var batteryWarned = false

    /** Pannes en cours, et quand les faire sonner : seulement sur le fil [serial]. */
    private val lostAlarm = OutageAlarm()
    private val micAlarm = OutageAlarm()

    /** Report des alertes de la chambre, et sa fin programmée : seulement sur le fil [serial]. */
    private val snooze = AlertSnooze()
    private var snoozeEnd: Job? = null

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
            ACTION_SEEN -> {
                cancelOutageAlarms()
                if (loop?.isActive == true) lifecycleScope.launch(serial) { acknowledgeOutages() } else stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SNOOZE, ACTION_SNOOZE_END, ACTION_LULLABY_STOP -> {
                when {
                    loop?.isActive != true -> stopSelf()
                    intent.action == ACTION_SNOOZE -> {
                        // Tout de suite, sans attendre le fil [serial] : l'alarme est en train de sonner.
                        getSystemService(NotificationManager::class.java).cancel(ALERT_NOTIFICATION_ID)
                        lifecycleScope.launch(serial) { startSnooze() }
                    }
                    intent.action == ACTION_SNOOZE_END -> lifecycleScope.launch(serial) { endSnooze() }
                    else -> ParentListenState.request(ParentRequest.Command(CommandPayload(CommandPayload.LULLABY, scape = null)))
                }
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
        if (!startInForeground(mode)) {
            // Relancé par le système en arrière-plan, sans exemption de batterie : Android refuse. L'exception arrêtait
            // l'application sans un mot, et le parent dormait sans babyphone. Il faut le réveiller pour le lui dire.
            ParentAlerts.post(
                this, STOPPED_NOTIFICATION_ID, getString(R.string.parent_stopped_title), getString(R.string.parent_stopped_text),
                screen = AlertActivity.intent(this, AlertKind.STOPPED, STOPPED_NOTIFICATION_ID, babyId, mode),
                actions = listOf(
                    getString(R.string.parent_restart) to PendingIntent.getForegroundService(
                        this, 4, startIntent(this, babyId, mode), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                ),
            )
            stopSelf()
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).cancel(STOPPED_NOTIFICATION_ID)
        acquireLocks()
        loop?.cancel()
        ParentListenState.update {
            ListenSnapshot(status = ListenStatus.CONNECTING, babyId = babyId, mode = mode, startedAtMillis = System.currentTimeMillis(), listenNow = listenNow)
        }
        loop = lifecycleScope.launch(serial) {
            endSnooze() // une nouvelle écoute commence toujours avec ses alertes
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
                combine(store.config.map { it.alertFilter }, ParentListenState.snapshot) { filter, snapshot ->
                    val connected = snapshot.status == ListenStatus.WATCHING || snapshot.status == ListenStatus.LISTENING
                    Ongoing(filter, snapshot.outage(), snapshot.snoozedUntilMillis, lullaby = connected && snapshot.baby?.lullaby != null)
                }
                    .distinctUntilChanged()
                    .collect { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, ongoingNotification(mode, it)) }
            }
            listenForever(baby)
        }
        // Si le système tue le service, il le relance avec la même demande : l'écoute ne doit
        // jamais s'arrêter sans que le parent l'ait demandé.
        return START_REDELIVER_INTENT
    }

    override fun onDestroy() {
        journalBaby?.let { journal.record(JournalKind.STOP, it) }
        remote?.stop()
        ParentListenState.eglBase = null
        releaseLocks()
        // Le moteur audio n'est détruit qu'une fois la session en cours refermée : l'inverse faisait planter WebRTC.
        // Hors du fil principal, et hors de la portée du service, qui se termine ici.
        val running = loop
        val mic = microphone
        val audio = engine
        CoroutineScope(serial).launch {
            running?.cancelAndJoin()
            upgrade?.close()
            mic?.dispose()
            audio?.dispose()
        }
        cancelOutageAlarms()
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
        /** Dernier signe de vie du téléphone bébé (horloge monotone, ms), ou premier essai s'il n'a jamais répondu. */
        var heardAt: Long? = null
        var hadLink = false
        var switching = false
        watch = WatchClock()
        while (currentCoroutineContext().isActive) {
            val link = upgrade?.takeUnless { it.closed.value } ?: connect(baby, tls)
            upgrade = null
            var lostAt: Long? = null
            if (link != null) {
                lostAt = runLink(audio, link, { lanLink(baby, tls) }) {
                    // Le passage du NAS au Wi-Fi est voulu : ce n'est pas une coupure.
                    if (hadLink && !switching) ParentListenState.update { it.copy(interruptions = it.interruptions + 1) }
                    hadLink = true
                    attempt = 0
                    if (reportedLost) {
                        reportedLost = false
                        journal.record(JournalKind.BACK, baby.id)
                    }
                    lostAlarm.over()
                    getSystemService(NotificationManager::class.java).cancel(LOST_NOTIFICATION_ID)
                    publishSeen()
                }
            }
            if (lostAt != null) heardAt = lostAt
            // Voulu seulement si la liaison quittée servait : après une vraie coupure, l'interruption compte.
            switching = upgrade != null && lostAt != null
            if (upgrade != null) continue
            val now = SystemClock.elapsedRealtime()
            // Compté depuis le dernier signe de vie, et non depuis la fermeture de la liaison, qui vient 20 à 30 s plus
            // tard. Une liaison qui vient de tomber a droit à un essai avant l'alerte.
            val since = heardAt ?: now.also { heardAt = it }
            val unreachable = lostAt == null && now - since >= UNREACHABLE_AFTER_MS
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
                if (lostAlarm.shouldRing(now)) notifyLost()
            }
            delay(BACKOFF_MS[minOf(attempt++, BACKOFF_MS.lastIndex)])
        }
    }

    // --- Connexion : Wi-Fi d'abord, NAS ensuite ---

    private suspend fun connect(baby: PairedDevice, tls: SSLContext): PeerLink? {
        if (baby.serverUrl == null) return lanLink(baby, tls)
        return firstLink(
            scope = lifecycleScope + serial,
            // Sans Wi-Fi, l'essai local a encore un sens (partage de connexion), mais on ne l'attend pas.
            headStartMs = if (wifi.isPresent()) LAN_HEAD_START_MS else 0,
            preferred = { lanLink(baby, tls) },
            fallback = { remoteLink(baby.id) },
            discard = { it.close() },
        )
    }

    /** @param paired tel qu'au début de l'écoute : l'adresse a pu changer depuis, on relit la dernière connue. */
    private suspend fun lanLink(paired: PairedDevice, tls: SSLContext): PeerLink? {
        val baby = store.current().device(paired.id) ?: paired
        suspend fun tryLan(endpoint: BabyEndpoint): PeerLink? {
            var opened: PeerLink? = null
            return try {
                withContext(Dispatchers.IO) { LanSignalingClient.connect(endpoint.host, endpoint.port, tls, baby.id, lifecycleScope).also { opened = it } }
            } catch (e: IOException) {
                null
            } catch (e: CancellationException) {
                opened?.close() // aboutie après l'abandon : personne ne la lirait
                throw e
            }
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
        return null
    }

    private suspend fun remoteLink(babyId: String): PeerLink? = withTimeoutOrNull(REMOTE_WAIT_MS) {
        var link: PeerLink? = hub?.linkFor(babyId)
        while (link == null) {
            delay(250)
            link = hub?.linkFor(babyId)
        }
        link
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

    /**
     * @param lan tente une liaison par le Wi-Fi, pour quitter le NAS dès que possible.
     * @param onAlive appelé une fois, quand le téléphone bébé a donné son état : la liaison sert vraiment.
     * @return dernier signe de vie du téléphone bébé (horloge monotone, ms), ou `null` s'il n'en a donné aucun.
     */
    private suspend fun runLink(audio: WebRtcEngine, link: PeerLink, lan: suspend () -> PeerLink?, onAlive: () -> Unit): Long? = coroutineScope {
        val linkScope = this
        val mode = ParentListenState.snapshot.value.mode
        var session: MediaPeerSession? = null
        var sessionJobs = emptyList<Job>()
        var listenNow = false
        var wantVideo = false

        /** Session ouverte pour l'écoute renforcée : le bébé y transmet aussi les sons très faibles. */
        var boosted = false

        // Être « en ligne » sur le NAS ne prouve rien : si les messages sont refusés (horloges décalées, clé de lien
        // périmée), aucune alerte n'arrivera. Seul un état reçu du téléphone bébé établit la liaison.
        val alive = CompletableDeferred<Boolean>()
        var heardAt = SystemClock.elapsedRealtime()
        var mute = false
        var lastHeard: Long? = null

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
            val gain = store.current().listenGain
            media.setPlaybackGain(gain)
            session = media
            boosted = gain > 1.0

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
                media.startAsListener(video = wantVideo, talkback = true, everySound = boosted)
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
                        message.decodePayload(BabyStatus.serializer())?.let { onStatus(it) }
                        alive.complete(true)
                    }
                    SignalingMessage.ALERT -> message.decodePayload(AlertPayload.serializer())?.let { onAlert(it) }
                    SignalingMessage.LEVEL -> message.decodePayload(LevelPayload.serializer())?.let { ParentListenState.onLevel(it) }
                }
            }
        }
        launch {
            store.config.map { it.listenGain }.distinctUntilChanged().collect { gain ->
                session?.setPlaybackGain(gain)
                if (session != null && boosted != gain > 1.0) startMedia()
            }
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
        // Le téléphone bébé envoie son état toutes les 30 s. S'il en manque un, on le redemande (il répond à `levels`
        // par son état) ; toujours rien, la liaison est morte.
        launch {
            while (isActive) {
                delay(SILENCE_CHECK_MS)
                val silent = SystemClock.elapsedRealtime() - heardAt
                if (silent > LINK_SILENCE_MS) {
                    mute = true
                    link.close()
                } else if (silent > ASK_AGAIN_MS) {
                    link.send(CommandPayload(action = CommandPayload.LEVELS, on = ParentListenState.levelsWanted.value).toMessage())
                }
            }
        }
        // Passé par le NAS : retour au Wi-Fi dès qu'il y en a un et que le téléphone bébé y répond.
        if (link.transport == Transport.REMOTE) launch {
            wifi.current().collectLatest { network ->
                if (network == null) return@collectLatest
                var tries = 0
                while (isActive) {
                    delay(LAN_RETRY_MS[minOf(tries++, LAN_RETRY_MS.lastIndex)])
                    upgrade = lan() ?: continue
                    stopMedia() // le téléphone bébé libère cette session sans attendre
                    link.close()
                    break
                }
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
                lastHeard = if (mute) heardAt else SystemClock.elapsedRealtime() - link.silentForMs()
            }
        } finally {
            if (upgrade == null) watch.blind(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - heardAt))
            // Tout ce qui vit avec la liaison, relances du son en attente comprises : une relance prévue dans 30 s
            // retenait sinon la reconnexion, avec un dernier état « Calme » resté à l'écran.
            linkScope.coroutineContext.cancelChildren()
            audio.setMicrophoneMuted(true)
            ParentListenState.clearLevel()
            session?.close()
            link.close()
        }
        lastHeard
    }

    private fun microphoneTrack(audio: WebRtcEngine): AudioTrack =
        microphone ?: audio.createMicrophoneTrack("parent-mic").also { microphone = it }

    private fun hasMicPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    // --- État et alertes ---

    private suspend fun onStatus(received: BabyStatus) {
        val now = System.currentTimeMillis()
        // Fin de la berceuse sur l'horloge de ce téléphone : celle du téléphone bébé peut être décalée.
        val status = received.lullabyLeftMs?.let { received.copy(lullabyEndsAtMillis = now + it) } ?: received
        val before = ParentListenState.snapshot.value.baby
        val watchedSince = if (status.isPaused()) {
            watch.blind(now)
            null
        } else {
            watch.watching(now)
        }
        ParentListenState.update { it.copy(baby = status, watchedSinceMillis = watchedSince) }
        if (status.micLost) {
            if (before?.micLost != true) ParentListenState.clearLevel() // la dernière mesure ne dit plus rien de la chambre
            // L'état revient toutes les 30 s : il cadence aussi l'alarme.
            if (micAlarm.shouldRing(SystemClock.elapsedRealtime())) {
                notifyOutage(MIC_NOTIFICATION_ID, getString(R.string.parent_mic_lost_title), getString(R.string.parent_mic_lost_text))
            }
        } else if (before?.micLost != false) {
            micAlarm.over()
            getSystemService(NotificationManager::class.java).cancel(MIC_NOTIFICATION_ID)
            publishSeen()
        }
        LanAddress.parse(status.lan)?.let { lan ->
            val baby = ParentListenState.snapshot.value.babyId?.let { store.current().device(it) }
            if (baby != null && (baby.lanHost != lan.host || baby.lanPort != lan.port)) store.upsert(baby.copy(lanHost = lan.host, lanPort = lan.port))
        }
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
            notify(BATTERY_NOTIFICATION_ID, getString(R.string.parent_battery_title), getString(R.string.parent_battery_text, battery))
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
        // Reportée : le halo et le journal la montrent, mais rien ne sonne.
        if (!notify || snooze.active(SystemClock.elapsedRealtime())) return
        val name = ParentListenState.snapshot.value.babyName.orEmpty()
        val time = formatTime(receivedAt)
        val current = ParentListenState.snapshot.value
        val listen = PendingIntent.getService(
            this, 1,
            Intent(this, ParentListenService::class.java)
                .setAction(ACTION_LISTEN_NOW)
                .putExtra(EXTRA_BABY, current.babyId)
                .putExtra(EXTRA_MODE, current.mode.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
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
            screen = AlertKind.CRY.takeIf { kind == JournalKind.CRY },
            actions = listOfNotNull(
                (getString(R.string.parent_listen_now) to listen).takeIf { current.status != ListenStatus.LISTENING },
                getString(R.string.parent_snooze) to actionIntent(5, ACTION_SNOOZE),
            ),
        )
    }

    /** « Reporter 10 min », depuis la notification, l'écran d'alerte ou l'application. Un nouvel appui repart pour 10 min. */
    private fun startSnooze() {
        // Une alerte a pu sonner entre l'appui et maintenant.
        getSystemService(NotificationManager::class.java).cancel(ALERT_NOTIFICATION_ID)
        snooze.start(SystemClock.elapsedRealtime())
        ParentListenState.update { it.copy(snoozedUntilMillis = System.currentTimeMillis() + AlertSnooze.DURATION_MS) }
        snoozeEnd?.cancel()
        snoozeEnd = lifecycleScope.launch(serial) {
            delay(AlertSnooze.DURATION_MS)
            endSnooze()
        }
    }

    private fun endSnooze() {
        snooze.cancel()
        ParentListenState.update { it.copy(snoozedUntilMillis = null) }
        snoozeEnd?.cancel()
    }

    private fun actionIntent(code: Int, action: String): PendingIntent = PendingIntent.getService(
        this, code, Intent(this, ParentListenService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun notifyLost() = notifyOutage(
        LOST_NOTIFICATION_ID,
        getString(R.string.parent_lost_title),
        getString(if (ParentListenState.snapshot.value.clockSkewMs != null) R.string.parent_lost_clock_text else R.string.parent_lost_text),
    )

    /** « J'ai vu » sur la notification, ou la balayer : même effet que le bouton de l'écran d'alerte. */
    private fun notifyOutage(id: Int, title: String, text: String) {
        val seen = PendingIntent.getService(this, 3, seenIntent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        notify(id, title, text, screen = AlertKind.OUTAGE, actions = listOf(getString(R.string.parent_seen) to seen), dismissed = seen)
    }

    private fun acknowledgeOutages() {
        val now = SystemClock.elapsedRealtime()
        lostAlarm.acknowledge(now)
        micAlarm.acknowledge(now)
        publishSeen()
    }

    private fun publishSeen() = ParentListenState.update { it.copy(alarmSeen = lostAlarm.seen || micAlarm.seen) }

    private fun cancelOutageAlarms() = getSystemService(NotificationManager::class.java).run {
        cancel(LOST_NOTIFICATION_ID)
        cancel(MIC_NOTIFICATION_ID)
    }

    private fun notify(id: Int, title: String, text: String, screen: AlertKind? = null, actions: List<Pair<String, PendingIntent>> = emptyList(), dismissed: PendingIntent? = null) {
        val current = ParentListenState.snapshot.value
        ParentAlerts.post(this, id, title, text, screen?.let { AlertActivity.intent(this, it, id, current.babyId, current.mode) }, actions, dismissed)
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
        wifiAwake.acquire()
    }

    private fun releaseLocks() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiAwake.release()
    }

    /** @return `false` si Android refuse le service au premier plan (relance depuis l'arrière-plan). */
    private fun startInForeground(mode: ListenMode): Boolean {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.parent_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, ongoingNotification(mode, Ongoing()), type)
            true
        } catch (e: SecurityException) {
            false
        } catch (e: IllegalStateException) {
            false // ForegroundServiceStartNotAllowedException (Android 12+)
        }
    }

    /**
     * Ce que dit la notification permanente.
     * @property filter alertes choisies par le parent ; `null` : pas encore lu.
     * @property lullaby une berceuse joue : la notification permet de l'arrêter sans ouvrir l'application.
     */
    private data class Ongoing(val filter: AlertFilter? = null, val outage: Outage? = null, val snoozedUntil: Long? = null, val lullaby: Boolean = false)

    /** La notification ne promet que ce qui arrivera. */
    private fun ongoingNotification(mode: ListenMode, state: Ongoing): Notification {
        val filter = state.filter
        val outage = state.outage
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(fr.penpenic.babyphone.core.data.R.drawable.ic_stat_babyphone)
            .setContentTitle(getString(if (mode == ListenMode.CONTINUOUS) R.string.parent_notification_title else R.string.parent_notification_watch))
            .setContentText(
                when {
                    outage == Outage.UNREACHABLE -> getString(R.string.parent_notification_unreachable)
                    outage == Outage.MIC -> getString(R.string.parent_notification_mic)
                    state.snoozedUntil != null -> getString(R.string.parent_snoozed_title, formatTime(state.snoozedUntil))
                    filter == AlertFilter.CRY_ONLY -> getString(R.string.parent_notification_cry)
                    filter == AlertFilter.ANY_NOISE -> getString(R.string.parent_notification_noise)
                    filter == AlertFilter.NONE -> getString(R.string.parent_notification_none)
                    else -> null
                },
            )
            .setContentIntent(openAppIntent())
            .apply {
                if (state.lullaby) addAction(0, getString(R.string.parent_lullaby_stop), actionIntent(6, ACTION_LULLABY_STOP))
                if (state.snoozedUntil != null) addAction(0, getString(R.string.parent_snooze_end), actionIntent(7, ACTION_SNOOZE_END))
            }
            .addAction(0, getString(R.string.parent_notification_stop), actionIntent(2, ACTION_STOP))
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
        private const val STOPPED_NOTIFICATION_ID = 7
        private const val MIC_NOTIFICATION_ID = 8
        private const val STATS_INTERVAL_MS = 2_000L

        /** Une session audio doit s'établir en 20 s ; interrompue plus de 15 s, elle est relancée. */
        private const val CONNECT_TIMEOUT_MS = 20_000L
        private const val INTERRUPTED_TIMEOUT_MS = 15_000L
        private const val MEDIA_RETRY_MS = 2_000L
        private const val MAX_HANGUP_RETRY_MS = 30_000L
        private const val UNREACHABLE_AFTER_MS = 30_000L

        /** Premier état du téléphone bébé sur une nouvelle liaison, puis silence maximal (il parle toutes les 30 s). */
        private const val FIRST_STATUS_MS = 10_000L
        private const val ASK_AGAIN_MS = 35_000L
        private const val LINK_SILENCE_MS = 45_000L
        private const val SILENCE_CHECK_MS = 5_000L
        private const val MDNS_WAIT_MS = 2_500L
        private const val REMOTE_WAIT_MS = 6_000L

        /** Avance laissée au Wi-Fi sur le NAS, puis essais de retour au Wi-Fi pendant une écoute par le NAS. */
        private const val LAN_HEAD_START_MS = 3_000L
        private val LAN_RETRY_MS = longArrayOf(3_000, 30_000, 120_000, 300_000)
        private const val LOW_BATTERY = 15
        private val BACKOFF_MS = longArrayOf(500, 1_000, 2_000, 5_000, 10_000)
        private const val EXTRA_BABY = "baby"
        private const val EXTRA_MODE = "mode"
        private const val ACTION_STOP = "fr.penpenic.babyphone.action.STOP_LISTEN"
        private const val ACTION_LISTEN_NOW = "fr.penpenic.babyphone.action.LISTEN_NOW"
        private const val ACTION_SEEN = "fr.penpenic.babyphone.action.ALARM_SEEN"
        private const val ACTION_SNOOZE = "fr.penpenic.babyphone.action.SNOOZE"
        private const val ACTION_SNOOZE_END = "fr.penpenic.babyphone.action.SNOOZE_END"
        private const val ACTION_LULLABY_STOP = "fr.penpenic.babyphone.action.LULLABY_STOP"

        private fun startIntent(context: Context, babyId: String, mode: ListenMode) = Intent(context, ParentListenService::class.java)
            .putExtra(EXTRA_BABY, babyId)
            .putExtra(EXTRA_MODE, mode.name)

        private fun seenIntent(context: Context) = Intent(context, ParentListenService::class.java).setAction(ACTION_SEEN)

        fun start(context: Context, babyId: String, mode: ListenMode) = ContextCompat.startForegroundService(context, startIntent(context, babyId, mode))

        /** « J'ai vu » : la panne en cours ne sonne plus que pour un rappel. */
        internal fun acknowledge(context: Context) {
            context.startService(seenIntent(context))
        }

        /** Reporte les alertes de la chambre de 10 min, ou les rétablit tout de suite ([on] = false). */
        internal fun snooze(context: Context, on: Boolean) {
            context.startService(Intent(context, ParentListenService::class.java).setAction(if (on) ACTION_SNOOZE else ACTION_SNOOZE_END))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ParentListenService::class.java).setAction(ACTION_STOP))
        }
    }
}

