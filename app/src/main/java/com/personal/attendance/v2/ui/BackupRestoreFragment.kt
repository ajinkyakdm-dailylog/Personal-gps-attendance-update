package com.personal.attendance.v2.ui

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.personal.attendance.v2.data.model.BackupPayload
import com.personal.attendance.v2.databinding.FragmentBackupRestoreBinding
import com.personal.attendance.v2.domain.BackupSerializer
import com.personal.attendance.v2.util.TimeUtils
import kotlinx.coroutines.launch

class BackupRestoreFragment : Fragment() {
    private var _binding: FragmentBackupRestoreBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: AttendanceViewModel
    private var lastExportFileName: String = "attendance_v2_backup.json"

    private val createBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            try {
                val fname = resolveDisplayName(uri) ?: lastExportFileName
                val json = viewModel.buildBackupJson(fname)
                requireContext().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(requireContext(), "Backup saved locally: $fname", Toast.LENGTH_LONG).show()
                refreshCounts()
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "Backup failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val openBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        handleSelectedRestoreUri(uri)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentBackupRestoreBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel = (requireActivity() as MainActivity).viewModel

        binding.btnExportJsonBackup.setOnClickListener {
            val stamp = TimeUtils.formatFileTimestamp(System.currentTimeMillis())
            lastExportFileName = "personal_gps_attendance_v2_backup_$stamp.json"
            createBackupLauncher.launch(lastExportFileName)
        }

        binding.btnRestoreJsonBackup.setOnClickListener {
            openBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.backupHistory.collect { list ->
                    if (_binding == null) return@collect
                    if (list.isEmpty()) {
                        binding.tvBackupHistory.text = "No backup or restore operations recorded yet."
                    } else {
                        binding.tvBackupHistory.text = list.joinToString("\n") { m ->
                            "• ${TimeUtils.formatDateTimeShort(m.timestampMillis)} — ${m.action} (${m.recordCount} sessions, v${m.appVersion}, schema ${m.schemaVersion})"
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshCounts()
    }

    private fun refreshCounts() {
        lifecycleScope.launch {
            val counts = viewModel.getLocalCounts()
            if (_binding == null) return@launch
            binding.tvBackupSummary.text =
                "• Attendance Sessions: ${counts["sessions"] ?: 0}\n" +
                "• GPS Events Logged: ${counts["events"] ?: 0}\n" +
                "• Manual Correction Audits: ${counts["corrections"] ?: 0}\n" +
                "• Shift Definitions: ${counts["shifts"] ?: 0}\n" +
                "• Storage: Local SQLite (no cloud dependency)"
        }
    }

    private fun handleSelectedRestoreUri(uri: Uri) {
        val fname = resolveDisplayName(uri) ?: "selected_backup.json"
        val raw = try {
            requireContext().contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IllegalStateException("Could not open selected file.")
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Read failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            return
        }

        val payload: BackupPayload = try {
            BackupSerializer.decodeAndValidate(raw)
        } catch (e: Exception) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Invalid Backup File")
                .setMessage(e.message ?: "Backup validation failed.")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val summary = """
            File: $fname
            Created: ${payload.createdAtIst}
            App Version: ${payload.appVersion} (Schema v${payload.schemaVersion})
            Attendance Sessions: ${payload.attendanceSessions.size}
            GPS Events: ${payload.gpsEvents.size}
            Manual Corrections: ${payload.manualCorrections.size}
            Shifts: ${payload.shifts.size}
            Office Config: ${payload.officeLocation?.name ?: "None"}

            Choose how to restore:
            • Merge (Recommended): Keeps existing records and adds missing ones from backup.
            • Replace All: Overwrites existing local database with this backup.
        """.trimIndent()

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Confirm Backup Restore")
            .setMessage(summary)
            .setPositiveButton("Merge (Keep Existing)") { _, _ ->
                executeRestore(payload, replaceExisting = false, fname = fname)
            }
            .setNeutralButton("Replace All") { _, _ ->
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Overwrite All Local Data?")
                    .setMessage("This will replace all current attendance history, events, and settings with the backup file. Continue?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Yes, Replace") { _, _ ->
                        executeRestore(payload, replaceExisting = true, fname = fname)
                    }
                    .show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun executeRestore(payload: BackupPayload, replaceExisting: Boolean, fname: String) {
        lifecycleScope.launch {
            try {
                val res = viewModel.restoreBackup(payload, replaceExisting, fname)
                Toast.makeText(
                    requireContext(),
                    "Restored ${res.sessionsRestored} sessions, ${res.eventsRestored} events, ${res.correctionsRestored} audits.",
                    Toast.LENGTH_LONG
                ).show()
                refreshCounts()
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "Restore failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            requireContext().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
