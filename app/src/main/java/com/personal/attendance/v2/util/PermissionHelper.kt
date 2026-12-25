package com.personal.attendance.v2.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.personal.attendance.v2.data.model.PermissionHealthStatus

object PermissionHelper {

    fun checkHealth(context: Context): PermissionHealthStatus {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val background = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            fine || coarse
        }

        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val locEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm?.isLocationEnabled == true
        } else {
            val gps = lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
            val net = lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
            gps || net
        }

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(context.packageName) == true

        return PermissionHealthStatus(
            hasFineLocation = fine,
            hasCoarseLocation = coarse,
            hasBackgroundLocation = background,
            hasNotificationPermission = notifications,
            isLocationServiceEnabled = locEnabled,
            isBatteryOptimizationIgnored = ignoringBattery
        )
    }

    fun buildWarningSummary(status: PermissionHealthStatus): String? {
        val issues = mutableListOf<String>()
        if (!status.hasFineLocation) {
            issues.add("Precise (Fine) location permission is disabled.")
        }
        if (!status.hasBackgroundLocation) {
            issues.add("Background location ('Allow all the time') is disabled — automatic tracking may stop when the screen is off.")
        }
        if (!status.isLocationServiceEnabled) {
            issues.add("Device Location / GPS is turned off.")
        }
        if (!status.hasNotificationPermission) {
            issues.add("Notification permission is disabled — check-in/out alerts will not show.")
        }
        if (!status.isBatteryOptimizationIgnored) {
            issues.add("Battery optimization is active — Android or OEM power savers may delay background geofence events.")
        }
        return if (issues.isEmpty()) null else issues.joinToString("\n• ", prefix = "• ")
    }
}
