package fr.penpenic.babyphone.core.data

/** Noms d'appareils (« Chambre de Léa », « Papa ») saisis ici ou reçus de l'autre téléphone. */
object DeviceNames {
    const val MAX_LENGTH = 40

    /** Nom affichable : sans caractères de contrôle, espaces resserrés, 40 caractères au plus ; null s'il est vide. */
    fun clean(name: String?): String? {
        // Les blancs (tabulation, retour à la ligne) deviennent des espaces avant de retirer les autres caractères de contrôle.
        val text = name?.replace(Regex("\\s+"), " ")?.filterNot { it.isISOControl() }?.trim() ?: return null
        return text.take(MAX_LENGTH).trim().ifEmpty { null }
    }
}
