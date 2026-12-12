package fr.penpenic.babyphone.feature.baby

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * Luminosité de la chambre et, sur les rares téléphones qui en ont un vrai capteur, température ambiante.
 * Capteurs « à changement » : ils ne réveillent le téléphone que quand la valeur bouge.
 */
internal class RoomSensors(context: Context) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)

    @Volatile
    var lux: Float? = null
        private set

    @Volatile
    var temperature: Float? = null
        private set

    fun start() {
        val manager = manager ?: return
        listOf(Sensor.TYPE_LIGHT, Sensor.TYPE_AMBIENT_TEMPERATURE).forEach { type ->
            manager.getDefaultSensor(type)?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        }
    }

    fun stop() {
        manager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val value = event.values.firstOrNull() ?: return
        when (event.sensor.type) {
            Sensor.TYPE_LIGHT -> lux = value
            Sensor.TYPE_AMBIENT_TEMPERATURE -> temperature = value.takeIf { it in -20f..60f }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
}
