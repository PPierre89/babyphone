package fr.penpenic.babyphone.core.network

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Chemin emprunté par une liaison entre deux téléphones appairés. */
enum class Transport {
    /** Wi-Fi de la maison, TLS mutuel direct entre les téléphones. */
    LOCAL,

    /** Via le NAS : messages scellés de bout en bout, le serveur ne fait que relayer. */
    REMOTE,
}

/**
 * Liaison authentifiée avec un téléphone appairé. Le code des sessions (audio, alertes, commandes)
 * ne dépend pas du chemin : Wi-Fi direct ou NAS.
 */
interface PeerLink {
    /** Identifiant de l'appareil distant, garanti par la cryptographie (clé épinglée ou clé de lien). */
    val peerId: String
    val transport: Transport

    /** Messages reçus de ce pair. Un seul collecteur. Se termine à la fermeture. */
    val incoming: Flow<SignalingMessage>

    /** Passe à `true` une fois la liaison fermée, quelle qu'en soit la raison. */
    val closed: StateFlow<Boolean>

    /** Depuis combien de temps (ms) rien n'a été reçu de ce pair, battements de cœur compris. */
    fun silentForMs(): Long

    fun send(message: SignalingMessage): Boolean
    fun close()
}
