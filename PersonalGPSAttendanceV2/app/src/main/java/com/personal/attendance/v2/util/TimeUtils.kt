package com.personal.attendance.v2.util

import com.personal.attendance.v2.data.model.ShiftEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object TimeUtils {
    val IST_ZONE: ZoneId = ZoneId.of("Asia/Kolkata")

    private val ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE
    private val DISPLAY_DATE = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
    private val DISPLAY_DATE_HEADER = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy", Locale.ENGLISH)
    private val DISPLAY_TIME = DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH)
    private val DISPLAY_DATE_TIME_SHORT = DateTimeFormatter.ofPattern("dd MMM, hh:mm a", Locale.ENGLISH)
    private val DISPLAY_DATE_TIME_FULL = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", Locale.ENGLISH)
    private val DISPLAY_MONTH_YEAR = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
    private val FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ENGLISH)

    fun toIstDateTime(epochMillis: Long): LocalDateTime {
        return Instant.ofEpochMilli(epochMillis).atZone(IST_ZONE).toLocalDateTime()
    }

    fun toIstDate(epochMillis: Long): LocalDate {
        return Instant.ofEpochMilli(epochMillis).atZone(IST_ZONE).toLocalDate()
    }

    fun toIsoDateString(date: LocalDate): String = date.format(ISO_DATE)

    fun toIsoDateString(epochMillis: Long): String = toIstDate(epochMillis).format(ISO_DATE)

    fun parseIsoDate(isoDate: String): LocalDate = LocalDate.parse(isoDate, ISO_DATE)

    fun formatDisplayDate(isoDate: String): String {
        return try {
            parseIsoDate(isoDate).format(DISPLAY_DATE)
        } catch (_: Exception) {
            isoDate
        }
    }

    fun formatHeaderDate(epochMillis: Long): String = toIstDateTime(epochMillis).format(DISPLAY_DATE_HEADER)

    fun formatTime(epochMillis: Long?): String {
        if (epochMillis == null) return "--:--"
        return toIstDateTime(epochMillis).format(DISPLAY_TIME)
    }

    fun formatDateTimeShort(epochMillis: Long?): String {
        if (epochMillis == null) return "--"
        return toIstDateTime(epochMillis).format(DISPLAY_DATE_TIME_SHORT)
    }

    fun formatDateTimeFull(epochMillis: Long?): String {
        if (epochMillis == null) return "--"
        return toIstDateTime(epochMillis).format(DISPLAY_DATE_TIME_FULL)
    }

    fun formatTimeMinutes(minutesOfDay: Int): String {
        val safe = ((minutesOfDay % 1440) + 1440) % 1440
        val lt = LocalTime.of(safe / 60, safe % 60)
        return lt.format(DISPLAY_TIME)
    }

    fun formatMonthYear(year: Int, month: Int): String {
        return LocalDate.of(year, month, 1).format(DISPLAY_MONTH_YEAR)
    }

    fun formatFileTimestamp(epochMillis: Long): String = toIstDateTime(epochMillis).format(FILE_STAMP)

    fun formatDuration(durationMillis: Long): String {
        val safe = maxOf(0L, durationMillis)
        val totalMinutes = safe / 60_000L
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return String.format(Locale.ENGLISH, "%dh %02dm", hours, minutes)
    }

    fun formatDurationDecimalHours(durationMillis: Long): String {
        val safe = maxOf(0L, durationMillis)
        return String.format(Locale.ENGLISH, "%.2f", safe / 3_600_000.0)
    }

    fun computeScheduledDurationMinutes(startMinutes: Int, endMinutes: Int): Int {
        return if (endMinutes <= startMinutes) {
            (1440 - startMinutes) + endMinutes
        } else {
            endMinutes - startMinutes
        }
    }

    fun computeScheduledDurationMillis(startMinutes: Int, endMinutes: Int): Long {
        return computeScheduledDurationMinutes(startMinutes, endMinutes) * 60_000L
    }

    /**
     * Converts a local IST date + hour + minute into epoch millis.
     */
    fun toEpochMillis(date: LocalDate, hour: Int, minute: Int): Long {
        return date.atTime(hour, minute).atZone(IST_ZONE).toInstant().toEpochMilli()
    }

    /**
     * Determines logical shift-start attendance date in Asia/Kolkata.
     * Night shifts (crossesMidnight = true) map early-morning events after midnight
     * (up to scheduledEnd + 4 hours, capped at 14:00 IST) back to the previous calendar day
     * so a single night shift is ALWAYS counted as ONE attendance day.
     */
    fun determineAttendanceDate(eventMillis: Long, shift: ShiftEntity): String {
        val dt = toIstDateTime(eventMillis)
        val minutesOfDay = dt.hour * 60 + dt.minute
        if (shift.crossesMidnight) {
            val cutoffMinutes = minOf(14 * 60, shift.endMinutes + 240)
            if (minutesOfDay < cutoffMinutes) {
                return dt.toLocalDate().minusDays(1).format(ISO_DATE)
            }
        }
        return dt.toLocalDate().format(ISO_DATE)
    }
}
