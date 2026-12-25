package fr.penpenic.babyphone.feature.baby

/**
 * Force de la berceuse au fil du temps, de 0 à 1 : elle monte au début, descend en fin de minuterie, et s'éteint en
 * douceur quand on l'arrête. Horloge monotone (ms).
 */
internal class LullabyFade {
    private var startedAt = 0L
    private var endsAt = 0L

    /** Arrêt demandé, par un autre fil que celui du son. */
    @Volatile
    private var leaving: Leaving? = null

    private class Leaving(val at: Long, val lastsMs: Long)

    fun start(now: Long, durationMs: Long) {
        startedAt = now
        endsAt = now + durationMs
    }

    /** Éteint le son en [lastsMs]. Une seconde demande ne peut que raccourcir l'extinction, jamais la prolonger. */
    @Synchronized
    fun leave(now: Long, lastsMs: Long) {
        val asked = leaving
        if (asked == null || now + lastsMs < asked.at + asked.lastsMs) leaving = Leaving(now, lastsMs)
    }

    /** @return `null` quand il n'y a plus rien à jouer, avec un peu de silence pour vider les tampons d'Android. */
    fun gain(now: Long): Double? {
        val leave = leaving
        if (now >= endsAt + TAIL_MS || (leave != null && now >= leave.at + leave.lastsMs + TAIL_MS)) return null
        val rise = (now - startedAt).toDouble() / RISE_MS
        val timer = (endsAt - now).toDouble() / END_MS
        val exit = if (leave == null) 1.0 else 1 - (now - leave.at).toDouble() / leave.lastsMs
        return minOf(rise, timer, 1.0).coerceAtLeast(0.0) * exit.coerceIn(0.0, 1.0)
    }

    companion object {
        const val RISE_MS = 3_000L
        const val STOP_MS = 3_000L
        const val END_MS = 10_000L

        /** Une autre berceuse est demandée : juste de quoi ne pas couper net. */
        const val SWITCH_MS = 600L
        const val TAIL_MS = 300L
    }
}
