package com.personal.attendance.v2.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.GpsEventEntity
import com.personal.attendance.v2.data.model.ManualCorrectionEntity
import com.personal.attendance.v2.data.model.ShiftEntity
import com.personal.attendance.v2.databinding.DialogEditAttendanceBinding
import com.personal.attendance.v2.databinding.DialogEditShiftBinding
import com.personal.attendance.v2.util.TimeUtils
import java.time.LocalDate

object Dialogs {

    fun showSessionDetails(
        context: Context,
        session: AttendanceSessionEntity,
        events: List<GpsEventEntity>,
        corrections: List<ManualCorrectionEntity>,
        onEdit: () -> Unit,
        onDelete: () -> Unit
    ) {
        val sb = StringBuilder()
        sb.append("Date: ").append(TimeUtils.formatDisplayDate(session.attendanceDate)).append("\n")
        sb.append("Shift: ").append(session.shiftName)
            .append(" (").append(TimeUtils.formatTimeMinutes(session.scheduledStartMinutes))
            .append(" – ").append(TimeUtils.formatTimeMinutes(session.scheduledEndMinutes))
            .append(if (session.crossesMidnight) " next day" else "").append(")\n")
        sb.append("Status: ").append(session.state).append("\n")
        sb.append("First Check-In: ").append(TimeUtils.formatDateTimeFull(session.firstCheckInMillis)).append("\n")
        sb.append("Final Check-Out: ").append(
            session.finalCheckOutMillis?.let { TimeUtils.formatDateTimeFull(it) } ?: "Not recorded yet"
        ).append("\n")
        sb.append("Total Duration: ").append(TimeUtils.formatDuration(session.totalDurationMillis)).append("\n")
        sb.append("Scheduled Duration: ").append(TimeUtils.formatDuration(session.scheduledDurationMillis)).append("\n")
        sb.append("Overtime: ").append(TimeUtils.formatDuration(session.overtimeMillis)).append("\n")
        sb.append("Break Re-entries: ").append(session.breakCount).append("\n")
        sb.append("Manual Entry: ").append(if (session.isManualEntry) "Yes" else "No")
            .append(" | Corrected: ").append(if (session.hasManualCorrection) "Yes" else "No").append("\n")
        if (session.notes.isNotBlank()) {
            sb.append("Notes: ").append(session.notes).append("\n")
        }

        if (events.isNotEmpty()) {
            sb.append("\n--- GPS / Event Log (${events.size}) ---\n")
            events.forEach { e ->
                sb.append("• ").append(TimeUtils.formatDateTimeShort(e.timestampMillis))
                    .append(" [").append(e.eventType).append(" -> ").append(e.processingStatus).append("]\n")
            }
        }

        if (corrections.isNotEmpty()) {
            sb.append("\n--- Manual Correction Audit Trail (${corrections.size}) ---\n")
            corrections.forEach { c ->
                sb.append("• ").append(TimeUtils.formatDateTimeShort(c.correctedAtMillis))
                    .append(" (").append(c.action).append(")\n")
                    .append("  From: ").append(c.oldSummary).append("\n")
                    .append("  To: ").append(c.newSummary).append("\n")
                    .append("  Reason: ").append(c.reason).append("\n")
            }
        }

        MaterialAlertDialogBuilder(context)
            .setTitle("Attendance Details")
            .setMessage(sb.toString().trim())
            .setPositiveButton("Close", null)
            .setNeutralButton("Edit") { _, _ -> onEdit() }
            .setNegativeButton("Delete") { _, _ -> onDelete() }
            .show()
    }

    fun showAddOrEditAttendance(
        context: Context,
        existing: AttendanceSessionEntity?,
        shifts: List<ShiftEntity>,
        onSave: (attendanceDate: String, shift: ShiftEntity, checkInMillis: Long, checkOutMillis: Long?, reason: String) -> Unit
    ) {
        if (shifts.isEmpty()) {
            Toast.makeText(context, "No shifts available.", Toast.LENGTH_SHORT).show()
            return
        }
        val b = DialogEditAttendanceBinding.inflate(LayoutInflater.from(context))

        var selectedDate: LocalDate = if (existing != null) {
            TimeUtils.parseIsoDate(existing.attendanceDate)
        } else {
            LocalDate.now(TimeUtils.IST_ZONE)
        }

        var inHour = existing?.firstCheckInMillis?.let { TimeUtils.toIstDateTime(it).hour } ?: 9
        var inMin = existing?.firstCheckInMillis?.let { TimeUtils.toIstDateTime(it).minute } ?: 0

        var hasOut = existing?.finalCheckOutMillis != null
        var outHour = existing?.finalCheckOutMillis?.let { TimeUtils.toIstDateTime(it).hour } ?: 18
        var outMin = existing?.finalCheckOutMillis?.let { TimeUtils.toIstDateTime(it).minute } ?: 0

        val existingOutDate = existing?.finalCheckOutMillis?.let { TimeUtils.toIstDate(it) }
        var nextDayOut = existingOutDate != null && existingOutDate.isAfter(selectedDate)

        val shiftNames = shifts.map { it.name }
        b.spEditShift.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, shiftNames)
        val initialIdx = if (existing != null) {
            shifts.indexOfFirst { it.id == existing.shiftId || it.code == existing.shiftCode }.coerceAtLeast(0)
        } else {
            shifts.indexOfFirst { it.isSelected }.coerceAtLeast(0)
        }
        b.spEditShift.setSelection(initialIdx)

        fun refreshLabels() {
            b.btnPickDate.text = TimeUtils.toIsoDateString(selectedDate)
            b.btnPickCheckIn.text = TimeUtils.formatTimeMinutes(inHour * 60 + inMin)
            b.btnPickCheckOut.text = if (hasOut) {
                val suffix = if (nextDayOut) " (+1 day)" else ""
                "${TimeUtils.formatTimeMinutes(outHour * 60 + outMin)}$suffix"
            } else {
                "Not set"
            }
            b.cbNextDayCheckout.isChecked = nextDayOut
        }
        refreshLabels()

        b.btnPickDate.setOnClickListener {
            DatePickerDialog(
                context,
                { _, y, m, d ->
                    selectedDate = LocalDate.of(y, m + 1, d)
                    refreshLabels()
                },
                selectedDate.year,
                selectedDate.monthValue - 1,
                selectedDate.dayOfMonth
            ).show()
        }

        b.btnPickCheckIn.setOnClickListener {
            TimePickerDialog(context, { _, h, min ->
                inHour = h
                inMin = min
                refreshLabels()
            }, inHour, inMin, false).show()
        }

        b.btnPickCheckOut.setOnClickListener {
            TimePickerDialog(context, { _, h, min ->
                hasOut = true
                outHour = h
                outMin = min
                if (shifts[b.spEditShift.selectedItemPosition].crossesMidnight && (h * 60 + min) < (inHour * 60 + inMin)) {
                    nextDayOut = true
                }
                refreshLabels()
            }, outHour, outMin, false).show()
        }

        b.btnClearCheckOut.setOnClickListener {
            hasOut = false
            nextDayOut = false
            refreshLabels()
        }

        b.cbNextDayCheckout.setOnCheckedChangeListener { _, isChecked ->
            nextDayOut = isChecked
            refreshLabels()
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(if (existing == null) "Add Attendance Manually" else "Edit Attendance Record")
            .setView(b.root)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val shift = shifts[b.spEditShift.selectedItemPosition]
                val checkInMillis = TimeUtils.toEpochMillis(selectedDate, inHour, inMin)
                val checkOutMillis = if (hasOut) {
                    val outDate = if (nextDayOut) selectedDate.plusDays(1) else selectedDate
                    TimeUtils.toEpochMillis(outDate, outHour, outMin)
                } else null

                if (checkOutMillis != null && checkOutMillis <= checkInMillis) {
                    Toast.makeText(
                        context,
                        "Check-out must be after check-in. Enable 'next calendar day' for night shifts.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setPositiveButton
                }
                val reason = b.etCorrectionReason.text?.toString()?.trim().orEmpty()
                onSave(TimeUtils.toIsoDateString(selectedDate), shift, checkInMillis, checkOutMillis, reason)
            }
            .show()
    }

    fun showEditShiftDialog(
        context: Context,
        shift: ShiftEntity,
        onSave: (ShiftEntity) -> Unit
    ) {
        val b = DialogEditShiftBinding.inflate(LayoutInflater.from(context))
        var startMin = shift.startMinutes
        var endMin = shift.endMinutes

        b.etShiftName.setText(shift.name)

        fun refresh() {
            b.btnShiftStartTime.text = TimeUtils.formatTimeMinutes(startMin)
            b.btnShiftEndTime.text = TimeUtils.formatTimeMinutes(endMin)
            val dur = TimeUtils.formatDuration(TimeUtils.computeScheduledDurationMillis(startMin, endMin))
            val cross = if (endMin <= startMin) " (crosses midnight)" else ""
            b.tvShiftDurationPreview.text = "Scheduled duration: $dur$cross"
        }
        refresh()

        b.btnShiftStartTime.setOnClickListener {
            TimePickerDialog(context, { _, h, m ->
                startMin = h * 60 + m
                refresh()
            }, startMin / 60, startMin % 60, false).show()
        }

        b.btnShiftEndTime.setOnClickListener {
            TimePickerDialog(context, { _, h, m ->
                endMin = h * 60 + m
                refresh()
            }, endMin / 60, endMin % 60, false).show()
        }

        MaterialAlertDialogBuilder(context)
            .setTitle("Edit Shift")
            .setView(b.root)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val name = b.etShiftName.text?.toString()?.trim().orEmpty().ifBlank { shift.name }
                onSave(
                    shift.copy(
                        name = name,
                        startMinutes = startMin,
                        endMinutes = endMin,
                        crossesMidnight = endMin <= startMin
                    )
                )
            }
            .show()
    }

    fun showBatteryOptimizationGuide(context: Context) {
        val message = """
            Android and phone manufacturers often stop background location to save battery. Automatic geofencing works best when you:

            1. Set Location permission to "Allow all the time" + "Use precise location".
            2. Open Battery Settings and set Personal GPS Attendance V2 to "Unrestricted" / "Don't optimize".
            3. On Xiaomi/MIUI/POCO: enable Autostart & set Battery Saver to "No restrictions".
            4. On Samsung One UI: exclude from "Sleeping / Deep sleeping apps".
            5. On OPPO/Realme/OnePlus: enable "Allow background activity" & Auto-launch.
            6. On Vivo/iQOO: allow "High background power consumption".

            Note: No Android app can guarantee GPS delivery when the OS force-stops the app or kills Location services.
        """.trimIndent()

        MaterialAlertDialogBuilder(context)
            .setTitle("Battery & Background Reliability")
            .setMessage(message)
            .setPositiveButton("Battery Settings") { _, _ ->
                try {
                    context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (_: Exception) {
                    openAppDetailsSettings(context)
                }
            }
            .setNeutralButton("App Info") { _, _ ->
                openAppDetailsSettings(context)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "Open Settings -> Apps -> Personal GPS Attendance V2", Toast.LENGTH_LONG).show()
        }
    }
}
