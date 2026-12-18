package fr.penpenic.babyphone.core.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import fr.penpenic.babyphone.core.crypto.AndroidLinkKeyStore
import fr.penpenic.babyphone.core.crypto.Secrets
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.store: DataStore<Preferences> by preferencesDataStore(name = "babyphone")

/**
 * Configuration locale : identité, appairages, réglages. Un seul document JSON, modifié atomiquement.
 * Les secrets (clés) n'y figurent pas : ils sont dans l'Android Keystore.
 */
class BabyphoneStore private constructor(private val context: Context) {

    private val key = stringPreferencesKey("config")

    val config: Flow<LocalConfig> = context.store.data.map { prefs -> decode(prefs[key]) }

    /** Configuration actuelle ; au premier lancement, l'identité est créée et enregistrée. */
    suspend fun current(): LocalConfig {
        val stored = context.store.data.first()[key]
        return if (stored == null) update { it } else decode(stored)
    }

    suspend fun update(transform: (LocalConfig) -> LocalConfig): LocalConfig {
        var result: LocalConfig? = null
        context.store.edit { prefs ->
            val next = transform(decode(prefs[key]))
            prefs[key] = json.encodeToString(LocalConfig.serializer(), next)
            result = next
        }
        return requireNotNull(result)
    }

    /** Ajoute ou remplace un appareil appairé (même identifiant). */
    suspend fun upsert(device: PairedDevice) = update { cfg ->
        cfg.copy(paired = cfg.paired.filterNot { it.id == device.id } + device)
    }

    /**
     * Nom d'un appareil appairé, tel qu'il se nomme lui-même (il l'envoie à chaque connexion).
     * Rien ne change si l'appareil est inconnu, le nom vide ou identique.
     */
    suspend fun rename(deviceId: String, name: String?) {
        val clean = DeviceNames.clean(name) ?: return
        if (current().device(deviceId)?.name == clean) return
        update { cfg -> cfg.copy(paired = cfg.paired.map { if (it.id == deviceId) it.copy(name = clean) else it }) }
    }

    /** Oublie un appareil : il ne pourra plus se connecter, sa clé de lien est détruite. */
    suspend fun forget(deviceId: String) {
        update { cfg -> cfg.copy(paired = cfg.paired.filterNot { it.id == deviceId }) }
        AndroidLinkKeyStore.delete(deviceId)
    }

    /** Famille du téléphone bébé, créée au besoin. */
    suspend fun ensureFamily(): String =
        current().familyId ?: update { it.copy(familyId = it.familyId ?: Secrets.randomId()) }.familyId!!

    private fun decode(text: String?): LocalConfig =
        text?.let { runCatching { json.decodeFromString(LocalConfig.serializer(), it) }.getOrNull() }
            ?.let { if (it.configVersion < LocalConfig.CURRENT_VERSION) it.migrated() else it }
            ?: initial

    private val initial: LocalConfig by lazy { defaultConfig(Build.MODEL ?: "Android") }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        @Volatile
        private var instance: BabyphoneStore? = null

        fun get(context: Context): BabyphoneStore =
            instance ?: synchronized(this) { instance ?: BabyphoneStore(context.applicationContext).also { instance = it } }

        /**
         * Configuration du premier lancement. L'identifiant est déterministe tant que rien n'est
         * enregistré : il est figé dès la première écriture.
         */
        internal fun defaultConfig(model: String): LocalConfig =
            LocalConfig(configVersion = LocalConfig.CURRENT_VERSION, deviceId = Secrets.randomId(), deviceName = model.take(40))
    }
}
