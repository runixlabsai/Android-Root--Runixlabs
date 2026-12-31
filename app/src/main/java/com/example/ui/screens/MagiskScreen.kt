package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.device.DeviceProfile
import com.example.root.IntegrityCheckItem
import com.example.root.MagiskDenyListEntry
import com.example.root.MagiskModuleInfo
import com.example.root.MagiskRootGuide
import com.example.root.MagiskStatus
import com.example.root.ModuleConflict
import com.example.root.ModuleSnapshot
import com.example.root.ModuleZipInspection
import com.example.root.RebootTarget
import com.example.root.SystemDriftReport
import com.example.ui.components.PageHeader
import com.example.ui.components.StatusPill
import com.example.ui.screens.magisk.MagiskDenyListCard
import com.example.ui.screens.magisk.MagiskGuideCard
import com.example.ui.screens.magisk.MagiskHeroCard
import com.example.ui.screens.magisk.MagiskHooksCard
import com.example.ui.screens.magisk.MagiskIntegrityAndBackupCard
import com.example.ui.screens.magisk.MagiskLogAndAvcCard
import com.example.ui.screens.magisk.MagiskModulesCard
import com.example.ui.screens.magisk.MagiskToolsCard
import com.example.ui.theme.AccentIceBlue
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CoralRed
import com.example.ui.theme.DarkAccentText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Modular Magisk / KernelSU / APatch Control Center & Full Root Guide.
 * Delegates dense cards to `com.example.ui.screens.magisk` for readability
 * and fast recompositions.
 */
@Composable
fun MagiskScreen(
    deviceProfile: DeviceProfile?,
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
    isInstallingModule: Boolean,
    moduleInstallLog: String?,
    denyList: List<MagiskDenyListEntry>,
    checkedRootSteps: Set<String>,
    magiskDbOutput: List<String>,
    resetPropResult: String?,
    magiskBootScript: String,
    postFsDataTemplate: String,
    sepolicyTemplate: String,
    onRefreshStatus: () -> Unit,
    onRequestRoot: () -> Unit,
    onLaunchMagisk: () -> Unit,
    onToggleRootStep: (String) -> Unit,
    onToggleZygisk: (Boolean) -> Unit,
    onToggleDenyListEnforced: (Boolean) -> Unit,
    onRefreshDenyList: () -> Unit,
    onRefreshInstalledPackages: () -> Unit = {},
    onAddDenyList: (pkg: String, proc: String) -> Unit,
    onRemoveDenyList: (pkg: String, proc: String) -> Unit,
    onRefreshModules: () -> Unit,
    onToggleModule: (String, Boolean) -> Unit,
    onToggleModuleRemove: (String, Boolean) -> Unit,
    onPickModuleZip: () -> Unit,
    onClearModuleInstallLog: () -> Unit,
    onRemoveAllModules: () -> Unit,
    onCaptureModuleSnapshot: (String) -> Unit = {},
    onRestoreModuleSnapshot: (ModuleSnapshot) -> Unit = {},
    onToggleBootloopGuard: (Boolean) -> Unit = {},
    onInstallServiceDHook: () -> Unit,
    onRemoveServiceDHook: () -> Unit,
    onInstallPostFsDataHook: () -> Unit,
    onRemovePostFsDataHook: () -> Unit,
    onReadResetProp: (String) -> Unit,
    onSetResetProp: (String, String, Boolean, Boolean) -> Unit,
    onDeleteResetProp: (String) -> Unit,
    onQueryMagiskDb: (String) -> Unit,
    onRefreshIntegrity: () -> Unit = {},
    onBackupPartition: (String) -> Unit = {},
    onRefreshMagiskLogs: () -> Unit = {},
    onAnalyzeLogWithLocalLlama: (String) -> Unit = {},
    onRebootDevice: (RebootTarget) -> Unit,
    onCopyText: (String, String) -> Unit,
    onInspectScript: (String, String) -> Unit,
    moduleConflicts: List<ModuleConflict> = emptyList(),
    driftReport: SystemDriftReport? = null,
    pendingZipInspection: ModuleZipInspection? = null,
    onScanConflicts: () -> Unit = {},
    onCheckDrift: () -> Unit = {},
    onConfirmInstallInspectedZip: () -> Unit = {},
    onDismissZipInspection: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val plan = remember(deviceProfile, magiskStatus) {
        MagiskRootGuide.buildPlan(deviceProfile, magiskStatus)
    }

    var expandGuide by remember { mutableStateOf(!magiskStatus.isRootGranted) }
    var expandDenyList by remember { mutableStateOf(magiskStatus.isRootGranted) }
    var expandModules by remember { mutableStateOf(magiskStatus.isRootGranted) }
    var expandHooks by remember { mutableStateOf(false) }
    var expandTools by remember { mutableStateOf(false) }
    var expandIntegrity by remember { mutableStateOf(false) }
    var expandLogs by remember { mutableStateOf(false) }

    var showRebootMenu by remember { mutableStateOf(false) }
    var pendingReboot by remember { mutableStateOf<RebootTarget?>(null) }
    var confirmRemoveAll by remember { mutableStateOf(false) }
    var pendingDeleteProp by remember { mutableStateOf<String?>(null) }
    var pendingBackupPartition by remember { mutableStateOf<String?>(null) }

    val heroBlock: @Composable () -> Unit = {
        MagiskHeroCard(
            magiskStatus = magiskStatus,
            plan = plan,
            onRefreshStatus = onRefreshStatus,
            onRequestRoot = onRequestRoot,
            onLaunchMagisk = onLaunchMagisk,
            onOpenRebootMenu = { showRebootMenu = true }
        )
    }

    val guideBlock: @Composable () -> Unit = {
        MagiskGuideCard(
            plan = plan,
            checkedSteps = checkedRootSteps,
            expanded = expandGuide,
            onToggleExpanded = { expandGuide = !expandGuide },
            onToggleRootStep = onToggleRootStep,
            onCopyText = onCopyText
        )
    }

    val denyListBlock: @Composable () -> Unit = {
        MagiskDenyListCard(
            magiskStatus = magiskStatus,
            denyList = denyList,
            installedPackages = installedPackages,
            expanded = expandDenyList,
            onToggleExpanded = { expandDenyList = !expandDenyList },
            onToggleZygisk = onToggleZygisk,
            onToggleDenyListEnforced = onToggleDenyListEnforced,
            onRefreshDenyList = onRefreshDenyList,
            onRefreshInstalledPackages = onRefreshInstalledPackages,
            onAddDenyList = onAddDenyList,
            onRemoveDenyList = onRemoveDenyList
        )
    }

    val modulesBlock: @Composable () -> Unit = {
        MagiskModulesCard(
            magiskStatus = magiskStatus,
            magiskModules = magiskModules,
            moduleSnapshots = moduleSnapshots,
            isBootloopGuardInstalled = isBootloopGuardInstalled,
            isLoadingModules = isLoadingModules,
            isInstallingModule = isInstallingModule,
            moduleInstallLog = moduleInstallLog,
            expanded = expandModules,
            onToggleExpanded = { expandModules = !expandModules },
            onRefreshModules = onRefreshModules,
            onToggleModule = onToggleModule,
            onToggleModuleRemove = onToggleModuleRemove,
            onPickModuleZip = onPickModuleZip,
            onClearModuleInstallLog = onClearModuleInstallLog,
            onConfirmRemoveAll = { confirmRemoveAll = true },
            onCaptureSnapshot = onCaptureModuleSnapshot,
            onRestoreSnapshot = onRestoreModuleSnapshot,
            onToggleBootloopGuard = onToggleBootloopGuard
        )
    }

    val hooksBlock: @Composable () -> Unit = {
        MagiskHooksCard(
            magiskStatus = magiskStatus,
            magiskBootScript = magiskBootScript,
            postFsDataTemplate = postFsDataTemplate,
            sepolicyTemplate = sepolicyTemplate,
            expanded = expandHooks,
            onToggleExpanded = { expandHooks = !expandHooks },
            onInstallServiceDHook = onInstallServiceDHook,
            onRemoveServiceDHook = onRemoveServiceDHook,
            onInstallPostFsDataHook = onInstallPostFsDataHook,
            onRemovePostFsDataHook = onRemovePostFsDataHook,
            onInspectScript = onInspectScript
        )
    }

    val toolsBlock: @Composable () -> Unit = {
        MagiskToolsCard(
            magiskStatus = magiskStatus,
            resetPropResult = resetPropResult,
            magiskDbOutput = magiskDbOutput,
            expanded = expandTools,
            onToggleExpanded = { expandTools = !expandTools },
            onReadResetProp = onReadResetProp,
            onSetResetProp = onSetResetProp,
            onConfirmDeleteProp = { pendingDeleteProp = it },
            onQueryMagiskDb = onQueryMagiskDb
        )
    }

    val integrityBlock: @Composable () -> Unit = {
        MagiskIntegrityAndBackupCard(
            magiskStatus = magiskStatus,
            integrityChecks = integrityChecks,
            backupResult = partitionBackupResult,
            expanded = expandIntegrity,
            onToggleExpanded = { expandIntegrity = !expandIntegrity },
            onRefreshIntegrity = onRefreshIntegrity,
            onRequestPartitionBackup = { pendingBackupPartition = it }
        )
    }

    val logsBlock: @Composable () -> Unit = {
        MagiskLogAndAvcCard(
            magiskStatus = magiskStatus,
            magiskLogLines = magiskLogLines,
            avcLines = avcLogLines,
            expanded = expandLogs,
            onToggleExpanded = { expandLogs = !expandLogs },
            onRefreshLogs = onRefreshMagiskLogs,
            onCopySepolicy = onCopyText,
            onAnalyzeWithLocalLlama = onAnalyzeLogWithLocalLlama
        )
    }

    val safetyIntelBlock: @Composable () -> Unit = {
        com.example.ui.components.SoftCard {
            Text("Safety Intelligence", color = TextPrimary, fontWeight = FontWeight.Bold)
            Text(
                text = "Detect overlapping module files/props and check post-boot drift against your latest snapshot.",
                color = TextSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onScanConflicts,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("magisk_scan_conflicts_button")
                ) {
                    Text("Scan Conflicts", color = AccentIceBlue)
                }
                OutlinedButton(
                    onClick = onCheckDrift,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("magisk_check_drift_button")
                ) {
                    Text("Check Drift", color = MintGreen)
                }
            }
            if (moduleConflicts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${moduleConflicts.size} conflict(s) found:", color = SafetyAmber, fontWeight = FontWeight.SemiBold)
                    moduleConflicts.take(6).forEach { conflict ->
                        Text("• ${conflict.summary()}", color = TextSecondary)
                    }
                }
            }
            driftReport?.let { report ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (report.hasDrift) "Drift Detected" else "Baseline Clean",
                        color = if (report.hasDrift) SafetyAmber else MintGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(report.summary(), color = TextSecondary)
                }
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isSplit = maxWidth >= 840.dp
        if (isSplit) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        PageHeader(
                            title = "Magisk Control Center",
                            subtitle = "Root readiness, full root steps, modules & CLI tools",
                            trailing = {
                                StatusPill(
                                    label = if (magiskStatus.isRootGranted) "Rooted" else "Guide",
                                    dotColor = if (magiskStatus.isRootGranted) MintGreen else SafetyAmber
                                )
                            }
                        )
                    }
                    item { heroBlock() }
                    item { safetyIntelBlock() }
                    item { guideBlock() }
                    item { denyListBlock() }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { modulesBlock() }
                    item { hooksBlock() }
                    item { integrityBlock() }
                    item { logsBlock() }
                    item { toolsBlock() }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    PageHeader(
                        title = "Magisk Control Center",
                        subtitle = "Root readiness, full root steps, modules & CLI tools",
                        trailing = {
                            StatusPill(
                                label = if (magiskStatus.isRootGranted) "Rooted" else "Guide",
                                dotColor = if (magiskStatus.isRootGranted) MintGreen else SafetyAmber
                            )
                        }
                    )
                }
                item { heroBlock() }
                item { safetyIntelBlock() }
                item { guideBlock() }
                item { denyListBlock() }
                item { modulesBlock() }
                item { hooksBlock() }
                item { integrityBlock() }
                item { logsBlock() }
                item { toolsBlock() }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }

    if (showRebootMenu) {
        AlertDialog(
            onDismissRequest = { showRebootMenu = false },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Reboot Device", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RebootTarget.entries.forEach { target ->
                        OutlinedButton(
                            onClick = {
                                showRebootMenu = false
                                pendingReboot = target
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reboot_opt_${target.name.lowercase()}")
                        ) {
                            Text(target.label, color = if (target == RebootTarget.SYSTEM) TextPrimary else SafetyAmber)
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(onClick = { showRebootMenu = false }, shape = RoundedCornerShape(50)) {
                    Text("Close", color = TextSecondary)
                }
            }
        )
    }

    pendingReboot?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingReboot = null },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Confirm ${target.label}", color = SafetyAmber, fontWeight = FontWeight.Bold) },
            text = { Text("This will immediately restart your device into ${target.label}. Save any unsaved work first.", color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        onRebootDevice(target)
                        pendingReboot = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralRed, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_reboot_button")
                ) { Text("Reboot Now", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingReboot = null }, shape = RoundedCornerShape(50)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (confirmRemoveAll) {
        AlertDialog(
            onDismissRequest = { confirmRemoveAll = false },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Remove All Modules?", color = CoralRed, fontWeight = FontWeight.Bold) },
            text = { Text("Stages `magisk --remove-modules -n` to wipe all installed modules on the next reboot. No immediate reboot is triggered.", color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        onRemoveAllModules()
                        confirmRemoveAll = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralRed, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_remove_all_modules_button")
                ) { Text("Stage Removal", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                OutlinedButton(onClick = { confirmRemoveAll = false }, shape = RoundedCornerShape(50)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    pendingDeleteProp?.let { prop ->
        AlertDialog(
            onDismissRequest = { pendingDeleteProp = null },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete Property?", color = CoralRed, fontWeight = FontWeight.Bold) },
            text = { Text("Runs `resetprop --delete '$prop'`. Deleting critical Android properties can destabilize your session.", color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteResetProp(prop)
                        pendingDeleteProp = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralRed, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_delete_prop_button")
                ) { Text("Delete", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingDeleteProp = null }, shape = RoundedCornerShape(50)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    pendingBackupPartition?.let { part ->
        AlertDialog(
            onDismissRequest = { pendingBackupPartition = null },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Back Up $part Partition?", color = AccentIceBlue, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Copies the current '$part' block image (read-only dd) into /sdcard/Download/shizuku_edge_backups/ and computes its SHA-256 checksum.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onBackupPartition(part)
                        pendingBackupPartition = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MintGreen, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_backup_partition_button")
                ) { Text("Start Backup", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingBackupPartition = null }, shape = RoundedCornerShape(50)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    pendingZipInspection?.let { info ->
        val riskColor = when (info.riskLevel) {
            "HIGH", "INVALID" -> CoralRed
            "MODERATE" -> SafetyAmber
            else -> MintGreen
        }
        AlertDialog(
            onDismissRequest = onDismissZipInspection,
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    text = "Pre-Install Module Check (${info.riskLevel})",
                    color = riskColor,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${info.name} (${info.version})", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text("ID: ${info.id} • Author: ${info.author} • ${info.entryCount} entries", color = TextSecondary)
                    val hooks = buildList {
                        if (info.hasServiceScript) add("service.sh")
                        if (info.hasPostFsDataScript) add("post-fs-data.sh")
                        if (info.hasSepolicyRule) add("sepolicy.rule")
                        if (info.hasSystemProp) add("system.prop")
                        if (info.hasZygisk) add("zygisk")
                        if (info.hasWebUi) add("webroot")
                    }
                    if (hooks.isNotEmpty()) {
                        Text("Hooks: ${hooks.joinToString(", ")}", color = AccentIceBlue)
                    }
                    if (!info.isValidModule) {
                        Text("Warning: Missing valid module.prop with id.", color = CoralRed)
                    }
                    info.riskyFindings.forEach { finding ->
                        Text("⚠ $finding", color = CoralRed)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = onConfirmInstallInspectedZip,
                    enabled = info.isValidModule,
                    colors = ButtonDefaults.buttonColors(containerColor = if (info.riskyFindings.isEmpty()) MintGreen else SafetyAmber, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_install_zip_button")
                ) { Text("Install Module", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                OutlinedButton(onClick = onDismissZipInspection, shape = RoundedCornerShape(50)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
