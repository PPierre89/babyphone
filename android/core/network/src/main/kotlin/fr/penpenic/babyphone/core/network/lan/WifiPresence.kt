package fr.penpenic.babyphone.core.network.lan

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Le téléphone est-il sur un Wi-Fi (ou un câble réseau) ? Même si la 4G sert à Internet, même sans accès à Internet. */
class WifiPresence(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    /** Le Wi-Fi actuel, `null` sans Wi-Fi. Une nouvelle valeur arrive à chaque changement de réseau. */
    fun current(): Flow<Network?> = callbackFlow {
        val present = linkedSetOf<Network>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = publish { present += network }
            override fun onLost(network: Network) = publish { present -= network }

            private fun publish(change: () -> Unit) {
                val last = synchronized(present) {
                    change()
                    present.lastOrNull()
                }
                val _ = trySend(last)
            }
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        connectivity.registerNetworkCallback(request, callback)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    @Suppress("DEPRECATION") // allNetworks : seule API qui liste le Wi-Fi quand la 4G est le réseau par défaut
    fun isPresent(): Boolean = connectivity.allNetworks.any { network ->
        val capabilities = connectivity.getNetworkCapabilities(network)
        capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true || capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
    }
}
