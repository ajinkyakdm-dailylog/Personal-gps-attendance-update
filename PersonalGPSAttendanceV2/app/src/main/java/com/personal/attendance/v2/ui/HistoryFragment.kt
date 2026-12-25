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
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.ShiftEntity
import com.personal.attendance.v2.databinding.FragmentHistoryBinding
import com.personal.attendance.v2.util.TimeUtils
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

class HistoryFragment : Fragment() {
    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: AttendanceViewModel
    private lateinit var adapter: AttendanceSessionAdapter

    private var allSessions: List<AttendanceSessionEntity> = emptyList()
    private var shifts: List<ShiftEntity> = emptyList()
    private var pendingCsvContent: String = ""

    private val months = listOf(
        "All Months", "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December"
    )
    private val years: List<String> by lazy {
        val current = LocalDate.now(TimeUtils.IST_ZONE).year
        listOf("All Years") + ((current + 1) downTo (current - 4)).map { it.toString() }
    }

    private val saveCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            requireContext().contentResolver.openOutputStream(uri)?.use { out ->
                out.write(pendingCsvContent.toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(requireContext(), "CSV exported successfully.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Export failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentHistoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel = (requireActivity() as MainActivity).viewModel

        adapter = AttendanceSessionAdapter(
            onClick = { showDetails(it) },
            onEdit = { openEditDialog(it) },
            onDelete = { confirmDelete(it) }
        )

        binding.rvHistory.layoutManager = LinearLayoutManager(requireContext())
        binding.rvHistory.adapter = adapter

        binding.spHistoryMonth.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, months)
        binding.spHistoryYear.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, years)

        val listener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) = applyFilters()
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        binding.spHistoryMonth.onItemSelectedListener = listener
        binding.spHistoryYear.onItemSelectedListener = listener

        binding.fabAddAttendance.setOnClickListener { openEditDialog(null) }

        binding.btnHistoryExportCsv.setOnClickListener {
            lifecycleScope.launch {
                val filtered = getFilteredSessions()
                pendingCsvContent = com.personal.attendance.v2.domain.CsvExporter.toCsv(filtered)
                val stamp = TimeUtils.formatFileTimestamp(System.currentTimeMillis())
                saveCsvLauncher.launch("attendance_history_$stamp.csv")
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.allSessions.collect {
                        allSessions = it
                        applyFilters()
                    }
                }
                launch {
                    viewModel.shifts.collect {
                        shifts = it
                    }
                }
            }
        }
    }

    private fun getFilteredSessions(): List<AttendanceSessionEntity> {
        val mPos = binding.spHistoryMonth.selectedItemPosition
        val yPos = binding.spHistoryYear.selectedItemPosition
        val yStr = if (yPos > 0) years[yPos] else null
        return allSessions.filter { s ->
            val matchMonth = mPos == 0 || s.attendanceDate.substring(5, 7) == String.format(Locale.ENGLISH, "%02d", mPos)
            val matchYear = yStr == null || s.attendanceDate.startsWith(yStr)
            matchMonth && matchYear
        }
    }

    private fun applyFilters() {
        if (_binding == null) return
        val filtered = getFilteredSessions()
        adapter.submitList(filtered)
        binding.tvHistoryCount.text = "${filtered.size} record(s)"
        binding.tvHistoryEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        binding.rvHistory.visibility = if (filtered.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun showDetails(session: AttendanceSessionEntity) {
        lifecycleScope.launch {
            val events = viewModel.getSessionEvents(session.id)
            val corrections = viewModel.getSessionCorrections(session.id)
            Dialogs.showSessionDetails(
                context = requireContext(),
                session = session,
                events = events,
                corrections = corrections,
                onEdit = { openEditDialog(session) },
                onDelete = { confirmDelete(session) }
            )
        }
    }

    private fun openEditDialog(existing: AttendanceSessionEntity?) {
        lifecycleScope.launch {
            val shiftList = shifts.ifEmpty { viewModel.repository.getAllShifts() }
            Dialogs.showAddOrEditAttendance(requireContext(), existing, shiftList) { date, shift, inMs, outMs, reason ->
                lifecycleScope.launch {
                    viewModel.saveManualSession(existing?.id, date, shift, inMs, outMs, reason)
                    Toast.makeText(
                        requireContext(),
                        if (existing == null) "Attendance added (audit logged)." else "Attendance updated (audit logged).",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun confirmDelete(session: AttendanceSessionEntity) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete Attendance Record?")
            .setMessage("Delete ${TimeUtils.formatDisplayDate(session.attendanceDate)} (${session.shiftName})? This removal will be recorded in the audit trail.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch {
                    viewModel.deleteSession(session, "Deleted from Attendance History")
                    Toast.makeText(requireContext(), "Record deleted.", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
