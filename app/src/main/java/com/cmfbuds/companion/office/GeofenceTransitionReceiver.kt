package com.cmfbuds.companion.office

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.cmfbuds.companion.data.AppPreferences
import com.cmfbuds.companion.data.GateTriggerMode
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent

/**
 * Receives Play Services geofence ENTER / DWELL / EXIT transitions for the office gate.
 */
class GeofenceTransitionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val state = AppPreferences.loadOfficeGateState(context)
        if (!state.enabled) return
        if (state.triggerMode == GateTriggerMode.WIFI) return

        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            AppPreferences.updateOfficeGateState(context) { prev ->
                prev.copy(statusText = "Geofence event error code ${event.errorCode}")
            }
            return
        }

        when (event.geofenceTransition) {
            Geofence.GEOFENCE_TRANSITION_ENTER,
            Geofence.GEOFENCE_TRANSITION_DWELL -> {
                OfficeVolumeController.onEnterOfficeGate(context, source = "Geofence")
            }
            Geofence.GEOFENCE_TRANSITION_EXIT -> {
                OfficeVolumeController.onExitOfficeGate(context, source = "Geofence")
            }
        }
    }
}
