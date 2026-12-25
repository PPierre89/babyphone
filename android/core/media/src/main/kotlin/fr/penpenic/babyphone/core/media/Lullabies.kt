package fr.penpenic.babyphone.core.media

import fr.penpenic.babyphone.core.media.Instrument.HARP
import fr.penpenic.babyphone.core.media.Instrument.PIANO
import fr.penpenic.babyphone.core.media.Instrument.VIBRAPHONE

/**
 * Les berceuses, arrangées pour ce babyphone : une mélodie lente et un accompagnement en arpèges. Toutes les œuvres sont
 * dans le domaine public (chansons traditionnelles, Pachelbel, Bach, Brahms).
 *
 * Chaque morceau dure de une à trois minutes et change d'instrument en cours de route : une heure de berceuse ne répète
 * pas la même boucle de vingt secondes. L'accompagnement reste sous la mélodie, sans note grave indispensable, car un
 * haut-parleur de téléphone ne les rend pas.
 */
internal object Lullabies {

    /** Johannes Brahms, Wiegenlied op. 49 nº 4, dans sa tonalité d'origine (mi bémol). */
    val BRAHMS: Score by lazy {
        val refrain = "C5:2 A4:.5 F4:.5 | G4:2 E4:.5 C4:.5"
        val melody = "G4:1.5 E4:.5 E4 | G4:2 E4:.5 G4:.5 | C5 B4:1.5 A4:.5 | A4 G4 D4:.5 E4:.5 | " +
            "F4 D4 D4:.5 E4:.5 | F4:2 D4:.5 F4:.5 | B4:.5 A4:.5 G4 B4 | C5:2 C4:.5 C4:.5 | " +
            "$refrain | F4 G4 A4 | G4:2 C4:.5 C4:.5 | $refrain | F4 E4 D4"
        val home = "C3 E3 G3 C4 G3 E3"
        val harmony = "$home | C3 G3 C4 E4 C4 G3 | $home | $home | " +
            "B2 D3 G3 B3 G3 D3 | G2 D3 F3 B3 F3 D3 | G2 D3 G3 B3 G3 F3 | $home | " +
            "F2 C3 F3 A3 F3 C3 | $home | G2 D3 F3 B3 F3 D3 | $home | F2 C3 F3 A3 F3 C3 | C3 G3 C4 E4 C4 G3 | F2 C3 G2 E3 G2 F3"
        ScoreBuilder(bpm = 63.0, beats = 3.0, transpose = 3, seed = 49)
            .section(
                Voice(PIANO, MELODY, ".:3 | .:2 E4:.5 E4:.5"),
                Voice(PIANO, ACCOMPANIMENT, "$home | $home", unit = 0.5, sustained = true),
            )
            .section(
                Voice(PIANO, MELODY, "$melody | C4:2 E4:.5 E4:.5"),
                Voice(PIANO, ACCOMPANIMENT, "$harmony | $home", unit = 0.5, sustained = true),
            )
            .section(
                *celesta("$melody | C4:3"),
                Voice(HARP, ACCOMPANIMENT, "$harmony | C3 G3 C4 E4:1.5", unit = 0.5, sustained = true),
                last = true,
            )
            .build()
    }

    /** Au clair de la lune (traditionnel), à la harpe. */
    val CLAIR_DE_LUNE: Score by lazy {
        val a = "C4 C4 C4 D4 | E4:2 D4:2 | C4 E4 D4 D4 | C4:4"
        val b = "D4 D4 D4 D4 | A3:2 A3:2 | D4 C4 B3 A3 | G3:4"
        val underA = "C2 G2 E3 G2 C2 G2 E3 G2 | C2 G2 C3 G2 B1 G2 D3 G2 | A1 E2 C3 E2 F2 C3 G2 B2"
        val underB = "G2 D3 B2 D3 G2 D3 B2 D3 | F#2 D3 A2 D3 D2 A2 C3 A2 | G2 D3 A2 E3 D2 B2 D2 C3 | G2 D3 B2 D3 G2 D3 F3 D3"
        val turn = "C2 G2 E3 G2 F2 A2 C3 A2"
        val melody = "$a | $a | $b | $a"
        ScoreBuilder(bpm = 66.0, beats = 4.0, transpose = 12, seed = 17)
            .section(
                Voice(HARP, MELODY, melody),
                Voice(HARP, ACCOMPANIMENT, "$underA | $turn | $underA | $turn | $underB | $underA | $turn", unit = 0.5, sustained = true, pedalBeats = 2.0),
            )
            .section(
                Voice(PIANO, MELODY, melody),
                Voice(HARP, ACCOMPANIMENT, "$underA | $turn | $underA | $turn | $underB | $underA | C2 G2 E3 G2 C3:2", unit = 0.5, sustained = true, pedalBeats = 2.0),
                last = true,
            )
            .build()
    }

    /** Frère Jacques (traditionnel) : une fois seul, puis en canon à deux voix. */
    val FRERE_JACQUES: Score by lazy {
        val song = "C4 D4 E4 C4 | C4 D4 E4 C4 | E4 F4 G4:2 | E4 F4 G4:2 | " +
            "G4:.5 A4:.5 G4:.5 F4:.5 E4 C4 | G4:.5 A4:.5 G4:.5 F4:.5 E4 C4 | C4 G3 C4:2 | C4 G3 C4:2"
        val under = "C2 G2 E3 G2 C2 G2 E3 G2"
        val bells = "C2 E3 G2 D3 C2 G2 E3 G2"
        val six = List(6) { under }.joinToString(" | ")
        ScoreBuilder(bpm = 69.0, beats = 4.0, transpose = 10, seed = 8)
            .section(
                Voice(PIANO, MELODY, song),
                Voice(HARP, ACCOMPANIMENT, "$six | $bells | $bells", unit = 0.5, sustained = true),
            )
            .section(
                Voice(PIANO, MELODY, "$song | .:4 | .:4"),
                *celesta(".:4 | .:4 | $song", MELODY * 0.8),
                Voice(HARP, ACCOMPANIMENT, "$six | $bells | $bells | $bells | C2 G2 E3 G2 C3:2", unit = 0.5, sustained = true),
                last = true,
            )
            .build()
    }

    /** Ah ! vous dirai-je, maman (traditionnel), sur la basse des variations de Mozart. */
    val AH_VOUS_DIRAI_JE: Score by lazy {
        val a = "C4 C4 G4 G4 | A4 A4 G4:2 | F4 F4 E4 E4 | D4 D4 C4:2"
        val b = "G4 G4 F4 F4 | E4 E4 D4:2"
        val melody = "$a | $b | $b | $a"
        val underA = "C2 G2 E3 G2 E2 C3 G2 C3 | F2 C3 A2 C3 E2 C3 G2 C3 | D2 A2 B1 G2 C2 G2 A1 E2"
        val close = "F2 A2 G2 B2 C2 G2 E3 G2"
        val underB = "E2 C3 G2 C3 D2 B2 G2 B2 | C2 G2 C3 G2 B1 G2 D3 G2 | E2 C3 G2 C3 D2 B2 G2 B2 | C2 G2 C3 G2 B1 F2 D3 F2"
        ScoreBuilder(bpm = 69.0, beats = 4.0, transpose = 10, seed = 12)
            .section(
                *celesta(melody),
                Voice(HARP, ACCOMPANIMENT, "$underA | $close | $underB | $underA | $close", unit = 0.5, sustained = true, pedalBeats = 1.0),
            )
            .section(
                Voice(PIANO, MELODY, melody),
                Voice(HARP, ACCOMPANIMENT, "$underA | $close | $underB | $underA | F2 A2 G2 B2 C2 G2 E3:1", unit = 0.5, sustained = true, pedalBeats = 1.0),
                last = true,
            )
            .build()
    }

    /** Jean-Sébastien Bach, premier prélude du Clavier bien tempéré (BWV 846), à la harpe. */
    val BACH: Score by lazy {
        // Une harmonie par mesure, jouée deux fois : basse, ténor, puis trois notes répétées.
        val chords = """
            C4 E4 G4 C5 E5 | C4 D4 A4 D5 F5 | B3 D4 G4 D5 F5 | C4 E4 G4 C5 E5 | C4 E4 A4 E5 A5 | C4 D4 F#4 A4 D5 | B3 D4 G4 D5 G5 |
            B3 C4 E4 G4 C5 | A3 C4 E4 G4 C5 | D3 A3 D4 F#4 C5 | G3 B3 D4 G4 B4 | G3 Bb3 E4 G4 C#5 | F3 A3 D4 A4 D5 | F3 Ab3 D4 F4 B4 |
            E3 G3 C4 G4 C5 | E3 F3 A3 C4 F4 | D3 F3 A3 C4 F4 | G2 D3 G3 B3 F4 | C3 E3 G3 C4 E4 | C3 G3 Bb3 C4 E4 | F2 F3 A3 C4 E4 |
            F#2 C3 A3 C4 Eb4 | Ab2 F3 B3 C4 D4 | G2 F3 G3 B3 D4 | G2 E3 G3 C4 E4 | G2 D3 G3 C4 F4 | G2 D3 G3 B3 F4 | G2 Eb3 A3 C4 F#4 |
            G2 E3 G3 C4 G4 | G2 D3 G3 C4 F4 | G2 D3 G3 B3 F4 | C2 C3 G3 Bb3 E4
        """.trimIndent().replace("\n", " ")
        val bars = chords.split('|').joinToString(" | ") { bar ->
            val (bass, tenor, low, middle, high) = bar.trim().split(' ')
            val half = "$bass $tenor $low $middle $high $low $middle $high"
            "$half $half"
        }
        val end = "C2 C3 F3 A3 C4 F4 C4 A3 C4 A3 F3 A3 F3 D3 F3 D3 | C2 B2 G4 B4 D5 F5 D5 B4 D5 B4 G4 B4 D4 F4 E4 D4 | C2+C3+E4+G4+C5:4"
        ScoreBuilder(bpm = 54.0, beats = 4.0, transpose = 3, seed = 846)
            .section(Voice(HARP, MELODY * 0.85, "$bars | $end", unit = 0.25, sustained = true, pedalBeats = 4.0), last = true)
            .build(restSeconds = 6.0)
    }

    /** Johann Pachelbel, Canon en ré : la basse et cinq de ses variations. */
    val PACHELBEL: Score by lazy {
        val ground = "D3 A3 D4 F#4 A2 E3 A3 C#4 | B2 F#3 B3 D4 F#2 C#3 F#3 A3 | G2 D3 G3 B3 D3 F#3 A3 D4 | G2 D3 G3 B3 A2 E3 A3 C#4"
        val high = "F#5:2 E5:2 | D5:2 C#5:2 | B4:2 A4:2 | B4:2 C#5:2"
        val low = "D5:2 C#5:2 | B4:2 A4:2 | G4:2 F#4:2 | G4:2 E4:2"
        val quarters = "D4 F#4 A4 G4 | F#4 D4 F#4 E4 | D4 B3 D4 A4 | G4 B4 A4 G4"
        val rising = "F#4 D4 E4 C#5 | D5 F#5 A5 A4 | B4 G4 A4 F#4 | D4 D5 D5:1.5 C#5:.5"
        val flowing = "D5:.5 C#5:.5 D5:.5 D4:.5 C#4:.5 A4:.5 E4:.5 F#4:.5 | D4:.5 D5:.5 C#5:.5 B4:.5 C#5:.5 F#5:.5 A5:.5 B5:.5 | " +
            "G5:.5 F#5:.5 E5:.5 G5:.5 F#5:.5 E5:.5 D5:.5 C#5:.5 | B4:.5 A4:.5 G4:.5 F#4:.5 E4:.5 G4:.5 F#4:.5 E4:.5"
        val harp = Voice(HARP, ACCOMPANIMENT, ground, unit = 0.5, sustained = true, pedalBeats = 2.0)
        ScoreBuilder(bpm = 58.0, beats = 4.0, seed = 5)
            .section(Voice(HARP, ACCOMPANIMENT * 1.5, ground, unit = 0.5, sustained = true, pedalBeats = 2.0))
            .section(*celesta(high), harp)
            .section(*celesta(low), Voice(PIANO, MELODY * 0.7, high), harp)
            .section(Voice(PIANO, MELODY, quarters), harp)
            .section(Voice(PIANO, MELODY, rising), harp)
            .section(Voice(PIANO, MELODY * 0.9, flowing), harp)
            .section(*celesta(high, MELODY * 0.9), harp)
            .section(Voice(HARP, ACCOMPANIMENT, "D3+A3+D4+F#4:4"), *celesta("D5:4", MELODY * 0.8), last = true)
            .build()
    }

    /** Le vibraphone tient la note, la harpe lui donne son attaque : à deux, un timbre de boîte à musique. */
    private fun celesta(bars: String, gain: Double = MELODY) = arrayOf(Voice(VIBRAPHONE, gain * 0.85, bars), Voice(HARP, gain * 0.5, bars))

    private const val MELODY = 0.62
    private const val ACCOMPANIMENT = 0.27
}
