package fr.penpenic.babyphone.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import fr.penpenic.babyphone.core.ui.R

/**
 * Fraunces Soft (affichage) : serif aux terminaisons arrondies, pour le mot d'état, les titres et les grands chiffres.
 * Atkinson Hyperlegible Next (texte) : chaque lettre impossible à confondre, pour lire les yeux à demi fermés.
 * Toutes deux sous licence OFL, embarquées en sous-ensembles latins (docs/design/).
 */
val Fraunces = FontFamily(
    Font(R.font.fraunces_display, FontWeight(460)),
    Font(R.font.fraunces_title, FontWeight(580)),
)

val Atkinson = FontFamily(
    Font(R.font.atkinson_regular, FontWeight.Normal),
    Font(R.font.atkinson_medium, FontWeight(560)),
    Font(R.font.atkinson_bold, FontWeight.Bold),
)

private val Affichage = FontWeight(460)
private val Titre = FontWeight(580)
private val Medium = FontWeight(560)

/** Styles propres à Babyphone, en plus de l'échelle Material. */
object BabyphoneTextStyles {
    /** Le mot d'état au centre du halo. */
    val halo = TextStyle(fontFamily = Fraunces, fontWeight = Affichage, fontSize = 52.sp, lineHeight = 56.sp, letterSpacing = (-0.01).em)

    /** Grands chiffres du journal. */
    val grandChiffre = TextStyle(fontFamily = Fraunces, fontWeight = Affichage, fontSize = 30.sp, lineHeight = 34.sp, fontFeatureSettings = "tnum")

    /** Heures, durées, pourcentages : chiffres tabulaires, qui ne dansent pas. */
    val chiffres = TextStyle(fontFamily = Atkinson, fontWeight = Medium, fontSize = 16.sp, lineHeight = 24.sp, fontFeatureSettings = "tnum")
}

val BabyphoneTypography = Typography(
    displayLarge = BabyphoneTextStyles.halo,
    displayMedium = TextStyle(fontFamily = Fraunces, fontWeight = Affichage, fontSize = 40.sp, lineHeight = 44.sp),
    displaySmall = TextStyle(fontFamily = Fraunces, fontWeight = Affichage, fontSize = 34.sp, lineHeight = 40.sp),
    headlineLarge = TextStyle(fontFamily = Fraunces, fontWeight = Titre, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.01).em),
    headlineMedium = TextStyle(fontFamily = Fraunces, fontWeight = Titre, fontSize = 26.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = Fraunces, fontWeight = Titre, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontFamily = Fraunces, fontWeight = Titre, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = Atkinson, fontWeight = Medium, fontSize = 17.sp, lineHeight = 24.sp),
    titleSmall = TextStyle(fontFamily = Atkinson, fontWeight = Medium, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Atkinson, fontWeight = FontWeight.Normal, fontSize = 18.sp, lineHeight = 27.sp),
    bodyMedium = TextStyle(fontFamily = Atkinson, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodySmall = TextStyle(fontFamily = Atkinson, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Atkinson, fontWeight = Medium, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Atkinson, fontWeight = Medium, fontSize = 13.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontFamily = Atkinson, fontWeight = Medium, fontSize = 12.sp, lineHeight = 16.sp),
)
