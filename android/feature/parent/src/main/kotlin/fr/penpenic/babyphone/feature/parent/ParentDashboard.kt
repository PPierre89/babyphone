package fr.penpenic.babyphone.feature.parent

import android.Manifest
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.penpenic.babyphone.core.data.AlertFilter
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.data.BackgroundAccess
import fr.penpenic.babyphone.core.data.ListenMode
import fr.penpenic.babyphone.core.media.Soundscape
import fr.penpenic.babyphone.core.network.AlertPayload
import fr.penpenic.babyphone.core.network.BabyStatus
import fr.penpenic.babyphone.core.network.CommandPayload
import fr.penpenic.babyphone.core.network.Transport
import fr.penpenic.babyphone.core.ui.ActionRonde
import fr.penpenic.babyphone.core.ui.Aide
import fr.penpenic.babyphone.core.ui.BabyphoneIcons
import fr.penpenic.babyphone.core.ui.Bandeau
import fr.penpenic.babyphone.core.ui.BoutonDanger
import fr.penpenic.babyphone.core.ui.BoutonDiscret
import fr.penpenic.babyphone.core.ui.BoutonIcone
import fr.penpenic.babyphone.core.ui.BoutonPrincipal
import fr.penpenic.babyphone.core.ui.BoutonTonal
import fr.penpenic.babyphone.core.ui.Carte
import fr.penpenic.babyphone.core.ui.Confirmation
import fr.penpenic.babyphone.core.ui.EnTete
import fr.penpenic.babyphone.core.ui.Halo
import fr.penpenic.babyphone.core.ui.HaloEtat
import fr.penpenic.babyphone.core.ui.LevelMeter
import fr.penpenic.babyphone.core.ui.LigneInfo
import fr.penpenic.babyphone.core.ui.ParlerRond
import fr.penpenic.babyphone.core.ui.Puces
import fr.penpenic.babyphone.core.ui.Reglage
import fr.penpenic.babyphone.core.ui.Sceau
import fr.penpenic.babyphone.core.ui.SoundLevel
import fr.penpenic.babyphone.core.ui.Ton
import fr.penpenic.babyphone.core.ui.appuiMaintenu
import fr.penpenic.babyphone.core.ui.theme.Babyphone
import fr.penpenic.babyphone.core.ui.theme.BabyphoneTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Écoute en cours. L'ordre de l'écran suit l'urgence : le halo (l'état de la chambre, lisible d'un coup d'œil),
 * les gestes de la nuit (parler, veilleuse, vidéo…), le bruit, ce qui demande attention, puis le détail. Halo et
 * gestes tiennent sans défiler sur un petit écran : la nuit, « Parler » se trouve toujours au même endroit.
 */
@Composable
internal fun ListeningDashboard(snapshot: ListenSnapshot, onChangeRole: () -> Unit) {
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

    val canAlert = rememberCanAlert()
    var nightMode by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    val connected = snapshot.status == ListenStatus.LISTENING || snapshot.status == ListenStatus.WATCHING

    EnTete(
        titre = snapshot.babyName.orEmpty(),
        surtitre = stringResource(if (snapshot.mode == ListenMode.ALERTS_ONLY) R.string.parent_title_watch else R.string.parent_title),
        actions = {
            BoutonIcone(BabyphoneIcons.Echanger, stringResource(R.string.parent_change_role), onChangeRole)
        },
    )
    // Petit écran : halo plus petit et moins d'espace, pour laisser les gestes de la nuit à l'écran sans défiler.
    val compact = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < SMALL_SCREEN
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 20.dp)) {
        val store = remember { BabyphoneStore.get(context) }
        val scope = rememberCoroutineScope()
        fun play(scape: Soundscape) {
            val baby = snapshot.baby ?: return
            command(playLullaby(scape, baby))
            scope.launch { store.update { it.copy(lullaby = scape.name) } }
        }
        val config by store.config.collectAsStateWithLifecycle(initialValue = null)
        val alerting = recentAlert(snapshot, now) != null
        // La ligne du filtre s'efface pendant un report (elle promettrait des alertes), et laisse sa place au bouton
        // « Reporter » sur un petit écran.
        val showFilter = canAlert && snapshot.snoozedUntilMillis == null && !(compact && alerting)
        StatusHalo(snapshot, now, config?.alertFilter.takeIf { showFilter }, compact)
        // Au calme sur un petit écran, le bouton pousserait les gestes de la nuit hors de l'écran.
        if (canAlert && config != null && config?.alertFilter != AlertFilter.NONE) SnoozeControl(snapshot, alerting, showWhenCalm = !compact)
        // Juste sous le halo : dans ces deux cas, rien ne préviendra le parent.
        if (!canAlert) AlertsBlockedBanner()
        if (snapshot.outage() != null) OutageBanner(snapshot.alarmSeen)
        if (!connected) snapshot.clockSkewMs?.let { skew ->
            Bandeau(
                titre = stringResource(R.string.parent_clock_title),
                texte = stringResource(if (skew > 0) R.string.parent_clock_ahead else R.string.parent_clock_behind, formatSince(abs(skew))),
            )
        }
        if (connected) {
            NightGestures(snapshot, onLullaby = { snapshot.baby?.let { play(usualLullaby(config?.lullaby, it)) } }, onNightMode = { nightMode = true })
            snapshot.baby?.let { baby -> Soundscape.fromName(baby.lullaby)?.let { LullabyCard(baby, it, now) } }
            NoiseSection(now, paused = snapshot.baby?.isPaused() == true)
        }
        if (!unrestricted) {
            Bandeau(
                titre = stringResource(R.string.parent_background_title),
                texte = stringResource(R.string.parent_background_text),
                action = stringResource(R.string.parent_background_button),
                onAction = { BackgroundAccess.request(context) },
            )
        }

        val video = snapshot.video
        val egl = ParentListenState.eglBase
        if (video != null && egl != null) {
            BabyVideo(video, egl, Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(MaterialTheme.shapes.small).background(Color.Black))
        }

        if (connected) RoomControls(snapshot, ::play)

        JournalCard(snapshot.babyId, now, live = true)
        Metrics(snapshot, now)
        BoutonDanger(stringResource(R.string.parent_stop), { confirmStop = true }, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Arret)
    }
    // Un appui de travers la nuit ne doit pas couper les alertes sans qu'on s'en rende compte.
    if (confirmStop) {
        Confirmation(
            titre = stringResource(R.string.parent_stop_title),
            texte = stringResource(R.string.parent_stop_text),
            action = stringResource(R.string.parent_stop),
            annuler = stringResource(R.string.parent_cancel),
            onConfirmer = {
                confirmStop = false
                ParentListenService.stop(context)
            },
            onAnnuler = { confirmStop = false },
        )
    }
    // Écran noir : toujours les couleurs du thème Nuit. Celles du thème Jour y sont illisibles.
    if (nightMode) BabyphoneTheme(night = true) { NightModeOverlay(snapshot, now) { nightMode = false } }
}

/** Une panne sonne jusqu'à ce que le parent dise l'avoir vue ; ensuite, un rappel toutes les 10 min. */
@Composable
private fun OutageBanner(seen: Boolean) {
    val context = LocalContext.current
    if (seen) {
        Aide(stringResource(R.string.parent_outage_seen), Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    } else {
        Bandeau(
            titre = stringResource(R.string.parent_outage_title),
            texte = stringResource(R.string.parent_outage_text),
            action = stringResource(R.string.parent_seen),
            onAction = { ParentListenService.acknowledge(context) },
        )
    }
}

/**
 * Reporter les alertes de 10 min, à portée de main dès qu'il y a une alerte. Pendant le report, un bandeau dit jusqu'à
 * quand ce téléphone se tait : personne ne doit l'oublier.
 */
@Composable
private fun SnoozeControl(snapshot: ListenSnapshot, alerting: Boolean, showWhenCalm: Boolean) {
    val context = LocalContext.current
    val until = snapshot.snoozedUntilMillis
    if (until != null) {
        Bandeau(
            titre = stringResource(R.string.parent_snoozed_title, formatTime(until)),
            texte = stringResource(R.string.parent_snoozed_text),
            icone = BabyphoneIcons.Report,
            ton = Ton.INFO,
            action = stringResource(R.string.parent_snooze_end),
            onAction = { ParentListenService.snooze(context, on = false) },
        )
    } else if (snapshot.outage() == null) {
        val snooze = { ParentListenService.snooze(context, on = true) }
        if (alerting) {
            BoutonTonal(stringResource(R.string.parent_snooze_long), snooze, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Report)
        } else if (showWhenCalm) {
            BoutonDiscret(stringResource(R.string.parent_snooze_long), snooze, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Report, couleur = Babyphone.colors.encreDouce)
        }
    }
}

/** Ce que le halo affiche, selon la liaison et la dernière alerte (moins d'une minute). */
internal data class HaloContent(val etat: HaloEtat, val mot: Int, val dessus: Int?, val dessous: String?)

/** Une alerte reste affichée une minute : le téléphone bébé en renvoie une toutes les 30 s environ tant que ça dure. */
internal const val RECENT_ALERT_MS = 60_000L

/**
 * Dernière alerte encore « en cours » à [now], ou null. L'heure de l'alerte est celle de sa réception sur ce téléphone
 * (voir [ListenSnapshot.lastAlert]) : la comparer à l'horloge du téléphone bébé figeait le halo dès que les deux
 * horloges différaient.
 */
internal fun recentAlert(snapshot: ListenSnapshot, now: Long): AlertPayload? =
    snapshot.lastAlert?.takeIf { now - it.at < RECENT_ALERT_MS }

/**
 * Début du calme affiché : dernière alerte ou début de la surveillance sans trou, le plus récent des deux.
 * `null` tant que le téléphone bébé n'a pas confirmé qu'il surveille.
 */
internal fun calmSince(snapshot: ListenSnapshot): Long? =
    snapshot.watchedSinceMillis?.let { maxOf(it, snapshot.lastAlert?.at ?: it) }

/** Ligne au-dessus du mot : en mode écoute continue, la liaison sans le son n'est pas « Alertes seules ». */
internal fun haloTopLine(snapshot: ListenSnapshot): Int? = when (snapshot.status) {
    ListenStatus.LISTENING -> R.string.parent_halo_listening
    ListenStatus.WATCHING ->
        if (snapshot.mode == ListenMode.CONTINUOUS || snapshot.listenNow || snapshot.videoRequested) R.string.parent_halo_audio_connecting
        else R.string.parent_halo_watching
    else -> null
}

@Composable
internal fun haloContent(snapshot: ListenSnapshot, now: Long): HaloContent {
    val recent = recentAlert(snapshot, now)
    val dessus = haloTopLine(snapshot)
    // « il y a 12 s » plutôt que « en ce moment » : le halo vit, et on sait si les pleurs continuent.
    val ago = recent?.let { stringResource(R.string.parent_halo_ago, formatSince(now - it.at)) }
    return when (snapshot.status) {
        ListenStatus.CONNECTING, ListenStatus.IDLE -> HaloContent(HaloEtat.CONNEXION, R.string.parent_halo_connecting, null, null)
        ListenStatus.RECONNECTING -> HaloContent(HaloEtat.CONNEXION, R.string.parent_halo_cut, null, stringResource(R.string.parent_halo_reconnecting))
        ListenStatus.UNREACHABLE -> HaloContent(HaloEtat.INJOIGNABLE, R.string.parent_halo_unreachable, null, stringResource(if (snapshot.clockSkewMs != null) R.string.parent_halo_clock else R.string.parent_halo_check))
        ListenStatus.LISTENING, ListenStatus.WATCHING -> when (recent?.kind) {
            AlertPayload.KIND_CRY -> HaloContent(HaloEtat.PLEURS, R.string.parent_halo_cry, dessus, ago)
            AlertPayload.KIND_MOTION -> HaloContent(HaloEtat.BRUIT, R.string.parent_halo_motion, dessus, ago)
            // Personne n'écoute la chambre : même signal qu'un téléphone injoignable, visible aussi en mode nuit.
            null -> if (snapshot.baby?.micLost == true) {
                HaloContent(HaloEtat.INJOIGNABLE, R.string.parent_halo_mic, null, stringResource(R.string.parent_halo_check))
            } else if (snapshot.baby?.isPaused() == true) {
                // Détection en pause : « Calme » serait une promesse que personne ne vérifie.
                HaloContent(HaloEtat.PAUSE, R.string.parent_halo_paused, dessus, stringResource(pauseReason(snapshot)))
            } else {
                HaloContent(HaloEtat.CALME, R.string.parent_halo_calm, dessus, calmSince(snapshot)?.let { stringResource(R.string.parent_halo_since, formatSince(now - it)) })
            }
            else -> HaloContent(HaloEtat.BRUIT, R.string.parent_halo_noise, dessus, ago)
        }
    }
}

/** La berceuse couvre les pleurs (ou le téléphone bébé, pas à jour, ne sait pas écouter pendant ce temps). */
private fun lullabyMasks(snapshot: ListenSnapshot): Boolean =
    snapshot.baby?.isPaused() == true && !snapshot.baby.micLost && pauseReason(snapshot) == R.string.parent_halo_lullaby

private fun pauseReason(snapshot: ListenSnapshot): Int =
    if (snapshot.baby?.lullaby != null && !snapshot.talking) R.string.parent_halo_lullaby else R.string.parent_halo_talking

@Composable
private fun StatusHalo(snapshot: ListenSnapshot, now: Long, filter: AlertFilter?, compact: Boolean) {
    val content = haloContent(snapshot, now)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
        Halo(
            etat = content.etat,
            mot = stringResource(content.mot),
            dessus = content.dessus?.let { stringResource(it) },
            dessous = content.dessous,
            diametre = if (compact) 200.dp else 248.dp,
        )
        snapshot.transport?.let { transport ->
            Sceau(
                when {
                    transport == Transport.LOCAL -> stringResource(R.string.parent_path_local)
                    snapshot.relayed -> stringResource(R.string.parent_path_relay)
                    else -> stringResource(R.string.parent_path_remote)
                },
                icone = if (transport == Transport.LOCAL) BabyphoneIcons.Cadenas else BabyphoneIcons.Nas,
            )
        }
        snapshot.baby?.let { RoomLine(it) }
        if (snapshot.transport != null && snapshot.baby?.micLost == true) {
            Aide(stringResource(R.string.parent_mic_lost_text), couleur = Babyphone.colors.corail, textAlign = TextAlign.Center)
        } else if (snapshot.transport != null && snapshot.baby?.lullaby != null && lullabyMasks(snapshot)) {
            Aide(stringResource(R.string.parent_lullaby_masks), textAlign = TextAlign.Center)
        }
        // Le filtre actif, pour qu'un parent réglé sur « pleurs » ne croie pas être prévenu de tout bruit.
        // Pas pendant une pause ou une panne : la ligne promettrait des alertes qui ne peuvent pas arriver.
        filter?.takeIf { snapshot.outage() == null && (it == AlertFilter.NONE || snapshot.baby?.isPaused() != true) }?.let {
            Aide(
                stringResource(
                    when (it) {
                        AlertFilter.CRY_ONLY -> R.string.parent_alerts_line_cry
                        AlertFilter.ANY_NOISE -> R.string.parent_alerts_line_noise
                        AlertFilter.NONE -> R.string.parent_alerts_line_none
                    },
                ),
                couleur = if (it == AlertFilter.NONE) Babyphone.colors.corail else Babyphone.colors.encreDouce,
            )
        }
    }
}

private val SMALL_SCREEN = 800.dp

/** « Pénombre · 21,5 °C · 87 % », selon les capteurs du téléphone bébé. */
@Composable
private fun RoomLine(baby: BabyStatus) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        baby.lightLux?.let { lux ->
            val label = stringResource(
                when {
                    lux < 5 -> R.string.parent_room_dark
                    lux < 50 -> R.string.parent_room_dim
                    lux < 300 -> R.string.parent_room_lit
                    else -> R.string.parent_room_bright
                },
            )
            RoomItem(BabyphoneIcons.Lumiere, label.replaceFirstChar { it.uppercase() })
        }
        baby.temperatureC?.let { RoomItem(BabyphoneIcons.Temperature, String.format(Locale.FRANCE, "%.1f °C", it)) }
        baby.battery?.let { level ->
            RoomItem(BabyphoneIcons.Batterie, "$level %" + if (baby.charging == true) " · " + stringResource(R.string.parent_charging) else "", alert = level <= 15 && baby.charging != true)
        }
    }
}

@Composable
private fun RoomItem(icone: ImageVector, texte: String, alert: Boolean = false) {
    val color = if (alert) Babyphone.colors.corail else Babyphone.colors.encreDouce
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icone, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Text(texte, style = MaterialTheme.typography.bodySmall.copy(fontSize = MaterialTheme.typography.titleSmall.fontSize), color = color)
    }
}

/** L'horizon : le bruit de la chambre, en direct, même sans écouter le son. */
@Composable
private fun NoiseSection(now: Long, paused: Boolean) {
    val level by ParentListenState.level.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (level.isStale(now)) {
            Aide(stringResource(R.string.parent_noise_waiting))
        } else {
            LevelMeter(level, stringResource(R.string.parent_noise_title))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(
                        // Détection en pause : ni « Calme » ni « au-dessus du seuil d'alerte », le micro entend la berceuse.
                        if (paused) R.string.parent_noise_title else when (level.loudness) {
                            SoundLevel.Loudness.QUIET -> R.string.parent_noise_quiet
                            SoundLevel.Loudness.SOFT -> R.string.parent_noise_soft
                            SoundLevel.Loudness.NOISE -> R.string.parent_noise_noise
                            SoundLevel.Loudness.LOUD -> R.string.parent_noise_loud
                        },
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Aide(stringResource(R.string.parent_noise_minute))
            }
            if (!paused) Aide(stringResource(R.string.parent_noise_legend))
        }
    }
}

/** Les gestes de la nuit : écouter (en veille), parler, veilleuse, berceuse, vidéo, mode nuit. */
@Composable
private fun NightGestures(snapshot: ListenSnapshot, onLullaby: () -> Unit, onNightMode: () -> Unit) {
    val baby = snapshot.baby
    var unanswered by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (snapshot.mode == ListenMode.ALERTS_ONLY) {
            if (snapshot.listenNow) {
                BoutonTonal(stringResource(R.string.parent_mute), { ParentListenState.request(ParentRequest.ListenNow(false)) }, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Arret)
            } else {
                BoutonPrincipal(stringResource(R.string.parent_listen_room), { ParentListenState.request(ParentRequest.ListenNow(true)) }, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Ecoute)
            }
        }
        if (snapshot.status == ListenStatus.LISTENING) TalkButton(snapshot.talking)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ActionRonde(
                stringResource(R.string.parent_night_light),
                BabyphoneIcons.Veilleuse,
                onClick = {
                    val on = baby?.nightLight != true
                    ParentListenState.request(ParentRequest.Command(CommandPayload(CommandPayload.NIGHT_LIGHT, on = on, color = "WARM", brightness = 0.25)))
                },
                actif = baby?.nightLight == true,
                enabled = baby != null,
            )
            LullabyAction(baby, onPlay = onLullaby, onUnanswered = { unanswered = it })
            ActionRonde(
                stringResource(R.string.parent_video),
                BabyphoneIcons.Camera,
                onClick = { ParentListenState.request(ParentRequest.Video(!snapshot.videoRequested)) },
                actif = snapshot.videoRequested,
            )
            ActionRonde(stringResource(R.string.parent_night_mode_short), BabyphoneIcons.ModeNuit, onClick = onNightMode)
        }
        if (unanswered && baby?.lullaby != null) Aide(stringResource(R.string.parent_lullaby_unanswered), couleur = Babyphone.colors.corail, textAlign = TextAlign.Center)
        if (snapshot.videoRequested && baby?.camera == false && snapshot.video == null) Aide(stringResource(R.string.parent_video_waiting), textAlign = TextAlign.Center)
        if (baby?.nightLight == true && !baby.screenVisible) Aide(stringResource(R.string.parent_night_light_hidden), textAlign = TextAlign.Center)
        if (snapshot.status == ListenStatus.LISTENING) Aide(stringResource(R.string.parent_talk_hint), textAlign = TextAlign.Center)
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
    val label = stringResource(if (talking) R.string.parent_talking else R.string.parent_hold_to_talk)
    val toggleLabel = stringResource(if (talking) R.string.parent_talk_stop else R.string.parent_talk_start)
    ParlerRond(
        parle = talking,
        label = label,
        modifier = Modifier.padding(top = 4.dp),
        rondModifier = Modifier
            .semantics {
                role = Role.Button
                contentDescription = label
                // TalkBack ne sait pas maintenir un appui : un double-tap ouvre le micro, un autre le referme
                // (le téléphone bébé recoupe de lui-même au bout de 5 minutes).
                onClick(label = toggleLabel) {
                    if (!granted) launcher.launch(Manifest.permission.RECORD_AUDIO) else ParentListenState.request(ParentRequest.Talk(!talking))
                    true
                }
            }
            .appuiMaintenu(
                onAppui = {
                    if (granted) ParentListenState.request(ParentRequest.Talk(true)) else launcher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onRelache = { ParentListenState.request(ParentRequest.Talk(false)) },
            ),
    )
}

/** Dans la chambre : le choix de la berceuse, puis la détection de mouvement. */
@Composable
private fun RoomControls(snapshot: ListenSnapshot, play: (Soundscape) -> Unit) {
    val baby = snapshot.baby ?: return
    LullabyChoice(baby, play)
    Carte(titre = stringResource(R.string.parent_motion), icone = BabyphoneIcons.Mouvement) {
        Reglage(
            stringResource(R.string.parent_motion_switch),
            baby.motion,
            { on -> command(CommandPayload(CommandPayload.MOTION, on = on)) },
            aide = stringResource(R.string.parent_motion_hint),
        )
        if (baby.motion) {
            Puces(
                listOf("LOW" to stringResource(R.string.parent_sensitivity_low), "MEDIUM" to stringResource(R.string.parent_sensitivity_medium), "HIGH" to stringResource(R.string.parent_sensitivity_high)),
                baby.motionSensitivity,
                { level -> command(CommandPayload(CommandPayload.MOTION, on = true, level = level)) },
            )
        }
    }
}

/**
 * Mode nuit : écran noir, luminosité minimale, l'essentiel seulement (le halo atténué, le niveau sonore).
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
        val colors = Babyphone.colors
        val dim = colors.encre.copy(alpha = 0.4f)
        val content = haloContent(snapshot, now)
        Box(Modifier.fillMaxSize().background(colors.noirVeille).clickable(onClick = onExit), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Text(snapshot.babyName.orEmpty(), color = dim, style = MaterialTheme.typography.titleSmall)
                Halo(etat = content.etat, mot = stringResource(content.mot), dessous = content.dessous, attenue = true)
                snapshot.snoozedUntilMillis?.let {
                    Text(stringResource(R.string.parent_snoozed_title, formatTime(it)), color = colors.ambre.copy(alpha = 0.6f), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                }
                if (!level.isStale(now)) {
                    LevelMeter(level, stringResource(R.string.parent_noise_title), Modifier.padding(horizontal = 32.dp), showHistory = false, calm = dim, alert = colors.ambre.copy(alpha = 0.6f), track = colors.encre.copy(alpha = 0.08f), marker = dim)
                }
            }
            Text(
                stringResource(R.string.parent_night_mode_exit),
                color = colors.encre.copy(alpha = 0.25f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).padding(40.dp),
            )
        }
    }
}

/** La liaison, pour qui veut vérifier : durée, latence, pertes, coupures, batterie, dernière alerte. */
@Composable
private fun Metrics(snapshot: ListenSnapshot, now: Long) {
    val dash = "—"
    val baby = snapshot.baby
    Carte(titre = stringResource(R.string.parent_link), icone = BabyphoneIcons.Wifi) {
        LigneInfo(stringResource(R.string.parent_metric_duration), snapshot.startedAtMillis?.let { formatDuration(now - it) } ?: dash)
        LigneInfo(stringResource(R.string.parent_metric_latency), snapshot.latencyMs?.let { "$it ms" } ?: dash)
        LigneInfo(stringResource(R.string.parent_metric_loss), snapshot.lossPercent?.let { String.format(Locale.FRANCE, "%.1f %%", it) } ?: dash)
        LigneInfo(stringResource(R.string.parent_metric_interruptions), snapshot.interruptions.toString())
        LigneInfo(
            stringResource(R.string.parent_metric_battery),
            baby?.battery?.let { level -> "$level %" + if (baby.charging == true) " · " + stringResource(R.string.parent_charging) else "" } ?: dash,
        )
        LigneInfo(
            stringResource(R.string.parent_metric_alert),
            snapshot.lastAlert?.let {
                val time = formatTime(it.at)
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

internal fun formatTime(atMillis: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(atMillis))

/** Durée courte pour le halo : « 42 s », « 18 min », « 2 h 14 ». */
internal fun formatSince(millis: Long): String {
    val s = (millis / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "$s s"
        s < 3600 -> "${s / 60} min"
        else -> String.format(Locale.FRANCE, "%d h %02d", s / 3600, s % 3600 / 60)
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
                    // La chambre n'apparaît ni dans les captures d'écran, ni dans l'aperçu des applications récentes.
                    setSecure(true)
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
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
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
