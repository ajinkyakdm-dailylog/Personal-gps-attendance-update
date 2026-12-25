package com.personal.attendance.v2.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.personal.attendance.v2.data.model.AttendanceSessionEntity
import com.personal.attendance.v2.data.model.BackupMetadataEntity
import com.personal.attendance.v2.data.model.GpsEventEntity
import com.personal.attendance.v2.data.model.ManualCorrectionEntity
import com.personal.attendance.v2.data.model.OfficeLocationEntity
import com.personal.attendance.v2.data.model.ShiftEntity

@Database(
    entities = [
        AttendanceSessionEntity::class,
        GpsEventEntity::class,
        ShiftEntity::class,
        OfficeLocationEntity::class,
        ManualCorrectionEntity::class,
        BackupMetadataEntity::class
    ],
    version = AttendanceDatabase.DATABASE_VERSION,
    exportSchema = true
)
abstract class AttendanceDatabase : RoomDatabase() {
    abstract fun attendanceSessionDao(): AttendanceSessionDao
    abstract fun gpsEventDao(): GpsEventDao
    abstract fun shiftDao(): ShiftDao
    abstract fun officeLocationDao(): OfficeLocationDao
    abstract fun manualCorrectionDao(): ManualCorrectionDao
    abstract fun backupMetadataDao(): BackupMetadataDao

    companion object {
        const val DATABASE_NAME = "personal_gps_attendance_v2.db"
        const val DATABASE_VERSION = 1

        @Volatile
        private var INSTANCE: AttendanceDatabase? = null

        fun defaultShifts(nowMillis: Long = System.currentTimeMillis()): List<ShiftEntity> = listOf(
            ShiftEntity(
                code = "MORNING",
                name = "Morning",
                startMinutes = 8 * 60,        // 08:00 AM
                endMinutes = 17 * 60,         // 05:00 PM
                crossesMidnight = false,
                isSelected = false,
                sortOrder = 1,
                updatedAtMillis = nowMillis
            ),
            ShiftEntity(
                code = "GENERAL",
                name = "General",
                startMinutes = 10 * 60,       // 10:00 AM
                endMinutes = 19 * 60,         // 07:00 PM
                crossesMidnight = false,
                isSelected = true,
                sortOrder = 2,
                updatedAtMillis = nowMillis
            ),
            ShiftEntity(
                code = "SECOND",
                name = "Second",
                startMinutes = 13 * 60 + 30,  // 01:30 PM
                endMinutes = 21 * 60 + 30,    // 09:30 PM
                crossesMidnight = false,
                isSelected = false,
                sortOrder = 3,
                updatedAtMillis = nowMillis
            ),
            ShiftEntity(
                code = "NIGHT",
                name = "Night",
                startMinutes = 21 * 60 + 30,  // 09:30 PM
                endMinutes = 8 * 60,          // 08:00 AM next day
                crossesMidnight = true,
                isSelected = false,
                sortOrder = 4,
                updatedAtMillis = nowMillis
            )
        )

        fun getInstance(context: Context): AttendanceDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(context: Context): AttendanceDatabase {
            return Room.databaseBuilder(
                context,
                AttendanceDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        val now = System.currentTimeMillis()
                        db.execSQL(
                            """
                            INSERT OR IGNORE INTO shifts (code, name, startMinutes, endMinutes, crossesMidnight, isSelected, sortOrder, updatedAtMillis)
                            VALUES
                              ('MORNING', 'Morning', 480, 1020, 0, 0, 1, $now),
                              ('GENERAL', 'General', 600, 1140, 0, 1, 2, $now),
                              ('SECOND', 'Second', 810, 1290, 0, 0, 3, $now),
                              ('NIGHT', 'Night', 1290, 480, 1, 0, 4, $now)
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT OR IGNORE INTO office_location (id, name, latitude, longitude, radiusMeters, trackingEnabled, isConfigured, updatedAtMillis)
                            VALUES (1, 'Main Office', 0.0, 0.0, 150, 0, 0, $now)
                            """.trimIndent()
                        )
                    }
                })
                .build()
        }
    }
}
