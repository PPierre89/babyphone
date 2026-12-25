package fr.penpenic.babyphone.feature.parent

import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.penpenic.babyphone.core.data.ListenMode
import fr.penpenic.babyphone.core.ui.Aide
import fr.penpenic.babyphone.core.ui.BabyphoneIcons
import fr.penpenic.babyphone.core.ui.BoutonDiscret
import fr.penpenic.babyphone.core.ui.BoutonPrincipal
import fr.penpenic.babyphone.core.ui.BoutonTonal
import fr.penpenic.babyphone.core.ui.Halo
import fr.penpenic.babyphone.core.ui.HaloEtat
import fr.penpenic.babyphone.core.ui.LevelMeter
import fr.penpenic.babyphone.core.ui.theme.Babyphone
import fr.penpenic.babyphone.core.ui.theme.BabyphoneTheme
import kotlinx.coroutines.delay

/** Ce qui a fait sonner le téléphone parent. */
internal enum class AlertKind { CRY, OUTAGE, STOPPED, TEST }

/**
 * Alerte sur un téléphone verrouillé : allume l'écran et s'affiche par-dessus le verrouillage. Sans cet écran, il
 * fallait déverrouiller le téléphone, à demi réveillé, pour savoir ce qui se passe et couper l'alarme.
 *
 * Elle n'ouvre rien d'autre : l'état de la chambre et l'écoute, déjà offerte par la notification. Vidéo, « Parler » et
 * réglages demandent de déverrouiller. Elle disparaît quand l'écran s'éteint ; l'alerte suivante la rouvre.
 */
class AlertActivity : ComponentActivity() {

    private var kind by mutableStateOf(AlertKind.CRY)

    /** L'alarme sonne, ou vient de sonner : il reste à la couper. */
    private var ringing by mutableStateOf(true)

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        val bars = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        // Et non `onStop` : Android y passe aussi en allumant l'écran, juste après l'ouverture.
        ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        kind = intent.alertKind()
        setContent {
            // Un téléphone qui s'allume au milieu de la nuit : toujours le thème Nuit.
            BabyphoneTheme(night = true) {
                val snapshot by ParentListenState.snapshot.collectAsStateWithLifecycle()
                // L'écoute a été arrêtée entre-temps : plus rien à montrer.
                val gone = snapshot.status == ListenStatus.IDLE && (kind == AlertKind.CRY || kind == AlertKind.OUTAGE)
                LaunchedEffect(gone) { if (gone) finish() }
                if (!gone) {
                    AlertScreen(
                        kind = kind,
                        snapshot = snapshot,
                        ringing = ringing,
                        onListen = {
                            ParentListenState.request(ParentRequest.ListenNow(true))
                            silence()
                        },
                        onSilence = {
                            silence()
                            finish()
                        },
                        onSnooze = {
                            ParentListenService.snooze(this, on = true)
                            finish()
                        },
                        onSeen = {
                            ParentListenService.acknowledge(this)
                            finish()
                        },
                        onRestart = ::restart,
                        onOpen = ::openApp,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        kind = intent.alertKind()
        ringing = true
    }

    override fun onDestroy() {
        unregisterReceiver(screenOff)
        super.onDestroy()
    }

    private fun silence() {
        getSystemService(NotificationManager::class.java).cancel(intent.getIntExtra(EXTRA_NOTIFICATION, 0))
        ringing = false
    }

    private fun restart() {
        val babyId = intent.getStringExtra(EXTRA_BABY) ?: return openApp()
        val mode = ListenMode.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_MODE) } ?: ListenMode.ALERTS_ONLY
        silence()
        ParentListenService.start(this, babyId, mode)
        finish()
    }

    /** Le reste de l'application demande de déverrouiller le téléphone. */
    private fun openApp() {
        fun open() {
            packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it) }
            finish()
        }
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) return open()
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = open()
            },
        )
    }

    internal companion object {
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_NOTIFICATION = "notification"
        private const val EXTRA_BABY = "baby"
        private const val EXTRA_MODE = "mode"

        private fun Intent.alertKind() = AlertKind.entries.firstOrNull { it.name == getStringExtra(EXTRA_KIND) } ?: AlertKind.CRY

        /** @param notificationId celle qui sonne : « Couper l'alarme » la retire. */
        fun intent(context: Context, kind: AlertKind, notificationId: Int, babyId: String?, mode: ListenMode?): PendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, AlertActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_KIND, kind.name)
                .putExtra(EXTRA_NOTIFICATION, notificationId)
                .putExtra(EXTRA_BABY, babyId)
                .putExtra(EXTRA_MODE, mode?.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/**
 * Le halo de la chambre, en direct, et deux gestes au plus. L'écran suit l'état réel : si le téléphone bébé revient
 * pendant que le parent regarde, il le voit, et il ne reste qu'à fermer.
 */
@Composable
internal fun AlertScreen(
    kind: AlertKind,
    snapshot: ListenSnapshot,
    ringing: Boolean,
    onListen: () -> Unit,
    onSilence: () -> Unit,
    onSnooze: () -> Unit,
    onSeen: () -> Unit,
    onRestart: () -> Unit,
    onOpen: () -> Unit,
) {
    val colors = Babyphone.colors
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    // Le niveau sonore en direct : bébé pleure-t-il encore ? Sans avoir à ouvrir le son.
    LifecycleResumeEffect(Unit) {
        ParentListenState.setDashboardVisible(true)
        onPauseOrDispose { ParentListenState.setDashboardVisible(false) }
    }
    val level by ParentListenState.level.collectAsStateWithLifecycle()
    val live = kind == AlertKind.CRY || kind == AlertKind.OUTAGE || (kind == AlertKind.STOPPED && snapshot.status != ListenStatus.IDLE)

    val stopped = kind == AlertKind.STOPPED

    val status: @Composable ColumnScope.() -> Unit = {
        val title = when {
            live -> snapshot.babyName.orEmpty()
            stopped -> stringResource(R.string.parent_stopped_title)
            else -> stringResource(R.string.parent_alert_test_title)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, color = colors.encre)
        if (live) {
            val content = haloContent(snapshot, now)
            Halo(etat = content.etat, mot = stringResource(content.mot), dessus = content.dessus?.let { stringResource(it) }, dessous = content.dessous, attenue = true)
        } else {
            Halo(etat = if (stopped) HaloEtat.INJOIGNABLE else HaloEtat.PLEURS, mot = stringResource(if (stopped) R.string.parent_halo_stopped else R.string.parent_halo_test), attenue = true)
        }
    }
    val actions: @Composable ColumnScope.() -> Unit = {
        if (live) {
            if (!level.isStale(now)) {
                LevelMeter(level, stringResource(R.string.parent_noise_title), Modifier.padding(horizontal = 32.dp), showHistory = false)
            }
            // Une panne terminée a déjà coupé son alarme.
            LiveActions(snapshot, ringing && kind == AlertKind.CRY, onListen, onSilence, onSnooze.takeIf { kind == AlertKind.CRY && snapshot.snoozedUntilMillis == null }, onSeen)
        } else {
            Aide(stringResource(if (stopped) R.string.parent_stopped_screen else R.string.parent_alert_test_text), textAlign = TextAlign.Center)
            if (stopped) BoutonPrincipal(stringResource(R.string.parent_restart), onRestart, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Ecoute)
            BoutonTonal(stringResource(R.string.parent_alarm_silence), onSilence, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Cloche)
        }
        BoutonDiscret(stringResource(R.string.parent_open_app), onOpen)
    }

    val window = LocalWindowInfo.current.containerSize
    Box(Modifier.fillMaxSize().background(colors.noirVeille).safeDrawingPadding()) {
        if (window.width > window.height) {
            // Téléphone posé sur le côté : les gestes à droite du halo, et non sous le bord de l'écran.
            Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                AlertColumn(Modifier.weight(1f), status)
                AlertColumn(Modifier.weight(1f), actions)
            }
        } else {
            AlertColumn(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                status()
                actions()
            }
        }
    }
}

/** Centrée, et qui défile si une très grande police ne laisse pas la place. */
@Composable
private fun AlertColumn(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        content = content,
    )
}

@Composable
private fun LiveActions(snapshot: ListenSnapshot, ringing: Boolean, onListen: () -> Unit, onSilence: () -> Unit, onSnooze: (() -> Unit)?, onSeen: () -> Unit) {
    if (snapshot.outage() != null) {
        Aide(stringResource(R.string.parent_seen_hint), textAlign = TextAlign.Center)
        BoutonPrincipal(stringResource(R.string.parent_seen), onSeen, Modifier.fillMaxWidth())
        return
    }
    // Sans liaison, la demande se perdrait : le halo dit « Coupure », et l'écoute sera proposée au retour.
    val canListen = snapshot.status == ListenStatus.WATCHING && snapshot.mode == ListenMode.ALERTS_ONLY && !snapshot.listenNow
    if (canListen) BoutonPrincipal(stringResource(R.string.parent_listen_room), onListen, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Ecoute)
    // Reporter reste offert après « Écouter » : on entend la chambre, inutile que l'alarme sonne par-dessus.
    onSnooze?.let { BoutonTonal(stringResource(R.string.parent_snooze), it, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Report) }
    if (ringing) {
        BoutonTonal(stringResource(R.string.parent_alarm_silence), onSilence, Modifier.fillMaxWidth(), icone = BabyphoneIcons.Cloche)
        Aide(stringResource(R.string.parent_alarm_again), textAlign = TextAlign.Center)
    } else {
        BoutonTonal(stringResource(R.string.parent_close), onSilence, Modifier.fillMaxWidth())
    }
}
