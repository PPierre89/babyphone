package fr.penpenic.babyphone.feature.parent

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.data.ListenMode
import fr.penpenic.babyphone.core.data.LocalConfig
import fr.penpenic.babyphone.core.data.PairedDevice
import fr.penpenic.babyphone.core.ui.Aide
import fr.penpenic.babyphone.core.ui.BabyphoneIcons
import fr.penpenic.babyphone.core.ui.BabyphoneMark
import fr.penpenic.babyphone.core.ui.Bandeau
import fr.penpenic.babyphone.core.ui.BoutonDiscret
import fr.penpenic.babyphone.core.ui.BoutonIcone
import fr.penpenic.babyphone.core.ui.BoutonPrincipal
import fr.penpenic.babyphone.core.ui.BoutonTonal
import fr.penpenic.babyphone.core.ui.Carte
import fr.penpenic.babyphone.core.ui.EnTete
import fr.penpenic.babyphone.core.ui.Puces
import fr.penpenic.babyphone.core.ui.Sceau
import fr.penpenic.babyphone.core.ui.Ton
import fr.penpenic.babyphone.core.ui.theme.Babyphone
import fr.penpenic.babyphone.feature.pairing.PairingPayload
import fr.penpenic.babyphone.feature.pairing.QrScanner
import kotlinx.coroutines.launch
import java.util.Locale

/** Écran du téléphone parent : téléphones bébé appairés, appairage, puis suivi de l'écoute. */
@Composable
fun ParentScreen(onChangeRole: () -> Unit, modifier: Modifier = Modifier) {
    val snapshot by ParentListenState.snapshot.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val store = remember { BabyphoneStore.get(context) }
    val config by store.config.collectAsStateWithLifecycle(initialValue = null)
    var pairing by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val cfg = config ?: return@Column
        when {
            snapshot.status != ListenStatus.IDLE -> ListeningDashboard(snapshot, onChangeRole)
            pairing || cfg.babies.isEmpty() -> PairingFlow(onDone = { pairing = false }, canCancel = cfg.babies.isNotEmpty(), onChangeRole = onChangeRole)
            settingsOpen -> ParentSettingsPage(cfg, onBack = { settingsOpen = false }, onPair = { pairing = true }, onChangeRole = onChangeRole)
            else -> Home(cfg, onPair = { pairing = true }, onOpenSettings = { settingsOpen = true })
        }
    }
}

/** En-tête de l'accueil : le signe, le logotype et l'accès aux réglages. */
@Composable
private fun Logotype(onOpenSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BabyphoneMark(size = 30.dp)
            Text(stringResource(R.string.parent_wordmark), style = MaterialTheme.typography.headlineSmall)
        }
        BoutonIcone(BabyphoneIcons.Reglages, stringResource(R.string.parent_settings), onOpenSettings)
    }
}

@Composable
private fun Home(cfg: LocalConfig, onPair: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val store = remember { BabyphoneStore.get(context) }
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Pair<PairedDevice, ListenMode>?>(null) }
    val canAlert = rememberCanAlert()

    /** « Alertes seules » demandé pour ce téléphone bébé, alors qu'aucune alerte ne peut sonner. */
    var watchRefusedFor by rememberSaveable { mutableStateOf<String?>(null) }
    fun begin(baby: PairedDevice, mode: ListenMode) {
        // « Écouter » donne le son même sans notifications. « Alertes seules » ne ferait rien du tout, sans le dire.
        if (mode == ListenMode.ALERTS_ONLY && !ParentAlerts.canAlert(context)) {
            watchRefusedFor = baby.id
            return
        }
        watchRefusedFor = null
        if (mode != cfg.listenMode) scope.launch { store.update { it.copy(listenMode = mode) } }
        ParentListenService.start(context, baby.id, mode)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.let { (baby, mode) -> begin(baby, mode) }
    }
    fun listen(baby: PairedDevice, mode: ListenMode) {
        pending = baby to mode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        else begin(baby, mode)
    }

    Logotype(onOpenSettings)
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Les réglages des alertes sont dans Réglages, mais ce qui les empêche de réveiller reste visible ici.
        if (canAlert) AlertBlockers() else AlertsBlockedBanner()
        cfg.babies.forEach { baby ->
            Carte {
                Text(baby.name, style = MaterialTheme.typography.titleLarge)
                if (baby.serverUrl != null) {
                    Sceau(stringResource(R.string.parent_baby_remote), icone = BabyphoneIcons.Nas)
                } else {
                    Sceau(stringResource(R.string.parent_baby_local))
                }
                // Le dernier mode choisi passe en premier, en bouton principal.
                // Les deux boutons sont empilés : « Alertes seules » ne tient pas sur une demi-largeur.
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val listenLabel = stringResource(R.string.parent_listen)
                    val watchLabel = stringResource(R.string.parent_watch)
                    if (cfg.listenMode == ListenMode.ALERTS_ONLY) {
                        BoutonPrincipal(watchLabel, { listen(baby, ListenMode.ALERTS_ONLY) }, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Cloche)
                        BoutonTonal(listenLabel, { listen(baby, ListenMode.CONTINUOUS) }, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Ecoute)
                    } else {
                        BoutonPrincipal(listenLabel, { listen(baby, ListenMode.CONTINUOUS) }, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Ecoute)
                        BoutonTonal(watchLabel, { listen(baby, ListenMode.ALERTS_ONLY) }, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Cloche)
                    }
                }
                if (watchRefusedFor == baby.id && !canAlert) Aide(stringResource(R.string.parent_watch_refused), couleur = Babyphone.colors.corail)
                Aide(stringResource(R.string.parent_watch_help))
            }
        }
        BoutonDiscret(stringResource(R.string.parent_pair_another), onClick = onPair, icone = BabyphoneIcons.Plus)

        // Le matin, après avoir arrêté la surveillance : le résumé de la nuit, chambre par chambre.
        var journalBaby by rememberSaveable { mutableStateOf(cfg.babies.firstOrNull()?.id) }
        if (cfg.babies.none { it.id == journalBaby }) journalBaby = cfg.babies.firstOrNull()?.id
        if (cfg.babies.size > 1) {
            Puces(cfg.babies.map { it.id to it.name }, journalBaby, { journalBaby = it })
        }
        JournalCard(babyId = journalBaby, now = System.currentTimeMillis())

    }
}

/** Les alertes peuvent-elles sonner ? Revérifié à chaque retour sur l'écran (réglages du téléphone, demande d'autorisation). */
@Composable
internal fun rememberCanAlert(): Boolean {
    val context = LocalContext.current
    var canAlert by remember { mutableStateOf(ParentAlerts.canAlert(context)) }
    LifecycleResumeEffect(Unit) {
        canAlert = ParentAlerts.canAlert(context)
        onPauseOrDispose { }
    }
    return canAlert
}

/** Notifications refusées ou canal d'alerte coupé : ni pleurs, ni perte de liaison ne préviendront personne. */
@Composable
internal fun AlertsBlockedBanner() {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun openSettings() {
        val _ = runCatching { context.startActivity(ParentAlerts.alertSettings(context)) }
    }
    fun canAskAgain() = activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)

    var couldAskBefore by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Refus définitif : Android ne pose plus la question, il ne reste que les réglages.
        if (!granted && !couldAskBefore && !canAskAgain()) openSettings()
    }
    Bandeau(
        titre = stringResource(R.string.parent_alerts_blocked_title),
        texte = stringResource(R.string.parent_alerts_blocked_text),
        action = stringResource(R.string.parent_allow),
        onAction = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)) {
                couldAskBefore = canAskAgain()
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                openSettings()
            }
        },
    )
}

/** Sur l'accueil : seulement si une autorisation manque pour que les alertes réveillent (affichage plein écran). */
@Composable
private fun AlertBlockers() {
    val context = LocalContext.current
    var fullScreen by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        fullScreen = ParentAlerts.fullScreenAllowed(context)
        onPauseOrDispose { }
    }
    if (!fullScreen) {
        Bandeau(
            titre = stringResource(R.string.parent_full_screen_title),
            texte = stringResource(R.string.parent_full_screen_text),
            action = stringResource(R.string.parent_allow),
            onAction = { val _ = runCatching { context.startActivity(ParentAlerts.fullScreenSettings(context)) } },
        )
    }
}

/**
 * Alertes : un essai pour régler le volume avant la nuit, et les deux autorisations qui leur permettent
 * de réveiller (affichage plein écran, mode Ne pas déranger). Revérifiées à chaque retour sur l'écran.
 */
@Composable
internal fun AlertSettings() {
    val context = LocalContext.current
    var fullScreen by remember { mutableStateOf(true) }
    var dnd by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        fullScreen = ParentAlerts.fullScreenAllowed(context)
        dnd = ParentAlerts.dndAccess(context)
        onPauseOrDispose { }
    }
    val canAlert = rememberCanAlert()
    Carte(titre = stringResource(R.string.parent_alerts_title), icone = BabyphoneIcons.Cloche) {
        if (!canAlert) AlertsBlockedBanner()
        Aide(stringResource(R.string.parent_alerts_volume_hint))
        BoutonTonal(stringResource(R.string.parent_alert_test), { ParentAlerts.test(context) }, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Cloche, enabled = canAlert)
        if (!fullScreen) {
            Bandeau(
                titre = stringResource(R.string.parent_full_screen_title),
                texte = stringResource(R.string.parent_full_screen_text),
                action = stringResource(R.string.parent_allow),
                onAction = { val _ = runCatching { context.startActivity(ParentAlerts.fullScreenSettings(context)) } },
            )
        }
        if (!dnd) {
            Bandeau(
                titre = stringResource(R.string.parent_dnd_title),
                texte = stringResource(R.string.parent_dnd_text),
                icone = BabyphoneIcons.ModeNuit,
                ton = Ton.INFO,
            )
            BoutonDiscret(stringResource(R.string.parent_dnd_allow), onClick = { val _ = runCatching { context.startActivity(ParentAlerts.dndSettings()) } })
        }
    }
}

@Composable
private fun PairingFlow(onDone: () -> Unit, canCancel: Boolean, onChangeRole: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<PairingStep>(PairingStep.Scanning) }

    EnTete(
        titre = stringResource(R.string.parent_pair_title),
        surtitre = stringResource(R.string.parent_title),
        actions = { BoutonIcone(BabyphoneIcons.Echanger, stringResource(R.string.parent_change_role), onChangeRole) },
    )
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when (val current = step) {
            PairingStep.Scanning -> {
                Text(stringResource(R.string.parent_pair_help), style = MaterialTheme.typography.bodyMedium, color = Babyphone.colors.encreDouce)
                Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)) {
                    QrScanner(onResult = { text ->
                        when (val parsed = PairingPayload.parse(text, System.currentTimeMillis() / 1000)) {
                            is PairingPayload.ParseResult.Invalid -> step = PairingStep.Failed(parsed.reason)
                            is PairingPayload.ParseResult.Valid -> {
                                step = PairingStep.Working
                                scope.launch {
                                    step = when (val outcome = ParentPairing.pair(context, parsed.payload)) {
                                        is ParentPairing.Outcome.Paired -> PairingStep.Done(outcome.baby.name)
                                        is ParentPairing.Outcome.Failed -> PairingStep.Failed(outcome.reason)
                                    }
                                }
                            }
                        }
                    })
                }
                Sceau(stringResource(R.string.parent_pair_keys))
            }
            PairingStep.Working -> Text(stringResource(R.string.parent_pair_working), style = MaterialTheme.typography.bodyLarge)
            is PairingStep.Done -> {
                Sceau(stringResource(R.string.parent_pair_keys))
                Text(stringResource(R.string.parent_pair_done, current.name), style = MaterialTheme.typography.bodyLarge)
                BoutonPrincipal(stringResource(R.string.parent_continue), onDone, Modifier.fillMaxWidth())
            }
            is PairingStep.Failed -> {
                Bandeau(titre = current.reason)
                BoutonPrincipal(stringResource(R.string.parent_retry), { step = PairingStep.Scanning }, Modifier.fillMaxWidth())
            }
        }
        if (canCancel && step !is PairingStep.Done) BoutonDiscret(stringResource(R.string.parent_cancel), onClick = onDone)
    }
}

private sealed interface PairingStep {
    data object Scanning : PairingStep
    data object Working : PairingStep
    data class Done(val name: String) : PairingStep
    data class Failed(val reason: String) : PairingStep
}

internal fun hasPermission(context: android.content.Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

internal fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    return String.format(Locale.FRANCE, "%d h %02d min %02d s", totalSeconds / 3600, totalSeconds % 3600 / 60, totalSeconds % 60)
}
