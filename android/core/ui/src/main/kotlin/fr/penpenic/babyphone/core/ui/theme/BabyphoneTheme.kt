package fr.penpenic.babyphone.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LocalBabyphoneColors = staticCompositionLocalOf { BabyphoneColors.Nuit }

/** Accès aux jetons de la charte : `Babyphone.colors.sauge`. */
object Babyphone {
    val colors: BabyphoneColors
        @Composable @ReadOnlyComposable get() = LocalBabyphoneColors.current
}

/** Rayons : tout ce qui se touche est rond ; les conteneurs sont des rectangles très adoucis. */
val BabyphoneShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(32.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * Thème Babyphone. « Nuit » par défaut dès que le système est sombre, et toujours sur le téléphone bébé
 * (il vit dans la chambre). Les couleurs dynamiques (Material You) sont volontairement ignorées :
 * un état doit avoir la même couleur sur tous les téléphones.
 */
@Composable
fun BabyphoneTheme(night: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (night) BabyphoneColors.Nuit else BabyphoneColors.Jour
    CompositionLocalProvider(LocalBabyphoneColors provides colors) {
        MaterialTheme(
            colorScheme = colors.toMaterial(),
            typography = BabyphoneTypography,
            shapes = BabyphoneShapes,
            content = content,
        )
    }
}

internal fun BabyphoneColors.toMaterial(): ColorScheme {
    val base = if (nuit) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = ambre,
        onPrimary = surAmbre,
        primaryContainer = ambreVoile,
        onPrimaryContainer = encre,
        inversePrimary = ambre,
        secondary = lavande,
        onSecondary = fond,
        secondaryContainer = surfaceHaute,
        onSecondaryContainer = encre,
        tertiary = corail,
        onTertiary = surCorail,
        tertiaryContainer = corailVoile,
        onTertiaryContainer = encre,
        error = corail,
        onError = surCorail,
        errorContainer = corailVoile,
        onErrorContainer = encre,
        background = fond,
        onBackground = encre,
        surface = fond,
        onSurface = encre,
        surfaceVariant = surfaceHaute,
        onSurfaceVariant = encreDouce,
        surfaceTint = Color.Transparent,
        inverseSurface = encre,
        inverseOnSurface = fond,
        outline = encreDouce,
        outlineVariant = trait,
        scrim = Color.Black,
        surfaceBright = surfaceHaute,
        surfaceDim = fond,
        surfaceContainerLowest = fond,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceHaute,
        surfaceContainerHighest = surfaceHaute,
    )
}
