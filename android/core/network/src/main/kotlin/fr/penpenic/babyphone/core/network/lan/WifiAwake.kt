package fr.penpenic.babyphone.core.network.lan

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build

/**
 * Garde le Wi-Fi réactif tant que la surveillance dure, écran éteint compris.
 *
 * Android 10 a remplacé le mode « haute performance » par « faible latence », qui n'agit qu'écran allumé et
 * application visible : exactement ce qu'un babyphone n'est pas. Les deux verrous sont donc pris d'Android 10 à 13.
 * Depuis Android 14, « haute performance » n'a plus d'effet et rien ne le remplace.
 */
class WifiAwake(context: Context, tag: String) {
    private val locks = lockModes(Build.VERSION.SDK_INT).map { mode ->
        context.getSystemService(WifiManager::class.java).createWifiLock(mode, "$tag:$mode").apply { setReferenceCounted(false) }
    }

    fun acquire() = locks.forEach { it.acquire() }

    fun release() = locks.forEach { if (it.isHeld) it.release() }

    companion object {
        @Suppress("DEPRECATION", "InlinedApi") // WIFI_MODE_FULL_HIGH_PERF : seul mode utile écran éteint avant Android 14
        internal fun lockModes(sdk: Int): List<Int> = when {
            sdk < Build.VERSION_CODES.Q -> listOf(WifiManager.WIFI_MODE_FULL_HIGH_PERF)
            sdk < Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> listOf(WifiManager.WIFI_MODE_FULL_HIGH_PERF, WifiManager.WIFI_MODE_FULL_LOW_LATENCY)
            else -> listOf(WifiManager.WIFI_MODE_FULL_LOW_LATENCY)
        }
    }
}
