package fr.penpenic.babyphone.core.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Version de l'application installée (« 0.2.0 »), transmise au NAS pour son administration. */
object AppInfo {
    fun version(context: Context): String? = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, 0)
        }
        info.versionName
    }.getOrNull()
}
