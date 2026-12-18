package fr.penpenic.babyphone.feature.baby

import android.content.Context
import fr.penpenic.babyphone.core.crypto.AndroidDeviceKeyStore
import fr.penpenic.babyphone.core.data.AppInfo
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.network.remote.RemoteSignaling
import fr.penpenic.babyphone.core.network.remote.RemoteState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Résultat d'une vérification de la connexion au NAS. */
sealed interface NasCheckResult {
    data object Online : NasCheckResult
    data class Refused(val code: String) : NasCheckResult
    data class Unreachable(val reason: String) : NasCheckResult
    data object Timeout : NasCheckResult
}

/**
 * Vérifie la connexion au NAS sans démarrer la surveillance : une connexion, une réponse, et on raccroche.
 * Au premier essai, le code d'enrôlement est présenté : l'appareil est alors enrôlé, une fois pour toutes.
 * Pendant la surveillance, inutile : l'état réel est celui du service.
 */
internal object NasCheck {
    private const val TIMEOUT_MS = 20_000L

    suspend fun run(context: Context): NasCheckResult? {
        val store = BabyphoneStore.get(context)
        store.ensureFamily()
        val cfg = store.current()
        val url = cfg.serverUrl ?: return null
        val family = cfg.familyId ?: return null
        return coroutineScope {
            val signaling = RemoteSignaling(
                serverUrl = url,
                familyId = family,
                deviceId = cfg.deviceId,
                identity = AndroidDeviceKeyStore.get(context),
                scope = this,
                enrollmentToken = { cfg.enrollmentToken.takeUnless { cfg.remoteEnrolled } },
                onEnrolled = {},
                appVersion = AppInfo.version(context),
            )
            // On écoute avant de démarrer, pour ne rien manquer de la première réponse.
            val answer = async(start = CoroutineStart.UNDISPATCHED) { signaling.state.drop(1).first { it !is RemoteState.Connecting } }
            signaling.start()
            val state = withTimeoutOrNull(TIMEOUT_MS) { answer.await() }
            answer.cancel()
            signaling.stop()
            when (state) {
                is RemoteState.Online -> {
                    // Le NAS a accepté ce téléphone : il est enrôlé, le code ne servira plus.
                    if (!cfg.remoteEnrolled) store.update { it.copy(enrollmentToken = null, remoteEnrolled = true) }
                    NasCheckResult.Online
                }
                is RemoteState.Refused -> NasCheckResult.Refused(state.code)
                is RemoteState.Offline -> NasCheckResult.Unreachable(state.reason)
                RemoteState.Connecting, null -> NasCheckResult.Timeout
            }
        }
    }
}
