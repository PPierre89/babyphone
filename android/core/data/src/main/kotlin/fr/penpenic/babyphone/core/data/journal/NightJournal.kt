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

/** Une période de surveillance, d'un START à son STOP (millisecondes, fin incluse). */
data class MonitoredSpan(val start: Long, val end: Long)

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

    /** Une nuit commence à midi. */
    private const val NIGHT_SHIFT_MS = 12 * 3_600_000L

    /** Nombre maximal de nuits qu'une seule période de surveillance peut couvrir dans le résumé. */
    private const val MAX_NIGHTS_PER_SPAN = 31

    /** Une nuit va de midi à midi : la nuit du 11 au 12 décembre a pour date le 11. */
    fun nightOf(at: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(at).atZone(zone).minusHours(12).toLocalDate()

    /** Bornes de la nuit [night], de midi à midi : début inclus, fin exclue. Cohérent avec [nightOf]. */
    fun nightBounds(night: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> =
        night.atStartOfDay(zone).toInstant().toEpochMilli() + NIGHT_SHIFT_MS to
            night.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() + NIGHT_SHIFT_MS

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
     * Périodes de surveillance reconstituées depuis le journal : un START ouvre une période, un STOP la ferme.
     *
     * Sans STOP (service arrêté par le système, batterie vide, plantage), une période s'arrête à la dernière
     * trace qu'elle a laissée : elle ne s'allonge plus indéfiniment. Seule la dernière période va jusqu'à [now],
     * et seulement si la surveillance tourne encore ([live]). Un journal sans START (tronqué) commence à son
     * premier événement.
     */
    fun spans(events: List<JournalEvent>, now: Long, live: Boolean = false): List<MonitoredSpan> {
        val out = mutableListOf<MonitoredSpan>()
        var openAt: Long? = null
        var lastSeen = 0L
        for (e in events.sortedBy { it.at }) {
            val open = openAt
            when (e.kind) {
                JournalKind.START -> {
                    if (open != null) out += MonitoredSpan(open, lastSeen)
                    openAt = e.at
                }
                JournalKind.STOP -> {
                    if (open != null) out += MonitoredSpan(open, e.at)
                    openAt = null
                }
                else -> if (open == null) openAt = e.at
            }
            lastSeen = e.at
        }
        openAt?.let { out += MonitoredSpan(it, if (live) maxOf(now, lastSeen) else lastSeen) }
        return out
    }

    /**
     * Résume une nuit, bornée de midi à midi : seules ses alertes et la part des périodes de surveillance qui
     * la recouvre comptent. Le plus long calme se mesure entre les épisodes d'activité, à l'intérieur des périodes
     * de surveillance : le temps où personne n'écoutait n'est pas du calme.
     */
    fun summarize(night: LocalDate, events: List<JournalEvent>, spans: List<MonitoredSpan>, zone: ZoneId = ZoneId.systemDefault()): NightSummary {
        val (from, until) = nightBounds(night, zone)
        val inNight = events.filter { it.at >= from && it.at < until }.sortedBy { it.at }
        val episodes = episodes(inNight)
        val monitored = spans.mapNotNull { s ->
            if (s.end < from || s.start >= until) null else MonitoredSpan(maxOf(s.start, from), minOf(s.end, until))
        }
        var calm = 0L
        for (span in monitored) {
            var cursor = span.start
            for (ep in episodes) {
                if (ep.end < span.start || ep.start > span.end) continue
                calm = maxOf(calm, ep.start - cursor)
                cursor = maxOf(cursor, minOf(ep.end, span.end))
            }
            calm = maxOf(calm, span.end - cursor)
        }
        return NightSummary(
            night = night,
            episodes = episodes,
            longestCalmMinutes = (calm / 60_000L).toInt().coerceAtLeast(0),
            monitoredMinutes = (monitored.sumOf { it.end - it.start } / 60_000L).toInt().coerceAtLeast(0),
            interruptions = inNight.count { it.kind == JournalKind.LOST },
            events = inNight,
        )
    }

    /**
     * Toutes les nuits du journal, de la plus récente à la plus ancienne. Une nuit apparaît dès qu'une période
     * de surveillance la recouvre, même sans événement : une écoute commencée la veille et toujours en cours
     * repart de zéro à midi.
     *
     * @param live la surveillance tourne en ce moment : sa période va jusqu'à [now].
     */
    fun nights(events: List<JournalEvent>, now: Long, zone: ZoneId = ZoneId.systemDefault(), live: Boolean = false): List<NightSummary> {
        val spans = spans(events, now, live)
        val keys = java.util.TreeSet<LocalDate>(Comparator.reverseOrder())
        events.forEach { keys += nightOf(it.at, zone) }
        for (s in spans) {
            val first = nightOf(s.start, zone)
            var night = nightOf(maxOf(s.start, s.end - 1), zone)
            var count = 0
            while (!night.isBefore(first) && count++ < MAX_NIGHTS_PER_SPAN) {
                keys += night
                night = night.minusDays(1)
            }
        }
        return keys.map { summarize(it, events, spans, zone) }
    }

    /** Dernière alerte (pleurs, bruit, mouvement), pour « calme depuis ». */
    fun lastActivity(events: List<JournalEvent>): Long? = events.filter { it.kind.isActivity }.maxOfOrNull { it.at }
}
