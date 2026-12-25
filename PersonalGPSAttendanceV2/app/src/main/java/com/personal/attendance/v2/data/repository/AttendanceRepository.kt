package com.personal.attendance.v2.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.personal.attendance.v2.BuildConfig
import com.personal.attendance.v2.data.db.AttendanceDatabase
import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.BackupMetadataEntity
import com.personal.attendance.v2.data.model.BackupPayload
import com.personal.attendance.v2.data.model.CorrectionAction
import com.personal.attendance.v2.data.model.EventSource
import com.personal.attendance.v2.data.model.GpsEventEntity
import com.personal.attendance.v2.data.model.GpsEventType
import com.personal.attendance.v2.data.model.ManualCorrectionEntity
import com.personal.attendance.v2.data.model.MonthlyReportSummary
import com.personal.attendance.v2.data.model.OfficeLocationEntity
import com.personal.attendance.v2.data.model.ProcessingStatus
import com.personal.attendance.v2.data.model.RestoreResult
import com.personal.attendance.v2.data.model.SessionState
import com.personal.attendance.v2.data.model.ShiftEntity
import com.personal.attendance.v2.domain.AttendanceEngine
import com.personal.attendance.v2.domain.BackupSerializer
import com.personal.attendance.v2.domain.CsvExporter
import com.personal.attendance.v2.domain.EngineResult
import com.personal.attendance.v2.domain.MonthlyReportCalculator
import com.personal.attendance.v2.domain.NotifyType
import com.personal.attendance.v2.geofence.ExitConfirmationWorker
import com.personal.attendance.v2.geofence.GeofenceHelper
import com.personal.attendance.v2.util.NotificationHelper
import com.personal.attendance.v2.util.PrefsManager
import com.personal.attendance.v2.util.TimeUtils
import java.util.Locale
import kotlinx.coroutines.flow.Flow

class AttendanceRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = AttendanceDatabase.getInstance(appContext)
    private val prefs = PrefsManager(appContext)

    private val sessionDao = db.attendanceSessionDao()
    private val eventDao = db.gpsEventDao()
    private val shiftDao = db.shiftDao()
    private val officeDao = db.officeLocationDao()
    private val correctionDao = db.manualCorrectionDao()
    private val backupDao = db.backupMetadataDao()

    fun observeAllSessions(): Flow<List<AttendanceSessionEntity>> = sessionDao.observeAll()
    fun observeRecentEvents(limit: Int = 5): Flow<List<GpsEventEntity>> = eventDao.observeRecent(limit)
    fun observeShifts(): Flow<List<ShiftEntity>> = shiftDao.observeAll()
    fun observeOffice(): Flow<OfficeLocationEntity?> = officeDao.observe()
    fun observeBackupHistory(): Flow<List<BackupMetadataEntity>> = backupDao.observeRecent()

    suspend fun ensureDefaults() {
        db.withTransaction {
            if (shiftDao.count() == 0) {
                shiftDao.insertAllIgnore(AttendanceDatabase.defaultShifts())
            }
            if (shiftDao.getSelected() == null) {
                shiftDao.getAll().firstOrNull()?.let { shiftDao.setSelectedShift(it.id) }
            }
            if (officeDao.get() == null) {
                officeDao.upsert(OfficeLocationEntity(id = 1, updatedAtMillis = System.currentTimeMillis()))
            }
        }
    }

    suspend fun getSelectedShift(): ShiftEntity {
        ensureDefaults()
        return shiftDao.getSelected() ?: shiftDao.getAll().first()
    }

    suspend fun getAllShifts(): List<ShiftEntity> {
        ensureDefaults()
        return shiftDao.getAll()
    }

    suspend fun selectShift(shiftId: Long) {
        shiftDao.setSelectedShift(shiftId)
    }

    suspend fun updateShift(shift: ShiftEntity) {
        val crosses = shift.endMinutes <= shift.startMinutes
        shiftDao.update(
            shift.copy(
                crossesMidnight = crosses,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun resetDefaultShifts() {
        db.withTransaction {
            val currentSelectedCode = shiftDao.getSelected()?.code ?: "GENERAL"
            val defaults = AttendanceDatabase.defaultShifts(System.currentTimeMillis())
            val existing = shiftDao.getAll().associateBy { it.code }
            for (def in defaults) {
                val match = existing[def.code]
                if (match != null) {
                    shiftDao.update(
                        def.copy(
                            id = match.id,
                            isSelected = (def.code == currentSelectedCode)
                        )
                    )
                } else {
                    shiftDao.insert(def.copy(isSelected = (def.code == currentSelectedCode)))
                }
            }
        }
    }

    suspend fun getOfficeLocation(): OfficeLocationEntity? {
        ensureDefaults()
        return officeDao.get()
    }

    suspend fun saveOfficeLocation(
        name: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Int,
        trackingEnabled: Boolean
    ): Result<String> {
        val office = OfficeLocationEntity(
            id = 1,
            name = name.trim().ifBlank { "Main Office" },
            latitude = latitude,
            longitude = longitude,
            radiusMeters = radiusMeters.coerceIn(50, 1000),
            trackingEnabled = trackingEnabled,
            isConfigured = true,
            updatedAtMillis = System.currentTimeMillis()
        )
        officeDao.upsert(office)
        return GeofenceHelper.registerOfficeGeofence(appContext, office)
    }

    suspend fun setTrackingEnabled(enabled: Boolean): Result<String> {
        val current = getOfficeLocation() ?: OfficeLocationEntity(id = 1)
        val updated = current.copy(trackingEnabled = enabled, updatedAtMillis = System.currentTimeMillis())
        officeDao.upsert(updated)
        return if (enabled) {
            GeofenceHelper.registerOfficeGeofence(appContext, updated)
        } else {
            GeofenceHelper.removeGeofence(appContext)
            prefs.lastGeofenceStatusMessage = "GPS tracking disabled by user."
            Result.success("GPS tracking disabled.")
        }
    }

    suspend fun processGpsEvent(
        eventType: GpsEventType,
        eventMillis: Long,
        source: EventSource,
        latitude: Double? = null,
        longitude: Double? = null,
        accuracyMeters: Float? = null,
        reason: String = ""
    ): EngineResult {
        ensureDefaults()
        val config = prefs.getEngineConfig()
        val nowMillis = System.currentTimeMillis()
        val isManual = source == EventSource.MANUAL ||
            eventType == GpsEventType.MANUAL_IN ||
            eventType == GpsEventType.MANUAL_OUT

        val dedupeKey = if (isManual) {
            "MANUAL_${eventType.name}_$nowMillis"
        } else {
            AttendanceEngine.buildDedupeKey(eventType, eventMillis, source, config.debounceSeconds)
        }

        var engineResult: EngineResult? = null
        var affectedSessionId: Long? = null

        db.withTransaction {
            // Check strict dedupeKey for automatic GPS events
            if (!isManual && eventDao.findByDedupeKey(dedupeKey) != null) {
                val dupDetail = "Duplicate ${eventType.name} within ${config.debounceSeconds}s window ignored."
                eventDao.insert(
                    GpsEventEntity(
                        sessionId = null,
                        eventType = eventType.name,
                        timestampMillis = eventMillis,
                        source = source.name,
                        processingStatus = ProcessingStatus.IGNORED_DUPLICATE.name,
                        detailMessage = dupDetail,
                        latitude = latitude,
                        longitude = longitude,
                        accuracyMeters = accuracyMeters,
                        dedupeKey = "${dedupeKey}_dup_$nowMillis"
                    )
                )
                engineResult = EngineResult(null, ProcessingStatus.IGNORED_DUPLICATE, dupDetail)
                return@withTransaction
            }

            // Reconcile overdue pending exits first so yesterday's unreturned exit doesn't swallow today's check-in!
            val openBefore = sessionDao.getOpenSession()
            if (openBefore != null) {
                val finalized = AttendanceEngine.finalizePendingExitIfDue(
                    openBefore,
                    eventMillis,
                    config.exitGraceMinutes,
                    config.autoFinalizeOnGraceExpiry
                )
                if (finalized?.updatedSession != null) {
                    sessionDao.update(finalized.updatedSession)
                    eventDao.insert(
                        GpsEventEntity(
                            sessionId = openBefore.id,
                            eventType = GpsEventType.EXIT.name,
                            timestampMillis = openBefore.pendingExitMillis ?: eventMillis,
                            source = EventSource.SYSTEM.name,
                            processingStatus = ProcessingStatus.CHECK_OUT.name,
                            detailMessage = finalized.detailMessage,
                            dedupeKey = "AUTO_FINAL_${openBefore.id}_${openBefore.pendingExitMillis}"
                        )
                    )
                }
            }

            val selectedShift = shiftDao.getSelected() ?: shiftDao.getAll().first()
            val openSession = sessionDao.getOpenSession()
            val targetDate = TimeUtils.determineAttendanceDate(eventMillis, selectedShift)
            val sameDateSession = sessionDao.getLatestForDate(targetDate)

            val res = AttendanceEngine.processEvent(
                openSession = openSession,
                sameDateSession = sameDateSession,
                eventType = eventType,
                eventMillis = eventMillis,
                source = source,
                selectedShift = selectedShift,
                config = config,
                nowMillis = nowMillis
            )

            val updated = res.updatedSession
            if (updated != null) {
                affectedSessionId = if (updated.id == 0L) {
                    sessionDao.insert(updated)
                } else {
                    sessionDao.update(updated)
                    updated.id
                }
                if (isManual) {
                    val action = if (eventType == GpsEventType.MANUAL_IN || eventType == GpsEventType.ENTER) {
                        CorrectionAction.MANUAL_CHECK_IN.name
                    } else {
                        CorrectionAction.MANUAL_CHECK_OUT.name
                    }
                    correctionDao.insert(
                        ManualCorrectionEntity(
                            sessionId = affectedSessionId,
                            attendanceDate = updated.attendanceDate,
                            action = action,
                            oldSummary = summarizeSession(openSession ?: sameDateSession),
                            newSummary = summarizeSession(updated),
                            reason = reason.ifBlank { "Manual action from dashboard" },
                            correctedAtMillis = nowMillis
                        )
                    )
                }
            } else {
                affectedSessionId = openSession?.id ?: sameDateSession?.id
            }

            eventDao.insert(
                GpsEventEntity(
                    sessionId = affectedSessionId,
                    eventType = eventType.name,
                    timestampMillis = eventMillis,
                    source = source.name,
                    processingStatus = res.processingStatus.name,
                    detailMessage = res.detailMessage,
                    latitude = latitude,
                    longitude = longitude,
                    accuracyMeters = accuracyMeters,
                    dedupeKey = dedupeKey
                )
            )
            engineResult = res
        }

        val finalRes = engineResult ?: EngineResult(null, ProcessingStatus.ERROR, "Unknown reconciliation error.")
        val sid = affectedSessionId
        if (sid != null) {
            if (finalRes.cancelExitCheck) {
                ExitConfirmationWorker.cancel(appContext, sid)
            }
            if (finalRes.scheduleExitCheck) {
                ExitConfirmationWorker.schedule(appContext, sid, config.exitGraceMinutes)
            }
        }
        sendNotificationIfEnabled(finalRes)
        return finalRes
    }

    suspend fun reconcileOverduePendingExits(nowMillis: Long = System.currentTimeMillis()): Int {
        val config = prefs.getEngineConfig()
        if (!config.autoFinalizeOnGraceExpiry) return 0
        var count = 0
        val toNotify = mutableListOf<EngineResult>()
        val toCancel = mutableListOf<Long>()

        db.withTransaction {
            val pendingList = sessionDao.getTemporarilyOutSessions()
            for (s in pendingList) {
                val finalized = AttendanceEngine.finalizePendingExitIfDue(
                    session = s,
                    nowMillis = nowMillis,
                    graceMinutes = config.exitGraceMinutes,
                    autoFinalizeEnabled = true
                )
                if (finalized?.updatedSession != null) {
                    sessionDao.update(finalized.updatedSession)
                    eventDao.insert(
                        GpsEventEntity(
                            sessionId = s.id,
                            eventType = GpsEventType.EXIT.name,
                            timestampMillis = s.pendingExitMillis ?: nowMillis,
                            source = EventSource.SYSTEM.name,
                            processingStatus = ProcessingStatus.CHECK_OUT.name,
                            detailMessage = finalized.detailMessage,
                            dedupeKey = "AUTO_FINAL_${s.id}_${s.pendingExitMillis}"
                        )
                    )
                    toNotify.add(finalized)
                    toCancel.add(s.id)
                    count++
                }
            }
        }

        toCancel.forEach { ExitConfirmationWorker.cancel(appContext, it) }
        toNotify.forEach { sendNotificationIfEnabled(it) }
        return count
    }

    suspend fun logSystemError(message: String) {
        val now = System.currentTimeMillis()
        eventDao.insert(
            GpsEventEntity(
                sessionId = null,
                eventType = GpsEventType.ENTER.name,
                timestampMillis = now,
                source = EventSource.SYSTEM.name,
                processingStatus = ProcessingStatus.ERROR.name,
                detailMessage = message,
                dedupeKey = "ERR_$now"
            )
        )
    }

    suspend fun addOrUpdateManualSession(
        existingId: Long?,
        attendanceDate: String,
        shift: ShiftEntity,
        firstCheckInMillis: Long,
        finalCheckOutMillis: Long?,
        reason: String
    ): Long {
        val now = System.currentTimeMillis()
        val schedDur = TimeUtils.computeScheduledDurationMillis(shift.startMinutes, shift.endMinutes)
        val (dur, ot) = AttendanceEngine.calculateDurationAndOvertime(
            firstCheckInMillis,
            finalCheckOutMillis,
            schedDur
        )
        val state = if (finalCheckOutMillis != null) SessionState.COMPLETED.name else SessionState.ACTIVE.name
        var resultId = existingId ?: 0L

        db.withTransaction {
            val old = existingId?.let { sessionDao.getById(it) }
            val entity = AttendanceSessionEntity(
                id = existingId ?: 0L,
                attendanceDate = attendanceDate,
                shiftId = shift.id,
                shiftCode = shift.code,
                shiftName = shift.name,
                scheduledStartMinutes = shift.startMinutes,
                scheduledEndMinutes = shift.endMinutes,
                crossesMidnight = shift.crossesMidnight,
                state = state,
                firstCheckInMillis = firstCheckInMillis,
                pendingExitMillis = null,
                lastExitMillis = finalCheckOutMillis,
                finalCheckOutMillis = finalCheckOutMillis,
                lastEventMillis = finalCheckOutMillis ?: firstCheckInMillis,
                totalDurationMillis = dur,
                scheduledDurationMillis = schedDur,
                overtimeMillis = ot,
                breakCount = old?.breakCount ?: 0,
                isManualEntry = old?.isManualEntry ?: true,
                hasManualCorrection = true,
                manuallyClosed = finalCheckOutMillis != null,
                notes = reason.ifBlank { old?.notes ?: "" },
                createdAtMillis = old?.createdAtMillis ?: now,
                updatedAtMillis = now
            )

            resultId = if (old == null) {
                sessionDao.insert(entity)
            } else {
                sessionDao.update(entity)
                old.id
            }

            correctionDao.insert(
                ManualCorrectionEntity(
                    sessionId = resultId,
                    attendanceDate = attendanceDate,
                    action = if (old == null) CorrectionAction.ADD.name else CorrectionAction.EDIT.name,
                    oldSummary = summarizeSession(old),
                    newSummary = summarizeSession(entity),
                    reason = reason.ifBlank { if (old == null) "Added manually" else "Edited manually" },
                    correctedAtMillis = now
                )
            )
        }
        ExitConfirmationWorker.cancel(appContext, resultId)
        return resultId
    }

    suspend fun deleteSession(session: AttendanceSessionEntity, reason: String) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            sessionDao.deleteById(session.id)
            correctionDao.insert(
                ManualCorrectionEntity(
                    sessionId = null,
                    attendanceDate = session.attendanceDate,
                    action = CorrectionAction.DELETE.name,
                    oldSummary = summarizeSession(session),
                    newSummary = "Deleted",
                    reason = reason.ifBlank { "Deleted by user" },
                    correctedAtMillis = now
                )
            )
        }
        ExitConfirmationWorker.cancel(appContext, session.id)
    }

    suspend fun getEventsForSession(sessionId: Long): List<GpsEventEntity> = eventDao.getForSession(sessionId)
    suspend fun getCorrectionsForSession(sessionId: Long): List<ManualCorrectionEntity> = correctionDao.getForSession(sessionId)

    suspend fun getMonthlyReport(year: Int, month: Int, shiftFilterName: String): MonthlyReportSummary {
        val prefix = String.format(Locale.ENGLISH, "%04d-%02d-%%", year, month)
        val sessions = sessionDao.getByMonthPrefix(prefix)
        return MonthlyReportCalculator.calculate(year, month, shiftFilterName, sessions)
    }

    suspend fun buildDailyCsv(isoDate: String): String = CsvExporter.toCsv(sessionDao.getByDate(isoDate))

    suspend fun buildMonthlyCsv(year: Int, month: Int, shiftFilterName: String = "All Shifts"): String {
        val prefix = String.format(Locale.ENGLISH, "%04d-%02d-%%", year, month)
        val rows = sessionDao.getByMonthPrefix(prefix)
        val filtered = if (shiftFilterName.equals("All Shifts", ignoreCase = true)) {
            rows
        } else {
            rows.filter { it.shiftName.equals(shiftFilterName, ignoreCase = true) }
        }
        return CsvExporter.toCsv(filtered)
    }

    suspend fun buildCompleteHistoryCsv(): String = CsvExporter.toCsv(sessionDao.getAll())

    suspend fun getLocalCounts(): Map<String, Int> {
        ensureDefaults()
        return mapOf(
            "sessions" to sessionDao.count(),
            "events" to eventDao.count(),
            "corrections" to correctionDao.count(),
            "shifts" to shiftDao.count()
        )
    }

    suspend fun buildBackupJson(fileName: String): String {
        ensureDefaults()
        val now = System.currentTimeMillis()
        val sessions = sessionDao.getAll()
        val payload = BackupPayload(
            schemaVersion = BackupSerializer.CURRENT_SCHEMA_VERSION,
            appVersion = BuildConfig.VERSION_NAME,
            packageName = BuildConfig.APPLICATION_ID,
            createdAtMillis = now,
            createdAtIst = TimeUtils.formatDateTimeFull(now),
            officeLocation = officeDao.get(),
            shifts = shiftDao.getAll(),
            preferences = prefs.exportAll(),
            attendanceSessions = sessions,
            gpsEvents = eventDao.getAll(),
            manualCorrections = correctionDao.getAll(),
            backupMetadata = backupDao.getAll()
        )
        val json = BackupSerializer.encode(payload)
        backupDao.insert(
            BackupMetadataEntity(
                action = "EXPORT",
                schemaVersion = BackupSerializer.CURRENT_SCHEMA_VERSION,
                appVersion = BuildConfig.VERSION_NAME,
                recordCount = sessions.size,
                fileName = fileName,
                timestampMillis = now
            )
        )
        return json
    }

    suspend fun restoreFromBackup(payload: BackupPayload, replaceExisting: Boolean, fileName: String): RestoreResult {
        val now = System.currentTimeMillis()
        var sessionsCount = 0
        var eventsCount = 0
        var shiftsCount = 0
        var corrCount = 0

        db.withTransaction {
            if (replaceExisting) {
                sessionDao.deleteAll()
                eventDao.deleteAll()
                correctionDao.deleteAll()
                shiftDao.deleteAll()
            }

            // Restore shifts
            if (replaceExisting) {
                for (sh in payload.shifts) {
                    shiftDao.insert(sh.copy(id = 0L))
                    shiftsCount++
                }
            } else {
                val existingByCode = shiftDao.getAll().associateBy { it.code }
                for (sh in payload.shifts) {
                    if (!existingByCode.containsKey(sh.code)) {
                        shiftDao.insert(sh.copy(id = 0L, isSelected = false))
                        shiftsCount++
                    }
                }
            }
            if (shiftDao.getSelected() == null) {
                shiftDao.getAll().firstOrNull()?.let { shiftDao.setSelectedShift(it.id) }
            }

            // Restore office location
            payload.officeLocation?.let { officeDao.upsert(it.copy(id = 1)) }

            // Restore sessions with ID mapping so events & corrections stay linked cleanly
            val sessionIdMap = mutableMapOf<Long, Long>()
            for (s in payload.attendanceSessions) {
                val shouldSkip = if (!replaceExisting) {
                    val existing = sessionDao.getLatestForDate(s.attendanceDate)
                    existing != null && existing.shiftCode == s.shiftCode &&
                        existing.firstCheckInMillis == s.firstCheckInMillis
                } else false

                if (!shouldSkip) {
                    val newId = sessionDao.insert(s.copy(id = 0L))
                    if (s.id > 0L) sessionIdMap[s.id] = newId
                    sessionsCount++
                }
            }

            for (e in payload.gpsEvents) {
                if (!replaceExisting && eventDao.findByDedupeKey(e.dedupeKey) != null) continue
                val mappedSession = e.sessionId?.let { sessionIdMap[it] }
                eventDao.insert(e.copy(id = 0L, sessionId = mappedSession))
                eventsCount++
            }

            for (c in payload.manualCorrections) {
                val mappedSession = c.sessionId?.let { sessionIdMap[it] }
                correctionDao.insert(c.copy(id = 0L, sessionId = mappedSession))
                corrCount++
            }

            backupDao.insert(
                BackupMetadataEntity(
                    action = if (replaceExisting) "RESTORE_REPLACE" else "RESTORE_MERGE",
                    schemaVersion = payload.schemaVersion,
                    appVersion = payload.appVersion,
                    recordCount = sessionsCount,
                    fileName = fileName,
                    timestampMillis = now
                )
            )
        }

        prefs.importAll(payload.preferences)

        // Re-register geofence with restored office config if enabled & permitted
        payload.officeLocation?.let { office ->
            if (office.trackingEnabled && office.isConfigured) {
                GeofenceHelper.registerOfficeGeofence(appContext, office)
            } else {
                GeofenceHelper.removeGeofence(appContext)
            }
        }

        return RestoreResult(sessionsCount, eventsCount, shiftsCount, corrCount)
    }

    suspend fun clearGpsDiagnosticLog() {
        eventDao.deleteAll()
    }

    private fun summarizeSession(s: AttendanceSessionEntity?): String {
        if (s == null) return "None"
        val inStr = TimeUtils.formatTime(s.firstCheckInMillis)
        val outStr = TimeUtils.formatTime(s.finalCheckOutMillis)
        return "${s.attendanceDate} | ${s.shiftName} | In: $inStr | Out: $outStr | ${s.state}"
    }

    private fun sendNotificationIfEnabled(result: EngineResult) {
        when (result.notifyType) {
            NotifyType.CHECK_IN -> if (prefs.notifyCheckIn) {
                NotificationHelper.showCheckIn(appContext, "Checked In", result.detailMessage)
            }
            NotifyType.PENDING_EXIT -> if (prefs.notifyPendingExit) {
                NotificationHelper.showPendingExit(appContext, "Left Office (Pending Exit)", result.detailMessage)
            }
            NotifyType.CHECK_OUT -> if (prefs.notifyCheckOut) {
                NotificationHelper.showCheckOut(appContext, "Final Check-Out Recorded", result.detailMessage)
            }
            NotifyType.NONE -> Unit
        }
    }
}
