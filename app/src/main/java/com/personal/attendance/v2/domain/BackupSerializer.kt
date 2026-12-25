package com.personal.attendance.v2.domain

import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.BackupMetadataEntity
import com.personal.attendance.v2.data.model.BackupPayload
import com.personal.attendance.v2.data.model.GpsEventEntity
import com.personal.attendance.v2.data.model.ManualCorrectionEntity
import com.personal.attendance.v2.data.model.OfficeLocationEntity
import com.personal.attendance.v2.data.model.SessionState
import com.personal.attendance.v2.data.model.ShiftEntity
import com.personal.attendance.v2.util.DistanceUtils
import com.personal.attendance.v2.util.TimeUtils
import org.json.JSONArray
import org.json.JSONObject

object BackupSerializer {
    const val CURRENT_SCHEMA_VERSION = 1
    const val SUPPORTED_PACKAGE = "com.personal.attendance.v2"

    fun encode(payload: BackupPayload): String {
        val root = JSONObject()
        root.put("schemaVersion", payload.schemaVersion)
        root.put("appVersion", payload.appVersion)
        root.put("packageName", payload.packageName)
        root.put("createdAtMillis", payload.createdAtMillis)
        root.put("createdAtIst", payload.createdAtIst)

        payload.officeLocation?.let { o ->
            root.put("officeLocation", JSONObject().apply {
                put("id", o.id)
                put("name", o.name)
                put("latitude", o.latitude)
                put("longitude", o.longitude)
                put("radiusMeters", o.radiusMeters)
                put("trackingEnabled", o.trackingEnabled)
                put("isConfigured", o.isConfigured)
                put("updatedAtMillis", o.updatedAtMillis)
            })
        } ?: root.put("officeLocation", JSONObject.NULL)

        val shiftsArr = JSONArray()
        for (sh in payload.shifts) {
            shiftsArr.put(JSONObject().apply {
                put("id", sh.id)
                put("code", sh.code)
                put("name", sh.name)
                put("startMinutes", sh.startMinutes)
                put("endMinutes", sh.endMinutes)
                put("crossesMidnight", sh.crossesMidnight)
                put("isSelected", sh.isSelected)
                put("sortOrder", sh.sortOrder)
                put("updatedAtMillis", sh.updatedAtMillis)
            })
        }
        root.put("shifts", shiftsArr)

        val prefsObj = JSONObject()
        for ((k, v) in payload.preferences) {
            prefsObj.put(k, v)
        }
        root.put("preferences", prefsObj)

        val sessionsArr = JSONArray()
        for (s in payload.attendanceSessions) {
            sessionsArr.put(JSONObject().apply {
                put("id", s.id)
                put("attendanceDate", s.attendanceDate)
                put("shiftId", s.shiftId)
                put("shiftCode", s.shiftCode)
                put("shiftName", s.shiftName)
                put("scheduledStartMinutes", s.scheduledStartMinutes)
                put("scheduledEndMinutes", s.scheduledEndMinutes)
                put("crossesMidnight", s.crossesMidnight)
                put("state", s.state)
                put("firstCheckInMillis", s.firstCheckInMillis ?: JSONObject.NULL)
                put("pendingExitMillis", s.pendingExitMillis ?: JSONObject.NULL)
                put("lastExitMillis", s.lastExitMillis ?: JSONObject.NULL)
                put("finalCheckOutMillis", s.finalCheckOutMillis ?: JSONObject.NULL)
                put("lastEventMillis", s.lastEventMillis)
                put("totalDurationMillis", s.totalDurationMillis)
                put("scheduledDurationMillis", s.scheduledDurationMillis)
                put("overtimeMillis", s.overtimeMillis)
                put("breakCount", s.breakCount)
                put("isManualEntry", s.isManualEntry)
                put("hasManualCorrection", s.hasManualCorrection)
                put("manuallyClosed", s.manuallyClosed)
                put("notes", s.notes)
                put("createdAtMillis", s.createdAtMillis)
                put("updatedAtMillis", s.updatedAtMillis)
            })
        }
        root.put("attendanceSessions", sessionsArr)

        val eventsArr = JSONArray()
        for (e in payload.gpsEvents) {
            eventsArr.put(JSONObject().apply {
                put("id", e.id)
                put("sessionId", e.sessionId ?: JSONObject.NULL)
                put("eventType", e.eventType)
                put("timestampMillis", e.timestampMillis)
                put("source", e.source)
                put("processingStatus", e.processingStatus)
                put("detailMessage", e.detailMessage)
                put("latitude", e.latitude ?: JSONObject.NULL)
                put("longitude", e.longitude ?: JSONObject.NULL)
                put("accuracyMeters", e.accuracyMeters?.toDouble() ?: JSONObject.NULL)
                put("dedupeKey", e.dedupeKey)
            })
        }
        root.put("gpsEvents", eventsArr)

        val corrArr = JSONArray()
        for (c in payload.manualCorrections) {
            corrArr.put(JSONObject().apply {
                put("id", c.id)
                put("sessionId", c.sessionId ?: JSONObject.NULL)
                put("attendanceDate", c.attendanceDate)
                put("action", c.action)
                put("oldSummary", c.oldSummary)
                put("newSummary", c.newSummary)
                put("reason", c.reason)
                put("correctedAtMillis", c.correctedAtMillis)
            })
        }
        root.put("manualCorrections", corrArr)

        val metaArr = JSONArray()
        for (m in payload.backupMetadata) {
            metaArr.put(JSONObject().apply {
                put("id", m.id)
                put("action", m.action)
                put("schemaVersion", m.schemaVersion)
                put("appVersion", m.appVersion)
                put("recordCount", m.recordCount)
                put("fileName", m.fileName)
                put("timestampMillis", m.timestampMillis)
            })
        }
        root.put("backupMetadata", metaArr)

        return root.toString(2)
    }

    /**
     * Strictly validates backup JSON before allowing restore.
     * Throws IllegalArgumentException with a human-readable error message if invalid.
     */
    fun decodeAndValidate(rawJson: String): BackupPayload {
        require(rawJson.isNotBlank()) { "Backup file is empty." }
        val root = try {
            JSONObject(rawJson)
        } catch (e: Exception) {
            throw IllegalArgumentException("File is not valid JSON: ${e.message}")
        }

        val schemaVersion = root.optInt("schemaVersion", -1)
        require(schemaVersion in 1..CURRENT_SCHEMA_VERSION) {
            "Unsupported backup schema version ($schemaVersion). Supported version: $CURRENT_SCHEMA_VERSION."
        }

        val pkg = root.optString("packageName", "")
        require(pkg == SUPPORTED_PACKAGE) {
            "Backup package mismatch ('$pkg'). Only backups from $SUPPORTED_PACKAGE can be restored."
        }

        val appVersion = root.optString("appVersion", "unknown")
        val createdAtMillis = root.optLong("createdAtMillis", 0L)
        require(createdAtMillis > 0L) { "Backup is missing valid creation timestamp." }
        val createdAtIst = root.optString("createdAtIst", TimeUtils.formatDateTimeFull(createdAtMillis))

        val office = if (root.has("officeLocation") && !root.isNull("officeLocation")) {
            val o = root.getJSONObject("officeLocation")
            val lat = o.optDouble("latitude", 0.0)
            val lon = o.optDouble("longitude", 0.0)
            val radius = o.optInt("radiusMeters", 150)
            require(DistanceUtils.isValidLatitude(lat) && DistanceUtils.isValidLongitude(lon)) {
                "Backup contains invalid office coordinates ($lat, $lon)."
            }
            require(DistanceUtils.isValidRadius(radius)) {
                "Backup contains invalid office radius ($radius m). Allowed range: 50–1000 m."
            }
            OfficeLocationEntity(
                id = 1,
                name = o.optString("name", "Main Office").ifBlank { "Main Office" },
                latitude = lat,
                longitude = lon,
                radiusMeters = radius,
                trackingEnabled = o.optBoolean("trackingEnabled", false),
                isConfigured = o.optBoolean("isConfigured", false),
                updatedAtMillis = o.optLong("updatedAtMillis", createdAtMillis)
            )
        } else null

        val shiftsArr = root.optJSONArray("shifts") ?: throw IllegalArgumentException("Backup is missing 'shifts' array.")
        val shifts = mutableListOf<ShiftEntity>()
        for (i in 0 until shiftsArr.length()) {
            val sh = shiftsArr.getJSONObject(i)
            val start = sh.optInt("startMinutes", -1)
            val end = sh.optInt("endMinutes", -1)
            require(start in 0..1439 && end in 0..1439) { "Invalid shift time at index $i." }
            shifts.add(
                ShiftEntity(
                    id = sh.optLong("id", 0L),
                    code = sh.optString("code", "SHIFT_$i"),
                    name = sh.optString("name", "Shift $i").ifBlank { "Shift $i" },
                    startMinutes = start,
                    endMinutes = end,
                    crossesMidnight = sh.optBoolean("crossesMidnight", end <= start),
                    isSelected = sh.optBoolean("isSelected", false),
                    sortOrder = sh.optInt("sortOrder", i + 1),
                    updatedAtMillis = sh.optLong("updatedAtMillis", createdAtMillis)
                )
            )
        }
        require(shifts.isNotEmpty()) { "Backup must contain at least one shift definition." }

        val prefsMap = mutableMapOf<String, Any>()
        root.optJSONObject("preferences")?.let { p ->
            val keys = p.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = p.get(key)
                if (value is Boolean || value is Number || value is String) {
                    prefsMap[key] = value
                }
            }
        }

        val sessionsArr = root.optJSONArray("attendanceSessions")
            ?: throw IllegalArgumentException("Backup is missing 'attendanceSessions' array.")
        val validStates = SessionState.entries.map { it.name }.toSet()
        val sessions = mutableListOf<AttendanceSessionEntity>()
        for (i in 0 until sessionsArr.length()) {
            val s = sessionsArr.getJSONObject(i)
            val date = s.optString("attendanceDate", "")
            require(date.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) {
                "Invalid attendance date '$date' at record $i."
            }
            val state = s.optString("state", "NOT_STARTED")
            require(state in validStates) {
                "Invalid session state '$state' at record $i."
            }
            sessions.add(
                AttendanceSessionEntity(
                    id = s.optLong("id", 0L),
                    attendanceDate = date,
                    shiftId = s.optLong("shiftId", 1L),
                    shiftCode = s.optString("shiftCode", "GENERAL"),
                    shiftName = s.optString("shiftName", "General"),
                    scheduledStartMinutes = s.optInt("scheduledStartMinutes", 600),
                    scheduledEndMinutes = s.optInt("scheduledEndMinutes", 1140),
                    crossesMidnight = s.optBoolean("crossesMidnight", false),
                    state = state,
                    firstCheckInMillis = optNullableLong(s, "firstCheckInMillis"),
                    pendingExitMillis = optNullableLong(s, "pendingExitMillis"),
                    lastExitMillis = optNullableLong(s, "lastExitMillis"),
                    finalCheckOutMillis = optNullableLong(s, "finalCheckOutMillis"),
                    lastEventMillis = s.optLong("lastEventMillis", 0L),
                    totalDurationMillis = maxOf(0L, s.optLong("totalDurationMillis", 0L)),
                    scheduledDurationMillis = maxOf(0L, s.optLong("scheduledDurationMillis", 0L)),
                    overtimeMillis = maxOf(0L, s.optLong("overtimeMillis", 0L)),
                    breakCount = maxOf(0, s.optInt("breakCount", 0)),
                    isManualEntry = s.optBoolean("isManualEntry", false),
                    hasManualCorrection = s.optBoolean("hasManualCorrection", false),
                    manuallyClosed = s.optBoolean("manuallyClosed", false),
                    notes = s.optString("notes", ""),
                    createdAtMillis = s.optLong("createdAtMillis", createdAtMillis),
                    updatedAtMillis = s.optLong("updatedAtMillis", createdAtMillis)
                )
            )
        }

        val events = mutableListOf<GpsEventEntity>()
        root.optJSONArray("gpsEvents")?.let { arr ->
            for (i in 0 until arr.length()) {
                val e = arr.getJSONObject(i)
                events.add(
                    GpsEventEntity(
                        id = e.optLong("id", 0L),
                        sessionId = optNullableLong(e, "sessionId"),
                        eventType = e.optString("eventType", "ENTER"),
                        timestampMillis = e.optLong("timestampMillis", 0L),
                        source = e.optString("source", "GEOFENCE"),
                        processingStatus = e.optString("processingStatus", "CHECK_IN"),
                        detailMessage = e.optString("detailMessage", ""),
                        latitude = if (e.has("latitude") && !e.isNull("latitude")) e.optDouble("latitude") else null,
                        longitude = if (e.has("longitude") && !e.isNull("longitude")) e.optDouble("longitude") else null,
                        accuracyMeters = if (e.has("accuracyMeters") && !e.isNull("accuracyMeters")) e.optDouble("accuracyMeters").toFloat() else null,
                        dedupeKey = e.optString("dedupeKey", "backup_${i}_${e.optLong("timestampMillis", 0L)}")
                    )
                )
            }
        }

        val corrections = mutableListOf<ManualCorrectionEntity>()
        root.optJSONArray("manualCorrections")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                corrections.add(
                    ManualCorrectionEntity(
                        id = c.optLong("id", 0L),
                        sessionId = optNullableLong(c, "sessionId"),
                        attendanceDate = c.optString("attendanceDate", ""),
                        action = c.optString("action", "EDIT"),
                        oldSummary = c.optString("oldSummary", ""),
                        newSummary = c.optString("newSummary", ""),
                        reason = c.optString("reason", ""),
                        correctedAtMillis = c.optLong("correctedAtMillis", createdAtMillis)
                    )
                )
            }
        }

        val meta = mutableListOf<BackupMetadataEntity>()
        root.optJSONArray("backupMetadata")?.let { arr ->
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                meta.add(
                    BackupMetadataEntity(
                        id = m.optLong("id", 0L),
                        action = m.optString("action", "EXPORT"),
                        schemaVersion = m.optInt("schemaVersion", 1),
                        appVersion = m.optString("appVersion", appVersion),
                        recordCount = m.optInt("recordCount", 0),
                        fileName = m.optString("fileName", ""),
                        timestampMillis = m.optLong("timestampMillis", createdAtMillis)
                    )
                )
            }
        }

        return BackupPayload(
            schemaVersion = schemaVersion,
            appVersion = appVersion,
            packageName = pkg,
            createdAtMillis = createdAtMillis,
            createdAtIst = createdAtIst,
            officeLocation = office,
            shifts = shifts,
            preferences = prefsMap,
            attendanceSessions = sessions,
            gpsEvents = events,
            manualCorrections = corrections,
            backupMetadata = meta
        )
    }

    private fun optNullableLong(obj: JSONObject, key: String): Long? {
        return if (obj.has(key) && !obj.isNull(key)) obj.optLong(key) else null
    }
}
