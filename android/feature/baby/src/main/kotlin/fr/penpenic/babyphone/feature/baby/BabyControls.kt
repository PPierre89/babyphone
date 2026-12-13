package fr.penpenic.babyphone.feature.baby

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.penpenic.babyphone.core.media.Soundscape
import fr.penpenic.babyphone.core.ui.Aide
import fr.penpenic.babyphone.core.ui.BabyphoneIcons
import fr.penpenic.babyphone.core.ui.Bandeau
import fr.penpenic.babyphone.core.ui.BoutonDanger
import fr.penpenic.babyphone.core.ui.BoutonTonal
import fr.penpenic.babyphone.core.ui.Puces
import fr.penpenic.babyphone.core.ui.Ton
import fr.penpenic.babyphone.core.ui.theme.Babyphone
import java.text.DateFormat
import java.util.Date

@Composable
private fun brandSlider() = SliderDefaults.colors(
    thumbColor = Babyphone.colors.ambre,
    activeTrackColor = Babyphone.colors.ambre,
    inactiveTrackColor = Babyphone.colors.surfaceHaute,
)

@Composable
internal fun NightLightControls(state: BabySnapshot) {
    val context = LocalContext.current
    var color by rememberSaveable { mutableStateOf(NightLightColor.WARM) }
    var brightness by rememberSaveable { mutableFloatStateOf(0.3f) }
    Section(stringResource(R.string.baby_night_light), BabyphoneIcons.Veilleuse) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            NightLightColor.entries.forEach { c ->
                val selected = c == color
                val label = stringResource(lightLabel(c))
                Box(
                    Modifier
                        .size(48.dp)
                        .then(if (selected) Modifier.border(2.dp, Babyphone.colors.encre, CircleShape) else Modifier)
                        .padding(5.dp)
                        .clip(CircleShape)
                        .background(Color(c.argb))
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { color = c })
                        .semantics { contentDescription = label },
                )
            }
        }
        Aide(stringResource(R.string.baby_brightness))
        val brightnessSlider = rememberSliderState(brightness, 0, 0.02f..1f)
        Slider(state = brightnessSlider, colors = brandSlider(), onValueChange = { brightnessSlider.value = it; brightness = it })
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BoutonTonal(stringResource(R.string.baby_turn_on), { BabyMonitorService.nightLight(context, true, color, brightness.toDouble()) }, Modifier.weight(1f))
            if (state.nightLight != null) {
                BoutonDanger(stringResource(R.string.baby_turn_off), { BabyMonitorService.nightLight(context, false, color, 0.0) }, Modifier.weight(1f))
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
    Section(stringResource(R.string.baby_lullaby), BabyphoneIcons.Berceuse) {
        state.lullaby?.let { playing ->
            val until = state.lullabyEndsAtMillis?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }.orEmpty()
            Bandeau(titre = stringResource(R.string.baby_lullaby_playing, playing.label, until), icone = BabyphoneIcons.Berceuse, ton = Ton.INFO)
        }
        Column {
            Soundscape.entries.forEach { s ->
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).selectable(selected = s == scape, role = Role.RadioButton, onClick = { scape = s }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = s == scape,
                        onClick = null,
                        modifier = Modifier.padding(12.dp),
                        colors = RadioButtonDefaults.colors(selectedColor = Babyphone.colors.ambre, unselectedColor = Babyphone.colors.encreDouce),
                    )
                    Text(s.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Puces(listOf(15, 30, 60, 120).map { it to if (it >= 60) stringResource(R.string.baby_hours, it / 60) else stringResource(R.string.baby_minutes, it) }, minutes, { minutes = it })
        Aide(stringResource(R.string.baby_volume))
        val volumeSlider = rememberSliderState(volume, 0, 0.05f..1f)
        Slider(state = volumeSlider, colors = brandSlider(), onValueChange = { volumeSlider.value = it; volume = it })
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BoutonTonal(stringResource(R.string.baby_play), { BabyMonitorService.lullaby(context, scape, minutes, volume.toDouble()) }, Modifier.weight(1f), icone = BabyphoneIcons.Berceuse)
            if (state.lullaby != null) {
                BoutonDanger(stringResource(R.string.baby_turn_off), { BabyMonitorService.lullaby(context, null, 0, 0.0) }, Modifier.weight(1f))
            }
        }
    }
}

private fun lightLabel(color: NightLightColor): Int = when (color) {
    NightLightColor.WARM -> R.string.baby_light_warm
    NightLightColor.RED -> R.string.baby_light_red
    NightLightColor.BLUE -> R.string.baby_light_blue
    NightLightColor.GREEN -> R.string.baby_light_green
}
