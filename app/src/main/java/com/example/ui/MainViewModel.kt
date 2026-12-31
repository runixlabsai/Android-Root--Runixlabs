package com.example.ui

import android.app.Application
import android.net.Uri
import android.os.Build
import java.io.File
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AndroidRootRunixlabsApp
import com.example.data.export.BundleExporter
import com.example.data.export.BundleRestoreDiff
import com.example.data.export.BundleRestoreDiffSummary
import com.example.data.export.EncryptedBundleCodec
import com.example.data.local.AppDatabase
import com.example.data.local.IdempotentTaskEntity
import com.example.data.local.LlamaBenchmarkEntity
import com.example.data.local.RunitDaemonEntity
import com.example.data.local.SavedDeviceProfileEntity
import com.example.data.local.TabS9OptimizationEntity
import com.example.data.local.TaskStatus
import com.example.data.repository.OrchestratorRepository
import com.example.device.AdaptiveConfigEngine
import com.example.device.AdaptivePreferences
import com.example.device.AdaptiveTuningPlan
import com.example.device.DeviceDetector
import com.example.device.DeviceProfile
import com.example.device.ProfileAutomationRules
import com.example.device.TelemetryHistoryStore
import com.example.device.TelemetrySample
import com.example.device.TuningMode
import com.example.device.resolveAutomatedMode
import com.example.edge.BenchmarkAutoTuner
import com.example.edge.BenchmarkRecommendation
import com.example.edge.LlamaModelHub
import com.example.edge.LocalGgufFile
import com.example.edge.LocalLlamaClient
import com.example.edge.RecommendedGgufModel
import com.example.edge.ThermalTrendInsight
import com.example.mcp.AuditChainVerification
import com.example.mcp.McpApprovalRequest
import com.example.mcp.McpAuditEntry
import com.example.mcp.McpAuthPolicy
import com.example.mcp.McpClientToken
import com.example.mcp.McpEdgeController
import com.example.mcp.McpServerConfig
import com.example.mcp.McpServerState
import com.example.mcp.McpServiceHolder
import com.example.mcp.McpTlsHelper
import com.example.mcp.SecureTokenStore
import com.example.root.DriftWatchdog
import com.example.root.IntegrityCheckItem
import com.example.root.MagiskDenyListEntry
import com.example.root.MagiskModuleInfo
import com.example.root.MagiskModuleManager
import com.example.root.MagiskRootGuide
import com.example.root.MagiskSafetyGuard
import com.example.root.ModuleConflict
import com.example.root.ModuleSnapshot
import com.example.root.ModuleZipInspection
import com.example.root.ModuleZipInspector
import com.example.root.RebootTarget
import com.example.root.SystemDriftReport
import com.example.system.RedactedDiagnosticsExporter
import com.example.shizuku.AdbMdnsDiscovery
import com.example.shizuku.ExecutionResult
import com.example.shizuku.ScriptTemplates
import com.example.shizuku.ShellStreamEvent
import com.example.shizuku.ShizukuAuthOutcome
import com.example.shizuku.ShizukuBridge
import com.example.shizuku.ShizukuWatchdog
import com.example.shizuku.StreamingShellRunner
import com.example.shizuku.SystemStatus
import com.example.shizuku.WatchdogStatus
import com.example.shizuku.WirelessAdbDiscoveryState
import com.example.system.DiagnosticsRingBuffer
import com.example.system.EdgeJobScheduler
import com.example.system.EdgeStatusWidgetProvider
import com.example.system.ScheduledMaintenanceConfig
import com.example.termux.DaemonHealthSnapshot
import com.example.termux.TermuxBridge
import com.example.termux.TermuxDispatchResult
import com.example.workflow.PipelineRunState
import com.example.workflow.RecipeActionType
import com.example.workflow.RecipeTrigger
import com.example.workflow.TriggerRecipe
import com.example.workflow.TriggerRecipeCodec
import com.example.workflow.WorkflowPipeline
import com.example.workflow.WorkflowPipelineCodec
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(FlowPreview::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContainer = (application as? AndroidRootRunixlabsApp)?.container
    private val db = appContainer?.database ?: AppDatabase.getDatabase(application)
    private val llamaBenchmarkDao = db.llamaBenchmarkDao()
    private val savedDeviceProfileDao = db.savedDeviceProfileDao()
    private val deviceDetector = DeviceDetector(application)
    private val adaptivePrefs = appContainer?.adaptivePreferences ?: AdaptivePreferences(application)
    val bridge = appContainer?.shizukuBridge ?: ShizukuBridge(application, deviceDetector)

    private val termuxBridge = appContainer?.termuxBridge ?: TermuxBridge(application, bridge)
    private val mdnsDiscovery = AdbMdnsDiscovery(application)
    private val magiskModuleManager = appContainer?.magiskModuleManager ?: MagiskModuleManager()
    private val shizukuWatchdog = ShizukuWatchdog(application, bridge.magiskBridge)
    private val telemetryStore = TelemetryHistoryStore(maxSamples = 40)

    private val repository = appContainer?.repository ?: OrchestratorRepository(
        taskDao = db.taskDao(),
        daemonDao = db.daemonDao(),
        optimizationDao = db.optimizationDao(),
        shizukuBridge = bridge
    )

    private val _systemStatus = MutableStateFlow(
        SystemStatus(
            isShizukuInstalled = false,
            isShizukuRunning = false,
            isTermuxInstalled = false,
            isTermuxBootInstalled = false,
            isTermuxApiInstalled = false,
            isSamsungDeXActive = false,
            cpuModel = Build.HARDWARE.orEmpty().ifBlank { "Scanning…" },
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a",
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        )
    )
    val systemStatus: StateFlow<SystemStatus> = _systemStatus.asStateFlow()

    private val _deviceProfile = MutableStateFlow<DeviceProfile?>(null)
    val deviceProfile: StateFlow<DeviceProfile?> = _deviceProfile.asStateFlow()

    private val _tuningMode = MutableStateFlow(adaptivePrefs.getTuningMode())
    val tuningMode: StateFlow<TuningMode> = _tuningMode.asStateFlow()

    private val _automationRules = MutableStateFlow(adaptivePrefs.getAutomationRules())
    val automationRules: StateFlow<ProfileAutomationRules> = _automationRules.asStateFlow()

    private val _activeRuleNotice = MutableStateFlow<String?>(null)
    val activeRuleNotice: StateFlow<String?> = _activeRuleNotice.asStateFlow()

    private val _tuningPlan = MutableStateFlow<AdaptiveTuningPlan?>(null)
    val tuningPlan: StateFlow<AdaptiveTuningPlan?> = _tuningPlan.asStateFlow()

    private val _telemetryHistory = MutableStateFlow<List<TelemetrySample>>(emptyList())
    val telemetryHistory: StateFlow<List<TelemetrySample>> = _telemetryHistory.asStateFlow()

    private val _daemonHealth = MutableStateFlow<Map<String, DaemonHealthSnapshot>>(emptyMap())
    val daemonHealth: StateFlow<Map<String, DaemonHealthSnapshot>> = _daemonHealth.asStateFlow()

    private val _magiskModules = MutableStateFlow<List<MagiskModuleInfo>>(emptyList())
    val magiskModules: StateFlow<List<MagiskModuleInfo>> = _magiskModules.asStateFlow()

    private val _isLoadingModules = MutableStateFlow(false)
    val isLoadingModules: StateFlow<Boolean> = _isLoadingModules.asStateFlow()

    val mdnsState: StateFlow<WirelessAdbDiscoveryState> = mdnsDiscovery.state

    private val _recommendedModels = MutableStateFlow<List<RecommendedGgufModel>>(emptyList())
    val recommendedModels: StateFlow<List<RecommendedGgufModel>> = _recommendedModels.asStateFlow()

    private val _localModels = MutableStateFlow<List<LocalGgufFile>>(emptyList())
    val localModels: StateFlow<List<LocalGgufFile>> = _localModels.asStateFlow()

    private val _isScanningModels = MutableStateFlow(false)
    val isScanningModels: StateFlow<Boolean> = _isScanningModels.asStateFlow()

    private val _hasGovernorSnapshot = MutableStateFlow(adaptivePrefs.getGovernorSnapshot() != null)
    val hasGovernorSnapshot: StateFlow<Boolean> = _hasGovernorSnapshot.asStateFlow()

    private val _dryRunTask = MutableStateFlow<IdempotentTaskEntity?>(null)
    val dryRunTask: StateFlow<IdempotentTaskEntity?> = _dryRunTask.asStateFlow()

    val tasks: StateFlow<List<IdempotentTaskEntity>> = repository.tasks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val daemons: StateFlow<List<RunitDaemonEntity>> = repository.daemons
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val optimizations: StateFlow<List<TabS9OptimizationEntity>> = repository.optimizations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val benchmarks: StateFlow<List<LlamaBenchmarkEntity>> = llamaBenchmarkDao.getAllBenchmarks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedProfiles: StateFlow<List<SavedDeviceProfileEntity>> = savedDeviceProfileDao.getAllProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val watchdogStatus: StateFlow<WatchdogStatus> = shizukuWatchdog.status

    private val _pipelines = MutableStateFlow(loadInitialPipelines())
    val pipelines: StateFlow<List<WorkflowPipeline>> = _pipelines.asStateFlow()

    private val _pipelineRunState = MutableStateFlow(PipelineRunState())
    val pipelineRunState: StateFlow<PipelineRunState> = _pipelineRunState.asStateFlow()

    private val _daemonLogLines = MutableStateFlow<List<String>>(emptyList())
    val daemonLogLines: StateFlow<List<String>> = _daemonLogLines.asStateFlow()

    private val _isLoadingDaemonLogs = MutableStateFlow(false)
    val isLoadingDaemonLogs: StateFlow<Boolean> = _isLoadingDaemonLogs.asStateFlow()

    private val _requestedTabIndex = MutableStateFlow<Int?>(null)
    val requestedTabIndex: StateFlow<Int?> = _requestedTabIndex.asStateFlow()

    private val _requestedMoreSegment = MutableStateFlow<Int?>(null)
    val requestedMoreSegment: StateFlow<Int?> = _requestedMoreSegment.asStateFlow()

    private val _magiskDenyList = MutableStateFlow<List<MagiskDenyListEntry>>(emptyList())
    val magiskDenyList: StateFlow<List<MagiskDenyListEntry>> = _magiskDenyList.asStateFlow()

    private val _checkedRootSteps = MutableStateFlow(adaptivePrefs.getCheckedRootSteps())
    val checkedRootSteps: StateFlow<Set<String>> = _checkedRootSteps.asStateFlow()

    private val _magiskDbOutput = MutableStateFlow<List<String>>(emptyList())
    val magiskDbOutput: StateFlow<List<String>> = _magiskDbOutput.asStateFlow()

    private val _resetPropResult = MutableStateFlow<String?>(null)
    val resetPropResult: StateFlow<String?> = _resetPropResult.asStateFlow()

    private val _moduleInstallLog = MutableStateFlow<String?>(null)
    val moduleInstallLog: StateFlow<String?> = _moduleInstallLog.asStateFlow()

    private val _isInstallingModule = MutableStateFlow(false)
    val isInstallingModule: StateFlow<Boolean> = _isInstallingModule.asStateFlow()

    private val _moduleSnapshots = MutableStateFlow(
        MagiskSafetyGuard.decodeSnapshotList(adaptivePrefs.getModuleSnapshotsJson())
    )
    val moduleSnapshots: StateFlow<List<ModuleSnapshot>> = _moduleSnapshots.asStateFlow()

    private val _isBootloopGuardInstalled = MutableStateFlow(false)
    val isBootloopGuardInstalled: StateFlow<Boolean> = _isBootloopGuardInstalled.asStateFlow()

    private val _installedPackages = MutableStateFlow<List<String>>(emptyList())
    val installedPackages: StateFlow<List<String>> = _installedPackages.asStateFlow()

    private val _integrityChecks = MutableStateFlow<List<IntegrityCheckItem>>(
        bridge.magiskBridge.readIntegrityChecks()
    )
    val integrityChecks: StateFlow<List<IntegrityCheckItem>> = _integrityChecks.asStateFlow()

    private val _partitionBackupResult = MutableStateFlow<String?>(null)
    val partitionBackupResult: StateFlow<String?> = _partitionBackupResult.asStateFlow()

    private val _magiskLogLines = MutableStateFlow<List<String>>(emptyList())
    val magiskLogLines: StateFlow<List<String>> = _magiskLogLines.asStateFlow()

    private val _avcLogLines = MutableStateFlow<List<String>>(emptyList())
    val avcLogLines: StateFlow<List<String>> = _avcLogLines.asStateFlow()

    private val _dynamicColorEnabled = MutableStateFlow(adaptivePrefs.getDynamicColorEnabled())
    val dynamicColorEnabled: StateFlow<Boolean> = _dynamicColorEnabled.asStateFlow()

    private val _isShellStreaming = MutableStateFlow(false)
    val isShellStreaming: StateFlow<Boolean> = _isShellStreaming.asStateFlow()

    private var streamingShellJob: Job? = null

    private val _triggerRecipes = MutableStateFlow(TriggerRecipeCodec.decodeList(adaptivePrefs.getTriggerRecipesJson()))
    val triggerRecipes: StateFlow<List<TriggerRecipe>> = _triggerRecipes.asStateFlow()

    private var lastMatchedRecipeId: String? = null

    private val _scheduledMaintenance = MutableStateFlow(adaptivePrefs.getScheduledMaintenance())
    val scheduledMaintenance: StateFlow<ScheduledMaintenanceConfig> = _scheduledMaintenance.asStateFlow()

    private val _shellHistory = MutableStateFlow(adaptivePrefs.getShellHistory())
    val shellHistory: StateFlow<List<String>> = _shellHistory.asStateFlow()

    private val _shellOutput = MutableStateFlow("")
    val shellOutput: StateFlow<String> = _shellOutput.asStateFlow()

    private val _thermalInsight = MutableStateFlow<ThermalTrendInsight?>(null)
    val thermalInsight: StateFlow<ThermalTrendInsight?> = _thermalInsight.asStateFlow()

    private val _localAiAnalysis = MutableStateFlow<String?>(null)
    val localAiAnalysis: StateFlow<String?> = _localAiAnalysis.asStateFlow()

    private val _isAnalyzingLog = MutableStateFlow(false)
    val isAnalyzingLog: StateFlow<Boolean> = _isAnalyzingLog.asStateFlow()

    private val _lastExecution = MutableStateFlow<ExecutionResult?>(null)
    val lastExecution: StateFlow<ExecutionResult?> = _lastExecution.asStateFlow()

    private val _isExecutingBatch = MutableStateFlow(false)
    val isExecutingBatch: StateFlow<Boolean> = _isExecutingBatch.asStateFlow()

    private val _previewScript = MutableStateFlow<Pair<String, String>?>(null)
    val previewScript: StateFlow<Pair<String, String>?> = _previewScript.asStateFlow()

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    private val mcpController = McpEdgeController(
        context = application,
        getDeviceProfile = { _deviceProfile.value },
        getSystemStatus = { _systemStatus.value },
        getTuningPlan = { _tuningPlan.value },
        getTasks = { tasks.value },
        getOptimizations = { optimizations.value },
        onSetTuningMode = { mode -> setTuningMode(mode) },
        onExecuteTask = { task -> repository.executeTask(task) },
        onToggleOptimization = { opt -> repository.toggleOptimization(opt) },
        onDispatchTermux = { script, bg -> dispatchToTermux(script, bg) },
        onRunRawShell = { cmd -> bridge.executeCommand(cmd, "mcp_shell_${System.currentTimeMillis()}") },
        getMagiskModules = { magiskModuleManager.listInstalledModules() },
        getMagiskDenyList = { bridge.magiskBridge.listDenyList() },
        onAddDenyList = { pkg, proc -> bridge.magiskBridge.addToDenyList(pkg, proc) },
        onToggleMagiskModule = { id, enable -> magiskModuleManager.toggleModuleEnabled(id, enable) },
        onReadResetProp = { prop -> bridge.magiskBridge.readResetProp(prop) },
        getIntegrityChecks = { integrityChecks.value },
        getRecentTelemetry = { _telemetryHistory.value }
    )

    val mcpConfig: StateFlow<McpServerConfig> = mcpController.config
    val mcpServerState: StateFlow<McpServerState> = mcpController.serverState
    val mcpApprovals: StateFlow<List<McpApprovalRequest>> = mcpController.approvals
    val mcpAuditLog: StateFlow<List<McpAuditEntry>> = mcpController.auditLog
    val mcpAuditVerification: StateFlow<AuditChainVerification> = mcpController.auditVerification

    private val _moduleConflicts = MutableStateFlow<List<ModuleConflict>>(emptyList())
    val moduleConflicts: StateFlow<List<ModuleConflict>> = _moduleConflicts.asStateFlow()

    private val _driftReport = MutableStateFlow<SystemDriftReport?>(null)
    val driftReport: StateFlow<SystemDriftReport?> = _driftReport.asStateFlow()

    private val _pendingZipInspection = MutableStateFlow<Pair<Uri, ModuleZipInspection>?>(null)
    val pendingZipInspection: StateFlow<Pair<Uri, ModuleZipInspection>?> = _pendingZipInspection.asStateFlow()

    private val _pendingBundleDiff = MutableStateFlow<Pair<String, BundleRestoreDiffSummary>?>(null)
    val pendingBundleDiff: StateFlow<Pair<String, BundleRestoreDiffSummary>?> = _pendingBundleDiff.asStateFlow()

    private val _readinessDismissed = MutableStateFlow(adaptivePrefs.isReadinessDismissed())
    val readinessDismissed: StateFlow<Boolean> = _readinessDismissed.asStateFlow()

    init {
        bridge.registerListeners()
        shizukuWatchdog.setEnabled(adaptivePrefs.getWatchdogEnabled())

        McpServiceHolder.onSetMode = { modeName ->
            val parsed = runCatching { TuningMode.valueOf(modeName.uppercase()) }.getOrNull()
            if (parsed != null) {
                setTuningMode(parsed)
                true
            } else {
                false
            }
        }
        McpServiceHolder.onRunTaskByKey = { key ->
            val task = tasks.value.firstOrNull { it.idempotencyKey == key }
            if (task != null) {
                executeTask(task)
                true
            } else {
                false
            }
        }

        refreshStatus(announceIfNewDevice = true)

        // Periodic lightweight telemetry sampling for live Canvas sparklines & SSE subscribers
        viewModelScope.launch {
            while (true) {
                delay(15_000L)
                runCatching {
                    val profile = withContext(Dispatchers.IO) { deviceDetector.detect() }
                    val samples = withContext(Dispatchers.IO) { telemetryStore.record(profile) }
                    _deviceProfile.value = profile
                    _telemetryHistory.value = samples
                    mcpController.publishEvent(
                        "edge/telemetry",
                        JSONObject()
                            .put("ramUsedPercent", profile.memory.usedRamPercent)
                            .put("ramAvailableMb", profile.memory.availableRamMb)
                            .put("batteryPercent", profile.thermalPower.batteryPercent)
                            .put("batteryTempC", profile.thermalPower.batteryTempCelsius)
                    )
                }
            }
        }

        // Automatically re-detect and self-adjust when display (e.g., DeX / monitor),
        // thermal status, charging state, or power-save mode changes.
        viewModelScope.launch {
            deviceDetector.observeEnvironmentChanges()
                .debounce(500L)
                .collect {
                    refreshStatus(announceIfNewDevice = false)
                }
        }

        // React instantly to Shizuku binder connect/disconnect/permission grants
        viewModelScope.launch {
            bridge.binderEvents.collect {
                refreshStatus(announceIfNewDevice = false)
            }
        }
    }

    override fun onCleared() {
        McpServiceHolder.onSetMode = null
        McpServiceHolder.onRunTaskByKey = null
        mcpController.shutdown()
        mdnsDiscovery.stopDiscovery()
        bridge.unregisterListeners()
        super.onCleared()
    }

    fun toggleMcpServer() {
        _feedbackMessage.value = mcpController.toggleServer()
    }

    fun updateMcpPort(port: Int) {
        mcpController.updatePort(port)
        _feedbackMessage.value = "Updated MCP port to $port."
    }

    fun toggleMcpAllowLan(allowLan: Boolean) {
        mcpController.toggleAllowLan(allowLan)
        _feedbackMessage.value = if (allowLan) {
            "MCP LAN binding enabled (0.0.0.0). Keep your token private."
        } else {
            "MCP restricted to loopback (127.0.0.1)."
        }
    }

    fun toggleMcpAutoStart(autoStart: Boolean) {
        mcpController.toggleAutoStart(autoStart)
    }

    fun rotateMcpToken() {
        _feedbackMessage.value = mcpController.rotateToken()
    }

    fun setMcpToolPolicy(toolName: String, policy: McpAuthPolicy) {
        mcpController.setToolPolicy(toolName, policy)
    }

    fun approveMcpRequest(requestId: String) {
        viewModelScope.launch {
            _feedbackMessage.value = mcpController.approveRequest(requestId)
        }
    }

    fun denyMcpRequest(requestId: String) {
        _feedbackMessage.value = mcpController.denyRequest(requestId)
    }

    fun clearMcpAuditLog() {
        mcpController.clearAuditLog()
        _feedbackMessage.value = "Cleared MCP activity log."
    }

    fun toggleMcpForegroundService(enabled: Boolean) {
        mcpController.toggleForegroundService(enabled)
        _feedbackMessage.value = if (enabled) {
            "MCP foreground service enabled for background reliability."
        } else {
            "MCP foreground service disabled."
        }
    }

    fun toggleMcpExternalIntents(enabled: Boolean) {
        mcpController.toggleExternalIntents(enabled)
        _feedbackMessage.value = if (enabled) {
            "External Intent API enabled (token required)."
        } else {
            "External Intent API locked."
        }
    }

    fun updateMcpAllowedIps(rawCsv: String) {
        mcpController.updateAllowedClientIps(rawCsv)
        _feedbackMessage.value = if (rawCsv.isBlank()) {
            "IP allowlist cleared (all LAN clients allowed with valid token)."
        } else {
            "Updated MCP IP allowlist."
        }
    }

    fun updateMcpRateLimit(limitPerMin: Int) {
        mcpController.updateRateLimit(limitPerMin)
        _feedbackMessage.value = "Rate limit set to ${limitPerMin.coerceIn(5, 600)} req/min per IP."
    }

    fun addMcpClientToken(
        label: String,
        allowedTools: Set<String> = emptySet(),
        ttlHours: Int? = null
    ): McpClientToken {
        val created = mcpController.addClientToken(label, allowedTools, ttlHours)
        _feedbackMessage.value = "Issued client token for '${created.label}'."
        return created
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        adaptivePrefs.setDynamicColorEnabled(enabled)
        _dynamicColorEnabled.value = enabled
        _feedbackMessage.value = if (enabled) {
            "Switched to Material You dynamic color."
        } else {
            "Restored Obsidian / Periwinkle signature palette."
        }
    }

    fun revokeMcpClientToken(clientId: String) {
        mcpController.revokeClientToken(clientId)
        _feedbackMessage.value = "Revoked client token."
    }

    fun isKeystoreEncrypted(): Boolean = SecureTokenStore.isHardwareKeystoreAvailable

    fun setWatchdogEnabled(enabled: Boolean) {
        adaptivePrefs.setWatchdogEnabled(enabled)
        shizukuWatchdog.setEnabled(enabled)
        _feedbackMessage.value = if (enabled) {
            "Shizuku Watchdog active."
        } else {
            "Shizuku Watchdog paused."
        }
    }

    fun saveCurrentDeviceProfile(name: String) {
        val cleanName = name.trim()
        val fp = _deviceProfile.value?.fingerprint ?: return
        if (cleanName.isEmpty()) {
            _feedbackMessage.value = "Enter a profile name."
            return
        }
        val rules = _automationRules.value
        val mode = _tuningMode.value
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                savedDeviceProfileDao.insert(
                    SavedDeviceProfileEntity(
                        name = cleanName,
                        fingerprint = fp,
                        tuningMode = mode.name,
                        autoDexPerformance = rules.autoDexPerformance,
                        autoLowBatteryEco = rules.autoLowBatteryEco,
                        lowBatteryThreshold = rules.lowBatteryThresholdPercent,
                        autoChargingPerformance = rules.autoChargingPerformance
                    )
                )
            }
            _feedbackMessage.value = "Saved profile '$cleanName' for this device."
        }
    }

    fun applySavedDeviceProfile(profile: SavedDeviceProfileEntity) {
        val mode = runCatching { TuningMode.valueOf(profile.tuningMode) }.getOrDefault(TuningMode.AUTO)
        val rules = ProfileAutomationRules(
            enabled = _automationRules.value.enabled,
            autoDexPerformance = profile.autoDexPerformance,
            autoLowBatteryEco = profile.autoLowBatteryEco,
            lowBatteryThresholdPercent = profile.lowBatteryThreshold.coerceIn(10, 50),
            autoChargingPerformance = profile.autoChargingPerformance
        )
        _automationRules.value = rules
        adaptivePrefs.setAutomationRules(rules)
        setTuningMode(mode)
        _feedbackMessage.value = "Applied saved profile '${profile.name}'."
    }

    fun deleteSavedDeviceProfile(id: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { savedDeviceProfileDao.deleteById(id) }
            _feedbackMessage.value = "Deleted saved profile."
        }
    }

    fun createWorkflowPipeline(
        name: String,
        description: String,
        taskKeys: List<String>,
        stopOnError: Boolean,
        rollbackOnFailure: Boolean
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank() || taskKeys.isEmpty()) {
            _feedbackMessage.value = "Pipeline name and at least one task are required."
            return
        }
        val created = WorkflowPipeline(
            name = cleanName,
            description = description.trim(),
            taskKeys = taskKeys,
            stopOnError = stopOnError,
            rollbackOnFailure = rollbackOnFailure
        )
        val updated = listOf(created) + _pipelines.value
        _pipelines.value = updated
        adaptivePrefs.setWorkflowPipelinesJson(WorkflowPipelineCodec.encodeList(updated))
        _feedbackMessage.value = "Saved pipeline '$cleanName' (${taskKeys.size} steps)."
    }

    fun deleteWorkflowPipeline(id: String) {
        val updated = _pipelines.value.filterNot { it.id == id }
        _pipelines.value = updated
        adaptivePrefs.setWorkflowPipelinesJson(WorkflowPipelineCodec.encodeList(updated))
        _feedbackMessage.value = "Deleted pipeline."
    }

    fun runWorkflowPipeline(pipeline: WorkflowPipeline) {
        if (_pipelineRunState.value.isRunning) {
            _feedbackMessage.value = "Another pipeline is already running."
            return
        }
        viewModelScope.launch {
            val snapshot = if (pipeline.rollbackOnFailure) {
                runCatching { repository.captureOptimizationSnapshot() }.getOrNull()
            } else null

            _pipelineRunState.value = PipelineRunState(
                pipelineId = pipeline.id,
                pipelineName = pipeline.name,
                isRunning = true,
                currentStepIndex = 0,
                totalSteps = pipeline.taskKeys.size,
                currentStepLabel = pipeline.taskKeys.firstOrNull().orEmpty(),
                completedSteps = 0,
                rolledBack = false,
                lastSummary = "Starting ${pipeline.name}…"
            )

            var completed = 0
            var failedStep: String? = null

            for ((index, key) in pipeline.taskKeys.withIndex()) {
                val task = tasks.value.firstOrNull { it.idempotencyKey == key }
                if (task == null) {
                    failedStep = "$key (missing)"
                    if (pipeline.stopOnError) break else continue
                }
                _pipelineRunState.value = _pipelineRunState.value.copy(
                    currentStepIndex = index,
                    currentStepLabel = task.title,
                    completedSteps = completed
                )
                val res = repository.executeTask(task)
                if (res.exitCode == 0) {
                    completed++
                } else {
                    failedStep = "${task.title} (exit ${res.exitCode})"
                    if (pipeline.stopOnError) break
                }
            }

            var rolledBack = false
            if (failedStep != null && pipeline.rollbackOnFailure && snapshot != null) {
                runCatching { repository.restoreOptimizationSnapshot(snapshot) }
                rolledBack = true
            }

            val summary = when {
                failedStep == null -> "Completed $completed/${pipeline.taskKeys.size} step(s)"
                rolledBack -> "Stopped at $failedStep • Governor rolled back"
                else -> "Stopped at $failedStep ($completed/${pipeline.taskKeys.size} done)"
            }

            _pipelineRunState.value = PipelineRunState(
                pipelineId = pipeline.id,
                pipelineName = pipeline.name,
                isRunning = false,
                currentStepIndex = -1,
                totalSteps = pipeline.taskKeys.size,
                currentStepLabel = "",
                completedSteps = completed,
                rolledBack = rolledBack,
                lastSummary = summary
            )
            mcpController.publishEvent(
                "edge/pipelineCompleted",
                JSONObject()
                    .put("pipeline", pipeline.name)
                    .put("completedSteps", completed)
                    .put("totalSteps", pipeline.taskKeys.size)
                    .put("rolledBack", rolledBack)
                    .put("summary", summary)
            )
            _feedbackMessage.value = "${pipeline.name}: $summary"
        }
    }

    fun recordLlamaBenchmark(modelName: String, promptTps: Float, genTps: Float) {
        val cleanModel = modelName.trim().ifBlank { _tuningPlan.value?.recommendedModelHint ?: "gguf-model" }
        val profile = _deviceProfile.value
        val plan = _tuningPlan.value
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                llamaBenchmarkDao.insert(
                    LlamaBenchmarkEntity(
                        modelName = cleanModel,
                        tuningMode = _tuningMode.value.shortLabel,
                        threads = plan?.llamaThreads ?: 4,
                        promptTokPerSec = promptTps.coerceAtLeast(0f),
                        genTokPerSec = genTps.coerceAtLeast(0f),
                        batteryTempC = profile?.thermalPower?.batteryTempCelsius ?: 0f,
                        deviceName = profile?.displayName ?: Build.MODEL
                    )
                )
            }
            _feedbackMessage.value = "Saved benchmark for $cleanModel (${genTps} t/s gen)."
        }
    }

    fun recordLlamaBenchmarkFromRaw(modelName: String, rawOutput: String): Boolean {
        val parsed = LlamaModelHub.parseLlamaBenchOutput(rawOutput) ?: return false
        recordLlamaBenchmark(modelName, parsed.first, parsed.second)
        return true
    }

    fun deleteLlamaBenchmark(id: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { llamaBenchmarkDao.deleteById(id) }
            _feedbackMessage.value = "Deleted benchmark entry."
        }
    }

    fun clearLlamaBenchmarks() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { llamaBenchmarkDao.clearAll() }
            _feedbackMessage.value = "Cleared benchmark history."
        }
    }

    fun refreshDaemonLogs() {
        viewModelScope.launch {
            _isLoadingDaemonLogs.value = true
            val cmd = "tail -n 30 /data/data/com.termux/files/usr/var/log/*/current /data/data/com.termux/files/home/llama-server.log 2>/dev/null || echo 'No daemon logs readable in current backend'"
            val res = withContext(Dispatchers.IO) {
                bridge.executeCommand(cmd, "tail_daemon_logs", timeoutMs = 4_000L)
            }
            val lines = res.stdout.lineSequence()
                .map { it.trimEnd() }
                .filter { it.isNotBlank() }
                .toList()
            _daemonLogLines.value = lines.ifEmpty {
                listOf("No daemon log output returned (${res.executionMode}).")
            }
            _isLoadingDaemonLogs.value = false
        }
    }

    private fun loadInitialPipelines(): List<WorkflowPipeline> {
        val saved = WorkflowPipelineCodec.decodeList(adaptivePrefs.getWorkflowPipelinesJson())
        return saved.ifEmpty { WorkflowPipelineCodec.defaultPipelines() }
    }

    fun requestTab(index: Int) {
        _requestedTabIndex.value = index.coerceIn(0, 4)
    }

    fun clearRequestedTab() {
        _requestedTabIndex.value = null
    }

    fun requestMoreSegment(segment: Int) {
        _requestedMoreSegment.value = segment.coerceIn(0, 2)
        _requestedTabIndex.value = 4
    }

    fun clearRequestedMoreSegment() {
        _requestedMoreSegment.value = null
    }

    fun toggleRootGuideStep(stepId: String) {
        val current = _checkedRootSteps.value
        val next = if (stepId in current) current - stepId else current + stepId
        _checkedRootSteps.value = next
        adaptivePrefs.setCheckedRootSteps(next)
    }

    fun runTaskByKey(key: String) {
        viewModelScope.launch {
            val task = tasks.value.firstOrNull { it.idempotencyKey == key }
            if (task != null) {
                executeTask(task)
            } else {
                _feedbackMessage.value = "Task '$key' not loaded yet."
            }
        }
    }

    fun addTriggerRecipe(
        name: String,
        trigger: RecipeTrigger,
        thresholdValue: Int,
        actionType: RecipeActionType,
        targetValue: String
    ) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val recipe = TriggerRecipe(
            name = clean,
            trigger = trigger,
            thresholdValue = thresholdValue.coerceIn(5, 95),
            actionType = actionType,
            targetValue = targetValue
        )
        val next = listOf(recipe) + _triggerRecipes.value
        _triggerRecipes.value = next
        adaptivePrefs.setTriggerRecipesJson(TriggerRecipeCodec.encodeList(next))
        DiagnosticsRingBuffer.record("RECIPE", "Added '$clean' (${trigger.label} -> ${actionType.label})")
        _feedbackMessage.value = "Added trigger recipe '$clean'."
    }

    fun toggleTriggerRecipe(id: String, enabled: Boolean) {
        val next = _triggerRecipes.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
        _triggerRecipes.value = next
        adaptivePrefs.setTriggerRecipesJson(TriggerRecipeCodec.encodeList(next))
    }

    fun deleteTriggerRecipe(id: String) {
        val next = _triggerRecipes.value.filterNot { it.id == id }
        _triggerRecipes.value = next
        adaptivePrefs.setTriggerRecipesJson(TriggerRecipeCodec.encodeList(next))
        _feedbackMessage.value = "Deleted trigger recipe."
    }

    fun updateScheduledMaintenance(cfg: ScheduledMaintenanceConfig) {
        _scheduledMaintenance.value = cfg
        adaptivePrefs.setScheduledMaintenance(cfg)
        val ok = EdgeJobScheduler.applySchedule(getApplication(), cfg)
        DiagnosticsRingBuffer.record("JOB", "Schedule enabled=${cfg.enabled} every ${cfg.intervalHours}h ok=$ok")
        _feedbackMessage.value = when {
            !cfg.enabled -> "Scheduled maintenance paused."
            ok -> "Scheduled ${cfg.action.label} every ${cfg.intervalHours}h."
            else -> "Unable to schedule background job on this device."
        }
    }

    fun runInteractiveShell(command: String, preferredBackend: String = "AUTO") {
        val clean = command.trim()
        if (clean.isEmpty()) return
        val updatedHistory = (listOf(clean) + _shellHistory.value.filterNot { it == clean }).take(12)
        _shellHistory.value = updatedHistory
        adaptivePrefs.setShellHistory(updatedHistory)
        streamingShellJob?.cancel()
        val buffer = StringBuilder()
        _isShellStreaming.value = true
        streamingShellJob = viewModelScope.launch {
            try {
                StreamingShellRunner.run(
                    command = clean,
                    bridge = bridge,
                    preferRoot = preferredBackend == "ROOT"
                ).collect { event ->
                    when (event) {
                        is ShellStreamEvent.Started -> {
                            buffer.appendLine("$ ${event.command}  [${event.backend} • streaming…]")
                            _shellOutput.value = buffer.toString().trimEnd()
                        }
                        is ShellStreamEvent.StdoutLine -> {
                            buffer.appendLine(event.line)
                            _shellOutput.value = buffer.toString().trimEnd()
                        }
                        is ShellStreamEvent.StderrLine -> {
                            buffer.appendLine("stderr: ${event.line}")
                            _shellOutput.value = buffer.toString().trimEnd()
                        }
                        is ShellStreamEvent.Completed -> {
                            buffer.appendLine("[exit ${event.exitCode} • ${event.durationMs}ms]")
                            _shellOutput.value = buffer.toString().trimEnd()
                            DiagnosticsRingBuffer.record("SHELL", "$preferredBackend exit=${event.exitCode} cmd=${clean.take(60)}")
                        }
                        is ShellStreamEvent.Failed -> {
                            buffer.appendLine("[error: ${event.message}]")
                            _shellOutput.value = buffer.toString().trimEnd()
                        }
                    }
                }
            } finally {
                _isShellStreaming.value = false
            }
        }
    }

    fun stopStreamingShell() {
        streamingShellJob?.cancel()
        streamingShellJob = null
        _isShellStreaming.value = false
        _shellOutput.value = (_shellOutput.value + "\n[stopped by user]").trim()
    }

    fun applyBenchmarkRecommendation(rec: BenchmarkRecommendation) {
        setTuningMode(rec.bestMode)
        _feedbackMessage.value = "Applied fastest benchmark profile: ${rec.bestMode.displayName}."
    }

    fun getMcpTlsSnippet(): String = McpTlsHelper.buildCaddyTlsSnippet(_mcpPortSafe())

    private fun _mcpPortSafe(): Int = mcpConfig.value.port

    fun isMcpMdnsAdvertising(): Boolean = mcpController.isMdnsAdvertising

    fun analyzeLogWithLocalLlama(snippet: String) {
        viewModelScope.launch {
            _isAnalyzingLog.value = true
            _localAiAnalysis.value = null
            val res = LocalLlamaClient.analyzeLogSnippet(snippet)
            res.onSuccess { reply ->
                _localAiAnalysis.value = reply
                DiagnosticsRingBuffer.record("LOCAL_AI", "Log analyzed via loopback llama-server")
            }.onFailure { err ->
                _localAiAnalysis.value = "Local llama-server unavailable: ${err.message ?: "Start llama-server on 127.0.0.1:8080 first."}"
            }
            _isAnalyzingLog.value = false
        }
    }

    fun clearLocalAiAnalysis() {
        _localAiAnalysis.value = null
    }

    fun exportEncryptedBundle(passphrase: String): Result<String> =
        EncryptedBundleCodec.encrypt(exportBundleJson(), passphrase)

    fun importEncryptedBundle(rawEnvelope: String, passphrase: String) {
        val decrypted = EncryptedBundleCodec.decrypt(rawEnvelope, passphrase)
        decrypted.onSuccess { plain ->
            importBundleJson(plain)
            DiagnosticsRingBuffer.record("BACKUP", "Imported passphrase-encrypted bundle")
        }.onFailure { err ->
            _feedbackMessage.value = "Decrypt failed: ${err.message ?: "wrong passphrase"}"
        }
    }

    fun buildDiagnosticsReport(): String = DiagnosticsRingBuffer.buildReport(
        deviceSummary = _deviceProfile.value?.displayName ?: "Unknown",
        activeBackend = _systemStatus.value.activeExecutionBackend,
        tuningMode = _tuningMode.value.displayName,
        extraLines = listOf(
            "Shizuku running=${_systemStatus.value.isShizukuRunning} granted=${_systemStatus.value.isShizukuPermissionGranted}",
            "Root manager=${_systemStatus.value.magiskStatus.managerName} granted=${_systemStatus.value.magiskStatus.isRootGranted}",
            "MCP running=${mcpServerState.value.isRunning} sseClients=${mcpServerState.value.activeSseClients} mdns=${mcpController.isMdnsAdvertising}",
            "Benchmarks=${benchmarks.value.size} Profiles=${savedProfiles.value.size} Recipes=${_triggerRecipes.value.size}",
            "Job=${_scheduledMaintenance.value.enabled} (${_scheduledMaintenance.value.lastResult})"
        )
    )

    fun refreshStatus(announceIfNewDevice: Boolean = false) {
        viewModelScope.launch {
            val bundleResult = runCatching {
                withContext(Dispatchers.IO) {
                    val detected = deviceDetector.detect()
                    val sysStatus = bridge.checkSystemStatus(detected)
                    val (effectiveMode, ruleNotice) = resolveAutomatedMode(
                        profile = detected,
                        rules = _automationRules.value,
                        fallbackMode = _tuningMode.value
                    )
                    val computedPlan = AdaptiveConfigEngine.computePlan(detected, effectiveMode)
                    val prevFp = adaptivePrefs.getLastDeviceFingerprint()
                    adaptivePrefs.setLastDeviceFingerprint(detected.fingerprint)
                    repository.syncAdaptiveWorkflows(detected, computedPlan)
                    val samples = telemetryStore.record(detected)
                    val models = LlamaModelHub.recommendModels(detected)
                    RefreshBundle(detected, sysStatus, computedPlan, prevFp, ruleNotice, samples, models)
                }
            }

            val result = bundleResult.getOrElse { err ->
                _feedbackMessage.value = "Status refresh warning: ${err.message ?: err.javaClass.simpleName}"
                return@launch
            }

            _deviceProfile.value = result.profile
            _systemStatus.value = result.status
            _tuningPlan.value = result.plan
            _activeRuleNotice.value = result.ruleNotice
            _telemetryHistory.value = result.samples
            _thermalInsight.value = BenchmarkAutoTuner.analyzeThermalTrend(result.samples)
            _recommendedModels.value = result.recommendedModels

            // Evaluate custom When -> Then trigger recipes without flapping
            val matchedRecipe = TriggerRecipeCodec.evaluateFirstMatch(_triggerRecipes.value, result.profile)
            if (matchedRecipe != null && matchedRecipe.id != lastMatchedRecipeId) {
                lastMatchedRecipeId = matchedRecipe.id
                when (matchedRecipe.actionType) {
                    RecipeActionType.SET_MODE -> {
                        val mode = runCatching { TuningMode.valueOf(matchedRecipe.targetValue) }.getOrNull()
                        if (mode != null && mode != _tuningMode.value) {
                            setTuningMode(mode)
                            DiagnosticsRingBuffer.record("RECIPE", "Matched '${matchedRecipe.name}' -> ${mode.name}")
                        }
                    }
                    RecipeActionType.RUN_PIPELINE -> {
                        val pipe = _pipelines.value.firstOrNull { it.id == matchedRecipe.targetValue }
                        if (pipe != null && !_pipelineRunState.value.isRunning) {
                            runWorkflowPipeline(pipe)
                            DiagnosticsRingBuffer.record("RECIPE", "Matched '${matchedRecipe.name}' -> ${pipe.name}")
                        }
                    }
                }
            } else if (matchedRecipe == null) {
                lastMatchedRecipeId = null
            }

            EdgeStatusWidgetProvider.updateAll(
                context = getApplication(),
                deviceName = result.profile.displayName,
                modeSummary = result.ruleNotice ?: result.plan.profileName,
                backendLabel = result.status.activeExecutionBackend
            )

            if (announceIfNewDevice && result.previousFingerprint != null &&
                result.previousFingerprint != result.profile.fingerprint
            ) {
                _feedbackMessage.value =
                    "New device detected: ${result.profile.displayName}. Auto-tuned to ${result.plan.profileName}."
            }

            if (result.status.magiskStatus.isRootGranted) {
                refreshMagiskModules()
                refreshMagiskDenyList()
            }

            // Evaluate Shizuku Watchdog and notify SSE subscribers on status updates
            val watchdogMsg = runCatching {
                shizukuWatchdog.evaluate(
                    isShizukuInstalled = result.status.isShizukuInstalled,
                    isShizukuRunning = result.status.isShizukuRunning,
                    isRootGranted = result.status.magiskStatus.isRootGranted,
                    bootstrapScript = ScriptTemplates.RISH_BOOTSTRAP_SCRIPT
                )
            }.getOrNull()
            if (watchdogMsg != null) {
                _feedbackMessage.value = watchdogMsg
                DiagnosticsRingBuffer.record("WATCHDOG", watchdogMsg)
            }

            mcpController.publishEvent(
                "edge/binderState",
                JSONObject()
                    .put("backend", result.status.activeExecutionBackend)
                    .put("shizukuRunning", result.status.isShizukuRunning)
                    .put("rootGranted", result.status.magiskStatus.isRootGranted)
            )
        }
    }

    fun setTuningMode(mode: TuningMode) {
        if (_tuningMode.value == mode) return
        _tuningMode.value = mode
        adaptivePrefs.setTuningMode(mode)
        viewModelScope.launch {
            val currentProfile = _deviceProfile.value ?: withContext(Dispatchers.IO) { deviceDetector.detect() }
            val (effectiveMode, ruleNotice) = resolveAutomatedMode(
                profile = currentProfile,
                rules = _automationRules.value,
                fallbackMode = mode
            )
            val updatedPlan = withContext(Dispatchers.IO) {
                val plan = AdaptiveConfigEngine.computePlan(currentProfile, effectiveMode)
                repository.syncAdaptiveWorkflows(currentProfile, plan)
                plan
            }
            _deviceProfile.value = currentProfile
            _tuningPlan.value = updatedPlan
            _activeRuleNotice.value = ruleNotice
            EdgeStatusWidgetProvider.updateAll(
                context = getApplication(),
                deviceName = currentProfile.displayName,
                modeSummary = ruleNotice ?: updatedPlan.profileName,
                backendLabel = _systemStatus.value.activeExecutionBackend
            )
            mcpController.publishEvent(
                "edge/modeChanged",
                JSONObject()
                    .put("mode", effectiveMode.name)
                    .put("profileName", updatedPlan.profileName)
            )
            _feedbackMessage.value = "Adjusted profile: ${updatedPlan.profileName} (${effectiveMode.displayName})"
        }
    }

    fun updateAutomationRules(rules: ProfileAutomationRules) {
        _automationRules.value = rules
        adaptivePrefs.setAutomationRules(rules)
        refreshStatus(announceIfNewDevice = false)
        _feedbackMessage.value = if (rules.enabled) {
            "Profile automation rules enabled."
        } else {
            "Profile automation rules paused."
        }
    }

    fun refreshDaemonHealth() {
        viewModelScope.launch {
            val map = termuxBridge.probeDaemonsHealth()
            _daemonHealth.value = map
            val upCount = map.values.count { it.isRunning }
            _feedbackMessage.value = "Health probe complete: $upCount/${map.size} services reachable."
        }
    }

    fun dispatchToTermux(script: String, background: Boolean = false) {
        when (termuxBridge.dispatchScript(script, background)) {
            TermuxDispatchResult.SENT_RUN_COMMAND ->
                _feedbackMessage.value = "Dispatched script via Termux RUN_COMMAND${if (background) " (background)" else ""}."
            TermuxDispatchResult.OPENED_WITH_CLIPBOARD ->
                _feedbackMessage.value = "Copied script & opened Termux (enable Allow External Apps for direct run)."
            TermuxDispatchResult.NOT_INSTALLED ->
                _feedbackMessage.value = "Termux is not installed (com.termux)."
        }
    }

    fun refreshMagiskModules() {
        viewModelScope.launch {
            _isLoadingModules.value = true
            _magiskModules.value = magiskModuleManager.listInstalledModules()
            _isLoadingModules.value = false
        }
    }

    fun toggleMagiskModule(moduleId: String, enable: Boolean) {
        viewModelScope.launch {
            val ok = magiskModuleManager.toggleModuleEnabled(moduleId, enable)
            if (ok) {
                refreshMagiskModules()
                _feedbackMessage.value = "Module '$moduleId' marked ${if (enable) "enabled" else "disabled"} (reboot to apply)."
            } else {
                _feedbackMessage.value = "Grant Magisk root to toggle module '$moduleId'."
            }
        }
    }

    fun installMagiskBootHook() {
        viewModelScope.launch {
            val script = getMagiskBootScript()
            if (script.isBlank()) {
                _feedbackMessage.value = "Wait for device detection before installing boot hook."
                return@launch
            }
            val ok = magiskModuleManager.installBootHook(script)
            _feedbackMessage.value = if (ok) {
                "Installed ${MagiskModuleManager.BOOT_HOOK_PATH} (chmod 755)."
            } else {
                "Grant Magisk root to write ${MagiskModuleManager.BOOT_HOOK_PATH}."
            }
        }
    }

    fun removeMagiskBootHook() {
        viewModelScope.launch {
            val ok = magiskModuleManager.removeBootHook()
            if (ok) refreshStatus(announceIfNewDevice = false)
            _feedbackMessage.value = if (ok) {
                "Removed ${MagiskModuleManager.BOOT_HOOK_PATH}."
            } else {
                "Grant Magisk root to remove ${MagiskModuleManager.BOOT_HOOK_PATH}."
            }
        }
    }

    fun installPostFsDataHook() {
        viewModelScope.launch {
            val ok = magiskModuleManager.installPostFsDataHook(MagiskRootGuide.buildPostFsDataHookTemplate())
            if (ok) refreshStatus(announceIfNewDevice = false)
            _feedbackMessage.value = if (ok) {
                "Installed ${MagiskModuleManager.POST_FS_DATA_HOOK_PATH} (chmod 755)."
            } else {
                "Grant Magisk root to write post-fs-data.d hook."
            }
        }
    }

    fun removePostFsDataHook() {
        viewModelScope.launch {
            val ok = magiskModuleManager.removePostFsDataHook()
            if (ok) refreshStatus(announceIfNewDevice = false)
            _feedbackMessage.value = if (ok) {
                "Removed ${MagiskModuleManager.POST_FS_DATA_HOOK_PATH}."
            } else {
                "Grant Magisk root to remove post-fs-data.d hook."
            }
        }
    }

    fun getPostFsDataHookTemplate(): String = MagiskRootGuide.buildPostFsDataHookTemplate()

    fun getSepolicyTemplate(): String = MagiskRootGuide.buildSepolicyTemplate()

    fun toggleModulePendingRemove(moduleId: String, remove: Boolean) {
        viewModelScope.launch {
            val ok = magiskModuleManager.setModulePendingRemove(moduleId, remove)
            if (ok) {
                refreshMagiskModules()
                _feedbackMessage.value = if (remove) {
                    "Module '$moduleId' marked for removal on next reboot."
                } else {
                    "Cancelled removal for module '$moduleId'."
                }
            } else {
                _feedbackMessage.value = "Grant Magisk root to modify module '$moduleId'."
            }
        }
    }

    fun installMagiskModuleZipFromUri(uri: Uri) {
        viewModelScope.launch {
            _isInstallingModule.value = true
            _moduleInstallLog.value = null
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val tempZip = File(getApplication<Application>().cacheDir, "module_install_${System.currentTimeMillis()}.zip")
                    try {
                        getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                            tempZip.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("Unable to open selected ZIP file.")
                        val installRes = magiskModuleManager.installModuleZip(
                            zipFile = tempZip,
                            managerType = _systemStatus.value.magiskStatus.rootManagerType
                        )
                        installRes.getOrThrow()
                    } finally {
                        runCatching { tempZip.delete() }
                    }
                }
            }
            outcome.onSuccess { log ->
                _moduleInstallLog.value = log
                refreshMagiskModules()
                refreshStatus(announceIfNewDevice = false)
                DiagnosticsRingBuffer.record("MAGISK", "CLI module installed via magisk --install-module")
                _feedbackMessage.value = "Module installed. Reboot to activate."
            }.onFailure { err ->
                _moduleInstallLog.value = "Install failed: ${err.message}"
                _feedbackMessage.value = "Module install failed: ${err.message}"
            }
            _isInstallingModule.value = false
        }
    }

    fun clearModuleInstallLog() {
        _moduleInstallLog.value = null
    }

    fun removeAllMagiskModules() {
        viewModelScope.launch {
            magiskModuleManager.removeAllModulesNoReboot()
                .onSuccess { msg ->
                    refreshMagiskModules()
                    DiagnosticsRingBuffer.record("MAGISK", "Staged removal of all modules")
                    _feedbackMessage.value = msg
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.message ?: "Failed to stage module removal."
                }
        }
    }

    fun setZygiskEnabled(enable: Boolean) {
        viewModelScope.launch {
            bridge.magiskBridge.setZygiskEnabled(enable)
                .onSuccess { msg ->
                    refreshStatus(announceIfNewDevice = false)
                    DiagnosticsRingBuffer.record("MAGISK", "Zygisk enabled=$enable")
                    _feedbackMessage.value = msg
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.message ?: "Failed to toggle Zygisk."
                }
        }
    }

    fun setDenyListEnforced(enable: Boolean) {
        viewModelScope.launch {
            bridge.magiskBridge.setDenyListEnforced(enable)
                .onSuccess { msg ->
                    refreshStatus(announceIfNewDevice = false)
                    DiagnosticsRingBuffer.record("MAGISK", "DenyList enforced=$enable")
                    _feedbackMessage.value = msg
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.message ?: "Failed to update DenyList enforcement."
                }
        }
    }

    fun refreshMagiskDenyList() {
        viewModelScope.launch {
            _magiskDenyList.value = bridge.magiskBridge.listDenyList()
        }
    }

    fun addToDenyList(packageName: String, processName: String = "") {
        viewModelScope.launch {
            bridge.magiskBridge.addToDenyList(packageName, processName)
                .onSuccess { msg ->
                    refreshMagiskDenyList()
                    refreshStatus(announceIfNewDevice = false)
                    _feedbackMessage.value = msg
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.message ?: "Failed to add package to DenyList."
                }
        }
    }

    fun removeFromDenyList(packageName: String, processName: String = "") {
        viewModelScope.launch {
            bridge.magiskBridge.removeFromDenyList(packageName, processName)
                .onSuccess { msg ->
                    refreshMagiskDenyList()
                    refreshStatus(announceIfNewDevice = false)
                    _feedbackMessage.value = msg
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.message ?: "Failed to remove package from DenyList."
                }
        }
    }

    fun readResetProp(propName: String) {
        viewModelScope.launch {
            bridge.magiskBridge.readResetProp(propName)
                .onSuccess { value -> _resetPropResult.value = "$propName = $value" }
                .onFailure { err -> _resetPropResult.value = "Error: ${err.message}" }
        }
    }

    fun setResetProp(propName: String, value: String, noTrigger: Boolean, persistent: Boolean) {
        viewModelScope.launch {
            bridge.magiskBridge.setResetProp(propName, value, noTrigger, persistent)
                .onSuccess { msg ->
                    _resetPropResult.value = msg
                    DiagnosticsRingBuffer.record("RESETPROP", "Set $propName")
                    _feedbackMessage.value = msg
                }
                .onFailure { err ->
                    _resetPropResult.value = "Error: ${err.message}"
                    _feedbackMessage.value = err.message ?: "resetprop failed."
                }
        }
    }

    fun deleteResetProp(propName: String) {
        viewModelScope.launch {
            bridge.magiskBridge.deleteResetProp(propName)
                .onSuccess { msg ->
                    _resetPropResult.value = msg
                    DiagnosticsRingBuffer.record("RESETPROP", "Deleted $propName")
                    _feedbackMessage.value = msg
                }
                .onFailure { err ->
                    _resetPropResult.value = "Error: ${err.message}"
                }
        }
    }

    fun queryMagiskDb(sql: String) {
        viewModelScope.launch {
            bridge.magiskBridge.queryMagiskDbReadOnly(sql)
                .onSuccess { rows ->
                    _magiskDbOutput.value = rows.ifEmpty { listOf("(0 rows returned)") }
                }
                .onFailure { err ->
                    _magiskDbOutput.value = listOf("Error: ${err.message}")
                }
        }
    }

    fun rebootDevice(target: RebootTarget) {
        viewModelScope.launch {
            DiagnosticsRingBuffer.record("POWER", "Confirmed reboot -> ${target.name}")
            bridge.magiskBridge.rebootDevice(target)
                .onSuccess { msg -> _feedbackMessage.value = msg }
                .onFailure { err -> _feedbackMessage.value = err.message ?: "Reboot failed." }
        }
    }

    fun captureModuleSnapshot(label: String) {
        val current = _magiskModules.value
        if (current.isEmpty()) {
            _feedbackMessage.value = "No modules loaded to snapshot."
            return
        }
        val snap = MagiskSafetyGuard.captureSnapshot(current, label)
        val updated = (listOf(snap) + _moduleSnapshots.value).take(5)
        _moduleSnapshots.value = updated
        adaptivePrefs.setModuleSnapshotsJson(MagiskSafetyGuard.encodeSnapshotList(updated))
        _feedbackMessage.value = "Saved snapshot '${snap.label}' (${current.size} module(s))."
    }

    fun restoreModuleSnapshot(snapshot: ModuleSnapshot) {
        viewModelScope.launch {
            magiskModuleManager.applyModuleSnapshot(snapshot)
                .onSuccess { msg ->
                    refreshMagiskModules()
                    _feedbackMessage.value = msg
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.message ?: "Failed to restore snapshot."
                }
        }
    }

    fun toggleBootloopGuard(enable: Boolean) {
        viewModelScope.launch {
            val ok = if (enable) {
                magiskModuleManager.installBootloopGuard(maxFailedBoots = 3)
            } else {
                magiskModuleManager.removeBootloopGuard()
            }
            _isBootloopGuardInstalled.value = magiskModuleManager.isBootloopGuardInstalled()
            _feedbackMessage.value = if (ok) {
                if (enable) "Bootloop recovery guard installed (3-fail threshold)."
                else "Bootloop recovery guard removed."
            } else {
                "Grant root access to manage the bootloop guard."
            }
        }
    }

    fun refreshInstalledPackages() {
        viewModelScope.launch {
            _installedPackages.value = bridge.magiskBridge.listInstalledPackagesViaRoot()
        }
    }

    fun refreshIntegrityChecks() {
        _integrityChecks.value = bridge.magiskBridge.readIntegrityChecks()
        _feedbackMessage.value = "Refreshed read-only AVB & build checks."
    }

    fun backupPartition(partition: String) {
        viewModelScope.launch {
            _partitionBackupResult.value = "Backing up $partition…"
            bridge.magiskBridge.backupPartition(
                partition = partition,
                slotSuffix = _systemStatus.value.magiskStatus.abSlotSuffix
            ).onSuccess { msg ->
                _partitionBackupResult.value = msg
                DiagnosticsRingBuffer.record("MAGISK", "Backed up partition $partition")
                _feedbackMessage.value = "Backed up $partition image."
            }.onFailure { err ->
                _partitionBackupResult.value = "Backup failed: ${err.message}"
                _feedbackMessage.value = "Backup failed: ${err.message}"
            }
        }
    }

    fun refreshMagiskLogs() {
        viewModelScope.launch {
            val (magLog, avc) = bridge.magiskBridge.readMagiskLogAndAvc()
            _magiskLogLines.value = magLog
            _avcLogLines.value = avc
            _isBootloopGuardInstalled.value = magiskModuleManager.isBootloopGuardInstalled()
            _feedbackMessage.value = "Captured ${magLog.size} magisk.log line(s) and ${avc.size} AVC denial(s)."
        }
    }

    fun toggleMdnsDiscovery() {
        if (mdnsState.value.isScanning) {
            mdnsDiscovery.stopDiscovery()
        } else {
            mdnsDiscovery.startDiscovery()
        }
    }

    fun scanLocalLlamaModels() {
        viewModelScope.launch {
            _isScanningModels.value = true
            val found = LlamaModelHub.scanLocalModels(bridge)
            _localModels.value = found
            _isScanningModels.value = false
            _feedbackMessage.value = if (found.isEmpty()) {
                "No local GGUF files found (or authorize Magisk/Shizuku to read Termux storage)."
            } else {
                "Found ${found.size} local GGUF model(s) in ~/models/."
            }
        }
    }

    fun getLlamaBenchmarkCommand(): String {
        val profile = _deviceProfile.value
        val plan = _tuningPlan.value
        return if (profile != null && plan != null) {
            LlamaModelHub.buildBenchmarkCommand(profile, plan)
        } else {
            "# Waiting for device profile detection…"
        }
    }

    fun requestShizukuPermission() {
        when (bridge.requestShizukuPermission()) {
            ShizukuAuthOutcome.GRANTED -> _feedbackMessage.value = "Shizuku IPC permission already granted."
            ShizukuAuthOutcome.PROMPTED -> _feedbackMessage.value = "Shizuku permission prompt opened."
            ShizukuAuthOutcome.DENIED_OPEN_SHIZUKU -> {
                _feedbackMessage.value = "Permission previously denied. Opening Shizuku to re-enable."
                bridge.launchShizuku()
            }
            ShizukuAuthOutcome.NOT_RUNNING -> _feedbackMessage.value = "Start Shizuku first via Wireless Debugging, ADB, or Magisk."
        }
    }

    fun requestMagiskRoot() {
        viewModelScope.launch {
            val granted = bridge.magiskBridge.requestRootAccess()
            refreshStatus(announceIfNewDevice = false)
            _feedbackMessage.value = if (granted) {
                "Magisk root access granted (libsu UID 0 active)."
            } else {
                "Root access not granted or unavailable. Shizuku IPC remains available."
            }
        }
    }

    fun launchMagisk() {
        val launched = bridge.magiskBridge.launchManager()
        if (!launched) {
            _feedbackMessage.value = "No root manager app detected (Magisk / KernelSU / APatch)."
        }
    }

    fun requestDryRun(task: IdempotentTaskEntity) {
        _dryRunTask.value = task
    }

    fun dismissDryRun() {
        _dryRunTask.value = null
    }

    fun confirmDryRun() {
        val task = _dryRunTask.value ?: return
        _dryRunTask.value = null
        executeTask(task)
    }

    fun createCustomTask(
        title: String,
        description: String,
        commandScript: String,
        verificationScript: String
    ) {
        if (title.isBlank() || commandScript.isBlank()) {
            _feedbackMessage.value = "Task title and command script are required."
            return
        }
        viewModelScope.launch {
            repository.createCustomTask(title, description, commandScript, verificationScript)
            _feedbackMessage.value = "Added custom task '${title.trim()}'."
        }
    }

    fun deleteCustomTask(key: String) {
        viewModelScope.launch {
            repository.deleteCustomTask(key)
            _feedbackMessage.value = "Deleted custom task."
        }
    }

    fun captureGovernorSnapshot() {
        viewModelScope.launch {
            val snap = repository.captureOptimizationSnapshot()
            adaptivePrefs.setGovernorSnapshot(snap)
            _hasGovernorSnapshot.value = true
            _feedbackMessage.value = "Saved governor snapshot (${snap.values.count { it }}/${snap.size} active)."
        }
    }

    fun rollbackGovernorSnapshot() {
        val snap = adaptivePrefs.getGovernorSnapshot()
        if (snap == null) {
            _feedbackMessage.value = "No governor snapshot saved yet."
            return
        }
        viewModelScope.launch {
            val reverted = repository.restoreOptimizationSnapshot(snap)
            _feedbackMessage.value = if (reverted > 0) {
                "Rolled back $reverted governor toggle(s) to saved snapshot."
            } else {
                "Governor already matches snapshot (or grant Shizuku/Magisk to revert)."
            }
        }
    }

    fun exportBundleJson(): String {
        val customTasks = tasks.value.filter { it.idempotencyKey.startsWith("custom_") }
        return BundleExporter.exportConfigJson(
            tuningMode = _tuningMode.value,
            automationRules = _automationRules.value,
            customTasks = customTasks,
            optimizations = optimizations.value,
            deviceProfile = _deviceProfile.value
        )
    }

    fun importBundleJson(rawJson: String) {
        viewModelScope.launch {
            val parsed = BundleExporter.parseConfigJson(rawJson)
            parsed.onSuccess { res ->
                val b = res.bundle
                _tuningMode.value = b.tuningMode
                adaptivePrefs.setTuningMode(b.tuningMode)
                _automationRules.value = b.automationRules
                adaptivePrefs.setAutomationRules(b.automationRules)
                b.customTasks.forEach { t ->
                    repository.upsertImportedTask(
                        idempotencyKey = t.idempotencyKey,
                        title = t.title,
                        description = t.description,
                        commandScript = t.commandScript,
                        verificationScript = t.verificationScript
                    )
                }
                refreshStatus(announceIfNewDevice = false)
                val integrity = if (res.checksumValid) "SHA-256 verified" else "checksum mismatch"
                _feedbackMessage.value =
                    "Imported bundle (${b.customTasks.size} custom task(s), ${b.tuningMode.displayName}, $integrity)."
            }.onFailure { err ->
                _feedbackMessage.value = "Import failed: ${err.message ?: "invalid JSON"}"
            }
        }
    }

    fun buildMarkdownAuditReport(): String = BundleExporter.formatMarkdownAuditReport(
        deviceProfile = _deviceProfile.value,
        activeBackend = _systemStatus.value.activeExecutionBackend,
        tuningMode = _tuningMode.value,
        tasks = tasks.value,
        optimizations = optimizations.value
    )

    fun notifyMessage(message: String) {
        _feedbackMessage.value = message
    }

    fun executeTask(task: IdempotentTaskEntity) {
        viewModelScope.launch {
            val result = repository.executeTask(task)
            _lastExecution.value = result
            val modeLabel = when {
                result.executionMode == ExecutionResult.MODE_MAGISK_ROOT -> "Magisk Root"
                result.executionMode.startsWith("SHIZUKU") -> "Shizuku"
                else -> "Sandbox"
            }
            _feedbackMessage.value = if (result.exitCode == 0) {
                "Executed '${task.title}' via $modeLabel (Exit: 0)"
            } else {
                "'${task.title}' exited with code ${result.exitCode} ($modeLabel)"
            }
        }
    }

    fun executeAllPending() {
        viewModelScope.launch {
            _isExecutingBatch.value = true
            val currentTasks = tasks.value
            var successCount = 0
            for (task in currentTasks) {
                if (task.status != TaskStatus.SUCCESS.name) {
                    val res = repository.executeTask(task)
                    if (res.exitCode == 0) successCount++
                }
            }
            _isExecutingBatch.value = false
            _feedbackMessage.value = "Batch idempotent run complete. $successCount tasks verified."
        }
    }

    fun toggleOptimization(opt: TabS9OptimizationEntity) {
        viewModelScope.launch {
            val result = repository.toggleOptimization(opt)
            _feedbackMessage.value = if (result.exitCode == 0) {
                "Updated '${opt.title}' (${result.executionMode})"
            } else {
                "Grant Shizuku permission to apply '${opt.title}' (Exit: ${result.exitCode})"
            }
        }
    }

    fun copyToClipboard(label: String, content: String) {
        val copied = bridge.copyToClipboard(label, content)
        if (copied) {
            _feedbackMessage.value = "Copied $label to clipboard"
        }
    }

    fun launchTermux(scriptToPreload: String? = null) {
        val launched = bridge.launchTermux(scriptToPreload)
        if (!launched) {
            _feedbackMessage.value = "Termux is not installed on this device (com.termux)"
        }
    }

    fun launchShizuku() {
        val launched = bridge.launchShizuku()
        if (!launched) {
            _feedbackMessage.value = "Shizuku app is not installed (moe.shizuku.privileged.api)"
        }
    }

    fun generatePairingCommands(port: String, code: String, connectPort: String = ""): String =
        bridge.generateAdbPairingCommands(port, code, connectPort)

    fun setPreviewScript(title: String, content: String) {
        _previewScript.value = title to content
    }

    fun clearPreviewScript() {
        _previewScript.value = null
    }

    fun clearFeedbackMessage() {
        _feedbackMessage.value = null
    }

    fun resetAllTasks() {
        viewModelScope.launch {
            repository.resetTasks()
            _feedbackMessage.value = "All tasks reset to PENDING state for idempotent replay."
        }
    }

    fun getMasterScript(): String {
        val profile = _deviceProfile.value
        val plan = _tuningPlan.value
        return if (profile != null && plan != null) {
            ScriptTemplates.buildAdaptiveMasterScript(profile, plan)
        } else {
            ScriptTemplates.RISH_BOOTSTRAP_SCRIPT
        }
    }

    fun getMagiskBootScript(): String {
        val profile = _deviceProfile.value
        val plan = _tuningPlan.value
        return if (profile != null && plan != null) {
            ScriptTemplates.buildMagiskServiceDScript(profile, plan)
        } else {
            ""
        }
    }

    fun getUdsServerCode(): String {
        val profile = _deviceProfile.value
        val plan = _tuningPlan.value
        return if (profile != null && plan != null) {
            ScriptTemplates.buildAdaptiveUdsServerCode(profile, plan)
        } else {
            ScriptTemplates.PYTHON_UDS_SERVER_CODE
        }
    }

    fun toggleMcpRequireHmac(enabled: Boolean) {
        mcpController.toggleRequireHmacSigning(enabled)
        _feedbackMessage.value = if (enabled) {
            "HMAC-SHA256 request signing is now required for MCP calls."
        } else {
            "HMAC-SHA256 request signing set to optional."
        }
    }

    fun toggleMcpRequireDeviceAuth(enabled: Boolean) {
        mcpController.toggleRequireDeviceAuthForApprovals(enabled)
        _feedbackMessage.value = if (enabled) {
            "System PIN/biometric gate enabled for sensitive approvals."
        } else {
            "System PIN/biometric gate disabled."
        }
    }

    fun verifyMcpAuditChain() {
        val result = mcpController.verifyAuditChain()
        _feedbackMessage.value = result.reason
    }

    fun buildRedactedDiagnosticsBundle(): String {
        val verify = mcpController.verifyAuditChain()
        return RedactedDiagnosticsExporter.buildRedactedBundleJson(
            profile = _deviceProfile.value,
            status = _systemStatus.value,
            mcpConfig = mcpConfig.value,
            mcpState = mcpServerState.value,
            auditEntries = mcpAuditLog.value,
            auditVerification = verify,
            magiskModules = _magiskModules.value,
            integrityChecks = integrityChecks.value,
            recentLogs = DiagnosticsRingBuffer.snapshot()
        )
    }

    fun scanModuleConflicts() {
        viewModelScope.launch {
            val found = bridge.magiskBridge.scanModuleConflicts()
            _moduleConflicts.value = found
            _feedbackMessage.value = if (found.isEmpty()) {
                "No file or system.prop conflicts found across enabled modules."
            } else {
                "Detected ${found.size} potential module conflict(s)."
            }
        }
    }

    fun evaluateSystemDrift() {
        val latest = moduleSnapshots.value.firstOrNull()
        val report = DriftWatchdog.evaluate(
            latestSnapshot = latest,
            currentModules = _magiskModules.value,
            status = _systemStatus.value.magiskStatus,
            bootloopGuardInstalled = isBootloopGuardInstalled.value
        )
        _driftReport.value = report
        _feedbackMessage.value = report.summary()
    }

    fun inspectMagiskZipFromUri(uri: Uri) {
        viewModelScope.launch {
            val inspection = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                        ModuleZipInspector.inspect(stream)
                    }
                }.getOrNull()
            }
            if (inspection == null) {
                _feedbackMessage.value = "Could not inspect selected archive."
            } else {
                _pendingZipInspection.value = uri to inspection
            }
        }
    }

    fun confirmInstallInspectedZip() {
        val pair = _pendingZipInspection.value ?: return
        _pendingZipInspection.value = null
        installMagiskModuleZipFromUri(pair.first)
    }

    fun dismissZipInspection() {
        _pendingZipInspection.value = null
    }

    fun previewBundleRestoreDiff(rawJson: String) {
        val summary = BundleRestoreDiff.analyze(
            bundleJson = rawJson,
            existingTaskKeys = tasks.value.map { it.idempotencyKey }.toSet(),
            existingPipelineNames = pipelines.value.map { it.name }.toSet()
        )
        _pendingBundleDiff.value = rawJson to summary
    }

    fun dismissBundleDiff() {
        _pendingBundleDiff.value = null
    }

    fun dismissReadinessCard() {
        adaptivePrefs.setReadinessDismissed(true)
        _readinessDismissed.value = true
    }

    fun showReadinessCard() {
        adaptivePrefs.setReadinessDismissed(false)
        _readinessDismissed.value = false
    }

    private data class RefreshBundle(
        val profile: DeviceProfile,
        val status: SystemStatus,
        val plan: AdaptiveTuningPlan,
        val previousFingerprint: String?,
        val ruleNotice: String?,
        val samples: List<TelemetrySample>,
        val recommendedModels: List<RecommendedGgufModel>
    )
}
