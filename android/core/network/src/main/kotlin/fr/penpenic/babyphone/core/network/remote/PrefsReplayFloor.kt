package fr.penpenic.babyphone.core.network.remote

import android.content.Context

/** [ReplayFloor] rangé dans les préférences privées de l'application (jamais sauvegardées dans le cloud). */
class PrefsReplayFloor(context: Context, peerId: String) : ReplayFloor {
    private val prefs = context.applicationContext.getSharedPreferences("babyphone_replay", Context.MODE_PRIVATE)
    private val key = "floor_$peerId"

    override fun load(): Long = prefs.getLong(key, 0L)

    override fun save(sentAt: Long) {
        prefs.edit().putLong(key, sentAt).apply()
    }
}
