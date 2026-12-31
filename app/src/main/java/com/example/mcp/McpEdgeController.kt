package com.example.mcp

import android.content.Context
import com.example.data.local.IdempotentTaskEntity
import com.example.data.local.TabS9OptimizationEntity
import com.example.device.AdaptiveTuningPlan
import com.example.device.DeviceProfile
import com.example.device.TuningMode
import com.example.shizuku.ExecutionResult
import com.example.shizuku.SystemStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Coordinates MCP server lifecycle, Keystore-encrypted tokens (primary + per-client),
 * IP allowlist, rate limiting, foreground service + actionable notifications,
 * SSE real-time events, and human-in-the-loop approval execution.
 */
class McpEdgeController(
    private val context: Context,
    private val getDeviceProfile: () -> DeviceProfile?,
    private val getSystemStatus: () -> SystemStatus,
    private val getTuningPlan: () -> AdaptiveTuningPlan?,
    private val getTasks: () -> List<IdempotentTaskEntity>,
    private val getOptimizations: () -> List<TabS9OptimizationEntity>,
    private val onSetTuningMode: (TuningMode) -> Unit,
    private val onExecuteTask: suspend (IdempotentTaskEntity) -> ExecutionResult,
    private val onToggleOptimization: suspend (TabS9OptimizationEntity) -> ExecutionResult,
    private val onDispatchTermux: (String, Boolean) -> Unit,
    private val onRunRawShell: suspend (String) -> ExecutionResult,
    private val getMagiskModules: suspend () -> List<com.example.root.MagiskModuleInfo> = { emptyList() },
    private val getMagiskDenyList: suspend () -> List<com.example.root.MagiskDenyListEntry> = { emptyList() },
    private val onAddDenyList: suspend (String, String) -> Result<String> = { _, _ -> Result.failure(IllegalStateException("Unavailable")) },
    private val onToggleMagiskModule: suspend (String, Boolean) -> Boolean = { _, _ -> false },
    private val onReadResetProp: suspend (String) -> Result<String> = { Result.failure(IllegalStateException("Unavailable")) },
    private val getIntegrityChecks: () -> List<com.example.root.IntegrityCheckItem> = { emptyList() },
    private val getRecentTelemetry: () -> List<com.example.device.TelemetrySample> = { emptyList() }
) : McpToolExecutor {

    private val prefs = McpPreferences(context)
    private val engine = McpServerEngine(this)
    private val mdnsAdvertiser = McpMdnsAdvertiser(context)

    private val _config = MutableStateFlow(prefs.loadConfig())
    val config: StateFlow<McpServerConfig> = _config.asStateFlow()

    val serverState: StateFlow<McpServerState> = engine.state
    val isMdnsAdvertising: Boolean get() = mdnsAdvertiser.isAdvertising

    private val _approvals = MutableStateFlow<List<McpApprovalRequest>>(emptyList())
    val approvals: StateFlow<List<McpApprovalRequest>> = _approvals.asStateFlow()

    private val _auditLog = MutableStateFlow(prefs.loadAuditLog())
    val auditLog: StateFlow<List<McpAuditEntry>> = _auditLog.asStateFlow()

    private val _auditVerification = MutableStateFlow(AuditHashChain.verify(_auditLog.value))
    val auditVerification: StateFlow<AuditChainVerification> = _auditVerification.asStateFlow()

    init {
        McpServiceHolder.controller = this
        if (_config.value.autoStart) {
            startServerInternal(_config.value)
        }
    }

    fun toggleServer(): String {
        return if (serverState.value.isRunning) {
            stopServer()
            "MCP Hub server stopped."
        } else {
            startServerInternal(_config.value)
            if (serverState.value.isRunning) {
                "MCP Hub server listening on ${serverState.value.activeEndpoint}."
            } else {
                serverState.value.lastError ?: "Failed to start MCP Hub server."
            }
        }
    }

    fun stopServer() {
        mdnsAdvertiser.stopAdvertising()
        engine.stop()
        McpForegroundService.stop(context)
        com.example.system.DiagnosticsRingBuffer.record("MCP", "Server stopped")
    }

    private fun startServerInternal(cfg: McpServerConfig) {
        engine.start(cfg)
        if (engine.state.value.isRunning) {
            if (cfg.foregroundServiceEnabled) {
                McpForegroundService.start(context, engine.state.value.activeEndpoint)
            }
            if (cfg.allowLan) {
                mdnsAdvertiser.startAdvertising("Android-Root--Runixlabs-MCP", engine.state.value.port)
            } else {
                mdnsAdvertiser.stopAdvertising()
            }
            com.example.system.DiagnosticsRingBuffer.record(
                "MCP",
                "Started on ${engine.state.value.activeEndpoint} (lan=${cfg.allowLan})"
            )
        }
    }

    fun publishEvent(eventName: String, payload: JSONObject) {
        engine.publishEvent(eventName, payload)
    }

    fun publishProgress(operationId: String, phase: String, progress: Float, message: String) {
        engine.publishProgress(operationId, phase, progress, message)
    }

    fun updatePort(port: Int) {
        val safe = port.coerceIn(1024, 65535)
        saveAndRestartIfRunning(_config.value.copy(port = safe))
    }

    fun toggleAllowLan(allowLan: Boolean) {
        saveAndRestartIfRunning(_config.value.copy(allowLan = allowLan))
    }

    fun toggleAutoStart(autoStart: Boolean) {
        saveConfigOnly(_config.value.copy(autoStart = autoStart))
    }

    fun toggleForegroundService(enabled: Boolean) {
        val next = _config.value.copy(foregroundServiceEnabled = enabled)
        saveConfigOnly(next)
        if (serverState.value.isRunning) {
            if (enabled) McpForegroundService.start(context, serverState.value.activeEndpoint)
            else McpForegroundService.stop(context)
        }
    }

    fun toggleExternalIntents(enabled: Boolean) {
        saveConfigOnly(_config.value.copy(allowExternalIntents = enabled))
        recordAudit(
            "intent_api",
            if (enabled) "ENABLED" else "DISABLED",
            true,
            if (enabled) "Tasker/Intent API enabled (token required)" else "Tasker/Intent API locked"
        )
    }

    fun toggleRequireHmacSigning(enabled: Boolean) {
        saveConfigOnly(_config.value.copy(requireHmacSigning = enabled))
        recordAudit(
            "auth",
            if (enabled) "HMAC_REQUIRED" else "HMAC_OPTIONAL",
            true,
            if (enabled) "Enforced HMAC-SHA256 request signatures (X-MCP-Signature)" else "HMAC signing set to optional"
        )
    }

    fun toggleRequireDeviceAuthForApprovals(enabled: Boolean) {
        saveConfigOnly(_config.value.copy(requireDeviceAuthForApprovals = enabled))
        recordAudit(
            "auth",
            if (enabled) "AUTH_GATE_ON" else "AUTH_GATE_OFF",
            true,
            if (enabled) "Enabled system PIN/biometric gate for privileged approvals" else "Disabled system auth gate"
        )
    }

    fun updateAllowedClientIps(rawCsv: String) {
        val list = rawCsv.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        saveConfigOnly(_config.value.copy(allowedClientIps = list))
        recordAudit("network", "ALLOWLIST_UPDATED", true, if (list.isEmpty()) "All IPs allowed" else "Allowlist: ${list.joinToString(", ")}")
    }

    fun updateRateLimit(limitPerMin: Int) {
        val safe = limitPerMin.coerceIn(5, 600)
        saveConfigOnly(_config.value.copy(rateLimitPerMinute = safe))
    }

    fun rotateToken(): String {
        val newToken = prefs.rotateToken()
        _config.value = _config.value.copy(bearerToken = newToken)
        recordAudit("auth", "TOKEN_ROTATED", true, "Generated new 256-bit Keystore-encrypted Bearer token")
        return "MCP Bearer token rotated. Update your hub's SHIZUKU_EDGE_MCP_TOKEN."
    }

    fun addClientToken(
        label: String,
        allowedTools: Set<String> = emptySet(),
        ttlHours: Int? = null
    ): McpClientToken {
        val cleanLabel = label.trim().ifBlank { "Hub Client" }.take(40)
        val expiresAt = ttlHours?.takeIf { it > 0 }?.let { System.currentTimeMillis() + it * 3_600_000L }
        val created = McpClientToken(
            id = UUID.randomUUID().toString(),
            label = cleanLabel,
            token = McpPreferences.generateSecureToken(),
            createdAtMs = System.currentTimeMillis(),
            allowedTools = allowedTools.filter { McpToolCatalog.findByName(it) != null }.toSet(),
            expiresAtMs = expiresAt
        )
        val next = _config.value.copy(clientTokens = listOf(created) + _config.value.clientTokens.take(11))
        saveConfigOnly(next)
        val scopeNote = if (created.allowedTools.isEmpty()) "all tools" else "${created.allowedTools.size} tool(s)"
        val ttlNote = if (ttlHours != null && ttlHours > 0) "TTL ${ttlHours}h" else "no expiry"
        recordAudit("auth", "CLIENT_TOKEN_ADDED", true, "Issued token for '$cleanLabel' ($scopeNote, $ttlNote)")
        return created
    }

    fun revokeClientToken(clientId: String) {
        val removed = _config.value.clientTokens.firstOrNull { it.id == clientId } ?: return
        val next = _config.value.copy(clientTokens = _config.value.clientTokens.filterNot { it.id == clientId })
        saveConfigOnly(next)
        recordAudit("auth", "CLIENT_TOKEN_REVOKED", true, "Revoked token for '${removed.label}'")
    }

    fun setToolPolicy(toolName: String, policy: McpAuthPolicy) {
        if (McpToolCatalog.findByName(toolName) == null) return
        val updatedPolicies = _config.value.toolPolicies.toMutableMap()
        updatedPolicies[toolName] = policy
        saveConfigOnly(_config.value.copy(toolPolicies = updatedPolicies))
        recordAudit(toolName, "POLICY_UPDATED", true, "Set policy to ${policy.label}")
    }

    suspend fun approveRequest(requestId: String): String {
        val req = _approvals.value.firstOrNull { it.id == requestId }
            ?: return "Approval request not found."
        if (req.status != McpApprovalStatus.PENDING) return "Request already resolved."
        if (req.isExpired) {
            updateApproval(requestId, McpApprovalStatus.EXPIRED, "Expired before approval.")
            McpForegroundService.dismissApprovalNotification(context, requestId)
            return "Request expired before approval."
        }

        val args = runCatching { JSONObject(req.argumentsJson) }.getOrDefault(JSONObject())
        val exec = executeAuthorizedTool(req.toolName, args)
        updateApproval(requestId, McpApprovalStatus.APPROVED, exec.summary)
        McpForegroundService.dismissApprovalNotification(context, requestId)
        recordAudit(req.toolName, "USER_APPROVED", exec.ok, exec.summary)
        publishEvent(
            "edge/approvalResolved",
            JSONObject()
                .put("requestId", requestId)
                .put("status", McpApprovalStatus.APPROVED.name)
                .put("ok", exec.ok)
                .put("summary", exec.summary)
        )
        return "Approved '${req.toolTitle}': ${exec.summary}"
    }

    fun denyRequest(requestId: String): String {
        val req = _approvals.value.firstOrNull { it.id == requestId }
            ?: return "Approval request not found."
        updateApproval(requestId, McpApprovalStatus.DENIED, "Denied by user.")
        McpForegroundService.dismissApprovalNotification(context, requestId)
        recordAudit(req.toolName, "USER_DENIED", false, "Request ${req.id.take(8)} denied by user")
        publishEvent(
            "edge/approvalResolved",
            JSONObject()
                .put("requestId", requestId)
                .put("status", McpApprovalStatus.DENIED.name)
                .put("ok", false)
        )
        return "Denied '${req.toolTitle}'."
    }

    fun clearAuditLog() {
        _auditLog.value = emptyList()
        prefs.saveAuditLog(emptyList())
        _auditVerification.value = AuditHashChain.verify(emptyList())
    }

    fun verifyAuditChain(): AuditChainVerification {
        val result = AuditHashChain.verify(_auditLog.value)
        _auditVerification.value = result
        return result
    }

    fun shutdown() {
        stopServer()
        if (McpServiceHolder.controller === this) {
            McpServiceHolder.controller = null
        }
    }

    override fun currentConfig(): McpServerConfig = _config.value

    override fun findApprovalRequest(requestId: String): McpApprovalRequest? =
        _approvals.value.firstOrNull { it.id == requestId }

    override fun queueApprovalRequest(spec: McpToolSpec, arguments: JSONObject): McpApprovalRequest {
        val now = System.currentTimeMillis()
        val req = McpApprovalRequest(
            id = UUID.randomUUID().toString(),
            toolName = spec.name,
            toolTitle = spec.title,
            argumentsJson = arguments.toString(2),
            summary = "${spec.title} requested by MCP hub",
            createdAtMs = now,
            expiresAtMs = now + APPROVAL_TTL_MS
        )
        _approvals.value = listOf(req) + _approvals.value.take(29)
        McpForegroundService.postApprovalNotification(context, req)
        return req
    }

    override fun recordAudit(toolName: String, decision: String, ok: Boolean, details: String) {
        val raw = McpAuditEntry(
            id = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            toolName = toolName,
            decision = decision,
            ok = ok,
            details = details.take(280)
        )
        val sealed = AuditHashChain.sealEntry(raw, _auditLog.value)
        val next = (listOf(sealed) + _auditLog.value).take(80)
        _auditLog.value = next
        prefs.saveAuditLog(next)
        _auditVerification.value = AuditHashChain.verify(next)
    }

    override suspend fun readResource(uri: String): JSONObject? {
        return when (uri) {
            McpResourcePromptCatalog.URI_DEVICE_PROFILE -> {
                val p = getDeviceProfile()
                JSONObject()
                    .put("model", p?.displayName ?: "unknown")
                    .put("ramTotalMb", p?.memory?.totalRamMb ?: 0)
                    .put("ramAvailableMb", p?.memory?.availableRamMb ?: 0)
                    .put("refreshRateHz", p?.display?.currentRefreshRateHz?.toDouble() ?: 60.0)
                    .put("batteryPercent", p?.thermalPower?.batteryPercent ?: 0)
                    .put("thermalStatus", p?.thermalPower?.thermalStatusLabel ?: "unknown")
                    .put("planMode", getTuningPlan()?.activeMode?.name ?: "AUTO")
            }
            McpResourcePromptCatalog.URI_SYSTEM_STATUS -> {
                val st = getSystemStatus()
                val ms = st.magiskStatus
                JSONObject()
                    .put("shizukuRunning", st.isShizukuRunning)
                    .put("termuxInstalled", st.isTermuxInstalled)
                    .put("dexActive", st.isSamsungDeXActive)
                    .put("rootManager", ms.managerName)
                    .put("rootGranted", ms.isRootGranted)
                    .put("zygiskEnabled", ms.isZygiskEnabled)
                    .put("denyListEnforced", ms.isDenyListEnforced)
                    .put("hmacRequired", _config.value.requireHmacSigning)
                    .put("authGateEnabled", _config.value.requireDeviceAuthForApprovals)
            }
            McpResourcePromptCatalog.URI_MAGISK_MODULES -> {
                val arr = JSONArray()
                getMagiskModules().forEach { m ->
                    arr.put(
                        JSONObject()
                            .put("id", m.id)
                            .put("name", m.name)
                            .put("version", m.version)
                            .put("isEnabled", m.isEnabled)
                            .put("hasZygisk", m.hasZygisk)
                    )
                }
                JSONObject().put("modules", arr)
            }
            McpResourcePromptCatalog.URI_MAGISK_INTEGRITY -> {
                val arr = JSONArray()
                getIntegrityChecks().forEach { c ->
                    arr.put(JSONObject().put("key", c.key).put("label", c.label).put("value", c.value).put("level", c.level.name))
                }
                JSONObject().put("checks", arr)
            }
            McpResourcePromptCatalog.URI_TELEMETRY_RECENT -> {
                val arr = JSONArray()
                getRecentTelemetry().takeLast(20).forEach { s ->
                    arr.put(
                        JSONObject()
                            .put("timestampMs", s.timestampMs)
                            .put("ramUsedPercent", s.ramUsedPercent)
                            .put("batteryPercent", s.batteryPercent)
                            .put("batteryTempC", s.batteryTempCelsius.toDouble())
                            .put("peakCpuMhz", s.peakCurrentCpuMhz)
                    )
                }
                JSONObject().put("samples", arr)
            }
            McpResourcePromptCatalog.URI_AUDIT_LATEST -> {
                val v = AuditHashChain.verify(_auditLog.value)
                val arr = JSONArray()
                _auditLog.value.take(20).forEach { e ->
                    arr.put(
                        JSONObject()
                            .put("id", e.id)
                            .put("tool", e.toolName)
                            .put("decision", e.decision)
                            .put("ok", e.ok)
                            .put("hashPrefix", e.entryHash.take(12))
                    )
                }
                JSONObject()
                    .put("chainValid", v.isValid)
                    .put("chainReason", v.reason)
                    .put("entries", arr)
            }
            else -> null
        }
    }

    override suspend fun executeAuthorizedTool(
        toolName: String,
        arguments: JSONObject
    ): McpToolExecutionResult {
        return when (toolName) {
            McpToolCatalog.TOOL_GET_DEVICE_PROFILE -> {
                val p = getDeviceProfile()
                val plan = getTuningPlan()
                if (p == null) {
                    McpToolExecutionResult(false, JSONObject().put("error", "Device profile not ready"), "Profile unavailable")
                } else {
                    val json = JSONObject()
                        .put("device", p.displayName)
                        .put("oem", p.oemProfile.displayName)
                        .put("androidVersion", p.androidVersion)
                        .put("sdkInt", p.sdkInt)
                        .put("soc", p.cpu.socLabel)
                        .put("abi", p.cpu.abi)
                        .put("cores", p.cpu.totalCores)
                        .put("ramUsedPercent", p.memory.usedRamPercent)
                        .put("ramAvailableMb", p.memory.availableRamMb)
                        .put("batteryPercent", p.thermalPower.batteryPercent)
                        .put("batteryTempC", p.thermalPower.batteryTempCelsius)
                        .put("desktopMode", p.display.desktopMode.displayName)
                        .put("tuningProfile", plan?.profileName ?: "Auto")
                        .put("affinityMask", plan?.cpuAffinityMask ?: "")
                    McpToolExecutionResult(true, json, "Read profile for ${p.displayName}")
                }
            }

            McpToolCatalog.TOOL_GET_SYSTEM_STATUS -> {
                val s = getSystemStatus()
                val json = JSONObject()
                    .put("activeBackend", s.activeExecutionBackend)
                    .put("shizukuRunning", s.isShizukuRunning)
                    .put("shizukuGranted", s.isShizukuPermissionGranted)
                    .put("magiskRootGranted", s.magiskStatus.isRootGranted)
                    .put("rootManager", s.magiskStatus.managerName)
                    .put("termuxInstalled", s.isTermuxInstalled)
                    .put("samsungDeXActive", s.isSamsungDeXActive)
                McpToolExecutionResult(true, json, "Backend: ${s.activeExecutionBackend}")
            }

            McpToolCatalog.TOOL_LIST_TASKS -> {
                val arr = JSONArray()
                val list = getTasks()
                list.forEach { t ->
                    arr.put(
                        JSONObject()
                            .put("idempotencyKey", t.idempotencyKey)
                            .put("title", t.title)
                            .put("status", t.status)
                            .put("executionCount", t.executionCount)
                            .put("sha256", t.sha256Hash)
                    )
                }
                McpToolExecutionResult(true, JSONObject().put("tasks", arr), "Listed ${list.size} task(s)")
            }

            McpToolCatalog.TOOL_LIST_OPTIMIZATIONS -> {
                val arr = JSONArray()
                val list = getOptimizations()
                list.forEach { o ->
                    arr.put(
                        JSONObject()
                            .put("key", o.key)
                            .put("title", o.title)
                            .put("category", o.category)
                            .put("isApplied", o.isApplied)
                    )
                }
                McpToolExecutionResult(true, JSONObject().put("optimizations", arr), "Listed ${list.size} optimization(s)")
            }

            McpToolCatalog.TOOL_SET_TUNING_MODE -> {
                val modeStr = arguments.optString("mode", "").trim().uppercase()
                val mode = runCatching { TuningMode.valueOf(modeStr) }.getOrNull()
                    ?: return McpToolExecutionResult(false, JSONObject().put("error", "Invalid mode: $modeStr"), "Invalid tuning mode")
                onSetTuningMode(mode)
                McpToolExecutionResult(true, JSONObject().put("appliedMode", mode.name), "Set tuning mode to ${mode.displayName}")
            }

            McpToolCatalog.TOOL_RUN_TASK -> {
                val key = arguments.optString("idempotencyKey", "").trim()
                val task = getTasks().firstOrNull { it.idempotencyKey == key }
                    ?: return McpToolExecutionResult(false, JSONObject().put("error", "Unknown idempotencyKey: $key"), "Task not found")
                val res = onExecuteTask(task)
                val json = JSONObject()
                    .put("idempotencyKey", key)
                    .put("exitCode", res.exitCode)
                    .put("executionMode", res.executionMode)
                    .put("stdout", res.stdout.take(1500))
                    .put("stderr", res.stderr.take(500))
                McpToolExecutionResult(res.exitCode == 0, json, "Task '$key' exited ${res.exitCode}")
            }

            McpToolCatalog.TOOL_TOGGLE_OPTIMIZATION -> {
                val key = arguments.optString("key", "").trim()
                val opt = getOptimizations().firstOrNull { it.key == key }
                    ?: return McpToolExecutionResult(false, JSONObject().put("error", "Unknown optimization key: $key"), "Optimization not found")
                val res = onToggleOptimization(opt)
                val json = JSONObject()
                    .put("key", key)
                    .put("exitCode", res.exitCode)
                    .put("executionMode", res.executionMode)
                    .put("stdout", res.stdout.take(800))
                McpToolExecutionResult(res.exitCode == 0, json, "Toggled '$key' (exit ${res.exitCode})")
            }

            McpToolCatalog.TOOL_DISPATCH_TERMUX -> {
                val script = arguments.optString("script", "")
                val background = arguments.optBoolean("background", false)
                if (script.isBlank()) {
                    return McpToolExecutionResult(false, JSONObject().put("error", "script cannot be blank"), "Blank script")
                }
                onDispatchTermux(script, background)
                McpToolExecutionResult(true, JSONObject().put("dispatched", true).put("background", background), "Dispatched script to Termux")
            }

            McpToolCatalog.TOOL_RUN_SHELL -> {
                val cmd = arguments.optString("command", "")
                if (cmd.isBlank()) {
                    return McpToolExecutionResult(false, JSONObject().put("error", "command cannot be blank"), "Blank command")
                }
                val res = onRunRawShell(cmd)
                val json = JSONObject()
                    .put("exitCode", res.exitCode)
                    .put("executionMode", res.executionMode)
                    .put("stdout", res.stdout.take(1500))
                    .put("stderr", res.stderr.take(500))
                McpToolExecutionResult(res.exitCode == 0, json, "Shell exited ${res.exitCode} via ${res.executionMode}")
            }

            McpToolCatalog.TOOL_MAGISK_STATUS -> {
                val ms = getSystemStatus().magiskStatus
                val json = JSONObject()
                    .put("manager", ms.managerName)
                    .put("isRootGranted", ms.isRootGranted)
                    .put("magiskVersion", ms.magiskVersion)
                    .put("targetBootPartition", ms.targetBootPartition)
                    .put("abSlotSuffix", ms.abSlotSuffix)
                    .put("isBootloaderUnlocked", ms.isBootloaderUnlocked)
                    .put("verifiedBootState", ms.verifiedBootState)
                    .put("selinuxMode", ms.selinuxMode)
                    .put("isZygiskEnabled", ms.isZygiskEnabled)
                    .put("isDenyListEnforced", ms.isDenyListEnforced)
                    .put("denyListCount", ms.denyListCount)
                    .put("moduleCount", ms.moduleCount)
                McpToolExecutionResult(true, json, "Magisk: ${ms.rootStateLabel}")
            }

            McpToolCatalog.TOOL_MAGISK_LIST_MODULES -> {
                val list = getMagiskModules()
                val arr = JSONArray()
                list.forEach { m ->
                    arr.put(
                        JSONObject()
                            .put("id", m.id)
                            .put("name", m.name)
                            .put("version", m.version)
                            .put("isEnabled", m.isEnabled)
                            .put("isPendingRemove", m.isPendingRemove)
                            .put("hasZygisk", m.hasZygisk)
                    )
                }
                McpToolExecutionResult(true, JSONObject().put("modules", arr), "Listed ${list.size} module(s)")
            }

            McpToolCatalog.TOOL_MAGISK_LIST_DENYLIST -> {
                val list = getMagiskDenyList()
                val arr = JSONArray()
                list.forEach { entry ->
                    arr.put(JSONObject().put("packageName", entry.packageName).put("processName", entry.processName))
                }
                McpToolExecutionResult(true, JSONObject().put("denyList", arr), "Listed ${list.size} DenyList entry(ies)")
            }

            McpToolCatalog.TOOL_MAGISK_GET_PROP -> {
                val propName = arguments.optString("propName", "").trim()
                val res = onReadResetProp(propName)
                res.fold(
                    onSuccess = { v ->
                        McpToolExecutionResult(
                            true,
                            JSONObject().put("propName", propName).put("value", v),
                            "$propName=$v"
                        )
                    },
                    onFailure = { e ->
                        McpToolExecutionResult(
                            false,
                            JSONObject().put("error", e.message ?: "Property read failed"),
                            "Failed reading $propName"
                        )
                    }
                )
            }

            McpToolCatalog.TOOL_MAGISK_DENYLIST_ADD -> {
                val pkg = arguments.optString("packageName", "").trim()
                val proc = arguments.optString("processName", "").trim()
                val res = onAddDenyList(pkg, proc)
                res.fold(
                    onSuccess = { msg -> McpToolExecutionResult(true, JSONObject().put("message", msg), msg) },
                    onFailure = { e -> McpToolExecutionResult(false, JSONObject().put("error", e.message ?: "Failed"), e.message ?: "Failed") }
                )
            }

            McpToolCatalog.TOOL_MAGISK_TOGGLE_MODULE -> {
                val moduleId = arguments.optString("moduleId", "").trim()
                val enable = arguments.optBoolean("enable", true)
                val ok = onToggleMagiskModule(moduleId, enable)
                val json = JSONObject().put("moduleId", moduleId).put("enabled", enable).put("ok", ok)
                McpToolExecutionResult(
                    ok,
                    json,
                    if (ok) "${if (enable) "Enabled" else "Disabled"} module '$moduleId'" else "Failed toggling '$moduleId'"
                )
            }

            else -> McpToolExecutionResult(false, JSONObject().put("error", "Unsupported tool: $toolName"), "Unsupported tool")
        }
    }

    private fun saveConfigOnly(next: McpServerConfig) {
        _config.value = next
        prefs.saveConfig(next)
    }

    private fun saveAndRestartIfRunning(next: McpServerConfig) {
        _config.value = next
        prefs.saveConfig(next)
        if (serverState.value.isRunning) {
            startServerInternal(next)
        }
    }

    private fun updateApproval(id: String, status: McpApprovalStatus, summary: String) {
        _approvals.value = _approvals.value.map {
            if (it.id == id) it.copy(status = status, resultSummary = summary) else it
        }
    }

    companion object {
        private const val APPROVAL_TTL_MS = 5 * 60 * 1000L
    }
}
