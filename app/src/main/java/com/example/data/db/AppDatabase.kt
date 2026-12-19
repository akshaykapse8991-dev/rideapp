package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room migration strategy:
 * Schema export (`exportSchema = true` -> `app/schemas/`) tracks every version.
 * Additive schema changes (new nullable/defaulted columns or tables) MUST supply explicit
 * `Migration(from, to)` blocks so rider trip history and crash logs are never wiped across updates.
 */
@Database(
    entities = [TripEntity::class, TripPointEntity::class, CrashLogEntity::class],
    version = 3,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tripDao(): TripDao
    abstract fun crashLogDao(): CrashLogDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN stoppedTimeSec INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN startedAuto INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN status TEXT NOT NULL DEFAULT 'COMPLETED'")
                db.execSQL("UPDATE trips SET status = CASE WHEN isFinished = 1 THEN 'COMPLETED' ELSE 'ACTIVE' END")
                db.execSQL("ALTER TABLE trip_points ADD COLUMN accuracyM REAL NOT NULL DEFAULT 0.0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trip_points ADD COLUMN altitudeM REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE trip_points ADD COLUMN hasAltitude INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trip_points ADD COLUMN bearingDeg REAL NOT NULL DEFAULT 0.0")
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "ridemode_db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
