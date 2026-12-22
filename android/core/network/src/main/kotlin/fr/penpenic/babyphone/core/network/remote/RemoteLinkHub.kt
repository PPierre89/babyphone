package fr.penpenic.babyphone.core.network.remote

import fr.penpenic.babyphone.core.crypto.AeadCipher
import fr.penpenic.babyphone.core.network.PeerLink
import fr.penpenic.babyphone.core.network.SignalingMessage
import fr.penpenic.babyphone.core.network.Transport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * Transforme la connexion au NAS en liaisons [PeerLink] individuelles, une par appareil appairé en ligne.
 *
 * Un seul fil lit les messages du NAS et les distribue : aucun message ne peut être perdu entre
 * l'arrivée d'un appareil et la création de sa liaison. Les messages d'appareils sans clé de lien
 * (non appairés) sont ignorés.
 *
 * @param cipherFor clé de lien partagée avec un appareil, ou `null` s'il n'est pas appairé.
 * @param onLink appelé pour chaque nouvelle liaison (le téléphone bébé y branche ses sessions).
 * @param floorFor mémoire durable de l'anti-rejeu pour un appareil (voir [PayloadSealer]).
 * @param maxQueueAgeMs un message resté plus longtemps en attente de lecture est jeté : il est périmé.
 * @param clock horloge monotone en millisecondes (remplaçable pour les tests).
 */
class RemoteLinkHub(
    private val remote: RemoteSignaling,
    private val myId: String,
    private val cipherFor: (String) -> AeadCipher?,
    private val scope: CoroutineScope,
    private val onLink: (PeerLink) -> Unit = {},
    private val floorFor: (String) -> ReplayFloor? = { null },
    private val maxQueueAgeMs: Long = 15_000,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val links = mutableMapOf<String, RemotePeerLink>()

    /** Un scelleur par appareil, gardé d'une liaison à l'autre : la mémoire anti-rejeu survit aux reconnexions. */
    private val sealers = mutableMapOf<String, PayloadSealer>()
    private val job: Job

    init {
        remote.onMessage = { message -> message.from?.let { linkInternal(it)?.deliver(message) } }
        job = scope.launch {
            combine(remote.state, remote.onlinePeers) { state, peers -> if (state is RemoteState.Online) peers else emptySet() }
                .collect { online ->
                    val gone = synchronized(links) { links.keys.filter { it !in online } }
                    gone.forEach { synchronized(links) { links.remove(it) }?.close() }
                    online.forEach { linkFor(it) }
                }
        }
    }

    /** Arrête la distribution et ferme toutes les liaisons (changement de NAS, arrêt du service). */
    fun close() {
        job.cancel()
        remote.onMessage = {}
        synchronized(links) { sealers.values.toList() }.forEach { it.flush() }
        synchronized(links) { links.values.toList() }.forEach { it.close() }
    }

    /** Liaison vers [peerId] s'il est en ligne et appairé. */
    fun linkFor(peerId: String): PeerLink? = linkInternal(peerId)

    /** Écart d'horloge qui fait refuser les messages de [peerId], ou `null` (voir [PayloadSealer.clockSkewMs]). */
    fun clockSkewMs(peerId: String): Long? = synchronized(links) { sealers[peerId] }?.clockSkewMs

    private fun linkInternal(peerId: String): RemotePeerLink? {
        if (peerId !in remote.onlinePeers.value) return null
        var created: RemotePeerLink? = null
        val link = synchronized(links) {
            links[peerId]?.takeUnless { it.closed.value } ?: run {
                val cipher = cipherFor(peerId) ?: return null
                val sealer = sealers.getOrPut(peerId) { PayloadSealer(cipher, floor = floorFor(peerId)) }
                RemotePeerLink(peerId, sealer).also {
                    links[peerId] = it
                    created = it
                }
            }
        }
        created?.let(onLink)
        return link
    }

    private fun RemotePeerLink.deliver(message: SignalingMessage) {
        val opened = sealer.open(message, myId) ?: return
        heardAt = clock()
        inbox.trySend(Queued(clock(), opened))
    }

    /** Message ouvert et heure (horloge monotone, ms) de son arrivée. */
    private class Queued(val atMs: Long, val message: SignalingMessage)

    private inner class RemotePeerLink(override val peerId: String, val sealer: PayloadSealer) : PeerLink {
        override val transport = Transport.REMOTE

        // La liaison existe dès que l'appareil est en ligne, même quand personne ne la lit (le parent écoute par
        // le Wi-Fi) : les messages s'y accumulaient et ressortaient d'un coup, des heures plus tard, au passage par
        // le NAS (anciens états, anciennes alertes). On garde les plus récents et on jette les messages périmés.
        val inbox = Channel<Queued>(capacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        private val _closed = MutableStateFlow(false)

        /** Dernier message valide (horloge monotone, ms). */
        @Volatile
        var heardAt = clock()

        override fun silentForMs(): Long = clock() - heardAt

        override val incoming: Flow<SignalingMessage> = inbox.receiveAsFlow()
            .filter { clock() - it.atMs <= maxQueueAgeMs }
            .map { it.message }
        override val closed: StateFlow<Boolean> = _closed.asStateFlow()

        override fun send(message: SignalingMessage): Boolean =
            !_closed.value && remote.send(sealer.seal(message, myId, peerId))

        override fun close() {
            if (_closed.value) return
            _closed.value = true
            inbox.close()
            synchronized(links) { if (links[peerId] === this) links.remove(peerId) }
        }
    }
}
