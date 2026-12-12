package fr.penpenic.babyphone.feature.baby

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.penpenic.babyphone.core.crypto.SignatureVerifier
import fr.penpenic.babyphone.core.crypto.Secrets
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.data.LocalConfig
import fr.penpenic.babyphone.core.data.Sensitivity
import fr.penpenic.babyphone.feature.pairing.QrScanner
import kotlinx.coroutines.launch

internal fun sensitivityLabel(level: Sensitivity): Int = when (level) {
    Sensitivity.LOW -> R.string.baby_sensitivity_low
    Sensitivity.MEDIUM -> R.string.baby_sensitivity_medium
    Sensitivity.HIGH -> R.string.baby_sensitivity_high
}

/** Réglages du téléphone bébé : nom, sensibilité, caméra, mouvement, accès à distance, parents appairés. */
@Composable
internal fun BabySettings(state: BabySnapshot) {
    val context = LocalContext.current
    val store = remember { BabyphoneStore.get(context) }
    val config by store.config.collectAsStateWithLifecycle(initialValue = null)
    val cfg = config ?: return
    val scope = rememberCoroutineScope()
    fun edit(transform: (LocalConfig) -> LocalConfig) {
        scope.launch { store.update(transform) }
    }

    Section(stringResource(R.string.baby_settings)) {
        var name by remember(cfg.deviceName) { mutableStateOf(cfg.deviceName) }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(40) },
            label = { Text(stringResource(R.string.baby_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (name.isNotBlank() && name != cfg.deviceName) {
            TextButton(onClick = { edit { it.copy(deviceName = name.trim()) } }) { Text(stringResource(R.string.baby_save)) }
        }

        Text(stringResource(R.string.baby_sensitivity), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Sensitivity.entries.forEach { level ->
                FilterChip(
                    selected = cfg.sensitivity == level,
                    onClick = { edit { it.copy(sensitivity = level) } },
                    label = { Text(stringResource(sensitivityLabel(level))) },
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.baby_front_camera), modifier = Modifier.weight(1f))
            Switch(checked = cfg.useFrontCamera, onCheckedChange = { front -> edit { it.copy(useFrontCamera = front) } })
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.baby_motion))
                Text(stringResource(R.string.baby_motion_hint), style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = cfg.motionDetection, onCheckedChange = { on -> edit { it.copy(motionDetection = on) } })
        }
        if (cfg.motionDetection) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Sensitivity.entries.forEach { level ->
                    FilterChip(
                        selected = cfg.motionSensitivity == level,
                        onClick = { edit { it.copy(motionSensitivity = level) } },
                        label = { Text(stringResource(sensitivityLabel(level))) },
                    )
                }
            }
        }
    }

    RemoteSettings(cfg, state, ::edit)

    Section(stringResource(R.string.baby_parents)) {
        if (cfg.parents.isEmpty()) Text(stringResource(R.string.baby_no_parent), style = MaterialTheme.typography.bodySmall)
        cfg.parents.forEach { parent ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(parent.name)
                    val fingerprint = Secrets.unb64(parent.publicKey)?.let(SignatureVerifier::fingerprint).orEmpty()
                    Text(fingerprint, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { scope.launch { store.forget(parent.id) } }) { Text(stringResource(R.string.baby_forget)) }
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun RemoteSettings(cfg: LocalConfig, state: BabySnapshot, edit: ((LocalConfig) -> LocalConfig) -> Unit) {
    Section(stringResource(R.string.baby_remote)) {
        Text(stringResource(R.string.baby_remote_help), style = MaterialTheme.typography.bodySmall)
        // On accepte « monbebe.duckdns.org » aussi bien que « wss://… » ou « https://… ».
        var address by remember(cfg.serverUrl) { mutableStateOf(cfg.serverUrl?.removePrefix("wss://").orEmpty()) }
        val tokenField = rememberTextFieldState()
        val token = tokenField.text.toString().trim()
        var scanning by remember { mutableStateOf(false) }
        var scanError by remember { mutableStateOf(false) }
        val url = normalizeServerAddress(address)

        // Le plus simple : lire le QR code affiché par l'administration du NAS (adresse et code d'un coup).
        OutlinedButton(onClick = { scanning = true; scanError = false }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.baby_remote_scan))
        }
        if (scanError) Text(stringResource(R.string.baby_remote_scan_invalid), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        if (scanning) {
            AlertDialog(
                onDismissRequest = { scanning = false },
                confirmButton = { TextButton(onClick = { scanning = false }) { Text(stringResource(R.string.baby_pair_close)) } },
                title = { Text(stringResource(R.string.baby_remote_scan)) },
                text = {
                    QrScanner(onResult = { text ->
                        scanning = false
                        val enrollment = parseEnrollmentUri(text)
                        if (enrollment == null) {
                            scanError = true
                        } else {
                            edit { it.copy(serverUrl = enrollment.first, enrollmentToken = enrollment.second, remoteEnrolled = false) }
                        }
                    })
                },
            )
        }

        OutlinedTextField(
            value = address,
            onValueChange = { address = it.trim() },
            label = { Text(stringResource(R.string.baby_remote_url)) },
            placeholder = { Text("monbebe.duckdns.org") },
            singleLine = true,
            isError = address.isNotEmpty() && url == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        if (!cfg.remoteEnrolled) {
            OutlinedSecureTextField(
                state = tokenField,
                label = { Text(stringResource(R.string.baby_remote_token)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = url != null && (cfg.remoteEnrolled || token.length >= 16),
                onClick = {
                    val url = url ?: return@Button
                    edit { c ->
                        val changed = c.serverUrl != url
                        c.copy(
                            serverUrl = url,
                            enrollmentToken = token.ifBlank { null } ?: c.enrollmentToken.takeUnless { changed },
                            remoteEnrolled = c.remoteEnrolled && !changed,
                        )
                    }
                    tokenField.clearText()
                },
            ) { Text(stringResource(R.string.baby_save)) }
            if (cfg.serverUrl != null) {
                TextButton(onClick = { edit { it.copy(serverUrl = null, enrollmentToken = null, remoteEnrolled = false) } }) {
                    Text(stringResource(R.string.baby_remote_disable))
                }
            }
        }
        Text(
            when (state.remote) {
                RemoteStatus.DISABLED -> stringResource(R.string.baby_remote_disabled)
                RemoteStatus.CONNECTING -> stringResource(R.string.baby_remote_connecting)
                RemoteStatus.ONLINE -> stringResource(R.string.baby_remote_online)
                RemoteStatus.OFFLINE -> stringResource(R.string.baby_remote_offline, state.remoteDetail.orEmpty())
                RemoteStatus.REFUSED -> stringResource(R.string.baby_remote_refused, state.remoteDetail.orEmpty())
            },
            color = if (state.remote == RemoteStatus.REFUSED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private val hostPattern = Regex("""^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+(:\d{1,5})?$""")

/** « monbebe.duckdns.org », « https://monbebe.duckdns.org/ » ou « wss://… » → « wss://monbebe.duckdns.org ». */
internal fun normalizeServerAddress(input: String): String? {
    val host = input.trim().lowercase()
        .removePrefix("wss://").removePrefix("https://")
        .trimEnd('/')
    return if (hostPattern.matches(host)) "wss://$host" else null
}

/**
 * QR code de l'administration du NAS : `babyphone://enroll?v=1&srv=<domaine>&code=<code d'enrôlement>`.
 * @return (adresse wss://, code), ou `null` si ce n'est pas un QR code d'enrôlement valide.
 */
internal fun parseEnrollmentUri(text: String): Pair<String, String>? {
    val uri = runCatching { java.net.URI(text.trim()) }.getOrNull() ?: return null
    if (uri.scheme != "babyphone" || uri.host != "enroll") return null
    val params = uri.rawQuery.orEmpty().split("&").mapNotNull { part ->
        val i = part.indexOf('=')
        if (i <= 0) null else part.substring(0, i) to runCatching { java.net.URLDecoder.decode(part.substring(i + 1), "UTF-8") }.getOrDefault("")
    }.toMap()
    if (params["v"] != "1") return null
    val server = params["srv"]?.let(::normalizeServerAddress) ?: return null
    val code = params["code"]?.trim()?.takeIf { c -> c.count { it.isLetterOrDigit() } >= 16 && c.length <= 64 } ?: return null
    return server to code
}
