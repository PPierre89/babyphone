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
 * L'« horizon » : le niveau de bruit de la chambre. Une jauge fine du niveau courant avec le repère du seuil,
 * puis la dernière minute en barres arrondies posées sur une ligne, le seuil d'alerte en pointillé.
 * Sous le seuil : [calm] ; au-dessus : [alert] (ambre, jamais corail : le corail est réservé au halo).
 */
@Composable
fun LevelMeter(
    level: SoundLevel,
    description: String,
    modifier: Modifier = Modifier,
    showHistory: Boolean = true,
    calm: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
    alert: Color = MaterialTheme.colorScheme.primary,
    track: Color = MaterialTheme.colorScheme.surfaceVariant,
    marker: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
) {
    val threshold = level.thresholdDbfs
    Column(modifier.semantics { contentDescription = description }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showHistory) {
            Canvas(Modifier.fillMaxWidth().height(48.dp)) {
                // Trois mesures par barre (la plus forte) : 50 barres franches plutôt qu'un trait dense.
                val bars = SoundLevel.HISTORY_POINTS / POINTS_PER_BAR
                val step = size.width / bars
                val barWidth = maxOf(1f, step - 2.dp.toPx())
                val offset = SoundLevel.HISTORY_POINTS - level.history.size
                val minHeight = 3.dp.toPx()
                for (b in 0 until bars) {
                    val db = (b * POINTS_PER_BAR until (b + 1) * POINTS_PER_BAR).mapNotNull { level.history.getOrNull(it - offset) }.maxOrNull()
                    val h = if (db == null) minHeight else maxOf(minHeight, size.height * SoundLevel.fraction(db.toDouble()))
                    val color = when {
                        db == null -> track
                        threshold != null && db >= threshold -> alert
                        else -> calm
                    }
                    drawRoundRect(color, Offset(b * step, size.height - h), Size(barWidth, h), CornerRadius(barWidth / 2))
                }
                if (threshold != null) {
                    val y = size.height * (1 - SoundLevel.fraction(threshold))
                    drawLine(marker, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val radius = CornerRadius(size.height / 2)
            drawRoundRect(track, cornerRadius = radius)
            val above = threshold != null && level.db >= threshold
            val width = size.width * SoundLevel.fraction(level.db)
            if (width > 0f) drawRoundRect(if (above) alert else calm, size = Size(maxOf(width, size.height), size.height), cornerRadius = radius)
            if (threshold != null) {
                val x = size.width * SoundLevel.fraction(threshold)
                drawLine(marker, Offset(x, -3.dp.toPx()), Offset(x, size.height + 3.dp.toPx()), strokeWidth = 2.dp.toPx())
            }
        }
    }
}

private const val POINTS_PER_BAR = 3
