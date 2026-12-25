package fr.penpenic.babyphone.feature.parent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.penpenic.babyphone.core.media.Soundscape
import fr.penpenic.babyphone.core.network.BabyStatus
import fr.penpenic.babyphone.core.network.CommandPayload
import fr.penpenic.babyphone.core.ui.ActionRonde
import fr.penpenic.babyphone.core.ui.Aide
import fr.penpenic.babyphone.core.ui.BabyphoneIcons
import fr.penpenic.babyphone.core.ui.Carte
import fr.penpenic.babyphone.core.ui.Puce
import fr.penpenic.babyphone.core.ui.VolumeReglage
import fr.penpenic.babyphone.core.ui.theme.Babyphone
import kotlinx.coroutines.delay

/*
 * Berceuses, vues du téléphone parent. L'arrêt est un geste de la nuit : toujours au même endroit, à côté de la
 * veilleuse, sans faire défiler ni chercher une puce parmi les autres.
 */

internal fun command(payload: CommandPayload) = ParentListenState.request(ParentRequest.Command(payload))

/** Durée d'une berceuse lancée d'ici : les bruits apaisants couvrent plus longtemps. */
internal fun lullabyMinutes(scape: Soundscape): Int = if (scape.isMelody) 15 else 30

/**
 * Commande qui lance [scape]. Un téléphone bébé à jour joue au niveau nominal et se règle par son propre volume ; un
 * plus ancien reçoit le niveau modéré d'avant, puisqu'on ne peut pas le baisser d'ici.
 */
internal fun playLullaby(scape: Soundscape, baby: BabyStatus) =
    CommandPayload(CommandPayload.LULLABY, scape = scape.name, minutes = lullabyMinutes(scape), volume = if (baby.volume == null) 0.5 else null)

/** Ce que ce téléphone bébé sait jouer : pour une version plus ancienne, un nom inconnu voudrait dire « arrêter ». */
internal fun soundscapesFor(baby: BabyStatus): List<Soundscape> = Soundscape.entries.filter { baby.volume != null || !it.recent }

/** Bouton que « Berceuse » relance : la dernière choisie, sinon celle de Brahms. */
internal fun usualLullaby(saved: String?, baby: BabyStatus): Soundscape =
    Soundscape.fromName(saved)?.takeIf { it in soundscapesFor(baby) } ?: Soundscape.BRAHMS

/**
 * Lance la dernière berceuse, ou arrête celle qui joue. L'appui répond aussitôt (« Arrêt… ») ; si le téléphone bébé ne
 * confirme pas en quelques secondes, le bouton revient et [onUnanswered] le dit, au lieu de laisser croire à un arrêt.
 */
@Composable
internal fun LullabyAction(baby: BabyStatus?, onPlay: () -> Unit, onUnanswered: (Boolean) -> Unit) {
    val playing = baby?.lullaby != null
    var stopping by remember { mutableStateOf(false) }
    LaunchedEffect(stopping, playing) {
        if (!stopping) return@LaunchedEffect
        if (playing) {
            delay(ANSWER_MS)
            onUnanswered(true)
        }
        stopping = false
    }
    if (playing) {
        ActionRonde(
            stringResource(if (stopping) R.string.parent_lullaby_stopping else R.string.parent_lullaby_stop),
            BabyphoneIcons.Arret,
            onClick = {
                onUnanswered(false)
                stopping = true
                command(CommandPayload(CommandPayload.LULLABY, scape = null))
            },
            actif = !stopping,
            enabled = !stopping,
            bascule = false,
        )
    } else {
        ActionRonde(stringResource(R.string.parent_lullaby_short), BabyphoneIcons.Berceuse, onClick = onPlay, enabled = baby != null, bascule = false)
    }
}

/** Ce qui joue, pour combien de temps, et à quel volume. */
@Composable
internal fun LullabyCard(baby: BabyStatus, playing: Soundscape, now: Long) {
    Carte {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(BabyphoneIcons.Berceuse, contentDescription = null, tint = Babyphone.colors.ambre, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(playing.label, style = MaterialTheme.typography.titleSmall)
                baby.lullabyEndsAtMillis?.let { Aide(stringResource(R.string.parent_lullaby_left, formatSince(it - now), formatTime(it))) }
            }
        }
        BabyVolume(baby)
        if (!baby.isPaused()) Aide(stringResource(R.string.parent_lullaby_detecting))
    }
}

/** Le choix du son, et le volume avant de lancer. */
@Composable
internal fun LullabyChoice(baby: BabyStatus, play: (Soundscape) -> Unit) {
    val playing = Soundscape.fromName(baby.lullaby)
    val (melodies, noises) = soundscapesFor(baby).partition { it.isMelody }
    Carte(titre = stringResource(R.string.parent_lullaby), icone = BabyphoneIcons.Berceuse) {
        listOf(R.string.parent_lullaby_melodies to melodies, R.string.parent_lullaby_noises to noises).forEach { (title, scapes) ->
            Column {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    scapes.forEach { scape -> Puce(scape.label, playing == scape, onClick = { play(scape) }) }
                }
            }
        }
        if (playing == null) BabyVolume(baby)
    }
}

@Composable
private fun BabyVolume(baby: BabyStatus) {
    val volume = baby.volume
    if (volume == null) {
        Aide(stringResource(R.string.parent_volume_old))
        return
    }
    VolumeReglage(
        stringResource(R.string.parent_volume),
        volume,
        { command(CommandPayload(CommandPayload.VOLUME, volume = it)) },
        aide = if (volume == 0.0) stringResource(R.string.parent_volume_muted) else null,
    )
}

/** Temps laissé au téléphone bébé pour confirmer l'arrêt, NAS compris. */
private const val ANSWER_MS = 6_000L
