package com.personal.attendance.v2.data.model

data class EngineConfig(
    val exitGraceMinutes: Int = 90,
    val debounceSeconds: Int = 60,
    val autoFinalizeOnGraceExpiry: Boolean = true,
    val reopenAutoClosedSameShift: Boolean = true
)

data class MonthlyReportSummary(
    val year: Int,
    val month: Int,
    val shiftFilterName: String,
    val totalAttendanceDays: Int,
    val totalRecordedMillis: Long,
    val averageDailyMillis: Long,
    val totalOvertimeMillis: Long,
    val missingCheckOutCount: Int,
    val manualCorrectionCount: Int,
    val sessions: List<AttendanceSessionEntity>,
    val calendarCells: List<CalendarDayCell>
)

data class CalendarDayCell(
    val dayOfMonth: Int?,
    val isoDate: String?,
    val session: AttendanceSessionEntity?,
    val statusTag: String
)

data class BackupPayload(
    val schemaVersion: Int,
    val appVersion: String,
    val packageName: String,
    val createdAtMillis: Long,
    val createdAtIst: String,
    val officeLocation: OfficeLocationEntity?,
    val shifts: List<ShiftEntity>,
    val preferences: Map<String, Any>,
    val attendanceSessions: List<AttendanceSessionEntity>,
    val gpsEvents: List<GpsEventEntity>,
    val manualCorrections: List<ManualCorrectionEntity>,
    val backupMetadata: List<BackupMetadataEntity>
)

data class RestoreResult(
    val sessionsRestored: Int,
    val eventsRestored: Int,
    val shiftsRestored: Int,
    val correctionsRestored: Int
)

data class PermissionHealthStatus(
    val hasFineLocation: Boolean,
    val hasCoarseLocation: Boolean,
    val hasBackgroundLocation: Boolean,
    val hasNotificationPermission: Boolean,
    val isLocationServiceEnabled: Boolean,
    val isBatteryOptimizationIgnored: Boolean
) {
    val canTrackInBackground: Boolean
        get() = hasFineLocation && hasBackgroundLocation && isLocationServiceEnabled
}
