package fr.penpenic.babyphone.feature.baby

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import fr.penpenic.babyphone.core.detection.SoundDetector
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
 *
 * Tout ce qui est joué est aussi donné au [detector], qui le retire de ce qu'entend le micro : la détection des
 * pleurs continue pendant la berceuse.
 */
internal class LullabyPlayer(
    context: Context,
    private val scope: CoroutineScope,
    private val detector: SoundDetector,
    private val onFinished: () -> Unit,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var job: Job? = null

    /**
     * Change à chaque lecture ou arrêt : une berceuse qui se termine juste après qu'on en a lancé une autre
     * ne doit pas annoncer la fin (la nouvelle serait affichée arrêtée).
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
            var chunks = 0
            var underruns = 0
            var output: Output? = null
            try {
                detector.captureInterrupted() // nouvelle piste, nouveau retard entre le haut-parleur et le micro
                track.play()
                while (currentCoroutineContext().isActive) {
                    val remaining = endAt - System.currentTimeMillis()
                    if (remaining <= 0) {
                        finished = true
                        break
                    }
                    synth.volume = if (remaining < FADE_MS) volume * remaining / FADE_MS else volume
                    synth.render(chunk)
                    if (chunks++ % CHUNKS_PER_CHECK == 0) {
                        val current = Output(audio.getStreamVolume(AudioManager.STREAM_MUSIC), track.routedDevice?.id)
                        if (output != null && current != output) detector.playbackChanged()
                        output = current
                        if (track.underrunCount > underruns) {
                            underruns = track.underrunCount
                            detector.captureInterrupted()
                        }
                    }
                    if (generation != mine) break
                    detector.playback(chunk, SAMPLE_RATE)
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

    /** Volume du téléphone et haut-parleur (ou enceinte) utilisé : s'ils changent, le micro n'entend plus la même berceuse. */
    private data class Output(val volume: Int, val device: Int?)

    companion object {
        private const val SAMPLE_RATE = 22_050
        private const val CHUNKS_PER_CHECK = 10 // une fois par seconde
        private const val FADE_MS = 10_000L
    }
}
