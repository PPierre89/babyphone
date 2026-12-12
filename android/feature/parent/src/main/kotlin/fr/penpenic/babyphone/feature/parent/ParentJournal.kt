package fr.penpenic.babyphone.feature.parent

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
import androidx.compose.runtime.mutableIntStateOf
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
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

private val nightFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRANCE)

/**
 * Journal de la nuit : résumé (réveils, activité, plus long calme) et chronologie des alertes, nuit par nuit.
 * Gardé 14 jours sur ce téléphone seulement ; partageable en texte (avec un pédiatre, par exemple).
 */
@Composable
internal fun JournalCard(babyId: String?, now: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { JournalStore.get(context) }
    val all by store.events.collectAsStateWithLifecycle()
    val events = if (babyId == null) all else all.filter { it.babyId == babyId }
    val nights = remember(events, now / 60_000) { NightJournal.nights(events, now) }
    var selected by remember { mutableIntStateOf(0) }
    var showAll by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.journal_title), style = MaterialTheme.typography.titleMedium)
            if (nights.isEmpty()) {
                Text(stringResource(R.string.journal_empty), style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            val index = selected.coerceIn(0, nights.lastIndex)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                nights.take(7).forEachIndexed { i, n ->
                    FilterChip(selected = i == index, onClick = { selected = i; showAll = false }, label = { Text(nightLabel(n)) })
                }
            }
            val night = nights[index]
            SummaryRow(stringResource(R.string.journal_wakeups), night.wakeUps.toString())
            SummaryRow(stringResource(R.string.journal_episodes), stringResource(R.string.journal_episodes_value, night.episodes.size, formatMinutes(night.activeMinutes)))
            SummaryRow(stringResource(R.string.journal_longest_calm), formatMinutes(night.longestCalmMinutes))
            SummaryRow(stringResource(R.string.journal_monitored), formatMinutes(night.monitoredMinutes))
            if (night.interruptions > 0) SummaryRow(stringResource(R.string.journal_interruptions), night.interruptions.toString())

            HorizontalDivider()
            val timeline = night.events.reversed()
            (if (showAll) timeline else timeline.take(8)).forEach { e ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(time(e.at), style = MaterialTheme.typography.bodyMedium)
                    Text(eventLabel(context, e), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (!showAll && timeline.size > 8) TextButton(onClick = { showAll = true }) { Text(stringResource(R.string.journal_show_all, timeline.size)) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { share(context, night) }) { Text(stringResource(R.string.journal_share)) }
                TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.journal_clear)) }
            }
            Text(stringResource(R.string.journal_privacy), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.journal_clear)) },
            text = { Text(stringResource(R.string.journal_clear_confirm)) },
            confirmButton = { TextButton(onClick = { store.clear(); confirmClear = false; selected = 0 }) { Text(stringResource(R.string.journal_clear)) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.parent_cancel)) } },
        )
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium)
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
