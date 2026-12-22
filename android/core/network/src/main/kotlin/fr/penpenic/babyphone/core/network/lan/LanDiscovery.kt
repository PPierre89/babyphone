package fr.penpenic.babyphone.core.network.lan

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.util.concurrent.Executor

/** Téléphone bébé trouvé sur le Wi-Fi. [id] : identifiant d'appareil annoncé (vérifié ensuite par TLS). */
data class BabyEndpoint(val name: String, val host: String, val port: Int, val id: String? = null)

/**
 * Annonce et découverte des téléphones bébé sur le Wi-Fi (mDNS / DNS-SD, service `_babyphone._tcp`).
 * Certains routeurs filtrent le multicast : il reste alors la dernière adresse connue, puis le NAS.
 */
class LanDiscovery(context: Context) {

    private val nsd = context.getSystemService(NsdManager::class.java)

    /** Annonce le téléphone bébé. Appeler [Registration.unregister] à l'arrêt. */
    fun announce(name: String, port: Int, deviceId: String): Registration {
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute(ATTR_ID, deviceId)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        return Registration { val _ = runCatching { nsd.unregisterService(listener) } }
    }

    /** Liste à jour des téléphones bébé visibles, tant que le flux est collecté. */
    fun discover(): Flow<List<BabyEndpoint>> = callbackFlow {
        val found = linkedMapOf<String, BabyEndpoint>()
        val pending = mutableListOf<() -> Unit>()
        var stopped = false

        fun publish() {
            trySend(found.values.toList())
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = publish()
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                close()
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onServiceFound(info: NsdServiceInfo) {
                val cancel = resolve(info) { endpoint ->
                    synchronized(found) { found[endpoint.name] = endpoint }
                    publish()
                }
                synchronized(pending) { if (stopped) cancel() else pending += cancel }
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                synchronized(found) { found.remove(info.serviceName) }
                publish()
            }
        }
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose {
            val _ = runCatching { nsd.stopServiceDiscovery(listener) }
            synchronized(pending) {
                stopped = true
                pending.forEach { it() }
            }
        }
    }

    /** @return de quoi abandonner la résolution si la recherche s'arrête avant la réponse. */
    private fun resolve(info: NsdServiceInfo, onResolved: (BabyEndpoint) -> Unit): () -> Unit {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit
                override fun onServiceUpdated(resolved: NsdServiceInfo) {
                    val host = resolved.hostAddresses.firstOrNull { isPrivateLanAddress(it) } ?: return
                    onResolved(BabyEndpoint(resolved.serviceName, host.hostAddress.orEmpty(), resolved.port, resolved.deviceId()))
                    val _ = runCatching { nsd.unregisterServiceInfoCallback(this) }
                }
                override fun onServiceLost() = Unit
                override fun onServiceInfoCallbackUnregistered() = Unit
            }
            nsd.registerServiceInfoCallback(info, DIRECT, callback)
            // Déjà désinscrit après une réponse : Android lève une exception, sans conséquence.
            return { val _ = runCatching { nsd.unregisterServiceInfoCallback(callback) } }
        }
        resolveLegacy(info, onResolved)
        return {}
    }

    @Suppress("DEPRECATION") // remplacé par registerServiceInfoCallback à partir d'Android 14
    private fun resolveLegacy(info: NsdServiceInfo, onResolved: (BabyEndpoint) -> Unit) {
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceResolved(resolved: NsdServiceInfo) {
                val host = resolved.host ?: return
                if (!isPrivateLanAddress(host)) return
                onResolved(BabyEndpoint(resolved.serviceName, host.hostAddress.orEmpty(), resolved.port, resolved.deviceId()))
            }
        })
    }

    fun interface Registration {
        fun unregister()
    }

    private fun NsdServiceInfo.deviceId(): String? = attributes[ATTR_ID]?.toString(Charsets.UTF_8)

    companion object {
        const val SERVICE_TYPE = "_babyphone._tcp."
        private const val ATTR_ID = "id"

        /**
         * Réponses d'Android traitées sur son propre fil (elles ne font que publier une adresse). Surtout pas un
         * exécuteur fermé à la fin de la recherche : Android a encore des réponses à y livrer (confirmation de la
         * désinscription, service résolu trop tard), le refus de l'exécuteur remonte dans le fil du système
         * et l'application s'arrête.
         */
        private val DIRECT = Executor { it.run() }
    }
}
