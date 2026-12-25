package com.personal.attendance.v2.util

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate
import com.personal.attendance.v2.data.model.EngineConfig

class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var exitGraceMinutes: Int
        get() = prefs.getInt(KEY_EXIT_GRACE_MINUTES, 90).coerceIn(15, 360)
        set(value) = prefs.edit().putInt(KEY_EXIT_GRACE_MINUTES, value.coerceIn(15, 360)).apply()

    var debounceSeconds: Int
        get() = prefs.getInt(KEY_DEBOUNCE_SECONDS, 60).coerceIn(30, 300)
        set(value) = prefs.edit().putInt(KEY_DEBOUNCE_SECONDS, value.coerceIn(30, 300)).apply()

    var autoFinalizeOnGraceExpiry: Boolean
        get() = prefs.getBoolean(KEY_AUTO_FINALIZE, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_FINALIZE, value).apply()

    var reopenAutoClosedSameShift: Boolean
        get() = prefs.getBoolean(KEY_REOPEN_AUTO_CLOSED, true)
        set(value) = prefs.edit().putBoolean(KEY_REOPEN_AUTO_CLOSED, value).apply()

    var notifyCheckIn: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_CHECK_IN, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFY_CHECK_IN, value).apply()

    var notifyCheckOut: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_CHECK_OUT, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFY_CHECK_OUT, value).apply()

    var notifyPendingExit: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_PENDING_EXIT, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFY_PENDING_EXIT, value).apply()

    /**
     * 0 = System default, 1 = Light, 2 = Dark
     */
    var themeMode: Int
        get() = prefs.getInt(KEY_THEME_MODE, 0)
        set(value) {
            prefs.edit().putInt(KEY_THEME_MODE, value).apply()
            applyTheme(value)
        }

    var lastGeofenceRegisteredAtMillis: Long
        get() = prefs.getLong(KEY_LAST_GEOFENCE_REG_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_GEOFENCE_REG_MS, value).apply()

    var lastGeofenceStatusMessage: String
        get() = prefs.getString(KEY_LAST_GEOFENCE_STATUS, "Not registered yet") ?: "Not registered yet"
        set(value) = prefs.edit().putString(KEY_LAST_GEOFENCE_STATUS, value).apply()

    fun getEngineConfig(): EngineConfig = EngineConfig(
        exitGraceMinutes = exitGraceMinutes,
        debounceSeconds = debounceSeconds,
        autoFinalizeOnGraceExpiry = autoFinalizeOnGraceExpiry,
        reopenAutoClosedSameShift = reopenAutoClosedSameShift
    )

    fun exportAll(): Map<String, Any> = mapOf(
        KEY_EXIT_GRACE_MINUTES to exitGraceMinutes,
        KEY_DEBOUNCE_SECONDS to debounceSeconds,
        KEY_AUTO_FINALIZE to autoFinalizeOnGraceExpiry,
        KEY_REOPEN_AUTO_CLOSED to reopenAutoClosedSameShift,
        KEY_NOTIFY_CHECK_IN to notifyCheckIn,
        KEY_NOTIFY_CHECK_OUT to notifyCheckOut,
        KEY_NOTIFY_PENDING_EXIT to notifyPendingExit,
        KEY_THEME_MODE to themeMode
    )

    fun importAll(values: Map<String, Any>) {
        val editor = prefs.edit()
        (values[KEY_EXIT_GRACE_MINUTES] as? Number)?.toInt()?.let {
            editor.putInt(KEY_EXIT_GRACE_MINUTES, it.coerceIn(15, 360))
        }
        (values[KEY_DEBOUNCE_SECONDS] as? Number)?.toInt()?.let {
            editor.putInt(KEY_DEBOUNCE_SECONDS, it.coerceIn(30, 300))
        }
        (values[KEY_AUTO_FINALIZE] as? Boolean)?.let { editor.putBoolean(KEY_AUTO_FINALIZE, it) }
        (values[KEY_REOPEN_AUTO_CLOSED] as? Boolean)?.let { editor.putBoolean(KEY_REOPEN_AUTO_CLOSED, it) }
        (values[KEY_NOTIFY_CHECK_IN] as? Boolean)?.let { editor.putBoolean(KEY_NOTIFY_CHECK_IN, it) }
        (values[KEY_NOTIFY_CHECK_OUT] as? Boolean)?.let { editor.putBoolean(KEY_NOTIFY_CHECK_OUT, it) }
        (values[KEY_NOTIFY_PENDING_EXIT] as? Boolean)?.let { editor.putBoolean(KEY_NOTIFY_PENDING_EXIT, it) }
        (values[KEY_THEME_MODE] as? Number)?.toInt()?.let {
            val clamped = it.coerceIn(0, 2)
            editor.putInt(KEY_THEME_MODE, clamped)
            applyTheme(clamped)
        }
        editor.apply()
    }

    companion object {
        const val PREFS_NAME = "attendance_v2_prefs"

        private const val KEY_EXIT_GRACE_MINUTES = "exit_grace_minutes"
        private const val KEY_DEBOUNCE_SECONDS = "debounce_seconds"
        private const val KEY_AUTO_FINALIZE = "auto_finalize_on_grace_expiry"
        private const val KEY_REOPEN_AUTO_CLOSED = "reopen_auto_closed_same_shift"
        private const val KEY_NOTIFY_CHECK_IN = "notify_check_in"
        private const val KEY_NOTIFY_CHECK_OUT = "notify_check_out"
        private const val KEY_NOTIFY_PENDING_EXIT = "notify_pending_exit"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_LAST_GEOFENCE_REG_MS = "last_geofence_reg_ms"
        private const val KEY_LAST_GEOFENCE_STATUS = "last_geofence_status"

        fun applyTheme(mode: Int) {
            val nightMode = when (mode) {
                1 -> AppCompatDelegate.MODE_NIGHT_NO
                2 -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            AppCompatDelegate.setDefaultNightMode(nightMode)
        }
    }
}
