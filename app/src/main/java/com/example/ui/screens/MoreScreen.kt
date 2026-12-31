package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.IdempotentTaskEntity
import com.example.data.local.LlamaBenchmarkEntity
import com.example.data.local.RunitDaemonEntity
import com.example.device.AdaptiveTuningPlan
import com.example.device.DeviceProfile
import com.example.edge.BenchmarkRecommendation
import com.example.edge.LocalGgufFile
import com.example.edge.RecommendedGgufModel
import com.example.edge.ThermalTrendInsight
import com.example.mcp.AuditChainVerification
import com.example.mcp.McpAuditEntry
import com.example.root.IntegrityCheckItem
import com.example.root.MagiskDenyListEntry
import com.example.root.MagiskModuleInfo
import com.example.root.MagiskStatus
import com.example.root.ModuleConflict
import com.example.root.ModuleSnapshot
import com.example.root.ModuleZipInspection
import com.example.root.RebootTarget
import com.example.root.SystemDriftReport
import com.example.termux.DaemonHealthSnapshot
import com.example.ui.theme.AccentIceBlue
import com.example.ui.theme.CardSurface
import com.example.ui.theme.SurfaceContainerHigh
import com.example.ui.theme.TextSecondary

/**
 * Clean hub combining Daemons/AI, full Magisk Root Control Center & Guide,
 * and Audit/Backup behind a 3-segment toggle so bottom navigation stays spacious at 5 items.
 */
@Composable
fun MoreScreen(
    daemons: List<RunitDaemonEntity>,
    daemonHealth: Map<String, DaemonHealthSnapshot>,
    deviceProfile: DeviceProfile?,
    tuningPlan: AdaptiveTuningPlan?,
    magiskStatus: MagiskStatus,
    magiskModules: List<MagiskModuleInfo>,
    moduleSnapshots: List<ModuleSnapshot> = emptyList(),
    isBootloopGuardInstalled: Boolean = false,
    installedPackages: List<String> = emptyList(),
    integrityChecks: List<IntegrityCheckItem> = emptyList(),
    partitionBackupResult: String? = null,
    magiskLogLines: List<String> = emptyList(),
    avcLogLines: List<String> = emptyList(),
    isLoadingModules: Boolean,
    isInstallingModule: Boolean = false,
    moduleInstallLog: String? = null,
    denyList: List<MagiskDenyListEntry> = emptyList(),
    checkedRootSteps: Set<String> = emptySet(),
    magiskDbOutput: List<String> = emptyList(),
    resetPropResult: String? = null,
    magiskBootScript: String = "",
    postFsDataTemplate: String = "",
    sepolicyTemplate: String = "",
    recommendedModels: List<RecommendedGgufModel>,
    localModels: List<LocalGgufFile>,
    isScanningModels: Boolean,
    llamaBenchmarkCommand: String,
    benchmarks: List<LlamaBenchmarkEntity> = emptyList(),
    thermalInsight: ThermalTrendInsight? = null,
    udsServerCode: String,
    tasks: List<IdempotentTaskEntity>,
    mcpAuditLog: List<McpAuditEntry> = emptyList(),
    daemonLogLines: List<String> = emptyList(),
    systemLogLines: List<String> = emptyList(),
    isLoadingDaemonLogs: Boolean = false,
    localAiAnalysis: String? = null,
    isAnalyzingLog: Boolean = false,
    dynamicColorEnabled: Boolean = false,
    onToggleDynamicColor: (Boolean) -> Unit = {},
    requestedSegment: Int? = null,
    onConsumeRequestedSegment: () -> Unit = {},
    onRefreshStatus: () -> Unit = {},
    onRequestRoot: () -> Unit = {},
    onLaunchMagisk: () -> Unit = {},
    onToggleRootStep: (String) -> Unit = {},
    onToggleZygisk: (Boolean) -> Unit = {},
    onToggleDenyListEnforced: (Boolean) -> Unit = {},
    onRefreshDenyList: () -> Unit = {},
    onRefreshInstalledPackages: () -> Unit = {},
    onAddDenyList: (String, String) -> Unit = { _, _ -> },
    onRemoveDenyList: (String, String) -> Unit = { _, _ -> },
    onToggleModuleRemove: (String, Boolean) -> Unit = { _, _ -> },
    onPickModuleZip: () -> Unit = {},
    onClearModuleInstallLog: () -> Unit = {},
    onRemoveAllModules: () -> Unit = {},
    onCaptureModuleSnapshot: (String) -> Unit = {},
    onRestoreModuleSnapshot: (ModuleSnapshot) -> Unit = {},
    onToggleBootloopGuard: (Boolean) -> Unit = {},
    onInstallPostFsDataHook: () -> Unit = {},
    onRemovePostFsDataHook: () -> Unit = {},
    onReadResetProp: (String) -> Unit = {},
    onSetResetProp: (String, String, Boolean, Boolean) -> Unit = { _, _, _, _ -> },
    onDeleteResetProp: (String) -> Unit = {},
    onQueryMagiskDb: (String) -> Unit = {},
    onRefreshIntegrity: () -> Unit = {},
    onBackupPartition: (String) -> Unit = {},
    onRefreshMagiskLogs: () -> Unit = {},
    onRebootDevice: (RebootTarget) -> Unit = {},
    onRefreshHealth: () -> Unit,
    onDispatchTermux: (String) -> Unit,
    onRefreshModules: () -> Unit,
    onToggleModule: (String, Boolean) -> Unit,
    onInstallBootHook: () -> Unit,
    onRemoveBootHook: () -> Unit,
    onScanLocalModels: () -> Unit,
    onApplyBenchmarkRecommendation: (BenchmarkRecommendation) -> Unit = {},
    onRecordBenchmarkRaw: (String, String) -> Boolean = { _, _ -> false },
    onRecordBenchmarkManual: (String, Float, Float) -> Unit = { _, _, _ -> },
    onDeleteBenchmark: (Long) -> Unit = {},
    onRefreshDaemonLogs: () -> Unit = {},
    onAnalyzeLogWithLocalLlama: (String) -> Unit = {},
    onClearLocalAiAnalysis: () -> Unit = {},
    onInspectScript: (String, String) -> Unit,
    onCopyScript: (String, String) -> Unit,
    onResetTasks: () -> Unit,
    onCopyAudit: (String) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onExportEncryptedJson: () -> Unit = {},
    onImportEncryptedJson: () -> Unit = {},
    onExportDiagnostics: () -> Unit = {},
    onExportRedactedDiagnostics: () -> Unit = {},
    auditVerification: AuditChainVerification? = null,
    onVerifyAuditChain: () -> Unit = {},
    moduleConflicts: List<ModuleConflict> = emptyList(),
    driftReport: SystemDriftReport? = null,
    pendingZipInspection: ModuleZipInspection? = null,
    onScanConflicts: () -> Unit = {},
    onCheckDrift: () -> Unit = {},
    onConfirmInstallInspectedZip: () -> Unit = {},
    onDismissZipInspection: () -> Unit = {},
    onExportMarkdown: () -> Unit,
    modifier: Modifier = Modifier
) {
    var segment by remember { mutableIntStateOf(0) }

    LaunchedEffect(requestedSegment) {
        requestedSegment?.let { target ->
            segment = target.coerceIn(0, 2)
            onConsumeRequestedSegment()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(CardSurface)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Daemons", "Magisk Root", "Audit").forEachIndexed { index, label ->
                val selected = segment == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) SurfaceContainerHigh else CardSurface)
                        .clickable { segment = index }
                        .testTag("more_segment_$index"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) AccentIceBlue else TextSecondary,
                        maxLines = 1
                    )
                }
            }
        }

        when (segment) {
            0 -> ServicesScreen(
                daemons = daemons,
                daemonHealth = daemonHealth,
                deviceProfile = deviceProfile,
                tuningPlan = tuningPlan,
                isRootGranted = magiskStatus.isRootGranted,
                magiskModules = magiskModules,
                isLoadingModules = isLoadingModules,
                recommendedModels = recommendedModels,
                localModels = localModels,
                isScanningModels = isScanningModels,
                llamaBenchmarkCommand = llamaBenchmarkCommand,
                benchmarks = benchmarks,
                thermalInsight = thermalInsight,
                udsServerCode = udsServerCode,
                onRefreshHealth = onRefreshHealth,
                onDispatchTermux = onDispatchTermux,
                onRefreshModules = onRefreshModules,
                onToggleModule = onToggleModule,
                onInstallBootHook = onInstallBootHook,
                onRemoveBootHook = onRemoveBootHook,
                onScanLocalModels = onScanLocalModels,
                onApplyBenchmarkRecommendation = onApplyBenchmarkRecommendation,
                onRecordBenchmarkRaw = onRecordBenchmarkRaw,
                onRecordBenchmarkManual = onRecordBenchmarkManual,
                onDeleteBenchmark = onDeleteBenchmark,
                onInspectScript = onInspectScript,
                onCopyScript = onCopyScript,
                onLaunchTermux = onDispatchTermux,
                modifier = Modifier.weight(1f)
            )
            1 -> MagiskScreen(
                deviceProfile = deviceProfile,
                magiskStatus = magiskStatus,
                magiskModules = magiskModules,
                moduleSnapshots = moduleSnapshots,
                isBootloopGuardInstalled = isBootloopGuardInstalled,
                installedPackages = installedPackages,
                integrityChecks = integrityChecks,
                partitionBackupResult = partitionBackupResult,
                magiskLogLines = magiskLogLines,
                avcLogLines = avcLogLines,
                isLoadingModules = isLoadingModules,
                isInstallingModule = isInstallingModule,
                moduleInstallLog = moduleInstallLog,
                denyList = denyList,
                checkedRootSteps = checkedRootSteps,
                magiskDbOutput = magiskDbOutput,
                resetPropResult = resetPropResult,
                magiskBootScript = magiskBootScript,
                postFsDataTemplate = postFsDataTemplate,
                sepolicyTemplate = sepolicyTemplate,
                onRefreshStatus = onRefreshStatus,
                onRequestRoot = onRequestRoot,
                onLaunchMagisk = onLaunchMagisk,
                onToggleRootStep = onToggleRootStep,
                onToggleZygisk = onToggleZygisk,
                onToggleDenyListEnforced = onToggleDenyListEnforced,
                onRefreshDenyList = onRefreshDenyList,
                onRefreshInstalledPackages = onRefreshInstalledPackages,
                onAddDenyList = onAddDenyList,
                onRemoveDenyList = onRemoveDenyList,
                onRefreshModules = onRefreshModules,
                onToggleModule = onToggleModule,
                onToggleModuleRemove = onToggleModuleRemove,
                onPickModuleZip = onPickModuleZip,
                onClearModuleInstallLog = onClearModuleInstallLog,
                onRemoveAllModules = onRemoveAllModules,
                onCaptureModuleSnapshot = onCaptureModuleSnapshot,
                onRestoreModuleSnapshot = onRestoreModuleSnapshot,
                onToggleBootloopGuard = onToggleBootloopGuard,
                onInstallServiceDHook = onInstallBootHook,
                onRemoveServiceDHook = onRemoveBootHook,
                onInstallPostFsDataHook = onInstallPostFsDataHook,
                onRemovePostFsDataHook = onRemovePostFsDataHook,
                onReadResetProp = onReadResetProp,
                onSetResetProp = onSetResetProp,
                onDeleteResetProp = onDeleteResetProp,
                onQueryMagiskDb = onQueryMagiskDb,
                onRefreshIntegrity = onRefreshIntegrity,
                onBackupPartition = onBackupPartition,
                onRefreshMagiskLogs = onRefreshMagiskLogs,
                onAnalyzeLogWithLocalLlama = onAnalyzeLogWithLocalLlama,
                onRebootDevice = onRebootDevice,
                onCopyText = onCopyScript,
                onInspectScript = onInspectScript,
                moduleConflicts = moduleConflicts,
                driftReport = driftReport,
                pendingZipInspection = pendingZipInspection,
                onScanConflicts = onScanConflicts,
                onCheckDrift = onCheckDrift,
                onConfirmInstallInspectedZip = onConfirmInstallInspectedZip,
                onDismissZipInspection = onDismissZipInspection,
                modifier = Modifier.weight(1f)
            )
            else -> AuditLogScreen(
                tasks = tasks,
                tuningPlan = tuningPlan,
                mcpAuditLog = mcpAuditLog,
                daemonLogLines = daemonLogLines,
                systemLogLines = systemLogLines,
                isLoadingDaemonLogs = isLoadingDaemonLogs,
                localAiAnalysis = localAiAnalysis,
                isAnalyzingLog = isAnalyzingLog,
                onRefreshDaemonLogs = onRefreshDaemonLogs,
                onAnalyzeLogWithLocalLlama = onAnalyzeLogWithLocalLlama,
                onClearLocalAiAnalysis = onClearLocalAiAnalysis,
                auditVerification = auditVerification,
                onVerifyAuditChain = onVerifyAuditChain,
                onExportRedactedDiagnostics = onExportRedactedDiagnostics,
                onResetTasks = onResetTasks,
                onCopyAudit = onCopyAudit,
                onExportJson = onExportJson,
                onImportJson = onImportJson,
                onExportEncryptedJson = onExportEncryptedJson,
                onImportEncryptedJson = onImportEncryptedJson,
                onExportDiagnostics = onExportDiagnostics,
                onExportMarkdown = onExportMarkdown,
                dynamicColorEnabled = dynamicColorEnabled,
                onToggleDynamicColor = onToggleDynamicColor,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
