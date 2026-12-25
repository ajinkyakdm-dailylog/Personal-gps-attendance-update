package com.personal.attendance.v2.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.CalendarDayCell
import com.personal.attendance.v2.data.model.ShiftEntity
import com.personal.attendance.v2.databinding.FragmentMonthlyReportBinding
import com.personal.attendance.v2.util.TimeUtils
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

class MonthlyReportFragment : Fragment() {
    private var _binding: FragmentMonthlyReportBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: AttendanceViewModel
    private lateinit var calendarAdapter: CalendarDayAdapter
    private lateinit var entryAdapter: AttendanceSessionAdapter

    private val monthNames = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December"
    )
    private val yearValues: List<Int> by lazy {
        val cur = LocalDate.now(TimeUtils.IST_ZONE).year
        ((cur + 1) downTo (cur - 4)).toList()
    }
    private var shiftFilterOptions: MutableList<String> = mutableListOf("All Shifts")
    private var shifts: List<ShiftEntity> = emptyList()
    private var pendingCsvContent = ""

    private val saveCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            requireContext().contentResolver.openOutputStream(uri)?.use { out ->
                out.write(pendingCsvContent.toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(requireContext(), "Monthly CSV exported.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Export failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentMonthlyReportBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel = (requireActivity() as MainActivity).viewModel

        calendarAdapter = CalendarDayAdapter { onCalendarDayTapped(it) }
        binding.rvCalendarGrid.layoutManager = GridLayoutManager(requireContext(), 7)
        binding.rvCalendarGrid.adapter = calendarAdapter

        entryAdapter = AttendanceSessionAdapter(
            onClick = { showDetails(it) },
            onEdit = { openEdit(it) },
            onDelete = { confirmDelete(it) }
        )
        binding.rvReportEntries.layoutManager = LinearLayoutManager(requireContext())
        binding.rvReportEntries.adapter = entryAdapter

        val nowIst = LocalDate.now(TimeUtils.IST_ZONE)
        binding.spReportMonth.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, monthNames)
        binding.spReportMonth.setSelection(nowIst.monthValue - 1)

        binding.spReportYear.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, yearValues.map { it.toString() })
        binding.spReportYear.setSelection(yearValues.indexOf(nowIst.year).coerceAtLeast(0))

        binding.spReportShift.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, shiftFilterOptions)

        val listener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) = loadReport()
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        binding.spReportMonth.onItemSelectedListener = listener
        binding.spReportYear.onItemSelectedListener = listener
        binding.spReportShift.onItemSelectedListener = listener

        binding.btnPrevMonth.setOnClickListener { stepMonth(-1) }
        binding.btnNextMonth.setOnClickListener { stepMonth(1) }

        binding.btnExportMonthCsv.setOnClickListener {
            val year = selectedYear()
            val month = selectedMonth()
            val shiftFilter = selectedShiftFilter()
            lifecycleScope.launch {
                pendingCsvContent = viewModel.buildMonthlyCsv(year, month, shiftFilter)
                val fname = String.format(Locale.ENGLISH, "attendance_%04d_%02d.csv", year, month)
                saveCsvLauncher.launch(fname)
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.shifts.collect { list ->
                        shifts = list
                        val prevSelected = selectedShiftFilter()
                        shiftFilterOptions.clear()
                        shiftFilterOptions.add("All Shifts")
                        shiftFilterOptions.addAll(list.map { it.name })
                        binding.spReportShift.adapter = ArrayAdapter(
                            requireContext(),
                            android.R.layout.simple_spinner_dropdown_item,
                            shiftFilterOptions
                        )
                        val idx = shiftFilterOptions.indexOf(prevSelected).coerceAtLeast(0)
                        binding.spReportShift.setSelection(idx)
                        loadReport()
                    }
                }
                launch {
                    viewModel.allSessions.collect {
                        loadReport()
                    }
                }
            }
        }
    }

    private fun selectedYear(): Int = yearValues.getOrElse(binding.spReportYear.selectedItemPosition) {
        LocalDate.now(TimeUtils.IST_ZONE).year
    }

    private fun selectedMonth(): Int = (binding.spReportMonth.selectedItemPosition + 1).coerceIn(1, 12)

    private fun selectedShiftFilter(): String =
        shiftFilterOptions.getOrElse(binding.spReportShift.selectedItemPosition) { "All Shifts" }

    private fun stepMonth(delta: Int) {
        val current = LocalDate.of(selectedYear(), selectedMonth(), 1).plusMonths(delta.toLong())
        val yIdx = yearValues.indexOf(current.year)
        if (yIdx >= 0) {
            binding.spReportYear.setSelection(yIdx)
            binding.spReportMonth.setSelection(current.monthValue - 1)
            loadReport()
        }
    }

    private fun loadReport() {
        if (_binding == null) return
        val year = selectedYear()
        val month = selectedMonth()
        val shiftFilter = selectedShiftFilter()

        lifecycleScope.launch {
            val summary = viewModel.getMonthlyReport(year, month, shiftFilter)
            if (_binding == null) return@launch
            binding.tvCalendarTitle.text = "${TimeUtils.formatMonthYear(year, month)} ($shiftFilter)"
            binding.tvReportDays.text = summary.totalAttendanceDays.toString()
            binding.tvReportTotalHours.text = TimeUtils.formatDuration(summary.totalRecordedMillis)
            binding.tvReportAvgHours.text = TimeUtils.formatDuration(summary.averageDailyMillis)
            binding.tvReportOvertime.text = TimeUtils.formatDuration(summary.totalOvertimeMillis)
            binding.tvReportMissing.text = summary.missingCheckOutCount.toString()
            binding.tvReportManual.text = summary.manualCorrectionCount.toString()

            calendarAdapter.submit(summary.calendarCells)
            entryAdapter.submitList(summary.sessions)
            binding.tvReportEmptyRows.visibility = if (summary.sessions.isEmpty()) View.VISIBLE else View.GONE
            binding.rvReportEntries.visibility = if (summary.sessions.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun onCalendarDayTapped(cell: CalendarDayCell) {
        val s = cell.session
        if (s == null) {
            val dateLabel = cell.isoDate?.let { TimeUtils.formatDisplayDate(it) } ?: "Date"
            Toast.makeText(requireContext(), "No attendance recorded on $dateLabel.", Toast.LENGTH_SHORT).show()
            return
        }
        showDetails(s)
    }

    private fun showDetails(session: AttendanceSessionEntity) {
        lifecycleScope.launch {
            val events = viewModel.getSessionEvents(session.id)
            val corrections = viewModel.getSessionCorrections(session.id)
            Dialogs.showSessionDetails(
                requireContext(),
                session,
                events,
                corrections,
                onEdit = { openEdit(session) },
                onDelete = { confirmDelete(session) }
            )
        }
    }

    private fun openEdit(session: AttendanceSessionEntity) {
        lifecycleScope.launch {
            val shiftList = shifts.ifEmpty { viewModel.repository.getAllShifts() }
            Dialogs.showAddOrEditAttendance(requireContext(), session, shiftList) { date, shift, inMs, outMs, reason ->
                lifecycleScope.launch {
                    viewModel.saveManualSession(session.id, date, shift, inMs, outMs, reason)
                    loadReport()
                }
            }
        }
    }

    private fun confirmDelete(session: AttendanceSessionEntity) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete Attendance Record?")
            .setMessage("Delete ${TimeUtils.formatDisplayDate(session.attendanceDate)}?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch {
                    viewModel.deleteSession(session, "Deleted from Monthly Reports")
                    loadReport()
                }
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
