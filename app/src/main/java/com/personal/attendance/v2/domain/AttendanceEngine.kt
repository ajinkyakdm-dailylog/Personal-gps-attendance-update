package com.personal.attendance.v2.domain

import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.EngineConfig
import com.personal.attendance.v2.data.model.EventSource
import com.personal.attendance.v2.data.model.GpsEventType
import com.personal.attendance.v2.data.model.ProcessingStatus
import com.personal.attendance.v2.data.model.SessionState
import com.personal.attendance.v2.data.model.ShiftEntity
import com.personal.attendance.v2.util.TimeUtils

data class EngineResult(
    val updatedSession: AttendanceSessionEntity?,
    val processingStatus: ProcessingStatus,
    val detailMessage: String,
    val scheduleExitCheck: Boolean = false,
    val cancelExitCheck: Boolean = false,
    val notifyType: NotifyType = NotifyType.NONE
)

enum class NotifyType {
    NONE,
    CHECK_IN,
    PENDING_EXIT,
    CHECK_OUT
}

/**
 * Pure First Entry / Last Exit attendance state machine.
 *
 * Key guarantees:
 * 1. Scheduled shift end time is NEVER used as an automatic check-out time.
 * 2. Temporary exits move state to TEMPORARILY_OUT without closing attendance or deducting breaks.
 * 3. Re-entry returns state to ACTIVE keeping the original firstCheckInMillis untouched.
 * 4. Duplicate and out-of-order (stale) GPS events never corrupt or overwrite valid records.
 * 5. Final check-out uses the actual last recorded EXIT timestamp (pendingExitMillis), not the
 *    moment the grace timer expires.
 */
object AttendanceEngine {

    fun buildDedupeKey(eventType: GpsEventType, timestampMillis: Long, source: EventSource, debounceSeconds: Int): String {
        val windowMs = maxOf(1, debounceSeconds) * 1000L
        val bucket = timestampMillis / windowMs
        return "${eventType.name}_${source.name}_$bucket"
    }

    fun calculateDurationAndOvertime(
        firstCheckInMillis: Long?,
        endMillis: Long?,
        scheduledDurationMillis: Long
    ): Pair<Long, Long> {
        if (firstCheckInMillis == null || endMillis == null || endMillis <= firstCheckInMillis) {
            return 0L to 0L
        }
        val duration = endMillis - firstCheckInMillis
        val overtime = if (scheduledDurationMillis > 0L && duration > scheduledDurationMillis) {
            duration - scheduledDurationMillis
        } else {
            0L
        }
        return duration to overtime
    }

    /**
     * Reconciles a single GPS or manual event against the current open session (if any) and
     * the latest session for the logical shift date (if any).
     */
    fun processEvent(
        openSession: AttendanceSessionEntity?,
        sameDateSession: AttendanceSessionEntity?,
        eventType: GpsEventType,
        eventMillis: Long,
        source: EventSource,
        selectedShift: ShiftEntity,
        config: EngineConfig,
        nowMillis: Long = eventMillis
    ): EngineResult {
        return when (eventType) {
            GpsEventType.ENTER, GpsEventType.MANUAL_IN ->
                handleEnter(openSession, sameDateSession, eventType, eventMillis, source, selectedShift, config, nowMillis)
            GpsEventType.EXIT, GpsEventType.MANUAL_OUT ->
                handleExit(openSession, sameDateSession, eventType, eventMillis, source, config, nowMillis)
        }
    }

    private fun handleEnter(
        openSession: AttendanceSessionEntity?,
        sameDateSession: AttendanceSessionEntity?,
        eventType: GpsEventType,
        eventMillis: Long,
        source: EventSource,
        selectedShift: ShiftEntity,
        config: EngineConfig,
        nowMillis: Long
    ): EngineResult {
        val isManual = source == EventSource.MANUAL || eventType == GpsEventType.MANUAL_IN

        // Case 1: There is already an open session (ACTIVE or TEMPORARILY_OUT)
        if (openSession != null) {
            // Protect against older/out-of-order events overwriting current state
            if (!isManual && eventMillis < openSession.lastEventMillis) {
                return EngineResult(
                    updatedSession = null,
                    processingStatus = ProcessingStatus.IGNORED_OUT_OF_ORDER,
                    detailMessage = "Ignored stale ENTER (${TimeUtils.formatDateTimeShort(eventMillis)}) older than last event (${TimeUtils.formatDateTimeShort(openSession.lastEventMillis)})."
                )
            }

            val currentState = SessionState.fromString(openSession.state)
            return when (currentState) {
                SessionState.ACTIVE -> {
                    EngineResult(
                        updatedSession = null,
                        processingStatus = ProcessingStatus.IGNORED_DUPLICATE,
                        detailMessage = "Already checked in since ${TimeUtils.formatTime(openSession.firstCheckInMillis)}; duplicate ENTER ignored."
                    )
                }
                SessionState.TEMPORARILY_OUT -> {
                    val (dur, ot) = calculateDurationAndOvertime(
                        openSession.firstCheckInMillis,
                        eventMillis,
                        openSession.scheduledDurationMillis
                    )
                    val updated = openSession.copy(
                        state = SessionState.ACTIVE.name,
                        pendingExitMillis = null,
                        lastEventMillis = maxOf(openSession.lastEventMillis, eventMillis),
                        totalDurationMillis = dur,
                        overtimeMillis = ot,
                        breakCount = openSession.breakCount + 1,
                        updatedAtMillis = nowMillis
                    )
                    EngineResult(
                        updatedSession = updated,
                        processingStatus = ProcessingStatus.CONTINUED_SESSION,
                        detailMessage = "Returned to office at ${TimeUtils.formatTime(eventMillis)}. Continuing session started at ${TimeUtils.formatTime(openSession.firstCheckInMillis)}.",
                        cancelExitCheck = true
                    )
                }
                else -> createNewSession(eventMillis, isManual, selectedShift, nowMillis)
            }
        }

        // Case 2: No open session, but there is already a COMPLETED session for the logical shift date
        if (sameDateSession != null) {
            val sameState = SessionState.fromString(sameDateSession.state)
            if (sameState == SessionState.COMPLETED) {
                // Never let an older GPS event corrupt a completed session
                if (!isManual && eventMillis <= sameDateSession.lastEventMillis) {
                    return EngineResult(
                        updatedSession = null,
                        processingStatus = ProcessingStatus.IGNORED_OUT_OF_ORDER,
                        detailMessage = "Ignored stale ENTER (${TimeUtils.formatDateTimeShort(eventMillis)}) earlier than completed session event (${TimeUtils.formatDateTimeShort(sameDateSession.lastEventMillis)})."
                    )
                }
                // Respect manual check-out unless the user explicitly does a manual check-in
                if (sameDateSession.manuallyClosed && !isManual) {
                    return EngineResult(
                        updatedSession = null,
                        processingStatus = ProcessingStatus.IGNORED_MANUAL_CLOSED,
                        detailMessage = "Today's attendance was manually checked out. GPS re-entry ignored."
                    )
                }
                // If auto-closed after grace period and user returns during same shift day, reopen instead of duplicating!
                if (isManual || config.reopenAutoClosedSameShift) {
                    val (dur, ot) = calculateDurationAndOvertime(
                        sameDateSession.firstCheckInMillis,
                        eventMillis,
                        sameDateSession.scheduledDurationMillis
                    )
                    val reopened = sameDateSession.copy(
                        state = SessionState.ACTIVE.name,
                        pendingExitMillis = null,
                        finalCheckOutMillis = null,
                        manuallyClosed = false,
                        lastEventMillis = maxOf(sameDateSession.lastEventMillis, eventMillis),
                        totalDurationMillis = dur,
                        overtimeMillis = ot,
                        breakCount = sameDateSession.breakCount + 1,
                        hasManualCorrection = sameDateSession.hasManualCorrection || isManual,
                        updatedAtMillis = nowMillis
                    )
                    return EngineResult(
                        updatedSession = reopened,
                        processingStatus = ProcessingStatus.REOPENED_SESSION,
                        detailMessage = "Reopened session from ${TimeUtils.formatTime(sameDateSession.firstCheckInMillis)} upon return at ${TimeUtils.formatTime(eventMillis)}. No duplicate check-in created.",
                        cancelExitCheck = true
                    )
                }
            }
        }

        // Case 3: Genuine first entry of the attendance session
        return createNewSession(eventMillis, isManual, selectedShift, nowMillis)
    }

    private fun createNewSession(
        eventMillis: Long,
        isManual: Boolean,
        shift: ShiftEntity,
        nowMillis: Long
    ): EngineResult {
        val attendanceDate = TimeUtils.determineAttendanceDate(eventMillis, shift)
        val schedDur = TimeUtils.computeScheduledDurationMillis(shift.startMinutes, shift.endMinutes)
        val session = AttendanceSessionEntity(
            attendanceDate = attendanceDate,
            shiftId = shift.id,
            shiftCode = shift.code,
            shiftName = shift.name,
            scheduledStartMinutes = shift.startMinutes,
            scheduledEndMinutes = shift.endMinutes,
            crossesMidnight = shift.crossesMidnight,
            state = SessionState.ACTIVE.name,
            firstCheckInMillis = eventMillis,
            pendingExitMillis = null,
            lastExitMillis = null,
            finalCheckOutMillis = null,
            lastEventMillis = eventMillis,
            totalDurationMillis = 0L,
            scheduledDurationMillis = schedDur,
            overtimeMillis = 0L,
            breakCount = 0,
            isManualEntry = isManual,
            hasManualCorrection = isManual,
            manuallyClosed = false,
            notes = if (isManual) "Manual check-in" else "",
            createdAtMillis = nowMillis,
            updatedAtMillis = nowMillis
        )
        return EngineResult(
            updatedSession = session,
            processingStatus = ProcessingStatus.CHECK_IN,
            detailMessage = "${if (isManual) "Manual" else "GPS"} check-in recorded at ${TimeUtils.formatTime(eventMillis)} for $attendanceDate (${shift.name}).",
            cancelExitCheck = true,
            notifyType = NotifyType.CHECK_IN
        )
    }

    private fun handleExit(
        openSession: AttendanceSessionEntity?,
        sameDateSession: AttendanceSessionEntity?,
        eventType: GpsEventType,
        eventMillis: Long,
        source: EventSource,
        config: EngineConfig,
        nowMillis: Long
    ): EngineResult {
        val isManual = source == EventSource.MANUAL || eventType == GpsEventType.MANUAL_OUT

        if (openSession == null) {
            // Protect against stale exit arriving after a session is already completed
            if (sameDateSession != null && !isManual && eventMillis <= sameDateSession.lastEventMillis) {
                return EngineResult(
                    updatedSession = null,
                    processingStatus = ProcessingStatus.IGNORED_OUT_OF_ORDER,
                    detailMessage = "Ignored stale EXIT (${TimeUtils.formatDateTimeShort(eventMillis)}) older than completed session."
                )
            }
            return EngineResult(
                updatedSession = null,
                processingStatus = ProcessingStatus.IGNORED_NO_ACTIVE_SESSION,
                detailMessage = "Ignored EXIT at ${TimeUtils.formatTime(eventMillis)} — no active attendance session."
            )
        }

        // Ignore older out-of-order GPS exit
        if (!isManual && eventMillis < openSession.lastEventMillis) {
            return EngineResult(
                updatedSession = null,
                processingStatus = ProcessingStatus.IGNORED_OUT_OF_ORDER,
                detailMessage = "Ignored stale EXIT (${TimeUtils.formatDateTimeShort(eventMillis)}) older than last event (${TimeUtils.formatDateTimeShort(openSession.lastEventMillis)})."
            )
        }

        val currentState = SessionState.fromString(openSession.state)

        // Manual check-out closes immediately using the chosen/current time
        if (isManual) {
            val checkOutMillis = maxOf(openSession.firstCheckInMillis ?: eventMillis, eventMillis)
            val (dur, ot) = calculateDurationAndOvertime(
                openSession.firstCheckInMillis,
                checkOutMillis,
                openSession.scheduledDurationMillis
            )
            val completed = openSession.copy(
                state = SessionState.COMPLETED.name,
                pendingExitMillis = null,
                lastExitMillis = checkOutMillis,
                finalCheckOutMillis = checkOutMillis,
                lastEventMillis = maxOf(openSession.lastEventMillis, checkOutMillis),
                totalDurationMillis = dur,
                overtimeMillis = ot,
                hasManualCorrection = true,
                manuallyClosed = true,
                updatedAtMillis = nowMillis
            )
            return EngineResult(
                updatedSession = completed,
                processingStatus = ProcessingStatus.CHECK_OUT,
                detailMessage = "Manual check-out at ${TimeUtils.formatTime(checkOutMillis)}. Total: ${TimeUtils.formatDuration(dur)}.",
                cancelExitCheck = true,
                notifyType = NotifyType.CHECK_OUT
            )
        }

        // Automatic GPS EXIT handling
        return when (currentState) {
            SessionState.TEMPORARILY_OUT -> {
                // Duplicate EXIT while already awaiting final exit (GPS edge jitter) -> keep original departure time!
                EngineResult(
                    updatedSession = null,
                    processingStatus = ProcessingStatus.IGNORED_DUPLICATE,
                    detailMessage = "Duplicate EXIT at ${TimeUtils.formatTime(eventMillis)} ignored; pending exit remains ${TimeUtils.formatTime(openSession.pendingExitMillis)}."
                )
            }
            SessionState.ACTIVE -> {
                val (durSoFar, otSoFar) = calculateDurationAndOvertime(
                    openSession.firstCheckInMillis,
                    eventMillis,
                    openSession.scheduledDurationMillis
                )
                val updated = openSession.copy(
                    state = SessionState.TEMPORARILY_OUT.name,
                    pendingExitMillis = eventMillis,
                    lastExitMillis = eventMillis,
                    lastEventMillis = maxOf(openSession.lastEventMillis, eventMillis),
                    totalDurationMillis = durSoFar,
                    overtimeMillis = otSoFar,
                    updatedAtMillis = nowMillis
                )
                EngineResult(
                    updatedSession = updated,
                    processingStatus = ProcessingStatus.PENDING_EXIT,
                    detailMessage = "Left office at ${TimeUtils.formatTime(eventMillis)}. Awaiting return or ${config.exitGraceMinutes}m grace confirmation before final check-out.",
                    scheduleExitCheck = config.autoFinalizeOnGraceExpiry,
                    notifyType = NotifyType.PENDING_EXIT
                )
            }
            else -> EngineResult(
                updatedSession = null,
                processingStatus = ProcessingStatus.IGNORED_NO_ACTIVE_SESSION,
                detailMessage = "Session is not active."
            )
        }
    }

    /**
     * Finalizes a TEMPORARILY_OUT session once its grace window has elapsed without a re-entry.
     * ALWAYS uses pendingExitMillis (the actual departure timestamp), never 'nowMillis' and never
     * the scheduled shift end time.
     */
    fun finalizePendingExitIfDue(
        session: AttendanceSessionEntity,
        nowMillis: Long,
        graceMinutes: Int,
        autoFinalizeEnabled: Boolean
    ): EngineResult? {
        if (!autoFinalizeEnabled) return null
        if (SessionState.fromString(session.state) != SessionState.TEMPORARILY_OUT) return null
        val pendingExit = session.pendingExitMillis ?: return null
        val graceMillis = maxOf(1, graceMinutes) * 60_000L
        if (nowMillis < pendingExit + graceMillis) return null

        val (dur, ot) = calculateDurationAndOvertime(
            session.firstCheckInMillis,
            pendingExit,
            session.scheduledDurationMillis
        )
        val completed = session.copy(
            state = SessionState.COMPLETED.name,
            pendingExitMillis = null,
            finalCheckOutMillis = pendingExit,
            lastExitMillis = pendingExit,
            totalDurationMillis = dur,
            overtimeMillis = ot,
            updatedAtMillis = nowMillis
        )
        return EngineResult(
            updatedSession = completed,
            processingStatus = ProcessingStatus.CHECK_OUT,
            detailMessage = "Final check-out confirmed at actual last exit ${TimeUtils.formatTime(pendingExit)}. Total: ${TimeUtils.formatDuration(dur)}.",
            cancelExitCheck = true,
            notifyType = NotifyType.CHECK_OUT
        )
    }
}
