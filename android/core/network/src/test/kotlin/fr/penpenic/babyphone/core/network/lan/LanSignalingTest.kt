package fr.penpenic.babyphone.core.network.lan

import fr.penpenic.babyphone.core.network.SignalingMessage
import fr.penpenic.babyphone.core.network.tls.PeerTrust
import fr.penpenic.babyphone.core.network.tls.PinnedTls
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import kotlin.time.Duration.Companion.milliseconds

class LanSignalingTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val identities: KeyStore = KeyStore.getInstance("PKCS12").apply {
        LanSignalingTest::class.java.getResourceAsStream("/identities.p12").use { load(it, PASSWORD) }
    }

    private fun key(alias: String) = identities.getKey(alias, PASSWORD) as PrivateKey
    private fun cert(alias: String) = identities.getCertificate(alias) as X509Certificate
    private fun publicKey(alias: String): ByteArray = cert(alias).publicKey.encoded

    private fun tls(alias: String, trust: PeerTrust): SSLContext = PinnedTls.context({ key(alias) }, { cert(alias) }, trust)

    /** Serveur du téléphone bébé : n'accepte que la clé du parent appairé. */
    private fun startBaby(onConnection: (LanConnection) -> Unit, timeoutMs: Long = 30_000): Int = babyServer(onConnection, timeoutMs).start()

    private fun babyServer(onConnection: (LanConnection) -> Unit, timeoutMs: Long = 30_000): LanSignalingServer {
        val parentKey = publicKey("parent")
        return LanSignalingServer(
            scope = scope,
            tls = tls("bebe") { it.contentEquals(parentKey) },
            identify = { if (it.contentEquals(parentKey)) "parent_pierre_01" else null },
            onConnection = onConnection,
            isAllowed = { it.isLoopbackAddress },
            heartbeat = 50.milliseconds,
            timeout = timeoutMs.milliseconds,
        )
    }

    private fun connect(alias: String, port: Int, pinned: String = "bebe"): LanConnection {
        val expected = publicKey(pinned)
        return LanSignalingClient.connect(
            InetAddress.getLoopbackAddress().hostAddress!!, port, tls(alias) { it.contentEquals(expected) }, "bebe_chambre_01", scope,
            heartbeat = 50.milliseconds,
        )
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `échange chiffré et authentifié dans les deux sens`() = runBlocking {
        val received = CompletableDeferred<SignalingMessage>()
        val babySide = CompletableDeferred<LanConnection>()
        val port = startBaby({ connection ->
            babySide.complete(connection)
            scope.launch { received.complete(connection.incoming.first()) }
        })
        val parent = connect("parent", port)
        val offer = SignalingMessage(type = SignalingMessage.OFFER, from = "usurpateur", payload = buildJsonObject { put("sdp", JsonPrimitive("v=0")) })
        assertTrue(parent.send(offer))

        val message = withTimeout(5_000) { received.await() }
        assertEquals(SignalingMessage.OFFER, message.type)
        // L'émetteur est celui que TLS a authentifié, pas ce qu'annonce le message.
        assertEquals("parent_pierre_01", message.from)

        val baby = withTimeout(5_000) { babySide.await() }
        assertTrue(baby.peerPublicKey.contentEquals(publicKey("parent")))
        baby.send(SignalingMessage(type = SignalingMessage.STATUS))
        assertEquals(SignalingMessage.STATUS, withTimeout(5_000) { parent.incoming.first() }.type)
        parent.close()
    }

    @Test
    fun `un téléphone non appairé est refusé par le bébé`() {
        val port = startBaby({ fail("connexion acceptée") })
        try {
            val intruder = connect("intrus", port)
            // Selon la version de TLS, le refus arrive pendant la poignée de main ou à la première lecture.
            runBlocking { withTimeout(5_000) { intruder.closed.first { it } } }
        } catch (e: IOException) {
            // refusé pendant la poignée de main : attendu
        }
    }

    @Test(expected = IOException::class)
    fun `le parent refuse un faux téléphone bébé`() {
        val port = startBaby({})
        connect("parent", port, pinned = "intrus")
    }

    @Test
    fun `la liaison se ferme quand l'autre côté se tait`() = runBlocking {
        val babySide = CompletableDeferred<LanConnection>()
        val port = startBaby({ babySide.complete(it) }, timeoutMs = 200)
        val parent = connect("parent", port)
        val baby = withTimeout(5_000) { babySide.await() }
        parent.close()
        withTimeout(5_000) { baby.closed.first { it } }
        Unit
    }

    @Test
    fun `le même port est repris d'une surveillance à l'autre`() = runBlocking {
        val babySide = CompletableDeferred<LanConnection>()
        val first = babyServer({ babySide.complete(it) })
        val port = first.start()
        val parent = connect("parent", port)
        withTimeout(5_000) { babySide.await() }
        first.stop()
        // Relancé sans attendre, un parent encore connecté : le système n'a pas toujours rendu le port. Répété, car
        // c'est une course entre deux fils.
        repeat(20) {
            val next = babyServer({ })
            assertEquals(port, next.start(port))
            next.stop()
        }
        parent.close()
    }

    @Test
    fun `un port déjà pris est signalé, un autre peut servir`() {
        val port = startBaby({ })
        val other = babyServer({ })
        try {
            other.start(port)
            fail("Deux serveurs sur le même port")
        } catch (e: IOException) {
            // attendu
        }
        assertTrue(other.start() != port)
        other.stop()
    }

    @Test
    fun `adresses du réseau local`() {
        assertTrue(isPrivateLanAddress(InetAddress.getByName("192.168.1.20")))
        assertTrue(isPrivateLanAddress(InetAddress.getByName("10.0.0.3")))
        assertTrue(isPrivateLanAddress(InetAddress.getByName("fd12:3456::1")))
        assertTrue(!isPrivateLanAddress(InetAddress.getByName("8.8.8.8")))
    }

    private companion object {
        val PASSWORD = "test1234".toCharArray()
    }
}
