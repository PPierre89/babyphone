package fr.penpenic.babyphone.feature.baby

import android.Manifest
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.penpenic.babyphone.core.detection.SoundKind
import fr.penpenic.babyphone.feature.pairing.QrCodeImage
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/** Écran du téléphone bébé. */
@Composable
fun BabyScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by BabyMonitorState.snapshot.collectAsStateWithLifecycle()
    var micDenied by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        BabyMonitorState.setScreenVisible(true)
        onPauseOrDispose { BabyMonitorState.setScreenVisible(false) }
    }

    val permissions = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        micDenied = result[Manifest.permission.RECORD_AUDIO] != true
        if (!micDenied) BabyMonitorService.start(context)
    }

    Box(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.baby_title), style = MaterialTheme.typography.headlineMedium)
            if (state.running) {
                MonitorCard(state)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { BabyMonitorService.startPairing(context) }) { Text(stringResource(R.string.baby_pair_button)) }
                    OutlinedButton(onClick = { BabyMonitorService.stop(context) }) { Text(stringResource(R.string.baby_stop)) }
                }
                NightLightControls(state)
                LullabyControls(state)
            } else {
                Text(stringResource(R.string.baby_plug_hint), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { launcher.launch(permissions) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.baby_start))
                }
                if (micDenied) Text(stringResource(R.string.baby_mic_denied), color = MaterialTheme.colorScheme.error)
            }
            BabySettings(state)
        }

        state.nightLight?.let { NightLightOverlay(it) }
    }

    if (state.pairing != null || state.pairedParentName != null || state.pairingError != null) PairingDialog(state)
}

@Composable
private fun MonitorCard(state: BabySnapshot) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.baby_monitoring), style = MaterialTheme.typography.titleMedium)
            // -60 dBFS (calme) à 0 dBFS (très fort) ramené sur 0..1
            LinearProgressIndicator(progress = { ((state.levelDbfs + 60) / 60).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.baby_level, state.levelDbfs.roundToInt()), style = MaterialTheme.typography.bodySmall)
            Text(
                state.lastDetectionAtMillis?.let { at ->
                    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))
                    if (state.lastDetectionKind == SoundKind.CRY) stringResource(R.string.baby_last_cry, time) else stringResource(R.string.baby_last_noise, time)
                } ?: stringResource(R.string.baby_no_trigger),
            )
            val listeners = state.localListeners + state.remoteListeners
            Text(
                if (listeners == 0) stringResource(R.string.baby_no_listener) else pluralStringResource(R.plurals.baby_listeners, listeners, listeners),
                style = MaterialTheme.typography.titleSmall,
            )
            if (state.remoteListeners > 0) Text(stringResource(R.string.baby_remote_listeners, state.remoteListeners), style = MaterialTheme.typography.bodySmall)
            if (state.cameraOn) Text(stringResource(R.string.baby_camera_on), color = MaterialTheme.colorScheme.primary)
            if (state.lullaby != null) Text(stringResource(R.string.baby_detection_paused), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PairingDialog(state: BabySnapshot) {
    val context = LocalContext.current
    val close = {
        BabyMonitorService.cancelPairing(context)
        BabyMonitorState.update { it.copy(pairing = null, pairedParentName = null, pairingError = null) }
    }
    AlertDialog(
        onDismissRequest = close,
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.baby_pair_close)) } },
        title = { Text(stringResource(R.string.baby_pair_title)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    state.pairedParentName != null -> Text(stringResource(R.string.baby_pair_done, state.pairedParentName), textAlign = TextAlign.Center)
                    state.pairing != null -> {
                        Text(stringResource(R.string.baby_pair_scan), textAlign = TextAlign.Center)
                        QrCodeImage(state.pairing.toUri(), stringResource(R.string.baby_pair_title))
                        var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
                        LaunchedEffect(state.pairing) {
                            while (true) {
                                now = System.currentTimeMillis() / 1000
                                delay(1_000)
                            }
                        }
                        Text(stringResource(R.string.baby_pair_expires, (state.pairing.expiresAtEpochSec - now).coerceAtLeast(0)), style = MaterialTheme.typography.bodySmall)
                    }
                    state.pairingError != null -> Text(state.pairingError, color = MaterialTheme.colorScheme.error)
                }
            }
        },
    )
}

/** Veilleuse plein écran ; un appui l'éteint. L'écran reste allumé tant qu'elle est affichée. */
@Composable
private fun NightLightOverlay(light: NightLight) {
    val view = LocalView.current
    val activity = LocalActivity.current
    DisposableEffect(light) {
        view.keepScreenOn = true
        val window = activity?.window
        val previous = window?.attributes?.screenBrightness
        window?.let { w -> w.attributes = w.attributes.also { it.screenBrightness = light.brightness } }
        onDispose {
            view.keepScreenOn = false
            window?.let { w -> w.attributes = w.attributes.also { it.screenBrightness = previous ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color(light.color.argb)).clickable { BabyMonitorState.dismissNightLight() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            stringResource(R.string.baby_night_light_tap),
            color = Color.Black.copy(alpha = 0.35f),
            modifier = Modifier.padding(32.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Carte de section, couleur discrète la nuit. */
@Composable
internal fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
