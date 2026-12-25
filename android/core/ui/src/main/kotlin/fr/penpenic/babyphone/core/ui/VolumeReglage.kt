package fr.penpenic.babyphone.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import fr.penpenic.babyphone.core.ui.theme.Babyphone
import fr.penpenic.babyphone.core.ui.theme.BabyphoneTextStyles
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Volume du téléphone bébé, réglé d'ici ou de là-bas. Le son change pendant que le doigt glisse ; une fois levé, le
 * curseur se cale sur le volume que le téléphone bébé dit avoir vraiment appliqué.
 *
 * @param volume volume réel (0..1).
 */
@Composable
fun VolumeReglage(libelle: String, volume: Double, onChange: (Double) -> Unit, modifier: Modifier = Modifier, aide: String? = null) {
    val colors = Babyphone.colors
    val send by rememberUpdatedState(onChange)
    // Valeur demandée, tant que le téléphone bébé ne l'a pas confirmée.
    var asked by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val slider = rememberSliderState(volume.toFloat(), 0, 0f..1f)
    val shown = asked ?: volume.toFloat()
    LaunchedEffect(shown) { slider.value = shown }
    // Quelques envois par seconde pendant le geste, et toujours le dernier.
    LaunchedEffect(Unit) {
        snapshotFlow { asked }.filterNotNull().conflate().collect {
            send(it.toDouble())
            delay(SEND_EVERY_MS)
        }
    }
    LaunchedEffect(asked, dragging, volume) {
        val wanted = asked
        if (wanted == null || dragging) return@LaunchedEffect
        if (abs(volume - wanted) > ONE_STEP) delay(CONFIRM_MS)
        asked = null
    }
    val percent = (shown * 100).roundToInt()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(BabyphoneIcons.Volume, contentDescription = null, tint = colors.encreDouce, modifier = Modifier.size(20.dp))
            Text(libelle, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text("$percent %", style = BabyphoneTextStyles.chiffres, color = colors.encreDouce)
        }
        Slider(
            state = slider,
            modifier = Modifier.semantics {
                contentDescription = libelle
                stateDescription = "$percent %"
            },
            colors = SliderDefaults.colors(thumbColor = colors.ambre, activeTrackColor = colors.ambre, inactiveTrackColor = colors.surfaceHaute),
            onValueChange = {
                slider.value = it
                dragging = true
                asked = it
            },
            onValueChangeFinished = { dragging = false },
        )
        aide?.let { Aide(it) }
    }
}

private const val SEND_EVERY_MS = 200L
private const val CONFIRM_MS = 3_000L

/** Un demi-cran sur les téléphones à 15 crans, avec un peu de marge : le téléphone arrondit au cran le plus proche. */
private const val ONE_STEP = 0.04f
