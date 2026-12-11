package fr.penpenic.babyphone.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Indicateur de bruit : jauge du niveau courant avec le repère du seuil d'alerte, puis l'historique
 * de la dernière minute (une barre par mesure). Au-dessus du seuil, la couleur passe de [calm] à [alert].
 */
@Composable
fun LevelMeter(
    level: SoundLevel,
    description: String,
    modifier: Modifier = Modifier,
    showHistory: Boolean = true,
    calm: Color = MaterialTheme.colorScheme.primary,
    alert: Color = MaterialTheme.colorScheme.tertiary,
    track: Color = MaterialTheme.colorScheme.surfaceVariant,
    marker: Color = MaterialTheme.colorScheme.onSurface,
) {
    val threshold = level.thresholdDbfs
    Column(modifier.semantics { contentDescription = description }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val radius = CornerRadius(size.height / 2)
            drawRoundRect(track, cornerRadius = radius)
            val above = threshold != null && level.db >= threshold
            val width = size.width * SoundLevel.fraction(level.db)
            if (width > 0f) drawRoundRect(if (above) alert else calm, size = Size(width, size.height), cornerRadius = radius)
            if (threshold != null) {
                val x = size.width * SoundLevel.fraction(threshold)
                drawLine(marker, Offset(x, -2f), Offset(x, size.height + 2f), strokeWidth = 3f)
            }
        }
        if (showHistory) {
            Canvas(Modifier.fillMaxWidth().height(44.dp)) {
                drawRoundRect(track.copy(alpha = 0.5f), cornerRadius = CornerRadius(8f))
                val step = size.width / SoundLevel.HISTORY_POINTS
                val offset = SoundLevel.HISTORY_POINTS - level.history.size
                level.history.forEachIndexed { i, db ->
                    val h = size.height * SoundLevel.fraction(db.toDouble())
                    if (h <= 0f) return@forEachIndexed
                    val color = if (threshold != null && db >= threshold) alert else calm.copy(alpha = 0.7f)
                    drawRect(color, Offset((offset + i) * step, size.height - h), Size(maxOf(1f, step * 0.7f), h))
                }
                if (threshold != null) {
                    val y = size.height * (1 - SoundLevel.fraction(threshold))
                    drawLine(marker.copy(alpha = 0.6f), Offset(0f, y), Offset(size.width, y), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                }
            }
        }
    }
}
