package fr.penpenic.babyphone.core.network.remote

import fr.penpenic.babyphone.core.crypto.DeviceKeyStore
import fr.penpenic.babyphone.core.crypto.Secrets
import fr.penpenic.babyphone.core.network.SignalingMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/** Serveur STUN/TURN fourni par le NAS (identifiants temporaires). */
data class IceServerConfig(val urls: List<String>, val username: String? = null, val credential: String? = null)

sealed interface RemoteState {
    data object Connecting : RemoteState
    data class Online(val iceServers: List<IceServerConfig>) : RemoteState
    data class Offline(val reason: String) : RemoteState

    /** Le NAS refuse cet appareil (non enrôlé, retiré de la famille, code d'enrôlement faux). */
    data class Refused(val code: String) : RemoteState
}

/**
 * Connexion au serveur de signalisation du NAS, pour l'accès depuis l'extérieur (4G, autre Wi-Fi).
 *
 * - `wss://` uniquement, certificats de l'autorité du système (Let's Encrypt), aucune CA utilisateur.
 * - Authentification : le serveur envoie un défi, l'appareil le signe avec sa clé Keystore.
 *   Au premier contact, le téléphone bébé enrôle la famille avec le code du NAS.
 * - Reconnexion automatique avec délai croissant.
 *
 * Le contenu des messages relayés est scellé de bout en bout par [RemoteLinkHub] : le NAS ne voit que
 * les types de messages et les identifiants d'appareils.
 */
class RemoteSignaling(
    serverUrl: String,
    private val familyId: String,
    private val deviceId: String,
    private val identity: DeviceKeyStore,
    private val scope: CoroutineScope,
    private val enrollmentToken: () -> String? = { null },
    private val onEnrolled: () -> Unit = {},
    /** Version de l'application, affichée dans l'administration du NAS (aucune autre donnée). */
    private val appVersion: String? = null,
    private val client: OkHttpClient = defaultClient(),
) {
    init {
        require(serverUrl.startsWith("wss://")) { "Seules les connexions wss:// sont autorisées" }
    }

    private val url = serverUrl.trimEnd('/').replaceFirst("wss://", "https://") + "/ws?family=$familyId&device=$deviceId"
    private val _state = MutableStateFlow<RemoteState>(RemoteState.Offline("pas encore connecté"))
    private val _onlinePeers = MutableStateFlow<Set<String>>(emptySet())
    private var loop: Job? = null

    @Volatile
    private var socket: WebSocket? = null

    val state: StateFlow<RemoteState> = _state.asStateFlow()

    /** Appareils de la famille connectés au NAS en ce moment. */
    val onlinePeers: StateFlow<Set<String>> = _onlinePeers.asStateFlow()

    /** Reçoit, dans l'ordre, les messages relayés (encore scellés). Appelé sur un seul fil. */
    @Volatile
    var onMessage: (SignalingMessage) -> Unit = {}

    /** Appelé à chaque connexion réussie (le téléphone bébé y synchronise la liste des parents). */
    @Volatile
    var onOnline: () -> Unit = {}

    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            var attempt = 0
            while (currentCoroutineContext().isActive) {
                val wasOnline = runOnce()
                if (wasOnline) attempt = 0
                val refused = _state.value is RemoteState.Refused
                delay(if (refused) REFUSED_RETRY_MS else BACKOFF_MS[minOf(attempt++, BACKOFF_MS.lastIndex)])
            }
        }
    }

    fun stop() {
        loop?.cancel()
        socket?.close(NORMAL_CLOSURE, null)
        socket = null
        _onlinePeers.value = emptySet()
        _state.value = RemoteState.Offline("arrêté")
    }

    fun send(message: SignalingMessage): Boolean {
        if (_state.value !is RemoteState.Online) return false
        return socket?.send(message.encode()) ?: false
    }

    /** Une connexion, jusqu'à sa fermeture. @return `true` si l'appareil a été accepté. */
    private suspend fun runOnce(): Boolean {
        val events = Channel<Pair<String?, String?>>(Channel.UNLIMITED) // (texte reçu, raison de fermeture)
        _state.update { if (it is RemoteState.Refused) it else RemoteState.Connecting }
        val ws = client.newWebSocket(
            Request.Builder().url(url).build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    events.trySend(text to null)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(NORMAL_CLOSURE, null)
                    events.trySend(null to "fermé par le serveur ($code)")
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    events.trySend(null to (t.message ?: "serveur injoignable"))
                }
            },
        )
        socket = ws
        var accepted = false
        try {
            for ((text, closedReason) in events) {
                if (closedReason != null) {
                    if (_state.value !is RemoteState.Refused) _state.value = RemoteState.Offline(closedReason)
                    break
                }
                val message = runCatching { SignalingMessage.decode(requireNotNull(text)) }.getOrNull() ?: continue
                if (handle(ws, message)) accepted = true
            }
        } finally {
            ws.cancel()
            socket = null
            _onlinePeers.value = emptySet()
        }
        return accepted
    }

    /** @return `true` quand le serveur vient d'accepter l'appareil. */
    private fun handle(ws: WebSocket, message: SignalingMessage): Boolean {
        val payload = message.payload as? JsonObject
        when (message.type) {
            SignalingMessage.CHALLENGE -> {
                val nonce = payload?.get("nonce")?.jsonPrimitive?.contentOrNull ?: return false
                val signature = Secrets.b64(identity.sign(Secrets.authMessage(familyId, deviceId, nonce)))
                val token = enrollmentToken()
                val reply = if (token != null) {
                    SignalingMessage(
                        type = SignalingMessage.ENROLL,
                        payload = buildJsonObject {
                            put("token", JsonPrimitive(token))
                            put("publicKey", JsonPrimitive(Secrets.b64(identity.publicKey())))
                            put("signature", JsonPrimitive(signature))
                            appVersion?.let { put("app", JsonPrimitive(it)) }
                        },
                    )
                } else {
                    SignalingMessage(
                        type = SignalingMessage.AUTH,
                        payload = buildJsonObject {
                            put("signature", JsonPrimitive(signature))
                            appVersion?.let { put("app", JsonPrimitive(it)) }
                        },
                    )
                }
                ws.send(reply.encode())
            }
            SignalingMessage.WELCOME -> {
                if (enrollmentToken() != null) onEnrolled()
                _onlinePeers.value = payload?.get("peers")?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet().orEmpty()
                _state.value = RemoteState.Online(parseIceServers(payload?.get("iceServers") as? JsonArray))
                onOnline()
                return true
            }
            SignalingMessage.PEER_JOINED -> message.from?.let { id -> _onlinePeers.update { it + id } }
            SignalingMessage.PEER_LEFT -> message.from?.let { id -> _onlinePeers.update { it - id } }
            SignalingMessage.ERROR -> {
                val code = payload?.get("code")?.jsonPrimitive?.contentOrNull.orEmpty()
                if (code in REFUSAL_CODES) {
                    _state.value = RemoteState.Refused(code)
                    ws.close(NORMAL_CLOSURE, null)
                }
            }
            else -> if (_state.value is RemoteState.Online) onMessage(message)
        }
        return false
    }

    companion object {
        private const val NORMAL_CLOSURE = 1000
        private const val REFUSED_RETRY_MS = 60_000L
        private val BACKOFF_MS = longArrayOf(1_000, 2_000, 5_000, 10_000, 30_000)
        private val REFUSAL_CODES = setOf("unauthorized", "unknown_device", "enrollment_refused", "family_exists", "blocked")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .pingInterval(15, TimeUnit.SECONDS)
            .connectTimeout(10, TimeUnit.SECONDS)
            .build()

        internal fun parseIceServers(array: JsonArray?): List<IceServerConfig> = array.orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val urls = (obj["urls"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
                ?.filter { it.startsWith("stun:") || it.startsWith("turn:") || it.startsWith("turns:") }
                .orEmpty()
            if (urls.isEmpty()) return@mapNotNull null
            IceServerConfig(
                urls = urls,
                username = obj["username"]?.jsonPrimitive?.contentOrNull,
                credential = obj["credential"]?.jsonPrimitive?.contentOrNull,
            )
        }
    }
}
