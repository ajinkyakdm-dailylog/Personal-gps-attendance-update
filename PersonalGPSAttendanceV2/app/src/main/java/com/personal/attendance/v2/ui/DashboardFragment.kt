package com.personal.attendance.v2.ui

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.personal.attendance.v2.R
import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.GpsEventEntity
import com.personal.attendance.v2.data.model.OfficeLocationEntity
import com.personal.attendance.v2.data.model.SessionState
import com.personal.attendance.v2.data.model.ShiftEntity
import com.personal.attendance.v2.databinding.FragmentDashboardBinding
import com.personal.attendance.v2.util.DistanceUtils
import com.personal.attendance.v2.util.PermissionHelper
import com.personal.attendance.v2.util.PrefsManager
import com.personal.attendance.v2.util.TimeUtils
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.Locale

class DashboardFragment : Fragment() {
    private var _binding: FragmentDashboardBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: AttendanceViewModel
    private lateinit var prefs: PrefsManager
    private val eventAdapter = GpsEventAdapter()

    private var latestSessions: List<AttendanceSessionEntity> = emptyList()
    private var latestEvents: List<GpsEventEntity> = emptyList()
    private var latestShifts: List<ShiftEntity> = emptyList()
    private var latestOffice: OfficeLocationEntity? = null

    private val tickerHandler = Handler(Looper.getMainLooper())
    private val tickerRunnable = object : Runnable {
        override fun run() {
            if (_binding != null) {
                renderAttendanceCard()
                tickerHandler.postDelayed(this, 30_000L)
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentDashboardBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val main = requireActivity() as MainActivity
        viewModel = main.viewModel
        prefs = PrefsManager(requireContext())

        binding.rvRecentEvents.layoutManager = LinearLayoutManager(requireContext())
        binding.rvRecentEvents.adapter = eventAdapter

        binding.swipeRefresh.setOnRefreshListener {
            refreshGpsAndStatus()
        }

        binding.btnFixPermissions.setOnClickListener {
            main.requestAllAttendancePermissions()
        }

        binding.btnEnableAttendance.setOnClickListener {
            lifecycleScope.launch {
                val office = latestOffice ?: viewModel.repository.getOfficeLocation()
                if (office == null || !office.isConfigured) {
                    Toast.makeText(requireContext(), "Configure and save your Office Location first.", Toast.LENGTH_LONG).show()
                    main.navigateTo(R.id.nav_office)
                    return@launch
                }
                val health = PermissionHelper.checkHealth(requireContext())
                if (!health.canTrackInBackground) {
                    main.requestAllAttendancePermissions()
                }
                val res = viewModel.setTrackingEnabled(true)
                Toast.makeText(
                    requireContext(),
                    res.getOrElse { it.message ?: "Could not enable GPS tracking." },
                    Toast.LENGTH_LONG
                ).show()
                refreshUiState()
            }
        }

        binding.btnDisableAttendance.setOnClickListener {
            lifecycleScope.launch {
                val res = viewModel.setTrackingEnabled(false)
                Toast.makeText(requireContext(), res.getOrDefault("GPS attendance disabled."), Toast.LENGTH_SHORT).show()
                refreshUiState()
            }
        }

        binding.btnManualCheckIn.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Manual Check-In")
                .setMessage("Record a manual check-in at ${TimeUtils.formatTime(System.currentTimeMillis())} IST? This will be flagged as a manual entry.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Check In") { _, _ ->
                    lifecycleScope.launch {
                        val msg = viewModel.manualCheckIn("Manual check-in from dashboard")
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                    }
                }
                .show()
        }

        binding.btnManualCheckOut.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Manual Check-Out")
                .setMessage("Close the current attendance session at ${TimeUtils.formatTime(System.currentTimeMillis())} IST? This will be logged in the audit trail.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Check Out") { _, _ ->
                    lifecycleScope.launch {
                        val msg = viewModel.manualCheckOut(System.currentTimeMillis(), "Manual check-out from dashboard")
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                    }
                }
                .show()
        }

        binding.btnRefreshGps.setOnClickListener {
            refreshGpsAndStatus()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.allSessions.collect {
                        latestSessions = it
                        renderAttendanceCard()
                    }
                }
                launch {
                    viewModel.recentEvents.collect {
                        latestEvents = it
                        renderEvents()
                    }
                }
                launch {
                    viewModel.shifts.collect {
                        latestShifts = it
                        renderHeader()
                    }
                }
                launch {
                    viewModel.officeLocation.collect {
                        latestOffice = it
                        renderHeader()
                        renderAttendanceCard()
                        renderOfficeStatus()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshUiState()
        tickerHandler.removeCallbacks(tickerRunnable)
        tickerHandler.postDelayed(tickerRunnable, 30_000L)
    }

    override fun onPause() {
        super.onPause()
        tickerHandler.removeCallbacks(tickerRunnable)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    fun refreshUiState() {
        if (_binding == null) return
        renderHeader()
        renderPermissionsWarning()
        renderAttendanceCard()
        renderOfficeStatus()
        renderEvents()
    }

    private fun renderHeader() {
        if (_binding == null) return
        binding.tvTodayDate.text = TimeUtils.formatHeaderDate(System.currentTimeMillis())
        val selectedShift = latestShifts.firstOrNull { it.isSelected } ?: latestShifts.firstOrNull()
        if (selectedShift != null) {
            val s = TimeUtils.formatTimeMinutes(selectedShift.startMinutes)
            val e = TimeUtils.formatTimeMinutes(selectedShift.endMinutes)
            val tail = if (selectedShift.crossesMidnight) " next day" else ""
            binding.tvSelectedShift.text = "${selectedShift.name} Shift • $s – $e$tail"
        }

        val trackingOn = latestOffice?.trackingEnabled == true
        val health = PermissionHelper.checkHealth(requireContext())
        if (trackingOn && health.canTrackInBackground) {
            binding.tvGpsBadge.text = "GPS ON"
            binding.tvGpsBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_checked_in))
        } else if (trackingOn) {
            binding.tvGpsBadge.text = "CHECK GPS"
            binding.tvGpsBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_pending_exit))
        } else {
            binding.tvGpsBadge.text = "GPS OFF"
            binding.tvGpsBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_disabled))
        }
    }

    private fun renderPermissionsWarning() {
        if (_binding == null) return
        val health = PermissionHelper.checkHealth(requireContext())
        val warning = PermissionHelper.buildWarningSummary(health)
        if (warning != null) {
            binding.cardWarningBanner.visibility = View.VISIBLE
            binding.tvWarningText.text = warning
        } else {
            binding.cardWarningBanner.visibility = View.GONE
        }
    }

    private fun renderAttendanceCard() {
        if (_binding == null) return
        val ctx = requireContext()
        val now = System.currentTimeMillis()
        val todayIso = TimeUtils.toIsoDateString(now)
        val openSession = latestSessions.firstOrNull {
            val st = SessionState.fromString(it.state)
            st == SessionState.ACTIVE || st == SessionState.TEMPORARILY_OUT
        }
        val activeSession = openSession ?: latestSessions.firstOrNull { it.attendanceDate == todayIso }
        val trackingOn = latestOffice?.trackingEnabled == true

        val state = if (activeSession != null) SessionState.fromString(activeSession.state) else SessionState.NOT_STARTED

        val (statusText, subtitle, strokeColor, bgColor, dotColor) = when {
            state == SessionState.ACTIVE -> StatusVisuals(
                getString(R.string.status_checked_in),
                "Shift: ${activeSession!!.shiftName} • Breaks do not close this session.",
                R.color.status_checked_in,
                R.color.status_checked_in_bg,
                R.color.status_checked_in
            )
            state == SessionState.TEMPORARILY_OUT -> {
                val pendTime = TimeUtils.formatTime(activeSession!!.pendingExitMillis)
                val graceEnd = activeSession.pendingExitMillis?.let {
                    TimeUtils.formatTime(it + prefs.exitGraceMinutes * 60_000L)
                } ?: "--:--"
                StatusVisuals(
                    getString(R.string.status_pending_exit),
                    "Left office at $pendTime. Return anytime to continue, or auto-finalizes at $graceEnd using $pendTime.",
                    R.color.status_pending_exit,
                    R.color.status_pending_exit_bg,
                    R.color.status_pending_exit
                )
            }
            state == SessionState.COMPLETED -> StatusVisuals(
                getString(R.string.status_checked_out),
                if (activeSession!!.hasManualCorrection || activeSession.isManualEntry)
                    "Completed (manual entry/correction recorded)."
                else "Completed for ${TimeUtils.formatDisplayDate(activeSession.attendanceDate)}.",
                R.color.status_checked_out,
                R.color.status_checked_out_bg,
                R.color.status_checked_out
            )
            !trackingOn -> StatusVisuals(
                getString(R.string.status_gps_disabled),
                "Enable GPS attendance or use Manual Check-In.",
                R.color.status_disabled,
                R.color.status_disabled_bg,
                R.color.status_disabled
            )
            else -> StatusVisuals(
                getString(R.string.status_not_started),
                "Waiting for first office entry.",
                R.color.status_disabled,
                R.color.status_disabled_bg,
                R.color.status_disabled
            )
        }

        binding.tvStatusLabel.text = statusText
        binding.tvStatusSubtitle.text = subtitle
        binding.cardStatusHero.setCardBackgroundColor(ContextCompat.getColor(ctx, bgColor))
        binding.cardStatusHero.strokeColor = ContextCompat.getColor(ctx, strokeColor)
        binding.viewStatusDot.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, dotColor))

        binding.tvFirstCheckIn.text = TimeUtils.formatTime(activeSession?.firstCheckInMillis)
        binding.tvFinalCheckOut.text = when {
            activeSession?.finalCheckOutMillis != null -> TimeUtils.formatTime(activeSession.finalCheckOutMillis)
            state == SessionState.TEMPORARILY_OUT -> "Pending"
            else -> "--:--"
        }

        val liveDuration = when {
            activeSession == null -> 0L
            state == SessionState.COMPLETED -> activeSession.totalDurationMillis
            state == SessionState.ACTIVE && activeSession.firstCheckInMillis != null ->
                maxOf(0L, now - activeSession.firstCheckInMillis)
            state == SessionState.TEMPORARILY_OUT && activeSession.firstCheckInMillis != null ->
                maxOf(0L, (activeSession.pendingExitMillis ?: now) - activeSession.firstCheckInMillis)
            else -> 0L
        }
        binding.tvTotalDuration.text = TimeUtils.formatDuration(liveDuration)
    }

    private fun renderOfficeStatus() {
        if (_binding == null) return
        val office = latestOffice
        binding.tvGpsTrackingStatus.text = "Tracking: ${prefs.lastGeofenceStatusMessage}"
        if (office != null && office.isConfigured) {
            binding.tvOfficeStatus.text = String.format(
                Locale.ENGLISH,
                "Office: %s (%.5f, %.5f • %dm radius)",
                office.name, office.latitude, office.longitude, office.radiusMeters
            )
        } else {
            binding.tvOfficeStatus.text = "Office: Not configured yet (open Office Location in menu)."
        }
        val last = latestEvents.firstOrNull()
        binding.tvLastGpsEvent.text = if (last != null) {
            "Last Event: ${last.eventType} at ${TimeUtils.formatDateTimeShort(last.timestampMillis)} (${last.processingStatus})"
        } else {
            "Last Event: None yet"
        }
    }

    private fun renderEvents() {
        if (_binding == null) return
        eventAdapter.submitList(latestEvents.take(5))
        binding.tvNoRecentEvents.visibility = if (latestEvents.isEmpty()) View.VISIBLE else View.GONE
        binding.rvRecentEvents.visibility = if (latestEvents.isEmpty()) View.GONE else View.VISIBLE
        renderOfficeStatus()
    }

    @SuppressLint("MissingPermission")
    private fun refreshGpsAndStatus() {
        lifecycleScope.launch {
            try {
                val finalizedCount = viewModel.reconcilePendingExits()
                if (finalizedCount > 0) {
                    Toast.makeText(requireContext(), "Finalized $finalizedCount overdue exit session(s).", Toast.LENGTH_SHORT).show()
                }
                refreshUiState()

                val health = PermissionHelper.checkHealth(requireContext())
                val office = latestOffice ?: viewModel.repository.getOfficeLocation()
                if (!health.hasFineLocation) {
                    binding.tvLiveDistance.text = "Distance from Office: Fine location permission needed."
                    return@launch
                }
                if (!health.isLocationServiceEnabled) {
                    binding.tvLiveDistance.text = "Distance from Office: Turn on device Location/GPS."
                    return@launch
                }

                binding.tvLiveDistance.text = "Distance from Office: Checking GPS fix..."
                val fused = LocationServices.getFusedLocationProviderClient(requireContext())
                val cts = CancellationTokenSource()
                val loc = fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await()
                if (_binding == null) return@launch
                if (loc == null) {
                    binding.tvLiveDistance.text = "Distance from Office: Could not obtain GPS fix (try outdoors)."
                } else if (office != null && office.isConfigured) {
                    val dist = DistanceUtils.distanceMeters(loc.latitude, loc.longitude, office.latitude, office.longitude)
                    val zone = if (dist <= office.radiusMeters) "INSIDE office zone" else "OUTSIDE office zone"
                    binding.tvLiveDistance.text = String.format(
                        Locale.ENGLISH,
                        "Distance from Office: %.0fm (%s • accuracy ±%.0fm)",
                        dist, zone, loc.accuracy
                    )
                } else {
                    binding.tvLiveDistance.text = String.format(
                        Locale.ENGLISH,
                        "Current GPS: %.5f, %.5f (±%.0fm) — save Office Location to calculate distance.",
                        loc.latitude, loc.longitude, loc.accuracy
                    )
                }
            } catch (e: Exception) {
                if (_binding != null) {
                    binding.tvLiveDistance.text = "GPS refresh error: ${e.localizedMessage ?: "unknown"}"
                }
            } finally {
                _binding?.swipeRefresh?.isRefreshing = false
            }
        }
    }

    private data class StatusVisuals(
        val label: String,
        val subtitle: String,
        val strokeColor: Int,
        val bgColor: Int,
        val dotColor: Int
    )
}
