package fr.penpenic.babyphone.feature.baby

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.penpenic.babyphone.core.media.Soundscape
import java.text.DateFormat
import java.util.Date

@Composable
internal fun NightLightControls(state: BabySnapshot) {
    val context = LocalContext.current
    var color by rememberSaveable { mutableStateOf(NightLightColor.WARM) }
    var brightness by rememberSaveable { mutableFloatStateOf(0.3f) }
    Section(stringResource(R.string.baby_night_light)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NightLightColor.entries.forEach { c ->
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(Color(c.argb))
                        .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        .clickable { color = c },
                )
            }
        }
        Text(stringResource(R.string.baby_brightness), style = MaterialTheme.typography.bodySmall)
        val brightnessSlider = rememberSliderState(brightness, 0, 0.02f..1f)
        Slider(state = brightnessSlider, onValueChange = { brightnessSlider.value = it; brightness = it })
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { BabyMonitorService.nightLight(context, true, color, brightness.toDouble()) }) { Text(stringResource(R.string.baby_turn_on)) }
            if (state.nightLight != null) {
                OutlinedButton(onClick = { BabyMonitorService.nightLight(context, false, color, 0.0) }) { Text(stringResource(R.string.baby_turn_off)) }
            }
        }
    }
}

@Composable
internal fun LullabyControls(state: BabySnapshot) {
    val context = LocalContext.current
    var scape by rememberSaveable { mutableStateOf(Soundscape.PINK_NOISE) }
    var minutes by rememberSaveable { mutableIntStateOf(30) }
    var volume by rememberSaveable { mutableFloatStateOf(0.5f) }
    Section(stringResource(R.string.baby_lullaby)) {
        state.lullaby?.let { playing ->
            val until = state.lullabyEndsAtMillis?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }.orEmpty()
            Text(stringResource(R.string.baby_lullaby_playing, playing.label, until), color = MaterialTheme.colorScheme.primary)
        }
        Soundscape.entries.forEach { s ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = s == scape, onClick = { scape = s }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = s == scape, onClick = { scape = s })
                Text(s.label)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(15, 30, 60, 120).forEach { m ->
                FilterChip(selected = m == minutes, onClick = { minutes = m }, label = { Text(stringResource(R.string.baby_minutes, m)) })
            }
        }
        Text(stringResource(R.string.baby_volume), style = MaterialTheme.typography.bodySmall)
        val volumeSlider = rememberSliderState(volume, 0, 0.05f..1f)
        Slider(state = volumeSlider, onValueChange = { volumeSlider.value = it; volume = it })
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { BabyMonitorService.lullaby(context, scape, minutes, volume.toDouble()) }) { Text(stringResource(R.string.baby_play)) }
            if (state.lullaby != null) {
                OutlinedButton(onClick = { BabyMonitorService.lullaby(context, null, 0, 0.0) }) { Text(stringResource(R.string.baby_turn_off)) }
            }
        }
    }
}
