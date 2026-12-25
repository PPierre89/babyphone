package fr.penpenic.babyphone.feature.baby

import android.content.Context
import android.media.AudioManager
import kotlin.math.roundToInt

/**
 * Volume « multimédia » de ce téléphone, de 0 à 1 : celui des berceuses et de la voix d'un parent. C'est le même que
 * règlent les touches du téléphone, pour qu'il n'y ait qu'un seul volume à comprendre, ici comme chez les parents.
 */
internal class PhoneVolume(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)

    fun index(): Int = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    fun get(): Double = index().toDouble() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

    fun set(value: Double) {
        // Certains téléphones refusent (volume fixe, casque au-delà du seuil de sécurité) : le parent voit alors le
        // volume réel, renvoyé avec l'état.
        val _ = runCatching {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, stepFor(value, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0)
        }
    }

    companion object {
        /** Cran le plus proche. Un volume faible mais non nul reste audible : seul 0 coupe le son. */
        fun stepFor(value: Double, max: Int): Int {
            val wanted = value.coerceIn(0.0, 1.0)
            return if (wanted == 0.0) 0 else (wanted * max).roundToInt().coerceIn(1, max)
        }
    }
}
