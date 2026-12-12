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
        val nights = NightJournal.nights(events, now = at(11, 23), zone = zone)
        assertEquals(listOf(LocalDate.of(2026, 12, 11), LocalDate.of(2026, 12, 10)), nights.map { it.night })
        assertEquals(90, nights[0].longestCalmMinutes) // 21 h 30 → 23 h, surveillance toujours en cours
        assertEquals(at(11, 21, 30), NightJournal.lastActivity(events))
    }
}
