package fr.penpenic.babyphone.core.media

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Ambiances sonores pour endormir le bébé, synthétisées sur le téléphone : aucun fichier audio,
 * aucun téléchargement, aucun droit d'auteur (bruits et mélodies traditionnelles du domaine public).
 */
enum class Soundscape(val label: String, val melody: List<Pair<Int, Double>>? = null) {
    WHITE_NOISE("Bruit blanc"),
    PINK_NOISE("Bruit rose"),
    BROWN_NOISE("Bruit brun"),
    OCEAN("Vagues"),
    HEARTBEAT("Battements de cœur"),
    CLAIR_DE_LUNE("Au clair de la lune", Melodies.CLAIR_DE_LUNE),
    FRERE_JACQUES("Frère Jacques", Melodies.FRERE_JACQUES),
    AH_VOUS_DIRAI_JE("Ah ! vous dirai-je, maman", Melodies.AH_VOUS_DIRAI_JE),
    BRAHMS("Berceuse de Brahms", Melodies.BRAHMS),
    ;

    companion object {
        fun fromName(name: String?): Soundscape? = entries.firstOrNull { it.name == name }
    }
}

/**
 * Générateur PCM 16 bits mono. Appeler [render] en boucle ; le son est continu et se répète sans couture.
 * @param volume 0..1, appliqué en plus d'un niveau de base volontairement doux.
 */
class SoundSynth(private val scape: Soundscape, private val sampleRate: Int = 22_050, seed: Int = 1) {
    @Volatile
    var volume: Double = 0.6

    private val random = Random(seed)
    private var t = 0L

    // Bruit rose (filtre de Paul Kellet) et bruit brun (intégrateur à fuite)
    private var b0 = 0.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var b3 = 0.0
    private var b4 = 0.0
    private var b5 = 0.0
    private var b6 = 0.0
    private var brown = 0.0

    // Mélodie
    private val notes = scape.melody
    private val beatSamples = (sampleRate * 60.0 / TEMPO_BPM).toInt()
    private var noteIndex = 0
    private var noteStart = 0L
    private var noteLength = 0L

    fun render(out: ShortArray) {
        for (i in out.indices) {
            val v = sample() * BASE_LEVEL * volume.coerceIn(0.0, 1.0)
            out[i] = (v.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
            t++
        }
    }

    private fun sample(): Double = when (scape) {
        Soundscape.WHITE_NOISE -> white() * 0.5
        Soundscape.PINK_NOISE -> pink()
        Soundscape.BROWN_NOISE -> brown()
        Soundscape.OCEAN -> brown() * (0.35 + 0.65 * swell())
        Soundscape.HEARTBEAT -> heartbeat()
        else -> melody()
    }

    private fun white() = random.nextDouble() * 2 - 1

    private fun pink(): Double {
        val w = white()
        b0 = 0.99886 * b0 + w * 0.0555179
        b1 = 0.99332 * b1 + w * 0.0750759
        b2 = 0.96900 * b2 + w * 0.1538520
        b3 = 0.86650 * b3 + w * 0.3104856
        b4 = 0.55000 * b4 + w * 0.5329522
        b5 = -0.7616 * b5 - w * 0.0168980
        val p = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362
        b6 = w * 0.115926
        return p * 0.11
    }

    private fun brown(): Double {
        brown = (brown + 0.02 * white()) / 1.02
        return brown * 3.5
    }

    /** Houle lente : une vague toutes les 8 secondes environ. */
    private fun swell(): Double {
        val phase = (t.toDouble() / sampleRate) / 8.0 * 2 * PI
        return ((sin(phase) + 1) / 2).pow(2.0)
    }

    /** « Toum-toum » à 70 battements par minute, comme entendu in utero. */
    private fun heartbeat(): Double {
        val period = sampleRate * 60.0 / 70
        val pos = t % period.toLong()
        fun thump(start: Double, amp: Double): Double {
            val dt = (pos - start) / sampleRate
            return if (dt < 0 || dt > 0.15) 0.0 else amp * sin(2 * PI * 55 * dt) * exp(-dt * 30)
        }
        return thump(0.0, 0.9) + thump(period * 0.28, 0.6)
    }

    private fun melody(): Double {
        val score = notes ?: return 0.0
        if (t - noteStart >= noteLength) {
            noteStart = t
            noteIndex = (noteIndex + 1) % (score.size + 1) // +1 : un silence avant de reprendre
            noteLength = if (noteIndex == score.size) beatSamples * 2L else (score[noteIndex].second * beatSamples).toLong()
        }
        if (noteIndex == score.size) return 0.0
        val midi = score[noteIndex].first
        val freq = 440.0 * 2.0.pow((midi - 69) / 12.0)
        val dt = (t - noteStart).toDouble() / sampleRate
        val attack = minOf(1.0, dt / 0.03)
        val release = minOf(1.0, (noteLength - (t - noteStart)).toDouble() / sampleRate / 0.05)
        val envelope = attack * release * exp(-dt * 1.2)
        val phase = 2 * PI * freq * dt
        // Son doux, proche d'une boîte à musique : fondamentale et deux harmoniques faibles.
        return envelope * (sin(phase) + 0.25 * sin(2 * phase) + 0.08 * sin(3 * phase)) * 0.6
    }

    private companion object {
        const val BASE_LEVEL = 0.5
        const val TEMPO_BPM = 72.0
    }
}

/** Mélodies traditionnelles (domaine public) : (note MIDI, durée en temps). */
internal object Melodies {
    private const val C4 = 60
    private const val D4 = 62
    private const val E4 = 64
    private const val F4 = 65
    private const val G4 = 67
    private const val A4 = 69
    private const val B4 = 71
    private const val C5 = 72
    private const val G3 = 55
    private const val A3 = 57
    private const val B3 = 59

    private fun phrase(vararg notes: Pair<Int, Double>) = notes.toList()

    private val clairA = phrase(C4 to 1.0, C4 to 1.0, C4 to 1.0, D4 to 1.0, E4 to 2.0, D4 to 2.0, C4 to 1.0, E4 to 1.0, D4 to 1.0, D4 to 1.0, C4 to 4.0)
    private val clairB = phrase(D4 to 1.0, D4 to 1.0, D4 to 1.0, D4 to 1.0, A3 to 2.0, A3 to 2.0, D4 to 1.0, C4 to 1.0, B3 to 1.0, A3 to 1.0, G3 to 4.0)
    val CLAIR_DE_LUNE = clairA + clairA + clairB + clairA

    private val jacques1 = phrase(C4 to 1.0, D4 to 1.0, E4 to 1.0, C4 to 1.0)
    private val jacques2 = phrase(E4 to 1.0, F4 to 1.0, G4 to 2.0)
    private val jacques3 = phrase(G4 to 0.5, A4 to 0.5, G4 to 0.5, F4 to 0.5, E4 to 1.0, C4 to 1.0)
    private val jacques4 = phrase(C4 to 1.0, G3 to 1.0, C4 to 2.0)
    val FRERE_JACQUES = jacques1 + jacques1 + jacques2 + jacques2 + jacques3 + jacques3 + jacques4 + jacques4

    private val twinkleA = phrase(C4 to 1.0, C4 to 1.0, G4 to 1.0, G4 to 1.0, A4 to 1.0, A4 to 1.0, G4 to 2.0, F4 to 1.0, F4 to 1.0, E4 to 1.0, E4 to 1.0, D4 to 1.0, D4 to 1.0, C4 to 2.0)
    private val twinkleB = phrase(G4 to 1.0, G4 to 1.0, F4 to 1.0, F4 to 1.0, E4 to 1.0, E4 to 1.0, D4 to 2.0)
    val AH_VOUS_DIRAI_JE = twinkleA + twinkleB + twinkleB + twinkleA

    val BRAHMS = phrase(
        E4 to 0.5, E4 to 0.5, G4 to 2.0, E4 to 0.5, E4 to 0.5, G4 to 2.0,
        E4 to 0.5, G4 to 0.5, C5 to 1.0, B4 to 1.5, A4 to 0.5, A4 to 1.0, G4 to 1.0,
        D4 to 0.5, E4 to 0.5, F4 to 1.0, D4 to 1.0, D4 to 0.5, E4 to 0.5, F4 to 2.0,
        D4 to 0.5, F4 to 0.5, B4 to 0.5, A4 to 0.5, G4 to 1.0, B4 to 1.0, C5 to 2.0,
        C4 to 0.5, C4 to 0.5, C5 to 2.0, A4 to 0.5, F4 to 0.5, G4 to 2.0,
        E4 to 0.5, C4 to 0.5, F4 to 1.0, G4 to 1.0, A4 to 1.0, G4 to 2.0,
        C4 to 0.5, C4 to 0.5, C5 to 2.0, A4 to 0.5, F4 to 0.5, G4 to 2.0,
        E4 to 0.5, C4 to 0.5, F4 to 1.0, E4 to 1.0, D4 to 1.0, C4 to 3.0,
    )
}
