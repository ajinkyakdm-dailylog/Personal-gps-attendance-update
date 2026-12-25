package com.personal.attendance.v2.geofence

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.personal.attendance.v2.data.repository.AttendanceRepository
import com.personal.attendance.v2.util.NotificationHelper

class GeofenceSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = AttendanceRepository(applicationContext)
        return try {
            repo.ensureDefaults()
            // First finalize any pending exits whose grace window elapsed while device was off
            repo.reconcileOverduePendingExits(System.currentTimeMillis())
            // Then restore geofence monitoring if enabled
            val office = repo.getOfficeLocation()
            if (office != null && office.trackingEnabled && office.isConfigured) {
                val res = GeofenceHelper.registerOfficeGeofence(applicationContext, office)
                if (res.isFailure) {
                    NotificationHelper.showAlert(
                        applicationContext,
                        "GPS Attendance Needs Attention",
                        res.exceptionOrNull()?.message ?: "Could not restore office geofence."
                    )
                }
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_NAME = "geofence_sync_restore"

        fun enqueue(context: Context) {
            val req = OneTimeWorkRequestBuilder<GeofenceSyncWorker>().build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_NAME,
                ExistingWorkPolicy.REPLACE,
                req
            )
        }
    }
}
