package fr.penpenic.babyphone.feature.parent

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import fr.penpenic.babyphone.core.crypto.Secrets
import fr.penpenic.babyphone.core.crypto.SignatureVerifier
import fr.penpenic.babyphone.core.data.AlertFilter
import fr.penpenic.babyphone.core.data.AppInfo
import fr.penpenic.babyphone.core.data.BabyphoneStore
import fr.penpenic.babyphone.core.data.DeviceNames
import fr.penpenic.babyphone.core.data.LocalConfig
import fr.penpenic.babyphone.core.data.PairedDevice
import fr.penpenic.babyphone.core.data.ThemeMode
import fr.penpenic.babyphone.core.ui.Aide
import fr.penpenic.babyphone.core.ui.BabyphoneIcons
import fr.penpenic.babyphone.core.ui.BoutonDiscret
import fr.penpenic.babyphone.core.ui.BoutonTonal
import fr.penpenic.babyphone.core.ui.Carte
import fr.penpenic.babyphone.core.ui.ChampNom
import fr.penpenic.babyphone.core.ui.Confirmation
import fr.penpenic.babyphone.core.ui.Empreinte
import fr.penpenic.babyphone.core.ui.EnTetePage
import fr.penpenic.babyphone.core.ui.Puces
import fr.penpenic.babyphone.core.ui.Sceau
import fr.penpenic.babyphone.core.ui.Separateur
import fr.penpenic.babyphone.core.ui.theme.Babyphone
import kotlinx.coroutines.launch

/**
 * Page Réglages du téléphone parent, ouverte par l'icône de l'accueil : les alertes, l'écoute, l'affichage,
 * ce téléphone (son nom), les téléphones bébé appairés et l'application. L'accueil ne garde que l'écoute et le journal.
 */
@Composable
internal fun ParentSettingsPage(cfg: LocalConfig, onBack: () -> Unit, onPair: () -> Unit, onChangeRole: () -> Unit) {
    val context = LocalContext.current
    val store = remember { BabyphoneStore.get(context) }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)

    EnTetePage(titre = stringResource(R.string.parent_settings), retour = stringResource(R.string.parent_back), onRetour = onBack)
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        AlertSettings()

        Carte(titre = stringResource(R.string.parent_section_listening), icone = BabyphoneIcons.Ecoute) {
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
        }

        Carte(titre = stringResource(R.string.parent_theme), icone = BabyphoneIcons.ModeNuit) {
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
        }

        Carte(titre = stringResource(R.string.parent_section_phone), icone = BabyphoneIcons.Telephone) {
            ChampNom(
                nom = cfg.deviceName,
                libelle = stringResource(R.string.parent_my_name),
                enregistrer = stringResource(R.string.parent_save),
                enregistre = stringResource(R.string.parent_name_saved),
                aide = stringResource(R.string.parent_name_hint),
                onEnregistrer = { name -> DeviceNames.clean(name)?.let { clean -> scope.launch { store.update { it.copy(deviceName = clean) } } } },
            )
        }

        PairedBabies(cfg, onPair)

        Carte(titre = stringResource(R.string.parent_section_app), icone = BabyphoneIcons.Reglages) {
            AppInfo.version(context)?.let { Aide(stringResource(R.string.parent_version, it)) }
            BoutonDiscret(stringResource(R.string.parent_change_role), onClick = onChangeRole, icone = BabyphoneIcons.Echanger)
        }
    }
}

@Composable
private fun PairedBabies(cfg: LocalConfig, onPair: () -> Unit) {
    val context = LocalContext.current
    val store = remember { BabyphoneStore.get(context) }
    val scope = rememberCoroutineScope()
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
                    if (baby.serverUrl != null) Sceau(stringResource(R.string.parent_baby_remote), icone = BabyphoneIcons.Nas)
                    Secrets.unb64(baby.publicKey)?.let(SignatureVerifier::fingerprint)?.let { Empreinte(it) }
                }
                BoutonDiscret(stringResource(R.string.parent_forget), onClick = { forgetting = baby }, couleur = Babyphone.colors.corail)
            }
        }
        BoutonTonal(stringResource(R.string.parent_pair_another), onPair, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Plus)
    }
}
