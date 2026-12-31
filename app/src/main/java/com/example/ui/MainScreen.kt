package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.CommandPaletteDialog
import com.example.ui.components.CommandPaletteEntry
import com.example.ui.components.ReadinessItem
import com.example.data.local.IdempotentTaskEntity
import com.example.data.local.RunitDaemonEntity
import com.example.data.local.TabS9OptimizationEntity
import com.example.device.AdaptiveTuningPlan
import com.example.device.DeviceProfile
import com.example.device.ProfileAutomationRules
import com.example.device.TelemetrySample
import com.example.device.TuningMode
import com.example.edge.LocalGgufFile
import com.example.edge.RecommendedGgufModel
import com.example.mcp.McpApprovalRequest
import com.example.mcp.McpApprovalStatus
import com.example.mcp.McpAuditEntry
import com.example.mcp.McpServerConfig
import com.example.mcp.McpServerState
import com.example.root.MagiskDenyListEntry
import com.example.root.MagiskModuleInfo
import com.example.root.RebootTarget
import com.example.shizuku.SystemStatus
import com.example.shizuku.WirelessAdbDiscoveryState
import com.example.termux.DaemonHealthSnapshot
import com.example.ui.components.DryRunPreviewDialog
import com.example.ui.components.ExecutionOutputDialog
import com.example.ui.components.ScriptPreviewModal
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DeXOptimizerScreen
import com.example.ui.screens.McpHubScreen
import com.example.ui.screens.MoreScreen
import com.example.ui.screens.TasksScreen
import com.example.ui.theme.AccentIceBlue
import com.example.ui.theme.AccentPeriwinkle
import com.example.ui.theme.CardSurface
import com.example.ui.theme.DarkAccentText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SurfaceContainerHigh
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

enum class AppDestination(val title: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    TASKS("Tasks", Icons.Default.PlayArrow),
    TUNE("Tune", Icons.Default.Tune),
    MCP("MCP", Icons.Default.Hub),
    MORE("More", Icons.Default.MoreHoriz)
}

@Composable
fun MainScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val systemStatus by viewModel.systemStatus.collectAsStateWithLifecycle()
    val deviceProfile by viewModel.deviceProfile.collectAsStateWithLifecycle()
    val tuningPlan by viewModel.tuningPlan.collectAsStateWithLifecycle()
    val tuningMode by viewModel.tuningMode.collectAsStateWithLifecycle()
    val automationRules by viewModel.automationRules.collectAsStateWithLifecycle()
    val activeRuleNotice by viewModel.activeRuleNotice.collectAsStateWithLifecycle()
    val telemetryHistory by viewModel.telemetryHistory.collectAsStateWithLifecycle()
    val daemonHealth by viewModel.daemonHealth.collectAsStateWithLifecycle()
    val magiskModules by viewModel.magiskModules.collectAsStateWithLifecycle()
    val isLoadingModules by viewModel.isLoadingModules.collectAsStateWithLifecycle()
    val mdnsState by viewModel.mdnsState.collectAsStateWithLifecycle()
    val recommendedModels by viewModel.recommendedModels.collectAsStateWithLifecycle()
    val localModels by viewModel.localModels.collectAsStateWithLifecycle()
    val isScanningModels by viewModel.isScanningModels.collectAsStateWithLifecycle()
    val hasGovernorSnapshot by viewModel.hasGovernorSnapshot.collectAsStateWithLifecycle()
    val dryRunTask by viewModel.dryRunTask.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val daemons by viewModel.daemons.collectAsStateWithLifecycle()
    val optimizations by viewModel.optimizations.collectAsStateWithLifecycle()
    val lastExecution by viewModel.lastExecution.collectAsStateWithLifecycle()
    val isExecutingBatch by viewModel.isExecutingBatch.collectAsStateWithLifecycle()
    val previewScript by viewModel.previewScript.collectAsStateWithLifecycle()
    val feedbackMessage by viewModel.feedbackMessage.collectAsStateWithLifecycle()
    val mcpConfig by viewModel.mcpConfig.collectAsStateWithLifecycle()
    val mcpServerState by viewModel.mcpServerState.collectAsStateWithLifecycle()
    val mcpApprovals by viewModel.mcpApprovals.collectAsStateWithLifecycle()
    val mcpAuditLog by viewModel.mcpAuditLog.collectAsStateWithLifecycle()
    val watchdogStatus by viewModel.watchdogStatus.collectAsStateWithLifecycle()
    val savedProfiles by viewModel.savedProfiles.collectAsStateWithLifecycle()
    val benchmarks by viewModel.benchmarks.collectAsStateWithLifecycle()
    val pipelines by viewModel.pipelines.collectAsStateWithLifecycle()
    val pipelineRunState by viewModel.pipelineRunState.collectAsStateWithLifecycle()
    val daemonLogLines by viewModel.daemonLogLines.collectAsStateWithLifecycle()
    val isLoadingDaemonLogs by viewModel.isLoadingDaemonLogs.collectAsStateWithLifecycle()
    val requestedTabIndex by viewModel.requestedTabIndex.collectAsStateWithLifecycle()
    val requestedMoreSegment by viewModel.requestedMoreSegment.collectAsStateWithLifecycle()
    val magiskDenyList by viewModel.magiskDenyList.collectAsStateWithLifecycle()
    val checkedRootSteps by viewModel.checkedRootSteps.collectAsStateWithLifecycle()
    val magiskDbOutput by viewModel.magiskDbOutput.collectAsStateWithLifecycle()
    val resetPropResult by viewModel.resetPropResult.collectAsStateWithLifecycle()
    val moduleInstallLog by viewModel.moduleInstallLog.collectAsStateWithLifecycle()
    val isInstallingModule by viewModel.isInstallingModule.collectAsStateWithLifecycle()
    val moduleSnapshots by viewModel.moduleSnapshots.collectAsStateWithLifecycle()
    val isBootloopGuardInstalled by viewModel.isBootloopGuardInstalled.collectAsStateWithLifecycle()
    val installedPackages by viewModel.installedPackages.collectAsStateWithLifecycle()
    val integrityChecks by viewModel.integrityChecks.collectAsStateWithLifecycle()
    val partitionBackupResult by viewModel.partitionBackupResult.collectAsStateWithLifecycle()
    val magiskLogLines by viewModel.magiskLogLines.collectAsStateWithLifecycle()
    val avcLogLines by viewModel.avcLogLines.collectAsStateWithLifecycle()
    val dynamicColorEnabled by viewModel.dynamicColorEnabled.collectAsStateWithLifecycle()
    val isShellStreaming by viewModel.isShellStreaming.collectAsStateWithLifecycle()
    val triggerRecipes by viewModel.triggerRecipes.collectAsStateWithLifecycle()
    val scheduledMaintenance by viewModel.scheduledMaintenance.collectAsStateWithLifecycle()
    val shellHistory by viewModel.shellHistory.collectAsStateWithLifecycle()
    val shellOutput by viewModel.shellOutput.collectAsStateWithLifecycle()
    val thermalInsight by viewModel.thermalInsight.collectAsStateWithLifecycle()
    val localAiAnalysis by viewModel.localAiAnalysis.collectAsStateWithLifecycle()
    val isAnalyzingLog by viewModel.isAnalyzingLog.collectAsStateWithLifecycle()
    val pendingApprovalCount = mcpApprovals.count { it.status == McpApprovalStatus.PENDING && !it.isExpired }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.toggleMcpServer()
    }
    val onToggleMcpWithPermission: () -> Unit = {
        val shouldRequest = !mcpServerState.isRunning &&
            mcpConfig.foregroundServiceEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (shouldRequest) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.toggleMcpServer()
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    var selectedIndex by rememberSaveable { mutableIntStateOf(0) }
    var activeExecutionResult by remember { mutableStateOf(false) }
    var showExportPassphraseDialog by remember { mutableStateOf(false) }
    var pendingExportPassphrase by remember { mutableStateOf<String?>(null) }
    var pendingEncryptedImportPayload by remember { mutableStateOf<String?>(null) }
    var showCommandPalette by remember { mutableStateOf(false) }
    val pendingBundleDiff by viewModel.pendingBundleDiff.collectAsStateWithLifecycle()

    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(viewModel.exportBundleJson().toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                viewModel.notifyMessage("Exported JSON config bundle.")
            }.onFailure { err ->
                viewModel.notifyMessage("Export failed: ${err.message}")
            }
        }
    }

    val exportEncryptedLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val passphrase = pendingExportPassphrase
        pendingExportPassphrase = null
        if (uri != null && !passphrase.isNullOrBlank()) {
            viewModel.exportEncryptedBundle(passphrase).onSuccess { envelope ->
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(envelope.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    viewModel.notifyMessage("Exported AES-256-GCM encrypted backup.")
                }.onFailure { err ->
                    viewModel.notifyMessage("Encrypted export failed: ${err.message}")
                }
            }.onFailure { err ->
                viewModel.notifyMessage("Encryption failed: ${err.message}")
            }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.onSuccess { text ->
                if (!text.isNullOrBlank()) viewModel.previewBundleRestoreDiff(text)
                else viewModel.notifyMessage("Selected file is empty.")
            }.onFailure { err ->
                viewModel.notifyMessage("Import failed: ${err.message}")
            }
        }
    }

    val importEncryptedLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.onSuccess { text ->
                if (!text.isNullOrBlank()) pendingEncryptedImportPayload = text
                else viewModel.notifyMessage("Selected file is empty.")
            }.onFailure { err ->
                viewModel.notifyMessage("Encrypted import failed: ${err.message}")
            }
        }
    }

    val exportDiagnosticsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(viewModel.buildDiagnosticsReport().toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                viewModel.notifyMessage("Exported redacted diagnostics report.")
            }.onFailure { err ->
                viewModel.notifyMessage("Diagnostics export failed: ${err.message}")
            }
        }
    }

    val exportMarkdownLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(viewModel.buildMarkdownAuditReport().toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                viewModel.notifyMessage("Exported Markdown audit report.")
            }.onFailure { err ->
                viewModel.notifyMessage("Markdown export failed: ${err.message}")
            }
        }
    }

    val exportRedactedDiagnosticsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(viewModel.buildRedactedDiagnosticsBundle().toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                viewModel.notifyMessage("Exported redacted JSON diagnostics report.")
            }.onFailure { err ->
                viewModel.notifyMessage("Redacted export failed: ${err.message}")
            }
        }
    }

    val pickModuleZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.inspectMagiskZipFromUri(uri)
        }
    }

    LaunchedEffect(requestedTabIndex) {
        requestedTabIndex?.let { tab ->
            selectedIndex = tab.coerceIn(0, AppDestination.entries.lastIndex)
            viewModel.clearRequestedTab()
        }
    }

    LaunchedEffect(feedbackMessage) {
        feedbackMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearFeedbackMessage()
        }
    }

    LaunchedEffect(lastExecution) {
        if (lastExecution != null) activeExecutionResult = true
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .statusBarsPadding()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.isCtrlPressed || event.isMetaPressed) &&
                    event.key == Key.K
                ) {
                    showCommandPalette = !showCommandPalette
                    true
                } else {
                    false
                }
            }
    ) {
        val isExpandedLayout = maxWidth >= 720.dp

        if (isExpandedLayout) {
            Scaffold(
                containerColor = ObsidianBg,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    NavigationRail(
                        containerColor = CardSurface,
                        contentColor = TextPrimary,
                        modifier = Modifier
                            .fillMaxHeight()
                            .navigationBarsPadding(),
                        header = {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = null,
                                tint = AccentPeriwinkle,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    ) {
                        AppDestination.entries.forEachIndexed { index, destination ->
                            NavigationRailItem(
                                selected = selectedIndex == index,
                                onClick = { selectedIndex = index },
                                icon = { NavIcon(destination, pendingApprovalCount) },
                                label = { Text(destination.title) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = AccentIceBlue,
                                    selectedTextColor = AccentIceBlue,
                                    indicatorColor = SurfaceContainerHigh,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag("nav_rail_${destination.name.lowercase()}")
                            )
                        }
                    }

                    Box(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Box(modifier = Modifier.widthIn(max = 980.dp).fillMaxSize()) {
                            ScreenContent(
                                selectedIndex, viewModel, systemStatus, deviceProfile, tuningPlan,
                                tuningMode, automationRules, activeRuleNotice, telemetryHistory,
                                daemonHealth, magiskModules, isLoadingModules, mdnsState,
                                requestedMoreSegment = requestedMoreSegment,
                                magiskDenyList = magiskDenyList,
                                checkedRootSteps = checkedRootSteps,
                                magiskDbOutput = magiskDbOutput,
                                resetPropResult = resetPropResult,
                                moduleInstallLog = moduleInstallLog,
                                isInstallingModule = isInstallingModule,
                                moduleSnapshots = moduleSnapshots,
                                isBootloopGuardInstalled = isBootloopGuardInstalled,
                                installedPackages = installedPackages,
                                integrityChecks = integrityChecks,
                                partitionBackupResult = partitionBackupResult,
                                magiskLogLines = magiskLogLines,
                                avcLogLines = avcLogLines,
                                dynamicColorEnabled = dynamicColorEnabled,
                                isShellStreaming = isShellStreaming,
                                recommendedModels = recommendedModels,
                                localModels = localModels,
                                isScanningModels = isScanningModels,
                                hasGovernorSnapshot = hasGovernorSnapshot,
                                tasks = tasks,
                                daemons = daemons,
                                optimizations = optimizations,
                                isExecutingBatch = isExecutingBatch,
                                mcpConfig = mcpConfig,
                                mcpServerState = mcpServerState,
                                mcpApprovals = mcpApprovals,
                                mcpAuditLog = mcpAuditLog,
                                watchdogStatus = watchdogStatus,
                                savedProfiles = savedProfiles,
                                benchmarks = benchmarks,
                                pipelines = pipelines,
                                pipelineRunState = pipelineRunState,
                                daemonLogLines = daemonLogLines,
                                isLoadingDaemonLogs = isLoadingDaemonLogs,
                                triggerRecipes = triggerRecipes,
                                scheduledMaintenance = scheduledMaintenance,
                                shellHistory = shellHistory,
                                shellOutput = shellOutput,
                                thermalInsight = thermalInsight,
                                localAiAnalysis = localAiAnalysis,
                                isAnalyzingLog = isAnalyzingLog,
                                onToggleMcpServer = onToggleMcpWithPermission,
                                onPickModuleZip = {
                                    pickModuleZipLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                                },
                                onExportJson = { exportJsonLauncher.launch("shizuku_edge_config.json") },
                                onImportJson = { importJsonLauncher.launch(arrayOf("application/json", "text/*")) },
                                onExportEncryptedJson = { showExportPassphraseDialog = true },
                                onImportEncryptedJson = { importEncryptedLauncher.launch(arrayOf("application/json", "text/*")) },
                                onExportDiagnostics = { exportDiagnosticsLauncher.launch("shizuku_edge_diagnostics.txt") },
                                onExportRedactedDiagnostics = { exportRedactedDiagnosticsLauncher.launch("shizuku_edge_redacted_diagnostics.json") },
                                onOpenCommandPalette = { showCommandPalette = true },
                                onExportMarkdown = { exportMarkdownLauncher.launch("shizuku_edge_audit.md") }
                            )
                        }
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = ObsidianBg,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    NavigationBar(
                        containerColor = CardSurface,
                        contentColor = TextPrimary,
                        modifier = Modifier.navigationBarsPadding()
                    ) {
                        AppDestination.entries.forEachIndexed { index, destination ->
                            NavigationBarItem(
                                selected = selectedIndex == index,
                                onClick = { selectedIndex = index },
                                icon = { NavIcon(destination, pendingApprovalCount) },
                                label = { Text(destination.title) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = AccentIceBlue,
                                    selectedTextColor = AccentIceBlue,
                                    indicatorColor = SurfaceContainerHigh,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag("nav_bar_${destination.name.lowercase()}")
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    ScreenContent(
                        selectedIndex, viewModel, systemStatus, deviceProfile, tuningPlan,
                        tuningMode, automationRules, activeRuleNotice, telemetryHistory,
                        daemonHealth, magiskModules, isLoadingModules, mdnsState,
                        requestedMoreSegment = requestedMoreSegment,
                        magiskDenyList = magiskDenyList,
                        checkedRootSteps = checkedRootSteps,
                        magiskDbOutput = magiskDbOutput,
                        resetPropResult = resetPropResult,
                        moduleInstallLog = moduleInstallLog,
                        isInstallingModule = isInstallingModule,
                        moduleSnapshots = moduleSnapshots,
                        isBootloopGuardInstalled = isBootloopGuardInstalled,
                        installedPackages = installedPackages,
                        integrityChecks = integrityChecks,
                        partitionBackupResult = partitionBackupResult,
                        magiskLogLines = magiskLogLines,
                        avcLogLines = avcLogLines,
                        dynamicColorEnabled = dynamicColorEnabled,
                        isShellStreaming = isShellStreaming,
                        recommendedModels = recommendedModels,
                        localModels = localModels,
                        isScanningModels = isScanningModels,
                        hasGovernorSnapshot = hasGovernorSnapshot,
                        tasks = tasks,
                        daemons = daemons,
                        optimizations = optimizations,
                        isExecutingBatch = isExecutingBatch,
                        mcpConfig = mcpConfig,
                        mcpServerState = mcpServerState,
                        mcpApprovals = mcpApprovals,
                        mcpAuditLog = mcpAuditLog,
                        watchdogStatus = watchdogStatus,
                        savedProfiles = savedProfiles,
                        benchmarks = benchmarks,
                        pipelines = pipelines,
                        pipelineRunState = pipelineRunState,
                        daemonLogLines = daemonLogLines,
                        isLoadingDaemonLogs = isLoadingDaemonLogs,
                        triggerRecipes = triggerRecipes,
                        scheduledMaintenance = scheduledMaintenance,
                        shellHistory = shellHistory,
                        shellOutput = shellOutput,
                        thermalInsight = thermalInsight,
                        localAiAnalysis = localAiAnalysis,
                        isAnalyzingLog = isAnalyzingLog,
                        onToggleMcpServer = onToggleMcpWithPermission,
                        onPickModuleZip = {
                            pickModuleZipLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                        },
                        onExportJson = { exportJsonLauncher.launch("shizuku_edge_config.json") },
                        onImportJson = { importJsonLauncher.launch(arrayOf("application/json", "text/*")) },
                        onExportEncryptedJson = { showExportPassphraseDialog = true },
                        onImportEncryptedJson = { importEncryptedLauncher.launch(arrayOf("application/json", "text/*")) },
                        onExportDiagnostics = { exportDiagnosticsLauncher.launch("shizuku_edge_diagnostics.txt") },
                        onExportRedactedDiagnostics = { exportRedactedDiagnosticsLauncher.launch("shizuku_edge_redacted_diagnostics.json") },
                        onOpenCommandPalette = { showCommandPalette = true },
                        onExportMarkdown = { exportMarkdownLauncher.launch("shizuku_edge_audit.md") }
                    )
                }
            }
        }
    }

    if (showCommandPalette) {
        val entries = remember(tasks, magiskModules, mcpServerState.isRunning) {
            buildList {
                AppDestination.entries.forEachIndexed { idx, dest ->
                    add(
                        CommandPaletteEntry(
                            id = "nav_${dest.name.lowercase()}",
                            title = dest.title,
                            subtitle = "Open ${dest.title} screen",
                            category = "Navigate"
                        ) { selectedIndex = idx }
                    )
                }
                add(CommandPaletteEntry("act_refresh", "Refresh System Status", "Re-scan Shizuku, Root, Termux & hardware", "Action") { viewModel.refreshStatus() })
                add(CommandPaletteEntry("act_magisk_hub", "Open Magisk Root Center", "Modules, DenyList, hooks & root guide", "Navigate") { viewModel.requestMoreSegment(1) })
                add(CommandPaletteEntry("act_conflicts", "Scan Module Conflicts", "Check overlapping files & system.prop keys", "Safety") { viewModel.scanModuleConflicts() })
                add(CommandPaletteEntry("act_drift", "Check Configuration Drift", "Compare live state against latest snapshot", "Safety") { viewModel.evaluateSystemDrift() })
                add(CommandPaletteEntry("act_verify_audit", "Verify MCP Audit Chain", "Recompute SHA-256 chain links", "Security") { viewModel.verifyMcpAuditChain() })
                add(
                    CommandPaletteEntry(
                        id = "act_mcp_toggle",
                        title = if (mcpServerState.isRunning) "Stop MCP Server" else "Start MCP Server",
                        subtitle = mcpServerState.activeEndpoint,
                        category = "MCP"
                    ) { onToggleMcpWithPermission() }
                )
                tasks.take(10).forEach { task ->
                    add(CommandPaletteEntry("task_${task.idempotencyKey}", task.title, "Run idempotent task", "Task") { viewModel.executeTask(task) })
                }
                magiskModules.take(10).forEach { mod ->
                    add(CommandPaletteEntry("mod_${mod.id}", mod.name, "${mod.version} • ${if (mod.isEnabled) "Enabled" else "Disabled"}", "Module") { viewModel.requestMoreSegment(1) })
                }
            }
        }
        CommandPaletteDialog(
            entries = entries,
            onDismiss = { showCommandPalette = false }
        )
    }

    pendingBundleDiff?.let { (rawJson, diff) ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissBundleDiff() },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Preview Backup Restore", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(diff.summary(), color = if (diff.isValidBundle) MintGreen else TextSecondary, fontWeight = FontWeight.SemiBold)
                    if (diff.isValidBundle) {
                        Text("Tasks: +${diff.addedTasks} new, ${diff.overwrittenTasks} updated", color = TextSecondary)
                        Text("Pipelines: +${diff.addedPipelines} new, ${diff.overwrittenPipelines} updated", color = TextSecondary)
                        Text("Saved profiles in bundle: ${diff.addedProfiles}", color = TextSecondary)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissBundleDiff()
                        viewModel.importBundleJson(rawJson)
                    },
                    enabled = diff.isValidBundle,
                    colors = ButtonDefaults.buttonColors(containerColor = MintGreen, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_restore_bundle_button")
                ) { Text("Apply Restore", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                OutlinedButton(onClick = { viewModel.dismissBundleDiff() }, shape = RoundedCornerShape(50)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (activeExecutionResult && lastExecution != null) {
        ExecutionOutputDialog(
            result = lastExecution,
            onDismiss = { activeExecutionResult = false },
            onCopy = { viewModel.copyToClipboard("execution_output", it) }
        )
    }

    dryRunTask?.let { task ->
        DryRunPreviewDialog(
            title = task.title,
            commandScript = task.commandScript,
            verificationScript = task.verificationScript,
            sha256Hash = task.sha256Hash.ifBlank { viewModel.bridge.calculateSha256(task.commandScript) },
            activeBackend = systemStatus.activeExecutionBackend,
            onConfirmRun = { viewModel.confirmDryRun() },
            onDismiss = { viewModel.dismissDryRun() }
        )
    }

    previewScript?.let { (title, script) ->
        ScriptPreviewModal(
            title = title,
            script = script,
            onDismiss = { viewModel.clearPreviewScript() },
            onCopy = { viewModel.copyToClipboard(title, it) },
            onLaunchTermux = { viewModel.dispatchToTermux(it, background = false) }
        )
    }

    if (showExportPassphraseDialog) {
        var passphrase by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showExportPassphraseDialog = false },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Encrypt Backup Bundle", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Protected with PBKDF2-HMAC-SHA256 (120,000 iterations) and AES-256-GCM.",
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text("Passphrase (min 6 chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("export_passphrase_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingExportPassphrase = passphrase
                        showExportPassphraseDialog = false
                        exportEncryptedLauncher.launch("shizuku_edge_backup_encrypted.json")
                    },
                    enabled = passphrase.length >= 6,
                    colors = ButtonDefaults.buttonColors(containerColor = MintGreen, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_export_passphrase_button")
                ) {
                    Text("Continue", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showExportPassphraseDialog = false }, shape = RoundedCornerShape(50)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    pendingEncryptedImportPayload?.let { payload ->
        var passphrase by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingEncryptedImportPayload = null },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Decrypt Backup Bundle", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter the passphrase used to encrypt this backup.",
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text("Passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("import_passphrase_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.importEncryptedBundle(payload, passphrase)
                        pendingEncryptedImportPayload = null
                    },
                    enabled = passphrase.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = MintGreen, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_import_passphrase_button")
                ) {
                    Text("Decrypt & Import", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingEncryptedImportPayload = null }, shape = RoundedCornerShape(50)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun NavIcon(destination: AppDestination, pendingApprovalCount: Int) {
    if (destination == AppDestination.MCP && pendingApprovalCount > 0) {
        BadgedBox(badge = { Badge { Text("$pendingApprovalCount") } }) {
            Icon(destination.icon, contentDescription = destination.title)
        }
    } else {
        Icon(destination.icon, contentDescription = destination.title)
    }
}

@Composable
private fun ScreenContent(
    selectedIndex: Int,
    viewModel: MainViewModel,
    systemStatus: SystemStatus,
    deviceProfile: DeviceProfile?,
    tuningPlan: AdaptiveTuningPlan?,
    tuningMode: TuningMode,
    automationRules: ProfileAutomationRules,
    activeRuleNotice: String?,
    telemetryHistory: List<TelemetrySample>,
    daemonHealth: Map<String, DaemonHealthSnapshot>,
    magiskModules: List<MagiskModuleInfo>,
    isLoadingModules: Boolean,
    mdnsState: WirelessAdbDiscoveryState,
    requestedMoreSegment: Int?,
    magiskDenyList: List<MagiskDenyListEntry>,
    checkedRootSteps: Set<String>,
    magiskDbOutput: List<String>,
    resetPropResult: String?,
    moduleInstallLog: String?,
    isInstallingModule: Boolean,
    moduleSnapshots: List<com.example.root.ModuleSnapshot>,
    isBootloopGuardInstalled: Boolean,
    installedPackages: List<String>,
    integrityChecks: List<com.example.root.IntegrityCheckItem>,
    partitionBackupResult: String?,
    magiskLogLines: List<String>,
    avcLogLines: List<String>,
    dynamicColorEnabled: Boolean,
    isShellStreaming: Boolean,
    recommendedModels: List<RecommendedGgufModel>,
    localModels: List<LocalGgufFile>,
    isScanningModels: Boolean,
    hasGovernorSnapshot: Boolean,
    tasks: List<IdempotentTaskEntity>,
    daemons: List<RunitDaemonEntity>,
    optimizations: List<TabS9OptimizationEntity>,
    isExecutingBatch: Boolean,
    mcpConfig: McpServerConfig,
    mcpServerState: McpServerState,
    mcpApprovals: List<McpApprovalRequest>,
    mcpAuditLog: List<McpAuditEntry>,
    watchdogStatus: com.example.shizuku.WatchdogStatus,
    savedProfiles: List<com.example.data.local.SavedDeviceProfileEntity>,
    benchmarks: List<com.example.data.local.LlamaBenchmarkEntity>,
    pipelines: List<com.example.workflow.WorkflowPipeline>,
    pipelineRunState: com.example.workflow.PipelineRunState,
    daemonLogLines: List<String>,
    isLoadingDaemonLogs: Boolean,
    triggerRecipes: List<com.example.workflow.TriggerRecipe>,
    scheduledMaintenance: com.example.system.ScheduledMaintenanceConfig,
    shellHistory: List<String>,
    shellOutput: String,
    thermalInsight: com.example.edge.ThermalTrendInsight?,
    localAiAnalysis: String?,
    isAnalyzingLog: Boolean,
    onToggleMcpServer: () -> Unit,
    onPickModuleZip: () -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onExportEncryptedJson: () -> Unit,
    onImportEncryptedJson: () -> Unit,
    onExportDiagnostics: () -> Unit,
    onExportRedactedDiagnostics: () -> Unit = {},
    onOpenCommandPalette: () -> Unit = {},
    onExportMarkdown: () -> Unit
) {
    val mcpAuditVerification by viewModel.mcpAuditVerification.collectAsStateWithLifecycle()
    val moduleConflicts by viewModel.moduleConflicts.collectAsStateWithLifecycle()
    val driftReport by viewModel.driftReport.collectAsStateWithLifecycle()
    val pendingZipInspection by viewModel.pendingZipInspection.collectAsStateWithLifecycle()
    val readinessDismissed by viewModel.readinessDismissed.collectAsStateWithLifecycle()
    when (selectedIndex) {
        0 -> DashboardScreen(
            systemStatus = systemStatus,
            deviceProfile = deviceProfile,
            tuningPlan = tuningPlan,
            tuningMode = tuningMode,
            automationRules = automationRules,
            activeRuleNotice = activeRuleNotice,
            telemetryHistory = telemetryHistory,
            thermalInsight = thermalInsight,
            mdnsState = mdnsState,
            watchdogStatus = watchdogStatus,
            savedProfiles = savedProfiles,
            triggerRecipes = triggerRecipes,
            pipelines = pipelines,
            scheduledMaintenance = scheduledMaintenance,
            isExecutingBatch = isExecutingBatch,
            onRefresh = { viewModel.refreshStatus() },
            onSetTuningMode = { viewModel.setTuningMode(it) },
            onUpdateAutomationRules = { viewModel.updateAutomationRules(it) },
            onToggleWatchdog = { viewModel.setWatchdogEnabled(it) },
            onSaveProfile = { viewModel.saveCurrentDeviceProfile(it) },
            onApplyProfile = { viewModel.applySavedDeviceProfile(it) },
            onDeleteProfile = { viewModel.deleteSavedDeviceProfile(it) },
            onAddRecipe = { name, trigger, threshold, action, target ->
                viewModel.addTriggerRecipe(name, trigger, threshold, action, target)
            },
            onToggleRecipe = { id, enabled -> viewModel.toggleTriggerRecipe(id, enabled) },
            onDeleteRecipe = { viewModel.deleteTriggerRecipe(it) },
            onUpdateScheduledMaintenance = { viewModel.updateScheduledMaintenance(it) },
            onToggleMdnsDiscovery = { viewModel.toggleMdnsDiscovery() },
            onRequestShizukuPermission = { viewModel.requestShizukuPermission() },
            onRequestMagiskRoot = { viewModel.requestMagiskRoot() },
            onLaunchMagisk = { viewModel.launchMagisk() },
            onOpenMagiskHub = { viewModel.requestMoreSegment(1) },
            onInspectScript = { title, script -> viewModel.setPreviewScript(title, script) },
            onExecuteAll = { viewModel.executeAllPending() },
            onLaunchTermux = { viewModel.launchTermux() },
            onLaunchShizuku = { viewModel.launchShizuku() },
            onCopyScript = { label, script -> viewModel.copyToClipboard(label, script) },
            onGeneratePairingCmd = { pairPort, code, connectPort ->
                viewModel.generatePairingCommands(pairPort, code, connectPort)
            },
            masterScript = viewModel.getMasterScript(),
            magiskBootScript = viewModel.getMagiskBootScript(),
            showReadinessCard = !readinessDismissed,
            readinessItems = listOf(
                ReadinessItem("shizuku", "Shizuku Service", systemStatus.isShizukuRunning && systemStatus.isShizukuPermissionGranted, "Grant") { viewModel.requestShizukuPermission() },
                ReadinessItem("root", "Root / Magisk", systemStatus.magiskStatus.isRootGranted, "Setup") { viewModel.requestMoreSegment(1) },
                ReadinessItem("guard", "Bootloop Recovery Guard", isBootloopGuardInstalled, "Enable") { viewModel.requestMoreSegment(1) },
                ReadinessItem("termux", "Termux Bridge", systemStatus.isTermuxInstalled, "Check") { viewModel.launchTermux() },
                ReadinessItem("mcp", "MCP Hub Server", mcpServerState.isRunning, "Start") { onToggleMcpServer() }
            ),
            onDismissReadiness = { viewModel.dismissReadinessCard() },
            onOpenCommandPalette = onOpenCommandPalette
        )
        1 -> TasksScreen(
            tasks = tasks,
            pipelines = pipelines,
            pipelineRunState = pipelineRunState,
            shellHistory = shellHistory,
            shellOutput = shellOutput,
            isShellStreaming = isShellStreaming,
            onRunPipeline = { viewModel.runWorkflowPipeline(it) },
            onCreatePipeline = { name, desc, keys, stopOnErr, rollback ->
                viewModel.createWorkflowPipeline(name, desc, keys, stopOnErr, rollback)
            },
            onDeletePipeline = { viewModel.deleteWorkflowPipeline(it) },
            onExecuteTask = { viewModel.executeTask(it) },
            onDryRunTask = { viewModel.requestDryRun(it) },
            onCreateCustomTask = { title, desc, cmd, verify ->
                viewModel.createCustomTask(title, desc, cmd, verify)
            },
            onDeleteCustomTask = { viewModel.deleteCustomTask(it) },
            onRunInteractiveShell = { cmd, backend -> viewModel.runInteractiveShell(cmd, backend) },
            onStopStreamingShell = { viewModel.stopStreamingShell() },
            onInspectScript = { title, script -> viewModel.setPreviewScript(title, script) },
            onCopyScript = { label, script -> viewModel.copyToClipboard(label, script) },
            onLaunchTermuxWithScript = { viewModel.dispatchToTermux(it, background = false) },
            onResetTasks = { viewModel.resetAllTasks() }
        )
        2 -> DeXOptimizerScreen(
            optimizations = optimizations,
            deviceProfile = deviceProfile,
            tuningPlan = tuningPlan,
            hasSnapshot = hasGovernorSnapshot,
            onCaptureSnapshot = { viewModel.captureGovernorSnapshot() },
            onRollbackSnapshot = { viewModel.rollbackGovernorSnapshot() },
            onToggleOptimization = { viewModel.toggleOptimization(it) },
            onCopyCommand = { label, cmd -> viewModel.copyToClipboard(label, cmd) }
        )
        3 -> McpHubScreen(
            config = mcpConfig,
            serverState = mcpServerState,
            approvalRequests = mcpApprovals,
            auditLog = mcpAuditLog,
            auditVerification = mcpAuditVerification,
            isKeystoreEncrypted = viewModel.isKeystoreEncrypted(),
            isMdnsAdvertising = viewModel.isMcpMdnsAdvertising(),
            onToggleServer = onToggleMcpServer,
            onUpdatePort = { viewModel.updateMcpPort(it) },
            onToggleAllowLan = { viewModel.toggleMcpAllowLan(it) },
            onToggleAutoStart = { viewModel.toggleMcpAutoStart(it) },
            onToggleForegroundService = { viewModel.toggleMcpForegroundService(it) },
            onToggleExternalIntents = { viewModel.toggleMcpExternalIntents(it) },
            onToggleRequireHmac = { viewModel.toggleMcpRequireHmac(it) },
            onToggleRequireDeviceAuth = { viewModel.toggleMcpRequireDeviceAuth(it) },
            onVerifyAuditChain = { viewModel.verifyMcpAuditChain() },
            onUpdateAllowedIps = { viewModel.updateMcpAllowedIps(it) },
            onUpdateRateLimit = { viewModel.updateMcpRateLimit(it) },
            onAddClientToken = { label, scopes, ttlHours ->
                val created = viewModel.addMcpClientToken(label, scopes, ttlHours)
                viewModel.copyToClipboard("${created.label} MCP Token", created.token)
            },
            onRevokeClientToken = { viewModel.revokeMcpClientToken(it) },
            onRotateToken = { viewModel.rotateMcpToken() },
            onSetToolPolicy = { tool, policy -> viewModel.setMcpToolPolicy(tool, policy) },
            onApproveRequest = { viewModel.approveMcpRequest(it) },
            onDenyRequest = { viewModel.denyMcpRequest(it) },
            onClearAuditLog = { viewModel.clearMcpAuditLog() },
            onCopyText = { label, text -> viewModel.copyToClipboard(label, text) },
            onInspectScript = { title, script -> viewModel.setPreviewScript(title, script) },
            onInspectTlsSnippet = {
                viewModel.setPreviewScript("Termux HTTPS Reverse Proxy (Caddy)", viewModel.getMcpTlsSnippet())
            },
            onDispatchTermux = { script -> viewModel.dispatchToTermux(script, background = false) }
        )
        4 -> {
            val sysLines = listOfNotNull(
                "Backend: ${systemStatus.activeExecutionBackend}",
                "Shizuku running=${systemStatus.isShizukuRunning} granted=${systemStatus.isShizukuPermissionGranted}",
                "Root manager=${systemStatus.magiskStatus.managerName} granted=${systemStatus.magiskStatus.isRootGranted}",
                "Watchdog: ${watchdogStatus.lastEventMessage}",
                deviceProfile?.let { "Device: ${it.displayName} RAM ${it.memory.usedRamPercent}% ${it.thermalPower.batteryTempCelsius}C" }
            )
            MoreScreen(
                daemons = daemons,
                daemonHealth = daemonHealth,
                deviceProfile = deviceProfile,
                tuningPlan = tuningPlan,
                magiskStatus = systemStatus.magiskStatus,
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
                denyList = magiskDenyList,
                checkedRootSteps = checkedRootSteps,
                magiskDbOutput = magiskDbOutput,
                resetPropResult = resetPropResult,
                magiskBootScript = viewModel.getMagiskBootScript(),
                postFsDataTemplate = viewModel.getPostFsDataHookTemplate(),
                sepolicyTemplate = viewModel.getSepolicyTemplate(),
                recommendedModels = recommendedModels,
                localModels = localModels,
                isScanningModels = isScanningModels,
                llamaBenchmarkCommand = viewModel.getLlamaBenchmarkCommand(),
                benchmarks = benchmarks,
                thermalInsight = thermalInsight,
                udsServerCode = viewModel.getUdsServerCode(),
                tasks = tasks,
                mcpAuditLog = mcpAuditLog,
                daemonLogLines = daemonLogLines,
                systemLogLines = sysLines,
                isLoadingDaemonLogs = isLoadingDaemonLogs,
                localAiAnalysis = localAiAnalysis,
                isAnalyzingLog = isAnalyzingLog,
                dynamicColorEnabled = dynamicColorEnabled,
                onToggleDynamicColor = { viewModel.setDynamicColorEnabled(it) },
                requestedSegment = requestedMoreSegment,
                onConsumeRequestedSegment = { viewModel.clearRequestedMoreSegment() },
                onRefreshStatus = { viewModel.refreshStatus() },
                onRequestRoot = { viewModel.requestMagiskRoot() },
                onLaunchMagisk = { viewModel.launchMagisk() },
                onToggleRootStep = { viewModel.toggleRootGuideStep(it) },
                onToggleZygisk = { viewModel.setZygiskEnabled(it) },
                onToggleDenyListEnforced = { viewModel.setDenyListEnforced(it) },
                onRefreshDenyList = { viewModel.refreshMagiskDenyList() },
                onRefreshInstalledPackages = { viewModel.refreshInstalledPackages() },
                onAddDenyList = { pkg, proc -> viewModel.addToDenyList(pkg, proc) },
                onRemoveDenyList = { pkg, proc -> viewModel.removeFromDenyList(pkg, proc) },
                onToggleModuleRemove = { id, remove -> viewModel.toggleModulePendingRemove(id, remove) },
                onPickModuleZip = onPickModuleZip,
                onClearModuleInstallLog = { viewModel.clearModuleInstallLog() },
                onRemoveAllModules = { viewModel.removeAllMagiskModules() },
                onCaptureModuleSnapshot = { viewModel.captureModuleSnapshot(it) },
                onRestoreModuleSnapshot = { viewModel.restoreModuleSnapshot(it) },
                onToggleBootloopGuard = { viewModel.toggleBootloopGuard(it) },
                onInstallPostFsDataHook = { viewModel.installPostFsDataHook() },
                onRemovePostFsDataHook = { viewModel.removePostFsDataHook() },
                onReadResetProp = { viewModel.readResetProp(it) },
                onSetResetProp = { name, value, noTrigger, persistent ->
                    viewModel.setResetProp(name, value, noTrigger, persistent)
                },
                onDeleteResetProp = { viewModel.deleteResetProp(it) },
                onQueryMagiskDb = { viewModel.queryMagiskDb(it) },
                onRefreshIntegrity = { viewModel.refreshIntegrityChecks() },
                onBackupPartition = { viewModel.backupPartition(it) },
                onRefreshMagiskLogs = { viewModel.refreshMagiskLogs() },
                onRebootDevice = { target: RebootTarget -> viewModel.rebootDevice(target) },
                onRefreshHealth = { viewModel.refreshDaemonHealth() },
                onDispatchTermux = { script -> viewModel.dispatchToTermux(script, background = false) },
                onRefreshModules = { viewModel.refreshMagiskModules() },
                onToggleModule = { id, enable -> viewModel.toggleMagiskModule(id, enable) },
                onInstallBootHook = { viewModel.installMagiskBootHook() },
                onRemoveBootHook = { viewModel.removeMagiskBootHook() },
                onScanLocalModels = { viewModel.scanLocalLlamaModels() },
                onApplyBenchmarkRecommendation = { viewModel.applyBenchmarkRecommendation(it) },
                onRecordBenchmarkRaw = { model, raw -> viewModel.recordLlamaBenchmarkFromRaw(model, raw) },
                onRecordBenchmarkManual = { model, pp, tg -> viewModel.recordLlamaBenchmark(model, pp, tg) },
                onDeleteBenchmark = { viewModel.deleteLlamaBenchmark(it) },
                onRefreshDaemonLogs = { viewModel.refreshDaemonLogs() },
                onAnalyzeLogWithLocalLlama = { viewModel.analyzeLogWithLocalLlama(it) },
                onClearLocalAiAnalysis = { viewModel.clearLocalAiAnalysis() },
                onInspectScript = { title, script -> viewModel.setPreviewScript(title, script) },
                onCopyScript = { label, script -> viewModel.copyToClipboard(label, script) },
                onResetTasks = { viewModel.resetAllTasks() },
                onCopyAudit = { viewModel.copyToClipboard("Audit Report", it) },
                onExportJson = onExportJson,
                onImportJson = onImportJson,
                onExportEncryptedJson = onExportEncryptedJson,
                onImportEncryptedJson = onImportEncryptedJson,
                onExportDiagnostics = onExportDiagnostics,
                onExportRedactedDiagnostics = onExportRedactedDiagnostics,
                auditVerification = mcpAuditVerification,
                onVerifyAuditChain = { viewModel.verifyMcpAuditChain() },
                moduleConflicts = moduleConflicts,
                driftReport = driftReport,
                pendingZipInspection = pendingZipInspection?.second,
                onScanConflicts = { viewModel.scanModuleConflicts() },
                onCheckDrift = { viewModel.evaluateSystemDrift() },
                onConfirmInstallInspectedZip = { viewModel.confirmInstallInspectedZip() },
                onDismissZipInspection = { viewModel.dismissZipInspection() },
                onExportMarkdown = onExportMarkdown
            )
        }
    }
}
