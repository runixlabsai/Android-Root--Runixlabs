package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TaskStatus {
    PENDING,
    RUNNING,
    SUCCESS,
    SKIPPED,
    FAILED
}

enum class TaskCategory {
    RISH_BOOTSTRAP,
    DEX_OPTIMIZE,
    RUNIT_SUPERVISION,
    SQLITE_WAL_SETUP,
    LLAMA_CPP_EDGE,
    IPC_UDS_BRIDGE
}

@Entity(
    tableName = "idempotent_tasks",
    indices = [Index(value = ["idempotency_key"], unique = true)]
)
data class IdempotentTaskEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "idempotency_key")
    val idempotencyKey: String,
    val title: String,
    val description: String,
    val category: String,
    val commandScript: String,
    val verificationScript: String,
    val sha256Hash: String,
    val status: String = TaskStatus.PENDING.name,
    val outputLog: String = "",
    val executionCount: Int = 0,
    val lastExecutedAt: Long = 0L
)

@Entity(tableName = "runit_daemons")
data class RunitDaemonEntity(
    @PrimaryKey
    val serviceName: String,
    val title: String,
    val description: String,
    val runScript: String,
    val logScript: String,
    val finishScript: String,
    val wakeLockEnabled: Boolean = true,
    val socketOrPort: String = "",
    val status: String = "ACTIVE"
)

@Entity(tableName = "tabs9_optimizations")
data class TabS9OptimizationEntity(
    @PrimaryKey
    val key: String,
    val title: String,
    val description: String,
    val adbCommand: String,
    val verificationCommand: String,
    val category: String,
    val isApplied: Boolean = false,
    val lastVerifiedAt: Long = 0L
)

@Entity(tableName = "llama_benchmarks")
data class LlamaBenchmarkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val modelName: String,
    val tuningMode: String,
    val threads: Int,
    val promptTokPerSec: Float,
    val genTokPerSec: Float,
    val batteryTempC: Float,
    val deviceName: String,
    val recordedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "saved_device_profiles",
    indices = [Index(value = ["fingerprint"])]
)
data class SavedDeviceProfileEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val fingerprint: String,
    val tuningMode: String,
    val autoDexPerformance: Boolean,
    val autoLowBatteryEco: Boolean,
    val lowBatteryThreshold: Int,
    val autoChargingPerformance: Boolean,
    val createdAtMs: Long = System.currentTimeMillis()
)
