package fr.penpenic.babyphone.core.media

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Ambiances sonores pour endormir le bébé, produites sur le téléphone : rien à télécharger, aucun droit d'auteur.
 * Les mélodies sont jouées par de vraies notes de harpe, de piano et de vibraphone (voir [Instrument] et [Lullabies]),
 * les bruits sont synthétisés.
 *
 * @param level réglé pour que toutes les ambiances aient la même force à l'oreille.
 * @param recent arrivée avec le volume réglable à distance : un téléphone bébé plus ancien prendrait son nom pour un arrêt.
 */
enum class Soundscape(val label: String, internal val level: Double, internal val score: (() -> Score)? = null, val recent: Boolean = false) {
    WHITE_NOISE("Bruit blanc", 0.13),
    PINK_NOISE("Bruit rose", 0.36),
    BROWN_NOISE("Bruit brun", 0.65),
    OCEAN("Vagues", 0.5),
    HEARTBEAT("Battements de cœur", 0.85),
    BRAHMS("Berceuse de Brahms", 1.05, { Lullabies.BRAHMS }),
    CLAIR_DE_LUNE("Au clair de la lune", 1.0, { Lullabies.CLAIR_DE_LUNE }),
    AH_VOUS_DIRAI_JE("Ah ! vous dirai-je, maman", 1.0, { Lullabies.AH_VOUS_DIRAI_JE }),
    FRERE_JACQUES("Frère Jacques", 1.0, { Lullabies.FRERE_JACQUES }),
    BACH_PRELUDE("Prélude de Bach", 0.95, { Lullabies.BACH }, recent = true),
    PACHELBEL_CANON("Canon de Pachelbel", 1.1, { Lullabies.PACHELBEL }, recent = true),
    ;

    /** Une musique, et non un bruit apaisant. */
    val isMelody: Boolean get() = score != null

    companion object {
        fun fromName(name: String?): Soundscape? = entries.firstOrNull { it.name == name }
    }
}

/**
 * Générateur PCM 16 bits mono. Appeler [render] en boucle : le son est continu et se répète sans couture.
 * La première note se charge à la création : à construire hors du fil principal.
 *
 * @property volume 0..1. Un changement s'étale sur le bloc suivant, sans craquement.
 */
class SoundSynth(private val scape: Soundscape, private val sampleRate: Int = 22_050, seed: Int = 1) {
    @Volatile
    var volume: Double = 1.0

    private var heardVolume = Double.NaN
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

    private val waveA = Wave(0)
    private val waveB = Wave(1)
    private val player = scape.score?.let { ScorePlayer(it(), sampleRate) }

    fun render(out: ShortArray) {
        val target = volume.coerceIn(0.0, 1.0)
        if (heardVolume.isNaN()) heardVolume = target
        val step = (target - heardVolume) / max(1, out.size)
        for (i in out.indices) {
            heardVolume += step
            out[i] = (soften(sample() * scape.level) * heardVolume * Short.MAX_VALUE).toInt().toShort()
            t++
        }
        heardVolume = target
    }

    /** Sans effet jusqu'à -4 dBFS ; au-delà, arrondit les crêtes au lieu de les couper. */
    private fun soften(x: Double): Double = when {
        x > KNEE -> KNEE + (1 - KNEE) * tanh((x - KNEE) / (1 - KNEE))
        x < -KNEE -> -KNEE + (1 - KNEE) * tanh((x + KNEE) / (1 - KNEE))
        else -> x
    }

    private fun sample(): Double = when (scape) {
        Soundscape.WHITE_NOISE -> white() * 0.5
        Soundscape.PINK_NOISE -> pink()
        Soundscape.BROWN_NOISE -> brown()
        Soundscape.OCEAN -> 0.5 * pink() + 0.8 * (waveA.next() + waveB.next())
        Soundscape.HEARTBEAT -> heartbeat()
        else -> player?.next() ?: 0.0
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

    /**
     * Une vague après l'autre, jamais deux pareilles : elle monte, s'éclaircit en se brisant, puis se retire. Deux
     * trains de vagues décalés se recouvrent, comme sur une plage.
     */
    private inner class Wave(index: Int) {
        private var length = 0L
        private var at = 0L
        private var height = 0.0
        private var low1 = 0.0
        private var low2 = 0.0

        init {
            begin()
            at = length / 2 * index
        }

        private fun begin() {
            length = (random.nextDouble(8.0, 13.0) * sampleRate).toLong()
            height = random.nextDouble(0.65, 1.0)
            at = 0
        }

        fun next(): Double {
            if (++at >= length) begin()
            val x = at.toDouble() / length
            val rise = 0.38
            val swell = if (x < rise) sin(PI / 2 * x / rise).pow(2) else (0.5 + 0.5 * cos(PI * (x - rise) / (1 - rise))).pow(1.6)
            // Plus la vague est haute, plus elle est claire.
            val open = (400 + 2_800 * (swell * height).pow(2)) * 2 * PI / sampleRate
            val k = open / (1 + open)
            low1 += (white() - low1) * k
            low2 += (low1 - low2) * k
            return low2 * swell * height
        }
    }

    /**
     * « Toum-toum » à 66 battements par minute, comme entendu in utero, sur le souffle sourd du sang. Les harmoniques
     * comptent : la fondamentale seule (55 Hz) ne sortait pas d'un haut-parleur de téléphone.
     */
    private fun heartbeat(): Double {
        val period = sampleRate * 60.0 / 66
        val pos = t % period.toLong()
        fun thump(start: Double, amp: Double, pitch: Double): Double {
            val dt = (pos - start) / sampleRate
            if (dt < 0 || dt > 0.35) return 0.0
            val phase = 2 * PI * (pitch * dt + pitch * 0.7 / 32 * (1 - exp(-32 * dt)))
            return amp * (1 - exp(-dt * 260)) * exp(-dt * 17) * (0.7 * sin(phase) + 0.7 * sin(2 * phase) + 0.7 * sin(3 * phase) + 0.6 * sin(4 * phase) + 0.4 * sin(5 * phase))
        }
        val flow = 0.1 + 0.08 * sin(2 * PI * pos / period)
        return thump(0.0, 0.5, 66.0) + thump(period * 0.32, 0.34, 82.0) + brown() * flow
    }

    private companion object {
        const val KNEE = 0.63
    }
}

/** Joue un [Score] en boucle : notes échantillonnées, puis un peu d'écho de pièce. */
private class ScorePlayer(private val score: Score, private val sampleRate: Int) {
    private val samples = mutableMapOf<Pair<Instrument, Int>, Instrument.Sample>()
    private val playing = ArrayList<Playing>()
    private val reverb = Reverb(sampleRate)
    private var next = 0
    private var at = 0L
    private var warm = 0.0
    private val warmth = (2 * PI * WARMTH_HZ / sampleRate).let { it / (1 + it) }
    private val release = exp(-1 / (RELEASE_SECONDS * sampleRate))

    init {
        // Tout est lu d'avance : aucune lecture de fichier pendant que le son sort.
        score.notes.forEach { sampleFor(it) }
    }

    private fun sampleFor(note: ScoreNote): Instrument.Sample {
        val nearest = note.instrument.nearest(note.midi)
        return samples.getOrPut(note.instrument to nearest) { note.instrument.load(nearest) }
    }

    fun next(): Double {
        val now = at.toDouble() / sampleRate
        while (next < score.notes.size && score.notes[next].start <= now) {
            val note = score.notes[next++]
            playing.add(Playing(sampleFor(note), note, ((note.end - now) * sampleRate).toLong()))
        }
        if (++at >= (score.seconds * sampleRate).toLong()) {
            at = 0
            next = 0
        }
        // Par indice : un itérateur par échantillon ferait 22 000 objets à ramasser par seconde.
        var dry = 0.0
        var i = 0
        while (i < playing.size) {
            val note = playing[i]
            dry += note.next()
            if (note.over) playing.removeAt(i) else i++
        }
        warm += (dry - warm) * warmth
        return warm + WET * reverb.process(warm)
    }

    private inner class Playing(private val sample: Instrument.Sample, note: ScoreNote, private var held: Long) {
        private val step = sample.step(note.midi, sampleRate)
        private var position = 0.0
        private var gain = note.gain

        val over: Boolean get() = position >= sample.pcm.size - 3 || gain < 1e-5

        /** Interpolation cubique : une note transposée reste propre. */
        fun next(): Double {
            if (over) return 0.0
            if (--held < 0) gain *= release
            val pcm = sample.pcm
            val i = position.toInt()
            val f = position - i
            val a = if (i > 0) pcm[i - 1].toDouble() else 0.0
            val b = pcm[i].toDouble()
            val c = pcm[i + 1].toDouble()
            val d = pcm[i + 2].toDouble()
            position += step
            val curve = ((1.5 * (b - c) + (d - a) / 2) * f + a - 2.5 * b + 2 * c - d / 2) * f + (c - a) / 2
            return (curve * f + b) / 32_768.0 * gain
        }
    }

    private companion object {
        const val WET = 0.3
        const val WARMTH_HZ = 5_500.0
        const val RELEASE_SECONDS = 0.13
    }
}
