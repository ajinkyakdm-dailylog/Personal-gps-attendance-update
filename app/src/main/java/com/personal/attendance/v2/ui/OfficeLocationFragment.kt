package com.personal.attendance.v2.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.personal.attendance.v2.databinding.FragmentOfficeLocationBinding
import com.personal.attendance.v2.util.DistanceUtils
import com.personal.attendance.v2.util.PermissionHelper
import com.personal.attendance.v2.util.PrefsManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.Locale

class OfficeLocationFragment : Fragment() {
    private var _binding: FragmentOfficeLocationBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: AttendanceViewModel
    private lateinit var prefs: PrefsManager
    private var updatingRadius = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentOfficeLocationBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val main = requireActivity() as MainActivity
        viewModel = main.viewModel
        prefs = PrefsManager(requireContext())

        lifecycleScope.launch {
            val office = viewModel.repository.getOfficeLocation()
            if (_binding == null || office == null) return@launch
            binding.etOfficeName.setText(office.name)
            if (office.isConfigured) {
                binding.etLatitude.setText(String.format(Locale.ENGLISH, "%.6f", office.latitude))
                binding.etLongitude.setText(String.format(Locale.ENGLISH, "%.6f", office.longitude))
            }
            val r = office.radiusMeters.coerceIn(50, 1000)
            updatingRadius = true
            binding.sliderRadius.value = (r / 10 * 10).coerceIn(50, 1000).toFloat()
            binding.etRadius.setText(r.toString())
            binding.tvRadiusLabel.text = "GPS Radius: $r metres"
            updatingRadius = false
            binding.switchTrackingEnabled.isChecked = office.trackingEnabled
            refreshPermissionSummary()
        }

        binding.sliderRadius.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || updatingRadius) return@addOnChangeListener
            val r = value.toInt()
            updatingRadius = true
            binding.etRadius.setText(r.toString())
            binding.tvRadiusLabel.text = "GPS Radius: $r metres"
            updatingRadius = false
        }

        binding.etRadius.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (updatingRadius) return
                val parsed = s?.toString()?.toIntOrNull() ?: return
                if (parsed in 50..1000) {
                    updatingRadius = true
                    val snapped = ((parsed + 5) / 10 * 10).coerceIn(50, 1000)
                    binding.sliderRadius.value = snapped.toFloat()
                    binding.tvRadiusLabel.text = "GPS Radius: $parsed metres"
                    updatingRadius = false
                }
            }
        })

        binding.btnUseCurrentLocation.setOnClickListener { fetchCurrentLocation(fillFields = true) }
        binding.btnTestLocation.setOnClickListener { fetchCurrentLocation(fillFields = false) }
        binding.btnSaveOffice.setOnClickListener { saveOffice() }
        binding.btnRequestPermissions.setOnClickListener { main.requestAllAttendancePermissions() }
        binding.btnBatteryGuidance.setOnClickListener { Dialogs.showBatteryOptimizationGuide(requireContext()) }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionSummary()
    }

    fun refreshPermissionSummary() {
        if (_binding == null) return
        val h = PermissionHelper.checkHealth(requireContext())
        fun mark(ok: Boolean) = if (ok) "GRANTED / ON" else "DISABLED"
        val sb = StringBuilder()
        sb.append("• Fine (Precise) Location: ").append(mark(h.hasFineLocation)).append("\n")
        sb.append("• Coarse Location: ").append(mark(h.hasCoarseLocation)).append("\n")
        sb.append("• Background Location: ").append(mark(h.hasBackgroundLocation)).append("\n")
        sb.append("• Notifications: ").append(mark(h.hasNotificationPermission)).append("\n")
        sb.append("• Device GPS / Location: ").append(mark(h.isLocationServiceEnabled)).append("\n")
        sb.append("• Battery Optimization Exempt: ").append(if (h.isBatteryOptimizationIgnored) "YES" else "NO (Recommended)").append("\n")
        sb.append("• Geofence Status: ").append(prefs.lastGeofenceStatusMessage)
        binding.tvPermissionStatusList.text = sb.toString()
    }

    private fun saveOffice() {
        val name = binding.etOfficeName.text?.toString()?.trim().orEmpty()
        val lat = binding.etLatitude.text?.toString()?.trim()?.toDoubleOrNull()
        val lon = binding.etLongitude.text?.toString()?.trim()?.toDoubleOrNull()
        val radius = binding.etRadius.text?.toString()?.trim()?.toIntOrNull()
        val enabled = binding.switchTrackingEnabled.isChecked

        if (lat == null || !DistanceUtils.isValidLatitude(lat)) {
            Toast.makeText(requireContext(), "Enter a valid latitude between -90 and 90.", Toast.LENGTH_LONG).show()
            return
        }
        if (lon == null || !DistanceUtils.isValidLongitude(lon)) {
            Toast.makeText(requireContext(), "Enter a valid longitude between -180 and 180.", Toast.LENGTH_LONG).show()
            return
        }
        if (radius == null || !DistanceUtils.isValidRadius(radius)) {
            Toast.makeText(requireContext(), "Radius must be between 50 and 1000 metres.", Toast.LENGTH_LONG).show()
            return
        }

        lifecycleScope.launch {
            val res = viewModel.saveOfficeLocation(name, lat, lon, radius, enabled)
            val msg = res.getOrElse {
                "Office saved, but geofence activation needs attention: ${it.message}"
            }
            Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
            refreshPermissionSummary()
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchCurrentLocation(fillFields: Boolean) {
        val main = requireActivity() as MainActivity
        val health = PermissionHelper.checkHealth(requireContext())
        if (!health.hasFineLocation) {
            main.requestAllAttendancePermissions()
            return
        }
        if (!health.isLocationServiceEnabled) {
            Toast.makeText(requireContext(), "Turn on device Location/GPS first.", Toast.LENGTH_LONG).show()
            return
        }

        binding.tvTestResult.text = "Fetching high-accuracy GPS location..."
        lifecycleScope.launch {
            try {
                val client = LocationServices.getFusedLocationProviderClient(requireContext())
                val cts = CancellationTokenSource()
                val loc = client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await()
                if (_binding == null) return@launch
                if (loc == null) {
                    binding.tvTestResult.text = "Could not obtain GPS fix. Move near a window or outdoors and retry."
                    return@launch
                }

                if (fillFields) {
                    binding.etLatitude.setText(String.format(Locale.ENGLISH, "%.6f", loc.latitude))
                    binding.etLongitude.setText(String.format(Locale.ENGLISH, "%.6f", loc.longitude))
                    binding.tvTestResult.text = String.format(
                        Locale.ENGLISH,
                        "Coordinates filled: %.6f, %.6f (accuracy ±%.0fm). Tap 'Save Office' to apply.",
                        loc.latitude, loc.longitude, loc.accuracy
                    )
                } else {
                    val savedLat = binding.etLatitude.text?.toString()?.toDoubleOrNull()
                    val savedLon = binding.etLongitude.text?.toString()?.toDoubleOrNull()
                    val rad = binding.etRadius.text?.toString()?.toIntOrNull() ?: 150
                    if (savedLat != null && savedLon != null &&
                        DistanceUtils.isValidLatitude(savedLat) && DistanceUtils.isValidLongitude(savedLon)
                    ) {
                        val dist = DistanceUtils.distanceMeters(loc.latitude, loc.longitude, savedLat, savedLon)
                        val zone = if (dist <= rad) "INSIDE geofence" else "OUTSIDE geofence"
                        binding.tvTestResult.text = String.format(
                            Locale.ENGLISH,
                            "Current: %.6f, %.6f (±%.0fm)\nDistance from office: %.1f metres\nRadius: %dm → %s",
                            loc.latitude, loc.longitude, loc.accuracy, dist, rad, zone
                        )
                    } else {
                        binding.tvTestResult.text = String.format(
                            Locale.ENGLISH,
                            "Current: %.6f, %.6f (±%.0fm). Enter valid office coordinates to check distance.",
                            loc.latitude, loc.longitude, loc.accuracy
                        )
                    }
                }
            } catch (e: Exception) {
                if (_binding != null) {
                    binding.tvTestResult.text = "GPS test failed: ${e.localizedMessage ?: "unknown error"}"
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
