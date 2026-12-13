package fr.penpenic.babyphone.core.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Jetons de couleur de la charte Babyphone (mêmes noms que le design system, en camelCase).
 * Chaque couleur a un sens, et un seul : sauge = tout va bien, ambre = la marque et le bruit,
 * corail = il faut se lever, lavande = la voix du parent.
 */
@Immutable
data class BabyphoneColors(
    val nuit: Boolean,
    /** Fond de tous les écrans. */
    val fond: Color,
    /** Cartes posées sur le fond. */
    val surface: Color,
    /** Commandes au repos sur une carte : puces, boutons tonals, pistes. */
    val surfaceHaute: Color,
    /** Séparateurs décoratifs uniquement. */
    val trait: Color,
    /** Texte principal. */
    val encre: Color,
    /** Texte secondaire, aides, contours de commandes. */
    val encreDouce: Color,
    /** Marque, action principale, sélection ; « bruit » dans le halo. */
    val ambre: Color,
    val surAmbre: Color,
    val ambreVoile: Color,
    /** Tout va bien : calme, liaison établie, chiffré. */
    val sauge: Color,
    val saugeVoile: Color,
    /** Pleurs, injoignable, action destructive. */
    val corail: Color,
    val surCorail: Color,
    val corailVoile: Color,
    /** La voix du parent. */
    val lavande: Color,
    val lavandeVoile: Color,
) {
    /** Écran du téléphone bébé en veille et mode nuit du parent : pixels OLED éteints. */
    val noirVeille: Color get() = Color.Black

    companion object {
        val Nuit = BabyphoneColors(
            nuit = true,
            fond = Color(0xFF120F1C),
            surface = Color(0xFF1C1829),
            surfaceHaute = Color(0xFF27223A),
            trait = Color(0xFF383150),
            encre = Color(0xFFF2EADC),
            encreDouce = Color(0xFFABA3BE),
            ambre = Color(0xFFF5A65B),
            surAmbre = Color(0xFF2B1700),
            ambreVoile = Color(0xFF3A2A25),
            sauge = Color(0xFF8FD3B0),
            saugeVoile = Color(0xFF193330),
            corail = Color(0xFFFF8073),
            surCorail = Color(0xFF2E0A06),
            corailVoile = Color(0xFF3D1D27),
            lavande = Color(0xFFB9A9F5),
            lavandeVoile = Color(0xFF2A2548),
        )

        val Jour = BabyphoneColors(
            nuit = false,
            fond = Color(0xFFF2EFF6),
            surface = Color(0xFFFFFFFF),
            surfaceHaute = Color(0xFFE7E2EF),
            trait = Color(0xFFD4CCDF),
            encre = Color(0xFF1D1830),
            encreDouce = Color(0xFF5D5570),
            ambre = Color(0xFF974E0A),
            surAmbre = Color(0xFFFFFFFF),
            ambreVoile = Color(0xFFF9E5D0),
            sauge = Color(0xFF2D7452),
            saugeVoile = Color(0xFFDAF0E4),
            corail = Color(0xFFB0332A),
            surCorail = Color(0xFFFFFFFF),
            corailVoile = Color(0xFFFBDDD8),
            lavande = Color(0xFF5B47B5),
            lavandeVoile = Color(0xFFE6E0FB),
        )

        /** Couleurs de veilleuse, hors thème : la lumière réelle émise dans la chambre. */
        val VeilleuseAmbre = Color(0xFFFF9A3C)
    }
}
