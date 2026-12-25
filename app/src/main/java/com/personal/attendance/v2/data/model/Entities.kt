package com.personal.attendance.v2.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "attendance_sessions",
    indices = [
        Index(value = ["attendanceDate"]),
        Index(value = ["state"]),
        Index(value = ["shiftId"])
    ]
)
data class AttendanceSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    /** Shift-start logical date in Asia/Kolkata (ISO yyyy-MM-dd). One night shift = one date. */
    val attendanceDate: String,
    val shiftId: Long,
    val shiftCode: String,
    val shiftName: String,
    val scheduledStartMinutes: Int,
    val scheduledEndMinutes: Int,
    val crossesMidnight: Boolean,
    val state: String = SessionState.NOT_STARTED.name,
    val firstCheckInMillis: Long? = null,
    val pendingExitMillis: Long? = null,
    val lastExitMillis: Long? = null,
    val finalCheckOutMillis: Long? = null,
    val lastEventMillis: Long = 0L,
    val totalDurationMillis: Long = 0L,
    val scheduledDurationMillis: Long = 0L,
    val overtimeMillis: Long = 0L,
    val breakCount: Int = 0,
    val isManualEntry: Boolean = false,
    val hasManualCorrection: Boolean = false,
    val manuallyClosed: Boolean = false,
    val notes: String = "",
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
)

@Entity(
    tableName = "gps_events",
    indices = [
        Index(value = ["sessionId"]),
        Index(value = ["timestampMillis"]),
        Index(value = ["dedupeKey"])
    ]
)
data class GpsEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sessionId: Long? = null,
    val eventType: String,
    val timestampMillis: Long,
    val source: String,
    val processingStatus: String,
    val detailMessage: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val dedupeKey: String
)

@Entity(
    tableName = "shifts",
    indices = [Index(value = ["code"], unique = true)]
)
data class ShiftEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val code: String,
    val name: String,
    val startMinutes: Int,
    val endMinutes: Int,
    val crossesMidnight: Boolean,
    val isSelected: Boolean = false,
    val sortOrder: Int = 0,
    val updatedAtMillis: Long = 0L
)

@Entity(tableName = "office_location")
data class OfficeLocationEntity(
    @PrimaryKey
    val id: Int = 1,
    val name: String = "Main Office",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val radiusMeters: Int = 150,
    val trackingEnabled: Boolean = false,
    val isConfigured: Boolean = false,
    val updatedAtMillis: Long = 0L
)

@Entity(
    tableName = "manual_corrections",
    indices = [
        Index(value = ["sessionId"]),
        Index(value = ["attendanceDate"])
    ]
)
data class ManualCorrectionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sessionId: Long? = null,
    val attendanceDate: String,
    val action: String,
    val oldSummary: String,
    val newSummary: String,
    val reason: String,
    val correctedAtMillis: Long
)

@Entity(tableName = "backup_metadata")
data class BackupMetadataEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val action: String,
    val schemaVersion: Int,
    val appVersion: String,
    val recordCount: Int,
    val fileName: String,
    val timestampMillis: Long
)
