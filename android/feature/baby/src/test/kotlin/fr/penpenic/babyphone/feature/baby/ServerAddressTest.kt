package fr.penpenic.babyphone.feature.baby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerAddressTest {

    @Test
    fun `adresse du NAS saisie de plusieurs facons`() {
        assertEquals("wss://monbebe.duckdns.org", normalizeServerAddress("monbebe.duckdns.org"))
        assertEquals("wss://monbebe.duckdns.org", normalizeServerAddress(" https://MonBebe.duckdns.org/ "))
        assertEquals("wss://monbebe.duckdns.org", normalizeServerAddress("wss://monbebe.duckdns.org"))
        assertEquals("wss://nas.exemple.fr:8443", normalizeServerAddress("nas.exemple.fr:8443"))
    }

    @Test
    fun `adresses refusees`() {
        assertNull(normalizeServerAddress(""))
        assertNull(normalizeServerAddress("http://monbebe.duckdns.org"))
        assertNull(normalizeServerAddress("ws://monbebe.duckdns.org"))
        assertNull(normalizeServerAddress("monbebe"))
        assertNull(normalizeServerAddress("mon bebe.fr"))
    }
}
