package fr.penpenic.babyphone.feature.baby

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import fr.penpenic.babyphone.core.detection.SoundDetector
import fr.penpenic.babyphone.core.media.SoundSynth
import fr.penpenic.babyphone.core.media.Soundscape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Joue une ambiance sonore sur le haut-parleur du téléphone bébé, avec minuterie. Le son arrive et repart toujours en
 * douceur : 3 s au début et à l'arrêt, 10 s en fin de minuterie. Un silence soudain réveille autant qu'un bruit.
 *
 * Tout ce qui est joué est aussi donné au [detector], qui le retire de ce qu'entend le micro : la détection des
 * pleurs continue pendant la berceuse.
 *
 * @param onVolumeChanged le volume du téléphone a changé pendant la berceuse (touches du téléphone, par exemple).
 */
internal class LullabyPlayer(
    context: Context,
    private val scope: CoroutineScope,
    private val detector: SoundDetector,
    private val onVolumeChanged: () -> Unit,
    private val onFinished: () -> Unit,
) {
    private val phoneVolume = PhoneVolume(context)

    /** Dernière lecture lancée, peut-être déjà en train de s'éteindre. */
    private var last: Playback? = null

    /** Lecture en cours aux yeux de l'utilisateur : une berceuse arrêtée ou remplacée n'annonce pas sa fin. */
    @Volatile
    private var current: Playback? = null

    private class Playback {
        var job: Job? = null
        val fade = LullabyFade()
    }

    /** @param level niveau du son lui-même (0..1), en plus du volume du téléphone. */
    @Synchronized
    fun play(scape: Soundscape, minutes: Int, level: Double) {
        val previous = last
        previous?.fade?.leave(SystemClock.elapsedRealtime(), LullabyFade.SWITCH_MS)
        val playback = Playback()
        last = playback
        current = playback
        playback.job = scope.launch(Dispatchers.IO) {
            try {
                // Jamais deux sons à la fois : le détecteur ne saurait plus lequel retirer du micro.
                previous?.job?.join()
                stream(playback, SoundSynth(scape, SAMPLE_RATE), minutes * 60_000L, level)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Haut-parleur indisponible : la berceuse s'arrête et les écrans le disent. La surveillance continue.
            } finally {
                if (current === playback) {
                    current = null
                    onFinished()
                }
            }
        }
    }

    @Synchronized
    fun stop() {
        current = null
        last?.fade?.leave(SystemClock.elapsedRealtime(), LullabyFade.STOP_MS)
    }

    private suspend fun stream(playback: Playback, synth: SoundSynth, durationMs: Long, level: Double) {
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
        var chunks = 0
        var underruns = 0
        var output: Output? = null
        synth.volume = 0.0
        playback.fade.start(SystemClock.elapsedRealtime(), durationMs)
        try {
            detector.captureInterrupted() // nouvelle piste, nouveau retard entre le haut-parleur et le micro
            track.play()
            while (currentCoroutineContext().isActive) {
                val gain = playback.fade.gain(SystemClock.elapsedRealtime()) ?: break
                synth.volume = level * gain
                synth.render(chunk)
                if (chunks++ % CHUNKS_PER_CHECK == 0) {
                    val now = Output(phoneVolume.index(), track.routedDevice?.id)
                    if (output != null && now != output) {
                        detector.playbackChanged()
                        if (now.volume != output.volume) onVolumeChanged()
                    }
                    output = now
                    if (track.underrunCount > underruns) {
                        underruns = track.underrunCount
                        detector.captureInterrupted()
                    }
                }
                detector.playback(chunk, SAMPLE_RATE)
                track.write(chunk, 0, chunk.size)
            }
        } finally {
            val _ = runCatching { track.stop() }
            track.release()
        }
    }

    /** Volume du téléphone et haut-parleur (ou enceinte) utilisé : s'ils changent, le micro n'entend plus la même berceuse. */
    private data class Output(val volume: Int, val device: Int?)

    companion object {
        private const val SAMPLE_RATE = 22_050
        private const val CHUNKS_PER_CHECK = 10 // une fois par seconde
    }
}
