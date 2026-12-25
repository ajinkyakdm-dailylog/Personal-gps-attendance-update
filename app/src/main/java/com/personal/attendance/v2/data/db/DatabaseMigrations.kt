package com.personal.attendance.v2.data.db

import androidx.room.migration.Migration

/**
 * Registry for explicit Room database schema migrations.
 * Destructive migrations are intentionally disabled to protect offline attendance history.
 *
 * When increasing DATABASE_VERSION from 1 -> 2, add a Migration(1, 2) object here and register it
 * in ALL_MIGRATIONS.
 */
object DatabaseMigrations {
    val ALL_MIGRATIONS: Array<Migration> = arrayOf(
        // Ready for future migrations (e.g., MIGRATION_1_2)
    )
}
