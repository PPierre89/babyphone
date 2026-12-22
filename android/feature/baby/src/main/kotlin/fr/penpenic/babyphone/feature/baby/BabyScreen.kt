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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.data.BackgroundAccess
import fr.penpenic.babyphone.core.detection.SoundKind
import fr.penpenic.babyphone.core.ui.Aide
import fr.penpenic.babyphone.core.ui.BabyphoneIcons
import fr.penpenic.babyphone.core.ui.Bandeau
import fr.penpenic.babyphone.core.ui.BoutonDanger
import fr.penpenic.babyphone.core.ui.BoutonIcone
import fr.penpenic.babyphone.core.ui.BoutonPrincipal
import fr.penpenic.babyphone.core.ui.BoutonTonal
import fr.penpenic.babyphone.core.ui.Carte
import fr.penpenic.babyphone.core.ui.Confirmation
import fr.penpenic.babyphone.core.ui.EnTete
import fr.penpenic.babyphone.core.ui.LevelMeter
import fr.penpenic.babyphone.core.ui.Sceau
import fr.penpenic.babyphone.core.ui.SigneLumineux
import fr.penpenic.babyphone.core.ui.SoundLevel
import fr.penpenic.babyphone.core.ui.Ton
import fr.penpenic.babyphone.core.ui.theme.Babyphone
import fr.penpenic.babyphone.core.ui.theme.BabyphoneTextStyles
import fr.penpenic.babyphone.feature.pairing.QrCodeImage
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/**
 * Écran du téléphone bébé, toujours en thème Nuit : il vit dans la chambre.
 * L'ordre : l'état (le signe dans sa lueur), le niveau de bruit, ce qui demande attention, les gestes, les réglages.
 */
@Composable
fun BabyScreen(onChangeRole: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by BabyMonitorState.snapshot.collectAsStateWithLifecycle()
    val level by BabyMonitorState.level.collectAsStateWithLifecycle()
    val store = remember { BabyphoneStore.get(context) }
    val config by store.config.collectAsStateWithLifecycle(initialValue = null)
    var micDenied by remember { mutableStateOf(false) }
    var unrestricted by remember { mutableStateOf(true) }
    var confirmStop by remember { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        BabyMonitorState.setScreenVisible(true)
        unrestricted = BackgroundAccess.isUnrestricted(context)
        onPauseOrDispose { BabyMonitorState.setScreenVisible(false) }
    }

    // Écran de veille : après un moment sans toucher l'écran, tout passe au noir, luminosité minimale.
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var dimmed by remember { mutableStateOf(false) }
    val dialogOpen = state.pairing != null || state.pairedParentName != null || state.pairingError != null
    LaunchedEffect(state.running, lastTouch, dialogOpen) {
        dimmed = false
        if (!state.running || dialogOpen) return@LaunchedEffect
        delay(DIM_AFTER_MS)
        dimmed = true
    }
    val nightLight = state.nightLight
    WindowEffects(
        keepScreenOn = state.running || nightLight != null,
        brightness = when {
            nightLight != null -> nightLight.brightness
            dimmed -> DIMMED_BRIGHTNESS
            else -> null
        },
    )

    val permissions = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        micDenied = result[Manifest.permission.RECORD_AUDIO] != true
        if (!micDenied) {
            BabyMonitorService.start(context)
            if (!BackgroundAccess.isUnrestricted(context)) BackgroundAccess.request(context)
        }
    }

    Box(
        modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    lastTouch = System.currentTimeMillis()
                }
            }
        },
    ) {
        if (settingsOpen) {
            BabySettingsPage(state, onBack = { settingsOpen = false }, onChangeRole = onChangeRole)
        } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            val roomName = config?.deviceName?.ifBlank { null }
            EnTete(
                titre = roomName ?: stringResource(R.string.baby_title),
                surtitre = if (roomName != null) stringResource(R.string.baby_title) else null,
                actions = { BoutonIcone(BabyphoneIcons.Reglages, stringResource(R.string.baby_settings), { settingsOpen = true }) },
            )
            Column(
                Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // Un parent déjà à l'écoute prouve un appairage, même si la config n'est pas encore relue.
                val noParent = config?.parents?.isEmpty() == true && state.localListeners + state.remoteListeners == 0
                if (state.running) {
                    MonitorHero(state)
                    if (noParent) {
                        Bandeau(
                            titre = stringResource(R.string.baby_no_parent_title),
                            texte = stringResource(R.string.baby_no_parent_text),
                            icone = BabyphoneIcons.Appairer,
                            ton = Ton.INFO,
                        )
                    }
                    MonitorLevel(state, level)
                    if (!unrestricted) {
                        Bandeau(
                            titre = stringResource(R.string.baby_background_title),
                            texte = stringResource(R.string.baby_background_text),
                            action = stringResource(R.string.baby_background_button),
                            onAction = { BackgroundAccess.request(context) },
                        )
                    }
                    // Tant qu'aucun parent n'est appairé, c'est l'action à faire. Sinon, l'ajout passe dans les Réglages.
                    if (noParent) {
                        BoutonPrincipal(stringResource(R.string.baby_pair_button), { BabyMonitorService.startPairing(context) }, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Appairer)
                    }
                    BoutonDanger(stringResource(R.string.baby_stop), { confirmStop = true }, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Arret)
                    Aide(stringResource(R.string.baby_screen_on_hint))
                    NightLightControls(state)
                    LullabyControls(state)
                } else {
                    IdleHero()
                    if (noParent) {
                        FirstSteps()
                        // Ajouter un parent ne demande pas de démarrer la surveillance.
                        BoutonTonal(stringResource(R.string.baby_pair_button), { BabyMonitorService.startPairing(context) }, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Appairer)
                    }
                    BoutonPrincipal(
                        stringResource(R.string.baby_start),
                        onClick = { launcher.launch(permissions) },
                        modifier = Modifier.fillMaxWidth().shadow(24.dp, CircleShape, ambientColor = Babyphone.colors.ambre, spotColor = Babyphone.colors.ambre),
                        icone = BabyphoneIcons.Ecoute,
                    )
                    if (micDenied) Bandeau(titre = stringResource(R.string.baby_mic_denied), icone = BabyphoneIcons.Micro)
                }
            }
        }

        when {
            nightLight != null -> NightLightOverlay(nightLight)
            dimmed -> DimmedOverlay(state, level) { dimmed = false }
        }
    }

    if (dialogOpen) PairingDialog(state)
    // Le téléphone bébé est à portée de l'enfant : l'arrêt se confirme.
    if (confirmStop) {
        Confirmation(
            titre = stringResource(R.string.baby_stop_title),
            texte = stringResource(R.string.baby_stop_text),
            action = stringResource(R.string.baby_stop_confirm),
            annuler = stringResource(R.string.baby_cancel),
            onConfirmer = {
                confirmStop = false
                BabyMonitorService.stop(context)
            },
            onAnnuler = { confirmStop = false },
        )
    }
}

/** Premier lancement : les trois étapes, dans l'ordre. */
@Composable
private fun FirstSteps() {
    Carte(titre = stringResource(R.string.baby_first_title)) {
        listOf(R.string.baby_first_step1, R.string.baby_first_step2, R.string.baby_first_step3).forEachIndexed { i, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(Babyphone.colors.ambreVoile), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = BabyphoneTextStyles.chiffres, color = Babyphone.colors.ambre)
                }
                Text(stringResource(step), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(top = 2.dp))
            }
        }
    }
}

/** Avant de démarrer : le signe, une phrase, et où poser le téléphone. */
@Composable
private fun IdleHero() {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SigneLumineux(taille = 136.dp, intensite = 0.6f)
        Text(stringResource(R.string.baby_ready), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(stringResource(R.string.baby_plug_hint), style = MaterialTheme.typography.bodyMedium, color = Babyphone.colors.encreDouce, textAlign = TextAlign.Center)
    }
}

/** Surveillance en cours : le signe dans sa lueur, qui écoute, et ce que fait la chambre. */
@Composable
private fun MonitorHero(state: BabySnapshot) {
    val colors = Babyphone.colors
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SigneLumineux()
        Text(stringResource(if (state.micLost) R.string.baby_mic_lost else R.string.baby_monitoring), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        if (state.micLost) Text(stringResource(R.string.baby_mic_lost_hint), style = MaterialTheme.typography.bodyMedium, color = colors.corail, textAlign = TextAlign.Center)
        val listeners = state.localListeners + state.remoteListeners
        Text(
            buildString {
                append(if (listeners == 0) stringResource(R.string.baby_no_listener) else pluralStringResource(R.plurals.baby_listeners, listeners, listeners))
                if (state.remoteListeners > 0) append(", ").append(stringResource(R.string.baby_remote_listeners, state.remoteListeners))
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.encreDouce,
            textAlign = TextAlign.Center,
        )
        if (state.parentTalking) EtatLigne(BabyphoneIcons.Micro, stringResource(R.string.baby_parent_talking), colors.lavande)
        if (state.cameraOn) EtatLigne(BabyphoneIcons.Camera, stringResource(R.string.baby_camera_on), colors.ambre)
        if (state.lullabyTooLoud) {
            EtatLigne(BabyphoneIcons.Berceuse, stringResource(R.string.baby_lullaby_too_loud), colors.corail)
        } else if (state.lullaby != null) {
            EtatLigne(BabyphoneIcons.Berceuse, stringResource(R.string.baby_lullaby_detecting), colors.encreDouce)
        }
    }
}

@Composable
private fun EtatLigne(icone: ImageVector, texte: String, couleur: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icone, contentDescription = null, tint = couleur, modifier = Modifier.size(18.dp))
        Text(texte, style = MaterialTheme.typography.titleSmall, color = couleur)
    }
}

/** Le niveau de bruit (l'horizon) et la dernière détection. */
@Composable
private fun MonitorLevel(state: BabySnapshot, latest: SoundLevel) {
    // Micro muet : la dernière mesure ne dit plus rien de la chambre.
    val level = if (state.micLost) SoundLevel() else latest
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LevelMeter(level, stringResource(R.string.baby_level_description))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                state.lastDetectionAtMillis?.let { at ->
                    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))
                    if (state.lastDetectionKind == SoundKind.CRY) stringResource(R.string.baby_last_cry, time) else stringResource(R.string.baby_last_noise, time)
                } ?: if (state.micLost) "" else stringResource(R.string.baby_no_trigger),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            if (state.motionOn) {
                Aide(
                    state.lastMotionAtMillis?.let { stringResource(R.string.baby_last_motion, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))) }
                        ?: stringResource(R.string.baby_motion_on),
                )
            }
        }
        if (!state.micLost) Aide(stringResource(R.string.baby_level, level.db.roundToInt(), (level.thresholdDbfs ?: 0.0).roundToInt()))
    }
}

/** Écran allumé et luminosité imposée tant que la surveillance tourne (écran au premier plan). */
@Composable
private fun WindowEffects(keepScreenOn: Boolean, brightness: Float?) {
    val view = LocalView.current
    val window = LocalActivity.current?.window
    DisposableEffect(keepScreenOn, brightness) {
        view.keepScreenOn = keepScreenOn
        window?.let { w -> w.attributes = w.attributes.also { it.screenBrightness = brightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
        onDispose {
            view.keepScreenOn = false
            window?.let { w -> w.attributes = w.attributes.also { it.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
        }
    }
}

/**
 * Veille : noir pur (pixels OLED éteints), luminosité minimale, un seul point ambre.
 * La surveillance continue ; un appui réaffiche les commandes.
 */
@Composable
private fun DimmedOverlay(state: BabySnapshot, latest: SoundLevel, wake: () -> Unit) {
    val level = if (state.micLost) SoundLevel() else latest
    val colors = Babyphone.colors
    Box(Modifier.fillMaxSize().background(colors.noirVeille).clickable(onClick = wake), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 48.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(colors.ambre.copy(alpha = 0.55f)))
            val dim = colors.encre.copy(alpha = 0.32f)
            LevelMeter(
                level = level,
                description = stringResource(R.string.baby_level_description),
                showHistory = false,
                calm = dim,
                alert = colors.ambre.copy(alpha = 0.5f),
                track = colors.encre.copy(alpha = 0.06f),
                marker = dim,
            )
            val status = when {
                state.micLost -> R.string.baby_dimmed_mic_lost
                state.lullabyTooLoud -> R.string.baby_dimmed_too_loud
                else -> R.string.baby_dimmed
            }
            Text(stringResource(status), color = if (state.micLost) colors.corail.copy(alpha = 0.7f) else dim, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            if (state.parentTalking) {
                Text(stringResource(R.string.baby_parent_talking), color = colors.lavande.copy(alpha = 0.55f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
    }
}

private const val DIM_AFTER_MS = 30_000L
private const val DIMMED_BRIGHTNESS = 0.01f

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
        title = { Text(stringResource(R.string.baby_pair_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when {
                    state.pairedParentName != null -> {
                        Sceau(stringResource(R.string.baby_pair_keys))
                        Text(stringResource(R.string.baby_pair_done, state.pairedParentName), textAlign = TextAlign.Center)
                    }
                    state.pairing != null -> {
                        Text(stringResource(R.string.baby_pair_scan), textAlign = TextAlign.Center, color = Babyphone.colors.encreDouce)
                        Box(Modifier.clip(MaterialTheme.shapes.small)) { QrCodeImage(state.pairing.toUri(), stringResource(R.string.baby_pair_title), size = 248.dp) }
                        var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
                        LaunchedEffect(state.pairing) {
                            while (true) {
                                now = System.currentTimeMillis() / 1000
                                delay(1_000)
                            }
                        }
                        Text(
                            stringResource(R.string.baby_pair_expires, (state.pairing.expiresAtEpochSec - now).coerceAtLeast(0)),
                            style = BabyphoneTextStyles.chiffres.copy(fontWeight = MaterialTheme.typography.bodyMedium.fontWeight),
                            color = Babyphone.colors.encreDouce,
                            textAlign = TextAlign.Center,
                        )
                        Sceau(stringResource(R.string.baby_pair_keys))
                    }
                    state.pairingError != null -> Bandeau(titre = state.pairingError)
                }
            }
        },
    )
}

/** Veilleuse plein écran ; un appui l'éteint. Écran allumé et luminosité : voir [WindowEffects]. */
@Composable
private fun NightLightOverlay(light: NightLight) {
    Box(
        Modifier.fillMaxSize().background(Color(light.color.argb)).clickable { BabyMonitorState.dismissNightLight() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            stringResource(R.string.baby_night_light_tap),
            color = Color.Black.copy(alpha = 0.35f),
            modifier = Modifier.padding(40.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Carte de section : surface, rayon 24, titre en Fraunces. */
@Composable
internal fun Section(title: String, icone: ImageVector? = null, content: @Composable () -> Unit) {
    Carte(titre = title, icone = icone) { content() }
}
