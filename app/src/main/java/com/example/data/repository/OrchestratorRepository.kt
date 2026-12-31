package com.example.data.repository

import com.example.data.local.DaemonDao
import com.example.data.local.IdempotentTaskEntity
import com.example.data.local.OptimizationDao
import com.example.data.local.RunitDaemonEntity
import com.example.data.local.TabS9OptimizationEntity
import com.example.data.local.TaskCategory
import com.example.data.local.TaskDao
import com.example.data.local.TaskStatus
import com.example.device.AdaptiveTuningPlan
import com.example.device.DeviceProfile
import com.example.shizuku.ExecutionResult
import com.example.shizuku.ScriptTemplates
import com.example.shizuku.ShizukuBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class OrchestratorRepository(
    private val taskDao: TaskDao,
    private val daemonDao: DaemonDao,
    private val optimizationDao: OptimizationDao,
    private val shizukuBridge: ShizukuBridge
) {
    val tasks: Flow<List<IdempotentTaskEntity>> = taskDao.getAllTasks()
    val daemons: Flow<List<RunitDaemonEntity>> = daemonDao.getAllDaemons()
    val optimizations: Flow<List<TabS9OptimizationEntity>> = optimizationDao.getAllOptimizations()

    /**
     * Synchronizes idempotent task scripts, runit daemons, and device optimizations
     * to match the live detected [DeviceProfile] and [AdaptiveTuningPlan].
     * Preserves execution counts, audit logs, and applied toggle states.
     */
    suspend fun syncAdaptiveWorkflows(
        profile: DeviceProfile,
        plan: AdaptiveTuningPlan
    ) = withContext(Dispatchers.IO) {
        val rishScript = ScriptTemplates.RISH_BOOTSTRAP_SCRIPT
        val govScript = ScriptTemplates.buildAdaptiveGovernorScript(profile, plan)
        val sqliteScript = ScriptTemplates.buildAdaptiveSqliteSetupScript(profile, plan)
        val runitScript = ScriptTemplates.buildAdaptiveRunitScript(profile, plan)
        val llamaScript = ScriptTemplates.buildAdaptiveLlamaRunnerScript(profile, plan)
        val bootScript = ScriptTemplates.buildAdaptiveBootHookScript(profile, plan)

        val defaultTasks = listOf(
            IdempotentTaskEntity(
                id = 1,
                idempotencyKey = "task_rish_bootstrap_v1_arm64",
                title = "Hardened Rish Bootstrap",
                description = "Applies chmod 400 .dex hardening for Android 14+ and exports RISH_APPLICATION_ID=com.termux inside /usr/bin/rish.",
                category = TaskCategory.RISH_BOOTSTRAP.name,
                commandScript = rishScript,
                verificationScript = "[ -x /data/data/com.termux/files/usr/bin/rish ] && chmod 400 /data/data/com.termux/files/home/.shizuku/rish_shizuku.dex",
                sha256Hash = shizukuBridge.calculateSha256(rishScript),
                status = TaskStatus.PENDING.name
            ),
            IdempotentTaskEntity(
                id = 2,
                idempotencyKey = "task_dex_governor_tabs9_v1",
                title = "${profile.oemProfile.displayName} Adaptive Governor",
                description = "Tuned for ${profile.displayName} (${plan.profileName}): Doze whitelist, ${plan.targetRefreshRateHz.toInt()}Hz display target, and Android ${profile.androidVersion} policies.",
                category = TaskCategory.DEX_OPTIMIZE.name,
                commandScript = govScript,
                verificationScript = "dumpsys deviceidle whitelist | grep -q com.termux",
                sha256Hash = shizukuBridge.calculateSha256(govScript),
                status = TaskStatus.PENDING.name
            ),
            IdempotentTaskEntity(
                id = 3,
                idempotencyKey = "task_sqlite_wal_mmap_v1",
                title = "SQLite WAL & ${plan.sqliteMmapMb}MB MMAP Setup",
                description = "Auto-scaled for ${profile.memory.totalRamMb}MB RAM with Write-Ahead Logging and ${-plan.sqliteCacheSizeKb / 1000}MB page cache.",
                category = TaskCategory.SQLITE_WAL_SETUP.name,
                commandScript = sqliteScript,
                verificationScript = "sqlite3 /data/data/com.termux/files/home/edge_data/orchestrator.db 'PRAGMA journal_mode;' | grep -qi wal",
                sha256Hash = shizukuBridge.calculateSha256(sqliteScript),
                status = TaskStatus.PENDING.name
            ),
            IdempotentTaskEntity(
                id = 4,
                idempotencyKey = "task_runit_supervision_v1",
                title = "Termux-Services (Runit) Generator",
                description = "Deploys run/finish/log scripts for ${profile.cpu.socLabel} with signal traps and ${if (plan.enableWakeLock) "wake-lock enabled" else "eco wake-lock guard"}.",
                category = TaskCategory.RUNIT_SUPERVISION.name,
                commandScript = runitScript,
                verificationScript = "[ -f /data/data/com.termux/files/usr/var/service/shizuku-bridge/run ]",
                sha256Hash = shizukuBridge.calculateSha256(runitScript),
                status = TaskStatus.PENDING.name
            ),
            IdempotentTaskEntity(
                id = 5,
                idempotencyKey = "task_llama_cpp_arm64_v1",
                title = "Adaptive Llama.cpp Runner (${plan.cpuAffinityMask})",
                description = "Auto-tuned ${plan.llamaThreads} threads, ctx=${plan.llamaContextSize}, batch=${plan.llamaBatchSize}, model=${plan.recommendedModelHint}.",
                category = TaskCategory.LLAMA_CPP_EDGE.name,
                commandScript = llamaScript,
                verificationScript = "[ -d /data/data/com.termux/files/home/models ]",
                sha256Hash = shizukuBridge.calculateSha256(llamaScript),
                status = TaskStatus.PENDING.name
            ),
            IdempotentTaskEntity(
                id = 6,
                idempotencyKey = "task_termux_boot_hook_v1",
                title = "Idempotent Termux:Boot Hook",
                description = "Auto-resumes wake-locks and checks Shizuku IPC binder on ${profile.displayName} restart.",
                category = TaskCategory.IPC_UDS_BRIDGE.name,
                commandScript = bootScript,
                verificationScript = "[ -x /data/data/com.termux/files/home/.termux/boot/01-shizuku-edge.sh ]",
                sha256Hash = shizukuBridge.calculateSha256(bootScript),
                status = TaskStatus.PENDING.name
            ),
            IdempotentTaskEntity(
                id = 7,
                idempotencyKey = "task_magisk_service_d_v1",
                title = "Magisk service.d Auto-Start Hook",
                description = "Installs /data/adb/service.d/01-shizuku-edge.sh (late_start) to start libshizuku.so as root and apply adaptive tweaks on boot (Sui-aware).",
                category = TaskCategory.IPC_UDS_BRIDGE.name,
                commandScript = ScriptTemplates.buildMagiskServiceDScript(profile, plan),
                verificationScript = "[ -x /data/adb/service.d/01-shizuku-edge.sh ]",
                sha256Hash = shizukuBridge.calculateSha256(ScriptTemplates.buildMagiskServiceDScript(profile, plan)),
                status = TaskStatus.PENDING.name
            )
        )

        for (task in defaultTasks) {
            val existing = taskDao.getTaskByKey(task.idempotencyKey)
            if (existing == null) {
                taskDao.insertOrUpdate(task)
            } else if (existing.sha256Hash != task.sha256Hash || existing.title != task.title || existing.description != task.description) {
                taskDao.updateTaskScript(
                    key = task.idempotencyKey,
                    title = task.title,
                    description = task.description,
                    commandScript = task.commandScript,
                    verificationScript = task.verificationScript,
                    sha256Hash = task.sha256Hash
                )
            }
        }

        // Sync adaptive runit daemons
        val adaptiveDaemons = listOf(
            RunitDaemonEntity(
                serviceName = "shizuku-bridge",
                title = "Shizuku IPC UDS Bridge",
                description = "ASGI daemon over Unix Domain Socket with SQLite WAL (${plan.sqliteMmapMb}MB mmap) and SHA-256 idempotency.",
                runScript = runitScript,
                logScript = "exec svlogd -tt /data/data/com.termux/files/usr/var/log/shizuku-bridge",
                finishScript = "rm -f /data/data/com.termux/files/usr/var/run/shizuku-bridge.pid; termux-wake-unlock || true",
                wakeLockEnabled = plan.enableWakeLock,
                socketOrPort = "UDS: \$PREFIX/var/run/shizuku_bridge.sock",
                status = "SUPERVISED"
            ),
            RunitDaemonEntity(
                serviceName = "llama-edge-server",
                title = "Adaptive Llama.cpp Daemon",
                description = "${plan.deviceTier.displayName} GGUF inference pinned to cores ${plan.cpuAffinityMask} (${plan.llamaThreads}t, ctx=${plan.llamaContextSize}).",
                runScript = llamaScript,
                logScript = "exec svlogd -tt /data/data/com.termux/files/usr/var/log/llama-edge",
                finishScript = "termux-wake-unlock || true",
                wakeLockEnabled = plan.enableWakeLock,
                socketOrPort = "HTTP: 127.0.0.1:8080",
                status = "SUPERVISED"
            )
        )
        daemonDao.insertAll(adaptiveDaemons)

        // Sync recommended device optimizations while preserving user's applied state
        val existingOpts = optimizationDao.getAllOptimizationsOnce().associateBy { it.key }
        val adaptiveOpts = plan.recommendedOptimizations.map { rec ->
            val prev = existingOpts[rec.key]
            TabS9OptimizationEntity(
                key = rec.key,
                title = rec.title,
                description = rec.description,
                adbCommand = rec.adbCommand,
                verificationCommand = rec.verificationCommand,
                category = rec.category,
                isApplied = prev?.isApplied ?: false,
                lastVerifiedAt = prev?.lastVerifiedAt ?: 0L
            )
        }
        optimizationDao.insertAll(adaptiveOpts)
    }

    suspend fun executeTask(task: IdempotentTaskEntity): ExecutionResult = withContext(Dispatchers.IO) {
        val computedSha = shizukuBridge.calculateSha256(task.commandScript)
        val existing = taskDao.getTaskByKey(task.idempotencyKey)
        if (existing == null) {
            taskDao.insertOrUpdate(task.copy(sha256Hash = computedSha))
        }

        taskDao.updateExecutionResult(
            key = task.idempotencyKey,
            status = TaskStatus.RUNNING.name,
            output = "Executing sequence...\nPayload SHA-256: $computedSha",
            timestamp = System.currentTimeMillis()
        )

        val result = shizukuBridge.executeCommand(task.commandScript, task.idempotencyKey)
        var verifiedStatus: String? = null
        var verifyOutput = ""
        if (task.verificationScript.isNotBlank() &&
            result.executionMode != ExecutionResult.MODE_LOCAL_SANDBOX
        ) {
            val verifyRes = shizukuBridge.executeCommand(
                task.verificationScript,
                "verify_${task.idempotencyKey}",
                timeoutMs = 5_000L
            )
            verifiedStatus = if (verifyRes.exitCode == 0) "VERIFIED" else "FAILED (exit ${verifyRes.exitCode})"
            verifyOutput = verifyRes.stdout.trim().take(240)
        }

        val finalStatus = when {
            result.exitCode != 0 -> TaskStatus.FAILED.name
            verifiedStatus?.startsWith("FAILED") == true -> TaskStatus.FAILED.name
            else -> TaskStatus.SUCCESS.name
        }

        val outputFormatted = buildString {
            appendLine("=== Execution Result (Exit Code: ${result.exitCode}) ===")
            appendLine("Mode: ${result.executionMode}")
            appendLine("Duration: ${result.executionDurationMs}ms")
            appendLine("Payload SHA-256: ${result.sha256}")
            appendLine("--- Standard Output ---")
            appendLine(result.stdout)
            if (result.stderr.isNotBlank()) {
                appendLine("--- Standard Error ---")
                appendLine(result.stderr)
            }
            if (verifiedStatus != null) {
                appendLine("--- Post-State Verification: $verifiedStatus ---")
                if (verifyOutput.isNotBlank()) appendLine(verifyOutput)
            } else if (task.verificationScript.isNotBlank()) {
                appendLine("--- Post-State Verification: SKIPPED (Sandbox mode) ---")
            }
        }

        taskDao.updateExecutionResult(
            key = task.idempotencyKey,
            status = finalStatus,
            output = outputFormatted,
            timestamp = System.currentTimeMillis()
        )

        return@withContext result
    }

    suspend fun createCustomTask(
        title: String,
        description: String,
        commandScript: String,
        verificationScript: String
    ): IdempotentTaskEntity = withContext(Dispatchers.IO) {
        val cleanKey = "custom_${System.currentTimeMillis()}"
        val task = IdempotentTaskEntity(
            idempotencyKey = cleanKey,
            title = title.trim(),
            description = description.trim().ifBlank { "Custom user workflow task" },
            category = "AD_HOC",
            commandScript = commandScript.trim(),
            verificationScript = verificationScript.trim(),
            sha256Hash = shizukuBridge.calculateSha256(commandScript.trim()),
            status = TaskStatus.PENDING.name
        )
        taskDao.insertOrUpdate(task)
        task
    }

    suspend fun upsertImportedTask(
        idempotencyKey: String,
        title: String,
        description: String,
        commandScript: String,
        verificationScript: String
    ) = withContext(Dispatchers.IO) {
        val safeKey = if (idempotencyKey.startsWith("custom_")) idempotencyKey else "custom_$idempotencyKey"
        val task = IdempotentTaskEntity(
            idempotencyKey = safeKey,
            title = title.trim(),
            description = description.trim(),
            category = "AD_HOC",
            commandScript = commandScript,
            verificationScript = verificationScript,
            sha256Hash = shizukuBridge.calculateSha256(commandScript),
            status = TaskStatus.PENDING.name
        )
        taskDao.insertOrUpdate(task)
    }

    suspend fun deleteCustomTask(key: String) = withContext(Dispatchers.IO) {
        if (key.startsWith("custom_")) {
            taskDao.deleteTaskByKey(key)
        }
    }

    suspend fun captureOptimizationSnapshot(): Map<String, Boolean> = withContext(Dispatchers.IO) {
        optimizationDao.getAllOptimizationsOnce().associate { it.key to it.isApplied }
    }

    suspend fun restoreOptimizationSnapshot(
        snapshot: Map<String, Boolean>
    ): Int = withContext(Dispatchers.IO) {
        val current = optimizationDao.getAllOptimizationsOnce()
        var changed = 0
        for (opt in current) {
            val target = snapshot[opt.key] ?: continue
            if (opt.isApplied != target) {
                val cmd = if (target) opt.adbCommand else buildRevertCommand(opt.key)
                val res = shizukuBridge.executeCommand(cmd, "rollback_${opt.key}_${System.currentTimeMillis()}")
                if (res.exitCode == 0) {
                    optimizationDao.updateApplied(opt.key, target, System.currentTimeMillis())
                    changed++
                }
            }
        }
        changed
    }

    suspend fun toggleOptimization(opt: TabS9OptimizationEntity): ExecutionResult = withContext(Dispatchers.IO) {
        val nextApplied = !opt.isApplied
        val command = if (nextApplied) {
            opt.adbCommand
        } else {
            buildRevertCommand(opt.key)
        }
        val result = shizukuBridge.executeCommand(command, "opt_${opt.key}_${System.currentTimeMillis()}")
        val success = result.exitCode == 0
        optimizationDao.updateApplied(
            key = opt.key,
            applied = if (success) nextApplied else opt.isApplied,
            timestamp = System.currentTimeMillis()
        )
        return@withContext result
    }

    private fun buildRevertCommand(key: String): String = when (key) {
        "opt_battery_whitelist" -> "dumpsys deviceidle whitelist -com.termux && cmd appops set com.termux RUN_IN_BACKGROUND default"
        "opt_refresh_rate_120" -> "settings delete system min_refresh_rate && settings delete system peak_refresh_rate"
        "opt_dump_permission" -> "pm revoke com.termux android.permission.DUMP || true"
        "opt_wake_lock_allow" -> "cmd appops set com.termux WAKE_LOCK default"
        "opt_phantom_process_limit" -> "device_config delete activity_manager max_phantom_processes || true"
        "opt_samsung_dex_resizability" -> "settings put global force_resizable_activities 0"
        else -> "echo 'No revert command defined for $key'"
    }

    suspend fun resetTasks() = withContext(Dispatchers.IO) {
        taskDao.resetAllTasks()
    }
}
