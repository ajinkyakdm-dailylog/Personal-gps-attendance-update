# Personal GPS Attendance V2 — Testing Checklist

> **Honesty & Status Note:** Automated JUnit 4 tests are included in `app/src/test/` and executed by GitHub Actions (`gradle testDebugUnitTest`). Physical Android GPS, permission dialogs, reboot recovery, and side-by-side V1 coexistence **must** be checked on your actual phone after installing the APK.

## A. Automated Unit Tests (Run by GitHub Actions)
- [ ] First entry creates `CHECK_IN` (`AttendanceEngineTest`).
- [ ] Multiple breaks (11:00–11:20, 13:30–13:50, 18:00–18:30) continue same session without new check-in or break deduction.
- [ ] Final exit at 09:00 PM after grace expiry at 10:30 PM records **09:00 PM** (13h total, 4h OT), not 05:00 PM or 10:30 PM.
- [ ] Duplicate `ENTER` and duplicate `EXIT` events ignored safely without shifting pending exit time.
- [ ] Stale / out-of-order events ignored without overwriting valid records.
- [ ] Night shift (21:30–08:00 next day) crosses midnight as a single `attendanceDate`.
- [ ] Auto-finalized session reopens safely on return same shift day.
- [ ] Manual check-out blocks automatic GPS reopening.
- [ ] Monthly report counts night shift as 1 day and calculates totals/average/OT/missing/manual counts (`MonthlyReportAndExportTest`).
- [ ] CSV export includes all required 9 columns.
- [ ] JSON backup round-trip preserves data and rejects wrong package name (`com.personal.attendance.v1`).
- [ ] Coordinate & radius validation (50–1,000 m) and Haversine distance check.

## B. On-Device Verification (Perform on Your Android Phone)
1. [ ] **V1 Independence:** Install V2 APK; verify V1 remains installed, unchanged, and its records are intact; V2 starts empty.
2. [ ] **Permissions (Android 10+ / 13+):** Verify Fine, Coarse, Background ("Allow all the time"), and Notification prompts work; warning banner disappears when enabled.
3. [ ] **Office Setup:** Save office coordinates & 150 m radius; verify **Test GPS Now** shows distance & INSIDE/OUTSIDE accurately.
4. [ ] **First Entry:** Walk into office geofence -> verify Green status, Check-In notification, and exact IST time saved.
5. [ ] **Temporary Break Exit:** Walk out >200 m for 10–15 min -> verify Orange status ("Awaiting Final Exit"); return -> verify Green status restored, same First Check-In time kept.
6. [ ] **Final Exit:** Leave office after shift; wait past grace period (e.g., set grace to 15 min for quick testing!) -> verify Red status, Check-Out notification, and final time equals **actual exit time** (not grace expiry).
7. [ ] **Extended Shift:** Stay past scheduled shift end (e.g., past 5:00 PM on Morning shift) -> confirm app does NOT auto-checkout at 5:00 PM.
8. [ ] **Night Shift Crossover:** Select Night shift; test manual/GPS entry at 21:30 and exit next day 08:00 -> verify Monthly Reports counts **1 day**, not 2.
9. [ ] **Phone Restart Recovery:** With tracking ON, reboot phone; wait 2 minutes; check Dashboard / Office screen geofence status message updates and test GPS entry/exit.
10. [ ] **Manual Corrections & Audit Trail:** Add, edit, and delete a test record -> verify History shows `MANUAL` badge and detail dialog lists Audit Trail entries.
11. [ ] **Monthly Reports & Calendar:** Check KPI cards, calendar day colors, shift filter, and day tap popup.
12. [ ] **CSV Export:** Export Daily, Monthly, and Complete History CSV via SAF -> open in Sheets/Excel and verify columns & values.
13. [ ] **JSON Backup & Restore:** Export JSON -> modify/add a dummy entry -> test Restore (**Merge** and **Replace All**) -> confirm validation dialog and restored data.
14. [ ] **Dark Mode & Offline Mode:** Toggle Dark Mode; enable Airplane Mode/turn off mobile data (keep GPS ON) and verify manual logging, history, reports, and logo display offline.
