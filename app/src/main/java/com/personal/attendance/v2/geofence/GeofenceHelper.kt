package com.personal.attendance.v2.geofence

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.personal.attendance.v2.data.model.OfficeLocationEntity
import com.personal.attendance.v2.util.DistanceUtils
import com.personal.attendance.v2.util.PermissionHelper
import com.personal.attendance.v2.util.PrefsManager
import kotlinx.coroutines.tasks.await

object GeofenceHelper {
    const val OFFICE_GEOFENCE_ID = "OFFICE_ATTENDANCE_V2"
    private const val REQUEST_CODE = 2040

    fun getPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context.applicationContext, GeofenceBroadcastReceiver::class.java)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(context.applicationContext, REQUEST_CODE, intent, flags)
    }

    @SuppressLint("MissingPermission")
    suspend fun registerOfficeGeofence(context: Context, office: OfficeLocationEntity): Result<String> {
        val prefs = PrefsManager(context)
        if (!office.trackingEnabled) {
            removeGeofence(context)
            prefs.lastGeofenceStatusMessage = "GPS tracking disabled by user."
            return Result.success("GPS tracking disabled.")
        }
        if (!office.isConfigured || !DistanceUtils.isValidLatitude(office.latitude) || !DistanceUtils.isValidLongitude(office.longitude)) {
            prefs.lastGeofenceStatusMessage = "Office coordinates not configured."
            return Result.failure(IllegalStateException("Please configure and save valid office latitude and longitude first."))
        }
        val health = PermissionHelper.checkHealth(context)
        if (!health.hasFineLocation) {
            prefs.lastGeofenceStatusMessage = "Fine location permission missing."
            return Result.failure(SecurityException("Fine location permission is required to register geofences."))
        }
        if (!health.hasBackgroundLocation) {
            prefs.lastGeofenceStatusMessage = "Background location permission missing."
            return Result.failure(SecurityException("Background location ('Allow all the time') is required for reliable background tracking."))
        }
        if (!health.isLocationServiceEnabled) {
            prefs.lastGeofenceStatusMessage = "Device GPS/Location is turned off."
            return Result.failure(IllegalStateException("Turn on device Location/GPS services first."))
        }

        val radius = office.radiusMeters.coerceIn(50, 1000).toFloat()
        val geofence = Geofence.Builder()
            .setRequestId(OFFICE_GEOFENCE_ID)
            .setCircularRegion(office.latitude, office.longitude, radius)
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
            .setNotificationResponsiveness(10_000)
            .build()

        val request = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofence(geofence)
            .build()

        val client = LocationServices.getGeofencingClient(context.applicationContext)
        return try {
            // Remove existing first so updated coordinates/radius always replace cleanly
            try {
                client.removeGeofences(listOf(OFFICE_GEOFENCE_ID)).await()
            } catch (_: Exception) {
                // Safe to ignore if none registered yet
            }
            client.addGeofences(request, getPendingIntent(context)).await()
            val msg = "Active: ${office.name} (${office.radiusMeters}m radius)"
            prefs.lastGeofenceRegisteredAtMillis = System.currentTimeMillis()
            prefs.lastGeofenceStatusMessage = msg
            Result.success(msg)
        } catch (e: Exception) {
            val err = "Geofence registration failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            prefs.lastGeofenceStatusMessage = err
            Result.failure(e)
        }
    }

    suspend fun removeGeofence(context: Context) {
        try {
            val client = LocationServices.getGeofencingClient(context.applicationContext)
            client.removeGeofences(listOf(OFFICE_GEOFENCE_ID)).await()
        } catch (_: Exception) {
            // Safe ignore
        }
    }
}
