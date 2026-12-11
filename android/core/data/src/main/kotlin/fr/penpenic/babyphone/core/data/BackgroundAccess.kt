package fr.penpenic.babyphone.core.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/**
 * Exemption de l'optimisation de batterie. Sans elle, certains fabricants (Samsung, Xiaomi, Huawei…)
 * endorment ou arrêtent la surveillance quelques minutes après l'extinction de l'écran.
 */
object BackgroundAccess {

    fun isUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /**
     * Ouvre la demande système « Autoriser l'activité en arrière-plan ».
     * Usage légitime : un babyphone doit rester actif toute la nuit, écran éteint.
     * @return false si le téléphone ne propose pas cette demande.
     */
    @SuppressLint("BatteryLife")
    fun request(context: Context): Boolean {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return listOf(direct, fallback).any { intent -> runCatching { context.startActivity(intent) }.isSuccess }
    }
}
