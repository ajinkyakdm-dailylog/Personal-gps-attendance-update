package com.personal.attendance.v2.domain

import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.CalendarDayCell
import com.personal.attendance.v2.data.model.MonthlyReportSummary
import com.personal.attendance.v2.data.model.SessionState
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

object MonthlyReportCalculator {

    /**
     * Builds monthly statistics and calendar cells.
     * Night shift sessions use their shift-start attendanceDate (stored in DB), so a single
     * overnight shift ALWAYS counts as exactly 1 attendance day.
     */
    fun calculate(
        year: Int,
        month: Int,
        shiftFilterName: String,
        allSessionsForMonth: List<AttendanceSessionEntity>
    ): MonthlyReportSummary {
        val filtered = if (shiftFilterName.equals("All Shifts", ignoreCase = true)) {
            allSessionsForMonth
        } else {
            allSessionsForMonth.filter { it.shiftName.equals(shiftFilterName, ignoreCase = true) }
        }

        // Distinct attendance dates ensures one session/day (even night crossover) counts as 1 day
        val distinctDays = filtered.map { it.attendanceDate }.toSet().size
        val completedSessions = filtered.filter {
            SessionState.fromString(it.state) == SessionState.COMPLETED && it.finalCheckOutMillis != null
        }

        val totalRecordedMillis = completedSessions.sumOf { maxOf(0L, it.totalDurationMillis) }
        val totalOvertimeMillis = completedSessions.sumOf { maxOf(0L, it.overtimeMillis) }
        val avgDailyMillis = if (completedSessions.isNotEmpty()) {
            totalRecordedMillis / completedSessions.size
        } else {
            0L
        }

        val missingCheckOutCount = filtered.count {
            SessionState.fromString(it.state) != SessionState.COMPLETED || it.finalCheckOutMillis == null
        }
        val manualCorrectionCount = filtered.count { it.hasManualCorrection || it.isManualEntry }

        val byDate = filtered.groupBy { it.attendanceDate }
        val ym = YearMonth.of(year, month)
        val firstDay = LocalDate.of(year, month, 1)
        // Sunday = 0, Monday = 1, ..., Saturday = 6
        val leadingEmpty = firstDay.dayOfWeek.value % 7
        val cells = mutableListOf<CalendarDayCell>()

        repeat(leadingEmpty) {
            cells.add(CalendarDayCell(null, null, null, "EMPTY"))
        }

        val isoFmt = DateTimeFormatter.ISO_LOCAL_DATE
        for (day in 1..ym.lengthOfMonth()) {
            val date = LocalDate.of(year, month, day)
            val iso = date.format(isoFmt)
            val daySession = byDate[iso]?.maxByOrNull { it.updatedAtMillis }
            val tag = when {
                daySession == null -> "NONE"
                SessionState.fromString(daySession.state) == SessionState.COMPLETED && daySession.finalCheckOutMillis != null -> "COMPLETED"
                SessionState.fromString(daySession.state) == SessionState.ACTIVE ||
                    SessionState.fromString(daySession.state) == SessionState.TEMPORARILY_OUT -> {
                    val todayIst = LocalDate.now(com.personal.attendance.v2.util.TimeUtils.IST_ZONE)
                    if (date.isBefore(todayIst)) "MISSING" else "ACTIVE"
                }
                else -> "MISSING"
            }
            cells.add(CalendarDayCell(day, iso, daySession, tag))
        }

        return MonthlyReportSummary(
            year = year,
            month = month,
            shiftFilterName = shiftFilterName,
            totalAttendanceDays = distinctDays,
            totalRecordedMillis = totalRecordedMillis,
            averageDailyMillis = avgDailyMillis,
            totalOvertimeMillis = totalOvertimeMillis,
            missingCheckOutCount = missingCheckOutCount,
            manualCorrectionCount = manualCorrectionCount,
            sessions = filtered.sortedByDescending { it.attendanceDate },
            calendarCells = cells
        )
    }
}
