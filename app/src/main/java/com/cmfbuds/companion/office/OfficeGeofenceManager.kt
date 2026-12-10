package com.cmfbuds.companion.office

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.cmfbuds.companion.data.AppPreferences
import com.cmfbuds.companion.data.GateTriggerMode
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

/**
 * Manages the Play Services GeofencingClient registration, current GPS capture,
 * two-step location permissions, battery optimization checks, and Wi-Fi SSID reading.
 */
object OfficeGeofenceManager {
    private const val GEOFENCE_ID = "office_gate"
    private const val GEOFENCE_REQUEST_CODE = 301
    private const val LOITERING_DELAY_MS = 30_000

    fun hasFineLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    fun hasBackgroundLocationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    @SuppressLint("MissingPermission")
    fun captureCurrentLocation(
        context: Context,
        onResult: (lat: Double?, lng: Double?, errorMessage: String?) -> Unit
    ) {
        if (!hasFineLocationPermission(context)) {
            onResult(null, null, "Location permission required")
            return
        }

        val fusedClient = LocationServices.getFusedLocationProviderClient(context)
        fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { location ->
                if (location != null) {
                    onResult(location.latitude, location.longitude, null)
                } else {
                    fusedClient.lastLocation
                        .addOnSuccessListener { last ->
                            if (last != null) {
                                onResult(last.latitude, last.longitude, null)
                            } else {
                                onResult(null, null, "Turn on GPS and try again")
                            }
                        }
                        .addOnFailureListener { err ->
                            onResult(null, null, err.message ?: "Could not read GPS location")
                        }
                }
            }
            .addOnFailureListener { err ->
                onResult(null, null, err.message ?: "Could not read GPS location")
            }
    }

    @SuppressLint("MissingPermission")
    fun syncGeofence(context: Context) {
        val state = AppPreferences.loadOfficeGateState(context)
        val client = LocationServices.getGeofencingClient(context)
        val pendingIntent = buildPendingIntent(context)

        val needsGeofence = state.enabled &&
            (state.triggerMode == GateTriggerMode.GEOFENCE || state.triggerMode == GateTriggerMode.BOTH)

        if (!needsGeofence) {
            client.removeGeofences(pendingIntent)
            if (state.enabled && state.triggerMode == GateTriggerMode.WIFI) {
                AppPreferences.updateOfficeGateState(context) { prev ->
                    prev.copy(statusText = "Wi-Fi trigger active (${prev.officeWifiSsid.ifBlank { "no SSID set" }})")
                }
            }
            return
        }

        val lat = state.latitude
        val lng = state.longitude
        if (lat == null || lng == null) {
            client.removeGeofences(pendingIntent)
            AppPreferences.updateOfficeGateState(context) { prev ->
                prev.copy(statusText = "Set gate coordinates to arm geofence")
            }
            return
        }

        if (!hasFineLocationPermission(context) || !hasBackgroundLocationPermission(context)) {
            client.removeGeofences(pendingIntent)
            AppPreferences.updateOfficeGateState(context) { prev ->
                prev.copy(statusText = "Grant \"Allow all the time\" location to arm geofence")
            }
            return
        }

        val geofence = Geofence.Builder()
            .setRequestId(GEOFENCE_ID)
            .setCircularRegion(lat, lng, state.radiusMeters.coerceIn(100f, 300f))
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(
                Geofence.GEOFENCE_TRANSITION_ENTER or
                    Geofence.GEOFENCE_TRANSITION_EXIT or
                    Geofence.GEOFENCE_TRANSITION_DWELL
            )
            .setLoiteringDelay(LOITERING_DELAY_MS)
            .setNotificationResponsiveness(15_000)
            .build()

        val request = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofence(geofence)
            .build()

        client.removeGeofences(pendingIntent).addOnCompleteListener {
            try {
                client.addGeofences(request, pendingIntent)
                    .addOnSuccessListener {
                        AppPreferences.updateOfficeGateState(context) { prev ->
                            val modeTag = if (prev.triggerMode == GateTriggerMode.BOTH) "Geofence + Wi-Fi" else "Geofence"
                            prev.copy(statusText = "$modeTag armed (${prev.radiusMeters.toInt()} m radius)")
                        }
                    }
                    .addOnFailureListener { err ->
                        AppPreferences.updateOfficeGateState(context) { prev ->
                            prev.copy(statusText = "Geofence failed: ${err.message ?: err.javaClass.simpleName}")
                        }
                    }
            } catch (t: Throwable) {
                AppPreferences.updateOfficeGateState(context) { prev ->
                    prev.copy(statusText = "Geofence error: ${t.message}")
                }
            }
        }
    }

    /**
     * Reads the current connected Wi-Fi SSID (requires Fine Location on Android 10+).
     */
    @Suppress("DEPRECATION")
    fun readCurrentWifiSsid(context: Context): String? {
        if (!hasFineLocationPermission(context)) return null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val activeNetwork = cm?.activeNetwork
                val caps = cm?.getNetworkCapabilities(activeNetwork)
                val wifiInfo = caps?.transportInfo as? WifiInfo
                val ssid = normalizeSsid(wifiInfo?.ssid)
                if (ssid != null) return ssid
            } catch (_: Throwable) {
            }
        }

        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            normalizeSsid(wm?.connectionInfo?.ssid)
        } catch (_: Throwable) {
            null
        }
    }

    fun normalizeSsid(rawSsid: String?): String? {
        if (rawSsid.isNullOrBlank()) return null
        val cleaned = rawSsid.trim().removeSurrounding("\"")
        if (cleaned.isBlank() || cleaned.equals("<unknown ssid>", ignoreCase = true)) {
            return null
        }
        return cleaned
    }

    private fun buildPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, GeofenceTransitionReceiver::class.java)
        // GeofencingClient requires FLAG_MUTABLE on Android 12+ to fill transition extras.
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(context, GEOFENCE_REQUEST_CODE, intent, flags)
    }
}
