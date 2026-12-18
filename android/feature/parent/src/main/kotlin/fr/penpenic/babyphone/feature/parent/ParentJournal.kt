package fr.penpenic.babyphone.feature.parent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import fr.penpenic.babyphone.core.ui.Aide
import fr.penpenic.babyphone.core.ui.BabyphoneIcons
import fr.penpenic.babyphone.core.ui.BoutonDiscret
import fr.penpenic.babyphone.core.ui.BoutonTonal
import fr.penpenic.babyphone.core.ui.Carte
import fr.penpenic.babyphone.core.ui.LigneInfo
import fr.penpenic.babyphone.core.ui.Puce
import fr.penpenic.babyphone.core.ui.Separateur
import fr.penpenic.babyphone.core.ui.theme.Babyphone
import fr.penpenic.babyphone.core.ui.theme.BabyphoneTextStyles
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.penpenic.babyphone.core.data.journal.JournalEvent
import fr.penpenic.babyphone.core.data.journal.JournalKind
import fr.penpenic.babyphone.core.data.journal.JournalStore
import fr.penpenic.babyphone.core.data.journal.NightJournal
import fr.penpenic.babyphone.core.data.journal.NightSummary
import java.text.DateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

private val nightFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRANCE)

/**
 * Journal de la nuit : résumé (réveils, activité, plus long calme) et chronologie des alertes, nuit par nuit.
 * Gardé 14 jours sur ce téléphone seulement ; partageable en texte (avec un pédiatre, par exemple).
 */
/**
 * @param live la surveillance de ce bébé tourne en ce moment (tableau de bord) : la nuit en cours compte jusqu'à
 *   maintenant. Sinon (accueil), une écoute sans fin enregistrée s'arrête à sa dernière trace.
 */
@Composable
internal fun JournalCard(babyId: String?, now: Long, modifier: Modifier = Modifier, live: Boolean = false) {
    val context = LocalContext.current
    val store = remember { JournalStore.get(context) }
    val all by store.events.collectAsStateWithLifecycle()
    val events = remember(all, babyId) { if (babyId == null) all else all.filter { it.babyId == babyId } }
    val nights = remember(events, now / 60_000, live) { NightJournal.nights(events, now, live = live) }
    // La nuit choisie est retenue par sa date, pas par sa position : à midi, une nouvelle nuit s'ajoute en tête.
    var selected by remember(babyId) { mutableStateOf<LocalDate?>(null) }
    var showAll by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    Carte(modifier, titre = stringResource(R.string.journal_title), icone = BabyphoneIcons.Journal) {
        if (nights.isEmpty()) {
            Aide(stringResource(R.string.journal_empty))
            return@Carte
        }
        val index = nights.indexOfFirst { it.night == selected }.coerceAtLeast(0)
        if (nights.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                nights.take(7).forEachIndexed { i, n ->
                    // La première puce suit toujours la nuit en cours.
                    Puce(nightLabel(n), i == index, onClick = { selected = if (i == 0) null else n.night; showAll = false })
                }
            }
        } else {
            Aide(nightLabel(nights[index]))
        }
        val night = nights[index]
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigFigure(night.wakeUps.toString(), stringResource(R.string.journal_wakeups), Modifier.weight(1f))
            BigFigure(formatMinutes(night.longestCalmMinutes), stringResource(R.string.journal_longest_calm), Modifier.weight(1.2f))
            BigFigure(night.interruptions.toString(), stringResource(R.string.journal_interruptions), Modifier.weight(1f))
        }
        LigneInfo(stringResource(R.string.journal_episodes), stringResource(R.string.journal_episodes_value, night.episodes.size, formatMinutes(night.activeMinutes)))
        LigneInfo(stringResource(R.string.journal_monitored), formatMinutes(night.monitoredMinutes))

        Separateur()
        val timeline = night.events.reversed()
        Column {
            (if (showAll) timeline else timeline.take(8)).forEach { e -> TimelineRow(time(e.at), eventLabel(context, e), e.kind) }
        }
        if (!showAll && timeline.size > 8) BoutonDiscret(stringResource(R.string.journal_show_all, timeline.size), onClick = { showAll = true })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BoutonTonal(stringResource(R.string.journal_share), { share(context, night) })
            BoutonDiscret(stringResource(R.string.journal_clear), onClick = { confirmClear = true }, couleur = Babyphone.colors.corail)
        }
        Aide(stringResource(R.string.journal_privacy))
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.journal_clear)) },
            text = { Text(stringResource(R.string.journal_clear_confirm)) },
            confirmButton = { TextButton(onClick = { store.clear(); confirmClear = false; selected = null }) { Text(stringResource(R.string.journal_clear)) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.parent_cancel)) } },
        )
    }
}

/** Un grand chiffre du résumé, en Fraunces, et sa légende. */
@Composable
private fun BigFigure(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = BabyphoneTextStyles.grandChiffre, maxLines = 1)
        Aide(label)
    }
}

/** Une ligne de la chronologie : heure, point d'état, libellé. */
@Composable
private fun TimelineRow(time: String, label: String, kind: JournalKind) {
    val colors = Babyphone.colors
    val dot = when (kind) {
        JournalKind.CRY, JournalKind.LOST -> colors.corail
        JournalKind.NOISE, JournalKind.MOTION, JournalKind.BATTERY -> colors.ambre
        JournalKind.START, JournalKind.BACK -> colors.sauge
        JournalKind.STOP -> colors.encreDouce
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(time, style = BabyphoneTextStyles.chiffres.copy(fontSize = MaterialTheme.typography.labelLarge.fontSize), color = colors.encreDouce, maxLines = 1, softWrap = false, modifier = Modifier.widthIn(min = 52.dp))
        Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

private fun nightLabel(n: NightSummary): String = nightFormat.format(n.night).replaceFirstChar { it.uppercase() }

private fun time(at: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))

internal fun formatMinutes(minutes: Int): String = when {
    minutes >= 60 -> String.format(Locale.FRANCE, "%d h %02d", minutes / 60, minutes % 60)
    else -> "$minutes min"
}

private fun eventLabel(context: Context, e: JournalEvent): String {
    val label = context.getString(
        when (e.kind) {
            JournalKind.CRY -> R.string.journal_kind_cry
            JournalKind.NOISE -> R.string.journal_kind_noise
            JournalKind.MOTION -> R.string.journal_kind_motion
            JournalKind.LOST -> R.string.journal_kind_lost
            JournalKind.BACK -> R.string.journal_kind_back
            JournalKind.BATTERY -> R.string.journal_kind_battery
            JournalKind.START -> R.string.journal_kind_start
            JournalKind.STOP -> R.string.journal_kind_stop
        },
    )
    return e.detail?.let { "$label ($it)" } ?: label
}

private fun share(context: Context, night: NightSummary) {
    val text = buildString {
        appendLine(context.getString(R.string.journal_share_title, nightLabel(night)))
        appendLine(context.getString(R.string.journal_wakeups) + " : " + night.wakeUps)
        appendLine(context.getString(R.string.journal_episodes) + " : " + context.getString(R.string.journal_episodes_value, night.episodes.size, formatMinutes(night.activeMinutes)))
        appendLine(context.getString(R.string.journal_longest_calm) + " : " + formatMinutes(night.longestCalmMinutes))
        appendLine(context.getString(R.string.journal_monitored) + " : " + formatMinutes(night.monitoredMinutes))
        appendLine()
        night.events.forEach { appendLine(time(it.at) + "  " + eventLabel(context, it)) }
    }
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.journal_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
