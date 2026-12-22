package fr.penpenic.babyphone.core.network.lan

import fr.penpenic.babyphone.core.network.tls.PinnedTls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Serveur de signalisation du téléphone bébé, joignable uniquement depuis le réseau local.
 *
 * Chaque connexion est un tunnel TLS mutuel : le parent doit présenter une clé appairée
 * (ou, pendant les deux minutes d'appairage, n'importe quelle clé, qui devra ensuite prouver
 * qu'elle a lu le QR code). Garde-fous supplémentaires : adresses privées uniquement,
 * nombre de connexions limité, poignée de main bornée dans le temps, trames bornées.
 *
 * @param identify associe la clé publique vérifiée par TLS à un identifiant d'appareil ;
 *   `null` ferme la connexion.
 */
class LanSignalingServer(
    private val scope: CoroutineScope,
    private val tls: SSLContext,
    private val identify: (ByteArray) -> String?,
    private val onConnection: (LanConnection) -> Unit,
    private val maxConnections: Int = 6,
    private val isAllowed: (InetAddress) -> Boolean = ::isPrivateLanAddress,
    private val heartbeat: Duration = 10.seconds,
    private val timeout: Duration = 20.seconds,
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val active = AtomicInteger(0)

    /**
     * Ouvre le serveur sur [port] (0 = port libre choisi par le système) et renvoie le port effectif.
     *
     * Un port précis est redemandé pendant une seconde au plus : après [stop], le système ne le rend qu'une fois le fil
     * d'écoute réveillé, quelques millisecondes plus tard. Sans cette attente, une surveillance relancée aussitôt
     * changeait de port. Bloquant : à appeler hors du fil principal.
     * @throws IOException si le port est toujours pris.
     */
    fun start(port: Int = 0): Int {
        var tries = if (port == 0) 1 else BIND_TRIES
        while (true) {
            try {
                return open(port)
            } catch (e: IOException) {
                if (--tries == 0) throw e
                Thread.sleep(BIND_PAUSE_MS)
            }
        }
    }

    private fun open(port: Int): Int {
        val socket = (tls.serverSocketFactory.createServerSocket() as SSLServerSocket).apply {
            reuseAddress = true
            needClientAuth = true
            enabledProtocols = PinnedTls.PROTOCOLS.filter { it in supportedProtocols }.toTypedArray()
        }
        try {
            socket.bind(InetSocketAddress(port), 8)
        } catch (e: IOException) {
            socket.close()
            throw e
        }
        serverSocket = socket
        acceptJob = scope.launch(Dispatchers.IO) { acceptLoop(socket) }
        return socket.localPort
    }

    fun stop() {
        val _ = runCatching { serverSocket?.close() }
        acceptJob?.cancel()
        serverSocket = null
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val client: Socket = try {
                server.accept()
            } catch (e: IOException) {
                return
            }
            if (!isAllowed(client.inetAddress) || active.get() >= maxConnections) {
                val _ = runCatching { client.close() }
                continue
            }
            active.incrementAndGet()
            scope.launch(Dispatchers.IO) { handshake(client as SSLSocket) }
        }
    }

    private suspend fun handshake(socket: SSLSocket) {
        val connection = try {
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            socket.startHandshake()
            val key = PinnedTls.peerPublicKey(socket)
            val id = identify(key) ?: throw IOException("Appareil inconnu")
            socket.soTimeout = 0
            LanConnection(socket, id, key, scope, heartbeat, timeout)
        } catch (e: IOException) {
            val _ = runCatching { socket.close() }
            active.decrementAndGet()
            return
        }
        onConnection(connection)
        connection.closed.first { it }
        active.decrementAndGet()
    }

    private companion object {
        const val HANDSHAKE_TIMEOUT_MS = 10_000
        const val BIND_TRIES = 20
        const val BIND_PAUSE_MS = 50L
    }
}

/** Adresses du réseau domestique : privées (RFC 1918), lien local, ULA IPv6, boucle locale. */
fun isPrivateLanAddress(address: InetAddress): Boolean =
    address.isSiteLocalAddress ||
        address.isLinkLocalAddress ||
        address.isLoopbackAddress ||
        (address is Inet6Address && (address.address[0].toInt() and 0xFE) == 0xFC)

/** Connexion du téléphone parent vers le téléphone bébé, avec la clé du bébé épinglée dans [tls]. */
object LanSignalingClient {
    fun connect(
        host: String,
        port: Int,
        tls: SSLContext,
        peerId: String,
        scope: CoroutineScope,
        connectTimeout: Duration = 4.seconds,
        heartbeat: Duration = 10.seconds,
        timeout: Duration = 20.seconds,
    ): LanConnection {
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(host, port), connectTimeout.inWholeMilliseconds.toInt())
            if (!isPrivateLanAddress(raw.inetAddress)) throw IOException("Le téléphone bébé doit être sur le réseau local")
            val socket = tls.socketFactory.createSocket(raw, host, port, true) as SSLSocket
            PinnedTls.harden(socket)
            socket.soTimeout = 10_000
            socket.startHandshake()
            socket.soTimeout = 0
            return LanConnection(socket, peerId, PinnedTls.peerPublicKey(socket), scope, heartbeat, timeout)
        } catch (e: IOException) {
            val _ = runCatching { raw.close() }
            throw e
        }
    }
}
