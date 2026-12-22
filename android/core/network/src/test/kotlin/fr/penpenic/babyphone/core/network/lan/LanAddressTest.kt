package fr.penpenic.babyphone.core.network.lan

import android.net.wifi.WifiManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanAddressTest {

    @Test
    fun `adresse privée et port`() {
        assertEquals(LanAddress("192.168.1.20", 41234), LanAddress.parse("192.168.1.20:41234"))
        assertEquals("10.0.0.7:5000", LanAddress.parse("10.0.0.7:5000").toString())
    }

    @Test
    fun `tout le reste est refusé`() {
        // Adresse d'Internet, nom à résoudre, IPv6, port impossible, texte tronqué ou absent.
        listOf("8.8.8.8:443", "nas.example.org:443", "[fe80::1]:443", "192.168.1.20:0", "192.168.1.20:70000", "192.168.1.300:80", "127.0.0.1:80", "192.168.1.20", "", null)
            .forEach { assertNull("$it", LanAddress.parse(it)) }
    }

    @Test
    @Suppress("DEPRECATION")
    fun `verrous Wi-Fi selon la version d'Android`() {
        val highPerf = WifiManager.WIFI_MODE_FULL_HIGH_PERF
        val lowLatency = WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        assertEquals(listOf(highPerf), WifiAwake.lockModes(28))
        assertEquals(listOf(highPerf, lowLatency), WifiAwake.lockModes(29))
        assertEquals(listOf(highPerf, lowLatency), WifiAwake.lockModes(33))
        assertEquals(listOf(lowLatency), WifiAwake.lockModes(34))
    }
}
