package com.personal.attendance.v2

import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.BackupPayload
import com.personal.attendance.v2.data.model.OfficeLocationEntity
import com.personal.attendance.v2.data.model.SessionState
import com.personal.attendance.v2.data.model.ShiftEntity
import com.personal.attendance.v2.domain.BackupSerializer
import com.personal.attendance.v2.domain.CsvExporter
import com.personal.attendance.v2.domain.MonthlyReportCalculator
import com.personal.attendance.v2.util.DistanceUtils
import com.personal.attendance.v2.util.TimeUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MonthlyReportAndExportTest {

    private fun ms(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        TimeUtils.toEpochMillis(LocalDate.of(y, m, d), h, min)

    @Test
    fun monthlyReport_countsNightShiftAsSingleDay_andCalculatesTotals() {
        val sessions = listOf(
            AttendanceSessionEntity(
                id = 1L, attendanceDate = "2026-12-01",
                shiftId = 1L, shiftCode = "MORNING", shiftName = "Morning",
                scheduledStartMinutes = 480, scheduledEndMinutes = 1020, crossesMidnight = false,
                state = SessionState.COMPLETED.name,
                firstCheckInMillis = ms(2026, 12, 1, 8, 0),
                finalCheckOutMillis = ms(2026, 12, 1, 18, 0),
                totalDurationMillis = 10L * 3_600_000L,
                scheduledDurationMillis = 9L * 3_600_000L,
                overtimeMillis = 1L * 3_600_000L
            ),
            AttendanceSessionEntity(
                id = 2L, attendanceDate = "2026-12-02",
                shiftId = 4L, shiftCode = "NIGHT", shiftName = "Night",
                scheduledStartMinutes = 1290, scheduledEndMinutes = 480, crossesMidnight = true,
                state = SessionState.COMPLETED.name,
                firstCheckInMillis = ms(2026, 12, 2, 21, 30),
                finalCheckOutMillis = ms(2026, 12, 3, 8, 30),
                totalDurationMillis = 11L * 3_600_000L,
                scheduledDurationMillis = 10L * 3_600_000L + 30L * 60_000L,
                overtimeMillis = 30L * 60_000L,
                hasManualCorrection = true
            ),
            AttendanceSessionEntity(
                id = 3L, attendanceDate = "2026-12-04",
                shiftId = 1L, shiftCode = "MORNING", shiftName = "Morning",
                scheduledStartMinutes = 480, scheduledEndMinutes = 1020, crossesMidnight = false,
                state = SessionState.ACTIVE.name,
                firstCheckInMillis = ms(2026, 12, 4, 8, 10),
                finalCheckOutMillis = null,
                totalDurationMillis = 0L,
                scheduledDurationMillis = 9L * 3_600_000L,
                overtimeMillis = 0L
            )
        )

        val summary = MonthlyReportCalculator.calculate(2026, 12, "All Shifts", sessions)
        assertEquals(3, summary.totalAttendanceDays) // Night shift counts as 1 day!
        assertEquals(21L * 3_600_000L, summary.totalRecordedMillis)
        assertEquals(10L * 3_600_000L + 30L * 60_000L, summary.averageDailyMillis)
        assertEquals(90L * 60_000L, summary.totalOvertimeMillis)
        assertEquals(1, summary.missingCheckOutCount)
        assertEquals(1, summary.manualCorrectionCount)

        val nightOnly = MonthlyReportCalculator.calculate(2026, 12, "Night", sessions)
        assertEquals(1, nightOnly.totalAttendanceDays)
    }

    @Test
    fun csvExport_includesRequiredHeadersAndData() {
        val session = AttendanceSessionEntity(
            id = 1L, attendanceDate = "2026-12-25",
            shiftId = 1L, shiftCode = "MORNING", shiftName = "Morning",
            scheduledStartMinutes = 480, scheduledEndMinutes = 1020, crossesMidnight = false,
            state = SessionState.COMPLETED.name,
            firstCheckInMillis = ms(2026, 12, 25, 8, 0),
            finalCheckOutMillis = ms(2026, 12, 25, 21, 0),
            totalDurationMillis = 13L * 3_600_000L,
            scheduledDurationMillis = 9L * 3_600_000L,
            overtimeMillis = 4L * 3_600_000L
        )
        val csv = CsvExporter.toCsv(listOf(session))
        assertTrue(csv.startsWith("Date,Shift,First Check-In,Final Check-Out,Total Duration,Scheduled Shift Duration,Overtime,Attendance Status,Manual Correction Status"))
        assertTrue(csv.contains("2026-12-25,Morning"))
        assertTrue(csv.contains("13h 00m"))
        assertTrue(csv.contains("4h 00m"))
        assertTrue(csv.contains("Auto (GPS)"))
    }

    @Test
    fun backupRoundTrip_preservesAllData_andRejectsWrongPackage() {
        val payload = BackupPayload(
            schemaVersion = BackupSerializer.CURRENT_SCHEMA_VERSION,
            appVersion = "2.0.0",
            packageName = "com.personal.attendance.v2",
            createdAtMillis = ms(2026, 12, 25, 20, 0),
            createdAtIst = "25 Dec 2026, 08:00 PM",
            officeLocation = OfficeLocationEntity(1, "HQ", 19.0330, 73.0297, 150, true, true, ms(2026, 12, 25, 20, 0)),
            shifts = listOf(ShiftEntity(1L, "MORNING", "Morning", 480, 1020, false, true, 1)),
            preferences = mapOf("exit_grace_minutes" to 90, "notify_check_in" to true),
            attendanceSessions = listOf(
                AttendanceSessionEntity(
                    id = 1L, attendanceDate = "2026-12-25",
                    shiftId = 1L, shiftCode = "MORNING", shiftName = "Morning",
                    scheduledStartMinutes = 480, scheduledEndMinutes = 1020, crossesMidnight = false,
                    state = SessionState.COMPLETED.name,
                    firstCheckInMillis = ms(2026, 12, 25, 8, 0),
                    finalCheckOutMillis = ms(2026, 12, 25, 21, 0),
                    totalDurationMillis = 13L * 3_600_000L,
                    scheduledDurationMillis = 9L * 3_600_000L,
                    overtimeMillis = 4L * 3_600_000L
                )
            ),
            gpsEvents = emptyList(),
            manualCorrections = emptyList(),
            backupMetadata = emptyList()
        )

        val encoded = BackupSerializer.encode(payload)
        val decoded = BackupSerializer.decodeAndValidate(encoded)
        assertEquals(1, decoded.attendanceSessions.size)
        assertEquals("HQ", decoded.officeLocation!!.name)
        assertEquals(150, decoded.officeLocation!!.radiusMeters)
        assertEquals(13L * 3_600_000L, decoded.attendanceSessions.first().totalDurationMillis)

        // Ensure package validation blocks V1 or tampered backups
        val badPkg = encoded.replace("com.personal.attendance.v2", "com.personal.attendance.v1")
        var rejected = false
        try {
            BackupSerializer.decodeAndValidate(badPkg)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun distanceUtils_validatesCoordsAndRadius() {
        val samePoint = DistanceUtils.distanceMeters(19.0330, 73.0297, 19.0330, 73.0297)
        assertTrue(samePoint < 0.01)
        val approx100m = DistanceUtils.distanceMeters(19.0330, 73.0297, 19.0339, 73.0297)
        assertTrue(approx100m in 90.0..110.0)
        assertTrue(DistanceUtils.isValidRadius(50))
        assertTrue(DistanceUtils.isValidRadius(150))
        assertTrue(DistanceUtils.isValidRadius(1000))
        assertTrue(!DistanceUtils.isValidRadius(49))
        assertTrue(!DistanceUtils.isValidRadius(1001))
    }
}
