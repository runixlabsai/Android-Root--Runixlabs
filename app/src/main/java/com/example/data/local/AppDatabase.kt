package com.example.data.local

import android.app.ActivityManager
import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        IdempotentTaskEntity::class,
        RunitDaemonEntity::class,
        TabS9OptimizationEntity::class,
        LlamaBenchmarkEntity::class,
        SavedDeviceProfileEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun daemonDao(): DaemonDao
    abstract fun optimizationDao(): OptimizationDao
    abstract fun llamaBenchmarkDao(): LlamaBenchmarkDao
    abstract fun savedDeviceProfileDao(): SavedDeviceProfileDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `llama_benchmarks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `modelName` TEXT NOT NULL,
                        `tuningMode` TEXT NOT NULL,
                        `threads` INTEGER NOT NULL,
                        `promptTokPerSec` REAL NOT NULL,
                        `genTokPerSec` REAL NOT NULL,
                        `batteryTempC` REAL NOT NULL,
                        `deviceName` TEXT NOT NULL,
                        `recordedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_device_profiles` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `fingerprint` TEXT NOT NULL,
                        `tuningMode` TEXT NOT NULL,
                        `autoDexPerformance` INTEGER NOT NULL,
                        `autoLowBatteryEco` INTEGER NOT NULL,
                        `lowBatteryThreshold` INTEGER NOT NULL,
                        `autoChargingPerformance` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_saved_device_profiles_fingerprint` ON `saved_device_profiles` (`fingerprint`)"
                )
            }
        }

        fun computeOptimalMmapBytes(context: Context): Long {
            return try {
                val am = context.getSystemService(ActivityManager::class.java)
                val info = ActivityManager.MemoryInfo()
                am?.getMemoryInfo(info)
                val ramMb = info.totalMem / (1024L * 1024L)
                when {
                    am?.isLowRamDevice == true || ramMb in 1..3400 -> 16L * 1024L * 1024L
                    ramMb < 5500 -> 64L * 1024L * 1024L
                    ramMb < 8000 -> 128L * 1024L * 1024L
                    else -> 256L * 1024L * 1024L
                }
            } catch (_: Throwable) {
                64L * 1024L * 1024L
            }
        }

        fun computeOptimalCacheKb(mmapBytes: Long): Int {
            return when {
                mmapBytes <= 16L * 1024L * 1024L -> -8000
                mmapBytes <= 64L * 1024L * 1024L -> -16000
                mmapBytes <= 128L * 1024L * 1024L -> -32000
                else -> -64000
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val appContext = context.applicationContext
                val mmapBytes = computeOptimalMmapBytes(appContext)
                val cacheKb = computeOptimalCacheKb(mmapBytes)

                val instance = Room.databaseBuilder(
                    appContext,
                    AppDatabase::class.java,
                    "shizuku_edge.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addCallback(object : Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            // Room already enables WAL via setJournalMode(WRITE_AHEAD_LOGGING).
                            // Value-returning PRAGMAs (especially mmap_size) MUST use query(),
                            // never execSQL(), or Android SQLite throws SQLiteException on launch.
                            applyPragmaQuery(db, "PRAGMA mmap_size = $mmapBytes;")
                            applyPragmaQuery(db, "PRAGMA cache_size = $cacheKb;")
                            applyPragmaQuery(db, "PRAGMA synchronous = NORMAL;")
                            applyPragmaQuery(db, "PRAGMA temp_store = MEMORY;")
                        }
                    })
                    .build()
                INSTANCE = instance
                instance
            }
        }

        private fun applyPragmaQuery(db: SupportSQLiteDatabase, sql: String) {
            runCatching {
                db.query(sql).use { cursor ->
                    cursor.moveToFirst()
                }
            }
        }
    }
}
