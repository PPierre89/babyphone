package fr.penpenic.babyphone.core.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.penpenic.babyphone.core.ui.theme.Babyphone

/**
 * Jeu d'icônes Babyphone : grille de 24, trait de 1,8, extrémités et angles arrondis, aucun remplissage.
 * Mêmes tracés que dans la charte. À afficher avec [androidx.compose.material3.Icon], qui les teinte.
 */
object BabyphoneIcons {
    val Micro: ImageVector by lazy { icon("Micro", "M12 3.5a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0v-5a3 3 0 0 1 3-3z M6.5 11.5a5.5 5.5 0 0 0 11 0 M12 17v3.5") }
    val Camera: ImageVector by lazy { icon("Camera", "M4 7.5h10a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2z M16 11l5-3v8l-5-3") }
    val Veilleuse: ImageVector by lazy { icon("Veilleuse", "M14.5 4.2a7.5 7.5 0 1 0 5.3 11.5A6.5 6.5 0 0 1 14.5 4.2z") }
    val Berceuse: ImageVector by lazy { icon("Berceuse", "M9 18.5a2.5 2.5 0 1 1-5 0a2.5 2.5 0 0 1 5 0z M9 18.5V6l10-2v12 M19 16a2.5 2.5 0 1 1-5 0a2.5 2.5 0 0 1 5 0z") }
    val Volume: ImageVector by lazy { icon("Volume", "M4 10v4h3.5l4.5 3.8V6.2L7.5 10z M15.5 9.2a4 4 0 0 1 0 5.6 M18.2 6.8a7.4 7.4 0 0 1 0 10.4") }
    val Cadenas: ImageVector by lazy { icon("Cadenas", "M6.5 10.5h11a1.5 1.5 0 0 1 1.5 1.5v7a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 19v-7a1.5 1.5 0 0 1 1.5-1.5z M8.5 10.5V8a3.5 3.5 0 0 1 7 0v2.5") }
    val Reglages: ImageVector by lazy { icon("Reglages", "M4 7h8 M18 7h2 M4 17h2 M12 17h8 M12 7a3 3 0 1 0 6 0a3 3 0 1 0-6 0z M6 17a3 3 0 1 0 6 0a3 3 0 1 0-6 0z") }
    val Journal: ImageVector by lazy { icon("Journal", "M7 4.5h10a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z M9 9h6 M9 13h6 M9 17h3") }
    val Appairer: ImageVector by lazy { icon("Appairer", "M4 4h6v6H4z M14 4h6v6h-6z M4 14h6v6H4z M14 14h2v2h-2z M18 18h2v2h-2z M18 14h2 M14 18h2") }
    val Wifi: ImageVector by lazy { icon("Wifi", "M2.5 9a14 14 0 0 1 19 0 M5.5 12.3a9.5 9.5 0 0 1 13 0 M8.6 15.6a5 5 0 0 1 6.8 0 M12 19h.01") }
    val Nas: ImageVector by lazy { icon("Nas", "M6 4.5h12a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5H6A1.5 1.5 0 0 1 4.5 9V6A1.5 1.5 0 0 1 6 4.5z M6 13.5h12a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5H6A1.5 1.5 0 0 1 4.5 18v-3A1.5 1.5 0 0 1 6 13.5z M8 7.5h.01 M8 16.5h.01") }
    val Batterie: ImageVector by lazy { icon("Batterie", "M4.5 8h12a1.5 1.5 0 0 1 1.5 1.5v5a1.5 1.5 0 0 1-1.5 1.5h-12A1.5 1.5 0 0 1 3 14.5v-5A1.5 1.5 0 0 1 4.5 8z M21 10.5v3 M6.5 11v2") }
    val Mouvement: ImageVector by lazy { icon("Mouvement", "M3 12c1.5-3 3-3 4.5 0s3 3 4.5 0 3-3 4.5 0 3 3 4.5 0") }
    val Temperature: ImageVector by lazy { icon("Temperature", "M10 13.5V5a2 2 0 0 1 4 0v8.5a4 4 0 1 1-4 0z M12 9v6") }
    val Photo: ImageVector by lazy { icon("Photo", "M4.5 7.5h3l1.5-2h6l1.5 2h3A1.5 1.5 0 0 1 21 9v9a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 18V9a1.5 1.5 0 0 1 1.5-1.5z M12 16.5a3.5 3.5 0 1 0 0-7a3.5 3.5 0 0 0 0 7z") }
    val Arret: ImageVector by lazy { icon("Arret", "M8.5 6h7A2.5 2.5 0 0 1 18 8.5v7a2.5 2.5 0 0 1-2.5 2.5h-7A2.5 2.5 0 0 1 6 15.5v-7A2.5 2.5 0 0 1 8.5 6z") }
    val Ecoute: ImageVector by lazy { icon("Ecoute", "M4 15v-3a8 8 0 0 1 16 0v3 M4 15a2 2 0 0 1 2-2h1v6H6a2 2 0 0 1-2-2z M20 15a2 2 0 0 0-2-2h-1v6h1a2 2 0 0 0 2-2z") }
    val Cloche: ImageVector by lazy { icon("Cloche", "M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 2h-15z M10 20.5a2 2 0 0 0 4 0") }
    val Report: ImageVector by lazy { icon("Report", "M12 5.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 0 0 0-15z M12 9v4l2.8 1.8 M4 6.2L7 3.7 M20 6.2l-3-2.5") }
    val Plus: ImageVector by lazy { icon("Plus", "M12 5v14 M5 12h14") }
    val Retour: ImageVector by lazy { icon("Retour", "M15 5l-7 7 7 7") }
    val Alerte: ImageVector by lazy { icon("Alerte", "M10.3 4.9a2 2 0 0 1 3.4 0l7 12.1A2 2 0 0 1 19 20H5a2 2 0 0 1-1.7-3z M12 10v4 M12 17h.01") }
    val Echanger: ImageVector by lazy { icon("Echanger", "M7 7h12l-3-3 M17 17H5l3 3") }
    val ModeNuit: ImageVector by lazy { icon("ModeNuit", "M3.5 11c2.3 2.9 5.1 4.3 8.5 4.3s6.2-1.4 8.5-4.3 M6.6 14.2l-1.4 2 M12 15.3v2.5 M17.4 14.2l1.4 2") }
    val Telephone: ImageVector by lazy { icon("Telephone", "M8 3h8a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M11 18h2") }
    val Lumiere: ImageVector by lazy { icon("Lumiere", "M12 3v2 M12 19v2 M3 12h2 M19 12h2 M5.6 5.6l1.4 1.4 M17 17l1.4 1.4 M5.6 18.4L7 17 M17 7l1.4-1.4 M12 8a4 4 0 1 0 0 8a4 4 0 0 0 0-8z") }

    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(path),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
}

/** Tracé du croissant de la lune-berceau (grille 48, cadrée sur 8..40 × 4..38). */
private const val CRESCENT = "M11.888,14.538A13.5,13.5 0 1 0 36.112,14.538A12.2,12.2 0 1 1 11.888,14.538Z"

/** Le signe de Babyphone : la lune-berceau, un croissant qui porte un point de lumière ambre. */
@Composable
fun BabyphoneMark(modifier: Modifier = Modifier, size: Dp = 32.dp, crescent: Color = Babyphone.colors.encre, glow: Color = Babyphone.colors.ambre) {
    val vector = remember(crescent, glow) { markVector(crescent, glow) }
    Image(vector, contentDescription = null, modifier = modifier.size(size, size * 34f / 32f))
}

private fun markVector(crescent: Color, glow: Color): ImageVector =
    ImageVector.Builder(name = "BabyphoneMark", defaultWidth = 32.dp, defaultHeight = 34.dp, viewportWidth = 32f, viewportHeight = 34f)
        .addGroup(translationX = -8f, translationY = -4f)
        .addPath(
            pathData = addPathNodes(CRESCENT),
            fill = SolidColor(crescent),
            stroke = SolidColor(crescent),
            strokeLineWidth = 1.4f,
            strokeLineJoin = StrokeJoin.Round,
        )
        .addPath(
            pathData = addPathNodes("M24,18.3a3.9,3.9 0 1,0 0,7.8a3.9,3.9 0 1,0 0,-7.8z"),
            fill = SolidColor(glow),
        )
        .clearGroup()
        .build()
