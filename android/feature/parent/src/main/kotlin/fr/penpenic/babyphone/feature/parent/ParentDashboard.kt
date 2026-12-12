package fr.penpenic.babyphone.feature.parent

import android.Manifest
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import fr.penpenic.babyphone.core.network.BabyStatus
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.Button
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.penpenic.babyphone.core.data.BackgroundAccess
import fr.penpenic.babyphone.core.data.ListenMode
import fr.penpenic.babyphone.core.ui.LevelMeter
import fr.penpenic.babyphone.core.ui.SoundLevel
import fr.penpenic.babyphone.core.media.Soundscape
import fr.penpenic.babyphone.core.network.AlertPayload
import fr.penpenic.babyphone.core.network.CommandPayload
import fr.penpenic.babyphone.core.network.Transport
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun ListeningDashboard(snapshot: ListenSnapshot) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    var unrestricted by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        ParentListenState.setDashboardVisible(true)
        unrestricted = BackgroundAccess.isUnrestricted(context)
        onPauseOrDispose { ParentListenState.setDashboardVisible(false) }
    }

    var nightMode by remember { mutableStateOf(false) }
    StatusCard(snapshot, now)

    val connected = snapshot.status == ListenStatus.LISTENING || snapshot.status == ListenStatus.WATCHING
    if (connected) {
        NoiseCard(now)
        OutlinedButton(onClick = { nightMode = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.parent_night_mode)) }
    }
    if (!unrestricted) BackgroundCard()
    if (nightMode) NightModeOverlay(snapshot, now) { nightMode = false }

    val video = snapshot.video
    val egl = ParentListenState.eglBase
    if (video != null && egl != null) BabyVideo(video, egl, Modifier.fillMaxWidth().aspectRatio(4f / 3f))

    if (connected) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (snapshot.mode == ListenMode.ALERTS_ONLY) {
                    ToggleRow(stringResource(R.string.parent_listen_now), snapshot.listenNow) { ParentListenState.request(ParentRequest.ListenNow(it)) }
                }
                ToggleRow(stringResource(R.string.parent_video), snapshot.videoRequested) { ParentListenState.request(ParentRequest.Video(it)) }
                if (snapshot.videoRequested && snapshot.baby?.camera == false && snapshot.video == null) {
                    Text(stringResource(R.string.parent_video_waiting), style = MaterialTheme.typography.bodySmall)
                }
                if (snapshot.status == ListenStatus.LISTENING) {
                    TalkButton(snapshot.talking)
                    Text(stringResource(R.string.parent_talk_hint), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        BabyControls(snapshot)
    }

    JournalCard(snapshot.babyId, now)
    Metrics(snapshot, now)
    OutlinedButton(onClick = { ParentListenService.stop(context) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.parent_stop)) }
}

/** Indicateur de bruit de la chambre, en direct, même sans écouter le son. */
@Composable
private fun NoiseCard(now: Long) {
    val level by ParentListenState.level.collectAsStateWithLifecycle()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.parent_noise_title), style = MaterialTheme.typography.titleMedium)
            if (level.isStale(now)) {
                Text(stringResource(R.string.parent_noise_waiting), style = MaterialTheme.typography.bodySmall)
            } else {
                LevelMeter(level, stringResource(R.string.parent_noise_title))
                Text(
                    stringResource(
                        when (level.loudness) {
                            SoundLevel.Loudness.QUIET -> R.string.parent_noise_quiet
                            SoundLevel.Loudness.SOFT -> R.string.parent_noise_soft
                            SoundLevel.Loudness.NOISE -> R.string.parent_noise_noise
                            SoundLevel.Loudness.LOUD -> R.string.parent_noise_loud
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(stringResource(R.string.parent_noise_legend), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun BackgroundCard() {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.parent_background_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.parent_background_text), style = MaterialTheme.typography.bodySmall)
            Button(onClick = { BackgroundAccess.request(context) }) { Text(stringResource(R.string.parent_background_button)) }
        }
    }
}

@Composable
private fun StatusCard(snapshot: ListenSnapshot, now: Long) {
    val statusText = when (snapshot.status) {
        ListenStatus.CONNECTING -> stringResource(R.string.parent_status_connecting)
        ListenStatus.WATCHING -> stringResource(R.string.parent_status_watching)
        ListenStatus.LISTENING -> stringResource(R.string.parent_status_listening)
        ListenStatus.RECONNECTING -> stringResource(R.string.parent_status_reconnecting)
        ListenStatus.UNREACHABLE -> stringResource(R.string.parent_status_unreachable)
        ListenStatus.IDLE -> ""
    }
    val alarming = snapshot.status == ListenStatus.UNREACHABLE
    val recent = snapshot.lastAlert?.takeIf { now - it.at < 60_000 }
    val crying = recent?.kind == AlertPayload.KIND_CRY
    val connected = snapshot.status == ListenStatus.LISTENING || snapshot.status == ListenStatus.WATCHING
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = when {
            alarming -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            recent != null -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
            else -> CardDefaults.cardColors()
        },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(snapshot.babyName.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            Text(statusText, style = MaterialTheme.typography.headlineSmall)
            if (recent != null) {
                Text(stringResource(alertNowText(recent.kind)), style = MaterialTheme.typography.titleMedium)
            } else if (connected) {
                val since = snapshot.lastAlert?.at ?: snapshot.startedAtMillis
                since?.let { Text(stringResource(R.string.parent_calm_since, formatDuration(now - it)), style = MaterialTheme.typography.bodyMedium) }
            }
            snapshot.baby?.let { baby -> roomText(baby)?.let { Text(it, style = MaterialTheme.typography.bodySmall) } }
            snapshot.transport?.let { transport ->
                Text(
                    when {
                        transport == Transport.LOCAL -> stringResource(R.string.parent_path_local)
                        snapshot.relayed -> stringResource(R.string.parent_path_relay)
                        else -> stringResource(R.string.parent_path_remote)
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Appui maintenu : le micro du parent ne s'ouvre que pendant l'appui, et le son de la chambre est coupé. */
@Composable
private fun TalkButton(talking: Boolean) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasPermission(context, Manifest.permission.RECORD_AUDIO)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LifecycleResumeEffect(Unit) {
        onPauseOrDispose { ParentListenState.request(ParentRequest.Talk(false)) }
    }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = if (talking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().height(56.dp).pointerInput(granted) {
            detectTapGestures(
                onPress = {
                    if (!granted) {
                        launcher.launch(Manifest.permission.RECORD_AUDIO)
                        return@detectTapGestures
                    }
                    ParentListenState.request(ParentRequest.Talk(true))
                    tryAwaitRelease()
                    ParentListenState.request(ParentRequest.Talk(false))
                },
            )
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                stringResource(if (talking) R.string.parent_talking else R.string.parent_hold_to_talk),
                color = if (talking) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun BabyControls(snapshot: ListenSnapshot) {
    val baby = snapshot.baby ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleRow(stringResource(R.string.parent_night_light), baby.nightLight) { on ->
                ParentListenState.request(ParentRequest.Command(CommandPayload(CommandPayload.NIGHT_LIGHT, on = on, color = "WARM", brightness = 0.25)))
            }
            if (!baby.screenVisible) Text(stringResource(R.string.parent_night_light_hidden), style = MaterialTheme.typography.bodySmall)

            Text(stringResource(R.string.parent_lullaby), style = MaterialTheme.typography.bodyMedium)
            val playing = Soundscape.fromName(baby.lullaby)
            playing?.let {
                val until = baby.lullabyEndsAtMillis?.let { at -> DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at)) }.orEmpty()
                Text(stringResource(R.string.parent_lullaby_playing, it.label, until), color = MaterialTheme.colorScheme.primary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Soundscape.PINK_NOISE, Soundscape.OCEAN, Soundscape.HEARTBEAT).forEach { scape ->
                    FilterChip(
                        selected = playing == scape,
                        onClick = { ParentListenState.request(ParentRequest.Command(CommandPayload(CommandPayload.LULLABY, scape = scape.name, minutes = 30, volume = 0.5))) },
                        label = { Text(scape.label) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Soundscape.CLAIR_DE_LUNE, Soundscape.BRAHMS).forEach { scape ->
                    FilterChip(
                        selected = playing == scape,
                        onClick = { ParentListenState.request(ParentRequest.Command(CommandPayload(CommandPayload.LULLABY, scape = scape.name, minutes = 15, volume = 0.5))) },
                        label = { Text(scape.label) },
                    )
                }
                if (playing != null) {
                    FilterChip(
                        selected = false,
                        onClick = { ParentListenState.request(ParentRequest.Command(CommandPayload(CommandPayload.LULLABY, scape = null))) },
                        label = { Text(stringResource(R.string.parent_stop_sound)) },
                    )
                }
            }
            if (baby.detectionPaused) Text(stringResource(R.string.parent_detection_paused), style = MaterialTheme.typography.bodySmall)

            ToggleRow(stringResource(R.string.parent_motion), baby.motion) { on ->
                ParentListenState.request(ParentRequest.Command(CommandPayload(CommandPayload.MOTION, on = on)))
            }
            if (baby.motion) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("LOW" to R.string.parent_sensitivity_low, "MEDIUM" to R.string.parent_sensitivity_medium, "HIGH" to R.string.parent_sensitivity_high).forEach { (level, label) ->
                        FilterChip(
                            selected = baby.motionSensitivity == level,
                            onClick = { ParentListenState.request(ParentRequest.Command(CommandPayload(CommandPayload.MOTION, on = true, level = level))) },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
            } else {
                Text(stringResource(R.string.parent_motion_hint), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun alertNowText(kind: String): Int = when (kind) {
    AlertPayload.KIND_CRY -> R.string.parent_crying_now
    AlertPayload.KIND_MOTION -> R.string.parent_motion_now
    else -> R.string.parent_noise_now
}

/** « Chambre : pénombre (12 lx) · 21,5 °C », selon les capteurs du téléphone bébé. */
@Composable
private fun roomText(baby: BabyStatus): String? {
    val parts = buildList {
        baby.lightLux?.let { lux ->
            val label = stringResource(
                when {
                    lux < 5 -> R.string.parent_room_dark
                    lux < 50 -> R.string.parent_room_dim
                    lux < 300 -> R.string.parent_room_lit
                    else -> R.string.parent_room_bright
                },
            )
            add("$label ($lux lx)")
        }
        baby.temperatureC?.let { add(String.format(Locale.FRANCE, "%.1f °C", it)) }
    }
    return if (parts.isEmpty()) null else stringResource(R.string.parent_room, parts.joinToString(" · "))
}

/**
 * Mode nuit : écran noir, luminosité minimale, l'essentiel seulement (état, calme ou alerte, niveau sonore).
 * L'écran reste allumé ; un appui revient au tableau de bord.
 */
@Composable
private fun NightModeOverlay(snapshot: ListenSnapshot, now: Long, onExit: () -> Unit) {
    Dialog(onDismissRequest = onExit, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            view.keepScreenOn = true
            window?.let { w -> w.attributes = w.attributes.also { it.screenBrightness = 0.01f } }
            onDispose { view.keepScreenOn = false }
        }
        val level by ParentListenState.level.collectAsStateWithLifecycle()
        val dim = Color.White.copy(alpha = 0.4f)
        val amber = Color(0xFFFFB86B)
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onExit), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(snapshot.babyName.orEmpty(), color = dim, style = MaterialTheme.typography.titleMedium)
                val recent = snapshot.lastAlert?.takeIf { now - it.at < 60_000 }
                when {
                    snapshot.status == ListenStatus.UNREACHABLE || snapshot.status == ListenStatus.RECONNECTING ->
                        Text(stringResource(R.string.parent_status_reconnecting), color = Color(0xFFFF8A80), style = MaterialTheme.typography.headlineSmall)
                    recent != null -> Text(stringResource(alertNowText(recent.kind)), color = amber, style = MaterialTheme.typography.headlineSmall)
                    else -> {
                        val since = snapshot.lastAlert?.at ?: snapshot.startedAtMillis
                        Text(since?.let { stringResource(R.string.parent_calm_since, formatDuration(now - it)) }.orEmpty(), color = dim, style = MaterialTheme.typography.headlineSmall)
                    }
                }
                if (!level.isStale(now)) {
                    LevelMeter(level, stringResource(R.string.parent_noise_title), showHistory = false, calm = dim, alert = amber.copy(alpha = 0.7f), track = Color.White.copy(alpha = 0.08f), marker = dim)
                }
                Text(stringResource(R.string.parent_night_mode_exit), color = Color.White.copy(alpha = 0.25f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Metrics(snapshot: ListenSnapshot, now: Long) {
    val dash = "—"
    val baby = snapshot.baby
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Metric(stringResource(R.string.parent_metric_duration), snapshot.startedAtMillis?.let { formatDuration(now - it) } ?: dash)
        Metric(stringResource(R.string.parent_metric_latency), snapshot.latencyMs?.let { "$it ms" } ?: dash)
        Metric(stringResource(R.string.parent_metric_loss), snapshot.lossPercent?.let { String.format(Locale.FRANCE, "%.1f %%", it) } ?: dash)
        Metric(stringResource(R.string.parent_metric_interruptions), snapshot.interruptions.toString())
        Metric(
            stringResource(R.string.parent_metric_battery),
            baby?.battery?.let { level -> "$level %" + if (baby.charging == true) " · " + stringResource(R.string.parent_charging) else "" } ?: dash,
        )
        Metric(
            stringResource(R.string.parent_metric_alert),
            snapshot.lastAlert?.let {
                val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it.at))
                stringResource(
                    when (it.kind) {
                        AlertPayload.KIND_CRY -> R.string.parent_alert_kind_cry
                        AlertPayload.KIND_MOTION -> R.string.parent_alert_kind_motion
                        else -> R.string.parent_alert_kind_noise
                    },
                    time,
                )
            } ?: dash,
        )
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Image de la chambre, affichée avec le contexte OpenGL du moteur WebRTC ; bouton photo en option. */
@Composable
internal fun BabyVideo(track: VideoTrack, eglBase: EglBase, modifier: Modifier = Modifier, photo: Boolean = true) {
    val context = LocalContext.current
    var renderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    Box(modifier) {
        AndroidView(
            factory = { ctx ->
                SurfaceViewRenderer(ctx).apply {
                    init(eglBase.eglBaseContext, null)
                    setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                    renderer = this
                }
            },
            onRelease = { it.release() },
            modifier = Modifier.fillMaxSize(),
        )
        if (photo) {
            FilledTonalButton(
                onClick = {
                    val view = renderer ?: return@FilledTonalButton
                    // Appelé une seule fois, sur le fil de rendu, avec l'image affichée.
                    view.addFrameListener({ bitmap ->
                        val saved = PhotoSaver.save(context, bitmap)
                        view.post { Toast.makeText(context, if (saved) R.string.parent_photo_saved else R.string.parent_photo_failed, Toast.LENGTH_SHORT).show() }
                    }, 1f)
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
            ) { Text(stringResource(R.string.parent_photo)) }
        }
    }
    DisposableEffect(track, renderer) {
        val sink = renderer
        sink?.let { track.addSink(it) }
        onDispose { sink?.let { val _ = runCatching { track.removeSink(it) } } }
    }
}

/** Contenu de la fenêtre « image dans l'image » : la vidéo seule, ou l'état si la vidéo est coupée. */
@Composable
fun ParentPictureInPicture() {
    val snapshot by ParentListenState.snapshot.collectAsStateWithLifecycle()
    val video = snapshot.video
    val egl = ParentListenState.eglBase
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (video != null && egl != null) {
            BabyVideo(video, egl, modifier = Modifier.fillMaxSize(), photo = false)
        } else {
            Text(snapshot.babyName.orEmpty(), color = Color.White)
        }
    }
}

/** La vidéo est affichée : l'application peut passer en image dans l'image quand on la quitte. */
fun parentVideoActive(): Boolean = ParentListenState.snapshot.value.video != null

/** Suit l'affichage de la vidéo, pour activer ou couper l'entrée automatique en image dans l'image. */
fun parentVideoChanges(): Flow<Boolean> = ParentListenState.snapshot.map { it.video != null }.distinctUntilChanged()
