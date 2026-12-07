package com.cmfbuds.companion.bluetooth

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Helpers for reading classic Bluetooth HFP battery events (+IPHONEACCEV)
 * and safely falling back to Android's hidden BluetoothDevice.getBatteryLevel() API.
 */
object HfpBatteryParser {
    const val APPLE_COMPANY_ID_CATEGORY = "android.bluetooth.headset.intent.category.companyid.76"
    const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
    const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"

    private const val IPHONEACCEV_KEY_BATTERY_LEVEL = 1

    /**
     * Parses +IPHONEACCEV args from BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_ARGS.
     *
     * Format: [count, key1, value1, key2, value2, ...]
     * Key 1 is battery level on a 0..9 scale, which Android maps to (v + 1) * 10 percent
     * (e.g. 9 -> 100%, 0 -> 10%).
     */
    fun parseIphoneAccevBattery(args: Array<*>?): Int? {
        if (args == null || args.size < 3) return null

        val pairCount = parseIntArg(args[0]) ?: return null
        if (pairCount <= 0) return null

        var index = 1
        var pairsRead = 0
        while (pairsRead < pairCount && index + 1 < args.size) {
            val key = parseIntArg(args[index])
            val value = parseIntArg(args[index + 1])
            if (key == IPHONEACCEV_KEY_BATTERY_LEVEL && value != null && value in 0..9) {
                return (value + 1) * 10
            }
            index += 2
            pairsRead++
        }
        return null
    }

    /**
     * Reflection fallback for BluetoothDevice.getBatteryLevel() (hidden public method on Android).
     * Wrapped in try/catch so hidden-API restrictions or OEM changes can never crash the app.
     */
    fun readBatteryLevelReflection(device: BluetoothDevice): Int? {
        return try {
            val method = BluetoothDevice::class.java.getMethod("getBatteryLevel")
            val level = method.invoke(device) as? Int
            if (level != null && level in 0..100) level else null
        } catch (_: Throwable) {
            null
        }
    }

    fun hasBluetoothConnectPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun parseIntArg(arg: Any?): Int? = when (arg) {
        is Number -> arg.toInt()
        is String -> arg.trim().toIntOrNull()
        else -> null
    }
}
