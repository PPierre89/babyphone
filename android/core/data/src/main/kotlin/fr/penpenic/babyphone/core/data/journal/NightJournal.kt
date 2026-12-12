package fr.penpenic.babyphone.core.data.journal

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Ce que le journal retient. Jamais de son ni d'image : l'heure et la nature de l'événement. */
enum class JournalKind {
    CRY, NOISE, MOTION,

    /** Téléphone bébé injoignable, puis de nouveau joignable. */
    LOST, BACK,

    /** Batterie faible du téléphone bébé. */
    BATTERY,

    /** Début et fin de la surveillance sur ce téléphone parent. */
    START, STOP,
    ;

    val isActivity: Boolean get() = this == CRY || this == NOISE || this == MOTION
}

@Serializable
data class JournalEvent(val at: Long, val kind: JournalKind, val babyId: String, val detail: String? = null)

/** Un épisode d'activité : des alertes qui se suivent à moins de [NightJournal.EPISODE_GAP_MS]. */
data class Episode(val start: Long, val end: Long, val cries: Int, val noises: Int, val motions: Int) {
    val durationMinutes: Int get() = ((end - start) / 60_000L).toInt() + 1
}

/** Résumé d'une nuit, à la manière des « sleep insights » des applications du commerce. */
data class NightSummary(
    /** Soir de la nuit (la nuit du 11 au 12 a pour date le 11). */
    val night: LocalDate,
    val episodes: List<Episode>,
    /** Plus longue période sans alerte pendant la surveillance (minutes). */
    val longestCalmMinutes: Int,
    val monitoredMinutes: Int,
    val interruptions: Int,
    val events: List<JournalEvent>,
) {
    val wakeUps: Int get() = episodes.count { it.cries > 0 }
    val activeMinutes: Int get() = episodes.sumOf { it.durationMinutes }
    val cries: Int get() = episodes.sumOf { it.cries }
    val noises: Int get() = episodes.sumOf { it.noises }
    val motions: Int get() = episodes.sumOf { it.motions }
}

object NightJournal {
    /** Deux alertes à moins de 10 minutes d'écart appartiennent au même épisode. */
    const val EPISODE_GAP_MS = 10 * 60_000L

    /** Une nuit va de midi à midi : la nuit du 11 au 12 décembre a pour date le 11. */
    fun nightOf(at: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(at).atZone(zone).minusHours(12).toLocalDate()

    fun episodes(events: List<JournalEvent>): List<Episode> {
        val activity = events.filter { it.kind.isActivity }.sortedBy { it.at }
        val out = mutableListOf<Episode>()
        var current: MutableList<JournalEvent>? = null
        for (e in activity) {
            val group = current
            if (group != null && e.at - group.last().at <= EPISODE_GAP_MS) {
                group += e
            } else {
                group?.let { out += it.toEpisode() }
                current = mutableListOf(e)
            }
        }
        current?.let { out += it.toEpisode() }
        return out
    }

    private fun List<JournalEvent>.toEpisode() = Episode(
        start = first().at,
        end = last().at,
        cries = count { it.kind == JournalKind.CRY },
        noises = count { it.kind == JournalKind.NOISE },
        motions = count { it.kind == JournalKind.MOTION },
    )

    /**
     * Résume une nuit. La surveillance va du premier START (ou du premier événement) au dernier STOP
     * (ou à [now] si elle continue) ; le plus long calme se mesure entre les épisodes d'activité.
     */
    fun summarize(night: LocalDate, events: List<JournalEvent>, now: Long): NightSummary {
        val sorted = events.sortedBy { it.at }
        val episodes = episodes(sorted)
        val start = sorted.firstOrNull { it.kind == JournalKind.START }?.at ?: sorted.firstOrNull()?.at ?: now
        val lastStop = sorted.lastOrNull { it.kind == JournalKind.STOP }
        val lastStart = sorted.lastOrNull { it.kind == JournalKind.START }
        val end = if (lastStop != null && (lastStart == null || lastStop.at >= lastStart.at)) lastStop.at else maxOf(now, sorted.lastOrNull()?.at ?: now)
        var calm = 0L
        var cursor = start
        for (ep in episodes) {
            calm = maxOf(calm, ep.start - cursor)
            cursor = maxOf(cursor, ep.end)
        }
        calm = maxOf(calm, end - cursor)
        return NightSummary(
            night = night,
            episodes = episodes,
            longestCalmMinutes = (calm / 60_000L).toInt().coerceAtLeast(0),
            monitoredMinutes = ((end - start) / 60_000L).toInt().coerceAtLeast(0),
            interruptions = sorted.count { it.kind == JournalKind.LOST },
            events = sorted,
        )
    }

    /** Toutes les nuits présentes dans le journal, de la plus récente à la plus ancienne. */
    fun nights(events: List<JournalEvent>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<NightSummary> =
        events.groupBy { nightOf(it.at, zone) }
            .toSortedMap(compareByDescending { it })
            .map { (night, list) -> summarize(night, list, now) }

    /** Dernière alerte (pleurs, bruit, mouvement), pour « calme depuis ». */
    fun lastActivity(events: List<JournalEvent>): Long? = events.filter { it.kind.isActivity }.maxOfOrNull { it.at }
}
