package fr.penpenic.babyphone.feature.parent

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.penpenic.babyphone.core.crypto.Secrets
import fr.penpenic.babyphone.core.crypto.SignatureVerifier
import fr.penpenic.babyphone.core.data.AlertFilter
import fr.penpenic.babyphone.core.data.AppInfo
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.data.ListenMode
import fr.penpenic.babyphone.core.data.LocalConfig
import fr.penpenic.babyphone.core.data.PairedDevice
import fr.penpenic.babyphone.core.data.ThemeMode
import fr.penpenic.babyphone.core.ui.Aide
import fr.penpenic.babyphone.core.ui.BabyphoneIcons
import fr.penpenic.babyphone.core.ui.BabyphoneMark
import fr.penpenic.babyphone.core.ui.Bandeau
import fr.penpenic.babyphone.core.ui.BoutonDiscret
import fr.penpenic.babyphone.core.ui.BoutonIcone
import fr.penpenic.babyphone.core.ui.BoutonPrincipal
import fr.penpenic.babyphone.core.ui.BoutonTonal
import fr.penpenic.babyphone.core.ui.Carte
import fr.penpenic.babyphone.core.ui.Confirmation
import fr.penpenic.babyphone.core.ui.Empreinte
import fr.penpenic.babyphone.core.ui.EnTete
import fr.penpenic.babyphone.core.ui.Puces
import fr.penpenic.babyphone.core.ui.Sceau
import fr.penpenic.babyphone.core.ui.Separateur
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

    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val cfg = config ?: return@Column
        when {
            snapshot.status != ListenStatus.IDLE -> ListeningDashboard(snapshot, onChangeRole)
            pairing || cfg.babies.isEmpty() -> PairingFlow(onDone = { pairing = false }, canCancel = cfg.babies.isNotEmpty(), onChangeRole = onChangeRole)
            else -> Home(cfg, onPair = { pairing = true }, onChangeRole = onChangeRole)
        }
    }
}

/** En-tête de l'accueil : le signe et le logotype. */
@Composable
private fun Logotype(onChangeRole: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BabyphoneMark(size = 30.dp)
            Text(stringResource(R.string.parent_wordmark), style = MaterialTheme.typography.headlineSmall)
        }
        BoutonIcone(BabyphoneIcons.Echanger, stringResource(R.string.parent_change_role), onChangeRole)
    }
}

@Composable
private fun Home(cfg: LocalConfig, onPair: () -> Unit, onChangeRole: () -> Unit) {
    val context = LocalContext.current
    val store = remember { BabyphoneStore.get(context) }
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Pair<PairedDevice, ListenMode>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // L'écoute fonctionne même si les notifications sont refusées ; seules les alertes en dépendent.
        pending?.let { (baby, mode) -> ParentListenService.start(context, baby.id, mode) }
    }
    fun listen(baby: PairedDevice, mode: ListenMode) {
        pending = baby to mode
        if (mode != cfg.listenMode) scope.launch { store.update { it.copy(listenMode = mode) } }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        else ParentListenService.start(context, baby.id, mode)
    }

    Logotype(onChangeRole)
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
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

        AlertSettings()

        Carte(titre = stringResource(R.string.parent_settings), icone = BabyphoneIcons.Reglages) {
            Text(stringResource(R.string.parent_alerts_for), style = MaterialTheme.typography.titleSmall)
            Puces(
                AlertFilter.entries.map { filter ->
                    filter to stringResource(
                        when (filter) {
                            AlertFilter.CRY_ONLY -> R.string.parent_filter_cry
                            AlertFilter.ANY_NOISE -> R.string.parent_filter_noise
                            AlertFilter.NONE -> R.string.parent_filter_none
                        },
                    )
                },
                cfg.alertFilter,
                { filter -> scope.launch { store.update { it.copy(alertFilter = filter) } } },
            )
            Separateur()
            Text(stringResource(R.string.parent_gain), style = MaterialTheme.typography.titleSmall)
            Puces(
                listOf(1.0 to stringResource(R.string.parent_gain_normal), 2.0 to stringResource(R.string.parent_gain_x2), 4.0 to stringResource(R.string.parent_gain_x4)),
                cfg.listenGain,
                { gain -> scope.launch { store.update { it.copy(listenGain = gain) } } },
            )
            Aide(stringResource(R.string.parent_gain_hint))
            Separateur()
            Text(stringResource(R.string.parent_theme), style = MaterialTheme.typography.titleSmall)
            Puces(
                listOf(
                    ThemeMode.AUTO to stringResource(R.string.parent_theme_auto),
                    ThemeMode.NIGHT to stringResource(R.string.parent_theme_night),
                    ThemeMode.SYSTEM to stringResource(R.string.parent_theme_system),
                ),
                cfg.themeMode,
                { mode -> scope.launch { store.update { it.copy(themeMode = mode) } } },
            )
            Aide(stringResource(R.string.parent_theme_hint))
            Separateur()
            var name by remember(cfg.deviceName) { mutableStateOf(cfg.deviceName) }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                label = { Text(stringResource(R.string.parent_my_name)) },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            )
            if (name.isNotBlank() && name != cfg.deviceName) {
                BoutonDiscret(stringResource(R.string.parent_save), onClick = { scope.launch { store.update { it.copy(deviceName = name.trim()) } } })
            }
        }

        var forgetting by remember { mutableStateOf<PairedDevice?>(null) }
        forgetting?.let { baby ->
            Confirmation(
                titre = stringResource(R.string.parent_forget_title, baby.name),
                texte = stringResource(R.string.parent_forget_text),
                action = stringResource(R.string.parent_forget),
                annuler = stringResource(R.string.parent_cancel),
                onConfirmer = {
                    forgetting = null
                    scope.launch { store.forget(baby.id) }
                },
                onAnnuler = { forgetting = null },
            )
        }
        Carte(titre = stringResource(R.string.parent_paired_babies), icone = BabyphoneIcons.Telephone) {
            cfg.babies.forEachIndexed { i, baby ->
                if (i > 0) Separateur()
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(baby.name, style = MaterialTheme.typography.titleSmall)
                        Secrets.unb64(baby.publicKey)?.let(SignatureVerifier::fingerprint)?.let { Empreinte(it) }
                    }
                    BoutonDiscret(stringResource(R.string.parent_forget), onClick = { forgetting = baby }, couleur = Babyphone.colors.corail)
                }
            }
        }
        AppInfo.version(context)?.let { Aide(stringResource(R.string.parent_version, it), Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }
    }
}

/**
 * Alertes : un essai pour régler le volume avant la nuit, et les deux autorisations qui leur permettent
 * de réveiller (affichage plein écran, mode Ne pas déranger). Revérifiées à chaque retour sur l'écran.
 */
@Composable
private fun AlertSettings() {
    val context = LocalContext.current
    var fullScreen by remember { mutableStateOf(true) }
    var dnd by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        fullScreen = ParentAlerts.fullScreenAllowed(context)
        dnd = ParentAlerts.dndAccess(context)
        onPauseOrDispose { }
    }
    Carte(titre = stringResource(R.string.parent_alerts_title), icone = BabyphoneIcons.Cloche) {
        Aide(stringResource(R.string.parent_alerts_volume_hint))
        BoutonTonal(stringResource(R.string.parent_alert_test), { ParentAlerts.test(context) }, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Cloche)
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
