package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query("SELECT * FROM idempotent_tasks ORDER BY id ASC")
    fun getAllTasks(): Flow<List<IdempotentTaskEntity>>

    @Query("SELECT * FROM idempotent_tasks WHERE idempotency_key = :key LIMIT 1")
    suspend fun getTaskByKey(key: String): IdempotentTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(task: IdempotentTaskEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tasks: List<IdempotentTaskEntity>)

    @Query("""
        UPDATE idempotent_tasks 
        SET status = :status, 
            outputLog = :output, 
            executionCount = executionCount + 1, 
            lastExecutedAt = :timestamp 
        WHERE idempotency_key = :key
    """)
    suspend fun updateExecutionResult(key: String, status: String, output: String, timestamp: Long)

    @Query("""
        UPDATE idempotent_tasks
        SET title = :title,
            description = :description,
            commandScript = :commandScript,
            verificationScript = :verificationScript,
            sha256Hash = :sha256Hash
        WHERE idempotency_key = :key
    """)
    suspend fun updateTaskScript(
        key: String,
        title: String,
        description: String,
        commandScript: String,
        verificationScript: String,
        sha256Hash: String
    )

    @Query("UPDATE idempotent_tasks SET status = 'PENDING', outputLog = '', lastExecutedAt = 0 WHERE id > 0")
    suspend fun resetAllTasks()

    @Query("DELETE FROM idempotent_tasks WHERE idempotency_key = :key")
    suspend fun deleteTaskByKey(key: String)

    @Query("DELETE FROM idempotent_tasks")
    suspend fun clearTasks()
}

@Dao
interface DaemonDao {
    @Query("SELECT * FROM runit_daemons ORDER BY serviceName ASC")
    fun getAllDaemons(): Flow<List<RunitDaemonEntity>>

    @Query("SELECT * FROM runit_daemons WHERE serviceName = :serviceName LIMIT 1")
    suspend fun getDaemonByName(serviceName: String): RunitDaemonEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(daemon: RunitDaemonEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(daemons: List<RunitDaemonEntity>)

    @Query("UPDATE runit_daemons SET status = :status WHERE serviceName = :serviceName")
    suspend fun updateStatus(serviceName: String, status: String)
}

@Dao
interface OptimizationDao {
    @Query("SELECT * FROM tabs9_optimizations ORDER BY key ASC")
    fun getAllOptimizations(): Flow<List<TabS9OptimizationEntity>>

    @Query("SELECT * FROM tabs9_optimizations ORDER BY key ASC")
    suspend fun getAllOptimizationsOnce(): List<TabS9OptimizationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(opt: TabS9OptimizationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(opts: List<TabS9OptimizationEntity>)

    @Query("UPDATE tabs9_optimizations SET isApplied = :applied, lastVerifiedAt = :timestamp WHERE key = :key")
    suspend fun updateApplied(key: String, applied: Boolean, timestamp: Long)
}

@Dao
interface LlamaBenchmarkDao {
    @Query("SELECT * FROM llama_benchmarks ORDER BY recordedAtMs DESC LIMIT 30")
    fun getAllBenchmarks(): Flow<List<LlamaBenchmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(benchmark: LlamaBenchmarkEntity): Long

    @Query("DELETE FROM llama_benchmarks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM llama_benchmarks")
    suspend fun clearAll()
}

@Dao
interface SavedDeviceProfileDao {
    @Query("SELECT * FROM saved_device_profiles ORDER BY createdAtMs DESC")
    fun getAllProfiles(): Flow<List<SavedDeviceProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: SavedDeviceProfileEntity): Long

    @Query("DELETE FROM saved_device_profiles WHERE id = :id")
    suspend fun deleteById(id: Long)
}
