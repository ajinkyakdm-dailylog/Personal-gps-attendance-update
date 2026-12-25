package com.personal.attendance.v2.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.GravityCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.personal.attendance.v2.R
import com.personal.attendance.v2.databinding.ActivityMainBinding
import com.personal.attendance.v2.geofence.GeofenceHelper
import com.personal.attendance.v2.util.PermissionHelper
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    lateinit var binding: ActivityMainBinding
        private set
    lateinit var viewModel: AttendanceViewModel
        private set

    private var currentNavId: Int = R.id.nav_dashboard

    private val foregroundPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val fineGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true
        if (fineGranted) {
            checkAndPromptBackgroundLocation()
        } else {
            Toast.makeText(
                this,
                "Precise (Fine) location is required for office geofence attendance.",
                Toast.LENGTH_LONG
            ).show()
        }
        refreshCurrentFragmentHealth()
    }

    private val backgroundPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            Toast.makeText(this, "Background location granted.", Toast.LENGTH_SHORT).show()
            reregisterGeofenceIfEnabled()
        } else {
            Toast.makeText(
                this,
                "Select 'Allow all the time' in App Info -> Permissions -> Location for background tracking.",
                Toast.LENGTH_LONG
            ).show()
        }
        refreshCurrentFragmentHealth()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        viewModel = ViewModelProvider(this)[AttendanceViewModel::class.java]

        setSupportActionBar(binding.toolbar)
        val toggle = ActionBarDrawerToggle(
            this,
            binding.drawerLayout,
            binding.toolbar,
            R.string.nav_open,
            R.string.nav_close
        )
        binding.drawerLayout.addDrawerListener(toggle)
        toggle.syncState()

        binding.navigationView.setNavigationItemSelectedListener { item ->
            navigateTo(item.itemId)
            binding.drawerLayout.closeDrawer(GravityCompat.START)
            true
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    binding.drawerLayout.closeDrawer(GravityCompat.START)
                } else if (currentNavId != R.id.nav_dashboard) {
                    navigateTo(R.id.nav_dashboard)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        if (savedInstanceState == null) {
            navigateTo(R.id.nav_dashboard)
        } else {
            currentNavId = savedInstanceState.getInt("nav_id", R.id.nav_dashboard)
            binding.navigationView.setCheckedItem(currentNavId)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("nav_id", currentNavId)
    }

    fun navigateTo(itemId: Int) {
        currentNavId = itemId
        val (fragment, title): Pair<Fragment, String> = when (itemId) {
            R.id.nav_history -> HistoryFragment() to getString(R.string.nav_history)
            R.id.nav_reports -> MonthlyReportFragment() to getString(R.string.nav_reports)
            R.id.nav_office -> OfficeLocationFragment() to getString(R.string.nav_office)
            R.id.nav_shifts -> ShiftSettingsFragment() to getString(R.string.nav_shifts)
            R.id.nav_backup -> BackupRestoreFragment() to getString(R.string.nav_backup)
            R.id.nav_settings -> AppSettingsFragment() to getString(R.string.nav_settings)
            else -> DashboardFragment() to getString(R.string.app_name)
        }
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .commit()
        supportActionBar?.title = title
        binding.navigationView.setCheckedItem(itemId)
    }

    fun requestAllAttendancePermissions() {
        val health = PermissionHelper.checkHealth(this)
        if (!health.hasFineLocation || !health.hasNotificationPermission) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Permissions for Automatic Attendance")
                .setMessage(
                    "Personal GPS Attendance V2 needs Precise Location to detect when you enter or leave your office geofence, and Notifications (Android 13+) to alert you on check-in and check-out.\n\nAll data stays offline on your phone."
                )
                .setNegativeButton("Not Now", null)
                .setPositiveButton("Continue") { _, _ ->
                    val perms = mutableListOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        perms.add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    foregroundPermLauncher.launch(perms.toTypedArray())
                }
                .show()
        } else {
            checkAndPromptBackgroundLocation()
        }
    }

    private fun checkAndPromptBackgroundLocation() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            reregisterGeofenceIfEnabled()
            return
        }
        val health = PermissionHelper.checkHealth(this)
        if (health.hasBackgroundLocation) {
            reregisterGeofenceIfEnabled()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Allow Background Location ('Allow all the time')")
            .setMessage(
                "To automatically record your first office entry and final exit when the app is closed or your screen is locked, Android requires 'Allow all the time' location access.\n\nThis app works offline and never uploads your location to any server."
            )
            .setNegativeButton("Later", null)
            .setPositiveButton("Configure") { _, _ ->
                if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                    backgroundPermLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                } else {
                    // Android 11+ requires granting 'Allow all the time' from App Info settings
                    Dialogs.openAppDetailsSettings(this)
                }
            }
            .show()
    }

    private fun reregisterGeofenceIfEnabled() {
        lifecycleScope.launch {
            val office = viewModel.repository.getOfficeLocation()
            if (office != null && office.trackingEnabled && office.isConfigured) {
                GeofenceHelper.registerOfficeGeofence(this@MainActivity, office)
            }
            refreshCurrentFragmentHealth()
        }
    }

    private fun refreshCurrentFragmentHealth() {
        val current = supportFragmentManager.findFragmentById(R.id.fragmentContainer)
        when (current) {
            is DashboardFragment -> current.refreshUiState()
            is OfficeLocationFragment -> current.refreshPermissionSummary()
        }
    }
}
