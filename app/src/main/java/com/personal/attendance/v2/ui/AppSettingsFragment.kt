package com.personal.attendance.v2.ui

import android.app.DatePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.personal.attendance.v2.BuildConfig
import com.personal.attendance.v2.databinding.FragmentAppSettingsBinding
import com.personal.attendance.v2.util.PrefsManager
import com.personal.attendance.v2.util.TimeUtils
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

class AppSettingsFragment : Fragment() {
    private var _binding: FragmentAppSettingsBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: AttendanceViewModel
    private lateinit var prefs: PrefsManager
    private var pendingCsv = ""

    private val graceOptions = listOf(15, 30, 45, 60, 90, 120, 180, 240, 360)
    private val debounceOptions = listOf(30, 60, 90, 120, 180, 300)
    private val themeLabels = listOf("System Default", "Light Mode", "Dark Mode")

    private val createCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            requireContext().contentResolver.openOutputStream(uri)?.use { out ->
                out.write(pendingCsv.toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(requireContext(), "CSV saved successfully.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "CSV export failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentAppSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel = (requireActivity() as MainActivity).viewModel
        prefs = PrefsManager(requireContext())

        // Grace minutes spinner
        binding.spGraceMinutes.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            graceOptions.map { "$it minutes" }
        )
        binding.spGraceMinutes.setSelection(graceOptions.indexOf(prefs.exitGraceMinutes).coerceAtLeast(3))
        binding.spGraceMinutes.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                prefs.exitGraceMinutes = graceOptions[pos]
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // Debounce seconds spinner
        binding.spDebounceSeconds.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            debounceOptions.map { "$it seconds" }
        )
        binding.spDebounceSeconds.setSelection(debounceOptions.indexOf(prefs.debounceSeconds).coerceAtLeast(1))
        binding.spDebounceSeconds.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                prefs.debounceSeconds = debounceOptions[pos]
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        binding.switchAutoFinalize.isChecked = prefs.autoFinalizeOnGraceExpiry
        binding.switchAutoFinalize.setOnCheckedChangeListener { _, checked ->
            prefs.autoFinalizeOnGraceExpiry = checked
        }

        binding.switchReopenAutoClosed.isChecked = prefs.reopenAutoClosedSameShift
        binding.switchReopenAutoClosed.setOnCheckedChangeListener { _, checked ->
            prefs.reopenAutoClosedSameShift = checked
        }

        binding.switchNotifyCheckIn.isChecked = prefs.notifyCheckIn
        binding.switchNotifyCheckIn.setOnCheckedChangeListener { _, checked ->
            prefs.notifyCheckIn = checked
        }

        binding.switchNotifyCheckOut.isChecked = prefs.notifyCheckOut
        binding.switchNotifyCheckOut.setOnCheckedChangeListener { _, checked ->
            prefs.notifyCheckOut = checked
        }

        binding.switchNotifyPendingExit.isChecked = prefs.notifyPendingExit
        binding.switchNotifyPendingExit.setOnCheckedChangeListener { _, checked ->
            prefs.notifyPendingExit = checked
        }

        // Theme spinner
        binding.spThemeMode.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            themeLabels
        )
        binding.spThemeMode.setSelection(prefs.themeMode.coerceIn(0, 2))
        var themeInit = true
        binding.spThemeMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (themeInit) {
                    themeInit = false
                    return
                }
                if (prefs.themeMode != pos) {
                    prefs.themeMode = pos
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // CSV Export actions
        binding.btnCsvDaily.setOnClickListener {
            val today = LocalDate.now(TimeUtils.IST_ZONE)
            DatePickerDialog(requireContext(), { _, y, m, d ->
                val date = LocalDate.of(y, m + 1, d)
                val iso = TimeUtils.toIsoDateString(date)
                lifecycleScope.launch {
                    pendingCsv = viewModel.buildDailyCsv(iso)
                    createCsvLauncher.launch("attendance_daily_$iso.csv")
                }
            }, today.year, today.monthValue - 1, today.dayOfMonth).show()
        }

        binding.btnCsvMonthly.setOnClickListener {
            val today = LocalDate.now(TimeUtils.IST_ZONE)
            lifecycleScope.launch {
                pendingCsv = viewModel.buildMonthlyCsv(today.year, today.monthValue)
                val name = String.format(Locale.ENGLISH, "attendance_monthly_%04d_%02d.csv", today.year, today.monthValue)
                createCsvLauncher.launch(name)
            }
        }

        binding.btnCsvAll.setOnClickListener {
            lifecycleScope.launch {
                pendingCsv = viewModel.buildAllCsv()
                val stamp = TimeUtils.formatFileTimestamp(System.currentTimeMillis())
                createCsvLauncher.launch("attendance_complete_history_$stamp.csv")
            }
        }

        binding.btnSettingsBatteryGuide.setOnClickListener {
            Dialogs.showBatteryOptimizationGuide(requireContext())
        }

        binding.btnClearGpsEvents.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Clear GPS Diagnostic Log?")
                .setMessage("This clears only the raw GPS event preview log. Your attendance history, monthly reports, and manual audit trail remain completely safe.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear Log") { _, _ ->
                    lifecycleScope.launch {
                        viewModel.clearGpsEvents()
                        Toast.makeText(requireContext(), "Raw GPS log cleared.", Toast.LENGTH_SHORT).show()
                    }
                }
                .show()
        }

        binding.tvAboutInfo.text =
            "Personal GPS Attendance V2\n" +
            "Package: ${BuildConfig.APPLICATION_ID}\n" +
            "Version: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})\n" +
            "Timezone: Asia/Kolkata (IST)\n" +
            "Storage: Local SQLite Room DB (Offline, No Cloud)\n" +
            "V1 Status: Completely separate & untouched."
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
