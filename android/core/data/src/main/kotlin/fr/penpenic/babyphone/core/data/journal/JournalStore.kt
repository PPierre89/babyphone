package fr.penpenic.babyphone.core.data.journal

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Journal de la nuit, gardé sur le téléphone parent seulement (jamais envoyé ni sauvegardé dans le cloud) :
 * 14 jours au plus, effaçable depuis l'écran du journal.
 */
class JournalStore private constructor(private val file: File) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _events = MutableStateFlow<List<JournalEvent>>(emptyList())
    val events: StateFlow<List<JournalEvent>> = _events.asStateFlow()

    init {
        scope.launch { mutex.withLock { _events.value = read() } }
    }

    fun record(kind: JournalKind, babyId: String, detail: String? = null, at: Long = System.currentTimeMillis()) {
        scope.launch {
            mutex.withLock {
                val limit = at - RETENTION_MS
                val next = (_events.value + JournalEvent(at, kind, babyId, detail)).filter { it.at >= limit }.takeLast(MAX_EVENTS)
                _events.value = next
                write(next)
            }
        }
    }

    fun clear() {
        scope.launch {
            mutex.withLock {
                _events.value = emptyList()
                file.delete()
            }
        }
    }

    private fun read(): List<JournalEvent> = runCatching {
        if (!file.exists()) emptyList() else json.decodeFromString(serializer, file.readText())
    }.getOrDefault(emptyList())

    private fun write(events: List<JournalEvent>) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        val _ = runCatching {
            tmp.writeText(json.encodeToString(serializer, events))
            tmp.renameTo(file)
        }
    }

    companion object {
        private const val RETENTION_MS = 14 * 24 * 3_600_000L
        private const val MAX_EVENTS = 3_000
        private val json = Json { ignoreUnknownKeys = true }
        private val serializer = ListSerializer(JournalEvent.serializer())

        @Volatile
        private var instance: JournalStore? = null

        fun get(context: Context): JournalStore = instance ?: synchronized(this) {
            instance ?: JournalStore(File(context.applicationContext.noBackupFilesDir, "journal.json")).also { instance = it }
        }
    }
}
