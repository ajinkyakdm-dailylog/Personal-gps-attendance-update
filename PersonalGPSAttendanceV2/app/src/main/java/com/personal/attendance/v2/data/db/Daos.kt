package com.personal.attendance.v2.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.BackupMetadataEntity
import com.personal.attendance.v2.data.model.GpsEventEntity
import com.personal.attendance.v2.data.model.ManualCorrectionEntity
import com.personal.attendance.v2.data.model.OfficeLocationEntity
import com.personal.attendance.v2.data.model.ShiftEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AttendanceSessionDao {
    @Query("SELECT * FROM attendance_sessions ORDER BY attendanceDate DESC, firstCheckInMillis DESC")
    fun observeAll(): Flow<List<AttendanceSessionEntity>>

    @Query("SELECT * FROM attendance_sessions ORDER BY attendanceDate DESC, firstCheckInMillis DESC")
    suspend fun getAll(): List<AttendanceSessionEntity>

    @Query("SELECT * FROM attendance_sessions WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): AttendanceSessionEntity?

    @Query("SELECT * FROM attendance_sessions WHERE state IN ('ACTIVE', 'TEMPORARILY_OUT') ORDER BY lastEventMillis DESC LIMIT 1")
    suspend fun getOpenSession(): AttendanceSessionEntity?

    @Query("SELECT * FROM attendance_sessions WHERE state = 'TEMPORARILY_OUT' ORDER BY pendingExitMillis ASC")
    suspend fun getTemporarilyOutSessions(): List<AttendanceSessionEntity>

    @Query("SELECT * FROM attendance_sessions WHERE attendanceDate = :date ORDER BY id DESC LIMIT 1")
    suspend fun getLatestForDate(date: String): AttendanceSessionEntity?

    @Query("SELECT * FROM attendance_sessions WHERE attendanceDate LIKE :monthPrefix ORDER BY attendanceDate ASC, firstCheckInMillis ASC")
    suspend fun getByMonthPrefix(monthPrefix: String): List<AttendanceSessionEntity>

    @Query("SELECT * FROM attendance_sessions WHERE attendanceDate = :date ORDER BY firstCheckInMillis ASC")
    suspend fun getByDate(date: String): List<AttendanceSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: AttendanceSessionEntity): Long

    @Update
    suspend fun update(session: AttendanceSessionEntity)

    @Query("DELETE FROM attendance_sessions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM attendance_sessions")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM attendance_sessions")
    suspend fun count(): Int
}

@Dao
interface GpsEventDao {
    @Query("SELECT * FROM gps_events ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int = 10): Flow<List<GpsEventEntity>>

    @Query("SELECT * FROM gps_events ORDER BY timestampMillis DESC")
    suspend fun getAll(): List<GpsEventEntity>

    @Query("SELECT * FROM gps_events WHERE sessionId = :sessionId ORDER BY timestampMillis ASC")
    suspend fun getForSession(sessionId: Long): List<GpsEventEntity>

    @Query("SELECT * FROM gps_events WHERE dedupeKey = :dedupeKey LIMIT 1")
    suspend fun findByDedupeKey(dedupeKey: String): GpsEventEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(event: GpsEventEntity): Long

    @Query("DELETE FROM gps_events")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM gps_events")
    suspend fun count(): Int
}

@Dao
interface ShiftDao {
    @Query("SELECT * FROM shifts ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<ShiftEntity>>

    @Query("SELECT * FROM shifts ORDER BY sortOrder ASC, id ASC")
    suspend fun getAll(): List<ShiftEntity>

    @Query("SELECT * FROM shifts WHERE isSelected = 1 LIMIT 1")
    suspend fun getSelected(): ShiftEntity?

    @Query("SELECT * FROM shifts WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ShiftEntity?

    @Query("SELECT * FROM shifts WHERE code = :code LIMIT 1")
    suspend fun getByCode(code: String): ShiftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(shift: ShiftEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(shifts: List<ShiftEntity>)

    @Update
    suspend fun update(shift: ShiftEntity)

    @Query("UPDATE shifts SET isSelected = CASE WHEN id = :selectedId THEN 1 ELSE 0 END")
    suspend fun setSelectedShift(selectedId: Long)

    @Query("DELETE FROM shifts")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM shifts")
    suspend fun count(): Int
}

@Dao
interface OfficeLocationDao {
    @Query("SELECT * FROM office_location WHERE id = 1 LIMIT 1")
    fun observe(): Flow<OfficeLocationEntity?>

    @Query("SELECT * FROM office_location WHERE id = 1 LIMIT 1")
    suspend fun get(): OfficeLocationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(office: OfficeLocationEntity)

    @Query("DELETE FROM office_location")
    suspend fun deleteAll()
}

@Dao
interface ManualCorrectionDao {
    @Query("SELECT * FROM manual_corrections WHERE sessionId = :sessionId ORDER BY correctedAtMillis DESC")
    suspend fun getForSession(sessionId: Long): List<ManualCorrectionEntity>

    @Query("SELECT * FROM manual_corrections ORDER BY correctedAtMillis DESC")
    suspend fun getAll(): List<ManualCorrectionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(correction: ManualCorrectionEntity): Long

    @Query("DELETE FROM manual_corrections")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM manual_corrections")
    suspend fun count(): Int
}

@Dao
interface BackupMetadataDao {
    @Query("SELECT * FROM backup_metadata ORDER BY timestampMillis DESC LIMIT 20")
    fun observeRecent(): Flow<List<BackupMetadataEntity>>

    @Query("SELECT * FROM backup_metadata ORDER BY timestampMillis DESC")
    suspend fun getAll(): List<BackupMetadataEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(metadata: BackupMetadataEntity): Long

    @Query("DELETE FROM backup_metadata")
    suspend fun deleteAll()
}
