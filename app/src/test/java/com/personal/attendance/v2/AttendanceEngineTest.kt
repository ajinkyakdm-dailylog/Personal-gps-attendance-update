package com.personal.attendance.v2

import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.EngineConfig
import com.personal.attendance.v2.data.model.EventSource
import com.personal.attendance.v2.data.model.GpsEventType
import com.personal.attendance.v2.data.model.ProcessingStatus
import com.personal.attendance.v2.data.model.SessionState
import com.personal.attendance.v2.data.model.ShiftEntity
import com.personal.attendance.v2.domain.AttendanceEngine
import com.personal.attendance.v2.util.TimeUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AttendanceEngineTest {

    private val morningShift = ShiftEntity(
        id = 1L,
        code = "MORNING",
        name = "Morning",
        startMinutes = 8 * 60,
        endMinutes = 17 * 60,
        crossesMidnight = false,
        isSelected = true
    )

    private val nightShift = ShiftEntity(
        id = 4L,
        code = "NIGHT",
        name = "Night",
        startMinutes = 21 * 60 + 30,
        endMinutes = 8 * 60,
        crossesMidnight = true,
        isSelected = false
    )

    private val defaultConfig = EngineConfig(
        exitGraceMinutes = 90,
        debounceSeconds = 60,
        autoFinalizeOnGraceExpiry = true,
        reopenAutoClosedSameShift = true
    )

    private fun istMs(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return TimeUtils.toEpochMillis(LocalDate.of(year, month, day), hour, minute)
    }

    @Test
    fun fullPromptExample_multipleBreaks_andExtendedEvening_records13Hours() {
        var session: AttendanceSessionEntity? = null

        // 08:00 AM Enter -> First check-in
        val r1 = AttendanceEngine.processEvent(
            openSession = session,
            sameDateSession = null,
            eventType = GpsEventType.ENTER,
            eventMillis = istMs(2026, 12, 25, 8, 0),
            source = EventSource.GEOFENCE,
            selectedShift = morningShift,
            config = defaultConfig
        )
        assertEquals(ProcessingStatus.CHECK_IN, r1.processingStatus)
        session = r1.updatedSession!!.copy(id = 1L)
        assertEquals(SessionState.ACTIVE.name, session.state)

        // 11:00 AM Exit -> Temporarily out (NOT closed)
        val r2 = AttendanceEngine.processEvent(
            openSession = session, sameDateSession = session,
            eventType = GpsEventType.EXIT, eventMillis = istMs(2026, 12, 25, 11, 0),
            source = EventSource.GEOFENCE, selectedShift = morningShift, config = defaultConfig
        )
        assertEquals(ProcessingStatus.PENDING_EXIT, r2.processingStatus)
        session = r2.updatedSession!!
        assertEquals(SessionState.TEMPORARILY_OUT.name, session.state)
        assertNull(session.finalCheckOutMillis)

        // 11:20 AM Return -> Continue same session (no new check-in)
        val r3 = AttendanceEngine.processEvent(
            openSession = session, sameDateSession = session,
            eventType = GpsEventType.ENTER, eventMillis = istMs(2026, 12, 25, 11, 20),
            source = EventSource.GEOFENCE, selectedShift = morningShift, config = defaultConfig
        )
        assertEquals(ProcessingStatus.CONTINUED_SESSION, r3.processingStatus)
        assertTrue(r3.cancelExitCheck)
        session = r3.updatedSession!!
        assertEquals(istMs(2026, 12, 25, 8, 0), session.firstCheckInMillis)

        // 01:30 PM Exit & 01:50 PM Return -> Lunch break
        session = AttendanceEngine.processEvent(
            openSession = session, sameDateSession = session,
            eventType = GpsEventType.EXIT, eventMillis = istMs(2026, 12, 25, 13, 30),
            source = EventSource.GEOFENCE, selectedShift = morningShift, config = defaultConfig
        ).updatedSession!!
        session = AttendanceEngine.processEvent(
            openSession = session, sameDateSession = session,
            eventType = GpsEventType.ENTER, eventMillis = istMs(2026, 12, 25, 13, 50),
            source = EventSource.GEOFENCE, selectedShift = morningShift, config = defaultConfig
        ).updatedSession!!

        // 06:00 PM Exit (after scheduled 05:00 PM end!) -> Pending final exit
        val r6 = AttendanceEngine.processEvent(
            openSession = session, sameDateSession = session,
            eventType = GpsEventType.EXIT, eventMillis = istMs(2026, 12, 25, 18, 0),
            source = EventSource.GEOFENCE, selectedShift = morningShift, config = defaultConfig
        )
        assertEquals(ProcessingStatus.PENDING_EXIT, r6.processingStatus)
        session = r6.updatedSession!!

        // 06:30 PM Return -> Continue attendance
        val r7 = AttendanceEngine.processEvent(
            openSession = session, sameDateSession = session,
            eventType = GpsEventType.ENTER, eventMillis = istMs(2026, 12, 25, 18, 30),
            source = EventSource.GEOFENCE, selectedShift = morningShift, config = defaultConfig
        )
        assertEquals(ProcessingStatus.CONTINUED_SESSION, r7.processingStatus)
        session = r7.updatedSession!!

        // 09:00 PM Final Exit
        val r8 = AttendanceEngine.processEvent(
            openSession = session, sameDateSession = session,
            eventType = GpsEventType.EXIT, eventMillis = istMs(2026, 12, 25, 21, 0),
            source = EventSource.GEOFENCE, selectedShift = morningShift, config = defaultConfig
        )
        assertEquals(ProcessingStatus.PENDING_EXIT, r8.processingStatus)
        session = r8.updatedSession!!

        // Grace period not yet elapsed (10:00 PM -> 60m < 90m)
        assertNull(
            AttendanceEngine.finalizePendingExitIfDue(
                session, istMs(2026, 12, 25, 22, 0), 90, true
            )
        )

        // Grace period expires at 10:30 PM -> Final check-out MUST be 09:00 PM (NOT 10:30 PM, NOT 05:00 PM!)
        val finalized = AttendanceEngine.finalizePendingExitIfDue(
            session, istMs(2026, 12, 25, 22, 30), 90, true
        )
        assertNotNull(finalized)
        val done = finalized!!.updatedSession!!
        assertEquals(SessionState.COMPLETED.name, done.state)
        assertEquals(istMs(2026, 12, 25, 8, 0), done.firstCheckInMillis)
        assertEquals(istMs(2026, 12, 25, 21, 0), done.finalCheckOutMillis)
        assertEquals(13L * 3_600_000L, done.totalDurationMillis) // 13 hours, zero break deduction
        assertEquals(4L * 3_600_000L, done.overtimeMillis)       // 13h - 9h scheduled = 4h overtime
        assertEquals(3, done.breakCount)
    }

    @Test
    fun duplicateEnterAndDuplicateExit_areSafelyIgnored() {
        val enterRes = AttendanceEngine.processEvent(
            null, null, GpsEventType.ENTER, istMs(2026, 12, 25, 9, 0),
            EventSource.GEOFENCE, morningShift, defaultConfig
        )
        val active = enterRes.updatedSession!!.copy(id = 1L)

        // Duplicate ENTER while active
        val dupEnter = AttendanceEngine.processEvent(
            active, active, GpsEventType.ENTER, istMs(2026, 12, 25, 9, 5),
            EventSource.GEOFENCE, morningShift, defaultConfig
        )
        assertEquals(ProcessingStatus.IGNORED_DUPLICATE, dupEnter.processingStatus)
        assertNull(dupEnter.updatedSession)

        // First EXIT at 18:00
        val out1 = AttendanceEngine.processEvent(
            active, active, GpsEventType.EXIT, istMs(2026, 12, 25, 18, 0),
            EventSource.GEOFENCE, morningShift, defaultConfig
        ).updatedSession!!

        // Duplicate EXIT at 18:04 -> ignored, pendingExitMillis stays 18:00!
        val dupExit = AttendanceEngine.processEvent(
            out1, out1, GpsEventType.EXIT, istMs(2026, 12, 25, 18, 4),
            EventSource.GEOFENCE, morningShift, defaultConfig
        )
        assertEquals(ProcessingStatus.IGNORED_DUPLICATE, dupExit.processingStatus)
        assertNull(dupExit.updatedSession)
        assertEquals(istMs(2026, 12, 25, 18, 0), out1.pendingExitMillis)
    }

    @Test
    fun outOfOrderStaleEvent_neverOverwritesValidRecord() {
        val active = AttendanceEngine.processEvent(
            null, null, GpsEventType.ENTER, istMs(2026, 12, 25, 9, 0),
            EventSource.GEOFENCE, morningShift, defaultConfig
        ).updatedSession!!.copy(id = 1L)

        val stale = AttendanceEngine.processEvent(
            active, active, GpsEventType.EXIT, istMs(2026, 12, 25, 8, 30),
            EventSource.GEOFENCE, morningShift, defaultConfig
        )
        assertEquals(ProcessingStatus.IGNORED_OUT_OF_ORDER, stale.processingStatus)
        assertNull(stale.updatedSession)
    }

    @Test
    fun nightShift_crossesMidnight_singleAttendanceDateAndCorrectDuration() {
        // Check in at 09:25 PM on 25 Dec
        val rIn = AttendanceEngine.processEvent(
            null, null, GpsEventType.ENTER, istMs(2026, 12, 25, 21, 25),
            EventSource.GEOFENCE, nightShift, defaultConfig
        )
        var session = rIn.updatedSession!!.copy(id = 2L)
        assertEquals("2026-12-25", session.attendanceDate)

        // Break across midnight: leave 01:00 AM on 26 Dec, return 01:25 AM on 26 Dec
        session = AttendanceEngine.processEvent(
            session, session, GpsEventType.EXIT, istMs(2026, 12, 26, 1, 0),
            EventSource.GEOFENCE, nightShift, defaultConfig
        ).updatedSession!!
        session = AttendanceEngine.processEvent(
            session, session, GpsEventType.ENTER, istMs(2026, 12, 26, 1, 25),
            EventSource.GEOFENCE, nightShift, defaultConfig
        ).updatedSession!!

        // Final exit at 08:25 AM on 26 Dec -> grace expires 09:55 AM
        session = AttendanceEngine.processEvent(
            session, session, GpsEventType.EXIT, istMs(2026, 12, 26, 8, 25),
            EventSource.GEOFENCE, nightShift, defaultConfig
        ).updatedSession!!

        val finalized = AttendanceEngine.finalizePendingExitIfDue(
            session, istMs(2026, 12, 26, 10, 0), 90, true
        )!!.updatedSession!!

        assertEquals("2026-12-25", finalized.attendanceDate)
        assertEquals(11L * 3_600_000L, finalized.totalDurationMillis)      // 21:25 -> 08:25 = 11h
        assertEquals(10L * 3_600_000L + 30L * 60_000L, finalized.scheduledDurationMillis)
        assertEquals(30L * 60_000L, finalized.overtimeMillis)              // 30m overtime

        // Late entry after midnight (00:30 AM on 26 Dec) also maps to 25 Dec
        assertEquals("2026-12-25", TimeUtils.determineAttendanceDate(istMs(2026, 12, 26, 0, 30), nightShift))
    }

    @Test
    fun reopenAutoFinalizedSession_whenUserReturnsSameShift_preventsDuplicateCheckIn() {
        val active = AttendanceEngine.processEvent(
            null, null, GpsEventType.ENTER, istMs(2026, 12, 25, 8, 0),
            EventSource.GEOFENCE, morningShift, defaultConfig
        ).updatedSession!!.copy(id = 3L)

        val tempOut = AttendanceEngine.processEvent(
            active, active, GpsEventType.EXIT, istMs(2026, 12, 25, 13, 0),
            EventSource.GEOFENCE, morningShift, defaultConfig
        ).updatedSession!!

        val autoClosed = AttendanceEngine.finalizePendingExitIfDue(
            tempOut, istMs(2026, 12, 25, 15, 0), 90, true
        )!!.updatedSession!!
        assertEquals(SessionState.COMPLETED.name, autoClosed.state)

        // Returns at 15:30 PM
        val reopen = AttendanceEngine.processEvent(
            null, autoClosed, GpsEventType.ENTER, istMs(2026, 12, 25, 15, 30),
            EventSource.GEOFENCE, morningShift, defaultConfig
        )
        assertEquals(ProcessingStatus.REOPENED_SESSION, reopen.processingStatus)
        assertEquals(SessionState.ACTIVE.name, reopen.updatedSession!!.state)
        assertEquals(istMs(2026, 12, 25, 8, 0), reopen.updatedSession!!.firstCheckInMillis)
        assertNull(reopen.updatedSession!!.finalCheckOutMillis)
    }

    @Test
    fun manualCheckOut_blocksAutomaticGpsReopen() {
        val active = AttendanceEngine.processEvent(
            null, null, GpsEventType.ENTER, istMs(2026, 12, 25, 9, 0),
            EventSource.GEOFENCE, morningShift, defaultConfig
        ).updatedSession!!.copy(id = 4L)

        val manualOut = AttendanceEngine.processEvent(
            active, active, GpsEventType.MANUAL_OUT, istMs(2026, 12, 25, 17, 30),
            EventSource.MANUAL, morningShift, defaultConfig
        ).updatedSession!!
        assertTrue(manualOut.manuallyClosed)

        val gpsReenter = AttendanceEngine.processEvent(
            null, manualOut, GpsEventType.ENTER, istMs(2026, 12, 25, 17, 45),
            EventSource.GEOFENCE, morningShift, defaultConfig
        )
        assertEquals(ProcessingStatus.IGNORED_MANUAL_CLOSED, gpsReenter.processingStatus)
        assertNull(gpsReenter.updatedSession)
    }
}
