package com.personal.attendance.v2.geofence

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import com.personal.attendance.v2.data.model.EventSource
import com.personal.attendance.v2.data.model.GpsEventType
import com.personal.attendance.v2.data.repository.AttendanceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GeofenceBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        scope.launch {
            try {
                val event = GeofencingEvent.fromIntent(intent) ?: return@launch
                val repo = AttendanceRepository(appContext)
                if (event.hasError()) {
                    val msg = GeofenceStatusCodes.getStatusCodeString(event.errorCode)
                    repo.logSystemError("Geofence error ${event.errorCode}: $msg")
                    return@launch
                }

                val transitionType = when (event.geofenceTransition) {
                    Geofence.GEOFENCE_TRANSITION_ENTER -> GpsEventType.ENTER
                    Geofence.GEOFENCE_TRANSITION_EXIT -> GpsEventType.EXIT
                    else -> return@launch
                }

                val triggeringLocation = event.triggeringLocation
                val eventMillis = triggeringLocation?.time?.takeIf { it > 0L }
                    ?: System.currentTimeMillis()

                repo.processGpsEvent(
                    eventType = transitionType,
                    eventMillis = eventMillis,
                    source = EventSource.GEOFENCE,
                    latitude = triggeringLocation?.latitude,
                    longitude = triggeringLocation?.longitude,
                    accuracyMeters = triggeringLocation?.accuracy
                )
            } catch (e: Exception) {
                try {
                    AttendanceRepository(appContext).logSystemError(
                        "Receiver exception: ${e.localizedMessage ?: e.javaClass.simpleName}"
                    )
                } catch (_: Exception) {
                    // Never crash broadcast receiver
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
