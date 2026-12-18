package fr.penpenic.babyphone.core.data

import fr.penpenic.babyphone.core.data.journal.JournalEvent
import fr.penpenic.babyphone.core.data.journal.JournalKind
import fr.penpenic.babyphone.core.data.journal.NightJournal
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class NightJournalTest {

    private val zone = ZoneId.of("Europe/Paris")
    private fun at(day: Int, hour: Int, minute: Int = 0) = LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant().toEpochMilli()
    private fun e(day: Int, hour: Int, minute: Int, kind: JournalKind) = JournalEvent(at(day, hour, minute), kind, "bebe")

    @Test
    fun `une nuit va de midi à midi`() {
        assertEquals(LocalDate.of(2026, 12, 11), NightJournal.nightOf(at(11, 21), zone))
        assertEquals(LocalDate.of(2026, 12, 11), NightJournal.nightOf(at(12, 6), zone))
        assertEquals(LocalDate.of(2026, 12, 12), NightJournal.nightOf(at(12, 13), zone))
    }

    @Test
    fun `résumé d'une nuit`() {
        val events = listOf(
            e(11, 20, 30, JournalKind.START),
            e(11, 23, 10, JournalKind.NOISE),
            e(11, 23, 14, JournalKind.CRY), // même épisode (moins de 10 min)
            e(11, 23, 20, JournalKind.CRY),
            e(12, 3, 0, JournalKind.LOST),
            e(12, 3, 2, JournalKind.BACK),
            e(12, 4, 45, JournalKind.MOTION), // épisode sans pleurs
            e(12, 7, 0, JournalKind.STOP),
        )
        val summary = NightJournal.nights(events, now = at(12, 9), zone = zone).single()
        assertEquals(2, summary.episodes.size)
        assertEquals(1, summary.wakeUps)
        assertEquals(11 + 1, summary.activeMinutes) // 23 h 10 → 23 h 20, puis 1 min
        assertEquals(2, summary.cries)
        assertEquals(1, summary.motions)
        assertEquals(1, summary.interruptions)
        assertEquals(5 * 60 + 25, summary.longestCalmMinutes) // 23 h 20 → 4 h 45
        assertEquals(10 * 60 + 30, summary.monitoredMinutes)
    }

    @Test
    fun `surveillance en cours et nuits séparées`() {
        val events = listOf(e(10, 21, 0, JournalKind.START), e(10, 22, 0, JournalKind.CRY), e(11, 21, 0, JournalKind.START), e(11, 21, 30, JournalKind.NOISE))
        val nights = NightJournal.nights(events, now = at(11, 23), zone = zone, live = true)
        assertEquals(listOf(LocalDate.of(2026, 12, 11), LocalDate.of(2026, 12, 10)), nights.map { it.night })
        assertEquals(90, nights[0].longestCalmMinutes) // 21 h 30 → 23 h, surveillance toujours en cours
        // La nuit précédente, sans STOP, s'arrête à sa dernière trace : elle ne grossit plus jusqu'à maintenant.
        assertEquals(60, nights[1].monitoredMinutes)
        assertEquals(at(11, 21, 30), NightJournal.lastActivity(events))
    }

    @Test
    fun `une nuit sans STOP ne s'allonge plus les jours suivants`() {
        // Service arrêté par le système à 23 h : pas de STOP dans le journal.
        val events = listOf(e(10, 21, 0, JournalKind.START), e(10, 23, 0, JournalKind.CRY))
        for (now in listOf(at(11, 9), at(12, 15), at(16, 3))) {
            val night = NightJournal.nights(events, now = now, zone = zone).single()
            assertEquals(120, night.monitoredMinutes)
            assertEquals(120, night.longestCalmMinutes)
        }
    }

    @Test
    fun `une écoute qui continue après midi repart de zéro dans la nouvelle nuit`() {
        val events = listOf(e(11, 20, 0, JournalKind.START), e(12, 3, 0, JournalKind.CRY))
        val nights = NightJournal.nights(events, now = at(12, 14), zone = zone, live = true)
        assertEquals(listOf(LocalDate.of(2026, 12, 12), LocalDate.of(2026, 12, 11)), nights.map { it.night })
        val today = nights[0]
        assertEquals(0, today.wakeUps)
        assertEquals(0, today.episodes.size)
        assertEquals(120, today.monitoredMinutes) // midi → 14 h
        assertEquals(120, today.longestCalmMinutes)
        val lastNight = nights[1]
        assertEquals(1, lastNight.wakeUps)
        assertEquals(16 * 60, lastNight.monitoredMinutes) // 20 h → midi, pas au-delà
        assertEquals(9 * 60, lastNight.longestCalmMinutes) // 3 h → midi
    }

    @Test
    fun `le temps sans surveillance n'est pas du calme`() {
        // Sieste surveillée, arrêt, puis reprise le soir.
        val events = listOf(
            e(11, 13, 0, JournalKind.START), e(11, 14, 0, JournalKind.CRY), e(11, 15, 0, JournalKind.STOP),
            e(11, 20, 0, JournalKind.START), e(11, 20, 30, JournalKind.NOISE), e(11, 21, 0, JournalKind.STOP),
        )
        val night = NightJournal.nights(events, now = at(12, 9), zone = zone).single()
        assertEquals(120 + 60, night.monitoredMinutes)
        assertEquals(60, night.longestCalmMinutes) // et non les 5 h 30 entre 14 h et 20 h 30
    }

    @Test
    fun `bornes de la nuit cohérentes avec nightOf`() {
        val night = LocalDate.of(2026, 12, 11)
        val (from, until) = NightJournal.nightBounds(night, zone)
        assertEquals(at(11, 12), from)
        assertEquals(at(12, 12), until)
        assertEquals(night, NightJournal.nightOf(from, zone))
        assertEquals(night, NightJournal.nightOf(until - 1, zone))
        assertEquals(night.plusDays(1), NightJournal.nightOf(until, zone))
    }
}
