package fr.penpenic.babyphone.feature.parent

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.penpenic.babyphone.core.crypto.Secrets
import fr.penpenic.babyphone.core.crypto.SignatureVerifier
import fr.penpenic.babyphone.core.data.AlertFilter
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.data.ListenMode
import fr.penpenic.babyphone.core.data.LocalConfig
import fr.penpenic.babyphone.core.data.PairedDevice
import fr.penpenic.babyphone.feature.pairing.PairingPayload
import fr.penpenic.babyphone.feature.pairing.QrScanner
import kotlinx.coroutines.launch
import java.util.Locale

/** Écran du téléphone parent : téléphones bébé appairés, appairage, puis suivi de l'écoute. */
@Composable
fun ParentScreen(modifier: Modifier = Modifier) {
    val snapshot by ParentListenState.snapshot.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val store = remember { BabyphoneStore.get(context) }
    val config by store.config.collectAsStateWithLifecycle(initialValue = null)
    var pairing by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.parent_title), style = MaterialTheme.typography.headlineMedium)
        val cfg = config ?: return@Column
        when {
            snapshot.status != ListenStatus.IDLE -> ListeningDashboard(snapshot)
            pairing || cfg.babies.isEmpty() -> PairingFlow(onDone = { pairing = false }, canCancel = cfg.babies.isNotEmpty())
            else -> Home(cfg, onPair = { pairing = true })
        }
    }
}

@Composable
private fun Home(cfg: LocalConfig, onPair: () -> Unit) {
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        else ParentListenService.start(context, baby.id, mode)
    }

    cfg.babies.forEach { baby ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(baby.name, style = MaterialTheme.typography.titleLarge)
                Text(
                    if (baby.serverUrl != null) stringResource(R.string.parent_baby_remote) else stringResource(R.string.parent_baby_local),
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { listen(baby, ListenMode.CONTINUOUS) }) { Text(stringResource(R.string.parent_listen)) }
                    OutlinedButton(onClick = { listen(baby, ListenMode.ALERTS_ONLY) }) { Text(stringResource(R.string.parent_watch)) }
                }
                Text(stringResource(R.string.parent_watch_help), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    OutlinedButton(onClick = onPair, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.parent_pair_another)) }

    // Le matin, après avoir arrêté la surveillance : le résumé de la nuit.
    JournalCard(babyId = cfg.babies.singleOrNull()?.id, now = System.currentTimeMillis())

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.parent_settings), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.parent_alerts_for), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AlertFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = cfg.alertFilter == filter,
                        onClick = { scope.launch { store.update { it.copy(alertFilter = filter) } } },
                        label = {
                            Text(
                                stringResource(
                                    when (filter) {
                                        AlertFilter.CRY_ONLY -> R.string.parent_filter_cry
                                        AlertFilter.ANY_NOISE -> R.string.parent_filter_noise
                                        AlertFilter.NONE -> R.string.parent_filter_none
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            Text(stringResource(R.string.parent_gain), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1.0 to R.string.parent_gain_normal, 2.0 to R.string.parent_gain_x2, 4.0 to R.string.parent_gain_x4).forEach { (gain, label) ->
                    FilterChip(
                        selected = cfg.listenGain == gain,
                        onClick = { scope.launch { store.update { it.copy(listenGain = gain) } } },
                        label = { Text(stringResource(label)) },
                    )
                }
            }
            Text(stringResource(R.string.parent_gain_hint), style = MaterialTheme.typography.bodySmall)
            var name by remember(cfg.deviceName) { mutableStateOf(cfg.deviceName) }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                label = { Text(stringResource(R.string.parent_my_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (name.isNotBlank() && name != cfg.deviceName) {
                TextButton(onClick = { scope.launch { store.update { it.copy(deviceName = name.trim()) } } }) { Text(stringResource(R.string.parent_save)) }
            }
            HorizontalDivider()
            Text(stringResource(R.string.parent_paired_babies), style = MaterialTheme.typography.bodyMedium)
            cfg.babies.forEach { baby ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(baby.name)
                        Text(Secrets.unb64(baby.publicKey)?.let(SignatureVerifier::fingerprint).orEmpty(), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { scope.launch { store.forget(baby.id) } }) { Text(stringResource(R.string.parent_forget)) }
                }
            }
        }
    }
}

@Composable
private fun PairingFlow(onDone: () -> Unit, canCancel: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<PairingStep>(PairingStep.Scanning) }

    Text(stringResource(R.string.parent_pair_title), style = MaterialTheme.typography.titleLarge)
    when (val current = step) {
        PairingStep.Scanning -> {
            Text(stringResource(R.string.parent_pair_help), style = MaterialTheme.typography.bodyMedium)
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
        PairingStep.Working -> Text(stringResource(R.string.parent_pair_working))
        is PairingStep.Done -> {
            Text(stringResource(R.string.parent_pair_done, current.name), style = MaterialTheme.typography.bodyLarge)
            Button(onClick = onDone) { Text(stringResource(R.string.parent_continue)) }
        }
        is PairingStep.Failed -> {
            Text(current.reason, color = MaterialTheme.colorScheme.error)
            Button(onClick = { step = PairingStep.Scanning }) { Text(stringResource(R.string.parent_retry)) }
        }
    }
    if (canCancel && step !is PairingStep.Done) TextButton(onClick = onDone) { Text(stringResource(R.string.parent_cancel)) }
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
