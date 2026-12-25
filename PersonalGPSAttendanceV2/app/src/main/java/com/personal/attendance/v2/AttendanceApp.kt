package com.personal.attendance.v2

import android.app.Application
import com.personal.attendance.v2.data.repository.AttendanceRepository
import com.personal.attendance.v2.geofence.GeofenceSyncWorker
import com.personal.attendance.v2.util.NotificationHelper
import com.personal.attendance.v2.util.PrefsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AttendanceApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        val prefs = PrefsManager(this)
        PrefsManager.applyTheme(prefs.themeMode)
        NotificationHelper.ensureChannels(this)

        appScope.launch {
            AttendanceRepository(this@AttendanceApp).ensureDefaults()
        }
        // Safe periodic check/restore of geofences & overdue pending exits on launch
        GeofenceSyncWorker.enqueue(this)
    }
}
