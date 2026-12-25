package fr.penpenic.babyphone.feature.parent

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri

/**
 * Alertes du téléphone parent. Elles doivent réveiller, y compris téléphone en silencieux :
 * - le son joue sur le volume « alarme », qui n'est pas coupé par le mode silencieux ou vibreur ;
 * - catégorie alarme, qui passe le mode Ne pas déranger quand les alarmes y sont autorisées (réglage par défaut),
 *   et partout si l'utilisateur a donné l'accès au mode Ne pas déranger ;
 * - écran d'alerte pour les pleurs et les pannes ([AlertActivity]) : il s'allume même téléphone verrouillé.
 */
internal object ParentAlerts {
    /** Nouveau canal : le son d'un canal existant ne peut plus être changé par l'application. */
    private const val CHANNEL_ID = "parent_alerts_alarm"
    private const val OLD_CHANNEL_ID = "parent_alerts"
    const val TEST_NOTIFICATION_ID = 6

    private val alarmAudio: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private fun ensureChannel(context: Context): NotificationManager {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel(OLD_CHANNEL_ID)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.parent_alert_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.parent_alert_channel_description)
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), alarmAudio)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 600, 300, 600, 300, 600)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
                // Pris en compte seulement si l'utilisateur a accordé l'accès au mode Ne pas déranger.
                setBypassDnd(true)
            },
        )
        return manager
    }

    /**
     * @param screen écran d'alerte à afficher par-dessus le verrouillage (si Android l'autorise), en plus de la
     *   notification ; `null` pour ce qui peut attendre le matin.
     * @param actions boutons facultatifs (« Écouter », « Reporter 10 min », « J'ai vu »).
     * @param dismissed envoyé quand l'utilisateur balaie la notification.
     */
    fun post(
        context: Context,
        id: Int,
        title: String,
        text: String,
        screen: PendingIntent?,
        actions: List<Pair<String, PendingIntent>> = emptyList(),
        dismissed: PendingIntent? = null,
    ) {
        val manager = ensureChannel(context)
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, id, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(fr.penpenic.babyphone.core.data.R.drawable.ic_stat_babyphone)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setDeleteIntent(dismissed)
        if (screen != null) {
            if (fullScreenAllowed(context)) builder.setFullScreenIntent(screen, true)
            // Android n'ouvre l'écran d'alerte que pour une nouvelle notification, pas pour une mise à jour : sans ce
            // retrait, les alertes suivantes sonnaient écran noir.
            manager.cancel(id)
        }
        actions.forEach { (label, intent) -> builder.addAction(0, label, intent) }
        manager.notify(id, builder.build())
    }

    /** Alerte d'essai, réglée comme une vraie : pour vérifier le volume avant la nuit. */
    fun test(context: Context) = post(
        context,
        TEST_NOTIFICATION_ID,
        context.getString(R.string.parent_alert_test_title),
        context.getString(R.string.parent_alert_test_text),
        screen = AlertActivity.intent(context, AlertKind.TEST, TEST_NOTIFICATION_ID, babyId = null, mode = null),
    )

    /**
     * Une alerte peut-elle sonner ? Non si les notifications de l'application sont refusées, ou si le canal des
     * alertes a été coupé ou mis en silencieux dans les réglages du téléphone.
     */
    fun canAlert(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannel(CHANNEL_ID) ?: return true // créé à la première alerte
        return channel.importance >= NotificationManager.IMPORTANCE_DEFAULT
    }

    /** Réglages à ouvrir quand [canAlert] est faux : ceux du canal s'il est seul en cause, sinon ceux de l'application. */
    fun alertSettings(context: Context): Intent {
        val appEnabled = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        val action = if (appEnabled) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS else Settings.ACTION_APP_NOTIFICATION_SETTINGS
        return Intent(action)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .apply { if (appEnabled) putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID) }
    }

    /** Android 14+ : l'affichage plein écran demande une autorisation que l'utilisateur peut retirer. */
    fun fullScreenAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    fun dndAccess(context: Context): Boolean = context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    fun fullScreenSettings(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:${context.packageName}".toUri())
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }

    fun dndSettings(): Intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
}
