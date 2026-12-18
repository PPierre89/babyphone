package fr.penpenic.babyphone.feature.baby

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import fr.penpenic.babyphone.core.crypto.Secrets
import fr.penpenic.babyphone.core.crypto.SignatureVerifier
import fr.penpenic.babyphone.core.data.AppInfo
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.data.DeviceNames
import fr.penpenic.babyphone.core.data.LocalConfig
import fr.penpenic.babyphone.core.data.PairedDevice
import fr.penpenic.babyphone.core.data.Sensitivity
import fr.penpenic.babyphone.core.ui.Aide
import fr.penpenic.babyphone.core.ui.BabyphoneIcons
import fr.penpenic.babyphone.core.ui.Bandeau
import fr.penpenic.babyphone.core.ui.BoutonDiscret
import fr.penpenic.babyphone.core.ui.BoutonPrincipal
import fr.penpenic.babyphone.core.ui.BoutonTonal
import fr.penpenic.babyphone.core.ui.ChampNom
import fr.penpenic.babyphone.core.ui.Confirmation
import fr.penpenic.babyphone.core.ui.Empreinte
import fr.penpenic.babyphone.core.ui.EnTetePage
import fr.penpenic.babyphone.core.ui.Puces
import fr.penpenic.babyphone.core.ui.Reglage
import fr.penpenic.babyphone.core.ui.Sceau
import fr.penpenic.babyphone.core.ui.Separateur
import fr.penpenic.babyphone.core.ui.Ton
import fr.penpenic.babyphone.core.ui.theme.Babyphone
import fr.penpenic.babyphone.feature.pairing.QrScanner
import kotlinx.coroutines.launch

internal fun sensitivityLabel(level: Sensitivity): Int = when (level) {
    Sensitivity.LOW -> R.string.baby_sensitivity_low
    Sensitivity.MEDIUM -> R.string.baby_sensitivity_medium
    Sensitivity.HIGH -> R.string.baby_sensitivity_high
}

/**
 * Page Réglages du téléphone bébé, ouverte par l'icône de l'en-tête. Tout y marche avec ou sans surveillance :
 * la chambre (nom), les parents (ajouter, retirer), la détection, l'accès à distance (NAS), l'application.
 */
@Composable
internal fun BabySettingsPage(state: BabySnapshot, onBack: () -> Unit, onChangeRole: () -> Unit) {
    val context = LocalContext.current
    val store = remember { BabyphoneStore.get(context) }
    val config by store.config.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    fun edit(transform: (LocalConfig) -> LocalConfig) {
        scope.launch { store.update(transform) }
    }
    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        EnTetePage(
            titre = stringResource(R.string.baby_settings),
            surtitre = config?.deviceName?.ifBlank { null } ?: stringResource(R.string.baby_title),
            retour = stringResource(R.string.baby_back),
            onRetour = onBack,
        )
        val cfg = config ?: return@Column
        Column(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Section(stringResource(R.string.baby_section_room), BabyphoneIcons.Berceuse) {
                ChampNom(
                    nom = cfg.deviceName,
                    libelle = stringResource(R.string.baby_name),
                    enregistrer = stringResource(R.string.baby_save),
                    enregistre = stringResource(R.string.baby_name_saved),
                    aide = stringResource(R.string.baby_name_hint),
                    onEnregistrer = { name -> DeviceNames.clean(name)?.let { clean -> edit { it.copy(deviceName = clean) } } },
                )
            }
            ParentsSection(cfg)
            Section(stringResource(R.string.baby_section_detection), BabyphoneIcons.Ecoute) {
                Text(stringResource(R.string.baby_sensitivity), style = MaterialTheme.typography.titleSmall)
                Puces(Sensitivity.entries.map { it to stringResource(sensitivityLabel(it)) }, cfg.sensitivity, { level -> edit { it.copy(sensitivity = level) } })
                Separateur()
                Reglage(
                    stringResource(R.string.baby_motion),
                    cfg.motionDetection,
                    { on -> edit { it.copy(motionDetection = on) } },
                    aide = stringResource(R.string.baby_motion_hint),
                )
                if (cfg.motionDetection) {
                    Puces(Sensitivity.entries.map { it to stringResource(sensitivityLabel(it)) }, cfg.motionSensitivity, { level -> edit { it.copy(motionSensitivity = level) } })
                }
                Separateur()
                Reglage(stringResource(R.string.baby_front_camera), cfg.useFrontCamera, { front -> edit { it.copy(useFrontCamera = front) } })
            }
            RemoteSettings(cfg, state, ::edit)
            Section(stringResource(R.string.baby_section_app), BabyphoneIcons.Reglages) {
                AppInfo.version(context)?.let { Aide(stringResource(R.string.baby_version, it)) }
                BoutonDiscret(stringResource(R.string.baby_change_role), onClick = onChangeRole, icone = BabyphoneIcons.Echanger)
            }
        }
    }
}

/** Parents appairés, et l'ajout d'un parent : possible à tout moment, surveillance en cours ou non. */
@Composable
private fun ParentsSection(cfg: LocalConfig) {
    val context = LocalContext.current
    val store = remember { BabyphoneStore.get(context) }
    val scope = rememberCoroutineScope()
    var forgetting by remember { mutableStateOf<PairedDevice?>(null) }
    forgetting?.let { parent ->
        Confirmation(
            titre = stringResource(R.string.baby_forget_title, parent.name),
            texte = stringResource(R.string.baby_forget_text),
            action = stringResource(R.string.baby_forget),
            annuler = stringResource(R.string.baby_cancel),
            onConfirmer = {
                forgetting = null
                scope.launch { store.forget(parent.id) }
            },
            onAnnuler = { forgetting = null },
        )
    }
    Section(stringResource(R.string.baby_parents), BabyphoneIcons.Telephone) {
        if (cfg.parents.isEmpty()) Aide(stringResource(R.string.baby_no_parent))
        cfg.parents.forEachIndexed { i, parent ->
            if (i > 0) Separateur()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(parent.name, style = MaterialTheme.typography.titleSmall)
                    Secrets.unb64(parent.publicKey)?.let(SignatureVerifier::fingerprint)?.let { Empreinte(it) }
                }
                BoutonDiscret(stringResource(R.string.baby_forget), onClick = { forgetting = parent }, couleur = Babyphone.colors.corail)
            }
        }
        val pair = { BabyMonitorService.startPairing(context) }
        if (cfg.parents.isEmpty()) {
            BoutonPrincipal(stringResource(R.string.baby_pair_button), pair, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Appairer)
        } else {
            BoutonTonal(stringResource(R.string.baby_pair_button), pair, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Appairer)
        }
        Aide(stringResource(R.string.baby_pair_anytime))
    }
}

/**
 * Accès à distance : l'état de la connexion d'abord, en clair. Pendant la surveillance, c'est celui du service ;
 * sinon, une vérification ponctuelle (lancée aussi après chaque enregistrement) confirme que le NAS répond
 * et enrôle ce téléphone.
 */
@Composable
private fun RemoteSettings(cfg: LocalConfig, state: BabySnapshot, edit: ((LocalConfig) -> LocalConfig) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var check by remember { mutableStateOf<NasCheckResult?>(null) }
    var checking by remember { mutableStateOf(false) }
    // Change à chaque enregistrement : relance la vérification quand la surveillance ne tourne pas.
    var saved by remember { mutableIntStateOf(0) }
    fun verify() {
        if (state.running || checking) return
        checking = true
        check = null
        scope.launch {
            check = NasCheck.run(context)
            checking = false
        }
    }
    LaunchedEffect(saved) { if (saved > 0) verify() }

    Section(stringResource(R.string.baby_remote), BabyphoneIcons.Nas) {
        if (cfg.serverUrl != null) {
            RemoteStatusLine(state, check, checking)
            if (!state.running) {
                BoutonTonal(stringResource(R.string.baby_remote_check), ::verify, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Nas, enabled = !checking)
            }
            Separateur()
        }
        Aide(stringResource(R.string.baby_remote_help))
        // On accepte « monbebe.duckdns.org » aussi bien que « wss://… » ou « https://… ».
        var address by remember(cfg.serverUrl) { mutableStateOf(cfg.serverUrl?.removePrefix("wss://").orEmpty()) }
        val tokenField = rememberTextFieldState()
        val token = tokenField.text.toString().trim()
        var scanning by remember { mutableStateOf(false) }
        var scanError by remember { mutableStateOf(false) }
        val url = normalizeServerAddress(address)

        // Le plus simple : lire le QR code affiché par l'administration du NAS (adresse et code d'un coup).
        BoutonTonal(stringResource(R.string.baby_remote_scan), onClick = { scanning = true; scanError = false }, modifier = Modifier.fillMaxWidth(), icone = BabyphoneIcons.Appairer)
        if (scanError) Bandeau(titre = stringResource(R.string.baby_remote_scan_invalid))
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
                            saved++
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
            shape = MaterialTheme.shapes.small,
            isError = address.isNotEmpty() && url == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        if (!cfg.remoteEnrolled) {
            OutlinedSecureTextField(
                state = tokenField,
                shape = MaterialTheme.shapes.small,
                label = { Text(stringResource(R.string.baby_remote_token)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BoutonTonal(
                stringResource(R.string.baby_save),
                enabled = url != null && (cfg.remoteEnrolled || token.length >= 16),
                onClick = {
                    val url = url ?: return@BoutonTonal
                    edit { c ->
                        val changed = c.serverUrl != url
                        c.copy(
                            serverUrl = url,
                            enrollmentToken = token.ifBlank { null } ?: c.enrollmentToken.takeUnless { changed },
                            remoteEnrolled = c.remoteEnrolled && !changed,
                        )
                    }
                    tokenField.clearText()
                    saved++
                },
            )
            if (cfg.serverUrl != null) {
                BoutonDiscret(stringResource(R.string.baby_remote_disable), onClick = {
                    edit { it.copy(serverUrl = null, enrollmentToken = null, remoteEnrolled = false) }
                    check = null
                })
            }
        }
        if (cfg.serverUrl == null) Aide(stringResource(R.string.baby_remote_disabled))
    }
}

/** L'état de la connexion au NAS, en une ligne : vert si tout va bien, corail sinon. */
@Composable
private fun RemoteStatusLine(state: BabySnapshot, check: NasCheckResult?, checking: Boolean) {
    if (state.running) {
        when (state.remote) {
            RemoteStatus.ONLINE -> Sceau(stringResource(R.string.baby_remote_online), icone = BabyphoneIcons.Nas)
            RemoteStatus.CONNECTING, RemoteStatus.DISABLED -> Aide(stringResource(R.string.baby_remote_connecting))
            RemoteStatus.OFFLINE -> Bandeau(titre = stringResource(R.string.baby_remote_offline, state.remoteDetail.orEmpty()), icone = BabyphoneIcons.Nas)
            RemoteStatus.REFUSED -> Bandeau(titre = stringResource(R.string.baby_remote_refused, state.remoteDetail.orEmpty()), icone = BabyphoneIcons.Nas)
        }
        return
    }
    when {
        checking -> Aide(stringResource(R.string.baby_remote_checking))
        check == null -> Aide(stringResource(R.string.baby_remote_unchecked))
        check is NasCheckResult.Online -> Sceau(stringResource(R.string.baby_remote_check_ok), icone = BabyphoneIcons.Nas)
        check is NasCheckResult.Refused -> Bandeau(titre = stringResource(R.string.baby_remote_refused, check.code), icone = BabyphoneIcons.Nas)
        check is NasCheckResult.Unreachable -> Bandeau(titre = stringResource(R.string.baby_remote_unreachable, check.reason), icone = BabyphoneIcons.Nas)
        else -> Bandeau(titre = stringResource(R.string.baby_remote_timeout), texte = stringResource(R.string.baby_remote_timeout_text), icone = BabyphoneIcons.Nas, ton = Ton.INFO)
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
