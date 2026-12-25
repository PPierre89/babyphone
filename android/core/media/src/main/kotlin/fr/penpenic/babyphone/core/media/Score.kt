package fr.penpenic.babyphone.core.media

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/** Une note à jouer, en secondes depuis le début du morceau. Après [end], elle s'éteint en douceur. */
internal class ScoreNote(val start: Double, val end: Double, val midi: Int, val gain: Double, val instrument: Instrument)

/** Un morceau, notes dans l'ordre, qui se répète après [seconds]. */
internal class Score(val notes: List<ScoreNote>, val seconds: Double)

/**
 * Une voix : un instrument et ses mesures, séparées par `|`. Une note s'écrit `E4` (durée [unit]), `E4:1.5` (en temps),
 * `F#4` ou `Bb3` ; un accord `C3+G3` ; un silence `.`.
 *
 * @param sustained accompagnement tenu à la pédale : les notes résonnent jusqu'à la fin de la mesure. Sinon, chaque
 *   note cède la place à la suivante.
 * @param pedalBeats durée de la pédale, si l'harmonie change avant la fin de la mesure.
 */
internal class Voice(
    val instrument: Instrument,
    val gain: Double,
    val bars: String,
    val unit: Double = 1.0,
    val sustained: Boolean = false,
    val pedalBeats: Double? = null,
)

/**
 * Assemble des sections jouées l'une après l'autre. Pour que cela respire comme un vrai musicien : le tempo cède un peu
 * à chaque fin de phrase, ralentit à la fin du morceau, chaque phrase s'enfle puis retombe, et aucune note ne tombe à
 * la milliseconde près. Toujours le même jeu d'une fois à l'autre ([seed]).
 *
 * @param beats temps par mesure. @param phrase mesures par phrase. @param restSeconds silence avant de reprendre.
 */
internal class ScoreBuilder(
    private val bpm: Double,
    private val beats: Double,
    private val transpose: Int = 0,
    private val phrase: Int = 4,
    seed: Int = 1,
) {
    private val random = Random(seed)
    private val notes = mutableListOf<ScoreNote>()
    private var clock = LEAD_SECONDS

    fun section(vararg voices: Voice, last: Boolean = false): ScoreBuilder {
        val parsed = voices.map { voice -> voice.bars.split('|').map { parseBar(it, voice.unit) } }
        val count = parsed.first().size
        require(parsed.all { it.size == count }) { "Voix de longueurs différentes : ${parsed.map { it.size }}" }
        for (bar in 0 until count) {
            val beat = 60 / bpm / pace(bar, count, last)
            voices.forEachIndexed { v, voice -> place(voice, parsed[v][bar], bar, beat) }
            clock += beats * beat
        }
        return this
    }

    fun build(restSeconds: Double = 5.0) = Score(notes.sortedBy { it.start }, clock + restSeconds)

    private fun pace(bar: Int, count: Int, last: Boolean): Double = when {
        last && bar == count - 1 -> 0.74
        last && bar == count - 2 -> 0.87
        bar % phrase == phrase - 1 -> 0.95
        else -> 1.0
    }

    private fun place(voice: Voice, bar: List<Token>, index: Int, beat: Double) {
        val swell = 0.88 + 0.12 * sin(PI * (index % phrase + 0.5) / phrase)
        for (token in bar) {
            val at = clock + token.at * beat + random.nextDouble(-HUMAN_SECONDS, HUMAN_SECONDS)
            val accent = when {
                token.at == 0.0 -> 1.0
                abs(token.at % 1.0) < 1e-6 -> 0.92
                else -> 0.84
            }
            val pedal = voice.pedalBeats ?: beats
            val until = if (voice.sustained) ((token.at / pedal).toInt() + 1) * pedal + 0.25 else token.at + token.beats + 0.1
            token.midi.forEachIndexed { i, midi ->
                val gain = voice.gain * swell * accent * random.nextDouble(0.94, 1.06)
                // Un accord se roule du grave à l'aigu, comme à la harpe.
                notes += ScoreNote(at + i * ROLL_SECONDS, clock + until * beat + i * ROLL_SECONDS, midi + transpose, gain, voice.instrument)
            }
        }
    }

    private class Token(val at: Double, val beats: Double, val midi: List<Int>)

    private fun parseBar(text: String, unit: Double): List<Token> {
        var at = 0.0
        val tokens = text.trim().split(' ').filter { it.isNotEmpty() }.map { word ->
            val length = word.substringAfter(':', "").toDoubleOrNull() ?: unit
            val names = word.substringBefore(':')
            Token(at, length, if (names == ".") emptyList() else names.split('+').map(::midi)).also { at += length }
        }
        require(abs(at - beats) < 1e-6) { "Mesure de $at temps au lieu de $beats : $text" }
        return tokens.filter { it.midi.isNotEmpty() }
    }

    companion object {
        private const val LEAD_SECONDS = 0.3
        private const val HUMAN_SECONDS = 0.009
        private const val ROLL_SECONDS = 0.045
        private val SEMITONES = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11)

        /** « C4 » (do du milieu) → 60. */
        fun midi(name: String): Int {
            val step = requireNotNull(SEMITONES[name.first()]) { "Note inconnue : $name" }
            val alteration = when (name.getOrNull(1)) {
                '#' -> 1
                'b' -> -1
                else -> 0
            }
            return step + alteration + 12 * (name.last().digitToInt() + 1)
        }
    }
}
