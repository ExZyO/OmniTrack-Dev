package com.omnitrack.app.data.reader.tts

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.io.File

internal data class FishPregenDeviceState(
    val isOnline: Boolean,
    val isUnmetered: Boolean,
    val isCharging: Boolean,
    val isLowBattery: Boolean,
    val isPowerSaveMode: Boolean,
    val availableStorageBytes: Long
)

object FishPregenBatteryHelper {

    const val MIN_FREE_STORAGE_BYTES = 64L * 1024L * 1024L // 64 MB safety floor
    const val LOW_BATTERY_THRESHOLD_PCT = 15

    fun isSamsungDevice(): Boolean =
        Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(true)
    }

    fun shouldShowBatteryGuidance(context: Context, dismissed: Boolean): Boolean {
        if (dismissed) return false
        return !isIgnoringBatteryOptimizations(context)
    }

    fun batteryGuidanceMessage(): String = if (isSamsungDevice()) {
        "Samsung battery management can pause background generation when the screen is off. Set OmniTrack to Unrestricted in Battery settings."
    } else {
        "Android battery optimization may pause long background generation. Allow Unrestricted battery use for reliable completion."
    }

    /**
     * Opens system Battery Optimization / App Details settings without requiring the
     * Play-restricted REQUEST_IGNORE_BATTERY_OPTIMIZATIONS permission.
     */
    fun createBatterySettingsIntent(context: Context): Intent {
        val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val optSettings = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (isSamsungDevice()) {
            // Samsung App Info -> Battery -> Unrestricted is the most direct path on One UI.
            appDetails
        } else if (optSettings.resolveActivity(context.packageManager) != null) {
            optSettings
        } else {
            appDetails
        }
    }

    fun createNotificationSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun areNotificationsAllowed(context: Context): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    internal fun captureDeviceState(context: Context): FishPregenDeviceState {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNet = cm?.activeNetwork
        val caps = if (activeNet != null) cm.getNetworkCapabilities(activeNet) else null
        val isOnline = caps != null &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val isUnmetered = isOnline &&
            (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true ||
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true)

        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isCharging = plugged != 0
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val pct = if (level >= 0) (level * 100) / scale else 100
        val isLowBattery = !isCharging && pct <= LOW_BATTERY_THRESHOLD_PCT

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isPowerSave = pm?.isPowerSaveMode == true

        val targetDir = File(context.filesDir, TtsCacheManager.PINNED_ROOT_DIR_NAME).apply {
            if (!exists()) parentFile?.mkdirs()
        }
        val statPath = if (targetDir.exists()) targetDir.path else context.filesDir.path
        val freeBytes = runCatching { StatFs(statPath).availableBytes }.getOrDefault(Long.MAX_VALUE)

        return FishPregenDeviceState(
            isOnline = isOnline,
            isUnmetered = isUnmetered,
            isCharging = isCharging,
            isLowBattery = isLowBattery,
            isPowerSaveMode = isPowerSave,
            availableStorageBytes = freeBytes
        )
    }
}
