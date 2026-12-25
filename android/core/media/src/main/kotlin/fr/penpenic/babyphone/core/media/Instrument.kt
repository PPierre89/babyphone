package fr.penpenic.babyphone.core.media

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.pow

/**
 * Instrument échantillonné : quelques vraies notes enregistrées (`resources/berceuses/<nom>-<note MIDI>.wav`), les
 * autres obtenues par transposition de la plus proche, de deux ou trois demi-tons au plus.
 *
 * Notes tirées de la Versilian Community Sample Library, versée au domaine public (CC0) : voir
 * `resources/berceuses/LICENCE.txt`. Ressources Java et non Android : le synthétiseur se teste ainsi sur la JVM.
 */
internal enum class Instrument(private val file: String, private val recorded: IntArray) {
    HARP("harpe", intArrayOf(41, 45, 48, 52, 55, 59, 62, 65, 69, 72, 76, 79, 83, 86)),
    PIANO("piano", intArrayOf(36, 40, 44, 48, 52, 56, 60, 64, 68, 72, 76, 80, 84)),
    VIBRAPHONE("vibraphone", intArrayOf(57, 60, 64, 67, 71, 74, 77, 81, 84)),
    ;

    /** Note enregistrée la plus proche de [midi]. */
    fun nearest(midi: Int): Int = recorded.minBy { abs(it - midi) }

    fun load(recordedMidi: Int): Sample {
        val path = "/berceuses/$file-$recordedMidi.wav"
        val stream = Instrument::class.java.getResourceAsStream(path) ?: throw IOException("Note absente : $path")
        return Sample.parse(stream.use { it.readBytes() }, recordedMidi)
    }

    /** Une note enregistrée, PCM 16 bits mono. */
    class Sample(val pcm: ShortArray, val rate: Int, private val midi: Int) {
        /** Avance dans [pcm] par échantillon produit à [outputRate], pour entendre la note [wanted]. */
        fun step(wanted: Int, outputRate: Int): Double = 2.0.pow((wanted - midi) / 12.0) * rate / outputRate

        companion object {
            /** Lit un WAV PCM 16 bits mono, le seul format de nos notes. */
            fun parse(bytes: ByteArray, midi: Int): Sample {
                val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                var rate = 0
                var at = 12 // après « RIFF », la taille et « WAVE »
                while (at + 8 <= bytes.size) {
                    val id = String(bytes, at, 4, Charsets.US_ASCII)
                    val size = buffer.getInt(at + 4)
                    val body = at + 8
                    when (id) {
                        "fmt " -> rate = buffer.getInt(body + 4)
                        "data" -> {
                            val pcm = ShortArray(size / 2)
                            buffer.position(body)
                            buffer.asShortBuffer().get(pcm)
                            return Sample(pcm, rate, midi)
                        }
                    }
                    at = body + size + size % 2
                }
                throw IOException("WAV illisible")
            }
        }
    }
}
