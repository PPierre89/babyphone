package fr.penpenic.babyphone.core.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalConfigTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `une configuration v1 passe aux alertes pour tout bruit`() {
        val old = json.decodeFromString(LocalConfig.serializer(), """{"deviceId":"abc","deviceName":"Pixel","alertFilter":"CRY_ONLY"}""")
        assertEquals(1, old.configVersion)
        val migrated = old.migrated()
        assertEquals(AlertFilter.ANY_NOISE, migrated.alertFilter)
        assertEquals(LocalConfig.CURRENT_VERSION, migrated.configVersion)
    }

    @Test
    fun `un choix fait en v2 est respecté`() {
        val cfg = LocalConfig(configVersion = 2, deviceId = "abc", deviceName = "Pixel", alertFilter = AlertFilter.CRY_ONLY)
        assertEquals(AlertFilter.CRY_ONLY, cfg.migrated().alertFilter)
    }

    @Test
    fun `une configuration sans port Wi-Fi reste lisible`() {
        val old = json.decodeFromString(LocalConfig.serializer(), """{"configVersion":2,"deviceId":"abc","deviceName":"Pixel"}""")
        assertNull(old.lanServerPort)
        val kept = json.decodeFromString(LocalConfig.serializer(), json.encodeToString(LocalConfig.serializer(), old.copy(lanServerPort = 41_234)))
        assertEquals(41_234, kept.lanServerPort)
    }

    @Test
    fun `sensibilités ordonnées`() {
        assert(Sensitivity.HIGH.marginDb < Sensitivity.MEDIUM.marginDb && Sensitivity.MEDIUM.marginDb < Sensitivity.LOW.marginDb)
    }
}
