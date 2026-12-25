package com.personal.attendance.v2.domain

import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.util.TimeUtils

object CsvExporter {

    private val HEADERS = listOf(
        "Date",
        "Shift",
        "First Check-In",
        "Final Check-Out",
        "Total Duration",
        "Scheduled Shift Duration",
        "Overtime",
        "Attendance Status",
        "Manual Correction Status"
    )

    fun toCsv(sessions: List<AttendanceSessionEntity>): String {
        val sb = StringBuilder()
        sb.append(HEADERS.joinToString(",") { escape(it) }).append("\r\n")

        for (s in sessions.sortedBy { it.attendanceDate }) {
            val manualLabel = when {
                s.isManualEntry && s.hasManualCorrection -> "Manual Entry / Corrected"
                s.isManualEntry -> "Manual Entry"
                s.hasManualCorrection -> "Corrected"
                else -> "Auto (GPS)"
            }
            val row = listOf(
                s.attendanceDate,
                s.shiftName,
                s.firstCheckInMillis?.let { TimeUtils.formatDateTimeFull(it) } ?: "Missing",
                s.finalCheckOutMillis?.let { TimeUtils.formatDateTimeFull(it) } ?: "Missing",
                TimeUtils.formatDuration(s.totalDurationMillis),
                TimeUtils.formatDuration(s.scheduledDurationMillis),
                TimeUtils.formatDuration(s.overtimeMillis),
                s.state,
                manualLabel
            )
            sb.append(row.joinToString(",") { escape(it) }).append("\r\n")
        }
        return sb.toString()
    }

    private fun escape(value: String): String {
        val needsQuote = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        return if (needsQuote) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }
}
