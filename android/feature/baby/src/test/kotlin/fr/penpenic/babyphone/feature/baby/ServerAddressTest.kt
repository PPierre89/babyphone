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

    @Test
    fun `QR code d'enrolement du NAS`() {
        assertEquals(
            "wss://monbebe.duckdns.org" to "7KQ4M-2XDPA-9FTHZ-W6CNB-R5EJ1",
            parseEnrollmentUri("babyphone://enroll?code=7KQ4M-2XDPA-9FTHZ-W6CNB-R5EJ1&srv=monbebe.duckdns.org&v=1"),
        )
        assertNull(parseEnrollmentUri("babyphone://pair?v=2&srv=monbebe.duckdns.org&code=7KQ4M-2XDPA-9FTHZ-W6CNB-R5EJ1"))
        assertNull(parseEnrollmentUri("babyphone://enroll?v=2&srv=monbebe.duckdns.org&code=7KQ4M-2XDPA-9FTHZ-W6CNB-R5EJ1"))
        assertNull(parseEnrollmentUri("babyphone://enroll?v=1&srv=http%3A%2F%2Fpirate&code=7KQ4M-2XDPA-9FTHZ-W6CNB-R5EJ1"))
        assertNull(parseEnrollmentUri("babyphone://enroll?v=1&srv=monbebe.duckdns.org&code=court"))
        assertNull(parseEnrollmentUri("https://exemple.fr"))
    }
}
