# Personal GPS Attendance V2

A complete, offline-first native Android application (Kotlin + Material 3 + Room SQLite + Google Play Services Geofencing) for personal office attendance tracking using **First Entry / Last Exit** logic.

## Independence from V1

- **Package Name / Application ID:** `com.personal.attendance.v2`
- **Database Name:** `personal_gps_attendance_v2.db`
- **Preferences File:** `attendance_v2_prefs`
- **Notification Channels:** `attendance_v2_events`, `attendance_v2_alerts`
- Installs cleanly **side-by-side** with Personal GPS Attendance V1 without modifying, uninstalling, or sharing data with V1.

---

## Implemented Features

1. **First Entry / Last Exit GPS Attendance Engine** (`AttendanceEngine.kt`)
   - First `ENTER` creates `CHECK_IN` with exact date and IST timestamp (`Asia/Kolkata`).
   - Temporary exits (`EXIT`) transition to `TEMPORARILY_OUT` (Orange) and start a configurable grace timer (default **90 min**, range **15–360 min**).
   - Returning before finalization transitions back to `ACTIVE` without creating a second check-in or deducting break time.
   - Final departure is finalized using the **actual last `EXIT` timestamp** (`pendingExitMillis`), **never** the grace expiry time and **never** the scheduled shift end time.
   - Re-entry after an auto-finalized same-shift session reopens that session cleanly instead of creating duplicates (configurable).
   - Manual check-out is respected and blocks silent GPS re-opening.
   - Duplicate `ENTER`/`EXIT` debounce window + out-of-order stale event rejection (`IGNORED_DUPLICATE`, `IGNORED_OUT_OF_ORDER`).

2. **Four Configurable Shifts**
   - `Morning`: 08:00 AM – 05:00 PM
   - `General`: 10:00 AM – 07:00 PM *(default selected)*
   - `Second`: 01:30 PM – 09:30 PM
   - `Night`: 09:30 PM – 08:00 AM next day (supports midnight crossover as **1 attendance day**)

3. **Office GPS Location Setup**
   - Manual latitude/longitude entry or one-tap "Fill Using Current GPS Location".
   - Radius slider + numeric field: **50 m to 1,000 m** (default **150 m**).
   - Live distance tester (`Test GPS Now`) showing accuracy and inside/outside geofence status.
   - Offline operation (no cloud, no paid APIs, no map tiles required).

4. **All 7 Screens (Navigation Drawer)**
   - **Dashboard** (Green/Orange/Red/Grey status card, quick controls, warning banner, recent GPS audit preview)
   - **Attendance History** (month/year filters, edit, manual add, delete confirmation, detail sheet with GPS log & manual correction audit trail)
   - **Monthly Reports** (month/year/shift filters, KPI cards, interactive monthly calendar grid)
   - **Office Location** (coordinates, radius, test GPS, permission & tracking health status)
   - **Shift Settings** (select active shift, edit names & timings, restore defaults)
   - **Backup and Restore** (versioned JSON export/restore via Android Storage Access Framework, strict validation, Merge vs Replace All confirmation)
   - **Application Settings** (grace timer, debounce window, auto-finalize/reopen toggles, notifications, System/Light/Dark theme, Daily/Monthly/Complete CSV exports, battery guide, clear raw GPS log)

5. **Background Reliability**
   - `GeofencingClient` with `INITIAL_TRIGGER_ENTER` and `PendingIntent.FLAG_MUTABLE` (Android 12+ compatible).
   - `BootCompletedReceiver` (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `QUICKBOOT_POWERON`) triggers `GeofenceSyncWorker` to restore geofences and finalize overdue pending exits after reboots or app updates.
   - `ExitConfirmationWorker` (WorkManager) handles delayed departure verification safely.
   - Honest caveat: No Android app can guarantee uninterrupted GPS delivery if Android or OEM power savers kill the process, revoke background location, or turn off Location Services.

6. **Embedded Offline Branding**
   - Custom launcher, adaptive (`mipmap-anydpi-v26`), round, splash screen (`androidx.core:core-splashscreen`), in-app logo, and monochrome status-bar notification icon.

---

## Uploading & Building the APK on Android + GitHub (No Computer Needed)

### Important Note About Uploading a ZIP via the GitHub Android App
The **GitHub Android mobile app** does not automatically unzip archives into folders when you upload a `.zip` file. To push the project folders to GitHub from an Android phone:

1. **Extract the ZIP on your phone** using Android Files or a free archive app (e.g., ZArchiver).
2. **Recommended (fastest & cleanest): Use Termux + `git`** (or a Git client app such as MGit / Spck / Pocket Git):
   - Create a new empty repository on GitHub (e.g., `Personal-GPS-Attendance-V2`).
   - Push the extracted folder contents (making sure `.github/workflows/build-apk.yml`, `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, and `app/` are at the repository **root**!).
   ```bash
   pkg install git
   cd /sdcard/Download/PersonalGPSAttendanceV2
   git init
   git branch -M main
   git add .
   git commit -m "Initial commit: Personal GPS Attendance V2"
   git remote add origin https://github.com/<YOUR_USERNAME>/Personal-GPS-Attendance-V2.git
   git push -u origin main
   ```
   *(Use a GitHub Personal Access Token with `repo` + `workflow` scopes as the password when pushing over HTTPS.)*
3. **Alternative (Browser):** Open `github.com` in Chrome (**Desktop site** enabled), create the repository, and upload files preserving the exact folder structure — **note** GitHub's web uploader requires creating `.github/workflows/build-apk.yml` explicitly if hidden dot-folders are skipped by Android's file picker!

### Building the APK with GitHub Actions
1. Open your repository in the **GitHub Android app** (or mobile browser).
2. Tap **Actions** → select **Build Personal GPS Attendance V2 APK**.
3. Tap **Run workflow** → choose branch `main` → **Run workflow** (`workflow_dispatch`).
4. Wait ~4–7 minutes for the workflow to:
   - Set up Java 17 & Gradle 8.7 (no binary `gradle-wrapper.jar` needed!).
   - Verify Android SDK API 34 & Build Tools 34.0.0.
   - Run unit tests (`gradle testDebugUnitTest`).
   - Build `app-debug.apk` (`gradle assembleDebug`).
5. When green, open the completed workflow run → scroll to **Artifacts** → download **`Personal-GPS-Attendance-V2-debug-apk`**.
6. Extract the downloaded artifact ZIP and tap **`app-debug.apk`** to install (allow "Install unknown apps" for your browser/Files app if prompted).

### Signing Note (Updating Debug APKs Without Losing Data!)
- By default, each GitHub Actions run creates a **new temporary debug keystore**. Android blocks installing a newer APK over an older one if the signing keys differ ("App not installed as package appears to be invalid/conflicts").
- **How to keep data safely across updates:**
  - **Option A (Recommended):** Generate a keystore once (e.g., via Termux `keytool`) and store it in **Repository Settings → Secrets and variables → Actions** as `DEBUG_KEYSTORE_BASE64` (for pinned debug APKs) **OR** as `KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` (for signed release APKs when toggling `build_release = true`).
  - **Option B (No secrets):** Before installing a new debug build with a different key, use **Backup and Restore → Export Backup (JSON)**, uninstall V2 (leaving V1 completely untouched!), install the new V2 APK, and **Restore** the JSON backup.

---

## First-Time App Setup After Installing
1. Open **Personal GPS Attendance V2** (it appears separately from V1).
2. Open the menu (☰) → **Office Location**:
   - Enter office name, coordinates (or tap **Fill Using Current GPS Location** while at office).
   - Set radius (default **150 m**, adjustable 50–1,000 m).
   - Toggle **Enable GPS Attendance Tracking** ON and tap **Save Office**.
3. Grant permissions when prompted:
   - **Precise Location** ("While using the app" first).
   - **Notifications** (Android 13+).
   - **Background Location** → Android 11+ opens App Info → Permissions → Location → select **"Allow all the time"** + **"Use precise location"**.
4. Tap **Battery Settings** on the Office Location screen and set **Personal GPS Attendance V2** to **Unrestricted / Don't optimize** (plus Autostart on Xiaomi/OPPO/Realme/Vivo).
5. Open **Shift Settings** and select your active shift (`Morning`, `General`, `Second`, or `Night`).
6. Test GPS accuracy using **Test GPS Now** (Office Location) or **Refresh GPS Status** (Dashboard).

---

## Build & Verification Transparency

This project archive was assembled in an environment **without** Android SDK, Gradle, or `javac`/`kotlinc` installed. Therefore:
- **Structurally validated in Python:** All XML files parsed cleanly, layout/resource IDs cross-checked against Kotlin ViewBinding references, manifest component declarations checked, and core state-machine test cases executed via an equivalent Python logic harness.
- **NOT yet compiled or run on Android here:** First actual Gradle compilation, `testDebugUnitTest`, and APK packaging happen when you trigger `.github/workflows/build-apk.yml` in GitHub Actions. Hardware GPS geofencing, OEM battery behavior, and reboot recovery **must** be verified on your physical Android device using `TESTING_CHECKLIST.md`.
