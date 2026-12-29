package com.example.orion.engine

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs

/**
 * Real Android device status reader covering OS version, hardware model,
 * battery telemetry, network connectivity, RAM, and storage.
 */
class DeviceStatusController(private val context: Context) {

    fun getAndroidVersion(): Map<String, String> = mapOf(
        "android_release" to Build.VERSION.RELEASE.orEmpty(),
        "sdk_int" to Build.VERSION.SDK_INT.toString(),
        "codename" to Build.VERSION.CODENAME.orEmpty(),
        "security_patch" to Build.VERSION.SECURITY_PATCH.orEmpty(),
        "build_id" to Build.ID.orEmpty(),
        "incremental" to Build.VERSION.INCREMENTAL.orEmpty(),
    )

    fun getDeviceModel(): Map<String, String> = mapOf(
        "manufacturer" to Build.MANUFACTURER.orEmpty(),
        "brand" to Build.BRAND.orEmpty(),
        "model" to Build.MODEL.orEmpty(),
        "device" to Build.DEVICE.orEmpty(),
        "hardware" to Build.HARDWARE.orEmpty(),
        "supported_abis" to Build.SUPPORTED_ABIS.joinToString(","),
    )

    fun getBatteryStatus(): Map<String, String> {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val stickyIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val capacity = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
            ?: run {
                val level = stickyIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = stickyIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                if (level >= 0 && scale > 0) (level * 100) / scale else -1
            }

        val statusInt = stickyIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val isCharging = bm?.isCharging ?: (
            statusInt == BatteryManager.BATTERY_STATUS_CHARGING ||
                statusInt == BatteryManager.BATTERY_STATUS_FULL
            )

        val plugInt = stickyIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val plugType = when (plugInt) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && plugInt == BatteryManager.BATTERY_PLUGGED_DOCK) "Dock" else "None"
        }

        val healthInt = stickyIntent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
            ?: BatteryManager.BATTERY_HEALTH_UNKNOWN
        val health = when (healthInt) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "OverVoltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Unknown"
        }

        val tempTenthsC = stickyIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val tempC = if (tempTenthsC != null && tempTenthsC != Int.MIN_VALUE) {
            String.format("%.1f", tempTenthsC / 10.0)
        } else "Unknown"

        return mapOf(
            "battery_percent" to capacity.toString(),
            "is_charging" to isCharging.toString(),
            "plug_type" to plugType,
            "health" to health,
            "temperature_c" to tempC,
        )
    }

    fun getNetworkStatus(): Map<String, String> {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNetwork = cm?.activeNetwork
        val caps = activeNetwork?.let { cm.getNetworkCapabilities(it) }

        val transport = when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            else -> "other"
        }

        val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val metered = cm?.isActiveNetworkMetered == true

        return mapOf(
            "connected" to (caps != null && hasInternet).toString(),
            "transport" to transport,
            "validated" to validated.toString(),
            "metered" to metered.toString(),
        )
    }

    fun getCombinedStatus(): Map<String, String> {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availRamMb = memInfo.availMem / (1024L * 1024L)

        val storageMap = runCatching {
            val stat = StatFs(context.filesDir.absolutePath)
            val freeMb = (stat.availableBlocksLong * stat.blockSizeLong) / (1024L * 1024L)
            val totalMb = (stat.blockCountLong * stat.blockSizeLong) / (1024L * 1024L)
            mapOf("storage_free_mb" to freeMb.toString(), "storage_total_mb" to totalMb.toString())
        }.getOrDefault(emptyMap())

        return buildMap {
            putAll(getAndroidVersion())
            putAll(getDeviceModel())
            putAll(getBatteryStatus())
            putAll(getNetworkStatus())
            put("ram_total_mb", totalRamMb.toString())
            put("ram_available_mb", availRamMb.toString())
            put("low_memory", memInfo.lowMemory.toString())
            putAll(storageMap)
        }
    }
}
