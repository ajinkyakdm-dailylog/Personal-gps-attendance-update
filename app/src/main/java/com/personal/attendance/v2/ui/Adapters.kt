package com.personal.attendance.v2.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.personal.attendance.v2.R
import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.CalendarDayCell
import com.personal.attendance.v2.data.model.GpsEventEntity
import com.personal.attendance.v2.data.model.SessionState
import com.personal.attendance.v2.data.model.ShiftEntity
import com.personal.attendance.v2.databinding.ItemAttendanceSessionBinding
import com.personal.attendance.v2.databinding.ItemCalendarDayBinding
import com.personal.attendance.v2.databinding.ItemGpsEventBinding
import com.personal.attendance.v2.databinding.ItemShiftBinding
import com.personal.attendance.v2.util.TimeUtils

class GpsEventAdapter : ListAdapter<GpsEventEntity, GpsEventAdapter.VH>(DIFF) {

    class VH(val binding: ItemGpsEventBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        return VH(ItemGpsEventBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val b = holder.binding
        b.tvEventType.text = item.eventType
        b.tvEventTime.text = TimeUtils.formatDateTimeShort(item.timestampMillis)
        b.tvEventOutcome.text = item.processingStatus
        b.tvEventDetail.text = "[${item.source}] ${item.detailMessage}"

        val colorRes = when {
            item.processingStatus == "CHECK_IN" || item.processingStatus == "CONTINUED_SESSION" || item.processingStatus == "REOPENED_SESSION" ->
                R.color.status_checked_in
            item.processingStatus == "PENDING_EXIT" -> R.color.status_pending_exit
            item.processingStatus == "CHECK_OUT" || item.processingStatus == "ERROR" -> R.color.status_checked_out
            else -> R.color.text_secondary
        }
        b.tvEventOutcome.setTextColor(ContextCompat.getColor(b.root.context, colorRes))
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<GpsEventEntity>() {
            override fun areItemsTheSame(oldItem: GpsEventEntity, newItem: GpsEventEntity) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: GpsEventEntity, newItem: GpsEventEntity) = oldItem == newItem
        }
    }
}

class AttendanceSessionAdapter(
    private val onClick: (AttendanceSessionEntity) -> Unit,
    private val onEdit: (AttendanceSessionEntity) -> Unit,
    private val onDelete: (AttendanceSessionEntity) -> Unit
) : ListAdapter<AttendanceSessionEntity, AttendanceSessionAdapter.VH>(DIFF) {

    class VH(val binding: ItemAttendanceSessionBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        return VH(ItemAttendanceSessionBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val s = getItem(position)
        val b = holder.binding
        val ctx = b.root.context
        b.tvSessionDate.text = TimeUtils.formatDisplayDate(s.attendanceDate)
        b.tvSessionShift.text = s.shiftName
        b.tvSessionManualBadge.visibility = if (s.hasManualCorrection || s.isManualEntry) View.VISIBLE else View.GONE
        b.tvSessionIn.text = TimeUtils.formatTime(s.firstCheckInMillis)
        b.tvSessionOut.text = if (s.finalCheckOutMillis != null) TimeUtils.formatTime(s.finalCheckOutMillis) else "Pending"
        b.tvSessionDuration.text = TimeUtils.formatDuration(s.totalDurationMillis)

        val state = SessionState.fromString(s.state)
        val (label, colorRes) = when (state) {
            SessionState.ACTIVE -> "ACTIVE (CHECKED IN)" to R.color.status_checked_in
            SessionState.TEMPORARILY_OUT -> "TEMPORARILY OUT (AWAITING EXIT)" to R.color.status_pending_exit
            SessionState.COMPLETED -> {
                val ot = if (s.overtimeMillis > 0L) " • OT ${TimeUtils.formatDuration(s.overtimeMillis)}" else ""
                "COMPLETED$ot" to R.color.status_checked_out
            }
            SessionState.NOT_STARTED -> "NOT STARTED" to R.color.status_disabled
        }
        b.tvSessionStatus.text = label
        b.tvSessionStatus.setTextColor(ContextCompat.getColor(ctx, colorRes))

        b.root.setOnClickListener { onClick(s) }
        b.btnSessionEdit.setOnClickListener { onEdit(s) }
        b.btnSessionDelete.setOnClickListener { onDelete(s) }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<AttendanceSessionEntity>() {
            override fun areItemsTheSame(oldItem: AttendanceSessionEntity, newItem: AttendanceSessionEntity) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: AttendanceSessionEntity, newItem: AttendanceSessionEntity) = oldItem == newItem
        }
    }
}

class ShiftAdapter(
    private val onSelect: (ShiftEntity) -> Unit,
    private val onEdit: (ShiftEntity) -> Unit
) : ListAdapter<ShiftEntity, ShiftAdapter.VH>(DIFF) {

    class VH(val binding: ItemShiftBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        return VH(ItemShiftBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val sh = getItem(position)
        val b = holder.binding
        b.rbShiftSelect.isChecked = sh.isSelected
        b.tvShiftName.text = sh.name
        val start = TimeUtils.formatTimeMinutes(sh.startMinutes)
        val end = TimeUtils.formatTimeMinutes(sh.endMinutes)
        val dur = TimeUtils.formatDuration(TimeUtils.computeScheduledDurationMillis(sh.startMinutes, sh.endMinutes))
        b.tvShiftTimeRange.text = if (sh.crossesMidnight) {
            "$start – $end next day ($dur)"
        } else {
            "$start – $end ($dur)"
        }
        b.tvShiftCrossover.visibility = if (sh.crossesMidnight) View.VISIBLE else View.GONE

        b.rbShiftSelect.setOnClickListener { onSelect(sh) }
        b.root.setOnClickListener { onSelect(sh) }
        b.btnEditShift.setOnClickListener { onEdit(sh) }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ShiftEntity>() {
            override fun areItemsTheSame(oldItem: ShiftEntity, newItem: ShiftEntity) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: ShiftEntity, newItem: ShiftEntity) = oldItem == newItem
        }
    }
}

class CalendarDayAdapter(
    private val onDayClick: (CalendarDayCell) -> Unit
) : RecyclerView.Adapter<CalendarDayAdapter.VH>() {

    private val items = mutableListOf<CalendarDayCell>()

    class VH(val binding: ItemCalendarDayBinding) : RecyclerView.ViewHolder(binding.root)

    fun submit(cells: List<CalendarDayCell>) {
        items.clear()
        items.addAll(cells)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        return VH(ItemCalendarDayBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val cell = items[position]
        val b = holder.binding
        val ctx = b.root.context

        if (cell.dayOfMonth == null) {
            b.calendarCellRoot.visibility = View.INVISIBLE
            b.calendarCellRoot.isClickable = false
            return
        }
        b.calendarCellRoot.visibility = View.VISIBLE
        b.calendarCellRoot.isClickable = true

        val editedMark = if (cell.session != null && (cell.session.hasManualCorrection || cell.session.isManualEntry)) "*" else ""
        b.tvDayNumber.text = "${cell.dayOfMonth}$editedMark"

        when (cell.statusTag) {
            "COMPLETED" -> {
                b.calendarCellRoot.setBackgroundColor(ContextCompat.getColor(ctx, R.color.status_checked_in_bg))
                b.tvDayNumber.setTextColor(ContextCompat.getColor(ctx, R.color.status_checked_in))
                b.tvDayHours.text = cell.session?.let { "${TimeUtils.formatDurationDecimalHours(it.totalDurationMillis)}h" } ?: ""
                b.tvDayHours.setTextColor(ContextCompat.getColor(ctx, R.color.status_checked_in))
            }
            "ACTIVE" -> {
                b.calendarCellRoot.setBackgroundColor(ContextCompat.getColor(ctx, R.color.status_pending_exit_bg))
                b.tvDayNumber.setTextColor(ContextCompat.getColor(ctx, R.color.status_pending_exit))
                b.tvDayHours.text = "LIVE"
                b.tvDayHours.setTextColor(ContextCompat.getColor(ctx, R.color.status_pending_exit))
            }
            "MISSING" -> {
                b.calendarCellRoot.setBackgroundColor(ContextCompat.getColor(ctx, R.color.status_missing_bg))
                b.tvDayNumber.setTextColor(ContextCompat.getColor(ctx, R.color.status_missing_text))
                b.tvDayHours.text = "MISS"
                b.tvDayHours.setTextColor(ContextCompat.getColor(ctx, R.color.status_missing_text))
            }
            else -> {
                b.calendarCellRoot.setBackgroundColor(ContextCompat.getColor(ctx, R.color.calendar_empty_bg))
                b.tvDayNumber.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                b.tvDayHours.text = ""
            }
        }

        b.calendarCellRoot.setOnClickListener {
            if (cell.session != null) onDayClick(cell) else {
                // Allow tap feedback even for empty day
                b.calendarCellRoot.alpha = 0.85f
                b.calendarCellRoot.postDelayed({ b.calendarCellRoot.alpha = 1f }, 120)
                onDayClick(cell)
            }
        }
    }
}
