package fr.penpenic.babyphone.feature.baby

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import fr.penpenic.babyphone.core.media.SoundSynth
import fr.penpenic.babyphone.core.media.Soundscape
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Joue une ambiance sonore sur le haut-parleur du téléphone bébé, avec minuterie et fondu de 10 s.
 * Le son est synthétisé en continu : aucun fichier, rien à télécharger.
 */
internal class LullabyPlayer(private val scope: CoroutineScope, private val onFinished: () -> Unit) {
    private var job: Job? = null

    /**
     * Change à chaque lecture ou arrêt : une berceuse qui se termine juste après qu'on en a lancé une autre
     * ne doit pas annoncer la fin (la nouvelle serait affichée arrêtée et la détection reprendrait pendant le son).
     */
    @Volatile
    private var generation = 0

    fun play(scape: Soundscape, minutes: Int, volume: Double) {
        stop()
        val mine = generation
        val synth = SoundSynth(scape, SAMPLE_RATE).apply { this.volume = volume }
        val endAt = System.currentTimeMillis() + minutes * 60_000L
        job = scope.launch(Dispatchers.IO) {
            val bufferSize = maxOf(
                AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT),
                SAMPLE_RATE / 5 * 2,
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            val chunk = ShortArray(SAMPLE_RATE / 10)
            var finished = false
            try {
                track.play()
                while (currentCoroutineContext().isActive) {
                    val remaining = endAt - System.currentTimeMillis()
                    if (remaining <= 0) {
                        finished = true
                        break
                    }
                    synth.volume = if (remaining < FADE_MS) volume * remaining / FADE_MS else volume
                    synth.render(chunk)
                    track.write(chunk, 0, chunk.size)
                }
            } finally {
                val _ = runCatching { track.stop() }
                track.release()
                if (finished && generation == mine) onFinished()
            }
        }
    }

    fun stop() {
        generation++
        job?.cancel()
        job = null
    }

    companion object {
        private const val SAMPLE_RATE = 22_050
        private const val FADE_MS = 10_000L
    }
}
