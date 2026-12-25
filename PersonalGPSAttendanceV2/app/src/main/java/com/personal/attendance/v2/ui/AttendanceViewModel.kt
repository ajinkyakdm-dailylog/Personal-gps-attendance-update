package com.personal.attendance.v2.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.BackupMetadataEntity
import com.personal.attendance.v2.data.model.BackupPayload
import com.personal.attendance.v2.data.model.EventSource
import com.personal.attendance.v2.data.model.GpsEventEntity
import com.personal.attendance.v2.data.model.GpsEventType
import com.personal.attendance.v2.data.model.ManualCorrectionEntity
import com.personal.attendance.v2.data.model.MonthlyReportSummary
import com.personal.attendance.v2.data.model.OfficeLocationEntity
import com.personal.attendance.v2.data.model.RestoreResult
import com.personal.attendance.v2.data.model.ShiftEntity
import com.personal.attendance.v2.data.repository.AttendanceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

class AttendanceViewModel(application: Application) : AndroidViewModel(application) {
    val repository = AttendanceRepository(application.applicationContext)

    val allSessions: Flow<List<AttendanceSessionEntity>> = repository.observeAllSessions()
    val recentEvents: Flow<List<GpsEventEntity>> = repository.observeRecentEvents(6)
    val shifts: Flow<List<ShiftEntity>> = repository.observeShifts()
    val officeLocation: Flow<OfficeLocationEntity?> = repository.observeOffice()
    val backupHistory: Flow<List<BackupMetadataEntity>> = repository.observeBackupHistory()

    init {
        viewModelScope.launch {
            repository.ensureDefaults()
            repository.reconcileOverduePendingExits(System.currentTimeMillis())
        }
    }

    suspend fun manualCheckIn(reason: String = "Manual check-in"): String {
        val res = repository.processGpsEvent(
            eventType = GpsEventType.MANUAL_IN,
            eventMillis = System.currentTimeMillis(),
            source = EventSource.MANUAL,
            reason = reason
        )
        return res.detailMessage
    }

    suspend fun manualCheckOut(checkOutMillis: Long = System.currentTimeMillis(), reason: String = "Manual check-out"): String {
        val res = repository.processGpsEvent(
            eventType = GpsEventType.MANUAL_OUT,
            eventMillis = checkOutMillis,
            source = EventSource.MANUAL,
            reason = reason
        )
        return res.detailMessage
    }

    suspend fun setTrackingEnabled(enabled: Boolean): Result<String> {
        return repository.setTrackingEnabled(enabled)
    }

    suspend fun saveOfficeLocation(
        name: String,
        lat: Double,
        lon: Double,
        radius: Int,
        enabled: Boolean
    ): Result<String> {
        return repository.saveOfficeLocation(name, lat, lon, radius, enabled)
    }

    suspend fun selectShift(shiftId: Long) {
        repository.selectShift(shiftId)
    }

    suspend fun updateShift(shift: ShiftEntity) {
        repository.updateShift(shift)
    }

    suspend fun resetDefaultShifts() {
        repository.resetDefaultShifts()
    }

    suspend fun saveManualSession(
        existingId: Long?,
        attendanceDate: String,
        shift: ShiftEntity,
        checkInMillis: Long,
        checkOutMillis: Long?,
        reason: String
    ): Long {
        return repository.addOrUpdateManualSession(
            existingId = existingId,
            attendanceDate = attendanceDate,
            shift = shift,
            firstCheckInMillis = checkInMillis,
            finalCheckOutMillis = checkOutMillis,
            reason = reason
        )
    }

    suspend fun deleteSession(session: AttendanceSessionEntity, reason: String) {
        repository.deleteSession(session, reason)
    }

    suspend fun getSessionEvents(sessionId: Long): List<GpsEventEntity> = repository.getEventsForSession(sessionId)

    suspend fun getSessionCorrections(sessionId: Long): List<ManualCorrectionEntity> = repository.getCorrectionsForSession(sessionId)

    suspend fun getMonthlyReport(year: Int, month: Int, shiftFilter: String): MonthlyReportSummary {
        return repository.getMonthlyReport(year, month, shiftFilter)
    }

    suspend fun buildDailyCsv(isoDate: String): String = repository.buildDailyCsv(isoDate)

    suspend fun buildMonthlyCsv(year: Int, month: Int, shiftFilter: String = "All Shifts"): String {
        return repository.buildMonthlyCsv(year, month, shiftFilter)
    }

    suspend fun buildAllCsv(): String = repository.buildCompleteHistoryCsv()

    suspend fun getLocalCounts(): Map<String, Int> = repository.getLocalCounts()

    suspend fun buildBackupJson(fileName: String): String = repository.buildBackupJson(fileName)

    suspend fun restoreBackup(payload: BackupPayload, replaceExisting: Boolean, fileName: String): RestoreResult {
        return repository.restoreFromBackup(payload, replaceExisting, fileName)
    }

    suspend fun reconcilePendingExits(): Int = repository.reconcileOverduePendingExits(System.currentTimeMillis())

    suspend fun clearGpsEvents() {
        repository.clearGpsDiagnosticLog()
    }
}
