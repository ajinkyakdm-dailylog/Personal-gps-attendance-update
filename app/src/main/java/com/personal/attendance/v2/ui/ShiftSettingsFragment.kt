package com.personal.attendance.v2.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.personal.attendance.v2.databinding.FragmentShiftSettingsBinding
import kotlinx.coroutines.launch

class ShiftSettingsFragment : Fragment() {
    private var _binding: FragmentShiftSettingsBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: AttendanceViewModel
    private lateinit var adapter: ShiftAdapter

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentShiftSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel = (requireActivity() as MainActivity).viewModel

        adapter = ShiftAdapter(
            onSelect = { shift ->
                lifecycleScope.launch {
                    viewModel.selectShift(shift.id)
                    Toast.makeText(requireContext(), "${shift.name} shift selected.", Toast.LENGTH_SHORT).show()
                }
            },
            onEdit = { shift ->
                Dialogs.showEditShiftDialog(requireContext(), shift) { updated ->
                    lifecycleScope.launch {
                        viewModel.updateShift(updated)
                        Toast.makeText(requireContext(), "${updated.name} shift updated.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )

        binding.rvShifts.layoutManager = LinearLayoutManager(requireContext())
        binding.rvShifts.adapter = adapter

        binding.btnResetDefaultShifts.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Restore Default Shifts?")
                .setMessage("Reset Morning (08:00–17:00), General (10:00–19:00), Second (13:30–21:30), and Night (21:30–08:00 next day)? Past attendance records are unaffected.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Restore") { _, _ ->
                    lifecycleScope.launch {
                        viewModel.resetDefaultShifts()
                        Toast.makeText(requireContext(), "Default shifts restored.", Toast.LENGTH_SHORT).show()
                    }
                }
                .show()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.shifts.collect { list ->
                    adapter.submitList(list)
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
